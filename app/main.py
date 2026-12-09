import os, re, json, hashlib, gzip, time, secrets, math
from datetime import datetime, timezone
from pathlib import Path
from functools import wraps
from urllib.parse import urljoin, urlparse
import sqlite3, requests, shutil
from bs4 import BeautifulSoup
from flask import Flask, request, jsonify, g, send_from_directory, render_template, session, redirect, abort, Response, send_file
from werkzeug.security import generate_password_hash, check_password_hash

BASE=Path(__file__).parent
DATA=Path(os.environ.get("DATA_DIR","/data")); DATA.mkdir(parents=True,exist_ok=True)
SNAP_DIR=DATA/"snapshots"; SNAP_DIR.mkdir(exist_ok=True)
THUMB_DIR=DATA/"thumbnails"; THUMB_DIR.mkdir(exist_ok=True)
UPLOAD_DIR=DATA/"uploads"; UPLOAD_DIR.mkdir(exist_ok=True)
DB=DATA/"memoshot.db"
ADMIN_USER=os.environ.get("MEMOSHOT_ADMIN_USER","admin")
ADMIN_PASSWORD=os.environ.get("MEMOSHOT_PASSWORD","")
app=Flask(__name__,static_folder="static",template_folder="templates")
app.secret_key=os.environ.get("MEMOSHOT_SECRET","dev-secret-change-me")
HEADERS={"User-Agent":"Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/126 Safari/537.36 MemoShot/2.0"}

def db():
    if "db" not in g:
        g.db=sqlite3.connect(DB); g.db.row_factory=sqlite3.Row; c=g.db
        c.execute("""CREATE TABLE IF NOT EXISTS users(id INTEGER PRIMARY KEY AUTOINCREMENT,username TEXT UNIQUE NOT NULL,password_hash TEXT NOT NULL,is_admin INTEGER DEFAULT 0,created_at TEXT NOT NULL)""")
        c.execute("""CREATE TABLE IF NOT EXISTS settings(key TEXT PRIMARY KEY,value TEXT)""")
        c.execute("""CREATE TABLE IF NOT EXISTS items(id INTEGER PRIMARY KEY AUTOINCREMENT,type TEXT NOT NULL,content TEXT DEFAULT '',url TEXT DEFAULT '',title TEXT DEFAULT '',description TEXT DEFAULT '',snapshot_file TEXT DEFAULT '',thumb_file TEXT DEFAULT '',image_url TEXT DEFAULT '',text_content TEXT DEFAULT '',reading_minutes INTEGER DEFAULT 0,read_status TEXT DEFAULT 'unread',pinned INTEGER DEFAULT 0,favorite INTEGER DEFAULT 0,archived INTEGER DEFAULT 0,tags TEXT DEFAULT '[]',attachments TEXT DEFAULT '[]',user_id INTEGER DEFAULT 1,created_at TEXT NOT NULL,updated_at TEXT NOT NULL)""")
        # migrations for v1 databases
        cols=[r[1] for r in c.execute("PRAGMA table_info(items)").fetchall()]
        for col,ddl in [("thumb_file","TEXT DEFAULT ''"),("image_url","TEXT DEFAULT ''"),("user_id","INTEGER DEFAULT 1"),("attachments","TEXT DEFAULT '[]'"),("deleted_at","TEXT DEFAULT ''"),("read_progress","INTEGER DEFAULT 0"),("fetch_failed","INTEGER DEFAULT 0")]:
            if col not in cols: c.execute(f"ALTER TABLE items ADD COLUMN {col} {ddl}")
        for k,v in [("site_title","MemoShot"),("allow_registration","true"),("default_lang","zh-CN"),("snapshot_inlining","true")]:
            c.execute("INSERT OR IGNORE INTO settings(key,value) VALUES(?,?)",(k,v))
        if c.execute("SELECT COUNT(*) n FROM users").fetchone()["n"]==0 and ADMIN_PASSWORD:
            c.execute("INSERT INTO users(username,password_hash,is_admin,created_at) VALUES(?,?,1,?)",(ADMIN_USER,generate_password_hash(ADMIN_PASSWORD),now()))
            first=c.execute("SELECT id FROM users WHERE username=?",(ADMIN_USER,)).fetchone()["id"]
            c.execute("UPDATE items SET user_id=? WHERE user_id IS NULL OR user_id=1",(first,))
        c.commit()
    return g.db
@app.teardown_appcontext
def close_db(e=None):
    d=g.pop("db",None)
    if d: d.close()
def now(): return datetime.now(timezone.utc).isoformat()
def extract_tags(t): return sorted(set(re.findall(r"#([\w\u4e00-\u9fff\-]+)",t or "")))
def row_json(r):
    d=dict(r); d["tags"]=json.loads(d.get("tags") or "[]");
    try: d["attachments"]=json.loads(d.get("attachments") or "[]")
    except Exception: d["attachments"]=[]
    for k in ("pinned","favorite","archived"): d[k]=bool(d.get(k))
    d["has_thumb"]=bool(d.get("thumb_file")); return d
def setting(k):
    r=db().execute("SELECT value FROM settings WHERE key=?",(k,)).fetchone(); return r["value"] if r else ""
def current_user():
    uid=session.get("uid")
    if not uid: return None
    return db().execute("SELECT * FROM users WHERE id=?",(uid,)).fetchone()
def login_required(f):
    @wraps(f)
    def w(*a,**k):
        if not current_user():
            if request.path.startswith("/api/"): return jsonify(error="login required"),401
            return redirect("/login")
        return f(*a,**k)
    return w
def admin_required(f):
    @wraps(f)
    def w(*a,**k):
        u=current_user()
        if not u: return redirect("/login")
        if not u["is_admin"]: abort(403)
        return f(*a,**k)
    return w

def download_thumb(image_url, base_url):
    if not image_url: return ""
    try:
        u=urljoin(base_url,image_url)
        r=requests.get(u,headers=HEADERS,timeout=15,stream=True); r.raise_for_status()
        ct=r.headers.get("Content-Type","")
        if "image" not in ct: return ""
        ext=".png" if "png" in ct else ".webp" if "webp" in ct else ".jpg"
        name=hashlib.sha256(u.encode()).hexdigest()[:24]+ext
        p=THUMB_DIR/name; total=0
        with open(p,"wb") as f:
            for chunk in r.iter_content(8192):
                total+=len(chunk)
                if total>3_000_000: f.close(); p.unlink(missing_ok=True); return ""
                f.write(chunk)
        return name
    except Exception: return ""

def fetch_snapshot(url):
    try:
        resp=requests.get(url,headers=HEADERS,timeout=20); resp.raise_for_status(); resp.encoding=resp.apparent_encoding or resp.encoding; html=resp.text
    except Exception as e: return {"title":"","description":"","text":"","snapshot_file":"","thumb_file":"","image_url":"","error":str(e)}
    soup=BeautifulSoup(html,"lxml")
    title=(soup.title.string.strip() if soup.title and soup.title.string else "")
    desc=""; m=soup.find("meta",attrs={"name":"description"}) or soup.find("meta",attrs={"property":"og:description"})
    if m and m.get("content"): desc=m["content"].strip()
    ogt=soup.find("meta",attrs={"property":"og:title"})
    if ogt and ogt.get("content"): title=ogt["content"].strip()
    # thumbnail: og:image > twitter:image > first large img
    image_url=""
    for attrs in ({"property":"og:image"},{"name":"twitter:image"}):
        tag=soup.find("meta",attrs=attrs)
        if tag and tag.get("content"): image_url=urljoin(url,tag["content"]); break
    if not image_url:
        img=soup.find("img")
        if img and (img.get("src") or img.get("data-src")): image_url=urljoin(url,img.get("src") or img.get("data-src"))
    thumb_file=download_thumb(image_url,url) if image_url else ""
    # ---- FULL snapshot: keep original structure + inline CSS (v2 fix) ----
    full=BeautifulSoup(html,"lxml")
    if full.head:
        base=full.new_tag("base"); base["href"]=url; full.head.insert(0,base)
    # inline stylesheets
    for link in list(full.find_all("link",rel=lambda v: v and "stylesheet" in v)):
        href=link.get("href")
        if href:
            try:
                css=requests.get(urljoin(url,href),headers=HEADERS,timeout=10).text
                style=full.new_tag("style"); style.string=css; link.replace_with(style)
            except Exception: link["href"]=urljoin(url,href)
    for tag in full.find_all(["img","script","link","a"]):
        for attr in ("src","href","data-src"):
            if tag.get(attr) and not tag[attr].startswith(("data:","#","javascript:")): tag[attr]=urljoin(url,tag[attr])
    for t in full(["script","iframe","noscript"]): t.decompose()
    snap_html=str(full)
    fid=hashlib.sha256((url+str(time.time())).encode()).hexdigest()[:24]+".html.gz"
    with gzip.open(SNAP_DIR/fid,"wt",encoding="utf-8") as f: f.write(snap_html)
    # ---- readable text for reader mode ----
    clean=BeautifulSoup(html,"lxml")
    for t in clean(["script","style","nav","header","footer","iframe","noscript","form","aside"]): t.decompose()
    cand=clean.find("article") or clean.find("main") or clean.body or clean
    text=re.sub(r"\n{3,}","\n\n",cand.get_text("\n",strip=True) if cand else "")[:100000]
    minutes=max(1,math.ceil(len(text)/400)) if text else 0
    return {"title":title,"description":desc,"text":text,"snapshot_file":fid,"thumb_file":thumb_file,"image_url":image_url,"reading_minutes":minutes,"error":""}

@app.context_processor
def inject(): return {"site_title":setting("site_title") if DB.exists() else "MemoShot","user":current_user() if session.get("uid") else None,"allow_registration":setting("allow_registration") if DB.exists() else "true"}

@app.route("/login",methods=["GET","POST"])
def login():
    if request.method=="POST":
        u=db().execute("SELECT * FROM users WHERE username=?",(request.form.get("username","").strip(),)).fetchone()
        if u and check_password_hash(u["password_hash"],request.form.get("password","")):
            session["uid"]=u["id"]; return redirect("/")
        return render_template("login.html",error="用户名或密码错误 / Invalid username or password"),401
    return render_template("login.html")
@app.route("/register",methods=["GET","POST"])
def register():
    conn=db(); has_users=conn.execute("SELECT COUNT(*) n FROM users").fetchone()["n"]>0
    if has_users and setting("allow_registration")!="true": return "注册已关闭 / Registration closed",403
    if request.method=="POST":
        name=request.form.get("username","").strip(); pw=request.form.get("password","")
        if len(name)<3 or len(pw)<6: return render_template("register.html",error="用户名至少3位，密码至少6位"),400
        try:
            is_admin=0 if has_users else 1
            cur=conn.execute("INSERT INTO users(username,password_hash,is_admin,created_at) VALUES(?,?,?,?)",(name,generate_password_hash(pw),is_admin,now())); conn.commit()
            session["uid"]=cur.lastrowid; return redirect("/")
        except sqlite3.IntegrityError: return render_template("register.html",error="用户名已存在"),400
    return render_template("register.html")
@app.route("/logout")
def logout(): session.clear(); return redirect("/login")
@app.route("/settings",methods=["GET","POST"])
@login_required
def settings_page():
    conn=db(); u=current_user(); msg=""
    if request.method=="POST":
        form=request.form.get("form")
        if form=="username":
            newname=request.form.get("new_username","").strip()
            if len(newname)>=3:
                try: conn.execute("UPDATE users SET username=? WHERE id=?",(newname,u["id"])); conn.commit(); msg="用户名已修改"
                except sqlite3.IntegrityError: msg="用户名已存在"
        elif form=="password":
            if check_password_hash(u["password_hash"],request.form.get("old_password","")) and len(request.form.get("new_password",""))>=6:
                conn.execute("UPDATE users SET password_hash=? WHERE id=?",(generate_password_hash(request.form["new_password"]),u["id"])); conn.commit(); msg="密码已修改"
            else: msg="旧密码不对或新密码太短"
        elif form=="site" and u["is_admin"]:
            for k in ("site_title","default_lang"): conn.execute("INSERT OR REPLACE INTO settings(key,value) VALUES(?,?)",(k,request.form.get(k,"")))
            conn.execute("INSERT OR REPLACE INTO settings(key,value) VALUES('allow_registration',?)",("true" if request.form.get("allow_registration") else "false",)); conn.commit(); msg="站点设置已保存"
    users=conn.execute("SELECT id,username,is_admin,created_at FROM users ORDER BY id").fetchall() if u["is_admin"] else []
    return render_template("settings.html",users=users,msg=msg)
@app.route("/settings/user/add",methods=["POST"])
@admin_required
def add_user():
    name=request.form.get("username","").strip(); pw=request.form.get("password","")
    if len(name)>=3 and len(pw)>=6:
        try: db().execute("INSERT INTO users(username,password_hash,is_admin,created_at) VALUES(?,?,?,?)",(name,generate_password_hash(pw),1 if request.form.get("is_admin") else 0,now())); db().commit()
        except sqlite3.IntegrityError: pass
    return redirect("/settings")
@app.route("/settings/user/<int:uid>/toggle-admin",methods=["POST"])
@admin_required
def toggle_admin(uid):
    if uid!=session.get("uid"): db().execute("UPDATE users SET is_admin=1-is_admin WHERE id=?",(uid,)); db().commit()
    return redirect("/settings")
@app.route("/settings/user/<int:uid>/reset-password",methods=["POST"])
@admin_required
def reset_pw(uid):
    pw=request.form.get("password","")
    if len(pw)>=6: db().execute("UPDATE users SET password_hash=? WHERE id=?",(generate_password_hash(pw),uid)); db().commit()
    return redirect("/settings")
@app.route("/settings/user/<int:uid>/delete",methods=["POST"])
@admin_required
def delete_user(uid):
    if uid!=session.get("uid"): db().execute("DELETE FROM users WHERE id=?",(uid,)); db().commit()
    return redirect("/settings")

@app.route("/")
@login_required
def index(): return render_template("index.html")
@app.route("/manifest.json")
def manifest(): return send_from_directory("static","manifest.json",mimetype="application/manifest+json")
@app.route("/sw.js")
def sw(): return send_from_directory("static","sw.js",mimetype="application/javascript")

@app.route("/api/items",methods=["GET","POST"])
@login_required
def items():
    conn=db(); uid=session["uid"]
    if request.method=="POST":
        j=request.get_json(force=True); typ=j.get("type","note"); tags=extract_tags(j.get("content",""))+extract_tags(j.get("title","")); extra={}
        _url=(j.get("url") or "").strip()
        if _url and not j.get("force"):
            dup=conn.execute("SELECT * FROM items WHERE user_id=? AND url=? AND (deleted_at='' OR deleted_at IS NULL) ORDER BY created_at ASC LIMIT 1",(uid,_url)).fetchone()
            if dup:
                d=row_json(dup); return jsonify(duplicate=True,item=d)
        if typ=="bookmark":
            url=j.get("url","").strip()
            if not url: return jsonify(error="url required"),400
            if j.get("fetch",True): extra=fetch_snapshot(url)
            ff=1 if (j.get("fetch",True) and (extra.get("error") or (not extra.get("text") and not extra.get("title")))) else 0
            cur=conn.execute("INSERT INTO items(type,content,url,title,description,snapshot_file,thumb_file,image_url,text_content,reading_minutes,tags,user_id,created_at,updated_at,fetch_failed) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",(typ,j.get("content",""),url,j.get("title") or extra.get("title",""),j.get("description") or extra.get("description",""),extra.get("snapshot_file",""),extra.get("thumb_file",""),extra.get("image_url",""),extra.get("text",""),extra.get("reading_minutes",0),json.dumps(sorted(set(tags))),uid,now(),now(),ff))
        else:
            note_url=(j.get("url") or "").strip(); atts=json.dumps(j.get("attachments") or [])
            if note_url:
                if j.get("fetch",True): extra=fetch_snapshot(note_url)
                ff=1 if (j.get("fetch",True) and (extra.get("error") or (not extra.get("text") and not extra.get("title")))) else 0
                cur=conn.execute("INSERT INTO items(type,content,url,title,description,snapshot_file,thumb_file,image_url,text_content,reading_minutes,tags,attachments,user_id,created_at,updated_at,fetch_failed) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",(typ,j.get("content",""),note_url,extra.get("title",""),extra.get("description",""),extra.get("snapshot_file",""),extra.get("thumb_file",""),extra.get("image_url",""),extra.get("text",""),extra.get("reading_minutes",0),json.dumps(sorted(set(tags))),atts,uid,now(),now(),ff))
            else:
                cur=conn.execute("INSERT INTO items(type,content,tags,attachments,user_id,created_at,updated_at) VALUES(?,?,?,?,?,?,?)",(typ,j.get("content",""),json.dumps(sorted(set(tags))),atts,uid,now(),now()))
        conn.commit(); return jsonify(row_json(conn.execute("SELECT * FROM items WHERE id=?",(cur.lastrowid,)).fetchone())),201
    from datetime import timedelta
    cutoff=(datetime.now(timezone.utc)-timedelta(days=30)).isoformat()
    for r in conn.execute("SELECT * FROM items WHERE user_id=? AND deleted_at!='' AND deleted_at<?",(uid,cutoff)).fetchall():
        hard_delete_row(conn,r)
    q=request.args.get("q",""); tag=request.args.get("tag",""); typ=request.args.get("type",""); status=request.args.get("status","")
    sql="SELECT * FROM items WHERE user_id=?"; args=[uid]
    trash=request.args.get("trash",""); progress=request.args.get("progress","")
    if trash: sql+=" AND deleted_at!=''"
    else: sql+=" AND (deleted_at='' OR deleted_at IS NULL)"
    if status=="archived": sql+=" AND archived=1"
    elif status!="all": sql+=" AND archived=0"
    if typ: sql+=" AND type=?"; args.append(typ)
    if status in ("unread","reading","read"): sql+=" AND read_status=?"; args.append(status)
    if status=="favorite": sql+=" AND favorite=1"
    if tag: sql+=" AND tags LIKE ?"; args.append(f'%"{tag}"%')
    if q: sql+=" AND (content LIKE ? OR title LIKE ? OR description LIKE ? OR text_content LIKE ? OR url LIKE ?)"; args+=[f"%{q}%"]*5
    if progress: sql+=" AND type='bookmark' AND archived=0 AND read_progress>0 AND read_progress<100"
    if trash: sql+=" ORDER BY deleted_at DESC"
    elif progress: sql+=" ORDER BY updated_at DESC"
    else: sql+=" ORDER BY pinned DESC, created_at DESC"
    try: limit=min(int(request.args.get("limit",500)),500)
    except Exception: limit=500
    try: offset=int(request.args.get("offset",0))
    except Exception: offset=0
    sql+=f" LIMIT {limit} OFFSET {offset}"
    return jsonify([row_json(r) for r in conn.execute(sql,args).fetchall()])


def hard_delete_row(conn,r):
    for f,dir_ in ((r["snapshot_file"],SNAP_DIR),(r["thumb_file"],THUMB_DIR)):
        if f and (dir_/f).exists(): (dir_/f).unlink()
    att_names=[a.get("filename","") for a in json.loads(r["attachments"] or "[]")]
    conn.execute("DELETE FROM items WHERE id=?",(r["id"],)); conn.commit()
    for fn in att_names:
        if fn and not conn.execute("SELECT COUNT(*) n FROM items WHERE attachments LIKE ?",('%'+fn+'%',)).fetchone()["n"]:
            fp=UPLOAD_DIR/Path(fn).name
            if fp.exists(): fp.unlink()

@app.route("/api/items/<int:iid>",methods=["PATCH","DELETE"])
@login_required
def item(iid):
    conn=db(); r=conn.execute("SELECT * FROM items WHERE id=? AND user_id=?",(iid,session["uid"])).fetchone()
    if not r: return jsonify(error="not found"),404
    if request.method=="DELETE":
        if request.args.get("hard"):
            hard_delete_row(conn,r); return jsonify(ok=True)
        conn.execute("UPDATE items SET deleted_at=? WHERE id=?",(now(),iid)); conn.commit()
        return jsonify(ok=True)
    j=request.get_json(force=True); sets=[]; args=[]
    if j.get("restore"): sets.append("deleted_at=''")
    for k in ("content","title","description","read_status","pinned","favorite","archived","read_progress"):
        if k in j: sets.append(f"{k}=?"); args.append(int(j[k]) if k in ("pinned","favorite","archived","read_progress") else j[k])
    if "content" in j: sets.append("tags=?"); args.append(json.dumps(extract_tags(j["content"])))
    sets.append("updated_at=?"); args.append(now()); args.append(iid)
    conn.execute(f"UPDATE items SET {','.join(sets)} WHERE id=?",args); conn.commit()
    return jsonify(row_json(conn.execute("SELECT * FROM items WHERE id=?",(iid,)).fetchone()))

@app.route("/api/items/<int:iid>/refetch",methods=["POST"])
@login_required
def refetch(iid):
    conn=db(); r=conn.execute("SELECT * FROM items WHERE id=? AND user_id=?",(iid,session["uid"])).fetchone()
    if not r or not r["url"]: return jsonify(error="no url"),400
    e=fetch_snapshot(r["url"])
    ff=1 if (e.get("error") or (not e.get("text") and not e.get("title"))) else 0
    conn.execute("UPDATE items SET title=?,description=?,snapshot_file=?,thumb_file=?,image_url=?,text_content=?,reading_minutes=?,updated_at=?,fetch_failed=? WHERE id=?",(e.get("title") or r["title"],e.get("description",""),e.get("snapshot_file",""),e.get("thumb_file",""),e.get("image_url",""),e.get("text",""),e.get("reading_minutes",0),now(),iid,ff)); conn.commit()
    return jsonify(row_json(conn.execute("SELECT * FROM items WHERE id=?",(iid,)).fetchone()))

@app.route("/thumb/<int:iid>")
@login_required
def thumb(iid):
    r=db().execute("SELECT * FROM items WHERE id=? AND user_id=?",(iid,session["uid"])).fetchone()
    if not r or not r["thumb_file"] or not (THUMB_DIR/r["thumb_file"]).exists(): abort(404)
    return send_file(THUMB_DIR/r["thumb_file"],max_age=86400*30)
@app.route("/snapshot/<int:iid>")
@login_required
def snapshot(iid):
    r=db().execute("SELECT * FROM items WHERE id=? AND user_id=?",(iid,session["uid"])).fetchone()
    if not r or not r["snapshot_file"]: abort(404)
    p=SNAP_DIR/r["snapshot_file"]
    if not p.exists(): abort(404)
    with gzip.open(p,"rt",encoding="utf-8") as f: html=f.read()
    return Response(html,mimetype="text/html",headers={"Cache-Control":"public, max-age=31536000"})
@app.route("/reader/<int:iid>")
@login_required
def reader(iid):
    r=db().execute("SELECT * FROM items WHERE id=? AND user_id=?",(iid,session["uid"])).fetchone()
    if not r: abort(404)
    nxt=db().execute("SELECT id FROM items WHERE user_id=? AND type='bookmark' AND read_status='unread' AND archived=0 AND (deleted_at='' OR deleted_at IS NULL) AND id!=? ORDER BY created_at DESC LIMIT 1",(session["uid"],iid)).fetchone()
    return render_template("reader.html",item=row_json(r),next_id=(nxt["id"] if nxt else None))

@app.route("/api/trash/empty",methods=["POST"])
@login_required
def trash_empty():
    conn=db(); uid=session["uid"]; n=0
    for r in conn.execute("SELECT * FROM items WHERE user_id=? AND deleted_at!=''",(uid,)).fetchall():
        hard_delete_row(conn,r); n+=1
    return jsonify(ok=True,removed=n)

@app.route("/api/trash/restore-all",methods=["POST"])
@login_required
def trash_restore_all():
    conn=db(); cur=conn.execute("UPDATE items SET deleted_at='' WHERE user_id=? AND deleted_at!=''",(session["uid"],)); conn.commit()
    return jsonify(ok=True,restored=cur.rowcount)

@app.route("/api/import-bookmarks",methods=["POST"])
@login_required
def import_bookmarks():
    f=request.files.get("file")
    if not f: return jsonify(error="no file"),400
    soup=BeautifulSoup(f.read().decode("utf-8","ignore"),"lxml")
    conn=db(); uid=session["uid"]; added=0; skipped=0; seen=set()
    for a in soup.find_all("a"):
        url=(a.get("href") or "").strip()
        if not url.startswith(("http://","https://")) or url in seen: continue
        seen.add(url)
        if conn.execute("SELECT COUNT(*) n FROM items WHERE user_id=? AND url=? AND (deleted_at='' OR deleted_at IS NULL)",(uid,url)).fetchone()["n"]:
            skipped+=1; continue
        title=(a.get_text() or "").strip() or url; ts=now(); ad=a.get("add_date")
        if ad and str(ad).isdigit():
            try: ts=datetime.fromtimestamp(int(ad),timezone.utc).isoformat()
            except Exception: pass
        conn.execute("INSERT INTO items(type,content,url,title,tags,user_id,created_at,updated_at) VALUES('bookmark','',?,?,?,?,?,?)",(url,title,"[]",uid,ts,now())); added+=1
    conn.commit(); return jsonify(ok=True,added=added,skipped=skipped)

def _backups_dir():
    d=DATA/"backups"; d.mkdir(exist_ok=True); return d

def do_backup():
    import tarfile,shutil,sqlite3 as _sq
    bd=_backups_dir(); day=datetime.now().strftime("%Y%m%d"); target=bd/f"memoshot-{day}.tar.gz"
    if target.exists(): return target.name
    lock=bd/f".lock-{day}"
    try:
        fd=os.open(str(lock),os.O_CREAT|os.O_EXCL|os.O_WRONLY); os.close(fd)
    except FileExistsError: return ""
    try:
        stage=bd/f".stage-{os.getpid()}"; shutil.rmtree(stage,ignore_errors=True); stage.mkdir()
        src=_sq.connect(f"file:{DB}?mode=ro",uri=True); dst=_sq.connect(str(stage/"memoshot.db")); src.backup(dst); dst.close(); src.close()
        for sub in ("snapshots","thumbnails","uploads"):
            srcdir=DATA/sub
            if srcdir.exists(): shutil.copytree(srcdir,stage/sub)
        tmp=bd/f".tmp-{os.getpid()}.tar.gz"
        with tarfile.open(tmp,"w:gz") as tf: tf.add(stage,arcname=f"memoshot-{day}")
        os.replace(tmp,target); shutil.rmtree(stage,ignore_errors=True)
        for old in sorted(bd.glob("memoshot-*.tar.gz"),reverse=True)[7:]: old.unlink(missing_ok=True)
        return target.name
    finally:
        lock.unlink(missing_ok=True)

def _backup_loop():
    import time as _t
    while True:
        try: do_backup()
        except Exception: pass
        _t.sleep(3600)

import threading as _th; _th.Thread(target=_backup_loop,daemon=True).start()

@app.route("/api/backups")
@login_required
def backups_list():
    if not current_user()["is_admin"]: return jsonify(error="admin only"),403
    out=[]
    for f in sorted(_backups_dir().glob("memoshot-*.tar.gz"),reverse=True):
        out.append({"name":f.name,"size":f.stat().st_size,"created":datetime.fromtimestamp(f.stat().st_mtime).isoformat()})
    return jsonify(out)

@app.route("/api/backups/run",methods=["POST"])
@login_required
def backups_run():
    if not current_user()["is_admin"]: return jsonify(error="admin only"),403
    return jsonify(ok=True,name=do_backup())

@app.route("/api/backups/<name>")
@login_required
def backups_download(name):
    if not current_user()["is_admin"]: return jsonify(error="admin only"),403
    f=_backups_dir()/Path(name).name
    if not f.exists() or not f.name.startswith("memoshot-"): abort(404)
    return send_file(f,as_attachment=True,download_name=f.name)

@app.route("/api/insights")
@login_required
def insights():
    from datetime import timedelta
    conn=db(); uid=session["uid"]
    rows=conn.execute("SELECT created_at,read_status,type,archived FROM items WHERE user_id=? AND (deleted_at='' OR deleted_at IS NULL)",(uid,)).fetchall()
    today=datetime.now(timezone.utc).date()
    days=[]
    for i in range(6,-1,-1):
        d=today-timedelta(days=i)
        days.append({"date":d.isoformat(),"count":sum(1 for r in rows if r["created_at"][:10]==d.isoformat())})
    week=sum(d["count"] for d in days)
    prev=sum(1 for r in rows if (today-timedelta(days=14)).isoformat()<=r["created_at"][:10]<(today-timedelta(days=7)).isoformat())
    bm=[r for r in rows if r["type"]=="bookmark" and not r["archived"]]
    rate=round(100*sum(1 for r in bm if r["read_status"]=="read")/len(bm)) if bm else 0
    unread_old=[r["created_at"] for r in bm if r["read_status"]=="unread"]
    oldest_days=((today-datetime.fromisoformat(min(unread_old)).date()).days if unread_old else None)
    return jsonify(days=days,week=week,prev_week=prev,read_rate=rate,bookmarks=len(bm),oldest_unread_days=oldest_days)

@app.route("/api/tags/rename",methods=["POST"])
@login_required
def tag_rename():
    j=request.get_json(force=True); old=(j.get("old") or "").strip(); new=(j.get("new") or "").strip().lstrip('#')
    if not old or not new: return jsonify(error="bad"),400
    conn=db(); uid=session["uid"]; n=0
    for r in conn.execute("SELECT id,tags FROM items WHERE user_id=?",(uid,)).fetchall():
        tg=json.loads(r["tags"] or "[]")
        if old in tg:
            tg=sorted(set(new if t==old else t for t in tg))
            conn.execute("UPDATE items SET tags=? WHERE id=?",(json.dumps(tg),r["id"])); n+=1
    conn.commit(); return jsonify(ok=True,updated=n)

@app.route("/api/tags/delete",methods=["POST"])
@login_required
def tag_delete():
    j=request.get_json(force=True); name=(j.get("name") or "").strip()
    if not name: return jsonify(error="bad"),400
    conn=db(); uid=session["uid"]; n=0
    for r in conn.execute("SELECT id,tags FROM items WHERE user_id=?",(uid,)).fetchall():
        tg=json.loads(r["tags"] or "[]")
        if name in tg:
            tg=[t for t in tg if t!=name]
            conn.execute("UPDATE items SET tags=? WHERE id=?",(json.dumps(tg),r["id"])); n+=1
    conn.commit(); return jsonify(ok=True,updated=n)

@app.route("/api/stats")
@login_required
def stats():
    c=db(); uid=session["uid"]; total=c.execute("SELECT COUNT(*) n FROM items WHERE user_id=? AND (deleted_at='' OR deleted_at IS NULL)",(uid,)).fetchone()["n"]; notes=c.execute("SELECT COUNT(*) n FROM items WHERE user_id=? AND type='note' AND (deleted_at='' OR deleted_at IS NULL)",(uid,)).fetchone()["n"]; unread=c.execute("SELECT COUNT(*) n FROM items WHERE user_id=? AND type='bookmark' AND read_status='unread' AND archived=0 AND (deleted_at='' OR deleted_at IS NULL)",(uid,)).fetchone()["n"]; tags={}
    for r in c.execute("SELECT tags FROM items WHERE user_id=? AND (deleted_at='' OR deleted_at IS NULL)",(uid,)):
        for t in json.loads(r["tags"] or "[]"): tags[t]=tags.get(t,0)+1
    favs=c.execute("SELECT COUNT(*) n FROM items WHERE user_id=? AND favorite=1 AND (deleted_at='' OR deleted_at IS NULL)",(uid,)).fetchone()["n"]
    from datetime import timedelta as _td
    wk=(datetime.now(timezone.utc)-_td(days=7)).isoformat()
    week_new=c.execute("SELECT COUNT(*) n FROM items WHERE user_id=? AND created_at>=? AND (deleted_at='' OR deleted_at IS NULL)",(uid,wk)).fetchone()["n"]
    return jsonify(total=total,notes=notes,bookmarks=total-notes,unread=unread,tags=tags,favorites=favs,week_new=week_new)
@app.route("/api/export")
@login_required
def export(): return jsonify([row_json(r) for r in db().execute("SELECT * FROM items WHERE user_id=? ORDER BY created_at",(session["uid"],)).fetchall()])
@app.route("/api/me")
@login_required
def me(): u=current_user(); return jsonify(username=u["username"],is_admin=bool(u["is_admin"]),site_title=setting("site_title"),default_lang=setting("default_lang"))
@app.route("/share-target")
@login_required
def share_target():
    url=request.args.get("url") or request.args.get("text",""); title=request.args.get("title","")
    return redirect(f"/?share_url={requests.utils.quote(url)}&share_title={requests.utils.quote(title)}")

@app.route("/api/upload",methods=["POST"])
@login_required
def upload():
    f=request.files.get("file")
    if not f or not f.filename: return jsonify(error="no file"),400
    data=f.read()
    if len(data)>100_000_000: return jsonify(error="file too large (max 100MB)"),413
    ext=Path(f.filename).suffix.lower()[:10]; safe=re.sub(r"[^a-zA-Z0-9._-]","_",Path(f.filename).stem)[:60] or "file"
    name=f"{int(time.time())}_{secrets.token_hex(4)}_{safe}{ext}"
    (UPLOAD_DIR/name).write_bytes(data)
    is_img=ext in (".jpg",".jpeg",".png",".gif",".webp",".svg",".bmp")
    return jsonify(filename=name,url=f"/uploads/{name}",name=f.filename,is_image=is_img,size=len(data)),201
@app.route("/uploads/<path:name>")
@login_required
def uploaded(name):
    name=Path(name).name
    if not (UPLOAD_DIR/name).exists(): abort(404)
    return send_file(UPLOAD_DIR/name,max_age=86400)

_net_last={"t":0,"rx":0,"tx":0}
def _net_totals():
    rx=tx=0
    try:
        for line in Path("/proc/net/dev").read_text().splitlines()[2:]:
            parts=line.split(":")[-1].split()
            if len(parts)>=9: rx+=int(parts[0]); tx+=int(parts[8])
    except Exception: pass
    return rx,tx
def _cpu_pct():
    def read():
        try:
            f=[int(x) for x in Path("/proc/stat").read_text().splitlines()[0].split()[1:]]; return sum(f),f[3]
        except Exception: return 0,0
    t1,i1=read(); time.sleep(0.1); t2,i2=read()
    return round(100*(1-(i2-i1)/max(1,t2-t1)),1) if t2>t1 else 0
@app.route("/api/system")
@login_required
def system_info():
    if not current_user()["is_admin"]: return jsonify(error="admin only"),403
    du=shutil.disk_usage(str(DATA)); mem={}
    try:
        info={}
        for line in Path("/proc/meminfo").read_text().splitlines():
            k,v=line.split(":"); info[k]=int(v.split()[0])
        mem={"total_mb":info.get("MemTotal",0)//1024,"used_mb":(info.get("MemTotal",0)-info.get("MemAvailable",0))//1024}
        mem["pct"]=round(100*mem["used_mb"]/max(1,mem["total_mb"]),1)
    except Exception: pass
    rx,tx=_net_totals(); t=time.time(); rate={"rx_bps":0,"tx_bps":0}
    if _net_last["t"]:
        dt=t-_net_last["t"]
        if dt>0: rate={"rx_bps":int((rx-_net_last["rx"])/dt),"tx_bps":int((tx-_net_last["tx"])/dt)}
    _net_last.update(t=t,rx=rx,tx=tx)
    def dir_size(d):
        return sum(f.stat().st_size for f in Path(d).rglob("*") if f.is_file()) if Path(d).exists() else 0
    return jsonify(cpu_pct=_cpu_pct(),load=list(os.getloadavg()),memory=mem,
      disk={"total":du.total,"used":du.used,"free":du.free,"pct":round(100*du.used/max(1,du.total),1)},
      data_sizes={"uploads":dir_size(UPLOAD_DIR),"snapshots":dir_size(SNAP_DIR),"thumbnails":dir_size(THUMB_DIR),"db":DB.stat().st_size if DB.exists() else 0},
      network={"rx_total":rx,"tx_total":tx,**rate},version="2.5.1")
@app.route("/api/attachments")
@login_required
def attachments_api():
    conn=db(); u=current_user(); scope=request.args.get("scope","mine")
    if scope=="all" and u["is_admin"]:
        rows=conn.execute("SELECT i.*,u.username FROM items i JOIN users u ON u.id=i.user_id ORDER BY i.created_at DESC").fetchall()
    else:
        rows=conn.execute("SELECT i.*,? username FROM items i WHERE i.user_id=? ORDER BY i.created_at DESC",(u["username"],u["id"])).fetchall()
    out=[]
    for r in rows:
        for a in json.loads(r["attachments"] or "[]"):
            fp=UPLOAD_DIR/Path(a.get("filename","")).name
            out.append({**a,"size":fp.stat().st_size if fp.exists() else a.get("size",0),"exists":fp.exists(),"item_id":r["id"],"item_title":(r["title"] or r["content"] or "")[:60],"item_type":r["type"],"owner":r["username"],"created_at":r["created_at"]})
    return jsonify(out)
@app.route("/api/attachments/delete",methods=["POST"])
@login_required
def attachments_delete():
    j=request.get_json(force=True); conn=db(); u=current_user()
    r=conn.execute("SELECT * FROM items WHERE id=?",(j.get("item_id"),)).fetchone()
    if not r or (r["user_id"]!=u["id"] and not u["is_admin"]): return jsonify(error="forbidden"),403
    atts=[a for a in json.loads(r["attachments"] or "[]") if a.get("filename")!=j.get("filename")]
    conn.execute("UPDATE items SET attachments=? WHERE id=?",(json.dumps(atts),r["id"])); conn.commit()
    fp=UPLOAD_DIR/Path(j.get("filename","")).name
    # only delete physical file if no other item references it
    if fp.exists() and not conn.execute("SELECT COUNT(*) n FROM items WHERE attachments LIKE ?",('%'+j.get("filename","")+'%',)).fetchone()["n"]: fp.unlink()
    return jsonify(ok=True)
@app.route("/api/links")
@login_required
def links_api():
    conn=db(); u=current_user(); scope=request.args.get("scope","mine"); q=request.args.get("q","")
    if scope=="all" and u["is_admin"]:
        rows=conn.execute("SELECT i.*,u.username owner FROM items i JOIN users u ON u.id=i.user_id WHERE i.url!='' ORDER BY i.created_at DESC").fetchall()
    else:
        rows=conn.execute("SELECT i.*,? owner FROM items i WHERE i.user_id=? AND i.url!='' ORDER BY i.created_at DESC",(u["username"],u["id"])).fetchall()
    out=[{**row_json(r),"owner":r["owner"]} for r in rows]
    if q: out=[o for o in out if q.lower() in (o["url"]+o["title"]+o["content"]).lower()]
    return jsonify(out)
@app.route("/api/admin/items")
@admin_required
def admin_items():
    rows=db().execute("SELECT i.*,u.username owner FROM items i JOIN users u ON u.id=i.user_id ORDER BY i.created_at DESC LIMIT 500").fetchall()
    return jsonify([{**row_json(r),"owner":r["owner"]} for r in rows])
@app.route("/attachments")
@login_required
def attachments_page(): return render_template("attachments.html")
@app.route("/links")
@login_required
def links_page(): return render_template("links.html")
@app.route("/trash")
@login_required
def trash_page(): return render_template("trash.html")
@app.route("/tags")
@login_required
def tags_page(): return render_template("tags.html")
@app.route("/admin")
@admin_required
def admin_page(): return render_template("admin.html")
@app.route("/healthz")
def health(): return jsonify(ok=True,version="2.5.1")
if __name__=="__main__": app.run(host="0.0.0.0",port=int(os.environ.get("PORT",8000)))
