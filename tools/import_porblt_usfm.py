#!/usr/bin/env python3
"""Convert official eBible.org PORBLT USFM into verses and coherent widget passages."""
import collections, json, re, sys, zipfile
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
'justiça':('justiça','justo','verdade','retidão')}
STRUCT = re.compile(r'\\(c|v|s[1-4]|p|m|q[1-4]|li[1-4])(?:\s+([0-9]+(?:-[0-9]+)?))?')
END_SENTENCE = re.compile(r'[.!?][\"”’)]?$')

def clean_usfm(text):
    text = re.sub(r'\\f .*?\\f\\*', ' ', text, flags=re.S)
    text = re.sub(r'\\x .*?\\x\\*', ' ', text, flags=re.S)
    text = re.sub(r'\\[a-zA-Z0-9]+\\*?', ' ', text)
    text = re.sub(r'\\[|]', ' ', text)
    text = re.sub(r'\s+', ' ', text).strip()
    return text

def theme_for(text):
    low = text.lower()
    return next((name for name, words in THEMES.items() if any(w in low for w in words)), 'reflexão')

def parse_file(raw):
    s = raw.decode('utf-8-sig', errors='replace')
    match = re.search(r'\\id\s+([A-Z0-9]{3})', s)
    if not match or match.group(1) not in BOOKS:
        return []
    book = BOOKS[match.group(1)]
    events = list(STRUCT.finditer(s))
    chapters_with_headings = set()
    scan_chapter = None
    for event in events:
        kind = event.group(1)
        if kind == 'c' and event.group(2):
            scan_chapter = int(event.group(2))
        elif kind.startswith('s') and scan_chapter is not None:
            chapters_with_headings.add(scan_chapter)

    out, chapter, section_no, paragraph_no = [], None, 0, 0
    group_id, group_title = None, ''
    for i, event in enumerate(events):
        kind, arg = event.group(1), event.group(2)
        next_start = events[i + 1].start() if i + 1 < len(events) else len(s)
        if kind == 'c' and arg:
            chapter = int(arg)
            group_id, group_title = f'{book}-{chapter}-chapter', ''
            paragraph_no = 0
        elif kind.startswith('s') and chapter is not None:
            section_no += 1
            group_id = f'{book}-{chapter}-section-{section_no}'
            group_title = clean_usfm(s[event.end():next_start])
        elif kind in ('p','m') or kind.startswith('q') or kind.startswith('li'):
            if chapter is not None and chapter not in chapters_with_headings:
                paragraph_no += 1
                group_id = f'{book}-{chapter}-paragraph-{paragraph_no}'
                group_title = ''
        elif kind == 'v' and chapter is not None and arg:
            verse = int(re.match(r'(\d+)', arg).group(1))
            text = clean_usfm(s[event.end():next_start])
            text = re.sub(r'^\d+\s*', '', text).strip()
            if len(text) < 8:
                continue
            if group_id is None:
                group_id = f'{book}-{chapter}-chapter'
            out.append({
                'book': book, 'chapter': chapter, 'verse': verse, 'text': text,
                'translation': 'BLT', 'theme': theme_for(text),
                'passage_id': group_id, 'passage_title': group_title
            })
    return out

def has_independent_opening(text):
    """Conservative filter: reject verse fragments that visibly depend on prior discourse."""
    value = text.strip()
    if not value or not value[0].isupper():
        return False
    first = re.match(r'^[“"\']?([A-Za-zÀ-ÿ]+)', value)
    if not first:
        return False
    word = first.group(1).lower()
    dependent = {
        'e', 'mas', 'porque', 'pois', 'portanto', 'então', 'assim',
        'ora', 'quando', 'enquanto', 'embora', 'se', 'que', 'como',
        'contudo', 'todavia', 'porém', 'logo'
    }
    return word not in dependent

def build_passages(rows):
    """Build complete verse or verse-range units; never cut or rewrite Bible text."""
    groups = collections.OrderedDict()
    for row in rows:
        groups.setdefault(row['passage_id'], []).append(row)

    passages, seen = [], set()
    for verses in groups.values():
        for start in range(len(verses)):
            first = verses[start]
            if not has_independent_opening(first['text']):
                continue
            chosen = []
            for row in verses[start:]:
                # Do not cross a chapter or a discontinuity in verse numbering.
                if chosen and (row['chapter'] != chosen[-1]['chapter'] or
                               row['verse'] != chosen[-1]['verse'] + 1):
                    break
                chosen.append(row)
                text = ' '.join(v['text'] for v in chosen).strip()
                if len(text) > 220:
                    break
                if END_SENTENCE.search(row['text']):
                    # One verse is allowed only when it reads as a complete,
                    # independently opened thought. Longer units retain context.
                    if 45 <= len(text) <= 220:
                        last = chosen[-1]
                        start_v, end_v = first['verse'], last['verse']
                        ref = f"{first['book']} {first['chapter']}:{start_v}"
                        if end_v != start_v:
                            ref += f"-{end_v}"
                        key = (ref, text)
                        if key not in seen:
                            seen.add(key)
                            passages.append({
                                'book': first['book'], 'chapter': first['chapter'],
                                'start_verse': start_v, 'end_verse': end_v,
                                'reference': ref, 'text': text,
                                'title': first.get('passage_title', ''),
                                'theme': theme_for(text)
                            })
                    if len(text) >= 45:
                        break
    return passages

def main():
    if len(sys.argv) != 4:
        raise SystemExit('usage: import_porblt_usfm.py input.zip verses.json passages.json')
    rows = []
    with zipfile.ZipFile(sys.argv[1]) as archive:
        for name in archive.namelist():
            if name.lower().endswith(('.usfm', '.sfm')):
                rows.extend(parse_file(archive.read(name)))
    seen, unique = set(), []
    for row in rows:
        key = (row['book'], row['chapter'], row['verse'])
        if key not in seen:
            seen.add(key)
            unique.append(row)
    passages = build_passages(unique)
    Path(sys.argv[2]).parent.mkdir(parents=True, exist_ok=True)
    Path(sys.argv[2]).write_text(json.dumps(unique, ensure_ascii=False, indent=2), encoding='utf-8')
    Path(sys.argv[3]).write_text(json.dumps(passages, ensure_ascii=False, indent=2), encoding='utf-8')
    print(f'Wrote {len(unique)} verses and {len(passages)} complete passages')

if __name__ == '__main__':
    main()
