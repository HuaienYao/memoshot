import os, re, json, hashlib, gzip, time, secrets, math
from datetime import datetime, timezone
from pathlib import Path
from functools import wraps
import sqlite3
import requests
from bs4 import BeautifulSoup
from flask import Flask, request, jsonify, g, send_from_directory, render_template, session, redirect, abort, Response

BASE = Path(__file__).parent
DATA = Path(os.environ.get("DATA_DIR", "/data"))
DATA.mkdir(parents=True, exist_ok=True)
SNAP_DIR = DATA / "snapshots"; SNAP_DIR.mkdir(exist_ok=True)
DB = DATA / "memoshot.db"
ADMIN_PASSWORD = os.environ.get("MEMOSHOT_PASSWORD", "")  # empty = no login
app = Flask(__name__, static_folder="static", template_folder="templates")
app.secret_key = os.environ.get("MEMOSHOT_SECRET", secrets.token_hex(32))
HEADERS = {"User-Agent": "Mozilla/5.0 (compatible; MemoShot/1.0; +https://github.com/memoshot)"}

def db():
    if "db" not in g:
        g.db = sqlite3.connect(DB); g.db.row_factory = sqlite3.Row
        g.db.execute("""CREATE TABLE IF NOT EXISTS items(
          id INTEGER PRIMARY KEY AUTOINCREMENT, type TEXT NOT NULL CHECK(type IN ('note','bookmark')),
          content TEXT DEFAULT '', url TEXT DEFAULT '', title TEXT DEFAULT '', description TEXT DEFAULT '',
          snapshot_file TEXT DEFAULT '', text_content TEXT DEFAULT '', reading_minutes INTEGER DEFAULT 0,
          read_status TEXT DEFAULT 'unread', pinned INTEGER DEFAULT 0, favorite INTEGER DEFAULT 0, archived INTEGER DEFAULT 0,
          tags TEXT DEFAULT '[]', created_at TEXT NOT NULL, updated_at TEXT NOT NULL)""")
        g.db.commit()
    return g.db
@app.teardown_appcontext
def close_db(e=None):
    d=g.pop("db",None)
    if d: d.close()
def now(): return datetime.now(timezone.utc).isoformat()
def extract_tags(text):
    return sorted(set(re.findall(r"#([\w\u4e00-\u9fff\-]+)", text or "")))
def row_json(r):
    d=dict(r); d["tags"]=json.loads(d.get("tags") or "[]"); d["pinned"]=bool(d["pinned"]); d["favorite"]=bool(d["favorite"]); d["archived"]=bool(d["archived"]); return d

def login_required(f):
    @wraps(f)
    def w(*a,**k):
        if ADMIN_PASSWORD and not session.get("authed"):
            if request.path.startswith("/api/"): return jsonify(error="login required"),401
            return redirect("/login")
        return f(*a,**k)
    return w

def fetch_snapshot(url):
    """Fetch page, extract readable article, build a self-contained offline snapshot HTML."""
    try:
        resp = requests.get(url, headers=HEADERS, timeout=20); resp.raise_for_status()
        resp.encoding = resp.apparent_encoding or resp.encoding
        html = resp.text
    except Exception as e:
        return {"title":"","description":"","text":"","snapshot_file":"","error":str(e)}
    soup = BeautifulSoup(html, "lxml")
    title = (soup.title.string.strip() if soup.title and soup.title.string else "")
    desc = ""
    m = soup.find("meta", attrs={"name":"description"}) or soup.find("meta", attrs={"property":"og:description"})
    if m and m.get("content"): desc = m["content"].strip()
    ogt = soup.find("meta", attrs={"property":"og:title"})
    if ogt and ogt.get("content"): title = ogt["content"].strip()
    # main content heuristic: article > main > longest div
    for t in soup(["script","style","nav","header","footer","iframe","noscript","form","aside"]): t.decompose()
    candidate = soup.find("article") or soup.find("main") or soup.body or soup
    text = candidate.get_text("\n", strip=True) if candidate else ""
    text = re.sub(r"\n{3,}", "\n\n", text)[:100000]
    minutes = max(1, math.ceil(len(text)/400)) if text else 0
    # build clean snapshot
    body_html = str(candidate) if candidate else ""
    snap_html = f"""<!doctype html><html lang="zh"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>{title}</title><style>body{{font-family:system-ui,sans-serif;max-width:760px;margin:0 auto;padding:20px;line-height:1.75;color:#222}}img{{max-width:100%;height:auto}}a{{color:#0b6bcb}}pre{{overflow:auto;background:#f4f4f4;padding:12px}}</style></head><body><p><a href="{url}">原文链接</a> · MemoShot 快照 {datetime.now().strftime('%Y-%m-%d %H:%M')}</p><h1>{title}</h1>{body_html}</body></html>"""
    fid = hashlib.sha256((url+str(time.time())).encode()).hexdigest()[:24]+".html.gz"
    with gzip.open(SNAP_DIR/fid,"wt",encoding="utf-8") as f: f.write(snap_html)
    return {"title":title,"description":desc,"text":text,"snapshot_file":fid,"reading_minutes":minutes,"error":""}

@app.route("/login", methods=["GET","POST"])
def login():
    if not ADMIN_PASSWORD: return redirect("/")
    if request.method=="POST":
        if request.form.get("password")==ADMIN_PASSWORD: session["authed"]=True; return redirect("/")
        return "密码错误",401
    return '<meta name="viewport" content="width=device-width,initial-scale=1"><form method="post" style="max-width:320px;margin:15vh auto;font-family:system-ui"><h2>📸 MemoShot</h2><input type="password" name="password" placeholder="密码" style="width:100%;padding:12px"><button style="width:100%;padding:12px;margin-top:10px">登录</button></form>'

@app.route("/")
@login_required
def index(): return render_template("index.html")

@app.route("/manifest.json")
def manifest(): return send_from_directory("static","manifest.json", mimetype="application/manifest+json")
@app.route("/sw.js")
def sw(): return send_from_directory("static","sw.js", mimetype="application/javascript")

@app.route("/api/items", methods=["GET","POST"])
@login_required
def items():
    conn=db()
    if request.method=="POST":
        j=request.get_json(force=True); typ=j.get("type","note")
        tags=extract_tags(j.get("content",""))+extract_tags(j.get("title",""))
        extra={}
        if typ=="bookmark":
            url=j.get("url","").strip()
            if not url: return jsonify(error="url required"),400
            if j.get("fetch", True): extra=fetch_snapshot(url)
            title=j.get("title") or extra.get("title",""); desc=j.get("description") or extra.get("description","")
            cur=conn.execute("INSERT INTO items(type,content,url,title,description,snapshot_file,text_content,reading_minutes,tags,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                (typ,j.get("content",""),url,title,desc,extra.get("snapshot_file",""),extra.get("text",""),extra.get("reading_minutes",0),json.dumps(sorted(set(tags))),now(),now()))
        else:
            cur=conn.execute("INSERT INTO items(type,content,tags,created_at,updated_at) VALUES(?,?,?,?,?)",(typ,j.get("content",""),json.dumps(sorted(set(tags))),now(),now()))
        conn.commit(); return jsonify(row_json(conn.execute("SELECT * FROM items WHERE id=?",(cur.lastrowid,)).fetchone())),201
    q=request.args.get("q",""); tag=request.args.get("tag",""); typ=request.args.get("type",""); status=request.args.get("status","")
    sql="SELECT * FROM items WHERE 1=1"; args=[]
    if status=="archived": sql+=" AND archived=1"
    elif status!="all": sql+=" AND archived=0"
    if typ: sql+=" AND type=?"; args.append(typ)
    if status in ("unread","reading","read"): sql+=" AND read_status=?"; args.append(status)
    if status=="favorite": sql+=" AND favorite=1"
    if tag: sql+=" AND tags LIKE ?"; args.append(f'%"{tag}"%')
    if q: sql+=" AND (content LIKE ? OR title LIKE ? OR description LIKE ? OR text_content LIKE ? OR url LIKE ?)"; args+= [f"%{q}%"]*5
    sql+=" ORDER BY pinned DESC, created_at DESC LIMIT 500"
    return jsonify([row_json(r) for r in conn.execute(sql,args).fetchall()])

@app.route("/api/items/<int:iid>", methods=["PATCH","DELETE"])
@login_required
def item(iid):
    conn=db(); r=conn.execute("SELECT * FROM items WHERE id=?",(iid,)).fetchone()
    if not r: return jsonify(error="not found"),404
    if request.method=="DELETE":
        if r["snapshot_file"] and (SNAP_DIR/r["snapshot_file"]).exists(): (SNAP_DIR/r["snapshot_file"]).unlink()
        conn.execute("DELETE FROM items WHERE id=?",(iid,)); conn.commit(); return jsonify(ok=True)
    j=request.get_json(force=True); allowed=["content","title","description","read_status","pinned","favorite","archived"]
    sets=[]; args=[]
    for k in allowed:
        if k in j: sets.append(f"{k}=?"); args.append(int(j[k]) if k in ("pinned","favorite","archived") else j[k])
    if "content" in j: sets.append("tags=?"); args.append(json.dumps(extract_tags(j["content"])))
    sets.append("updated_at=?"); args.append(now()); args.append(iid)
    conn.execute(f"UPDATE items SET {','.join(sets)} WHERE id=?",args); conn.commit()
    return jsonify(row_json(conn.execute("SELECT * FROM items WHERE id=?",(iid,)).fetchone()))

@app.route("/api/items/<int:iid>/refetch")
@login_required
def refetch(iid):
    conn=db(); r=conn.execute("SELECT * FROM items WHERE id=?",(iid,)).fetchone()
    if not r or r["type"]!="bookmark": return jsonify(error="not a bookmark"),400
    extra=fetch_snapshot(r["url"])
    conn.execute("UPDATE items SET title=?,description=?,snapshot_file=?,text_content=?,reading_minutes=?,updated_at=? WHERE id=?",(extra.get("title") or r["title"],extra.get("description",""),extra.get("snapshot_file",""),extra.get("text",""),extra.get("reading_minutes",0),now(),iid)); conn.commit()
    return jsonify(row_json(conn.execute("SELECT * FROM items WHERE id=?",(iid,)).fetchone()))

@app.route("/snapshot/<int:iid>")
@login_required
def snapshot(iid):
    r=db().execute("SELECT * FROM items WHERE id=?",(iid,)).fetchone()
    if not r or not r["snapshot_file"]: abort(404)
    p=SNAP_DIR/r["snapshot_file"]
    if not p.exists(): abort(404)
    with gzip.open(p,"rt",encoding="utf-8") as f: html=f.read()
    return Response(html, mimetype="text/html", headers={"Cache-Control":"public, max-age=31536000"})

@app.route("/reader/<int:iid>")
@login_required
def reader(iid):
    r=db().execute("SELECT * FROM items WHERE id=?",(iid,)).fetchone()
    if not r: abort(404)
    return render_template("reader.html", item=row_json(r))

@app.route("/api/stats")
@login_required
def stats():
    c=db(); total=c.execute("SELECT COUNT(*) n FROM items").fetchone()["n"]
    notes=c.execute("SELECT COUNT(*) n FROM items WHERE type='note'").fetchone()["n"]
    unread=c.execute("SELECT COUNT(*) n FROM items WHERE type='bookmark' AND read_status='unread' AND archived=0").fetchone()["n"]
    tags={}
    for r in c.execute("SELECT tags FROM items"): 
        for t in json.loads(r["tags"] or "[]"): tags[t]=tags.get(t,0)+1
    return jsonify(total=total,notes=notes,bookmarks=total-notes,unread=unread,tags=tags)

@app.route("/api/export")
@login_required
def export():
    return jsonify([row_json(r) for r in db().execute("SELECT * FROM items ORDER BY created_at").fetchall()])

@app.route("/api/import", methods=["POST"])
@login_required
def imp():
    data=request.get_json(force=True); conn=db(); n=0
    for j in data:
        conn.execute("INSERT INTO items(type,content,url,title,description,text_content,reading_minutes,read_status,tags,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
          (j.get("type","note"),j.get("content",""),j.get("url",""),j.get("title",""),j.get("description",""),j.get("text_content",""),j.get("reading_minutes",0),j.get("read_status","unread"),json.dumps(j.get("tags",[])),j.get("created_at",now()),now())); n+=1
    conn.commit(); return jsonify(imported=n)

@app.route("/share-target", methods=["GET"])
@login_required
def share_target():
    # Android / PWA Web Share Target: /share-target?url=..&title=..&text=..
    url=request.args.get("url") or request.args.get("text",""); title=request.args.get("title","")
    return redirect(f"/?share_url={requests.utils.quote(url)}&share_title={requests.utils.quote(title)}")

@app.route("/healthz")
def health(): return jsonify(ok=True, version="1.0.0")

if __name__=="__main__": app.run(host="0.0.0.0", port=int(os.environ.get("PORT",8000)))
