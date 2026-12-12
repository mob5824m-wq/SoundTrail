# Soundtrail

**Music for the places you love.**

Soundtrail is a privacy-first Android app for pinning songs to places, building walking routes, generating on-device mood mixes, and playing music from **YouTube Music**, your own **Jellyfin** server, or audio files on your phone — with zero trackers, zero ads, and no proprietary Google Play services.

---

## Highlights

- **Two music sources, plus local audio** — Stream directly from **YouTube Music** (no account or sign-in required) or connect your own self-hosted **Jellyfin** server (with optional offline downloads), or attach local audio files from your device. Album covers load in memory from each track's own source (YouTube Music thumbnails, your Jellyfin server, or embedded local audio tags) and can be toggled off anytime in **Settings → Album covers** to save data and make no cover requests.
- **One-tap Settings on every screen** — Tap the top-right **Settings** gear in the header of any tab to manage display & playback preferences (album covers, default search source, sleep timer, offline audio files), music sources (YouTube Music stream client, Jellyfin, ListenBrainz & `playing_now`), mood engine & AI models, spoken replies, location & automations, cloud sync, backups, and local play history in one place.
- **Interactive in-app map & quick pin search** — View all your soundspots on an OpenStreetMap vector tile map powered by [OpenFreeMap](https://openfreemap.org/) (with [VersaTiles](https://versatiles.org/) fallback, no API key), search pins by title/artist/place, or long-press anywhere to drop a pin. When adding a pin, type to search YouTube Music directly in a narrowing dropdown (no link required) and pick a spot by street address, GPS, or coordinates.
- **Sound Trails** — Group two or more soundspots into an ordered walking or driving route, draw the path and numbered stops directly on the map, play the route in order, or enable **Walk mode** to advance tracks as you reach each stop.
- **Mood mixes & entry taste quiz** — Describe how you feel (or tap a quick pick) to build a ranked mix on-device, search **YouTube Music**, **Jellyfin**, or **My library** for matching tracks, and optionally pair with a local **Ollama** server, **OpenAI-compatible** endpoint, or **Google AI Studio** with explicit destination approval. A skippable, strictly local onboarding quiz (36 genres + type-to-pick on-device artist dropdown) gently tilts mixes by up to 12%.
- **Sleep timer with gentle fade-out** — Set a 15 / 30 / 45 / 60 min countdown or *End of current track* right from the now-playing bar; volume ramps smoothly down over the final 15 seconds before pausing.
- **On-device Listening Insights ("Your Sound Map")** — See your top pinned places, top artists, mood vibes, time-of-day patterns, and monthly timeline computed strictly on your phone.
- **Home-screen widget & 1-tap Quick Pin** — Control playback (Play/Pause, Next) from your home screen and tap **Pin** — or use the app-icon **Pin here** shortcut — to open the pin editor pre-filled with the current track and GPS location.
- **Voice Ask, "On my way" place playlists & Android Auto** — Ask by voice or text (including *"play a chill lofi community playlist"*), tell Soundtrail you're on your way to a place (e.g. *"I'm on my way to the gym"*) to immediately start your playlist or pins for that spot, and control playback from the notification shade, lockscreen, Bluetooth, or **Android Auto** (one shared player and queue across every surface).
- **Community playlists, pin arrival prompts, Home time triggers & automations** — Search listener-made **YouTube Music community playlists** (or paste a public playlist link/ID) on the **Search** or **Lists** tab to stream them straight away, browse and pin individual songs from them, or save a local snapshot (optionally linked to a place or merged into an existing playlist). Build local playlists, get a push notification when arriving at a pin asking if you want to play that place's playlist (**Yes, play** / **Always play** / **Not now**), **pre-approve pins to always play automatically on arrival**, set an on-device **Home** location so time-based triggers go off **only while you're at Home**, or set custom geofence, GPS-speed motion, and time-window rules.
- **Backups, optional E2EE cloud sync & ListenBrainz** — Automatic rolling on-device JSON snapshots, portable JSON export/import, optional end-to-end encrypted cloud sync (public server by default or self-hostable), and opt-in **ListenBrainz** scrobbling.

---

## Services & integrations

| Service | How it works |
| --- | --- |
| **YouTube Music** | **Built-in, no account required.** Searches songs, artists, albums, and listener-made **community playlists** (or featured playlists / pasted public playlist links), resolves audio streams on demand via InnerTube, and plays inside Soundtrail (with optional in-memory thumbnails from `i.ytimg.com` / `lh3.googleusercontent.com` while **Album covers** is enabled). Tracks are stored as `ytmusic:track:<videoId>` references only; streams are never downloaded for keeps. Community and public playlists can be streamed directly, browsed to pin individual songs, or saved as local snapshots. |
| **Jellyfin** | Sign in to **your own** server (HTTPS or plain HTTP on a local network). Read-only search, in-app/background streaming, optional in-memory cover art, and authenticated offline downloads (capped at 250 MiB, governed by your server's permissions). Your password is never stored; the access token is encrypted in Android Keystore. |
| **Local audio** | Attach audio files you own (`♪`) into private app storage for fully offline playback. Never cloud-synced or backed up. |
| **Map tiles (OpenFreeMap / VersaTiles)** | Draws OpenStreetMap vector tiles fetched over HTTPS from [OpenFreeMap](https://openfreemap.org/) (`https://tiles.openfreemap.org/planet`, MIT, no API key) with automatic failover to [VersaTiles](https://versatiles.org/) (`https://tiles.versatiles.org/tiles/osm/tiles.json`, CC0/MIT), cached in memory. Requests carry only public `{z}/{x}/{y}` tile coordinates — pin coordinates stay strictly on-device. |
| **Address search (Photon / Nominatim)** | Optional, free, no API key. When you type an address or place name in the pin editor, resolves coordinates over HTTPS via OpenStreetMap's [Photon](https://photon.komoot.io/) (Apache-2.0) with fallback to [Nominatim](https://nominatim.openstreetmap.org/) (GPLv2). Sends only the typed query text — never device GPS or saved pins. |
| **Song lookup (TheAudioDB)** | Optional, free, no account. Looks up artist + title metadata (album, genre/mood tags) for prefilling pins or tagging untagged songs in mood mixes. |
| **Mood AI (optional)** | Off by default. Supports **Ollama**, any **OpenAI-compatible** endpoint (OpenAI, OpenRouter, self-hosted), or **Google AI Studio** over HTTPS. Always asks explicit approval naming the provider and normalized endpoint before sending your mood prompt. Your library never leaves the phone. |
| **Cloud sync (optional)** | End-to-end encrypted (AES-256-GCM) two-way sync for pins, playlists, and automations using a user-held 256-bit recovery key. Points to `https://soundtrail.duckdns.org` by default or any self-hosted instance (`server/`). HTTPS only. |
| **ListenBrainz (optional)** | Off by default. Paste your user token in **Settings → ListenBrainz** to submit finished listens (50% or 4 min) and optional `playing_now` updates, with an offline retry queue and rate-limit backoff. |

---

## Privacy & security

- **Local by default:** Pins, playlists, Sound Trails, automations, Home coordinates, local play history, and taste-quiz answers live in private app storage on your phone.
- **Hardware-backed secrets:** Jellyfin tokens, Mood AI API keys, and cloud sync credentials/recovery keys are encrypted with **Android Keystore AES-GCM** (no plaintext fallback).
- **Strict backup allowlists:** `backup_rules.xml` and `data_extraction_rules.xml` allowlist only pins, playlists, and automations — secrets, mood settings, taste answers, local play history, and audio files are excluded by omission (verified by `BackupRulesTest`).
- **HTTPS enforced in code:** `EndpointPolicy.kt` enforces HTTPS on every outgoing connection with a single explicit exception for a user's self-hosted Jellyfin server (`TransportRule.JELLYFIN`). Redirects are never followed automatically.
- **Zero Play services & zero telemetry:** Motion detection for opt-in automations uses on-device GPS speed only — no Google Play services, no Activity Recognition SDK, and no analytics.
- **Android Auto access control:** `AutoClientPolicy` restricts the exported `MediaBrowserService` by system UID to known car hosts, system UI, and callers holding `MEDIA_CONTENT_CONTROL`.

---

## Permissions

| Permission | Why it's needed |
| --- | --- |
| `INTERNET` | YouTube Music, your Jellyfin server, OpenFreeMap/VersaTiles vector map tiles, optional cloud sync, ListenBrainz, TheAudioDB, or an opted-in mood model |
| `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION` | Dropping pins at your location, distance sorting, Walk Mode, and opt-in automations |
| `FOREGROUND_SERVICE_LOCATION` | Visible persistent notification while the opt-in automation watch is enabled |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Background audio playback with notification, lockscreen, Bluetooth, and car controls |
| `RECORD_AUDIO` | Requested only when tapping the microphone on the **Ask** tab; processed by the phone's speech recognizer and never stored |
| `POST_NOTIFICATIONS` | Playback controls, pin arrival playlist prompts, and opt-in automation alerts (Android 13+) |

---

## Build & install

> Contributing or running a coding agent on this repo? Read [`AGENTS.md`](AGENTS.md) first for repo conventions, hard rules, and doc-sync requirements.

1. Install Android Studio with **JDK 17** and **Android SDK Platform 35**.
2. Build and install on an Android 8.0+ (API 26+) device or emulator:

   ```bash
   ./gradlew :app:assembleDebug
   adb install app/build/outputs/apk/debug/app-debug.apk
   ```

Debug builds are signed with the shared debug keystore at `keystore/soundtrail-debug.p12` (`androiddebugkey` / `android`) so local builds and GitHub Releases install cleanly over each other.

### Updating an installed build (signature mismatch)

If `adb install` reports `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, your installed APK was signed with an older per-machine debug key. Export a JSON backup first (and confirm you have your cloud sync recovery key if using sync), then uninstall once and reinstall:

```bash
adb uninstall tech.egrie.soundtrail
adb install soundtrail-X.Y.Z-debug.apk
```

### Launcher icon generator

App icons and notification silhouettes are generated by `tools/build_icon.py` so the adaptive icon, legacy vectors, and mipmaps stay in sync:

```bash
python3 tools/build_icon.py          # regenerate drawables and mipmaps
python3 tools/build_icon.py --check  # verify no drift or malformed vector paths
```

---

## Self-hosting cloud sync (optional)

Soundtrail points at `https://soundtrail.duckdns.org` out of the box, or you can run your own sync API (Python 3.10+, SQLite, no Docker required):

```bash
cd server
python3 run.py
```

Place it behind a TLS reverse proxy (see [`server/README.md`](server/README.md) and [`server/Caddyfile.example`](server/Caddyfile.example)), then enter your `https://` URL in **Settings → Cloud sync**. The server also writes automatic integrity-checked SQLite snapshots under `server/data/backups`.

---

## Releases

Releases are published manually via **Actions → Release → Run workflow** (`.github/workflows/release.yml`); merging a pull request does not trigger a release automatically. Earlier releases (v1.0.1–v1.0.8) remain at [Geotagged-Music-App releases](https://github.com/egrie-tech/Geotagged-Music-App/releases).

| Input | Description |
| --- | --- |
| **`release_type`** | **`patch`** (default — publishes configured version if untagged, otherwise `X.Y.Z+1`), **`update`** (`X.Y+1.0`), or **`main`** (`X+1.0.0`). |
| **`version`** | Optional exact version override (`X.Y.Z`); overrides `release_type` when set. Existing tags are never moved. |
| **`ref`** | Branch or tag to release from (default `main`). |
| **`dry_run`** | Run all tests, F-Droid checks, and APK builds without committing, tagging, or publishing. |

Every release runs server tests, release-script tests, Android unit tests, `:app:assembleDebug`, unsigned `:app:assembleRelease`, `tools/fdroid_recipe_sync.py`, `tools/fdroid_check.py`, and `tools/fdroid_lint.py` before committing the version bump, tagging `vX.Y.Z`, and publishing `soundtrail-X.Y.Z-debug.apk`.

---

## F-Droid

Soundtrail has no proprietary dependencies and ships an F-Droid recipe at `fdroid/tech.egrie.soundtrail.yml` (see [`fdroid/README.md`](fdroid/README.md) for submission details).

- `python3 tools/fdroid_check.py` — Checks metadata character limits, changelog presence, recipe sync, FOSS compliance, and unsigned release builds.
- `python3 tools/fdroid_recipe_sync.py --check` — Verifies the recipe matches `app/build.gradle.kts`.
- `tools/fdroid_lint.py --require` — Runs `fdroid lint -f` and `fdroidserver.scanner.scan_source` (requires `fdroidserver`).

---

## Tests

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
./gradlew :app:connectedDebugAndroidTest                           # requires device/emulator
python3 -m unittest discover -s server -v                          # sync server & backups
python3 -m unittest discover -s .github/scripts -p 'test_*.py' -v  # release versioning
python3 -m unittest discover -s tools -p 'test_*.py' -v            # F-Droid gates
```

JVM tests cover music-link parsing, YouTube Music InnerTube playback & playlist import, MVT vector tile decoding & caching, Sound Trails & Walk Mode, Sleep Timer fade curves, Listening Insights aggregation, Taste Quiz & privacy invariants, Mood engine/resolver/consent, E2EE cloud sync, ListenBrainz scrobbling, Android Auto browse/policy rules, backup allowlists, and source-inspection security checks (`CredentialLoggingTest`, `SecretStoreTest`, `BackupRulesTest`, `TastePrivacyTest`).

---

**Brand Kit:** [`brand/`](brand/README.md) (SVG marks, wordmarks, feature banner, WCAG color tokens, and offline style sheet)

**References:** [Jellyfin API](https://api.jellyfin.org/) · [TheAudioDB](https://www.theaudiodb.com/free_music_api) · [OpenStreetMap](https://www.openstreetmap.org/copyright) · [OpenFreeMap](https://openfreemap.org/) · [VersaTiles](https://versatiles.org/) · [ListenBrainz](https://listenbrainz.org/)
