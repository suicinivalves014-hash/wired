#!/usr/bin/env python3
"""Import reference-only Top Verses rankings for the 27 New Testament books."""
import html
import urllib.error
import json
import re
import sys
import time
from html.parser import HTMLParser
from urllib.request import Request, urlopen

BOOKS = {
    "Matthew":"MAT","Mark":"MRK","Luke":"LUK","John":"JHN","Acts":"ACT",
    "Romans":"ROM","1 Corinthians":"1CO","2 Corinthians":"2CO","Galatians":"GAL",
    "Ephesians":"EPH","Philippians":"PHP","Colossians":"COL",
    "1 Thessalonians":"1TH","2 Thessalonians":"2TH","1 Timothy":"1TI",
    "2 Timothy":"2TI","Titus":"TIT","Philemon":"PHM","Hebrews":"HEB",
    "James":"JAS","1 Peter":"1PE","2 Peter":"2PE","1 John":"1JN",
    "2 John":"2JN","3 John":"3JN","Jude":"JUD","Revelation":"REV"
}
REF = re.compile(r"^(.+?)\s+(\d+):(\d+)$", re.I)

class Anchors(HTMLParser):
    def __init__(self):
        super().__init__()
        self.active = False
        self.parts = []
        self.refs = []
    def handle_starttag(self, tag, attrs):
        if tag.lower() == "a":
            self.active = True
            self.parts = []
    def handle_data(self, data):
        if self.active:
            self.parts.append(data)
    def handle_endtag(self, tag):
        if tag.lower() == "a" and self.active:
            label = " ".join("".join(self.parts).split())
            m = REF.match(label)
            if m and m.group(1) in BOOKS:
                self.refs.append({"book": BOOKS[m.group(1)], "chapter": int(m.group(2)), "verse": int(m.group(3))})
            self.active = False

def main():
    out = {}
    for name, code in BOOKS.items():
        url = "https://www.topverses.com/bible/" + name.replace(" ", "%20").lower()
        req = Request(url, headers={
            "User-Agent":"Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
            "Accept":"text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Accept-Language":"en-US,en;q=0.9",
            "Referer":"https://www.topverses.com/"
        })
        for attempt in range(3):
            try:
                with urlopen(req, timeout=30) as response:
                    page = response.read().decode("utf-8", "replace")
                break
            except urllib.error.HTTPError as error:
                if error.code != 403 or attempt == 2:
                    raise
                time.sleep(2 ** attempt)
        parser = Anchors()
        parser.feed(page)
        for item in parser.refs:
            key = (item["book"], item["chapter"], item["verse"])
            out[key] = {"book":item["book"],"chapter":item["chapter"],"verse":item["verse"],"source":"Top Verses"}
        time.sleep(0.15)
    result = sorted(out.values(), key=lambda x:(x["book"],x["chapter"],x["verse"]))
    with open(sys.argv[1], "w", encoding="utf-8") as f:
        json.dump({"source":"Top Verses","verses":result}, f, ensure_ascii=False, indent=2)
    print(f"Top Verses: imported {len(result)} unique New Testament references across 27 books")

if __name__ == "__main__":
    main()
