#!/usr/bin/env python3
"""
Generates the patches section of README.md from patches-list.json
and injects it between <!-- PATCHES_START --> / <!-- PATCHES_END --> markers.

Spoilers are collapsed by default. They are expanded (open) only when the
README marker explicitly says: <!-- PATCHES_START EXPANDED -->

python3 generate_patches_readme.py <owner/repo> <branch> [patches-list.json] [README.md]
"""

import json
import re
import sys
import os
from pathlib import Path


if len(sys.argv) < 3:
    print("Usage: generate_patches_readme.py <owner/repo> <branch> [json] [readme]")
    sys.exit(1)

repo_full   = sys.argv[1]
branch      = sys.argv[2]
json_path   = Path(sys.argv[3]) if len(sys.argv) > 3 else Path("patches-list.json")
readme_path = Path(sys.argv[4]) if len(sys.argv) > 4 else Path("README.md")


if "/" not in repo_full:
    raise ValueError(f"Invalid repo format: {repo_full} (expected owner/repo)")

owner, repo = repo_full.split("/", 1)


with open(json_path, encoding="utf-8") as f:
    data = json.load(f)


def pkg_emoji(pkg):
    """Return a standard package emoji regardless of the package name."""
    return "📦"


# Phone makers' own apps, each maker's listed together under one spoiler: (title, name prefix dropped when sorting,
# package prefixes, packages without the maker's prefix).
VENDOR_GROUPS = [
    # Home screen apps from every vendor get one dropdown of their own, listed first,
    # instead of sitting in their vendor's.
    ("Launchers", "", (), ("com.sec.android.app.launcher", "com.hihonor.android.launcher", "com.android.launcher",
                           "com.nothing.launcher", "net.oneplus.launcher", "com.sonymobile.launcher", "com.asus.launcher", "com.motorola.launcher3", "com.miui.home",
                           "com.google.android.apps.nexuslauncher")),
    ("Samsung Apps", "samsung ", ("com.samsung.", "com.sec."), ()),
    ("Xiaomi Apps", "xiaomi ", ("com.miui.", "com.xiaomi."), ("com.android.soundrecorder", "com.android.calendar")),
    ("Nothing Apps", "nothing ", ("com.nothing.",), ()),
    ("Honor Apps", "honor ", ("com.hihonor.",), ()),
    ("RedMagic Apps", "redmagic ", ("cn.nubia.",), ()),
    ("LG Apps", "lg ", ("com.lge.",), ("com.android.gallery3d",)),
    # OPPO's ColorOS, also OnePlus's OxygenOS and realme UI: apps carry the OnePlus or OPPO name.
    ("ColorOS Apps", ("oneplus ", "oppo ", "coloros ", "realme "),
     ("com.oneplus.", "net.oneplus.", "com.coloros.", "com.oplus.", "com.oppo.", "andes.oplus."), ("com.android.contacts",)),
    # Sony's apps: Xperia's own (com.sonymobile.*) and the older Sony Ericsson names Album still carries.
    ("Sony Apps", "sony ", ("com.sonymobile.", "com.sony.", "com.sonyericsson."), ()),
]


def vendor_group(pkg):
    """The vendor group an app is listed under, or None for a top-level app. A package named outright in a group
    (the launchers) wins over a vendor's package prefix."""
    pkg = entry_pkg(pkg)
    for group in VENDOR_GROUPS:
        if pkg in group[3]:
            return group
    for group in VENDOR_GROUPS:
        if group[2] and pkg.startswith(group[2]):
            return group
    return None


# Apps this bundle renames, rendered as "<source app>  →  <patched app>" in the
# spoiler summary instead of the generic 📦 label. The patched name comes from a
# patch option, not from patches-list.json, so it is declared here.
APP_RENAMES = {
    "com.google.android.apps.maps": (
        '<img src="docs/icons/pin-google.png" width="20" height="20" align="top"> Google Maps',
        '<img src="docs/icons/pin-ungoogled.png" width="20" height="20" align="top"> Ungoogled Maps',
    ),
    "com.google.android.gm": (
        '<img src="docs/icons/gmail.png" width="20" height="20" align="top"> Gmail',
        '<img src="docs/icons/gmail.png" width="20" height="20" align="top"> Gmail',
    ),
    "com.google.android.apps.photos": (
        '<img src="docs/icons/photos.png" width="20" height="20" align="top"> Google Photos',
        '<img src="docs/icons/photos.png" width="20" height="20" align="top"> Google Photos',
    ),
    "com.google.android.apps.translate": (
        '<img src="docs/icons/translate.png" width="20" height="20" align="top"> Google Translate',
        '<img src="docs/icons/translate.png" width="20" height="20" align="top"> Google Translate',
    ),
    "com.waze": (
        '<img src="docs/icons/waze.png" width="20" height="20" align="top"> Waze',
        '<img src="docs/icons/waze.png" width="20" height="20" align="top"> De-Waze',
    ),
    "com.alltrails.alltrails": (
        '<img src="docs/icons/alltrails.png" width="20" height="20" align="top"> AllTrails',
        '<img src="docs/icons/alltrails-black.png" width="20" height="20" align="top"> AllTrails',
    ),
    "com.kayak.android": (
        '<img src="docs/icons/kayak.png" width="20" height="20" align="top"> KAYAK',
        '<img src="docs/icons/kayak.png" width="20" height="20" align="top"> KAYAK',
    ),
    "com.momondo.flightsearch": (
        '<img src="docs/icons/momondo.png" width="20" height="20" align="top"> momondo',
        '<img src="docs/icons/momondo.png" width="20" height="20" align="top"> momondo',
    ),
    "io.github.artcraftandroid.pdfcraft": (
        '<img src="docs/icons/pdfcraft.png" width="20" height="20" align="top"> PdfCraft',
        '<img src="docs/icons/pdfcraft.png" width="20" height="20" align="top"> PdfCraft',
    ),
    "com.yelp.android": (
        '<img src="docs/icons/yelp.png" width="20" height="20" align="top"> Yelp',
        '<img src="docs/icons/yelp.png" width="20" height="20" align="top"> Yelp',
    ),
    "com.samsung.android.honeyboard": (
        '<img src="docs/icons/samsung-keyboard.png" width="20" height="20" align="top"> Samsung Keyboard',
        '<img src="docs/icons/samsung-keyboard.png" width="20" height="20" align="top"> Samsung Keyboard',
    ),
    "com.samsung.android.keyscafe": (
        '<img src="docs/icons/samsung-keys-cafe.png" width="20" height="20" align="top"> Keys Cafe',
        '<img src="docs/icons/samsung-keys-cafe.png" width="20" height="20" align="top"> Keys Cafe',
    ),
    "com.sec.android.gallery3d": (
        '<img src="docs/icons/samsung-gallery.png" width="20" height="20" align="top"> Samsung Gallery',
        '<img src="docs/icons/samsung-gallery.png" width="20" height="20" align="top"> Samsung Gallery',
    ),
    "com.samsung.android.app.notes": (
        '<img src="docs/icons/samsung-notes.png" width="20" height="20" align="top"> Samsung Notes',
        '<img src="docs/icons/samsung-notes.png" width="20" height="20" align="top"> Samsung Notes',
    ),
    "com.samsung.android.soundassistant": (
        '<img src="docs/icons/samsung-sound-assistant.png" width="20" height="20" align="top"> Sound Assistant',
        '<img src="docs/icons/samsung-sound-assistant.png" width="20" height="20" align="top"> Sound Assistant',
    ),
    "com.sec.android.app.myfiles": (
        '<img src="docs/icons/samsung-my-files.png" width="20" height="20" align="top"> Samsung My Files',
        '<img src="docs/icons/samsung-my-files.png" width="20" height="20" align="top"> Samsung My Files',
    ),
    "com.sec.android.app.music": (
        '<img src="docs/icons/samsung-music.png" width="20" height="20" align="top"> Samsung Music',
        '<img src="docs/icons/samsung-music.png" width="20" height="20" align="top"> Samsung Music',
    ),
    "com.samsung.android.shealthmonitor": (
        '<img src="docs/icons/samsung-health-monitor.png" width="20" height="20" align="top"> Samsung Health Monitor',
        '<img src="docs/icons/samsung-health-monitor.png" width="20" height="20" align="top"> Samsung Health Monitor',
    ),
    "com.sec.android.app.shealth": (
        '<img src="docs/icons/samsung-health.png" width="20" height="20" align="top"> Samsung Health',
        '<img src="docs/icons/samsung-health.png" width="20" height="20" align="top"> Samsung Health',
    ),
    "com.samsung.android.video": (
        '<img src="docs/icons/samsung-video-player.png" width="20" height="20" align="top"> Samsung Video Player',
        '<img src="docs/icons/samsung-video-player.png" width="20" height="20" align="top"> Samsung Video Player',
    ),
    "com.samsung.android.videolist": (
        '<img src="docs/icons/samsung-video-library.png" width="20" height="20" align="top"> Samsung Video Library',
        '<img src="docs/icons/samsung-video-library.png" width="20" height="20" align="top"> Samsung Video Library',
    ),
    "com.sec.android.mimage.photoretouching": (
        '<img src="docs/icons/samsung-photo-editor.png" width="20" height="20" align="top"> Samsung Photo Editor',
        '<img src="docs/icons/samsung-photo-editor.png" width="20" height="20" align="top"> Samsung Photo Editor',
    ),
    "com.samsung.app.newtrim": (
        '<img src="docs/icons/samsung-editor-lite.png" width="20" height="20" align="top"> Samsung Editor Lite',
        '<img src="docs/icons/samsung-editor-lite.png" width="20" height="20" align="top"> Samsung Editor Lite',
    ),
    "com.samsung.android.calendar": (
        '<img src="docs/icons/samsung-calendar.png" width="20" height="20" align="top"> Samsung Calendar',
        '<img src="docs/icons/samsung-calendar.png" width="20" height="20" align="top"> Samsung Calendar',
    ),
    "com.samsung.android.app.reminder": (
        '<img src="docs/icons/samsung-reminder.png" width="20" height="20" align="top"> Samsung Reminder',
        '<img src="docs/icons/samsung-reminder.png" width="20" height="20" align="top"> Samsung Reminder',
    ),
    "com.sec.android.daemonapp": (
        '<img src="docs/icons/samsung-weather.png" width="20" height="20" align="top"> Samsung Weather',
        '<img src="docs/icons/samsung-weather.png" width="20" height="20" align="top"> Samsung Weather',
    ),
    "com.samsung.android.app.routines": (
        '<img src="docs/icons/samsung-modes-and-routines.png" width="20" height="20" align="top"> Samsung Modes and Routines',
        '<img src="docs/icons/samsung-modes-and-routines.png" width="20" height="20" align="top"> Samsung Modes and Routines',
    ),
    "com.samsung.android.messaging": (
        '<img src="docs/icons/samsung-messages.png" width="20" height="20" align="top"> Samsung Messages',
        '<img src="docs/icons/samsung-messages.png" width="20" height="20" align="top"> Samsung Messages',
    ),
    "com.samsung.android.app.contacts": (
        '<img src="docs/icons/samsung-contacts.png" width="20" height="20" align="top"> Samsung Contacts',
        '<img src="docs/icons/samsung-contacts.png" width="20" height="20" align="top"> Samsung Contacts',
    ),
    "com.samsung.android.dialer": (
        '<img src="docs/icons/samsung-phone.png" width="20" height="20" align="top"> Samsung Phone',
        '<img src="docs/icons/samsung-phone.png" width="20" height="20" align="top"> Samsung Phone',
    ),
    "com.sec.android.app.clockpackage": (
        '<img src="docs/icons/samsung-clock.png" width="20" height="20" align="top"> Samsung Clock',
        '<img src="docs/icons/samsung-clock.png" width="20" height="20" align="top"> Samsung Clock',
    ),
    "com.sec.android.app.popupcalculator": (
        '<img src="docs/icons/samsung-calculator.png" width="20" height="20" align="top"> Samsung Calculator',
        '<img src="docs/icons/samsung-calculator.png" width="20" height="20" align="top"> Samsung Calculator',
    ),
    "com.sec.android.app.voicenote": (
        '<img src="docs/icons/samsung-voice-recorder.png" width="20" height="20" align="top"> Samsung Voice Recorder',
        '<img src="docs/icons/samsung-voice-recorder.png" width="20" height="20" align="top"> Samsung Voice Recorder',
    ),
    "com.sec.app.screenrecorder": (
        '<img src="docs/icons/samsung-screen-recorder.png" width="20" height="20" align="top"> Samsung Screen Recorder',
        '<img src="docs/icons/samsung-screen-recorder.png" width="20" height="20" align="top"> Samsung Screen Recorder',
    ),
    "com.samsung.android.app.galaxyfinder": (
        '<img src="docs/icons/samsung-finder.png" width="20" height="20" align="top"> Samsung Finder',
        '<img src="docs/icons/samsung-finder.png" width="20" height="20" align="top"> Samsung Finder',
    ),
    "com.samsung.android.app.smartcapture": (
        '<img src="docs/icons/samsung-capture.png" width="20" height="20" align="top"> Samsung Capture',
        '<img src="docs/icons/samsung-capture.png" width="20" height="20" align="top"> Samsung Capture',
    ),
    "com.sec.android.app.sbrowser": (
        '<img src="docs/icons/samsung-internet.png" width="20" height="20" align="top"> Samsung Internet',
        '<img src="docs/icons/samsung-internet.png" width="20" height="20" align="top"> Samsung Internet',
    ),
    "com.samsung.android.email.provider": (
        '<img src="docs/icons/samsung-email.png" width="20" height="20" align="top"> Samsung Email',
        '<img src="docs/icons/samsung-email.png" width="20" height="20" align="top"> Samsung Email',
    ),
    "com.sec.android.app.launcher": (
        '<img src="docs/icons/samsung-one-ui-home.png" width="20" height="20" align="top"> One UI Home',
        '<img src="docs/icons/samsung-one-ui-home.png" width="20" height="20" align="top"> One UI Home',
    ),
    "com.samsung.android.goodlock": (
        '<img src="docs/icons/samsung-good-lock.png" width="20" height="20" align="top"> Good Lock',
        '<img src="docs/icons/samsung-good-lock.png" width="20" height="20" align="top"> Good Lock',
    ),
    "com.samsung.android.app.homestar": (
        '<img src="docs/icons/samsung-home-up.png" width="20" height="20" align="top"> Home Up',
        '<img src="docs/icons/samsung-home-up.png" width="20" height="20" align="top"> Home Up',
    ),
    "com.samsung.android.wonderland.wallpaper": (
        '<img src="docs/icons/samsung-wonderland.png" width="20" height="20" align="top"> Wonderland',
        '<img src="docs/icons/samsung-wonderland.png" width="20" height="20" align="top"> Wonderland',
    ),
    "com.samsung.android.sidegesturepad": (
        '<img src="docs/icons/samsung-one-hand-operation.png" width="20" height="20" align="top"> One Hand Operation +',
        '<img src="docs/icons/samsung-one-hand-operation.png" width="20" height="20" align="top"> One Hand Operation +',
    ),
    "com.miui.compass": (
        '<img src="docs/icons/xiaomi-compass.png" width="20" height="20" align="top"> Xiaomi Compass',
        '<img src="docs/icons/xiaomi-compass.png" width="20" height="20" align="top"> Xiaomi Compass',
    ),
    "com.miui.gallery": (
        '<img src="docs/icons/xiaomi-gallery.png" width="20" height="20" align="top"> Xiaomi Gallery',
        '<img src="docs/icons/xiaomi-gallery.png" width="20" height="20" align="top"> Xiaomi Gallery',
    ),
    "com.miui.mediaeditor": (
        '<img src="docs/icons/xiaomi-gallery-editor.png" width="20" height="20" align="top"> Xiaomi Gallery Editor',
        '<img src="docs/icons/xiaomi-gallery-editor.png" width="20" height="20" align="top"> Xiaomi Gallery Editor',
    ),
    "com.android.soundrecorder": (
        '<img src="docs/icons/xiaomi-recorder.png" width="20" height="20" align="top"> Xiaomi Recorder',
        '<img src="docs/icons/xiaomi-recorder.png" width="20" height="20" align="top"> Xiaomi Recorder',
    ),
    "com.miui.notes": (
        '<img src="docs/icons/xiaomi-notes.png" width="20" height="20" align="top"> Xiaomi Notes',
        '<img src="docs/icons/xiaomi-notes.png" width="20" height="20" align="top"> Xiaomi Notes',
    ),
    "com.xiaomi.scanner": (
        '<img src="docs/icons/xiaomi-scanner.png" width="20" height="20" align="top"> Xiaomi Scanner',
        '<img src="docs/icons/xiaomi-scanner.png" width="20" height="20" align="top"> Xiaomi Scanner',
    ),
    "com.miui.weather2": (
        '<img src="docs/icons/xiaomi-weather.png" width="20" height="20" align="top"> Xiaomi Weather',
        '<img src="docs/icons/xiaomi-weather.png" width="20" height="20" align="top"> Xiaomi Weather',
    ),
    "com.miui.screenrecorder": (
        '<img src="docs/icons/xiaomi-screen-recorder.png" width="20" height="20" align="top"> Xiaomi Screen Recorder',
        '<img src="docs/icons/xiaomi-screen-recorder.png" width="20" height="20" align="top"> Xiaomi Screen Recorder',
    ),
    "com.android.calendar": (
        '<img src="docs/icons/xiaomi-calendar.png" width="20" height="20" align="top"> Xiaomi Calendar',
        '<img src="docs/icons/xiaomi-calendar.png" width="20" height="20" align="top"> Xiaomi Calendar',
    ),
    "com.nothing.gallery": (
        '<img src="docs/icons/nothing-gallery.png" width="20" height="20" align="top"> Nothing Gallery',
        '<img src="docs/icons/nothing-gallery.png" width="20" height="20" align="top"> Nothing Gallery',
    ),
    "com.nothing.soundrecorder": (
        '<img src="docs/icons/nothing-recorder.png" width="20" height="20" align="top"> Nothing Recorder',
        '<img src="docs/icons/nothing-recorder.png" width="20" height="20" align="top"> Nothing Recorder',
    ),
    "com.nothing.ntscreenshot": (
        '<img src="docs/icons/nothing-screenshot.png" width="20" height="20" align="top"> Nothing Screenshot',
        '<img src="docs/icons/nothing-screenshot.png" width="20" height="20" align="top"> Nothing Screenshot',
    ),
    "com.nothing.launcher": (
        '<img src="docs/icons/nothing-launcher.png" width="20" height="20" align="top"> Nothing Launcher',
        '<img src="docs/icons/nothing-launcher.png" width="20" height="20" align="top"> Nothing Launcher',
    ),
    "com.hihonor.calculator": (
        '<img src="docs/icons/honor-calculator.png" width="20" height="20" align="top"> Honor Calculator',
        '<img src="docs/icons/honor-calculator.png" width="20" height="20" align="top"> Honor Calculator',
    ),
    "com.hihonor.hnvideoplayer": (
        '<img src="docs/icons/honor-video-player.png" width="20" height="20" align="top"> Honor Video Player',
        '<img src="docs/icons/honor-video-player.png" width="20" height="20" align="top"> Honor Video Player',
    ),
    "com.hihonor.compass": (
        '<img src="docs/icons/honor-compass.png" width="20" height="20" align="top"> Honor Compass',
        '<img src="docs/icons/honor-compass.png" width="20" height="20" align="top"> Honor Compass',
    ),
    "com.hihonor.deskclock": (
        '<img src="docs/icons/honor-clock.png" width="20" height="20" align="top"> Honor Clock',
        '<img src="docs/icons/honor-clock.png" width="20" height="20" align="top"> Honor Clock',
    ),
    "com.hihonor.soundrecorder": (
        '<img src="docs/icons/honor-recorder.png" width="20" height="20" align="top"> Honor Recorder',
        '<img src="docs/icons/honor-recorder.png" width="20" height="20" align="top"> Honor Recorder',
    ),
    "com.hihonor.calendar": (
        '<img src="docs/icons/honor-calendar.png" width="20" height="20" align="top"> Honor Calendar',
        '<img src="docs/icons/honor-calendar.png" width="20" height="20" align="top"> Honor Calendar',
    ),
    "com.hihonor.filemanager": (
        '<img src="docs/icons/honor-files.png" width="20" height="20" align="top"> Honor Files',
        '<img src="docs/icons/honor-files.png" width="20" height="20" align="top"> Honor Files',
    ),
    "com.hihonor.notepad": (
        '<img src="docs/icons/honor-notes.png" width="20" height="20" align="top"> Honor Notes',
        '<img src="docs/icons/honor-notes.png" width="20" height="20" align="top"> Honor Notes',
    ),
    "com.hihonor.android.totemweather": (
        '<img src="docs/icons/honor-weather.png" width="20" height="20" align="top"> Honor Weather',
        '<img src="docs/icons/honor-weather.png" width="20" height="20" align="top"> Honor Weather',
    ),
    "com.hihonor.screenrecorder": (
        '<img src="docs/icons/honor-screen-recorder.png" width="20" height="20" align="top"> Honor Screen recording',
        '<img src="docs/icons/honor-screen-recorder.png" width="20" height="20" align="top"> Honor Screen recording',
    ),
    "com.hihonor.android.launcher": (
        '<img src="docs/icons/honor-home.png" width="20" height="20" align="top"> Honor Home',
        '<img src="docs/icons/honor-home.png" width="20" height="20" align="top"> Honor Home',
    ),
    "cn.nubia.gamelauncher": (
        '<img src="docs/icons/redmagic-game-space.png" width="20" height="20" align="top"> RedMagic Game Space',
        '<img src="docs/icons/redmagic-game-space.png" width="20" height="20" align="top"> RedMagic Game Space',
    ),
    "com.lge.qmemoplus": (
        '<img src="docs/icons/lg-quickmemo.png" width="20" height="20" align="top"> LG QuickMemo+',
        '<img src="docs/icons/lg-quickmemo.png" width="20" height="20" align="top"> LG QuickMemo+',
    ),
    "com.lge.lifetracker": (
        '<img src="docs/icons/lg-health.png" width="20" height="20" align="top"> LG Health',
        '<img src="docs/icons/lg-health.png" width="20" height="20" align="top"> LG Health',
    ),
    "com.android.gallery3d": (
        '<img src="docs/icons/lg-gallery.png" width="20" height="20" align="top"> LG Gallery',
        '<img src="docs/icons/lg-gallery.png" width="20" height="20" align="top"> LG Gallery',
    ),
    "com.oneplus.calculator": (
        '<img src="docs/icons/coloros-calculator.png" width="20" height="20" align="top"> OnePlus Calculator',
        '<img src="docs/icons/coloros-calculator.png" width="20" height="20" align="top"> OnePlus Calculator',
    ),
    # OnePlus Weather (ColorOS port, coloros-ports-d)
    "net.oneplus.weather": (
        '<img src="docs/icons/coloros-weather.png" width="20" height="20" align="top"> OnePlus Weather',
        '<img src="docs/icons/coloros-weather.png" width="20" height="20" align="top"> OnePlus Weather',
    ),
    # OnePlus Photos (ColorOS port, coloros-ports-d)
    "com.oneplus.gallery": (
        '<img src="docs/icons/coloros-gallery.png" width="20" height="20" align="top"> OnePlus Photos',
        '<img src="docs/icons/coloros-gallery.png" width="20" height="20" align="top"> OnePlus Photos',
    ),
    # OnePlus My Files (coloros-ports-c)
    "com.oneplus.filemanager": (
        '<img src="docs/icons/coloros-myfiles.png" width="20" height="20" align="top"> OnePlus My Files',
        '<img src="docs/icons/coloros-myfiles.png" width="20" height="20" align="top"> OnePlus My Files',
    ),
    # OnePlus Notes (coloros-ports-c)
    "com.oneplus.note": (
        '<img src="docs/icons/coloros-notes.png" width="20" height="20" align="top"> OnePlus Notes',
        '<img src="docs/icons/coloros-notes.png" width="20" height="20" align="top"> OnePlus Notes',
    ),
    # OnePlus Screen Recording (coloros-ports-c)
    "com.oplus.screenrecorder": (
        '<img src="docs/icons/coloros-screenrecorder.png" width="20" height="20" align="top"> OnePlus Screen Recording',
        '<img src="docs/icons/coloros-screenrecorder.png" width="20" height="20" align="top"> OnePlus Screen Recording',
    ),
    # ColorOS ports (coloros-ports-b): OnePlus Compass, OnePlus Clock, OnePlus Recorder
    "com.coloros.compass2": (
        '<img src="docs/icons/coloros-compass.png" width="20" height="20" align="top"> OnePlus Compass',
        '<img src="docs/icons/coloros-compass.png" width="20" height="20" align="top"> OnePlus Compass',
    ),
    "com.oneplus.deskclock": (
        '<img src="docs/icons/coloros-clock.png" width="20" height="20" align="top"> OnePlus Clock',
        '<img src="docs/icons/coloros-clock.png" width="20" height="20" align="top"> OnePlus Clock',
    ),
    "com.oneplus.soundrecorder": (
        '<img src="docs/icons/coloros-recorder.png" width="20" height="20" align="top"> OnePlus Recorder',
        '<img src="docs/icons/coloros-recorder.png" width="20" height="20" align="top"> OnePlus Recorder',
    ),
    # OnePlus Contacts (ColorOS 16 contacts + dial pad, installed as org.ungoogled.opluscontacts)
    "com.android.contacts": (
        '<img src="docs/icons/coloros-contacts.png" width="20" height="20" align="top"> OnePlus Contacts',
        '<img src="docs/icons/coloros-contacts.png" width="20" height="20" align="top"> OnePlus Contacts',
    ),
    # OnePlus Documents (ColorOS / OxygenOS documents reader, issue #149)
    "andes.oplus.documentsreader": (
        '<img src="docs/icons/coloros-documents.png" width="20" height="20" align="top"> OnePlus Documents',
        '<img src="docs/icons/coloros-documents.png" width="20" height="20" align="top"> OnePlus Documents',
    ),
    # OnePlus Camera (the phone's own system camera, root mount install on OnePlus / OPPO phones)
    "com.oplus.camera": (
        '<img src="docs/icons/coloros-camera.png" width="20" height="20" align="top"> OnePlus Camera',
        '<img src="docs/icons/coloros-camera.png" width="20" height="20" align="top"> OnePlus Camera',
    ),
    # OnePlus System Launcher (ColorOS / OxygenOS 16 home screen, coloros-launcher)
    "com.android.launcher": (
        '<img src="docs/icons/coloros-launcher.png" width="20" height="20" align="top"> OnePlus System Launcher',
        '<img src="docs/icons/coloros-launcher.png" width="20" height="20" align="top"> OnePlus System Launcher',
    ),
    # The old OxygenOS 11 launcher (2021), not ColorOS's System Launcher.
    "net.oneplus.launcher": (
        '<img src="docs/icons/oneplus-launcher.png" width="20" height="20" align="top"> OnePlus Launcher (OxygenOS 11)',
        '<img src="docs/icons/oneplus-launcher.png" width="20" height="20" align="top"> OnePlus Launcher (OxygenOS 11)',
    ),
    # Sony Album (Xperia's gallery, sony-ports)
    "com.sonyericsson.album": (
        '<img src="docs/icons/sony-album.png" width="20" height="20" align="top"> Sony Album',
        '<img src="docs/icons/sony-album.png" width="20" height="20" align="top"> Sony Album',
    ),
    # Sony Music (Xperia's music player)
    "com.sonyericsson.music": (
        '<img src="docs/icons/sony-music.png" width="20" height="20" align="top"> Sony Music',
        '<img src="docs/icons/sony-music.png" width="20" height="20" align="top"> Sony Music',
    ),
    # Xperia Keyboard (Xperia's keyboard)
    "com.sonyericsson.textinput.uxp": (
        '<img src="docs/icons/xperia-keyboard.png" width="20" height="20" align="top"> Xperia Keyboard',
        '<img src="docs/icons/xperia-keyboard.png" width="20" height="20" align="top"> Xperia Keyboard',
    ),
    # Xperia Home (Sony's launcher, sony-ports): listed under Launchers.
    "com.sonymobile.launcher": (
        '<img src="docs/icons/xperia-home.png" width="20" height="20" align="top"> Xperia Home',
        '<img src="docs/icons/xperia-home.png" width="20" height="20" align="top"> Xperia Home',
    ),
    # ASUS Launcher (ZenUI's home screen): listed under Launchers.
    "com.asus.launcher": (
        '<img src="docs/icons/asus-launcher.png" width="20" height="20" align="top"> ASUS Launcher',
        '<img src="docs/icons/asus-launcher.png" width="20" height="20" align="top"> ASUS Launcher',
    ),
    # Moto App Launcher (Motorola's home screen): listed under Launchers.
    "com.motorola.launcher3": (
        '<img src="docs/icons/moto-launcher.png" width="20" height="20" align="top"> Moto App Launcher',
        '<img src="docs/icons/moto-launcher.png" width="20" height="20" align="top"> Moto App Launcher',
    ),
    # Pixel Launcher (the Pixel home screen; root mount install only).
    "com.google.android.apps.nexuslauncher": (
        '<img src="docs/icons/pixel-launcher.png" width="20" height="20" align="top"> Pixel Launcher',
        '<img src="docs/icons/pixel-launcher.png" width="20" height="20" align="top"> Pixel Launcher',
    ),
    # HyperOS launcher (Xiaomi's System launcher, com.miui.home): listed under Launchers, not Xiaomi Apps.
    "com.miui.home": (
        '<img src="docs/icons/hyperos-launcher.png" width="20" height="20" align="top"> HyperOS Launcher',
        '<img src="docs/icons/hyperos-launcher.png" width="20" height="20" align="top"> HyperOS Launcher',
    ),
    "com.tripadvisor.tripadvisor": (
        '<img src="docs/icons/tripadvisor.png" width="20" height="20" align="top"> Tripadvisor',
        '<img src="docs/icons/tripadvisor.png" width="20" height="20" align="top"> Tripadvisor',
    ),
    "com.hcom.android": (
        '<img src="docs/icons/hotelscom.png" width="20" height="20" align="top"> Hotels.com',
        '<img src="docs/icons/hotelscom.png" width="20" height="20" align="top"> Hotels.com',
    ),
    "com.hostelworld.app": (
        '<img src="docs/icons/hostelworld.png" width="20" height="20" align="top"> Hostelworld',
        '<img src="docs/icons/hostelworld.png" width="20" height="20" align="top"> Hostelworld',
    ),
    "com.zhiliaoapp.musically": (
        '<img src="docs/icons/tiktok.png" width="20" height="20" align="top"> TikTok',
        '<img src="docs/icons/tiktok.png" width="20" height="20" align="top"> TikTok',
    ),
}


# Builds of an app that a patch category stands for: the patches in that category get a spoiler of their own,
# labelled like APP_RENAMES, instead of the app's. (package, category) -> (source app, patched build).
APP_BUILDS = {
    ("com.samsung.android.honeyboard", "SBoard"): (
        '<img src="docs/icons/samsung-keyboard.png" width="20" height="20" align="top"> Samsung Keyboard',
        '<img src="docs/icons/sboard.png" width="20" height="20" align="top"> SBoard',
    ),
}


def entry_key(pkg, patch):
    """Where a patch is listed: its app's package, or "<package>#<category>" for a build in APP_BUILDS."""
    category = patch.get("category")
    return f"{pkg}#{category}" if (pkg, category) in APP_BUILDS else pkg


def entry_pkg(key):
    """The package a listing key belongs to."""
    return key.split("#", 1)[0]


# Shown under the patch list, every time the list is generated.
FOOTER = "Can't find an APK in Morphe Manager? See [where to get each APK](docs/APK-SOURCES.md)."


def pkg_label(pkg, entry):
    """Spoiler label for one app."""
    pair = APP_BUILDS.get(tuple(pkg.split("#", 1))) if "#" in pkg else APP_RENAMES.get(pkg)
    if pair:
        src, dst = pair
        return f"{src}&nbsp;&nbsp;-&gt;&nbsp;&nbsp;{dst}"
    return f"{entry['emoji']} {entry['name']}"


# Screenshots for an app live in docs/screenshots/<packageName>/ and are shown in
# one row at the top of its spoiler, in file-name order. The alt text is the file
# name without its numeric prefix ("2-customization.png" -> "Customization").
SCREENSHOT_DIR = Path("docs/screenshots")
SCREENSHOT_TYPES = {".png", ".jpg", ".jpeg", ".webp", ".gif"}


def screenshots_row(pkg):
    """One row of screenshots for an app, or "" when it has none."""
    folder = SCREENSHOT_DIR / pkg.replace("#", "-")
    if not folder.is_dir():
        return ""
    files = sorted(p for p in folder.iterdir() if p.suffix.lower() in SCREENSHOT_TYPES)
    if not files:
        return ""
    width = f"{100 // len(files) - 1}%"
    imgs = []
    for p in files:
        alt = re.sub(r"^\d+[-_]", "", p.stem).replace("-", " ").replace("_", " ").capitalize()
        imgs.append(f'<img src="{p.as_posix()}" width="{width}" alt="{alt}" title="{alt}">')
    return "<p>\n" + "\n".join(imgs) + "\n</p>"

# Group patches by package; patches with no compatiblePackages are universal.
# JSON structure: compatiblePackages is a list of objects with
# { packageName, name, targets: [{ version, isExperimental, description }] }
by_pkg = {}   # packageName -> { name, emoji, patches, targets }
universal = {}

for patch in data["patches"]:
    cp = patch.get("compatiblePackages")
    if not cp:
        # Deduplicate universal patches by name
        if patch["name"] not in universal:
            universal[patch["name"]] = patch
        continue
    for pkg_entry in cp:
        pkg  = entry_key(pkg_entry["packageName"], patch)
        name = pkg_entry.get("name") or pkg  # fall back to package name if no label
        if pkg not in by_pkg:
            by_pkg[pkg] = {
                "name":    name,
                "emoji":   pkg_emoji(pkg),
                "patches": {},
                "targets": pkg_entry.get("targets", []),
            }
        # Deduplicate patches that appear across multiple packages
        if patch["name"] not in by_pkg[pkg]["patches"]:
            by_pkg[pkg]["patches"][patch["name"]] = patch


def anchor(name):
    """Convert a patch name to a GitHub-compatible anchor slug."""
    return re.sub(r"-+", "-", re.sub(r"[^a-z0-9]+", "-", name.lower())).strip("-")


def patches_table(patches):
    """Render a sorted markdown table of patches with name, description, and options."""
    rows = [
        "| Patch | Description | Options |",
        "|----------|----------------|-----------|",
    ]
    for p in sorted(patches, key=lambda x: x["name"]):
        a = anchor(p["name"])
        options = p.get("options") or []
        if options:
            # Show only option titles as a bullet list
            parts = [opt.get("title") or opt.get("key") or "" for opt in options]
            opts_cell = "<br>".join(f"• {t}" for t in parts)
        else:
            opts_cell = ""
        desc = (p.get("description") or "").replace("\n", "<br>")
        rows.append(f"| [{p['name']}](#{a}) | {desc} | {opts_cell} |")
    return "\n".join(rows)


def versions_line(targets):
    """Render supported versions inline, after the label, rather than as a table.
    Experimental versions are marked, and any per-version description follows it.
    """
    if not targets:
        return ""

    parts = []
    for t in targets:
        ver = t["version"]
        if ver is None:
            continue
        label = ver
        if t.get("isExperimental"):
            label += " (experimental)"
        desc = (t.get("description") or "").replace("\n", " ").strip()
        if desc:
            label += f" — {desc}"
        parts.append(label)

    if not parts:
        return ""

    return "**Supported version(s):** " + ", ".join(parts)


def spoiler(label, count, targets, tbl, expanded=False, shots=""):
    """Wrap a patches table in a <details> spoiler with a versions sub-table.
    If expanded=True, the spoiler is open by default (for repos with few patches).
    Screenshots, when given, come first, above the versions line.
    """
    noun = "patch" if count == 1 else "patches"
    vline = versions_line(targets)
    versions_section = f"{vline}\n\n" if vline else ""
    shots_section = f"{shots}\n\n" if shots else ""
    tag = "<details open>" if expanded else "<details>"
    return f"""{tag}
<summary>{label}&nbsp;&nbsp;•&nbsp;&nbsp;{count} {noun}</summary>
<br>

{shots_section}{versions_section}{tbl}

</details>"""


def build_content(expanded=False):
    """Build the full generated patches section."""
    total_noun = "patch" if total == 1 else "patches"
    lines = [
        f"> **[v{ver}](https://github.com/{owner}/{repo}/releases/tag/v{ver})**"
        f"&nbsp;&nbsp;•&nbsp;&nbsp;`{branch}`&nbsp;&nbsp;•&nbsp;&nbsp;"
        f"{total} {total_noun} total"
    ]

    def app_spoiler(pkg, entry):
        patches = list(entry["patches"].values())
        return spoiler(pkg_label(pkg, entry), len(patches), entry["targets"], patches_table(patches), expanded,
                       screenshots_row(pkg))

    # One spoiler per app, in the order they appear in the JSON; each phone maker's own apps are grouped in one
    # spoiler of their own (VENDOR_GROUPS), by name, after the others.
    for pkg, entry in by_pkg.items():
        if vendor_group(pkg) is None:
            lines.append(app_spoiler(pkg, entry))
            lines.append("")

    for title, prefix, _, _ in VENDOR_GROUPS:
        group = {pkg: entry for pkg, entry in by_pkg.items() if (vendor_group(pkg) or ("",))[0] == title}
        if not group:
            continue

        def name(pkg):
            text = re.sub(r"<[^>]+>|&nbsp;", " ", pkg_label(pkg, group[pkg])).split("-&gt;")[0].strip().lower()
            for p in (prefix if isinstance(prefix, tuple) else (prefix,)):
                text = text.removeprefix(p)
            return text
        names = sorted(group, key=lambda pkg: (name(pkg), "#" in pkg))
        count = sum(len(group[pkg]["patches"]) for pkg in group)
        apps  = "app" if len(group) == 1 else "apps"
        noun  = "patch" if count == 1 else "patches"
        inner = "\n\n".join(app_spoiler(pkg, group[pkg]) for pkg in names)
        tag   = "<details open>" if expanded else "<details>"
        lines.append(f"""{tag}
<summary>📱 {title}&nbsp;&nbsp;•&nbsp;&nbsp;{len(group)} {apps}&nbsp;&nbsp;•&nbsp;&nbsp;{count} {noun}</summary>
<br>
<blockquote>

{inner}

</blockquote>
</details>""")
        lines.append("")

    # Universal patches (no specific app)
    if universal:
        uni_patches = list(universal.values())
        noun = "patch" if len(uni_patches) == 1 else "patches"
        tag  = "<details open>" if expanded else "<details>"
        lines.append(f"""{tag}
<summary>🌐 Universal&nbsp;&nbsp;•&nbsp;&nbsp;{len(uni_patches)} {noun}</summary>
<br>

{patches_table(uni_patches)}

</details>""")
        lines.append("")

    lines.append(FOOTER)
    lines.append("")

    return "\n".join(lines)


# Build and inject
raw_ver = data["version"]
# Strip leading "v" if present
ver   = raw_ver.lstrip("v")
total = sum(len(e["patches"]) for e in by_pkg.values()) + len(universal)

readme = readme_path.read_text(encoding="utf-8")

# Marker pattern — matches both <!-- PATCHES_START --> and <!-- PATCHES_START EXPANDED -->
START_PATTERN = r"<!-- PATCHES_START(?:\s+EXPANDED)?\s*-->"
END_MARKER    = "<!-- PATCHES_END -->"

marker_match = re.search(START_PATTERN, readme)

if not marker_match or END_MARKER not in readme:
    # Fallback: print to stdout so CI can catch the issue
    print(build_content(expanded=False))
    sys.stderr.write(
        f"⚠️  Markers <!-- PATCHES_START [EXPANDED] --> / {END_MARKER} not found in {readme_path}. "
        "Printed to stdout instead.\n"
    )
    sys.exit(1)

actual_start = marker_match.group(0)

# Spoilers are expanded only when the README marker explicitly requests it:
# <!-- PATCHES_START EXPANDED -->
#
# Upstream also auto-expanded any list of <= 20 patches, which meant a small
# bundle could not be collapsed at all. We always want the compact list, so
# the marker is now the only thing that decides.
expanded = "EXPANDED" in actual_start

generated  = build_content(expanded=expanded)

# Replace template links if present
readme = readme.replace("https://morphe.software/add-source?github=xyz-user/xyz-patches", f"https://morphe.software/add-source?github={repo_full}")
readme = readme.replace("https://github.com/xyz-user/xyz-patches", f"https://github.com/{repo_full}")

new_readme = re.sub(
    rf"{START_PATTERN}.*?{re.escape(END_MARKER)}",
    f"{actual_start}\n{generated}\n{END_MARKER}",
    readme,
    flags=re.DOTALL,
)
readme_path.write_text(new_readme, encoding="utf-8")
print(f"✅ Injected patches section into {readme_path} (v{ver}, branch={branch}, {total} patches, expanded={expanded})")
