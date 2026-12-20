#!/usr/bin/env python3
"""Convert the upstream 66-book ACF JSON into a complete offline WIRED asset."""
import json, sys
from pathlib import Path

def main():
    if len(sys.argv) != 3:
        raise SystemExit("usage: build_bible_asset.py pt_acf.json bible.json")
    books = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
    if len(books) != 66:
        raise SystemExit(f"Expected 66 books, got {len(books)}")
    normalized = []
    total = 0
    for index, book in enumerate(books):
        chapters = []
        for chapter in book.get("chapters", []):
            verses = [str(v).strip() for v in chapter]
            if not verses or any(not v for v in verses):
                raise SystemExit(f"Empty verse in {book.get('name')}")
            chapters.append(verses)
            total += len(verses)
        if not chapters:
            raise SystemExit(f"Book without chapters: {book.get('name')}")
        normalized.append({
            "id": index + 1,
            "name": book["name"],
            "abbrev": book.get("abbrev", ""),
            "testament": "OT" if index < 39 else "NT",
            "chapters": chapters
        })
    output = Path(sys.argv[2])
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(normalized, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    print(f"Offline Bible asset generated: {len(normalized)} books, {total} verses.")
if __name__ == "__main__":
    main()
