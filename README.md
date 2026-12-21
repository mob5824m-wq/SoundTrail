# Soundtrail

**Music for the places you love.**

Soundtrail is a privacy-first Android app for pinning songs to places, building walking routes, generating on-device mood mixes, and playing music from **YouTube Music**, your own **Jellyfin** server, or audio files on your phone — with zero trackers, zero ads, and no proprietary Google Play services.

---

## Highlights

- **Two music sources, plus local audio** — Stream directly from **YouTube Music** (no account or sign-in required) or connect your own self-hosted **Jellyfin** server (with optional offline downloads), or attach local audio files from your device. Album covers load in memory from each track's own source (YouTube Music thumbnails, your Jellyfin server, or embedded local audio tags) and can be toggled off anytime in **Settings → Album covers** to save data and make no cover requests.
- **One-tap Settings on every screen** — Tap the top-right **Settings** gear in the header of any tab to manage display & playback preferences (album covers, **4 WCAG-AA app themes** including Default Mint, Christmas with optional gentle snowfall & December-only prompt, Autumn Warm, and Ocean Midnight, opt-in synced lyrics, default search source, sleep timer, offline audio files), music sources (YouTube Music stream client, Jellyfin, ListenBrainz & `playing_now`), your local **Taste Quiz** (up to 10 genres with quick section jumps), spoken replies & **Car Play `"Sound Trail"` wake word**, location & automations, scrollable post-update **Release Notes history**, cloud sync, backups, and local play history in one place.
- **Expandable Now-Playing sheet, Up Next queue & synced lyrics** — Tap the now-playing bar to open a full player with a draggable seek scrubber, **Shuffle**, **Repeat** (*Off* / *All* / *One*), 1-tap **Pin song here**, **Sleep timer** (15–60 min or *End of current track* with a 15-second volume fade-out), a reorderable **Up Next** queue (with 1-tap **Add to queue** across Search and Lists), and a live **Lyrics** tab with tap-line-to-seek — reading embedded ID3v2 / Vorbis / M4A tags 100% offline, plus opt-in HTTPS `.lrc` lookup via MIT-licensed [LRCLIB](https://lrclib.net/) (off by default).
- **Interactive in-app map, custom pin icons, per-pin schedules & Place Stacks** — View all your soundspots on an OpenStreetMap vector tile map powered by [OpenFreeMap](https://openfreemap.org/) (with [VersaTiles](https://versatiles.org/) fallback, no API key), pick custom pin icons (Church, Gym, Coffee, Park, Work, Car, Home, Beach, Music), get one-tap mood song suggestions when naming a pin, attach **per-pin day/time playlist schedules** to any pin on the map, search pins by title/artist/place, or long-press anywhere to drop a pin. Edit any saved pin in place without losing its Sound Trail membership or sync history, and tap count-badged **Place Stacks** where multiple memories share a café, park, or venue to play them all together or inspect each card.
- **Sound Trails, tappable map legs, reverse trails, smooth fade handoff & Walk Mode** — Group two or more soundspots into an ordered walking or driving route drawn on the map with tappable between-pins leg cards, assign a **separate between-pins playlist** to play while traveling from one pin to the next (with smooth volume fade-out/fade-in handoffs via GPS Watch or Walk Mode), play any trail in **reverse** for the trip back, enable **Walk Mode** to auto-advance stops hands-free in the background via GPS with a live next-stop distance banner, and share any pin or Sound Trail either as an offline Brand-Kit **PNG visual postcard** or as a privacy-safe **`.soundtrail.json` card** that imports additively in one tap.
- **Mood by location, quick Ask chips & entry taste quiz** — Tap quick destination/mood chips on **Ask** (*"Going to church"*, *"Workout"*, *"Driving"*, *"Late night chill"*, *"Focus / work"*, *"Coffee shop"*, *"Happy upbeat"*) or tell **Ask** / Car Play where you're going to play your matching place playlist/pin, or automatically stream a matching **YouTube Music community playlist** when you don't have a saved playlist for that spot. A skippable, strictly local onboarding **Taste Quiz** (36 genres, pick up to 10, quick section jumps from Settings, plus type-to-pick on-device artist dropdown) gently tilts Ask and location-mood results by up to 12%.
- **On-device Listening Insights ("Your Sound Map")** — See your top pinned places, top artists, mood vibes, time-of-day patterns, and monthly timeline computed strictly on your phone.
- **Home-screen widget & 1-tap Quick Pin** — Control playback (Play/Pause, Next) from your home screen and tap **Pin** — or use the app-icon **Pin here** shortcut — to open the pin editor pre-filled with the current track and GPS location.
- **Voice Ask, Car Play `"Sound Trail"` wake word, "On my way" place playlists & Android Auto** — Ask by voice or text (including *"play a chill lofi community playlist"*), turn on opt-in **Car Play hands-free listening** (or auto-start when **Android Auto** connects) so you can say **"Sound Trail"** or **"SoundTrail"** anytime (e.g. *"Sound Trail, play Midnight City"*, *"SoundTrail, I'm going to Sunset Overlook"*, *"Sound Trail, next song"*, or *"SoundTrail, pin this song"*), tell Soundtrail where you're going or on your way to immediately start your matching place playlist, Sound Trail, pin place, or named pin, and control playback from the notification shade, lockscreen, Bluetooth, or **Android Auto** (one shared player and queue across every surface).
- **Community playlists, pin arrival prompts, Home map schedules & automations** — Search listener-made **YouTube Music community playlists** (or paste a public playlist link/ID) on the **Search** or **Lists** tab to stream them straight away, browse and pin individual songs from them, or save a local snapshot (optionally linked to a place or merged into an existing playlist). Build local playlists, get a push notification when arriving at a pin asking if you want to play that place's playlist (**Yes, play** / **Always play** / **Not now**), **pre-approve pins to always play automatically on arrival**, tap your green **Home house marker** on the map to schedule **multiple playlists for Home by day of week and time of day** (with quick presets, clock picker, once-per-window firing, and optional auto-play), or set custom geofence and GPS-speed motion rules.
- **Backups, verified in-app updates, optional E2EE cloud sync & ListenBrainz** — Automatic rolling on-device JSON snapshots, portable JSON export/import, opt-in **in-app updates** from GitHub Releases with Play-Store-grade verification (monotonic `versionCode`, constant-time SHA-256 digest, archive `applicationId`, and X.509 signing certificate pinning; automatically inactive on F-Droid installs), optional end-to-end encrypted cloud sync (public server by default or self-hostable), and opt-in **ListenBrainz** scrobbling.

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
| **Synced lyrics (LRCLIB, optional)** | **Off by default.** Embedded lyrics inside local MP3 (`USLT`/`TXXX`), FLAC/Ogg (`LYRICS`), and M4A (`©lyr`) files always work 100% offline with zero network requests. When enabled in **Settings → Synced lyrics** (or the player's **Lyrics** tab), queries [LRCLIB](https://lrclib.net/) (`https://lrclib.net`, MIT-licensed free software, no account or API key) over HTTPS with only the playing track's title, artist, and duration. |
| **Cloud sync (optional)** | End-to-end encrypted (AES-256-GCM) two-way sync for pins, playlists, and automations using a user-held 256-bit recovery key, with per-device session management, automatic near-expiry session renewal, and password rotation. Points to `https://soundtrail.duckdns.org` by default or any self-hosted instance (`server/`). An optional **Share anonymous app usage counts** switch (**off by default** in **Settings → Sync & Data**) sends only allowlisted feature counters without account tokens, song titles, coordinates, or quiz answers to `POST /v1/analytics` on the configured sync server. HTTPS only. |
| **ListenBrainz (optional)** | Off by default. Paste your user token in **Settings → ListenBrainz** to submit finished listens (50% or 4 min) and optional `playing_now` updates, with an offline retry queue and rate-limit backoff. |
| **App updates (GitHub Releases)** | **On by default for direct/GitHub installs** (automatically disabled when installed from F-Droid or another store, and toggleable anytime in **Settings → App updates & verification**). Queries `api.github.com` / GitHub's HTTPS release CDN over `Http.kt` (allowlisted hosts only), verifies `soundtrail-release-manifest.json`, monotonic `versionCode`, byte length, SHA-256 digest, and the APK's X.509 v2/v3 signing certificate before handing the package to Android's `PackageInstaller`. |

---

## Privacy & security

- **Local by default:** Pins, playlists, Sound Trails, automations, Home coordinates, local play history, and taste-quiz answers live in private app storage on your phone.
- **Hardware-backed secrets:** Jellyfin tokens, Mood AI API keys, and cloud sync credentials/recovery keys are encrypted with **Android Keystore AES-GCM** (no plaintext fallback).
- **Strict backup allowlists:** `backup_rules.xml` and `data_extraction_rules.xml` allowlist only pins, playlists, and automations — secrets, mood settings, taste answers, local play history, and audio files are excluded by omission (verified by `BackupRulesTest`).
- **HTTPS enforced in code:** `EndpointPolicy.kt` enforces HTTPS on every outgoing connection with a single explicit exception for a user's self-hosted Jellyfin server (`TransportRule.JELLYFIN`). Redirects are never followed automatically.
- **Zero Play services & zero third-party telemetry:** Motion detection for opt-in automations uses on-device GPS speed only — no Google Play services, no Activity Recognition SDK, and no third-party tracking libraries. Optional anonymous app usage counts (**off by default**) send only coarse feature counters — never account tokens, song links, places, coordinates, or taste-quiz answers — to your configured sync server.
- **Android Auto access control:** `AutoClientPolicy` restricts the exported `MediaBrowserService` by system UID to known car hosts, system UI, and callers holding `MEDIA_CONTENT_CONTROL`.

---

## Permissions

| Permission | Why it's needed |
| --- | --- |
| `INTERNET` | YouTube Music, your Jellyfin server, OpenFreeMap/VersaTiles vector map tiles, optional cloud sync, ListenBrainz, TheAudioDB, LRCLIB synced lyrics, or an opted-in mood model |
| `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION` | Dropping pins at your location, distance sorting, Walk Mode, and opt-in automations |
| `FOREGROUND_SERVICE_LOCATION` | Visible persistent notification while the opt-in automation watch is enabled |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Background audio playback with notification, lockscreen, Bluetooth, and car controls |
| `FOREGROUND_SERVICE_MICROPHONE` | Visible persistent notification (with **Pause** and **Turn off** controls) while opt-in Car Play `"Sound Trail"` / `"SoundTrail"` wake-word listening is active |
| `RECORD_AUDIO` | Requested on first install (and when tapping the microphone on **Ask** or enabling Car Play wake-word listening); processed by the phone's speech recognizer (on-device when available) and never stored |
| `REQUEST_INSTALL_PACKAGES` | Hands a cryptographically verified update APK (SHA-256 + X.509 signing certificate matched) to Android's `PackageInstaller` when you install an update in **Settings → App updates & verification** |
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
adb uninstall mob5824.soundtrail.app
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

Place it behind a TLS reverse proxy (see [`server/README.md`](server/README.md) and [`server/Caddyfile.example`](server/Caddyfile.example)), then enter your `https://` URL in **Settings → Cloud sync**. The server writes automatic integrity-checked SQLite snapshots under `server/data/backups` and includes zero-PII operational and opt-in app analytics via `python3 run.py analytics` and an optional `SOUNDTRAIL_ADMIN_TOKEN`-gated dashboard at `/admin/analytics`.

---

## Releases

Releases are published manually via **Actions → Release → Run workflow** (`.github/workflows/release.yml`); merging a pull request does not trigger a release automatically. Earlier releases (v1.0.1–v1.0.8) remain at [Geotagged-Music-App releases](https://github.com/egrie-tech/Geotagged-Music-App/releases).

| Input | Description |
| --- | --- |
| **`release_type`** | **`patch`** (default — publishes configured version if untagged, otherwise `X.Y.Z+1`), **`update`** (`X.Y+1.0`), or **`main`** (`X+1.0.0`). |
| **`version`** | Optional exact version override (`X.Y.Z`); overrides `release_type` when set. Existing tags are never moved. |
| **`ref`** | Branch or tag to release from (default `main`). |
| **`dry_run`** | Run all tests, F-Droid checks, and APK builds without committing, tagging, or publishing. |
| **`require_release_signing`** | Fail the release if production signing secrets are not configured (default `false`, which warns and falls back to the shared debug key until secrets are set). |

Every release runs server tests, release-script tests, Android unit tests, `:app:assembleDebug`, unsigned `:app:assembleRelease` (required by F-Droid), `tools/fdroid_recipe_sync.py`, `tools/fdroid_check.py`, and `tools/fdroid_lint.py`. It then signs `app-release-unsigned.apk` out-of-tree (`zipalign` + `apksigner` v1/v2/v3) using GitHub Repository Secrets, attests build provenance, and publishes `soundtrail-X.Y.Z.apk`, `soundtrail-X.Y.Z.apk.sha256`, and `soundtrail-release-manifest.json`.

### Setting up production release signing secrets (Play Protect & verified auto-updates)

`app/build.gradle.kts` deliberately leaves `release` unsigned so F-Droid can build `app-release-unsigned.apk` from the Git tag and sign with F-Droid's own key. For direct GitHub Releases and verified in-app updates, generate a private 4096-bit RSA PKCS#12 release keystore **outside** the repository and configure four GitHub Actions secrets:

```bash
# Generates ~/.soundtrail-signing/soundtrail-release.p12 (mode 0600, outside git)
# and prints ready-to-run `gh secret set` commands + X.509 SHA-256 fingerprint:
python3 tools/generate_release_keystore.py
```

Add these four secrets under **GitHub → Settings → Secrets and variables → Actions**:

| Repository Secret | Value |
| --- | --- |
| `RELEASE_KEYSTORE_BASE64` | Base64-encoded PKCS#12 release keystore (`~/.soundtrail-signing/soundtrail-release.p12.base64`). Never use `keystore/soundtrail-debug.p12` — `sign_release.py` rejects `CN=Android Debug`. |
| `RELEASE_KEY_ALIAS` | Key alias inside the keystore (default: `soundtrail-release`). |
| `RELEASE_KEYSTORE_PASSWORD` | Keystore password printed by `tools/generate_release_keystore.py`. |
| `RELEASE_KEY_PASSWORD` | Private key password (same as `RELEASE_KEYSTORE_PASSWORD` for PKCS#12). |

---

## F-Droid

Soundtrail has no proprietary dependencies and ships an F-Droid recipe at `fdroid/mob5824.soundtrail.app.yml` (see [`fdroid/README.md`](fdroid/README.md) for submission details).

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

JVM tests cover music-link parsing, YouTube Music InnerTube playback & playlist import, playback queue shuffle/repeat/reordering, MVT vector tile decoding & Place Stack clustering, Sound Trails & hands-free Walk Mode progress, portable `.soundtrail` share cards, `.lrc` & embedded offline audio lyrics parsing, Sleep Timer fade curves, Listening Insights aggregation, Taste Quiz & privacy invariants, Mood engine/resolver/consent, E2EE cloud sync, ListenBrainz scrobbling, Android Auto browse/policy rules, backup allowlists, and source-inspection security checks (`CredentialLoggingTest`, `SecretStoreTest`, `BackupRulesTest`, `TastePrivacyTest`).

---

**Brand Kit:** [`brand/`](brand/README.md) (SVG marks, wordmarks, feature banner, WCAG color tokens, and offline style sheet)

**References:** [Jellyfin API](https://api.jellyfin.org/) · [TheAudioDB](https://www.theaudiodb.com/free_music_api) · [LRCLIB](https://lrclib.net/) · [OpenStreetMap](https://www.openstreetmap.org/copyright) · [OpenFreeMap](https://openfreemap.org/) · [VersaTiles](https://versatiles.org/) · [ListenBrainz](https://listenbrainz.org/)
