#!/usr/bin/env python3
"""A renamed Maps must not declare anything under Google's package name: Android refuses to install an app that
declares a permission (or provider authority) another installed app already owns -- here Google's own Maps.

Usage: tests/check_manifest.py <aapt2> <apk>...
"""
import re
import subprocess
import sys

aapt2, problems = sys.argv[1], []
for apk in sys.argv[2:]:
    tree = subprocess.run([aapt2, 'dump', 'xmltree', '--file', 'AndroidManifest.xml', apk],
                          capture_output=True, text=True).stdout
    m = re.search(r'A: package="([^"]+)"', tree)
    pkg = m.group(1) if m else '?'
    perms, auths, elem = [], [], None
    for line in tree.splitlines():
        e = re.match(r'\s*E: (\S+)', line)
        if e:
            elem = e.group(1)
            continue
        a = re.search(r'A: http://schemas.android.com/apk/res/android:(name|authorities)\(0x[0-9a-f]+\)="([^"]+)"', line)
        if a and elem == 'permission' and a.group(1) == 'name':
            perms.append(a.group(2))
        if a and elem == 'provider' and a.group(1) == 'authorities':
            auths += a.group(2).split(';')
    print(f'{apk}: package {pkg}\n  permissions: {perms}\n  authorities: {auths}')
    if pkg != 'com.google.android.apps.maps':
        for p in perms + auths:
            if p == 'com.google.android.apps.maps' or p.startswith('com.google.android.apps.maps.'):
                problems.append(f"{apk}: {pkg} still declares {p} (Google's Maps owns it: install fails)")
print('\n'.join(problems) or "manifest: nothing of Google's package left in renamed APKs")
sys.exit(1 if problems else 0)
