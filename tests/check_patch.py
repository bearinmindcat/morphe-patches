#!/usr/bin/env python3
"""Checks the patching runs of tests/patch_test.sh.

For every Maps APKM:
  - ours: the patch applies, and on the reference version (REFERENCE, a part of the APKM's file name) every hook of it
    finds its place in Maps' code; on other versions missing hooks are reported, not failed (each is optional);
  - both and both-rev (bearinmind's bundle and ours, in either class loader order): ours applies with the same hooks as
    alone, and every bearinmind patch that applies alone applies together with ours too;
  - seq (ours on bearinmind's finished APK): ours applies with the same hooks as alone.
Writes a summary in Markdown to SUMMARY (the GitHub step summary) when set.

Usage: tests/check_patch.py <OUT_DIR>
"""
import json
import os
import pathlib
import re
import sys

OURS = 'Blitzer.de Morphe patch'
REFERENCE = os.environ.get('REFERENCE', '26.44.06')
out_dir = pathlib.Path(sys.argv[1])
problems, lines = [], []


def load(d, run):
    j, log = d / f'{run}.json', d / f'{run}.log'
    if not j.exists():
        return None, log.read_text(errors='replace') if log.exists() else ''
    try:
        return json.loads(j.read_text()), log.read_text(errors='replace') if log.exists() else ''
    except ValueError:
        return None, log.read_text(errors='replace') if log.exists() else ''


def hooks(log):
    return dict(re.findall(r'Blitzer\.de: hook (\w+): (ok|not found[^\n]*)', log))


def applied(result):
    return set(result.get('appliedPatches') or []) if result else set()


def failed(result):
    return {f.get('name'): f.get('error', '') for f in (result.get('failedPatches') or [])} if result else {}


for d in sorted(p for p in out_dir.iterdir() if p.is_dir()):
    ref = REFERENCE in d.name
    lines.append(f'### {d.name}' + (' (reference)' if ref else ''))
    ours, ours_log = load(d, 'ours')
    if ours is None:
        problems.append(f'{d.name}: ours: no report ({ours_log.strip().splitlines()[-1:] if ours_log else "no log"})')
        continue
    our_hooks = hooks(ours_log)
    # bearinmind's Maps patches come with this bundle: one of theirs failing on some version is theirs to fix, ours must apply.
    if OURS not in applied(ours):
        problems.append(f'{d.name}: ours: not applied: {failed(ours).get(OURS) or ours.get("failureReason")}')
    lines.append(f'- in all: {len(applied(ours))} applied, {len(failed(ours))} failed'
                 + (f' ({", ".join(sorted(failed(ours)))})' if failed(ours) else ''))
    missing = {k: v for k, v in our_hooks.items() if v != 'ok'}
    lines.append(f'- ours: {"applied" if OURS in applied(ours) else "NOT applied"}, hooks '
                 + ', '.join(f'{k} {"✅" if v == "ok" else "❌"}' for k, v in our_hooks.items()))
    if not our_hooks:
        problems.append(f'{d.name}: ours: no hook report in the log')
    for k, v in missing.items():
        lines.append(f'  - {k}: {v}')
        if ref:
            problems.append(f'{d.name}: hook {k} {v}')
    theirs, _ = load(d, 'theirs')
    if theirs is None:
        lines.append('- theirs: not run')
        continue
    lines.append(f'- bearinmind alone: {len(applied(theirs))} applied, {len(failed(theirs))} failed'
                 + (f' ({", ".join(sorted(failed(theirs)))})' if failed(theirs) else ''))
    for run in ('both', 'both-rev'):
        res, log = load(d, run)
        if res is None:
            problems.append(f'{d.name}: {run}: no report')
            continue
        if OURS not in applied(res):
            problems.append(f'{d.name}: {run}: ours not applied: {failed(res).get(OURS)}')
        lost = applied(theirs) - applied(res)
        if lost:
            problems.append(f'{d.name}: {run}: bearinmind patches that apply alone but not with ours: '
                            + '; '.join(f'{n}: {failed(res).get(n, "?")[:200]}' for n in sorted(lost)))
        h = hooks(log)
        changed = {k for k in set(h) | set(our_hooks) if (h.get(k) == 'ok') != (our_hooks.get(k) == 'ok')}
        if changed:
            problems.append(f'{d.name}: {run}: our hooks differ from alone: '
                            + ', '.join(f'{k} {our_hooks.get(k)} -> {h.get(k)}' for k in sorted(changed)))
        lines.append(f'- {run}: ours {"applied" if OURS in applied(res) else "NOT applied"}, '
                     f'{len(applied(res))} applied in all, {len(failed(res))} failed, success {res.get("success")}')
    seq, log = load(d, 'seq')
    if seq is None:
        problems.append(f'{d.name}: seq: no report ({log.strip().splitlines()[-1:] if log else "no log"})')
    else:
        if OURS not in applied(seq) or not seq.get('success'):
            problems.append(f'{d.name}: seq: ours not applied on bearinmind\'s APK: {failed(seq).get(OURS) or seq.get("failureReason")}')
        h = hooks(log)
        if {k for k, v in h.items() if v == 'ok'} != {k for k, v in our_hooks.items() if v == 'ok'}:
            problems.append(f'{d.name}: seq: our hooks on bearinmind\'s APK differ from alone: {h}')
        lines.append(f'- seq (ours on bearinmind\'s finished APK, {seq.get("packageName")}): '
                     f'ours {"applied" if OURS in applied(seq) else "NOT applied"}, hooks '
                     + ', '.join(f'{k} {"✅" if v == "ok" else "❌"}' for k, v in h.items()))
    renamed, log = load(d, 'renamed')
    if renamed is None:
        problems.append(f'{d.name}: renamed: no report')
    else:
        if not {OURS, 'Change package name'} <= applied(renamed) or not renamed.get('success'):
            problems.append(f'{d.name}: renamed: {sorted(applied(renamed))} applied, failed {failed(renamed)}')
        h = hooks(log)
        if {k for k, v in h.items() if v == 'ok'} != {k for k, v in our_hooks.items() if v == 'ok'}:
            problems.append(f'{d.name}: renamed: our hooks differ from alone: {h}')
        lines.append(f'- renamed (ours + Change package name): {", ".join(sorted(applied(renamed)))}')

lines.append('')
lines += [f'❌ {p}' for p in problems] or ['✅ All patching checks passed']
text = '\n'.join(lines)
print(text)
if os.environ.get('SUMMARY'):
    with open(os.environ['SUMMARY'], 'a') as f:
        f.write(f'## {os.environ.get("HEADING", "Patching")}\n' + text + '\n')
sys.exit(1 if problems else 0)
