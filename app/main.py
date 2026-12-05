import os, re, json, hashlib, gzip, time, secrets, math
from datetime import datetime, timezone
from pathlib import Path
from functools import wraps
from urllib.parse import urljoin, urlparse
import sqlite3, requests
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
        for col,ddl in [("thumb_file","TEXT DEFAULT ''"),("image_url","TEXT DEFAULT ''"),("user_id","INTEGER DEFAULT 1"),("attachments","TEXT DEFAULT '[]'")]:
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
@admin_required
def settings_page():
    conn=db()
    if request.method=="POST":
        if request.form.get("form")=="site":
            for k in ("site_title","default_lang"): conn.execute("INSERT OR REPLACE INTO settings(key,value) VALUES(?,?)",(k,request.form.get(k,"")))
            conn.execute("INSERT OR REPLACE INTO settings(key,value) VALUES('allow_registration',?)",("true" if request.form.get("allow_registration") else "false",)); conn.commit()
        elif request.form.get("form")=="password":
            u=current_user()
            if check_password_hash(u["password_hash"],request.form.get("old_password","")) and len(request.form.get("new_password",""))>=6:
                conn.execute("UPDATE users SET password_hash=? WHERE id=?",(generate_password_hash(request.form["new_password"]),u["id"])); conn.commit()
    users=conn.execute("SELECT id,username,is_admin,created_at FROM users ORDER BY id").fetchall()
    return render_template("settings.html",users=users)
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
        if typ=="bookmark":
            url=j.get("url","").strip()
            if not url: return jsonify(error="url required"),400
            if j.get("fetch",True): extra=fetch_snapshot(url)
            cur=conn.execute("INSERT INTO items(type,content,url,title,description,snapshot_file,thumb_file,image_url,text_content,reading_minutes,tags,user_id,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)",(typ,j.get("content",""),url,j.get("title") or extra.get("title",""),j.get("description") or extra.get("description",""),extra.get("snapshot_file",""),extra.get("thumb_file",""),extra.get("image_url",""),extra.get("text",""),extra.get("reading_minutes",0),json.dumps(sorted(set(tags))),uid,now(),now()))
        else:
            note_url=(j.get("url") or "").strip(); atts=json.dumps(j.get("attachments") or [])
            if note_url:
                if j.get("fetch",True): extra=fetch_snapshot(note_url)
                cur=conn.execute("INSERT INTO items(type,content,url,title,description,snapshot_file,thumb_file,image_url,text_content,reading_minutes,tags,attachments,user_id,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",(typ,j.get("content",""),note_url,extra.get("title",""),extra.get("description",""),extra.get("snapshot_file",""),extra.get("thumb_file",""),extra.get("image_url",""),extra.get("text",""),extra.get("reading_minutes",0),json.dumps(sorted(set(tags))),atts,uid,now(),now()))
            else:
                cur=conn.execute("INSERT INTO items(type,content,tags,attachments,user_id,created_at,updated_at) VALUES(?,?,?,?,?,?,?)",(typ,j.get("content",""),json.dumps(sorted(set(tags))),atts,uid,now(),now()))
        conn.commit(); return jsonify(row_json(conn.execute("SELECT * FROM items WHERE id=?",(cur.lastrowid,)).fetchone())),201
    q=request.args.get("q",""); tag=request.args.get("tag",""); typ=request.args.get("type",""); status=request.args.get("status","")
    sql="SELECT * FROM items WHERE user_id=?"; args=[uid]
    if status=="archived": sql+=" AND archived=1"
    elif status!="all": sql+=" AND archived=0"
    if typ: sql+=" AND type=?"; args.append(typ)
    if status in ("unread","reading","read"): sql+=" AND read_status=?"; args.append(status)
    if status=="favorite": sql+=" AND favorite=1"
    if tag: sql+=" AND tags LIKE ?"; args.append(f'%"{tag}"%')
    if q: sql+=" AND (content LIKE ? OR title LIKE ? OR description LIKE ? OR text_content LIKE ? OR url LIKE ?)"; args+=[f"%{q}%"]*5
    sql+=" ORDER BY pinned DESC, created_at DESC LIMIT 500"
    return jsonify([row_json(r) for r in conn.execute(sql,args).fetchall()])

@app.route("/api/items/<int:iid>",methods=["PATCH","DELETE"])
@login_required
def item(iid):
    conn=db(); r=conn.execute("SELECT * FROM items WHERE id=? AND user_id=?",(iid,session["uid"])).fetchone()
    if not r: return jsonify(error="not found"),404
    if request.method=="DELETE":
        for f,dir_ in ((r["snapshot_file"],SNAP_DIR),(r["thumb_file"],THUMB_DIR)):
            if f and (dir_/f).exists(): (dir_/f).unlink()
        conn.execute("DELETE FROM items WHERE id=?",(iid,)); conn.commit(); return jsonify(ok=True)
    j=request.get_json(force=True); sets=[]; args=[]
    for k in ("content","title","description","read_status","pinned","favorite","archived"):
        if k in j: sets.append(f"{k}=?"); args.append(int(j[k]) if k in ("pinned","favorite","archived") else j[k])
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
    conn.execute("UPDATE items SET title=?,description=?,snapshot_file=?,thumb_file=?,image_url=?,text_content=?,reading_minutes=?,updated_at=? WHERE id=?",(e.get("title") or r["title"],e.get("description",""),e.get("snapshot_file",""),e.get("thumb_file",""),e.get("image_url",""),e.get("text",""),e.get("reading_minutes",0),now(),iid)); conn.commit()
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
    return render_template("reader.html",item=row_json(r))
@app.route("/api/stats")
@login_required
def stats():
    c=db(); uid=session["uid"]; total=c.execute("SELECT COUNT(*) n FROM items WHERE user_id=?",(uid,)).fetchone()["n"]; notes=c.execute("SELECT COUNT(*) n FROM items WHERE user_id=? AND type='note'",(uid,)).fetchone()["n"]; unread=c.execute("SELECT COUNT(*) n FROM items WHERE user_id=? AND type='bookmark' AND read_status='unread' AND archived=0",(uid,)).fetchone()["n"]; tags={}
    for r in c.execute("SELECT tags FROM items WHERE user_id=?",(uid,)):
        for t in json.loads(r["tags"] or "[]"): tags[t]=tags.get(t,0)+1
    return jsonify(total=total,notes=notes,bookmarks=total-notes,unread=unread,tags=tags)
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
    if len(data)>20_000_000: return jsonify(error="file too large (max 20MB)"),413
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

@app.route("/healthz")
def health(): return jsonify(ok=True,version="2.1.0")
if __name__=="__main__": app.run(host="0.0.0.0",port=int(os.environ.get("PORT",8000)))
