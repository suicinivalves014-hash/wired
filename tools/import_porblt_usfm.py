#!/usr/bin/env python3
"""Convert the official eBible.org PORBLT USFM ZIP into verses.json."""
import json, re, sys, zipfile
from pathlib import Path

BOOKS = {
'MAT':'Mateus','MRK':'Marcos','LUK':'Lucas','JHN':'João','ACT':'Atos','ROM':'Romanos',
'1CO':'1 Coríntios','2CO':'2 Coríntios','GAL':'Gálatas','EPH':'Efésios','PHP':'Filipenses',
'COL':'Colossenses','1TH':'1 Tessalonicenses','2TH':'2 Tessalonicenses','1TI':'1 Timóteo',
'2TI':'2 Timóteo','TIT':'Tito','PHM':'Filemom','HEB':'Hebreus','JAS':'Tiago','1PE':'1 Pedro',
'2PE':'2 Pedro','1JN':'1 João','2JN':'2 João','3JN':'3 João','JUD':'Judas','REV':'Apocalipse'}
THEMES = {
'amor':('amor','amem','amado','caridade','compaix'),
'fé':('fé','crer','acreditar','confiança','confiar'),
'esperança':('esperança','esperar','promessa','futuro','vida eterna'),
'sabedoria':('sabedoria','sabio','prudência','entender','conhecimento'),
'sofrimento':('sofr','tribulação','aflição','dor','persegui'),
'paz':('paz','descanso','ansiedade','temor','medo'),
'perdão':('perdão','perdoar','pecado','misericórdia','graça'),
'justiça':('justiça','justo','verdade','retidão','mundo')}

def clean_usfm(text):
    text = re.sub(r'\\f .*?\\f\*', ' ', text, flags=re.S)
    text = re.sub(r'\\x .*?\\x\*', ' ', text, flags=re.S)
    text = re.sub(r'\\[a-zA-Z0-9]+\*?', ' ', text)
    text = re.sub(r'\|', ' ', text)
    return re.sub(r'\s+', ' ', text).strip()

def theme_for(text):
    low = text.lower()
    return next((name for name, words in THEMES.items() if any(w in low for w in words)), 'reflexão')

def parse_file(raw):
    s = raw.decode('utf-8-sig', errors='replace')
    match = re.search(r'\\id\s+([A-Z0-9]{3})', s)
    if not match or match.group(1) not in BOOKS:
        return []
    book = BOOKS[match.group(1)]
    tokens = list(re.finditer(r'\\c\s+(\d+)|\\v\s+(\d+(?:-\d+)?)\s*', s))
    out = []
    chapter = None
    for i, marker in enumerate(tokens):
        if marker.group(1):
            chapter = int(marker.group(1))
            continue
        if chapter is None:
            continue
        verse = int(re.match(r'(\d+)', marker.group(2)).group(1))
        end = tokens[i + 1].start() if i + 1 < len(tokens) else len(s)
        text = clean_usfm(s[marker.end():end])
        text = re.sub(r'^\d+\s*', '', text)
        if len(text) < 8:
            continue
        out.append({
            'book': book, 'chapter': chapter, 'verse': verse,
            'text': text, 'translation': 'BLT', 'theme': theme_for(text)
        })
    return out

def main():
    if len(sys.argv) != 3:
        raise SystemExit('usage: import_porblt_usfm.py input.zip output.json')
    rows = []
    with zipfile.ZipFile(sys.argv[1]) as archive:
        for name in archive.namelist():
            if name.lower().endswith(('.usfm', '.sfm')):
                rows.extend(parse_file(archive.read(name)))
    seen = set()
    unique = []
    for row in rows:
        key = (row['book'], row['chapter'], row['verse'])
        if key not in seen:
            seen.add(key)
            unique.append(row)
    Path(sys.argv[2]).parent.mkdir(parents=True, exist_ok=True)
    Path(sys.argv[2]).write_text(json.dumps(unique, ensure_ascii=False, indent=2), encoding='utf-8')
    print(f'Wrote {len(unique)} verses')

if __name__ == '__main__':
    main()
