import json, sys
from pathlib import Path

verses = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
passages = json.loads(Path(sys.argv[2]).read_text(encoding="utf-8"))
assert len(verses) == 760, f"expected 760 ACF verses, found {len(verses)}"
assert len(passages) == 760, f"expected 760 widget entries, found {len(passages)}"
assert len({(r["book"], r["chapter"], r["verse"]) for r in verses}) == 760, "duplicate verse rows"
assert all(r["translation"] == "ACF" and r["text"].strip() for r in verses), "invalid ACF verse row"
assert all(p["start_verse"] == p["end_verse"] and p["text"].strip() for p in passages), "invalid widget passage"
assert {(v["book"],v["chapter"],v["verse"],v["text"]) for v in verses} == {(p["book"],p["chapter"],p["start_verse"],p["text"]) for p in passages}, "verses and widget entries differ"
print(f"OK: {len(verses)} curated ACF verses and {len(passages)} offline widget entries.")
