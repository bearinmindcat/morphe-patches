<h1><img width="100" src="docs/icons/avatar.png" alt="bearinmind patches" align="absmiddle"> bearinmind patches</h1>

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](https://www.gnu.org/licenses/gpl-3.0)
[![Built for Morphe](https://img.shields.io/badge/Built%20for-Morphe-1E5AA8?style=flat-square)](https://morphe.software)

I'll continue to support patches for apps I use & apps that I get requests for (either for specific features or premium unlocking). Below is a short description of how to install my patches on morphe!

Install Morphe Manager if you have not yet: https://morphe.software

[Click here to add bearinmind patches to Morphe Manager](https://morphe.software/add-source?github=bearinmindcat/morphe-patches)

Select the app you want to patch inside Morphe Manager, follow all instructions shown.

## Patches

<!-- PATCHES_START -->
> **[v2.12.1](https://github.com/bearinmindcat/morphe-patches/releases/tag/v2.12.1)**&nbsp;&nbsp;•&nbsp;&nbsp;`main`&nbsp;&nbsp;•&nbsp;&nbsp;322 patches total
<details>
<summary><img src="docs/icons/pin-google.png" width="20" height="20" align="top"> Google Maps&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/pin-ungoogled.png" width="20" height="20" align="top"> Ungoogled Maps&nbsp;&nbsp;•&nbsp;&nbsp;40 patches</summary>
<br>

<p>
<img src="docs/screenshots/com.google.android.apps.maps/1-account-menu.png" width="19%" alt="Account menu" title="Account menu">
<img src="docs/screenshots/com.google.android.apps.maps/2-customization.png" width="19%" alt="Customization" title="Customization">
<img src="docs/screenshots/com.google.android.apps.maps/3-offline-maps.png" width="19%" alt="Offline maps" title="Offline maps">
<img src="docs/screenshots/com.google.android.apps.maps/4-navigation.png" width="19%" alt="Navigation" title="Navigation">
<img src="docs/screenshots/com.google.android.apps.maps/5-navigation-zoomed-out.png" width="19%" alt="Navigation zoomed out" title="Navigation zoomed out">
</p>

**Supported version(s):** 26.44.06.1006895251

| Patch | Description | Options |
|----------|----------------|-----------|
| [120 refresh rate](#120-refresh-rate) | Lifts the 60 Hz limit Maps puts on itself, on the app and on the map, so it can run at your screen's full refresh rate (such as 120 Hz), with an option to hold it to 60 Hz while navigating instead. Uses more battery, most of all while navigating. Off by default: switch it on on the Customization screen. |  |
| [Account sheet cleanup](#account-sheet-cleanup) | Removes the "More from this app" label from the account sheet, and keeps the sheet open when you come back from Settings or Customization or tap "Your profile", instead of dropping back to the map. |  |
| [Add microG-RE support](#add-microg-re-support) | Builds microG Maps, a separate app that signs in to your Google account through microG-RE (MicroG-RE or ReVanced GmsCore). Not for root installs; for original microG, use Add original microG support. |  |
| [Add original microG support](#add-original-microg-support) | Signs in through original microG on ROMs with signature spoofing. Keeps Maps' own package name; allow signature spoofing for it. |  |
| [Any media app](#any-media-app) | Navigation's Default media app (Settings > Navigation) offers every music and podcast app that works with Android Auto, such as Poweramp, also where Google switches media controls off. Spotify connects like the other apps; YouTube Music only connects to Google's own Maps. |  |
| [Avoid Flock cameras](#avoid-flock-cameras) | Steers driving directions around Flock cameras: when Google's route passes one, a camera-free way is worked out with BRouter, an OpenStreetMap router, and Maps asks Google again for a route through it, so Google still times and navigates the trip, and keeps it through reroutes. A detour longer than half again the distance is dropped. Off until turned on in Waze & external data source, with Flock cameras; your route's start and end go to brouter.de. Trips with stops are left as they are. |  |
| [Better offline maps](#better-offline-maps) | Reworks the offline area picker: zooming out really selects more instead of being shrunk to Google's size cap, the box can be resized by dragging its edges and corners, a large area is split into several downloads whose true total size is shown, and areas already downloaded are drawn on the map. Can be turned off on the Customization screen. |  |
| [Black theme](#black-theme) | AMOLED-black theme. Pins Maps' own dark mode and its separate navigation colour scheme, and remaps colour resources, drawable fills and draw-time paints so no surface is left grey. |  |
| [Blue pin](#blue-pin) | Chromium-coloured flat map pin on every in-app product logo and the search bar's leading icon. |  |
| [Bypass Play Services checks](#bypass-play-services-checks) | Makes Maps' bundled Play services signature and availability checks always pass, so it runs re-signed and with Play services disabled or absent, and lets it load tiles, search and routing by sending Google's own package and certificate in the identity headers the Maps backend checks. Where Play services or Android Auto rejects the re-signed app, Maps degrades instead of crashing. Also skips Google's "isn't Play Protect certified" page, and with no Play services at all uses Android's own Cronet so the map still loads. |  |
| [Change app name](#change-app-name) | Sets the launcher and in-app app name. | • App name |
| [Change package name](#change-package-name) | Installs alongside stock Google Maps under its own package name. On by default, because stock Maps comes built into most phones and cannot be replaced by a patched copy. | • Package name |
| [Current locality](#current-locality) | Shows the city, county & state near the speedometer while navigating, reverse-geocoded from GPS with Android's own Geocoder; off until turned on in Customization. |  |
| [Customization screen](#customization-screen) | Adds a Customization row under Settings on the account sheet and at the top of Settings, with switches for the patches here that can be turned back off inside the app. |  |
| [Don't duck media for voice guidance](#don-t-duck-media-for-voice-guidance) | Navigation's spoken prompts no longer take audio focus, so music and podcasts keep their volume instead of being ducked or paused. Off by default. |  |
| [Drive with Waze](#drive-with-waze) | Adds a Drive with Waze action next to Directions on a place sheet, shown only when Waze is installed. |  |
| [Flock cameras](#flock-cameras) | Puts Flock and other license plate reader cameras on the map, from OpenStreetMap -- the cameras DeFlock's volunteers map -- and chimes and shows a note when one is coming up ahead. Off until turned on in Waze & external data source, a row on the account sheet, because it downloads the ones near you from an OpenStreetMap server, over the same area as the speed cameras. |  |
| [Follow playing media](#follow-playing-media) | Navigation's media controls show what any app is playing (needs notification access). |  |
| [Hide ads and clutter](#hide-ads-and-clutter) | Hides promoted map pins (on the map, in search results and along a route) and "Sponsored" search results, Gemini's AI summaries ("Know before you go" and the review summary), the row of businesses under an address on its place sheet, the home tab's Explore feed, the Explore / Contribute / You tabs and the share sheet Maps opens on a screenshot. Each can be switched back on on the Customization screen. |  |
| [Hide reviews](#hide-reviews) | Removes the Reviews tab and review quotes ("Related to your search", the place's own review snippets) from place sheets, keeping the rating and its star row. Off by default. |  |
| [Legacy icon](#legacy-icon) | Uses the flat multicolour pin Maps had before the 2025 gradient icon as the launcher icon and on the screen Maps opens with. With Add microG-RE support, microG's C sits in the pin's circle. |  |
| [Light map](#light-map) | Adds a Customization switch that keeps the map light while Maps' menus are dark. |  |
| [Location provider toggle](#location-provider-toggle) | Adds a Location source choice to the Customization screen: Android's own location providers, microG-RE's or Google Play services' fused provider. With Android, neither is ever asked for a location. A source that is missing or disabled is never used, so location keeps working without it. Also keeps the network (Wi-Fi/cell) provider registered when no fused provider answers, instead of GPS only, so a fix does not go stale indoors. | • Default to Play services location |
| [Map region](#map-region) | Adds a Customization option to pick the country the map's names and borders are shown for. |  |
| [Media panel can be closed](#media-panel-can-be-closed) | Navigation's media button stays above the media controls, so they can be closed again; the lowered sheet ends right below them and the row of media apps scrolls. |  |
| [Offline saved places](#offline-saved-places) | Save places without a Google account, kept only on the phone: Save opens Maps' own "Place saved" sheet (Want to go, Travel plans, Starred places, Favorites, your own lists, a note), and a "Local saved" row on the account sheet rebuilds Maps' You tab -- your recent places, your lists and labels (Home, Work, your own) -- with export and import (backup file, KML, Google Takeout's saved lists and Saved Places.json, several files or the whole Takeout .zip at once). It also has a Timeline: where the phone has been, grouped into days and visits, kept only on the phone, with GPX export. Recording is off until switched on there; it shows a notification while it runs. With Add microG-RE support, Maps' own Save keeps syncing to your account and Local saved instead copies the account's saved lists to the phone (Pull from Google account). |  |
| [Power saving mode](#power-saving-mode) | Brings the Pixel-only power saving mode to every phone: while driving with navigation, press the power button and Maps shows only key information such as the next turn on a black screen. Turn it on or off in Settings > Navigation > Power saving mode. Pixels that have it built in keep Google's own version unless Power saving mode is turned on in Power Saving Options, a row on the account sheet under Customization, which also has: a navigation button that opens the power saving screen without locking the phone, switching to it by itself when idle, the normal screen near turns, a speedometer on it, a lower frame rate, its black map in navigation or all over Maps, and Keep traffic, which keeps that map normal -- with live traffic -- instead of switching to black. |  |
| [Proxy](#proxy) | Adds a Proxy screen to Customization that sends Maps' own traffic, map data included, through an HTTP proxy -- for example Orbot's (127.0.0.1:8118) to use Tor. Map data never falls back to a direct connection: if the proxy stops, Maps stops loading. Needs a recent Play services network engine (Cronet); Maps warns when it cannot take the proxy. |  |
| [Rectangle shapes](#rectangle-shapes) | Squares off rounded corners across the UI, including the two round navigation buttons. |  |
| [Remove permissions](#remove-permissions) | Removes permissions that only serve Google-account features or Google's data collection: background location, physical activity, contacts, microphone (voice search stops working), camera (Lens and Live View stop working), car speed, advertising ID, push messages and Google services settings. Left out with Add microG-RE support, whose account features need them. |  |
| [Remove sign-in prompts](#remove-sign-in-prompts) | Removes Google's sign-in prompts: the first-launch "Make it your map" page, the search screen's "Tired of typing?" card and the account sheet's "Sign in" pill. Tapping "Your profile" (or the pill, where it still shows) answers with a "Can't sign in" toast instead of nothing. With Add microG-RE support, which signs in, only the first-launch page and the card go. |  |
| [Remove telemetry](#remove-telemetry) | Points the Firebase Installations and Play services compliance check-ins at an unresolvable host, turns Firebase Analytics off, stops every ad impression and click ping from being sent, and deregisters Google's logging, performance-monitoring, survey and Location History libraries and the on-device federated-learning services. With Add microG-RE support, Firebase Installations and Location History are left alone, so Timeline, account sync and push messages keep working. |  |
| [Review counts in navigation search](#review-counts-in-navigation-search) | Places found while navigating show their review count next to the rating. |  |
| [Speed cameras](#speed-cameras) | Chimes and shows a note when a speed or red light camera is coming up ahead, and puts the cameras on the map, from OpenStreetMap. Off until turned on in Waze & external data source, a row on the account sheet, because it downloads the cameras near you from an OpenStreetMap server -- an area you choose there, about 25 to 175 km across. |  |
| [Speeding chime](#speeding-chime) | Plays a chime when your speed passes the speed limit during navigation, as Waze does. Maps itself only turns its speedometer red. When it chimes is chosen in Waze & external data source, a row on the account sheet. |  |
| [Swipe to switch media app](#swipe-to-switch-media-app) | Swipe left/right on navigation's media controls to switch to the next/previous app. |  |
| [Trim account menu](#trim-account-menu) | Removes Your Timeline, Location sharing, Your data in Maps and Help & feedback from the account sheet. Left out with Add microG-RE support, whose account features need them. |  |
| [Waze alerts](#waze-alerts) | Shows the alerts a Waze on the same phone is tracking -- police to begin with, and any of crashes, hazards, traffic jams, closures and speed cameras -- as pins on the map, with a chime and a note as one comes up ahead. Off until turned on in Waze & external data source. Waze has to be patched with Share alerts with Maps, signed in and open; in the background is enough. |  |
| [WhatsApp button](#whatsapp-button) | Adds a WhatsApp action next to Call on a business's place sheet, shown only when WhatsApp or WhatsApp Business is installed. |  |
| [Zoom controls in navigation](#zoom-controls-in-navigation) | Adds +, − and reset tiles during turn-by-turn that change the navigation zoom while the camera keeps following the car. |  |

</details>

<details>
<summary><img src="docs/icons/alltrails.png" width="20" height="20" align="top"> AllTrails&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/alltrails-black.png" width="20" height="20" align="top"> AllTrails&nbsp;&nbsp;•&nbsp;&nbsp;9 patches</summary>
<br>

**Supported version(s):** 26.3.20

| Patch | Description | Options |
|----------|----------------|-----------|
| [2D / 3D compass](#2d-3d-compass) | Adds a 2D / 3D compass switch to the Experimental screen. With it on, tapping the compass in navigate mode switches the map between the tilted 3D view and a flat, north-up 2D map the way Google Maps' does, from any state (following you, panned away, paused), and brings the map back to you. The compass shows a single north arrow in 2D, and the next navigation starts in the mode you used last. |  |
| [Better filters](#better-filters) | Adds a Better filters switch to the Experimental screen. With it on, the trail filter's sliders move in finer steps over the same ranges: Rating in 0.1 stars (instead of Any, 3.5, 4 and 4.5), Length in 0.1 mi, Elevation gain in 10 ft, Highest point in 100 ft and Distance away in 1 mi (metric: 0.1 km, 5 m, 50 m, 1 km). |  |
| [Better tracking](#better-tracking) | Adds a Better tracking switch to the Experimental screen. With it on, recordings work the way Gaia GPS records: the phone's GPS directly with every fix delivered live (no Play services batching), fixes worse than 65 m or physically impossible dropped, points kept 3 m apart, no trail-biased smoothing, and elevation converted to sea level and counted in 2 m steps. |  |
| [Black icon](#black-icon) | Uses a white AllTrails logo on black for the launcher icon and the splash screen, instead of green on dark green, so this build is easy to tell apart from the stock app. |  |
| [Change package name](#change-package-name) | Installs alongside stock AllTrails under its own package name. | • Package name |
| [Experimental screen](#experimental-screen) | Adds an Experimental row to your profile's menu, under Edit profile and Share profile, that opens an Experimental screen. |  |
| [Remember filters](#remember-filters) | Adds a Remember filter states switch to the Experimental screen. With it on, the trail filters you set (length, elevation, rating, difficulty, activities, features and the rest, but not Distance away) stay set when you go back to the home screen and after the app restarts, instead of resetting. |  |
| [Remove telemetry](#remove-telemetry) | No analytics, attribution, crash reports, surveys or session replay. | • Keep push notifications |
| [Theme](#theme) | Adds a Theme choice to the Experimental screen: Follow phone, Light, Dark or AMOLED black (dark with pure black backgrounds). AllTrails itself only follows the phone. |  |

</details>

<details>
<summary><img src="docs/icons/gmail.png" width="20" height="20" align="top"> Gmail&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/gmail.png" width="20" height="20" align="top"> Gmail&nbsp;&nbsp;•&nbsp;&nbsp;17 patches</summary>
<br>

**Supported version(s):** 2026.12.07.1044564123.Release, 2026.11.02.1012472355.Release

| Patch | Description | Options |
|----------|----------------|-----------|
| [Add microG-RE support](#add-microg-re-support) | Builds microG Gmail, a separate app next to the built-in Gmail that signs in through microG-RE. Not for root installs. | • Keep Gmail's icon and name<br>• Package name<br>• Background sync (minutes) |
| [Black theme](#black-theme) | Pure black dark mode. |  |
| [Block remote images](#block-remote-images) | Loads images in mail only when you tap Show pictures, so tracking pixels don't fire when you open it. |  |
| [Block tracking pixels](#block-tracking-pixels) | Drops tiny or hidden images and known tracker hosts once pictures are shown, not normal images. |  |
| [Change app name](#change-app-name) | Renames Gmail on the home screen. | • App name |
| [Extra compact list](#extra-compact-list) | A list-density switch in Settings (off by default) that tightens the conversation list further than Gmail's own Compact. | • Square sender pictures |
| [Hide AI](#hide-ai) | Hides Gemini, Help me write, Polish, summaries, the AI inbox and Gemini replies. |  |
| [Hide Compose button](#hide-compose-button) | A Settings switch (off by default, stock otherwise) that removes the floating Compose button from the conversation list. |  |
| [Hide ads](#hide-ads) | Removes sponsored mail from the inbox, Promotions and Social. |  |
| [Hide sender pictures](#hide-sender-pictures) | A Settings switch (off by default, stock otherwise) that hides sender pictures and letter tiles in the conversation list. |  |
| [Hide upsells](#hide-upsells) | Hides storage nags and Google One, Gemini and Workspace upgrade offers. |  |
| [Mark as read in notifications](#mark-as-read-in-notifications) | Adds Mark as read to new-mail notifications of Exchange, IMAP and POP3 accounts. |  |
| [Open to All inboxes](#open-to-all-inboxes) | A Settings switch (off by default, stock otherwise) that makes a plain launch open All inboxes. |  |
| [Remove telemetry](#remove-telemetry) | Stops logging, surveys, promo fetches and link-click tracking. |  |
| [Skip Play Protect screen](#skip-play-protect-screen) | Keeps Gmail working where Google shows "This device isn't Play Protect certified". |  |
| [Strip link trackers](#strip-link-trackers) | Opens links without Google's redirect and without utm and click-tracking parameters. |  |
| [Turn off Smart Compose](#turn-off-smart-compose) | Turns off Smart Compose and Smart Reply, so what you type isn't sent to Google for suggestions. |  |

</details>

<details>
<summary><img src="docs/icons/photos.png" width="20" height="20" align="top"> Google Photos&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/photos.png" width="20" height="20" align="top"> Google Photos&nbsp;&nbsp;•&nbsp;&nbsp;4 patches</summary>
<br>

**Supported version(s):** 8.1.0.1016919706

| Patch | Description | Options |
|----------|----------------|-----------|
| [Add microG-RE support](#add-microg-re-support) | Builds microG Photos, a separate app next to the built-in Photos that signs in through microG-RE. Not for root installs. | • Keep Photos's icon and name<br>• Package name |
| [Hide AI](#hide-ai) | Hides Ask Photos, Gemini, Help me edit, Magic Editor, Remix and the other generative tools. |  |
| [Hide promos](#hide-promos) | Hides Google One storage offers, backup nags, print offers and "try this" promos. |  |
| [Remove telemetry](#remove-telemetry) | Stops Firebase Analytics, logging, surveys and promo fetches. |  |

</details>

<details>
<summary><img src="docs/icons/translate.png" width="20" height="20" align="top"> Google Translate&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/translate.png" width="20" height="20" align="top"> Google Translate&nbsp;&nbsp;•&nbsp;&nbsp;5 patches</summary>
<br>

**Supported version(s):** 10.44.66.1019099605.2-release

| Patch | Description | Options |
|----------|----------------|-----------|
| [Add microG-RE support](#add-microg-re-support) | Builds microG Translate, a separate app next to Google Translate that signs in through microG-RE. Not for root installs. | • Keep Translate's icon and name<br>• Package name |
| [Black theme](#black-theme) | Pure black dark mode. |  |
| [Hide AI](#hide-ai) | Hides Practice, the Gemini model picker, AI tools and AI promos; translations use the classic model. |  |
| [Remove sign-in prompts](#remove-sign-in-prompts) | Removes the "Back up your translation history" sheet and the Saved screen's sign-in card. |  |
| [Remove telemetry](#remove-telemetry) | Stops usage logging, performance reports, surveys, promo fetches and Google's push sign-up. |  |

</details>

<details>
<summary><img src="docs/icons/waze.png" width="20" height="20" align="top"> Waze&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/waze.png" width="20" height="20" align="top"> De-Waze&nbsp;&nbsp;•&nbsp;&nbsp;31 patches</summary>
<br>

**Supported version(s):** 5.27.5.0, 5.27.0.1, 5.26.90.901, 5.26.5.0, 5.24.5.0

| Patch | Description | Options |
|----------|----------------|-----------|
| [Alert distances](#alert-distances) | How early each alert is announced. | • Police<br>• Speed cameras<br>• Hazards<br>• Crashes<br>• Traffic jams<br>• Enforcement zones on streets<br>• Enforcement zones on highways<br>• Enforcement zones on freeways<br>• Blocked lanes<br>• Least distance between two alerts<br>• Reduced speed ahead<br>• Average speed zones<br>• Distance mode<br>• Multiplier |
| [All moods](#all-moods) | Unlocks every mood, beta ones too. |  |
| [Any media app](#any-media-app) | Lets Waze's audio player use any music app that works with Android Auto, and Spotify. |  |
| [Average speed zone bar](#average-speed-zone-bar) | Bar with progress and your average speed in an average speed zone, Android Auto too. Off until switched on. | • Position |
| [Beep every time over the limit](#beep-every-time-over-the-limit) | Repeats the speed-limit sound every time you go back over it, not just once per limit. |  |
| [Bigger alert pins](#bigger-alert-pins) | Bigger alert pins on the map. | • Pin size (%) |
| [Bigger speedometer](#bigger-speedometer) | Bigger speedometer and speed limit digits. | • Speed digits (dp)<br>• Speed digits, 100 and over (dp)<br>• Unit label (dp)<br>• Speed limit sign digits (sp)<br>• Speed limit sign digits, 100 and over (sp) |
| [Change app name](#change-app-name) | Renames Waze. | • App name |
| [Custom icon](#custom-icon) | Replaces the launcher icon, on the phone and in Android Auto, with your own image. | • Your own image<br>• Background<br>• Fill the whole icon |
| [Flock cameras](#flock-cameras) | Chime when a Flock camera is ahead, from OpenStreetMap. No map pins or routing. Off until switched on. |  |
| [Full black](#full-black) | True black dark mode for AMOLED screens. | • Black night map |
| [Hide Work shortcut](#hide-work-shortcut) | Removes the Work button when choosing a destination. |  |
| [Hide ads](#hide-ads) | Removes sponsored pins, stop ads and ad tracking. |  |
| [Hide share button](#hide-share-button) | Removes the Share button from the map's button column. |  |
| [Map skin](#map-skin) | Bigger map labels, a wider arrow and a warm day background. | • Map labels: huge<br>• Map labels: big<br>• Map labels: medium<br>• Map labels: small<br>• Navigation arrow head width<br>• Day map background (hex) |
| [Map theme](#map-theme) | Black or dark grey map by day and night. Menus keep their colours. | • Day map<br>• Night map |
| [Navigation distances](#navigation-distances) | Android Auto heads-up distances and the traffic bar threshold. | • Android Auto heads-up, normal roads (m)<br>• Android Auto heads-up, freeways (m)<br>• Traffic bar: time in traffic (s) |
| [No AI reporting](#no-ai-reporting) | Turns off Gemini voice reporting. |  |
| [No Google Assistant](#no-google-assistant) | Removes Google Assistant from Waze. |  |
| [Open without device location](#open-without-device-location) | Opens Waze with location off and uses it once it is on. Still needs the location permission. |  |
| [Patched YouTube Music](#patched-youtube-music) | Lets Waze's audio player use YouTube Music patched with Morphe or ReVanced. |  |
| [Remove permissions](#remove-permissions) | Removes contacts, calendar, phone, camera and advertising ID access. |  |
| [Remove sign-in prompts](#remove-sign-in-prompts) | Stops Waze's own reminder to register your account. |  |
| [Remove telemetry](#remove-telemetry) | No crash reports, usage stats or performance data. Traffic reporting stays. |  |
| [Report speed limit](#report-speed-limit) | Lets you correct speed limits from the speedometer (unverified). |  |
| [Share alerts with Maps](#share-alerts-with-maps) | Shows Waze alerts in Ungoogled Maps on this phone, which can start Waze for them. Waze must be signed in. |  |
| [Speed camera alerts](#speed-camera-alerts) | Chime when a speed camera is ahead, from OpenStreetMap, in any country. No map pins or routing. Off until switched on. | • Chime |
| [Speed camera sound at any speed](#speed-camera-sound-at-any-speed) | Plays the camera sound even when you are not speeding. |  |
| [Speed cameras everywhere](#speed-cameras-everywhere) | Camera and police alerts in every country. Camera warnings are illegal in some. |  |
| [Speed limit sign](#speed-limit-sign) | One speed limit sign style in every country. | • Sign style |
| [Stay awake in the background](#stay-awake-in-the-background) | Keeps Waze running without a route so its alerts keep reaching Maps. Uses more battery. | • Minutes in the background |

</details>

<details>
<summary><img src="docs/icons/yelp.png" width="20" height="20" align="top"> Yelp&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/yelp.png" width="20" height="20" align="top"> Yelp&nbsp;&nbsp;•&nbsp;&nbsp;4 patches</summary>
<br>

**Supported version(s):** 26.47.0-28264703

| Patch | Description | Options |
|----------|----------------|-----------|
| [Black theme](#black-theme) | Pure black dark mode. |  |
| [Hide ads](#hide-ads) | Removes sponsored results from search, the map, business pages and the home feed. |  |
| [Remove rating and update prompts](#remove-rating-and-update-prompts) | No "rate Yelp" or "update available" prompts. |  |
| [Remove telemetry](#remove-telemetry) | No analytics, attribution, crash reports or advertising ID. |  |

</details>

<details>
<summary><img src="docs/icons/tiktok.png" width="20" height="20" align="top"> TikTok&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/tiktok.png" width="20" height="20" align="top"> TikTok&nbsp;&nbsp;•&nbsp;&nbsp;4 patches</summary>
<br>

**Supported version(s):** 48.3.3

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change app icon](#change-app-icon) | Replaces the launcher icon with your own image. | • Your own image<br>• Background<br>• Fill the whole icon |
| [Change app name](#change-app-name) | Renames TikTok on the home screen. | • App name |
| [Change package name](#change-package-name) | Installs alongside the store TikTok under its own package name. | • Package name |
| [For You grid](#for-you-grid) | A grid of the videos your For You feed already has, with a Load more button for another page. Off by default. | • Open the grid when TikTok starts |

</details>

<details>
<summary><img src="docs/icons/pdfcraft.png" width="20" height="20" align="top"> PdfCraft&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/pdfcraft.png" width="20" height="20" align="top"> PdfCraft&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change app name](#change-app-name) | Renames PdfCraft on the home screen. | • App name |
| [Custom icon](#custom-icon) | Replaces the launcher icon with a PDF icon or your own image. | • Icon<br>• Your own image<br>• Background<br>• Fill the whole icon |

</details>

<details>
<summary><img src="docs/icons/kayak.png" width="20" height="20" align="top"> KAYAK&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/kayak.png" width="20" height="20" align="top"> KAYAK&nbsp;&nbsp;•&nbsp;&nbsp;6 patches</summary>
<br>

**Supported version(s):** 268.1

| Patch | Description | Options |
|----------|----------------|-----------|
| [Disable rating and update prompts](#disable-rating-and-update-prompts) | No rating, app update, sign-in or new-feature prompts. |  |
| [Hide ads](#hide-ads) | Hides sponsored results and ads in flight, stay and car results. |  |
| [Open links in browser](#open-links-in-browser) | Opens partner sites in a browser tab instead of the in-app web view. |  |
| [Remove telemetry](#remove-telemetry) | No analytics, attribution, session replay, crash reports or advertising ID. |  |
| [Show total price](#show-total-price) | Shows stay prices with taxes and fees included, the nightly price under them. |  |
| [Sort by price](#sort-by-price) | Results open sorted cheapest first, or by the sort you last picked. | • Remember sort |

</details>

<details>
<summary><img src="docs/icons/momondo.png" width="20" height="20" align="top"> momondo&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/momondo.png" width="20" height="20" align="top"> momondo&nbsp;&nbsp;•&nbsp;&nbsp;6 patches</summary>
<br>

**Supported version(s):** 268.1

| Patch | Description | Options |
|----------|----------------|-----------|
| [Disable rating and update prompts](#disable-rating-and-update-prompts) | No rating, app update, sign-in or new-feature prompts. |  |
| [Hide ads](#hide-ads) | Hides sponsored results and ads in flight, stay and car results. |  |
| [Open links in browser](#open-links-in-browser) | Opens partner sites in a browser tab instead of the in-app web view. |  |
| [Remove telemetry](#remove-telemetry) | No analytics, attribution, session replay, crash reports or advertising ID. |  |
| [Show total price](#show-total-price) | Shows stay prices with taxes and fees included, the nightly price under them. |  |
| [Sort by price](#sort-by-price) | Results open sorted cheapest first, or by the sort you last picked. | • Remember sort |

</details>

<details>
<summary><img src="docs/icons/hotelscom.png" width="20" height="20" align="top"> Hotels.com&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/hotelscom.png" width="20" height="20" align="top"> Hotels.com&nbsp;&nbsp;•&nbsp;&nbsp;3 patches</summary>
<br>

**Supported version(s):** 2026.47.1

| Patch | Description | Options |
|----------|----------------|-----------|
| [Hide One Key promos](#hide-one-key-promos) | Hides One Key sign-up sheets and banners. |  |
| [No rating prompts](#no-rating-prompts) | Hides the in-app "Rate this app" prompt. |  |
| [Remove telemetry](#remove-telemetry) | No analytics, crash reports or session replay; no AppsFlyer attribution; drops the advertising ID permissions. |  |

</details>

<details>
<summary><img src="docs/icons/tripadvisor.png" width="20" height="20" align="top"> Tripadvisor&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/tripadvisor.png" width="20" height="20" align="top"> Tripadvisor&nbsp;&nbsp;•&nbsp;&nbsp;4 patches</summary>
<br>

**Supported version(s):** 70.6

| Patch | Description | Options |
|----------|----------------|-----------|
| [Hide ads](#hide-ads) | Removes the banner ad unit from feeds, lists and trip details. |  |
| [Hide membership upsell](#hide-membership-upsell) | Removes the sign-up interstitial Tripadvisor sometimes shows for its Plus/rewards membership while navigating. |  |
| [No rating prompts](#no-rating-prompts) | Hides the in-app rating/survey prompt shown after viewing hotels, restaurants, attractions or places. |  |
| [Remove telemetry](#remove-telemetry) | No analytics, attribution or crash reports; drops the advertising ID permissions. |  |

</details>

<details>
<summary><img src="docs/icons/hostelworld.png" width="20" height="20" align="top"> Hostelworld&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/hostelworld.png" width="20" height="20" align="top"> Hostelworld&nbsp;&nbsp;•&nbsp;&nbsp;3 patches</summary>
<br>

**Supported version(s):** 9.112.1

| Patch | Description | Options |
|----------|----------------|-----------|
| [Hide urgency messages](#hide-urgency-messages) | Hides the "Only N beds/rooms left" and "Booked N times today" badges. |  |
| [Remember result sort](#remember-result-sort) | New searches keep the sort order you last picked instead of resetting to Recommended. |  |
| [Remove telemetry](#remove-telemetry) | No analytics, AppsFlyer/Usebutton attribution, Segment, Iterable push tracking or UXCam session recording; drops the advertising ID permissions. |  |

</details>

<details>
<summary>📱 Launchers&nbsp;&nbsp;•&nbsp;&nbsp;10 apps&nbsp;&nbsp;•&nbsp;&nbsp;15 patches</summary>
<br>
<blockquote>

<details>
<summary><img src="docs/icons/asus-launcher.png" width="20" height="20" align="top"> ASUS Launcher&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/asus-launcher.png" width="20" height="20" align="top"> ASUS Launcher&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 11.0.0.76_240920 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-ZenUI ROM support](#enable-non-zenui-rom-support) | Makes ASUS Launcher usable as a home screen on non-ZenUI ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/honor-home.png" width="20" height="20" align="top"> Honor Home&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/honor-home.png" width="20" height="20" align="top"> Honor Home&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 14.0.0.210 — needs Android 10 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-MagicOS ROM support](#enable-non-magicos-rom-support) | Makes Honor Home usable as a home screen on non-Honor ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/hyperos-launcher.png" width="20" height="20" align="top"> HyperOS Launcher&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/hyperos-launcher.png" width="20" height="20" align="top"> HyperOS Launcher&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** RELEASE-7.50.06.2372-06261924 — needs Android 14 or newer, RELEASE-5.39.40.11727-12151939 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-HyperOS ROM support](#enable-non-hyperos-rom-support) | Makes the HyperOS launcher usable as a home screen on non-Xiaomi ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/moto-launcher.png" width="20" height="20" align="top"> Moto App Launcher&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/moto-launcher.png" width="20" height="20" align="top"> Moto App Launcher&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 15 — needs Android 15 or newer, 13 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-Motorola ROM support](#enable-non-motorola-rom-support) | Makes Moto App Launcher usable as a home screen on non-Motorola ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/nothing-launcher.png" width="20" height="20" align="top"> Nothing Launcher&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/nothing-launcher.png" width="20" height="20" align="top"> Nothing Launcher&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 4.0.20 — needs Android 16 or newer, 3.3.14 — needs Android 15 or newer, 2.2.8 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-Nothing OS ROM support](#enable-non-nothing-os-rom-support) | Makes Nothing Launcher usable as a home screen on non-Nothing OS ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-one-ui-home.png" width="20" height="20" align="top"> One UI Home&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-one-ui-home.png" width="20" height="20" align="top"> One UI Home&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 18.0.07.59 — needs Android 15 or newer, 16.0.09.35 — needs Android 13 or newer, 15.1.03.75 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own One UI Home on Galaxy phones. | • Package name<br>• Home Up package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes One UI Home usable as a home screen on non-One UI ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/oneplus-launcher.png" width="20" height="20" align="top"> OnePlus Launcher (OxygenOS 11)&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/oneplus-launcher.png" width="20" height="20" align="top"> OnePlus Launcher (OxygenOS 11)&nbsp;&nbsp;•&nbsp;&nbsp;3 patches</summary>
<br>

**Supported version(s):** 5.2.66 — needs Android 10 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to the phone's own OnePlus Launcher (OxygenOS 11) on OPPO, realme and OnePlus phones (their system launcher is also "net.oneplus.launcher"). | • Package name |
| [Enable non-OxygenOS ROM support](#enable-non-oxygenos-rom-support) | Makes the old OxygenOS 11 OnePlus Launcher usable as a home screen on non-OxygenOS ROMs. |  |
| [Remove telemetry](#remove-telemetry) | Stops usage statistics to OPPO's statistics service on OnePlus phones. |  |

</details>

<details>
<summary><img src="docs/icons/coloros-launcher.png" width="20" height="20" align="top"> OnePlus System Launcher&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/coloros-launcher.png" width="20" height="20" align="top"> OnePlus System Launcher&nbsp;&nbsp;•&nbsp;&nbsp;3 patches</summary>
<br>

**Supported version(s):** 16.4.30 — needs Android 13 or newer, 15.6.24 — needs Android 11 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to the phone's own OnePlus System Launcher on OPPO, realme and OnePlus phones (their system launcher is also "com.android.launcher"). | • Package name |
| [Enable non-ColorOS ROM support](#enable-non-coloros-rom-support) | Makes OnePlus System Launcher usable as a home screen on non-ColorOS ROMs. |  |
| [Remove telemetry](#remove-telemetry) | Stops usage statistics and log uploads to OPPO on OPPO, OnePlus and realme phones. |  |

</details>

<details>
<summary><img src="docs/icons/pixel-launcher.png" width="20" height="20" align="top"> Pixel Launcher&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/pixel-launcher.png" width="20" height="20" align="top"> Pixel Launcher&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

| Patch | Description | Options |
|----------|----------------|-----------|
| [Icon pack](#icon-pack) | Adds an icon pack choice to Home settings. Root (mount) install only. |  |

</details>

<details>
<summary><img src="docs/icons/xperia-home.png" width="20" height="20" align="top"> Xperia Home&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/xperia-home.png" width="20" height="20" align="top"> Xperia Home&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 15 — needs Android 15 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-Xperia ROM support](#enable-non-xperia-rom-support) | Makes Xperia Home usable as a home screen on non-Xperia ROMs. |  |

</details>

</blockquote>
</details>

<details>
<summary>📱 Samsung Apps&nbsp;&nbsp;•&nbsp;&nbsp;33 apps&nbsp;&nbsp;•&nbsp;&nbsp;112 patches</summary>
<br>
<blockquote>

<details>
<summary><img src="docs/icons/samsung-calculator.png" width="20" height="20" align="top"> Samsung Calculator&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-calculator.png" width="20" height="20" align="top"> Samsung Calculator&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 12.4.00.13 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Calculator on Galaxy phones. | • Package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Calculator usable on non-One UI ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-calendar.png" width="20" height="20" align="top"> Samsung Calendar&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-calendar.png" width="20" height="20" align="top"> Samsung Calendar&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 12.8.01.0 — needs Android 15 or newer, 12.5.06.5 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Calendar on Galaxy phones. | • Package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Calendar installable and usable on non-One UI ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-capture.png" width="20" height="20" align="top"> Samsung Capture&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-capture.png" width="20" height="20" align="top"> Samsung Capture&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 6.2.12 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Samsung Capture on Galaxy phones (One UI Core). | • Package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Capture's screen recorder and editor usable on non-One UI ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-clock.png" width="20" height="20" align="top"> Samsung Clock&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-clock.png" width="20" height="20" align="top"> Samsung Clock&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 12.4.02.38 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Clock on Galaxy phones. | • Package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Clock installable and usable on non-One UI ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-contacts.png" width="20" height="20" align="top"> Samsung Contacts&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-contacts.png" width="20" height="20" align="top"> Samsung Contacts&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 16.3.00.87 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Contacts on Galaxy phones. | • Package name<br>• Samsung Phone package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Contacts installable and usable on non-One UI ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-editor-lite.png" width="20" height="20" align="top"> Samsung Editor Lite&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-editor-lite.png" width="20" height="20" align="top"> Samsung Editor Lite&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 4.0.85.20 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Editor Lite on Galaxy phones. | • Package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Editor Lite usable on non-One UI ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-email.png" width="20" height="20" align="top"> Samsung Email&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-email.png" width="20" height="20" align="top"> Samsung Email&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 6.2.13.1

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Email on Galaxy phones. | • Package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Email usable on non-One UI ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-finder.png" width="20" height="20" align="top"> Samsung Finder&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-finder.png" width="20" height="20" align="top"> Samsung Finder&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 10.2.13.0 — needs Android 10 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Finder on Galaxy phones. | • Package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Finder installable and usable on non-One UI ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-gallery.png" width="20" height="20" align="top"> Samsung Gallery&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-gallery.png" width="20" height="20" align="top"> Samsung Gallery&nbsp;&nbsp;•&nbsp;&nbsp;8 patches</summary>
<br>

**Supported version(s):** 15.9.01.7

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Gallery on Galaxy phones. | • Package name |
| [Disable telemetry](#disable-telemetry) | Turns off Samsung Analytics and crash reports. |  |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Gallery installable and usable on non-One UI ROMs. |  |
| [Extract text](#extract-text) | Brings back Extract text with an on-device text recognizer. |  |
| [Navigation bar tabs](#navigation-bar-tabs) | Adds Videos, Favorites and Recent to the navigation bar. | • Videos<br>• Favorites<br>• Recent |
| [Remove Google services](#remove-google-services) | Turns off Google Maps and Play services location; maps and places are hidden. |  |
| [Search by content](#search-by-content) | Finds photos by what's in them, such as dogs, food or credit cards, with an on-device model. |  |
| [Stop remote updates](#stop-remote-updates) | Ignores policies pushed from Samsung's servers. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-good-lock.png" width="20" height="20" align="top"> Good Lock&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-good-lock.png" width="20" height="20" align="top"> Good Lock&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 3.0.16.6

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Good Lock on Galaxy phones. | • Package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Runs Good Lock on non-One UI ROMs, listing the modules that work there. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-health.png" width="20" height="20" align="top"> Samsung Health&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-health.png" width="20" height="20" align="top"> Samsung Health&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 7.1.3.001, 7.00.6.011

| Patch | Description | Options |
|----------|----------------|-----------|
| [Health sharing on non-Samsung phones](#health-sharing-on-non-samsung-phones) | Lets Health data sharing open on non-Samsung phones (experimental, untested with real accounts). |  |

</details>

<details>
<summary><img src="docs/icons/samsung-health-monitor.png" width="20" height="20" align="top"> Samsung Health Monitor&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-health-monitor.png" width="20" height="20" align="top"> Samsung Health Monitor&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 1.5.3.011

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Health Monitor on Galaxy phones. | • Package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Health Monitor usable on non-One UI ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-home-up.png" width="20" height="20" align="top"> Home Up&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-home-up.png" width="20" height="20" align="top"> Home Up&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 18.0.00.24 — needs Android 16 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Home Up, for the renamed One UI Home. | • Package name<br>• One UI Home package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Runs Home Up on non-One UI ROMs together with the patched One UI Home. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-internet.png" width="20" height="20" align="top"> Samsung Internet&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-internet.png" width="20" height="20" align="top"> Samsung Internet&nbsp;&nbsp;•&nbsp;&nbsp;6 patches</summary>
<br>

**Supported version(s):** 31.0.0.79 — needs Android 11 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Hide scrollbar option](#hide-scrollbar-option) | Brings back the setting to hide the scroll bar. |  |
| [Hide update badge](#hide-update-badge) | Removes the update red dot from the menu and Settings. |  |
| [Remove address bar blur](#remove-address-bar-blur) | Solid address and bottom bars instead of the blurred gradient. |  |
| [Remove tab limit](#remove-tab-limit) | Removes the 99-tab limit. |  |
| [Remove telemetry](#remove-telemetry) | Stops Samsung's usage logs, analytics and crash reports, and keeps the app offline until its terms are accepted. |  |
| [Theme color on bottom bar](#theme-color-on-bottom-bar) | The page's theme color also colors the bottom address bar and bottom bar. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-keyboard.png" width="20" height="20" align="top"> Samsung Keyboard&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-keyboard.png" width="20" height="20" align="top"> Samsung Keyboard&nbsp;&nbsp;•&nbsp;&nbsp;15 patches</summary>
<br>

**Supported version(s):** 5.9.40.75, 5.9.40.48, 5.9.40.12, 5.9.40.11, 5.9.40.6, 5.9.30.97, 5.9.30.95, 5.9.30.90

| Patch | Description | Options |
|----------|----------------|-----------|
| [120 Hz](#120-hz) | Asks the keyboard's window for your screen's fastest refresh rate. Uses more battery. |  |
| [Always incognito](#always-incognito) | Never learns from what you type. |  |
| [Always use GIPHY](#always-use-giphy) | Shows GIPHY GIFs in every language. |  |
| [Change app name](#change-app-name) | Renames Samsung Keyboard, so the two keyboards can be told apart. | • App name |
| [Change package name](#change-package-name) | Installs next to the system Samsung Keyboard under its own package name. | • Package name |
| [Disable telemetry](#disable-telemetry) | Turns off Samsung Analytics, crash reports and typed-text collection. |  |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Keyboard usable on non-One UI ROMs. |  |
| [Hide predictive text download prompt](#hide-predictive-text-download-prompt) | Stops asking to download predictive text on phones other than Galaxy. |  |
| [Keys Cafe support](#keys-cafe-support) | Keys Cafe needs this for its key sounds, colors and effects; changes the keyboard's user id, so uninstall it first if it's already installed (losing its data). |  |
| [No GIF tracking](#no-gif-tracking) | Stops GIPHY and Tenor view and share pings. |  |
| [Remove internet permission](#remove-internet-permission) | Keeps the keyboard offline. GIFs, stickers, translation, AI tools and language downloads stop working. |  |
| [Show GIFs in every region](#show-gifs-in-every-region) | Shows the GIF board where the phone's region turns it off. |  |
| [Stop remote updates](#stop-remote-updates) | Ignores keyboard policies pushed from Samsung's servers. |  |
| [Tablet layout off Galaxy](#tablet-layout-off-galaxy) | Lets a non-Galaxy tablet use the keyboard's tablet layout; adds a Layout (Auto/Tablet/Phone) setting. |  |
| [Text edit panel](#text-edit-panel) | Adds a button that opens left/right/start/end/select-all text controls. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-keyboard.png" width="20" height="20" align="top"> Samsung Keyboard&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/sboard.png" width="20" height="20" align="top"> SBoard&nbsp;&nbsp;•&nbsp;&nbsp;19 patches</summary>
<br>

**Supported version(s):** 5.9.40.75, 5.9.40.48, 5.9.40.12, 5.9.40.11, 5.9.40.6, 5.9.30.97, 5.9.30.95, 5.9.30.90

| Patch | Description | Options |
|----------|----------------|-----------|
| [Bigger size range](#bigger-size-range) | Lets the keyboard be resized smaller and taller. |  |
| [Build SBoard](#build-sboard) | Builds SBoard, its own keyboard app with its own name and icon. | • Package name<br>• App name |
| [Faster backspace](#faster-backspace) | Backspace deletes twice as fast at every speed. |  |
| [Faster suggestion animations](#faster-suggestion-animations) | Halves the suggestion bar's animation time. |  |
| [Frosted glass](#frosted-glass) | Makes the keyboard background see-through and blurred. |  |
| [Hide Bitmoji and mojitok](#hide-bitmoji-and-mojitok) | Removes the Bitmoji and mojitok sticker services. |  |
| [Hide Galaxy AI](#hide-galaxy-ai) | Removes Galaxy AI from the toolbar, stickers and settings. |  |
| [Hide Samsung Pass](#hide-samsung-pass) | Removes the Samsung Pass button from the toolbar. |  |
| [Hide Translate](#hide-translate) | Removes the Translate button from the toolbar. |  |
| [Hide new badges](#hide-new-badges) | Removes the "new" dots from the toolbar and emoji tabs. |  |
| [Hide store links](#hide-store-links) | Removes the Galaxy Store sticker button and Contact us. |  |
| [Hide tips](#hide-tips) | Stops the keyboard's pop-up tips. |  |
| [Key vibration length](#key-vibration-length) | Adds a key vibration length slider to Touch feedback (One UI). |  |
| [Local AI](#local-ai) | Translates with the Local Model Host app's on-device AI model and scans text from pictures. |  |
| [More toolbar buttons](#more-toolbar-buttons) | Shows more buttons on the toolbar before the ... button. | • Buttons |
| [No contacts access](#no-contacts-access) | Removes the contacts permission (names in suggestions). |  |
| [One-handed keyboard on every phone](#one-handed-keyboard-on-every-phone) | Offers the one-handed keyboard mode on every phone. |  |
| [Pure black theme](#pure-black-theme) | Makes the Dark and Solid dark themes pure black. |  |
| [Voice input without navigation bar button](#voice-input-without-navigation-bar-button) | Starts voice input without asking for the keyboard button on the navigation bar. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-keys-cafe.png" width="20" height="20" align="top"> Keys Cafe&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-keys-cafe.png" width="20" height="20" align="top"> Keys Cafe&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 1.7.00.13

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Keys Cafe usable on non-One UI ROMs, next to a non-Samsung Samsung Keyboard. | • Samsung Keyboard package name |

</details>

<details>
<summary><img src="docs/icons/samsung-messages.png" width="20" height="20" align="top"> Samsung Messages&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-messages.png" width="20" height="20" align="top"> Samsung Messages&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 16.3.21.1 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Messages installable and usable on non-One UI ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-modes-and-routines.png" width="20" height="20" align="top"> Samsung Modes and Routines&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-modes-and-routines.png" width="20" height="20" align="top"> Samsung Modes and Routines&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 5.1.03.1 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Modes and Routines on Galaxy phones. | • Package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Modes and Routines installable and usable on non-One UI ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-music.png" width="20" height="20" align="top"> Samsung Music&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-music.png" width="20" height="20" align="top"> Samsung Music&nbsp;&nbsp;•&nbsp;&nbsp;3 patches</summary>
<br>

**Supported version(s):** 16.2.45.1

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Music on Galaxy phones. | • Package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Music installable and usable on non-One UI ROMs. |  |
| [Follow system font size](#follow-system-font-size) | Scales Samsung Music's text with the phone's font size. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-my-files.png" width="20" height="20" align="top"> Samsung My Files&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-my-files.png" width="20" height="20" align="top"> Samsung My Files&nbsp;&nbsp;•&nbsp;&nbsp;3 patches</summary>
<br>

**Supported version(s):** 15.2.03.2 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own My Files on Galaxy phones. | • Package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung My Files installable and usable on non-One UI ROMs. |  |
| [Rename suggestions](#rename-suggestions) | Suggests a name when renaming an APK, photo or video, tap to fill it in. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-notes.png" width="20" height="20" align="top"> Samsung Notes&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-notes.png" width="20" height="20" align="top"> Samsung Notes&nbsp;&nbsp;•&nbsp;&nbsp;6 patches</summary>
<br>

**Supported version(s):** 4.4.48.15

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Notes on Galaxy phones. | • Package name |
| [Disable telemetry](#disable-telemetry) | Turns off Samsung Analytics, crash reports, usage surveys and marketing data. |  |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Notes installable and usable on non-One UI ROMs. |  |
| [Import and export notes](#import-and-export-notes) | Adds Import notes and Export notes (.sdocx files) to Settings. |  |
| [Remove Google services](#remove-google-services) | Starts Firebase only for Samsung Cloud sync and removes the Play review prompt and Google Meet sharing. |  |
| [Samsung account sign-in](#samsung-account-sign-in) | Signs in to your Samsung account on Samsung's web page to sync with Samsung Cloud (experimental). |  |

</details>

<details>
<summary><img src="docs/icons/samsung-one-hand-operation.png" width="20" height="20" align="top"> One Hand Operation +&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-one-hand-operation.png" width="20" height="20" align="top"> One Hand Operation +&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 9.3.13.0 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own One Hand Operation + on Galaxy phones. | • Package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Runs One Hand Operation + on non-One UI ROMs through an accessibility service. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-phone.png" width="20" height="20" align="top"> Samsung Phone&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-phone.png" width="20" height="20" align="top"> Samsung Phone&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 16.3.52.1 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Phone on Galaxy phones. | • Package name<br>• Samsung Contacts package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Runs Samsung Phone on non-One UI ROMs; your default phone app still handles calls. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-photo-editor.png" width="20" height="20" align="top"> Samsung Photo Editor&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-photo-editor.png" width="20" height="20" align="top"> Samsung Photo Editor&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 3.9.04.6 — needs Android 15 or newer, 3.4.14.63 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Photo Editor on Galaxy phones. | • Package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Photo Editor installable and usable on non-One UI ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-reminder.png" width="20" height="20" align="top"> Samsung Reminder&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-reminder.png" width="20" height="20" align="top"> Samsung Reminder&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 12.8.00.62 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Reminder on Galaxy phones. | • Package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Reminder installable and usable on non-One UI ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-screen-recorder.png" width="20" height="20" align="top"> Samsung Screen Recorder&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-screen-recorder.png" width="20" height="20" align="top"> Samsung Screen Recorder&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 4.0.23

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Screen Recorder on Galaxy phones. | • Package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Screen Recorder installable and usable on non-One UI ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-sound-assistant.png" width="20" height="20" align="top"> Sound Assistant&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-sound-assistant.png" width="20" height="20" align="top"> Sound Assistant&nbsp;&nbsp;•&nbsp;&nbsp;3 patches</summary>
<br>

**Supported version(s):** 8.1.00.6 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Sound Assistant on Galaxy phones. | • Package name |
| [Disable telemetry](#disable-telemetry) | Turns off Samsung Analytics and crash reports. |  |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Runs Sound Assistant on non-One UI ROMs, where only Individual app volumes work. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-video-library.png" width="20" height="20" align="top"> Samsung Video Library&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-video-library.png" width="20" height="20" align="top"> Samsung Video Library&nbsp;&nbsp;•&nbsp;&nbsp;4 patches</summary>
<br>

**Supported version(s):** 1.4.22.81 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Video Library on Galaxy phones. | • Package name |
| [Disable telemetry](#disable-telemetry) | Turns off Samsung Analytics and crash reports. |  |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Video Library installable on Android 15+ and usable on non-One UI ROMs. |  |
| [Hide end of support notice](#hide-end-of-support-notice) | Removes the notice that Samsung discontinued the app. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-video-player.png" width="20" height="20" align="top"> Samsung Video Player&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-video-player.png" width="20" height="20" align="top"> Samsung Video Player&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 7.3.47.1 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Video Player on Galaxy phones. | • Package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Video Player installable and usable on non-One UI ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-voice-recorder.png" width="20" height="20" align="top"> Samsung Voice Recorder&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-voice-recorder.png" width="20" height="20" align="top"> Samsung Voice Recorder&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 21.5.91.33 — needs Android 13 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Voice Recorder on Galaxy phones. | • Package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Voice Recorder usable on non-One UI ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-weather.png" width="20" height="20" align="top"> Samsung Weather&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-weather.png" width="20" height="20" align="top"> Samsung Weather&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 1.7.30.50

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Weather on Galaxy phones. | • Package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Makes Samsung Weather usable on non-One UI ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/samsung-wonderland.png" width="20" height="20" align="top"> Wonderland&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/samsung-wonderland.png" width="20" height="20" align="top"> Wonderland&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 1.6.22

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to Samsung's own Wonderland on Galaxy phones. | • Package name |
| [Enable non-One UI ROM support](#enable-non-one-ui-rom-support) | Runs Wonderland on non-One UI ROMs. |  |

</details>

</blockquote>
</details>

<details>
<summary>📱 Xiaomi Apps&nbsp;&nbsp;•&nbsp;&nbsp;9 apps&nbsp;&nbsp;•&nbsp;&nbsp;11 patches</summary>
<br>
<blockquote>

<details>
<summary><img src="docs/icons/xiaomi-calendar.png" width="20" height="20" align="top"> Xiaomi Calendar&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/xiaomi-calendar.png" width="20" height="20" align="top"> Xiaomi Calendar&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 18.0.2.0

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-HyperOS ROM support](#enable-non-hyperos-rom-support) | Makes Xiaomi Calendar usable on non-Xiaomi ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/xiaomi-compass.png" width="20" height="20" align="top"> Xiaomi Compass&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/xiaomi-compass.png" width="20" height="20" align="top"> Xiaomi Compass&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 17.1.4.1

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-HyperOS ROM support](#enable-non-hyperos-rom-support) | Makes Xiaomi Compass usable on non-Xiaomi ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/xiaomi-gallery.png" width="20" height="20" align="top"> Xiaomi Gallery&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/xiaomi-gallery.png" width="20" height="20" align="top"> Xiaomi Gallery&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 4.3.1.15-global

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-HyperOS ROM support](#enable-non-hyperos-rom-support) | Makes Xiaomi Gallery installable and usable on non-Xiaomi ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/xiaomi-gallery-editor.png" width="20" height="20" align="top"> Xiaomi Gallery Editor&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/xiaomi-gallery-editor.png" width="20" height="20" align="top"> Xiaomi Gallery Editor&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 2.10.40.4.8-global

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-HyperOS ROM support](#enable-non-hyperos-rom-support) | Makes Xiaomi Gallery Editor installable and usable on non-Xiaomi ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/xiaomi-notes.png" width="20" height="20" align="top"> Xiaomi Notes&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/xiaomi-notes.png" width="20" height="20" align="top"> Xiaomi Notes&nbsp;&nbsp;•&nbsp;&nbsp;3 patches</summary>
<br>

**Supported version(s):** 3.2.7.9

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-HyperOS ROM support](#enable-non-hyperos-rom-support) | Makes Xiaomi Notes installable and usable on non-Xiaomi ROMs. |  |
| [Import MIUI backup](#import-miui-backup) | Adds Import MIUI backup to Settings, for notes from a Xiaomi phone's local backup. |  |
| [Import from Xiaomi Cloud](#import-from-xiaomi-cloud) | Copies your notes from Xiaomi Cloud (i.mi.com) into the app. |  |

</details>

<details>
<summary><img src="docs/icons/xiaomi-recorder.png" width="20" height="20" align="top"> Xiaomi Recorder&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/xiaomi-recorder.png" width="20" height="20" align="top"> Xiaomi Recorder&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 7.7.9

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-HyperOS ROM support](#enable-non-hyperos-rom-support) | Makes Xiaomi Recorder installable and usable on non-Xiaomi ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/xiaomi-scanner.png" width="20" height="20" align="top"> Xiaomi Scanner&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/xiaomi-scanner.png" width="20" height="20" align="top"> Xiaomi Scanner&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 15.9.78

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-HyperOS ROM support](#enable-non-hyperos-rom-support) | Makes Xiaomi Scanner usable on non-Xiaomi ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/xiaomi-screen-recorder.png" width="20" height="20" align="top"> Xiaomi Screen Recorder&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/xiaomi-screen-recorder.png" width="20" height="20" align="top"> Xiaomi Screen Recorder&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 4.16.2.9.1

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-HyperOS ROM support](#enable-non-hyperos-rom-support) | Makes Xiaomi Screen Recorder installable and usable on non-Xiaomi ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/xiaomi-weather.png" width="20" height="20" align="top"> Xiaomi Weather&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/xiaomi-weather.png" width="20" height="20" align="top"> Xiaomi Weather&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** G-17.0.3.26

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-HyperOS ROM support](#enable-non-hyperos-rom-support) | Makes Xiaomi Weather usable on non-Xiaomi ROMs. |  |

</details>

</blockquote>
</details>

<details>
<summary>📱 Nothing Apps&nbsp;&nbsp;•&nbsp;&nbsp;3 apps&nbsp;&nbsp;•&nbsp;&nbsp;3 patches</summary>
<br>
<blockquote>

<details>
<summary><img src="docs/icons/nothing-gallery.png" width="20" height="20" align="top"> Nothing Gallery&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/nothing-gallery.png" width="20" height="20" align="top"> Nothing Gallery&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 3.1.4.1030 — needs Android 14 or newer, 3.1.3.1019 — needs Android 14 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-Nothing OS ROM support](#enable-non-nothing-os-rom-support) | Makes Nothing Gallery usable on non-Nothing OS ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/nothing-recorder.png" width="20" height="20" align="top"> Nothing Recorder&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/nothing-recorder.png" width="20" height="20" align="top"> Nothing Recorder&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 4.0.0 — needs Android 14 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-Nothing OS ROM support](#enable-non-nothing-os-rom-support) | Makes Nothing Recorder installable and usable on non-Nothing OS ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/nothing-screenshot.png" width="20" height="20" align="top"> Nothing Screenshot&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/nothing-screenshot.png" width="20" height="20" align="top"> Nothing Screenshot&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 14.0.0 — needs Android 14 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-Nothing OS ROM support](#enable-non-nothing-os-rom-support) | Opens Nothing Screenshot's editor on any image on non-Nothing OS ROMs. |  |

</details>

</blockquote>
</details>

<details>
<summary>📱 Honor Apps&nbsp;&nbsp;•&nbsp;&nbsp;10 apps&nbsp;&nbsp;•&nbsp;&nbsp;10 patches</summary>
<br>
<blockquote>

<details>
<summary><img src="docs/icons/honor-calculator.png" width="20" height="20" align="top"> Honor Calculator&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/honor-calculator.png" width="20" height="20" align="top"> Honor Calculator&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 12.0.1.217

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-MagicOS ROM support](#enable-non-magicos-rom-support) | Makes Honor Calculator usable on non-Honor ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/honor-calendar.png" width="20" height="20" align="top"> Honor Calendar&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/honor-calendar.png" width="20" height="20" align="top"> Honor Calendar&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 13.3.0.345

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-MagicOS ROM support](#enable-non-magicos-rom-support) | Makes Honor Calendar usable on non-Honor ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/honor-clock.png" width="20" height="20" align="top"> Honor Clock&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/honor-clock.png" width="20" height="20" align="top"> Honor Clock&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 12.0.1.196

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-MagicOS ROM support](#enable-non-magicos-rom-support) | Makes Honor Clock usable on non-Honor ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/honor-compass.png" width="20" height="20" align="top"> Honor Compass&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/honor-compass.png" width="20" height="20" align="top"> Honor Compass&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 14.0.1.174

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-MagicOS ROM support](#enable-non-magicos-rom-support) | Makes Honor Compass usable on non-Honor ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/honor-files.png" width="20" height="20" align="top"> Honor Files&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/honor-files.png" width="20" height="20" align="top"> Honor Files&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 10.0.0.641

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-MagicOS ROM support](#enable-non-magicos-rom-support) | Makes Honor Files usable on non-Honor ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/honor-notes.png" width="20" height="20" align="top"> Honor Notes&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/honor-notes.png" width="20" height="20" align="top"> Honor Notes&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 18.0.4.817

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-MagicOS ROM support](#enable-non-magicos-rom-support) | Makes Honor Notes usable on non-Honor ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/honor-recorder.png" width="20" height="20" align="top"> Honor Recorder&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/honor-recorder.png" width="20" height="20" align="top"> Honor Recorder&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 14.0.1.197

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-MagicOS ROM support](#enable-non-magicos-rom-support) | Makes Honor Recorder usable on non-Honor ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/honor-screen-recorder.png" width="20" height="20" align="top"> Honor Screen recording&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/honor-screen-recorder.png" width="20" height="20" align="top"> Honor Screen recording&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 14.0.1.181

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-MagicOS ROM support](#enable-non-magicos-rom-support) | Makes Honor Screen recording usable on non-Honor ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/honor-video-player.png" width="20" height="20" align="top"> Honor Video Player&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/honor-video-player.png" width="20" height="20" align="top"> Honor Video Player&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 8.0.0.032

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-MagicOS ROM support](#enable-non-magicos-rom-support) | Makes Honor Video Player installable and usable on non-Honor ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/honor-weather.png" width="20" height="20" align="top"> Honor Weather&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/honor-weather.png" width="20" height="20" align="top"> Honor Weather&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 18.1.2.311

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-MagicOS ROM support](#enable-non-magicos-rom-support) | Runs Honor Weather on non-Honor phones with forecasts from Open-Meteo. |  |

</details>

</blockquote>
</details>

<details>
<summary>📱 RedMagic Apps&nbsp;&nbsp;•&nbsp;&nbsp;1 app&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>
<blockquote>

<details>
<summary><img src="docs/icons/redmagic-game-space.png" width="20" height="20" align="top"> RedMagic Game Space&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/redmagic-game-space.png" width="20" height="20" align="top"> RedMagic Game Space&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 15.0.000.001.2512060958

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-RedMagic ROM support](#enable-non-redmagic-rom-support) | Makes RedMagic Game Space usable on non-RedMagic ROMs. |  |

</details>

</blockquote>
</details>

<details>
<summary>📱 LG Apps&nbsp;&nbsp;•&nbsp;&nbsp;3 apps&nbsp;&nbsp;•&nbsp;&nbsp;3 patches</summary>
<br>
<blockquote>

<details>
<summary><img src="docs/icons/lg-gallery.png" width="20" height="20" align="top"> LG Gallery&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/lg-gallery.png" width="20" height="20" align="top"> LG Gallery&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 9.60.32 — needs Android 11 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-LG ROM support](#enable-non-lg-rom-support) | Makes LG Gallery installable and usable on non-LG ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/lg-health.png" width="20" height="20" align="top"> LG Health&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/lg-health.png" width="20" height="20" align="top"> LG Health&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 5.60.16

| Patch | Description | Options |
|----------|----------------|-----------|
| [Remove telemetry](#remove-telemetry) | Stops the Facebook SDK and Firebase Analytics from contacting their servers. |  |

</details>

<details>
<summary><img src="docs/icons/lg-quickmemo.png" width="20" height="20" align="top"> LG QuickMemo+&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/lg-quickmemo.png" width="20" height="20" align="top"> LG QuickMemo+&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 10.0.30

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-LG ROM support](#enable-non-lg-rom-support) | Makes LG QuickMemo+ installable and usable on non-LG ROMs. |  |

</details>

</blockquote>
</details>

<details>
<summary>📱 ColorOS Apps&nbsp;&nbsp;•&nbsp;&nbsp;12 apps&nbsp;&nbsp;•&nbsp;&nbsp;26 patches</summary>
<br>
<blockquote>

<details>
<summary><img src="docs/icons/coloros-calculator.png" width="20" height="20" align="top"> OnePlus Calculator&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/coloros-calculator.png" width="20" height="20" align="top"> OnePlus Calculator&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 17.0.0

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-ColorOS ROM support](#enable-non-coloros-rom-support) | Makes OnePlus Calculator installable and usable on non-ColorOS ROMs. |  |
| [Remove telemetry](#remove-telemetry) | Stops usage statistics to OPPO's statistics service on OPPO, OnePlus and realme phones. |  |

</details>

<details>
<summary><img src="docs/icons/coloros-camera.png" width="20" height="20" align="top"> OnePlus Camera&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/coloros-camera.png" width="20" height="20" align="top"> OnePlus Camera&nbsp;&nbsp;•&nbsp;&nbsp;3 patches</summary>
<br>

| Patch | Description | Options |
|----------|----------------|-----------|
| [No background running](#no-background-running) | Stops the camera's processing service once photos are saved. Root (mount) install only. |  |
| [Open photos in your gallery app](#open-photos-in-your-gallery-app) | Opens photos in your gallery app when OPPO's gallery is disabled or removed. Root (mount) install only. |  |
| [Remove telemetry](#remove-telemetry) | Stops usage statistics and automatic log reports to OPPO. Root (mount) install only. |  |

</details>

<details>
<summary><img src="docs/icons/coloros-clock.png" width="20" height="20" align="top"> OnePlus Clock&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/coloros-clock.png" width="20" height="20" align="top"> OnePlus Clock&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 16.19.8

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-ColorOS ROM support](#enable-non-coloros-rom-support) | Makes OnePlus Clock installable and usable on non-ColorOS ROMs. |  |
| [Remove telemetry](#remove-telemetry) | Stops usage statistics to OPPO's statistics service on OPPO, OnePlus and realme phones. |  |

</details>

<details>
<summary><img src="docs/icons/coloros-compass.png" width="20" height="20" align="top"> OnePlus Compass&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/coloros-compass.png" width="20" height="20" align="top"> OnePlus Compass&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 17.0.0

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-ColorOS ROM support](#enable-non-coloros-rom-support) | Makes OnePlus Compass installable and usable on non-ColorOS ROMs. |  |
| [Remove telemetry](#remove-telemetry) | Stops usage statistics to OPPO's statistics service on OPPO, OnePlus and realme phones. |  |

</details>

<details>
<summary><img src="docs/icons/coloros-contacts.png" width="20" height="20" align="top"> OnePlus Contacts&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/coloros-contacts.png" width="20" height="20" align="top"> OnePlus Contacts&nbsp;&nbsp;•&nbsp;&nbsp;3 patches</summary>
<br>

**Supported version(s):** 16.80.15 — needs Android 15 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Change package name](#change-package-name) | Installs next to the phone's own Contacts app under its own package name. | • Package name |
| [Enable non-ColorOS ROM support](#enable-non-coloros-rom-support) | Runs OnePlus Contacts on non-ColorOS ROMs; your default phone app still handles calls. |  |
| [Remove telemetry](#remove-telemetry) | Stops usage statistics to OPPO's statistics service on OPPO, OnePlus and realme phones. |  |

</details>

<details>
<summary><img src="docs/icons/coloros-documents.png" width="20" height="20" align="top"> OnePlus Documents&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/coloros-documents.png" width="20" height="20" align="top"> OnePlus Documents&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 17.1.26 — needs Android 15 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-ColorOS ROM support](#enable-non-coloros-rom-support) | Makes OnePlus Documents installable and usable on non-ColorOS ROMs. |  |
| [Remove telemetry](#remove-telemetry) | Stops usage statistics to OPPO's statistics service on OPPO, OnePlus and realme phones. |  |

</details>

<details>
<summary><img src="docs/icons/coloros-myfiles.png" width="20" height="20" align="top"> OnePlus My Files&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/coloros-myfiles.png" width="20" height="20" align="top"> OnePlus My Files&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 16.12.4

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-ColorOS ROM support](#enable-non-coloros-rom-support) | Makes OnePlus My Files installable and usable on non-ColorOS ROMs. |  |
| [Remove telemetry](#remove-telemetry) | Stops usage statistics to OPPO's statistics service on OPPO, OnePlus and realme phones. |  |

</details>

<details>
<summary><img src="docs/icons/coloros-notes.png" width="20" height="20" align="top"> OnePlus Notes&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/coloros-notes.png" width="20" height="20" align="top"> OnePlus Notes&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 16.6.14

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-ColorOS ROM support](#enable-non-coloros-rom-support) | Makes OnePlus Notes installable and usable on non-ColorOS ROMs. |  |
| [Remove telemetry](#remove-telemetry) | Stops usage statistics to OPPO's statistics service on OPPO, OnePlus and realme phones. |  |

</details>

<details>
<summary><img src="docs/icons/coloros-gallery.png" width="20" height="20" align="top"> OnePlus Photos&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/coloros-gallery.png" width="20" height="20" align="top"> OnePlus Photos&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 16.45.2 — needs Android 13 or newer, 15.33.40 — needs Android 11 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-ColorOS ROM support](#enable-non-coloros-rom-support) | Makes OnePlus Photos installable and usable on non-ColorOS ROMs. |  |
| [Remove telemetry](#remove-telemetry) | Stops usage statistics to OPPO's statistics service on OPPO, OnePlus and realme phones. |  |

</details>

<details>
<summary><img src="docs/icons/coloros-recorder.png" width="20" height="20" align="top"> OnePlus Recorder&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/coloros-recorder.png" width="20" height="20" align="top"> OnePlus Recorder&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 16.17.6

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-ColorOS ROM support](#enable-non-coloros-rom-support) | Makes OnePlus Recorder installable and usable on non-ColorOS ROMs. |  |
| [Remove telemetry](#remove-telemetry) | Stops usage statistics to OPPO's statistics service on OPPO, OnePlus and realme phones. |  |

</details>

<details>
<summary><img src="docs/icons/coloros-screenrecorder.png" width="20" height="20" align="top"> OnePlus Screen Recording&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/coloros-screenrecorder.png" width="20" height="20" align="top"> OnePlus Screen Recording&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 16.5.12

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-ColorOS ROM support](#enable-non-coloros-rom-support) | Makes OnePlus Screen Recording installable and usable on non-ColorOS ROMs. |  |
| [Remove telemetry](#remove-telemetry) | Stops usage statistics to OPPO's statistics service on OPPO, OnePlus and realme phones. |  |

</details>

<details>
<summary><img src="docs/icons/coloros-weather.png" width="20" height="20" align="top"> OnePlus Weather&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/coloros-weather.png" width="20" height="20" align="top"> OnePlus Weather&nbsp;&nbsp;•&nbsp;&nbsp;2 patches</summary>
<br>

**Supported version(s):** 17.6.30

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-ColorOS ROM support](#enable-non-coloros-rom-support) | Makes OnePlus Weather installable and usable on non-ColorOS ROMs. |  |
| [Remove telemetry](#remove-telemetry) | Stops usage statistics to OPPO's statistics service on OPPO, OnePlus and realme phones. |  |

</details>

</blockquote>
</details>

<details>
<summary>📱 Sony Apps&nbsp;&nbsp;•&nbsp;&nbsp;3 apps&nbsp;&nbsp;•&nbsp;&nbsp;3 patches</summary>
<br>
<blockquote>

<details>
<summary><img src="docs/icons/sony-album.png" width="20" height="20" align="top"> Sony Album&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/sony-album.png" width="20" height="20" align="top"> Sony Album&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 9.9.A.0.20

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-Xperia ROM support](#enable-non-xperia-rom-support) | Makes Sony Album usable on non-Xperia ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/sony-music.png" width="20" height="20" align="top"> Sony Music&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/sony-music.png" width="20" height="20" align="top"> Sony Music&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 9.4.16.A.1.17 — needs Android 11 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-Xperia ROM support](#enable-non-xperia-rom-support) | Makes Sony Music usable on non-Xperia ROMs. |  |

</details>

<details>
<summary><img src="docs/icons/xperia-keyboard.png" width="20" height="20" align="top"> Xperia Keyboard&nbsp;&nbsp;-&gt;&nbsp;&nbsp;<img src="docs/icons/xperia-keyboard.png" width="20" height="20" align="top"> Xperia Keyboard&nbsp;&nbsp;•&nbsp;&nbsp;1 patch</summary>
<br>

**Supported version(s):** 8.1.A.0.12 — needs Android 4.4 or newer

| Patch | Description | Options |
|----------|----------------|-----------|
| [Enable non-Xperia ROM support](#enable-non-xperia-rom-support) | Makes Xperia Keyboard usable on non-Xperia ROMs. |  |

</details>

</blockquote>
</details>

Can't find an APK in Morphe Manager? See [where to get each APK](docs/APK-SOURCES.md).

<!-- PATCHES_END -->

## Building

To build bearinmind patches, follow the [Morphe documentation](https://github.com/MorpheApp/morphe-documentation).

## Want more patches & features?

Open up an issue request and I'll do my best to fulfil your feature ideas for any specific apps you ask for, I enjoy working on random things so just ask!

## Misc info for myself
Always use Semantic commit (https://kapeli.com/cheat_sheets/Semantic_Commits.docset/Contents/Resources/Documents/index) messages. 
To keep it simple use only 3 commit message types:
feat: / fix: / chore:
Commits of fix: and feat: will automatically generate new pre-releases and chore: will not create a new release.

feat:/fix: make pre-releases on dev, and stable releases on main.


