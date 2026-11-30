#!/usr/bin/env python3
"""Checks that no text in our extension could be taken for one another bundle's patches look for.

Patch fingerprints match string constants by "contains" (Morphe's default). A string of ours containing, say,
"lat/lng: (" could make another bundle's fingerprint find a class of ours instead of Maps' -- and that bundle's patch
would then fail or change the wrong code. This collects the string filters of the other bundle's patches (its Kotlin
sources: string("...") in fingerprints) and the string constants of our compiled extension, and fails on any overlap.

Usage: tests/check_strings.py <compiled extension classes dir> <other bundle's source dir> [...]
"""
import pathlib
import re
import subprocess
import sys

classes = pathlib.Path(sys.argv[1])
theirs = set()
for root in sys.argv[2:]:
    for p in pathlib.Path(root).rglob('*.kt'):
        text = p.read_text(errors='replace')
        for m in re.finditer(r'\bstring\(\s*"((?:[^"\\]|\\.)*)"', text):
            s = m.group(1).encode().decode('unicode_escape') if '\\' in m.group(1) else m.group(1)
            if len(s) >= 4:
                theirs.add(s)
ours = {}
for cls in classes.rglob('*.class'):
    out = subprocess.run(['javap', '-v', str(cls)], capture_output=True, text=True).stdout
    for m in re.finditer(r'= String\s+#\d+\s+//\s+(.*)', out):
        ours.setdefault(m.group(1), cls.stem)
problems, notes = [], []
for s, cls in ours.items():
    for f in theirs:
        if f in s:
            # A plain word ("network", "gps") is in many classes; their fingerprints never rest on one alone.
            (notes if re.fullmatch(r'[a-z_]{1,12}', f) else problems).append(f'{cls}: "{s[:80]}" contains "{f}"')
for n in sorted(set(notes)):
    print('note ' + n)
for p in sorted(set(problems)):
    print('FAIL ' + p)
print(f'{len(ours)} strings of ours against {len(theirs)} fingerprint strings of the other bundle: {len(problems)} overlaps')
sys.exit(1 if problems else 0)
