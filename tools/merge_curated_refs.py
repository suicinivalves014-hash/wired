#!/usr/bin/env python3
"""Merge an additional curated list of single-verse references into API curation."""
import json, sys
from pathlib import Path

if len(sys.argv) != 4:
    raise SystemExit("usage: merge_curated_refs.py api.json additional.json output.json")
api = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
extra = json.loads(Path(sys.argv[2]).read_text(encoding="utf-8"))
items = api.get("verses", [])
seen = set()
for item in items:
    if "endVerse" not in item and "end_verse" not in item:
        try:
            seen.add((item["book"], int(item["chapter"]), int(item["verse"])))
        except (KeyError, TypeError, ValueError):
            pass
added = 0
for item in extra.get("verses", []):
    key = (item["book"], int(item["chapter"]), int(item["verse"]))
    if key not in seen:
        items.append(item)
        seen.add(key)
        added += 1
api["verses"] = items
Path(sys.argv[3]).write_text(json.dumps(api, ensure_ascii=False, indent=2), encoding="utf-8")
print(f"Additional references: {len(extra.get('verses', []))}; already present in API curation: {len(extra.get('verses', [])) - added}; newly merged: {added}")
