#!/usr/bin/env python3
"""Checks what tests/emulator.sh recorded for one patched Maps.

Must hold (else the test fails):
  - it installed, and Blitzer.de started in Maps' process (App.start's line in the log);
  - nothing of ours crashed or failed to load: no FATAL EXCEPTION in Maps, no VerifyError, NoSuchMethodError,
    IllegalAccessError, ClassCastException or NoClassDefFoundError naming our classes;
  - the settings and their Diagnose page opened and show what they should.
Reported (depend on the emulator's network and Google Play services, so they warn rather than fail, unless STRICT):
  - Blitzer.de answered (items kept), the pins went onto Maps' map, the card is on the map, navigation was seen.

Usage: tests/check_emulator.py <out dir> <label>
"""
import os
import pathlib
import html
import re
import sys

out = pathlib.Path(sys.argv[1])
label = sys.argv[2] if len(sys.argv) > 2 else out.name
strict = os.environ.get('STRICT') == '1'
log = (out / 'logcat.txt').read_text(errors='replace') if (out / 'logcat.txt').exists() else ''
crash = (out / 'crash.txt').read_text(errors='replace') if (out / 'crash.txt').exists() else ''
install = (out / 'install.txt').read_text(errors='replace') if (out / 'install.txt').exists() else ''
must, may, info = [], [], []
pkg_file = out / 'package-name.txt'
pkg = pkg_file.read_text().split(':', 1)[-1].strip() if pkg_file.exists() else 'com.google.android.apps.maps'


def xml(name):
    p = out / f'{name}.xml'
    return p.read_text(errors='replace') if p.exists() else ''


def texts(name):
    return [html.unescape(t) for t in re.findall(r' (?:text|content-desc)="([^"]+)"', xml(name))]


def blitzer(pattern):
    return re.findall(r'Blitzer\s*:\s*' + pattern, log)


if (out / 'setup-failed.txt').exists():
    text = f'### Emulator: {label}\n- ⚠️ skipped: the emulator could not be set up for this run ({(out / "setup-failed.txt").read_text().strip()})'
    print(text)
    if os.environ.get('SUMMARY'):
        with open(os.environ['SUMMARY'], 'a') as f:
            f.write(text + '\n')
    sys.exit(0)
if 'Success' not in install:
    must.append('install failed: ' + install.strip()[-300:])
started = re.findall(r'Blitzer\s*: started in (\S+), hooks: ([^\n]*)', log)
if started:
    info.append(f'started in {started[0][0]}, hooks: {started[0][1]}')
else:
    must.append('Blitzer.de did not start (no "started in" line)')
ours = r'io\.github\.tro123n'
for kind in ('VerifyError', 'NoSuchMethodError', 'NoSuchFieldError', 'IllegalAccessError', 'ClassCastException', 'NoClassDefFoundError',
             'AbstractMethodError', 'IncompatibleClassChangeError'):
    for m in re.finditer(kind + r'[^\n]*', log + '\n' + crash):
        context = (log + crash)[max(0, m.start() - 200):m.end() + 1500]
        if re.search(ours, context):
            must.append(f'{kind}: {m.group(0)[:300]}')
for m in re.finditer(r'FATAL EXCEPTION[^\n]*\n(?:[^\n]*\n){0,40}', log + '\n' + crash):
    block = m.group(0)
    if f'Process: {pkg}' in block or re.search(ours, block):
        must.append('crash: ' + ' | '.join(block.strip().splitlines()[:12])[:1500])
if re.search(r'Rejecting re-init on previously-failed class[^\n]*tro123n', log):
    must.append('a class of ours failed to load (see "Rejecting re-init")')

settings = texts('05-settings') + texts('06-settings-scrolled')
if not any('Blitzer.de' in t for t in settings):
    must.append('the settings did not open (no "Blitzer.de" on screen)')
elif not any('Blitzer' in t and '📷' in t for t in settings) or not any('Sperrungen' in t for t in settings):
    must.append('the settings opened without their feature pages ("📷 Blitzer", "⛔ Sperrungen …")')
else:
    info.append(f'settings: {len(settings)} texts on screen')
diag = texts('07-diagnose')
(info if any('Aufnahme starten' in t for t in diag) else must).append(
    'Diagnose offers the troubleshooting recording' if any('Aufnahme starten' in t for t in diag) else 'Diagnose has no recording button')
if not any('Pins auf der Karte' in t for t in diag):
    must.append('the Diagnose page did not show its rows')
else:
    info.append('diagnose: ' + ', '.join(t for t in diag if t.startswith(('✅', '⏳', '❌'))))
    # Each hook's row says what the patch found in this Maps version.
    rows = {'pins': 'Pins auf der Karte', 'zoom': 'Pins weit rausgezoomt', 'camera': 'Der Karte folgen',
            'directions': 'Routen (Warnen auf der Route, Umfahren)', 'navigation': 'Navigation erkennen',
            'mute': 'Stumm wie die Navigation', 'route': 'Route einfärben', 'lines': 'Sperrungen als Linie'}
    found_hooks = dict(re.findall(r'(\w+)([+-])', started[0][1].split(',')[0])) if started else {}
    for hook, row in rows.items():
        if hook not in found_hooks:
            continue
        # ✅ found and gone through since Maps started, ⏳ found and not gone through yet, ❌ not found.
        want = ('✅ ', '⏳ ') if found_hooks[hook] == '+' else ('❌ ',)
        shown = next((t[:2] for t in diag if t.endswith(row) and t.startswith(('✅', '⏳', '❌'))), None)
        if shown is None:
            must.append(f'the Diagnose page has no row "{row}"')
        elif shown not in want:
            must.append(f'the Diagnose page shows "{shown}{row}", but the patch reported the {hook} hook as "{found_hooks[hook]}"')
    # What Maps went through before the page opened shows as in use: its map layer of places (pins) at least.
    if found_hooks.get('pins') == '+' and re.search(r'pins: [1-9]\d* drawn', log.split('STEP diagnose')[0]):
        if not any(t == '✅ Pins auf der Karte' for t in diag):
            must.append('Maps drew its places with our pins before the Diagnose page opened, which does not show the pins hook as in use')
found = texts('06-settings-search')
if not any(t == 'Sperrungen umfahren' for t in found) or not any('Warnabstand für Sperrungen' in t for t in found):
    must.append('searching the settings for "Sperrung" did not find the closure settings')
else:
    info.append('the settings\' search finds the closure settings')
if not blitzer(r'blitzer\.de: settings: page blitzer_map'):
    must.append('the settings page "blitzer_map" did not open')

loaded = [int(n) for n in re.findall(r'loaded: (\d+) items kept', log)]
(info if loaded and max(loaded) > 0 else may).append(f'Blitzer.de answered: up to {max(loaded) if loaded else 0} items kept')
failed = blitzer(r'blitzer\.de: failed: ([^\n]*)')
if failed:
    may.append(f'downloads failed {len(failed)} times, last: {failed[-1][:200]}')
pins = [int(n) for n in re.findall(r'pins: (\d+) drawn', log)]
if pins:
    (info if max(pins) > 0 else may).append(f'pins on Maps\' map: up to {max(pins)} (the pins hook works)')
else:
    may.append('Maps never drew its personal places layer (no "pins: N drawn"): the map did not show, or the hook is not called')
labelled = [int(n) for n in re.findall(r'(\d+) labelled by Maps', log)]
if labelled and max(labelled) > 0:
    info.append(f'Maps\' own label builder took up our pins {max(labelled)} times (pins are drawn by Maps)')
elif pins and max(pins) > 0:
    may.append('Maps took the pins but its label builder did not draw any yet')
if blitzer(r'blitzer\.de: location: listening'):
    info.append('location: listening')
else:
    may.append('location never listened')
card = any(t.startswith('Blitzer.de') for t in texts('02-map') + texts('03-map-moved'))
(info if card else may).append('the card is on the map' if card else 'no card on the map (Maps\' map screen not reached?)')
if card:
    switch = any(t == 'Blitzer auf der Karte' for t in texts('02-map') + texts('03-map-moved'))
    (info if switch else must).append('the card has its switch for the cameras on the map' if switch else
                                      'the card has no switch for the cameras on the map')
    again = any(t == 'Aktualisieren' for t in texts('02-map') + texts('03-map-moved'))
    (info if again else must).append('the card has its refresh button' if again else 'the card has no refresh button')
if blitzer(r'blitzer\.de: steer: Maps builds its directions requests through the hook'):
    info.append('Maps built a directions request through the directions hook (no error)')
routes = re.findall(r'blitzer\.de: (route[^\n]*)', log)
if routes:
    info.append(f'routes seen: {len(routes)}, first: {routes[0][:120]}')
nav = blitzer(r'blitzer\.de: navigation started')


def state(name):
    """What tests/emulator.sh's settle() saw: guidance, route, no-location, no-route, cannot or unknown ('' if not run)."""
    p = out / f'{name}.txt'
    return p.read_text(errors='replace').split('\n', 1)[0].strip() if p.exists() else ''


found = ('route', 'guidance')
stock_nav, patched_nav = state('00-stock-navigation'), state('09-navigation')
if stock_nav:
    info.append(f'navigation link on this emulator: Google\'s unpatched Maps "{stock_nav}", the patched one "{patched_nav}"')
if patched_nav == 'guidance':
    (info if nav else must).append('navigation runs, and the navigation hook saw it start' if nav else
                                   'navigation runs, but the navigation hook did not see it start')
elif patched_nav in found:
    (must if stock_nav == 'guidance' else info).append(
        'Google\'s own Maps starts navigation here, the patched one only shows the route' if stock_nav == 'guidance' else
        'the patched Maps got a route (navigation did not start)')
elif stock_nav in found:
    must.append(f'Google\'s own Maps gets a route here, the patched one does not ("{patched_nav}")')
elif stock_nav:
    info.append('Google\'s own Maps gets no route on this emulator either (Google\'s servers answer neither here): '
                'routes and navigation are left to a phone')
else:
    may.append(f'no route on this emulator ("{patched_nav}")')
camera = re.findall(r'map view read as ([^\n]*)', log)
(info if camera else may).append('map camera followed: ' + camera[0][:120] if camera else 'the map camera was not followed')
errors = re.findall(r'Blitzer\s*: [^\n]*(?:Exception|Error)[^\n]*', log)
if errors:
    may.append(f'{len(errors)} logged exceptions of ours, first: {errors[0][:300]}')

# bearinmind's Waze page, where its settings are in this Maps: our rows, and the switch turning its Waze pins and chime off.
if (out / 'waze-page-start.txt').exists():
    page = texts('12-waze-page')
    if not any(t == 'Blitzer.de' for t in page) or not any(t == 'Waze-Meldungen nur über Blitzer.de' for t in page):
        must.append('bearinmind\'s "Waze & external data source" page does not show Blitzer.de\'s rows')
    else:
        info.append('bearinmind\'s Waze page shows Blitzer.de\'s rows')
        theirs = (out / 'their-prefs.xml').read_text(errors='replace') if (out / 'their-prefs.xml').exists() else ''
        ours_p = (out / 'our-prefs.xml').read_text(errors='replace') if (out / 'our-prefs.xml').exists() else ''
        off = all(re.search(rf'name="{k}" value="false"', theirs) for k in ('waze_alerts_map', 'waze_alerts_chime'))
        if 'name="waze_only_blitzer" value="true"' in ours_p and off:
            info.append('"Waze-Meldungen nur über Blitzer.de" turned bearinmind\'s Waze pins and chime off')
        else:
            must.append('"Waze-Meldungen nur über Blitzer.de" did not turn bearinmind\'s Waze pins and chime off')
    wlog = (out / 'waze-page-logcat.txt').read_text(errors='replace') if (out / 'waze-page-logcat.txt').exists() else ''
    for m in re.finditer(r'FATAL EXCEPTION[^\n]*\n(?:[^\n]*\n){0,20}', wlog):
        must.append('crash on bearinmind\'s Waze page: ' + ' | '.join(m.group(0).splitlines()[:8])[:800])

if strict:
    must += may
    may = []
lines = [f'### Emulator: {label}'] + [f'- ✅ {i}' for i in info] + [f'- ⚠️ {m}' for m in may] + [f'- ❌ {m}' for m in must]
text = '\n'.join(lines)
print(text)
if os.environ.get('SUMMARY'):
    with open(os.environ['SUMMARY'], 'a') as f:
        f.write(text + '\n')
sys.exit(1 if must else 0)
