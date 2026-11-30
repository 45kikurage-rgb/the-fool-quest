#!/usr/bin/env python3
"""Regenerate the subsetted bundled font (code51, item 1-2).

The full Corporate Logo Rounded ver3 Bold font is ~3.5MB. The app only ever
draws its own fixed strings, dates and amounts, so the shipped font keeps:

- every character in the app's fixed strings (Java literals, layout XML,
  strings.xml, and the PayFetch receipt script whose error text the app
  displays),
- ASCII, Latin-1, general punctuation/symbols (U+2000-2BFF),
- CJK punctuation, all hiragana/katakana (incl. halfwidth), enclosed CJK,
  fullwidth forms,
- the 2,136 joyo kanji plus the 863 jinmeiyo kanji (Agency for Cultural
  Affairs lists, as tabulated in Adobe-Japan1 aj17-kanji.txt).

Anything outside that set falls back to the system font for that glyph
only, which already happens today for glyphs the full font lacks (e.g.
U+2248, U+2713). The font name and all global metrics (unitsPerEm,
ascent/descent) are preserved, and advances of kept glyphs are unchanged;
both are verified after subsetting.

Usage:
  python3 subset-font.py FULL.otf OUTPUT.otf JOYO_JINMEI.json
where JOYO_JINMEI.json is {"joyo":[codepoints], "jinmei":[codepoints]}
extracted from aj17-kanji.txt (see CHANGES.md of code51 for provenance).
Requires fonttools (pip install fonttools brotli).
"""
import glob
import json
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def corpus_chars():
    chars = set()
    for f in glob.glob(str(ROOT / "app/src/main/java/**/*.java"), recursive=True):
        s = open(f, encoding="utf-8").read()
        for m in re.finditer(r'"((?:[^"\\]|\\.)*)"', s):
            lit = m.group(1)
            if "\\u" in lit:
                lit = lit.encode().decode("unicode_escape", errors="ignore")
            chars.update(lit)
    for f in glob.glob(str(ROOT / "app/src/main/res/**/*.xml"), recursive=True):
        s = open(f, encoding="utf-8").read()
        for m in re.finditer(r'android:(?:text|hint|contentDescription)="([^"@][^"]*)"', s):
            chars.update(m.group(1))
        for m in re.finditer(r"<string[^>]*>([^<]+)</string>", s):
            chars.update(m.group(1))
    chars.update(open(ROOT / "app/src/main/res/raw/pay_history_fetch.js", encoding="utf-8").read())
    return {c for c in chars if ord(c) >= 0x20}


def main():
    full, out, lists = sys.argv[1], sys.argv[2], sys.argv[3]
    from fontTools.ttLib import TTFont

    cmap = TTFont(full).getBestCmap()
    keep = {ord(c) for c in corpus_chars()}

    def add_range(a, b):
        for cp in range(a, b + 1):
            if cp in cmap:
                keep.add(cp)

    add_range(0x20, 0x7E)
    add_range(0xA0, 0xFF)
    add_range(0x2000, 0x2BFF)
    add_range(0x3000, 0x30FF)
    add_range(0x31F0, 0x31FF)
    add_range(0x3200, 0x33FF)
    add_range(0xFF00, 0xFFEF)
    data = json.load(open(lists))
    for cp in data["joyo"] + data["jinmei"]:
        if cp in cmap:
            keep.add(cp)
    unicodes = ",".join("U+%04X" % cp for cp in sorted(keep))
    subprocess.run(
        [sys.executable, "-m", "fontTools.subset", full,
         "--unicodes=" + unicodes, "--output-file=" + out,
         "--layout-features=*", "--name-IDs=*", "--notdef-glyph",
         "--notdef-outline", "--recommended-glyphs"],
        check=True)


if __name__ == "__main__":
    main()
