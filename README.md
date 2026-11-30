# Blitzer.de Morphe patch

Blitzer.de in Google Maps: Blitzer, Kontrollen, Staus, Baustellen und Sperrungen als Pins auf der Karte, Warnungen auf der Route, Sperrungen umfahren, auf Wunsch Waze-Meldungen (blau). Ohne feste Versionsliste: lässt sich auf jede Maps-Version anwenden, allein, zusammen mit den Patches von bearinmind oder auf bearinminds schon gepatchtes Maps. Was eine Maps-Version nicht hergibt, fällt einzeln weg (Einstellungen → *Diagnose*).

## Einrichten

1. [Morphe](https://morphe.software) installieren.
2. Diese Quelle hinzufügen: **[morphe.software/add-source?github=tro123N/morphe-patches](https://morphe.software/add-source?github=tro123N/morphe-patches)**
3. Optional die Quelle von bearinmind dazu: beide zusammen funktionieren.
4. In Morphe Google Maps (APKM, beliebige Version) wählen, **Blitzer.de Morphe patch** anhaken, patchen, installieren.
   Ohne Root lässt sich Maps nur neben das vorinstallierte Maps installieren: dafür bei bearinmind „Change package name“ angehakt lassen.
5. Maps öffnen und den Standort erlauben.

**Einstellungen:** mit bearinminds Patches im Konto-Menü von Maps unter „Waze & external data source“ → „Blitzer.de“; sonst das Blitzer-Kästchen oben rechts gedrückt halten → „Blitzer.de-Einstellungen“, oder das Maps-Symbol gedrückt halten → „Blitzer.de“. Unter *Diagnose* steht, was in deiner Maps-Version aktiv ist.

**Waze-Meldungen:** brauchen Waze mit dem bearinmind-Patch „Share alerts with Maps“. Damit nichts doppelt kommt: „Waze-Meldungen nur über Blitzer.de“ einschalten (blendet bearinminds Waze-Pins und -Ton aus).

## Testen

Jeder Push baut, testet und patcht Maps automatisch (allein, mit bearinmind in beiden Reihenfolgen und auf bearinminds fertigem APK), danach läuft Maps im Emulator. Routen und Navigation gibt Google dem Emulator nicht, auch nicht dem Original-Maps: die nur am Handy prüfen. Neue Maps-Version prüfen: APKM im Release `maps-apk` hochladen → *Actions* → *Test* → *Run workflow*.

> In Deutschland dürfen Fahrer Blitzer-Warner während der Fahrt nicht benutzen (§ 23 Abs. 1c StVO).
