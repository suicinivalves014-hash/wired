import collections, json, sys
from pathlib import Path
rows=json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
assert rows
assert len({(r["book"],r["chapter"],r["verse"]) for r in rows})==len(rows), "duplicate references"
assert all(r["text"].strip() and "\\" not in r["text"] for r in rows), "invalid text"
assert len({r["book"] for r in rows})==27, "expected all 27 NT books"
print(f"OK: {len(rows):,} verses across 27 books")
print(collections.Counter(r["theme"] for r in rows))
