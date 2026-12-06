# 📷 Blitzer.de für Google Maps

[![Built for Morphe](https://img.shields.io/badge/Built%20for-Morphe-1E5AA8?style=flat-square)](https://morphe.software)
[![Release](https://img.shields.io/github/v/release/tro123N/morphe-patches?style=flat-square)](https://github.com/tro123N/morphe-patches/releases/latest)
[![Enthält bearinmind patches](https://img.shields.io/badge/enth%C3%A4lt-bearinmind%20patches-orange?style=flat-square)](https://github.com/bearinmindcat/morphe-patches)

Ein Patch-Bundle für [Morphe](https://morphe.software), das **Blitzer.de** in Google Maps bringt: Blitzer, Kontrollen, Staus, Baustellen und Sperrungen direkt auf Maps' Karte, mit Warnungen auf der Route oder im Fahrmodus.

> [!NOTE]
> **Enthält alle Google-Maps-Patches von bearinmind** ([bearinmindcat/morphe-patches](https://github.com/bearinmindcat/morphe-patches), GPLv3, von bearinmindcat).
> Sie werden jeden Tag automatisch auf bearinminds neueste Version gebracht (`tools/sync_bearinmind.py`, Stand in `vendor/bearinmind.txt`) und hier unverändert mitgeliefert – du brauchst für Maps nur diese eine Quelle.
> Fehler in bearinminds Patches bitte bei bearinmind melden; Fragen zu diesem Bundle hier.

## Installieren

1. [Morphe Manager](https://morphe.software) installieren.
2. Quelle hinzufügen: [morphe.software/add-source?github=tro123N/morphe-patches](https://morphe.software/add-source?github=tro123N/morphe-patches)
3. In Morphe Google Maps (APKM) wählen, die gewünschten Patches anhaken (bearinminds und **Blitzer.de Morphe patch**), patchen, installieren.
   Ohne Root: „Change package name“ angehakt lassen (Maps kommt dann neben das vorinstallierte Maps).
   Hast du bearinminds Quelle auch hinzugefügt, wähle seine Maps-Patches dort ab – sonst wären sie doppelt.
4. Maps öffnen und den Standort erlauben.

## Was der Patch kann

| Funktion | Kurz erklärt |
|---|---|
| 📍 **Auf der Karte** | Mobile und feste Blitzer, Polizeikontrollen, Staus, Unfälle, Baustellen und Sperrungen als Pins auf Maps' eigener Karte – live von Blitzer.de, jede Minute abgeglichen. Pin antippen zeigt die Infos (gemeldet, bestätigt, Tempo, Beschreibung). Sperrungen als rote Linie. |
| 🔔 **Warnungen** | Vor dem nächsten Blitzer oder der nächsten Gefahr: Kästchen mit Meter-Countdown, Ton, Ansage, Vibration, leuchtender Bildschirmrand und Vorschau. Abschnittskontrolle mit deinem Ø-Tempo und dem, was du noch fahren darfst. Auf Wunsch nur, wenn du zu schnell bist. |
| 🧭 **Einrichtung** | Beim ersten Start fragt ein kurzer Assistent das Wichtigste ab: Sprache, wovor gewarnt wird, Gefahren, wie gewarnt wird, Fahrmodus und Hintergrund. Jederzeit wieder startbar. |
| 🎚️ **Was wo erscheint** | Für jede Art einzeln: auf der Karte, still im Kästchen oder mit Warnung (Ton, Ansage, Blinken). Die drei Stufen passen sich gegenseitig an, nichts widerspricht sich. Standard: Blitzer und Polizei mit Warnung, Staus, Baustellen und Sperrungen nur im Kästchen. |
| 🚗 **Fahrmodus** | Ohne Route trotzdem wie auf einer Route gewarnt: per Knopf oder automatisch ab 20 km/h (einstellbar, standardmäßig aus). Der Patch erkennt aus den Straßen von OpenStreetMap, wo du wahrscheinlich hinfährst (3–10 km voraus), zeigt den Weg als blaue Linie mit eingefärbten letzten Metern vor jedem Blitzer (Farbe und Meter wie bei der Route), die Karte folgt dir. Knopf auf der Karte und/oder im Kästchen. |
| ↔️ **Gegenrichtung** | Ab 20 km/h, mit und ohne Route: erkennt anhand der Straßen von OpenStreetMap deine Fahrbahn und warnt nicht vor Blitzern auf der Gegenfahrbahn (Autobahn, Straßen mit getrennten Fahrbahnen). Abschaltbar. |
| 🛣️ **Route** | Was auf der gewählten Route liegt, mit Stau-Verzögerung; Vergleich der Alternativrouten; Route vor Blitzern einfärben; Sperrungen per Knopf umfahren. |
| 🗂️ **Kästchen oben rechts** | Sieht aus wie ein Teil von Maps: Maps' Farben (hell, dunkel, nachts dunkel), Google Sans, Maps' Symbole statt Emojis. Zeigt je nach Lage, was zählt: was im Bild ist, was auf der Route liegt und wie die anderen Routen abschneiden, oder in der Navigation das Nächste mit Entfernung und Fahrzeit, einen Streifen der nächsten Kilometer – und wenn auf 5 km nichts kommt, nur „Frei für 12 km“. Warnung mit Ring, der sich bis zum Blitzer schließt, und echtem Tempolimit-Schild. Antippen öffnet Schnellschalter und Listen, eine Zeile antippen ihre Details, lange drücken schaltet 1 Stunde stumm; in Ruhe ein runder Knopf wie die von Maps; verschiebbar. |
| 📣 **Melden** | Auf der Karte gedrückt halten → „Hier melden“: Blitzer und Polizei an die Verkehrsredaktion von Blitzer.de (WhatsApp oder Telegram, wie auf [blitzer.de/melden](https://www.blitzer.de/melden/)); Gefahren über die Blitzer.de-App oder Maps' Melden-Knopf in der Navigation – die Redaktion nimmt nur Blitzer an. |
| 📳 **Bildschirm aus** | Vibrationswarnung vor Blitzern und Kontrollen, auch mit ausgeschaltetem Bildschirm. |
| 🔵 **Waze** | Waze-Meldungen blau dazu – braucht Waze mit bearinminds Patch „Share alerts with Maps“. |
| 💾 **Offline** | Feste Blitzer für die Umgebung oder ganz Deutschland aufs Handy speichern. |
| 🌐 **Sprache** | Alles auf Deutsch (Standard), Englisch oder Französisch: Einstellungen, Kästchen, Warnungen und Sprachansage. |
| 🩺 **Diagnose** | Zeigt, was in deiner Maps-Version läuft, wie flüssig die Navigation war, und hat eine Aufnahme für die Fehlersuche. |

Alles lässt sich einzeln ein- und ausschalten. **Einstellungen:** in Maps im Konto-Menü unter „Waze & external data source“ → „Blitzer.de“, oder das Kästchen oben rechts antippen → „⚙️ Einstellungen“.

Der Patch hat keine feste Liste von Maps-Versionen. Was eine Version nicht hergibt, fällt einzeln weg; unter *Diagnose* steht, was aktiv ist.

## Daten

Blitzer und Gefahren kommen von [Blitzer.de](https://www.blitzer.de), Waze-Meldungen aus der Waze-App auf dem Handy. Der Fahrmodus nutzt Straßendaten © [OpenStreetMap](https://www.openstreetmap.org/copyright)-Mitwirkende (ODbL) über Overpass; sie werden pro Gebiet einmal geladen und 30 Tage auf dem Handy gespeichert.

Die Symbole im Kästchen sind Googles [Material Symbols](https://github.com/google/material-design-icons) (Apache License 2.0, siehe [licenses/material-symbols-LICENSE.txt](licenses/material-symbols-LICENSE.txt)); `tools/gen_icons.py` schreibt sie nach `Icons.java`. Die Schrift Google Sans kommt aus Maps selbst und ist nicht im Patch enthalten.

## Entwicklung

Jeder Push baut den Patch, führt die Tests aus und patcht Maps automatisch mit bearinminds Patches. Routen, Navigation und Fahrmodus lassen sich nur am Handy prüfen.

> [!WARNING]
> In Deutschland dürfen Fahrer Blitzer-Warner während der Fahrt nicht benutzen (§ 23 Abs. 1c StVO).
