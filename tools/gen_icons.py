"""Usage: tools/gen_icons.py <Icons.java> [<@material-symbols/svg-400 unpacked>]

Writes Icons.java: the Material Symbols (Apache-2.0) the card draws, as SVG path data (viewBox 0 -960 960 960)."""
import re, sys
SRC = (sys.argv[2] if len(sys.argv) > 2 else '/tmp/msym/package') + '/rounded/'  # npm pack @material-symbols/svg-400, unpacked
ICONS = [  # constant, file (filled, rounded, weight 400)
    ('CAMERA_FIXED', 'speed_camera-fill'), ('CAMERA_MOBILE', 'photo_camera-fill'), ('POLICE', 'local_police-fill'),
    ('TRAILER', 'rv_hookup-fill'), ('RED_LIGHT', 'traffic-fill'), ('SECTION', 'timer-fill'), ('JAM', 'traffic_jam-fill'),
    ('CRASH', 'car_crash-fill'), ('ROADWORKS', 'construction-fill'), ('HAZARD', 'warning-fill'), ('ICE', 'ac_unit-fill'),
    ('FOG', 'foggy-fill'), ('BREAKDOWN', 'car_repair-fill'), ('CLOSURE', 'do_not_disturb_on-fill'), ('DOT', 'circle-fill'),
    ('CHECK', 'check-fill'), ('CHECK_CIRCLE', 'check_circle-fill'), ('REFRESH', 'refresh-fill'), ('MUTED', 'volume_off-fill'),
    ('HOURGLASS', 'hourglass_top-fill'), ('REPORT', 'campaign-fill'), ('INFO', 'info-fill'), ('CLOSE', 'close-fill'),
    ('BLOCK', 'block-fill'), ('LIST', 'list-fill'), ('SEARCH', 'search-fill'), ('SETTINGS', 'settings-fill'),
    ('PIN', 'location_on-fill'), ('BELL_OFF', 'notifications_off-fill'), ('VOLUME', 'volume_up-fill'),
    ('VOICE', 'record_voice_over-fill'), ('VIBRATE', 'mobile_vibrate-fill'), ('NEW', 'fiber_new-fill'),
    ('CAR', 'directions_car-fill'), ('ARROW', 'navigation-fill'), ('ERROR', 'error-fill'), ('SPEED', 'speed-fill'),
    ('SCHEDULE', 'schedule-fill'), ('ROUTE_CLEAR', 'task_alt-fill'),
]
out = []
out.append('package io.github.tro123n.blitzer;\n')
out.append('/**')
out.append(' * The symbols the card draws: Google\'s Material Symbols (rounded, filled, weight 400), Apache License 2.0 --')
out.append(' * https://github.com/google/material-design-icons. Each is the path of its SVG (viewBox 0 -960 960 960: x from 0 to')
out.append(' * 960, y from -960 to 0), drawn by Glyph. Written by tools/gen_icons.py; not edited by hand.')
out.append(' */')
out.append('final class Icons {')
out.append('    private Icons() {}\n')
for i, (name, _) in enumerate(ICONS):
    out.append(f'    static final int {name} = {i};')
out.append(f'    static final int COUNT = {len(ICONS)};\n')
out.append('    /** Each symbol\'s path data, by its number above. */')
out.append('    static String path(int icon) {')
out.append('        switch (icon) {')
for i, (name, f) in enumerate(ICONS):
    svg = open(SRC + f + '.svg').read()
    ds = re.findall(r' d="([^"]+)"', svg)
    assert len(ds) == 1, f
    d = ds[0]
    # split long strings for readability
    chunks = [d[k:k + 100] for k in range(0, len(d), 100)]
    joined = '\n                    + '.join('"' + c + '"' for c in chunks)
    out.append(f'            case {name}: // {f.replace("-fill", "")}')
    out.append(f'                return {joined};')
out.append('            default:')
out.append('                return "";')
out.append('        }')
out.append('    }')
out.append('}')
open(sys.argv[1], 'w').write('\n'.join(out) + '\n')
print(len(ICONS), 'icons')
