import collections, json, re, sys
from pathlib import Path

verses=json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
passages=json.loads(Path(sys.argv[2]).read_text(encoding="utf-8"))
assert verses
assert len({(r["book"],r["chapter"],r["verse"]) for r in verses})==len(verses), "duplicate references"
assert all(r["text"].strip() and "\\" not in r["text"] for r in verses), "invalid verse text"
assert len({r["book"] for r in verses})==27, "expected all 27 NT books"
assert passages, "no coherent passages were generated"
assert all(45 <= len(p["text"]) <= 170 for p in passages), "passage length outside widget limits"
assert all(re.search(r'[.!?][\"”’)]?$', p["text"]) for p in passages), "passage ends mid-sentence"
print(f"OK: {len(verses):,} verses across 27 books; {len(passages):,} complete widget passages")
print(collections.Counter(p["theme"] for p in passages))
