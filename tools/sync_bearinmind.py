#!/usr/bin/env python3
"""Copies bearinmind's Google Maps patches into this bundle (GPLv3, https://github.com/bearinmindcat/morphe-patches).

Usage: tools/sync_bearinmind.py <bearinmind checkout> <tag>

What is taken, each time anew (the copies here are replaced whole, never edited by hand):
  - patches/src/main/kotlin/org/ungoogled/patches/maps and .../shared, whole;
  - from other packages, what those import: the file declaring each imported name, and in turn the files of its
    package declaring the names it uses without an import;
  - extensions/extension (the Maps extension, with its compile-only stub), whole.
Writes vendor/bearinmind.txt with the tag and the commit. Prints "changed" when anything differs from before.
"""
import filecmp
import pathlib
import re
import shutil
import subprocess
import sys

SRC = pathlib.Path(sys.argv[1]).resolve()
TAG = sys.argv[2]
DST = pathlib.Path(__file__).resolve().parent.parent
PKG = 'patches/src/main/kotlin/org/ungoogled/patches'
ROOTS = ['maps', 'shared']
PATCH = re.compile(r'\b(bytecodePatch|resourcePatch|rawResourcePatch)\s*\(')
IMPORT = re.compile(r'^import\s+org\.ungoogled\.patches\.([\w.]+?)(?:\s+as\s+\w+)?\s*$', re.M)

src_pkg = SRC / PKG


def is_patch_file(f):
    return bool(PATCH.search(f.read_text(errors='replace')))


def declares(f, name):
    text = f.read_text(errors='replace')
    return re.search(r'(?m)^\s*(?:(?:private|internal|public|inline|const|data|sealed|enum|abstract|open)\s+)*'
                     r'(?:fun\s+(?:<[^>]*>\s*)?(?:[\w.<>?, ]+\.)?|val\s+(?:[\w.<>?, ]+\.)?|var\s+|class\s+|object\s+|interface\s+|typealias\s+)'
                     + re.escape(name) + r'\b', text) is not None


# Top-level names other files can use (a private one is its file's own).
DECL = re.compile(r'(?m)^(?!private\b)(?:(?:internal|public|inline|const|data|sealed|enum|abstract|open|annotation)\s+)*'
                  r'(?:fun\s+(?:<[^>]*>\s*)?(?:[\w.<>?, ]+\.)?|val\s+(?:[\w.<>?, ]+\.)?|var\s+|class\s+|object\s+|interface\s+|typealias\s+)(\w+)')
WORD = re.compile(r'\b[A-Za-z_]\w*\b')
_decls = {}


def decls(f):
    if f not in _decls:
        _decls[f] = set(DECL.findall(f.read_text(errors='replace')))
    return _decls[f]


def in_roots(p):
    return any(str(p).startswith(str(src_pkg / r) + '/') for r in ROOTS)


chosen = set()
for root in ROOTS:
    chosen |= {p for p in (src_pkg / root).rglob('*.kt')}
todo = list(chosen)
while todo:
    f = todo.pop()
    text = f.read_text(errors='replace')
    wanted = []
    for imp in IMPORT.findall(text):
        parts = imp.split('.')
        # The longest prefix that is a package directory; the rest is the name imported (or *).
        for n in range(len(parts), 0, -1):
            d = src_pkg.joinpath(*parts[:n])
            if d.is_dir():
                break
        else:
            continue
        rest = parts[n:]
        if not rest:
            continue
        files = sorted(d.glob('*.kt'))
        wanted += files if rest[0] == '*' else [p for p in files if rest[0] in decls(p)]
    if not in_roots(f):
        # Names of its own package it uses without an import: the files declaring them.
        words = set(WORD.findall(text))
        wanted += [p for p in sorted(f.parent.glob('*.kt')) if p != f and decls(p) & words]
    for p in wanted:
        if p not in chosen:
            if is_patch_file(p) and not in_roots(p):
                print(f'note: {p.relative_to(src_pkg)} declares patches')
            chosen.add(p)
            todo.append(p)


def tree(base, files):
    return {str(p.relative_to(base)): p for p in files}


def copy_set(src_base, dst_base, files):
    """Replaces dst_base with exactly [files] (relative to src_base). Returns whether anything differed."""
    want = tree(src_base, files)
    have = tree(dst_base, [p for p in dst_base.rglob('*') if p.is_file()]) if dst_base.exists() else {}
    changed = set(want) != set(have) or any(not filecmp.cmp(want[k], have[k], shallow=False) for k in want)
    if changed:
        shutil.rmtree(dst_base, ignore_errors=True)
        for rel, p in want.items():
            out = dst_base / rel
            out.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(p, out)
    return changed


changed = copy_set(src_pkg, DST / PKG, chosen)
ext_src = SRC / 'extensions/extension'
ext_files = [p for p in ext_src.rglob('*') if p.is_file() and 'build' not in p.relative_to(ext_src).parts
             and '.gradle' not in p.relative_to(ext_src).parts]
changed |= copy_set(ext_src, DST / 'extensions/extension', ext_files)

commit = subprocess.run(['git', '-C', str(SRC), 'rev-parse', 'HEAD'], capture_output=True, text=True).stdout.strip()
info = DST / 'vendor/bearinmind.txt'
info.parent.mkdir(exist_ok=True)
text = (f'bearinmind patches {TAG} ({commit})\n'
        'Source: https://github.com/bearinmindcat/morphe-patches -- GPLv3, by bearinmindcat.\n'
        'Copied by tools/sync_bearinmind.py: patches/src/main/kotlin/org/ungoogled/patches/{maps,shared} (and what they '
        'import), extensions/extension. Not edited here.\n')
old = info.read_text() if info.exists() else ''
if old.splitlines()[:1] != text.splitlines()[:1]:
    info.write_text(text)
    changed = True
print(f'{len(chosen)} patch files, {len(ext_files)} extension files')
print('changed' if changed else 'unchanged')
