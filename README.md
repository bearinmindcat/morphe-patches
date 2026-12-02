# Blitzer.de Morphe patch

Blitzer.de in Google Maps: Blitzer, Kontrollen, Staus, Baustellen und Sperrungen als Pins auf der Karte, Warnungen auf der Route, Sperrungen umfahren, Pins antippen für die Infos, auf Wunsch Waze-Meldungen (blau). Ohne feste Versionsliste: lässt sich auf jede Maps-Version anwenden, allein, zusammen mit den Patches von bearinmind oder auf bearinminds schon gepatchtes Maps. Was eine Maps-Version nicht hergibt, fällt einzeln weg (Einstellungen → *Diagnose*).

**Melden:** auf der Karte an der Stelle gedrückt halten → im Kästchen erscheint „📣 Hier melden“ (bis der gesetzte Punkt wieder weg ist) → Blitzer, Polizei oder Gefahr wählen. Die Meldung geht mit einem Link zur Stelle an die Verkehrsredaktion von Blitzer.de (WhatsApp, Telegram oder kostenlose Hotline, wie auf [blitzer.de/melden](https://www.blitzer.de/melden/)), ohne die Blitzer.de-App – abschicken tippst du im Messenger selbst. Wo du gerade bist: im Kästchen „📣 Melden“ (mit Vorschlag, z. B. Stauende nach starkem Bremsen).

**Bildschirm aus – Vibrationswarnung:** Maps öffnen, Bildschirm ausschalten: Vor Blitzern und Polizeikontrollen (nicht bei Sperrungen, Staus, Baustellen) vibriert das Handy in einem eigenen Muster, 200 m davor ein zweites, kürzeres. Läuft als Benachrichtigung „Blitzer-Wächter“, sobald Maps offen ist. Für Zuverlässigkeit in den Einstellungen unter *Wie gewarnt wird* „Bereit“ prüfen (Akku-Optimierung für Maps aus).

**Das Kästchen** zeigt je nach Lage etwas anderes: auf der Karte, was im Bild ist (klein, wenn nichts los ist); bei der Routenwahl, was auf der Route liegt, samt Stau-Verzögerung und Vergleich der Alternativen; in der Navigation das Nächste und die zwei danach, die Abschnittskontrolle mit dem Tempo, das du noch fahren darfst, und dein Tempo neben dem Limit. Sperrungen nur mit gewählter Route. Es weicht Maps' Knöpfen aus, wird beim Verschieben der Karte blass, hat in der Navigation eine eigene Position und größere Knöpfe. Antippen: Schnellschalter, Infos, ausblenden, Listen; der farbige Punkt erklärt sich beim Antippen.

## Einrichten

1. [Morphe](https://morphe.software) installieren.
2. Diese Quelle hinzufügen: **[morphe.software/add-source?github=tro123N/morphe-patches](https://morphe.software/add-source?github=tro123N/morphe-patches)**
3. Die Quelle von bearinmind dazu: beide zusammen funktionieren.
4. In Morphe Google Maps (APKM, beliebige Version) wählen, **Blitzer.de Morphe patch** anhaken, patchen, installieren.
   Ohne Root lässt sich Maps nur neben das vorinstallierte Maps installieren: dafür bei bearinmind „Change package name“ angehakt lassen.
5. Maps öffnen und den Standort erlauben.

**Einstellungen:** mit bearinminds Patches im Konto-Menü von Maps unter „Waze & external data source“ → „Blitzer.de“; sonst das Blitzer-Kästchen oben rechts antippen → „⚙️ Einstellungen“, oder das Maps-Symbol gedrückt halten → „Blitzer.de“. Unter *Diagnose* steht, was in deiner Maps-Version aktiv ist – und unter „Bildrate in der Navigation“, wie flüssig die letzte Navigation lief (Karte in Bildern/s, Bildschirm in Hz) und was sie bremst: Maps zeichnet die Navigation mit 30 Bildern/s, im Energiesparmodus nur mit 10; bearinminds „120 refresh rate“ hebt die 30 an, die 10 nicht. Unter „🔄 Laden, offline und Sprache“ → „Sprache · Language · Langue“ gibt es das Einstellungsmenü auf Deutsch (Standard), Englisch oder Französisch; Warnungen, Kästchen und Ansage bleiben bei Französisch deutsch.

**Waze-Meldungen:** brauchen Waze mit dem bearinmind-Patch „Share alerts with Maps“. Damit nichts doppelt kommt: „Waze-Meldungen nur über Blitzer.de“ einschalten (blendet bearinminds Waze-Pins und -Ton aus).

## Testen

Jeder Push baut, testet und patcht Maps automatisch (allein, mit bearinmind in beiden Reihenfolgen und auf bearinminds fertigem APK), danach läuft Maps im Emulator. Routen und Navigation gibt Google dem Emulator nicht, auch nicht dem Original-Maps: die nur am Handy prüfen. Neue Maps-Version prüfen: APKM im Release `maps-apk` hochladen → *Actions* → *Test* → *Run workflow*.

> In Deutschland dürfen Fahrer Blitzer-Warner während der Fahrt nicht benutzen (§ 23 Abs. 1c StVO).
