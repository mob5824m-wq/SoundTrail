# Soundtrail

**Music for the places you love.**

Soundtrail is a privacy-first Android app for pinning songs to places, building walking/driving Sound Trails, sharing your pins & trails via a scannable Passport, and playing music from **YouTube Music**, your own **Jellyfin** server, or local audio files — with zero trackers, zero ads, and no Google Play services.

> **Installation video:** [Watch the installation walkthrough (`docs/installation-video.mp4`)](docs/installation-video.mp4)

---

## Features

### Music & Playback
- **YouTube Music, Jellyfin & local audio** — Stream directly from **YouTube Music** (no account or sign-in), connect your own **Jellyfin** server (with optional offline downloads), or attach local audio files from your phone. Album covers load in memory and can be toggled off anytime in **Settings**.
- **Now Playing sheet & Up Next queue** — Draggable seek scrubber, **Shuffle**, **Repeat** (*Off* / *All* / *One*), **Sleep timer** (15–60 min or *End of current track* with a 15-second fade-out), reorderable queue, and 1-tap **Pin song here**.
- **Community playlists** — Search listener-made YouTube Music community playlists (or paste a public playlist link/ID) to stream immediately, pin individual tracks, or save as a local snapshot.
- **Home widget, Quick Settings tiles & shortcuts** — Control playback, tap **Pin** / **Pin Song Here**, or tap **Taste** / **Play My Taste** from your home screen, app icon shortcuts, or Android Quick Settings tiles.

### Map, Pins, Trails & Passport
- **Interactive vector map** — Powered by [OpenFreeMap](https://openfreemap.org/) (with [VersaTiles](https://versatiles.org/) fallback, no API key). Search **songs, albums, or playlists** when adding a pin (albums and playlists also save as a playlist linked to that place), pick from 10 custom pin icons, tap count-badged **Place Stacks**, get mood suggestions when naming a pin, long-press anywhere to drop a pin, or use the **Add pin** button below the map.
- **Sound Trails & Walk Mode** — Connect two or more pins into a route drawn along roads on the map (falling back to straight lines offline or off-road) with tappable between-pins leg cards, dedicated between-pins driving playlists (tap a destination pin on the map while at another pin to play or set the ride playlist in one tap), **Reverse** trail playback, smart multi-route fork disambiguation, smooth fade-out/fade-in audio handoffs, and hands-free GPS **Walk Mode**.
- **SoundTrail Passport** — Tap **Passport** on the Pins tab to share all your pins, trails, and leg playlists via a **scannable on-device QR code**, link, or `.json` file — and import a friend's Passport by scanning their QR code, picking a file, or pasting a link.
- **Home schedules & arrival prompts** — Tap your green **Home house marker** on the map (or any pin) to attach day-of-week and time-of-day playlist schedules, pre-approve pins to auto-play on arrival, or get an arrival prompt asking if you want to play.
- **Listening Insights ("Your Sound Map")** — On-device recap of your top pinned places, artists, vibes, and listening patterns.

### Ask, Voice & Car Play
- **Ask & Taste Quiz** — Tell Ask where you're going (e.g. *"I'm going to church"* or *"I'm going from Home to Work"* to play your between-pins driving playlist) or tap **Play my taste** to stream music shaped by your local, skippable **Taste Quiz** (up to 10 genres, including Classic rock and Christian / worship, plus auto-capitalized artist entry).
- **3 local on-device voices** — Choose **Warm**, **Bright**, or **Calm** in **Settings → Voice & Car Play wake word** with instant preview. Runs strictly offline on your phone's TTS engine.
- **Car Play & Android Auto** — Opt-in hands-free `"Sound Trail"` / `"SoundTrail"` wake-word listening (with optional Android Auto auto-start) and full Android Auto browse/playback support.

### Settings, Themes & Sync
- **4 WCAG-AA themes** — Default Mint, Christmas (with optional gentle snowfall and December-only prompt), Autumn Warm, and Ocean Midnight.
- **Background battery friendly** — Runs without persistent ongoing status notifications; notifications only appear to ask if you want to play. Includes a 1-tap **Unrestricted** battery shortcut in Quick Setup and Settings.
- **Backups, cloud sync, ListenBrainz & verified updates** — Rolling local JSON backups, optional E2EE cloud sync, opt-in **ListenBrainz** scrobbling, version-specific post-update **Release Notes**, and verified in-app GitHub updates (SHA-256 + X.509 certificate pinning; inactive on F-Droid installs).

---

## Services & network connections

| Service | How it works |
| --- | --- |
| **YouTube Music** | Built-in, no account required. Searches songs, artists, albums, and community playlists via InnerTube and streams on demand (optional in-memory thumbnails from `i.ytimg.com` / `lh3.googleusercontent.com` when **Album covers** is on). Stores `ytmusic:track:<videoId>` IDs only. |
| **Jellyfin** | Connects to **your own** server (HTTPS or plain HTTP on a local network). Read-only search, streaming, optional cover art, and offline downloads (capped at 250 MiB). Access token is encrypted in Android Keystore. |
| **Local audio** | Imported audio files stay in private app storage for offline playback. Never backed up or cloud-synced. |
| **Map tiles (OpenFreeMap / VersaTiles)** | Fetches OpenStreetMap vector tiles over HTTPS (`tiles.openfreemap.org`, fallback `tiles.versatiles.org`, no API key). Sends only public `{z}/{x}/{y}` tile coordinates — pins stay on-device. |
| **Road routing (OSRM)** | Draws connected Sound Trail lines along OpenStreetMap roads over HTTPS (`router.project-osrm.org`, BSD-2-Clause free software, no API key) when pins are connected in a trail. Sends only the connected endpoint coordinates and falls back to straight lines offline or off-road. |
| **Address search (Photon / Nominatim)** | Resolves typed addresses over HTTPS via [Photon](https://photon.komoot.io/) with [Nominatim](https://nominatim.openstreetmap.org/) fallback. Sends only the typed query — never GPS or saved pins. |
| **Cloud sync (optional)** | End-to-end encrypted (AES-256-GCM) two-way sync using a user-held 256-bit recovery key. Defaults to `https://soundtrail.duckdns.org` or your own self-hosted server (`server/`). Optional anonymous usage counts (**off by default**) send coarse counters only. HTTPS only. |
| **ListenBrainz (optional)** | Off by default. Submits finished listens (50% or 4 min) and optional `playing_now` updates with an offline retry queue. |
| **App updates (GitHub Releases)** | On by default for direct/GitHub installs (disabled on F-Droid installs). Queries GitHub over HTTPS and verifies `soundtrail-release-manifest.json`, monotonic `versionCode`, SHA-256, and X.509 signing certificate before installing. |

---

## Privacy & security

- **Local by default:** Pins, playlists, Sound Trails, automations, Home coordinates, play history, and Taste Quiz answers stay in private app storage.
- **Hardware-backed secrets:** Jellyfin tokens and cloud sync credentials/recovery keys are encrypted with **Android Keystore AES-GCM** (no plaintext fallback).
- **Strict backup allowlists:** `backup_rules.xml` and `data_extraction_rules.xml` allowlist only pins, playlists, and automations (verified by `BackupRulesTest`).
- **HTTPS enforced in code:** `EndpointPolicy.kt` enforces HTTPS everywhere except an explicit local Jellyfin server (`TransportRule.JELLYFIN`). Redirects are never followed.
- **Zero Play services & zero logging:** Motion uses GPS speed only, and `CredentialLoggingTest` enforces zero logging calls in `app/src/main/`.
- **Android Auto access control:** `AutoClientPolicy` restricts the exported `MediaBrowserService` to known car hosts and system media UI.

---

## Permissions

| Permission | Why it's needed |
| --- | --- |
| `INTERNET` | YouTube Music, Jellyfin, OpenFreeMap/VersaTiles map tiles, optional cloud sync, ListenBrainz, or GitHub updates |
| `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION` | Dropping pins at your location, distance sorting, Walk Mode, and opt-in automations |
| `FOREGROUND_SERVICE_LOCATION` | Background location watch for arrival prompts and Walk Mode |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Background audio playback with lockscreen, Bluetooth, and car controls |
| `FOREGROUND_SERVICE_MICROPHONE` | Opt-in Car Play `"Sound Trail"` / `"SoundTrail"` wake-word listening |
| `RECORD_AUDIO` | Voice Ask and opt-in Car Play wake word; processed by the phone's speech recognizer and never stored |
| `REQUEST_INSTALL_PACKAGES` | Installs a SHA-256 + X.509 verified update APK in **Settings → App updates & verification** |
| `POST_NOTIFICATIONS` | Pin arrival prompts and automation alerts asking if you want to play a playlist (Android 13+) |

---

## Build & install

> Contributing or running a coding agent on this repo? Read [`AGENTS.md`](AGENTS.md) first for repo conventions, hard rules, and doc-sync requirements.

1. Install Android Studio with **JDK 17** and **Android SDK Platform 35**.
2. Build and install on Android 8.0+ (API 26+):

   ```bash
   ./gradlew :app:assembleDebug
   adb install app/build/outputs/apk/debug/app-debug.apk
   ```

Debug builds share `keystore/soundtrail-debug.p12` (`androiddebugkey` / `android`) so local builds and debug GitHub Releases update cleanly in place. If `adb install` reports `INSTALL_FAILED_UPDATE_INCOMPATIBLE` from an older key, export a JSON backup, uninstall once (`adb uninstall mob5824.soundtrail.app`), and reinstall.

### Launcher icon generator

```bash
python3 tools/build_icon.py          # regenerate drawables and mipmaps
python3 tools/build_icon.py --check  # verify no drift or malformed vector paths
```

---

## Self-hosting cloud sync (optional)

Run your own sync API (Python 3.10+, SQLite, no Docker required):

```bash
cd server
python3 run.py
```

Place it behind a TLS reverse proxy (see [`server/README.md`](server/README.md) and [`server/Caddyfile.example`](server/Caddyfile.example)), then enter your `https://` URL in **Settings → Cloud sync**.

---

## Releases & F-Droid

Releases are published manually via **Actions → Release → Run workflow** (`.github/workflows/release.yml`) with `release_type` (`patch`, `update`, `main`), optional exact `version`, `ref`, `dry_run`, and `require_release_signing`. Every release automatically generates update-specific changelogs, runs all tests and F-Droid gates, builds an unsigned release APK for F-Droid, and signs the GitHub Release APK out-of-tree when `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEY_ALIAS`, `RELEASE_KEYSTORE_PASSWORD`, and `RELEASE_KEY_PASSWORD` secrets are configured (`python3 tools/generate_release_keystore.py`).

F-Droid recipe: [`fdroid/mob5824.soundtrail.app.yml`](fdroid/mob5824.soundtrail.app.yml) (see [`fdroid/README.md`](fdroid/README.md)).

---

## Tests

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
./gradlew :app:connectedDebugAndroidTest                           # requires device/emulator
python3 -m unittest discover -s server -v                          # sync server & backups
python3 -m unittest discover -s .github/scripts -p 'test_*.py' -v  # release scripts
python3 -m unittest discover -s tools -p 'test_*.py' -v            # F-Droid gates
```

---

**Brand Kit:** [`brand/`](brand/README.md) · **References:** [Jellyfin API](https://api.jellyfin.org/) · [OpenStreetMap](https://www.openstreetmap.org/copyright) · [OpenFreeMap](https://openfreemap.org/) · [VersaTiles](https://versatiles.org/) · [ListenBrainz](https://listenbrainz.org/)
