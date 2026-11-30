#!/usr/bin/env python3
"""Checks that the patch and the extension fit together, before anything is patched.

The patch (patches/src/main/kotlin/io/github/tro123n/blitzer/patches) rewrites stub methods of the extension and puts
calls into the extension's classes in Maps' code. A rename or a changed signature on one side only would make Maps
throw NoSuchMethodError or IllegalAccessError at runtime. This reads the patch sources, then the compiled extension
(javap), and checks:

  - every stub replaced (replaceStub) is the only method of its name in its class, static, and the replacement has the
    parameter and return types the extension's own callers use;
  - every call the patch puts into Maps' code goes to a public static method of a public class, with that descriptor.

Usage: tests/check_stubs.py <compiled extension classes dir>
"""
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
SRC = ROOT / 'patches/src/main/kotlin/io/github/tro123n/blitzer/patches'
PKG = 'io.github.tro123n.blitzer'
# Stubs whose replacement returns a type of Maps' (no caller of ours sees it): only parameters are compared.
MAPS_TYPED_RETURN = {('Steer', 'viasIterator')}

classes_dir = sys.argv[1] if len(sys.argv) > 1 else str(ROOT / 'build/tests/main')
sources = {p.name: p.read_text() for p in SRC.glob('*.kt')}
shared = sources['Shared.kt']
consts = {m.group(1): m.group(2) for m in re.finditer(r'internal const val (\w+) = "\$\{PKG\}(\w+);"', shared)}


def java_type(t):
    prim = {'I': 'int', 'J': 'long', 'D': 'double', 'Z': 'boolean', 'F': 'float', 'V': 'void', 'B': 'byte', 'S': 'short', 'C': 'char'}
    dims = 0
    while t.startswith('['):
        dims += 1
        t = t[1:]
    base = prim.get(t) or t[1:-1].replace('/', '.')
    return base + '[]' * dims


def split_descriptor_params(s):
    out, i = [], 0
    while i < len(s):
        j = i
        while s[j] == '[':
            j += 1
        if s[j] == 'L':
            j = s.index(';', j)
        out.append(s[i:j + 1])
        i = j + 1
    return out


javap_cache = {}


def methods_of(cls):
    """{name: [(access words, descriptor)]} and the class's access words, from javap."""
    if cls in javap_cache:
        return javap_cache[cls]
    r = subprocess.run(['javap', '-p', '-s', '-cp', classes_dir, f'{PKG}.{cls}'], capture_output=True, text=True)
    if r.returncode != 0:
        javap_cache[cls] = (None, None)
        return javap_cache[cls]
    lines = [l for l in r.stdout.splitlines() if not l.startswith('Picked up') and not l.startswith('Compiled from')]
    header = lines[0]
    out = {}
    for k, line in enumerate(lines):
        m = re.match(r'\s+((?:\w+ )*)[\w.$\[\]<>, ?]+ (\w+)\((.*)\);$', line)
        if not m or k + 1 >= len(lines) or 'descriptor:' not in lines[k + 1]:
            continue
        desc = lines[k + 1].split('descriptor:')[1].strip()
        out.setdefault(m.group(2), []).append((m.group(1).split(), desc))
    javap_cache[cls] = (header, out)
    return javap_cache[cls]


problems = []
checked = 0

# ---- replaced stubs -------------------------------------------------------------------------------------------------
stub_spans = []
for name, text in sources.items():
    for m in re.finditer(r'replaceStub\(\s*(\w+),\s*"(\w+)",\s*(emptyList\(\)|listOf\(([^)]*)\)),\s*("([^"]*)"|[\w.]+)', text):
        const, stub = m.group(1), m.group(2)
        cls = consts.get(const)
        if cls is None:
            problems.append(f'{name}: replaceStub on unknown class constant {const}')
            continue
        names = {'string': 'Ljava/lang/String;', 'IMMUTABLE_LIST': 'Lcom/google/common/collect/ImmutableList;'}
        params = [names.get(p.strip(), p.strip().strip('"')) for p in (m.group(4) or '').split(',') if p.strip()]
        ret = m.group(6)
        # The stub's smali: from here to the end of the call (the next line holding only ")").
        end = text.find('\n    )', m.end())
        stub_spans.append((name, m.start(), end if end > 0 else m.end() + 4000, cls))
        header, methods = methods_of(cls)
        checked += 1
        if methods is None:
            problems.append(f'{name}: {cls} not found for stub {stub}')
            continue
        found = methods.get(stub, [])
        if len(found) != 1:
            problems.append(f'{name}: {cls}.{stub} must be the only method of that name (found {len(found)})')
            continue
        access, desc = found[0]
        if 'static' not in access:
            problems.append(f'{name}: {cls}.{stub} is not static')
        jparams = split_descriptor_params(desc[1:desc.index(')')])
        jret = desc[desc.index(')') + 1:]
        if params != jparams:
            problems.append(f'{name}: {cls}.{stub} takes {jparams} in the extension, the patch writes {params}')
        if ret is not None and ret != jret and (cls, stub) not in MAPS_TYPED_RETURN:
            problems.append(f'{name}: {cls}.{stub} returns {jret} in the extension, the patch writes {ret}')
        if ret is None and (cls, stub) not in MAPS_TYPED_RETURN:
            problems.append(f'{name}: {cls}.{stub}: the patch writes a return type of Maps\' ({m.group(5)}), not allowed here')


def inside_stub(name, pos, cls):
    return any(n == name and a <= pos <= b and c == cls for n, a, b, c in stub_spans)


# ---- calls into the extension -------------------------------------------------------------------------------------
call = re.compile(r'(?:\$(\w+)|\$\{PKG\}(\w+);)->(\w+)\(([^)]*)\)([\w/$;\[]+?)(?=[\s"\\]|$)', re.M)
for name, text in sources.items():
    for m in call.finditer(text):
        cls = consts.get(m.group(1)) if m.group(1) else m.group(2)
        if cls is None:
            continue   # a call into Maps' own classes
        method, params, ret = m.group(3), m.group(4).replace(' ', ''), m.group(5)
        header, methods = methods_of(cls)
        checked += 1
        if methods is None:
            problems.append(f'{name}: call into unknown class {cls}.{method}')
            continue
        desc = f'({params}){ret}'
        if '$' in desc:
            # Written against a type of Maps', found at patch time (a stub the patch rewrites): by name only.
            matches = [a for a, d in methods.get(method, [])]
            if len(matches) != 1:
                problems.append(f'{name}: {cls}.{method} must be the one method of that name (found {len(matches)})')
                continue
        else:
            matches = [a for a, d in methods.get(method, []) if d == desc]
        if not matches:
            problems.append(f'{name}: {cls}.{method}{desc} does not exist (the extension has {[d for _, d in methods.get(method, [])]})')
            continue
        if 'static' not in matches[0]:
            problems.append(f'{name}: {cls}.{method} is not static')
        if not inside_stub(name, m.start(), cls):
            if 'public' not in matches[0]:
                problems.append(f'{name}: {cls}.{method} is called from Maps\' code but is not public')
            if not header.startswith('public '):
                problems.append(f'{name}: {cls} is called from Maps\' code but is not a public class')

# Calls whose method name the patch puts together at patch time (mapCamera$slot, $ROUTE->$to).
EXTRA_CALLS = [('BlitzerView', f'mapCamera{i}', '(Ljava/lang/Object;)V') for i in range(3)] + [
    ('BlitzerRoute', 'stretches', '(Ljava/util/List;Ljava/lang/Object;)Ljava/util/List;'),
    ('BlitzerRoute', 'segments', '(Ljava/util/List;Ljava/lang/Object;)Ljava/util/List;'),
]
for cls, method, desc in EXTRA_CALLS:
    header, methods = methods_of(cls)
    checked += 1
    matches = [a for a, d in (methods or {}).get(method, []) if d == desc]
    if not matches or 'public' not in matches[0] or 'static' not in matches[0] or not header.startswith('public '):
        problems.append(f'{cls}.{method}{desc} must exist, public static in a public class')

for p in problems:
    print('FAIL ' + p)
print(f'{checked} stubs and calls checked, {len(problems)} problems')
sys.exit(1 if problems else 0)
