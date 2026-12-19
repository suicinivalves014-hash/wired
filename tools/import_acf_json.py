#!/usr/bin/env python3
"""Build WIRED's offline ACF verse and passage assets from the curated reference list."""
import json, re, sys
from pathlib import Path

BOOK_ABBREVS = {
    "Gn":"gn","Êx":"ex","Lv":"lv","Nm":"nm","Dt":"dt","Js":"js","Jz":"jz","Rt":"rt",
    "1Sm":"1sm","2Sm":"2sm","1Rs":"1rs","2Rs":"2rs","1Cr":"1cr","2Cr":"2cr",
    "Ne":"ne","Et":"et","Jó":"jó","Sl":"sl","Pv":"pv","Ec":"ec","Ct":"ct","Is":"is",
    "Jr":"jr","Lm":"lm","Ez":"ez","Dn":"dn","Os":"os","Jl":"jl","Am":"am","Ob":"ob",
    "Jn":"jn","Mq":"mq","Na":"na","Hc":"hc","Sf":"sf","Ag":"ag","Zc":"zc","Ml":"ml",
    "Mt":"mt","Mc":"mc","Lc":"lc","Jo":"jo","At":"atos","Rm":"rm","1Co":"1co","2Co":"2co",
    "Gl":"gl","Ef":"ef","Fp":"fp","Cl":"cl","1Ts":"1ts","2Ts":"2ts","1Tm":"1tm",
    "2Tm":"2tm","Tt":"tt","Fm":"fm","Hb":"hb","Tg":"tg","1Pe":"1pe","2Pe":"2pe",
    "1Jo":"1jo","2Jo":"2jo","3Jo":"3jo","Jd":"jd","Ap":"ap"
}
THEMES = {
    "amor": ("amor","amem","amado","caridade","compaix"),
    "fé": ("fé","crer","acreditar","confiança","confiar"),
    "esperança": ("esperança","esperar","promessa","futuro","vida eterna"),
    "sabedoria": ("sabedoria","sábio","prudência","entender","conhecimento"),
    "sofrimento": ("sofr","tribulação","aflição","dor","persegui"),
    "paz": ("paz","descanso","ansiedade","temor","medo"),
    "perdão": ("perdão","perdoar","pecado","misericórdia","graça"),
    "justiça": ("justiça","justo","verdade","retidão")
}

def theme_for(text):
    low = text.casefold()
    return next((name for name, words in THEMES.items() if any(w in low for w in words)), "reflexão")

def main():
    if len(sys.argv) != 5:
        raise SystemExit("usage: import_acf_json.py pt_acf.json curated_acf_refs.txt verses.json passages.json")
    source = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
    if len(source) != 66:
        raise SystemExit(f"Expected 66 canonical books in ACF source, found {len(source)}")
    by_abbrev = {book["abbrev"].casefold(): book for book in source}
    verses, passages, missing, seen = [], [], [], set()
    for line in Path(sys.argv[2]).read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line:
            continue
        match = re.fullmatch(r"(.+?)\s+(\d+):(\d+)", line)
        if not match:
            raise SystemExit(f"Invalid reference: {line}")
        short, chapter, verse = match.group(1), int(match.group(2)), int(match.group(3))
        abbrev = BOOK_ABBREVS.get(short)
        book = by_abbrev.get(abbrev.casefold()) if abbrev else None
        key = (abbrev, chapter, verse)
        if key in seen:
            raise SystemExit(f"Duplicate curated reference: {line}")
        seen.add(key)
        if not book or chapter < 1 or chapter > len(book["chapters"]) or verse < 1 or verse > len(book["chapters"][chapter-1].__len__()):
            missing.append(line)
            continue
        text = book["chapters"][chapter-1][verse-1].strip()
        if not text:
            missing.append(line)
            continue
        theme = theme_for(text)
        row = {"book": book["name"], "chapter": chapter, "verse": verse, "text": text,
               "translation": "ACF", "theme": theme}
        verses.append(row)
        passages.append({"book": book["name"], "chapter": chapter, "start_verse": verse,
                         "end_verse": verse, "reference": line, "text": text,
                         "title": "", "theme": theme})
    if missing:
        raise SystemExit("References missing from ACF source: " + ", ".join(missing))
    if len(verses) != 760:
        raise SystemExit(f"Expected exactly 760 curated references, found {len(verses)}")
    Path(sys.argv[3]).parent.mkdir(parents=True, exist_ok=True)
    Path(sys.argv[3]).write_text(json.dumps(verses, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    Path(sys.argv[4]).write_text(json.dumps(passages, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    print(f"ACF validated: {len(source)} books; {len(verses)} curated verses; {len(passages)} widget entries.")

if __name__ == "__main__":
    main()
