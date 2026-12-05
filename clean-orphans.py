import sqlite3, json, sys
from pathlib import Path
DATA=Path('data')
conn=sqlite3.connect(f'file:{DATA}/memoshot.db?mode=ro', uri=True)
rows=conn.execute("SELECT attachments, snapshot_file, thumb_file FROM items").fetchall()
refs={'uploads':set(), 'snapshots':set(), 'thumbnails':set()}
for atts, snap, thumb in rows:
    for a in json.loads(atts or '[]'):
        if a.get('filename'): refs['uploads'].add(Path(a['filename']).name)
    if snap: refs['snapshots'].add(Path(snap).name)
    if thumb: refs['thumbnails'].add(Path(thumb).name)
do_delete = len(sys.argv)>1 and sys.argv[1]=='delete'
total=0
for dirname, ref in refs.items():
    d=DATA/dirname
    if not d.exists(): continue
    orphans=[f for f in d.iterdir() if f.is_file() and f.name not in ref]
    size=sum(f.stat().st_size for f in orphans); total+=size
    print(f"{dirname}: orphans {len(orphans)}, {size/1024:.0f} KB")
    for f in orphans:
        print("  ", f.name, f"{f.stat().st_size/1024:.0f} KB")
        if do_delete: f.unlink()
print(("deleted, freed" if do_delete else "dry-run only, run: python3 clean-orphans.py delete"), f"total {total/1024:.0f} KB")
