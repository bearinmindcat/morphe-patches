# Blitzer.de Morphe patch

Blitzer.de in Google Maps: Blitzer, Kontrollen, Staus, Baustellen und Sperrungen als Pins auf der Karte, Warnungen auf der Route, Sperrungen umfahren, auf Wunsch Waze-Meldungen (blau). Läuft mit jeder Maps-Version, auch zusammen mit den Patches von bearinmind.

## Einrichten

1. [Morphe](https://morphe.software) installieren.
2. Diese Quelle hinzufügen: **[morphe.software/add-source?github=tro123N/morphe-patches](https://morphe.software/add-source?github=tro123N/morphe-patches)**
3. Optional die Quelle von bearinmind dazu: beide zusammen funktionieren.
4. In Morphe Google Maps (APKM, beliebige Version) wählen, **Blitzer.de Morphe patch** anhaken, patchen, installieren.
   Ohne Root lässt sich Maps nur neben das vorinstallierte Maps installieren: dafür bei bearinmind „Change package name“ angehakt lassen.
5. Maps öffnen und den Standort erlauben.

**Einstellungen:** lange auf die Karte oben rechts drücken, lange auf das Maps-Symbol → „Blitzer.de“, oder die Kachel „Blitzer“ in den Schnelleinstellungen gedrückt halten. Unter *Diagnose* steht, was in deiner Maps-Version aktiv ist.

**Waze-Meldungen:** brauchen Waze mit dem bearinmind-Patch „Share alerts with Maps“.

## Testen

Jeder Push baut, testet und patcht Maps automatisch (allein und zusammen mit bearinmind, in beiden Reihenfolgen), danach läuft Maps im Emulator. Neue Maps-Version prüfen: APKM im Release `maps-apk` hochladen → *Actions* → *Test* → *Run workflow*.

> In Deutschland dürfen Fahrer Blitzer-Warner während der Fahrt nicht benutzen (§ 23 Abs. 1c StVO).
