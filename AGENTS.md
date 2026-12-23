# AGENTS.md

Guidance for coding agents (and people) working in this repository. Read this before changing
anything; it records the rules the codebase is held to and *why*, so a change that breaks one is a
deliberate decision rather than an accident.

`README.md` is the user-facing description of the app and is kept accurate deliberately — several
sections below point at it. If you change behaviour, change the README in the same change.

## What this is

An Android app (Kotlin + Jetpack Compose, minSdk 26, targetSdk 35) that saves songs as
location-based pins, plays them, and builds mood mixes. It is shipped through F-Droid, so **every
dependency has to be free software** and the release build has to stay unsigned.

Two music sources: **YouTube Music** (public InnerTube endpoints, no account) and **the user's own
Jellyfin server**. Plus local audio files the user attaches. **ListenBrainz scrobbling is opt-in and
off by default.**

Also in the tree: a small Python sync server (`server/`) and a set of release/F-Droid tooling scripts
(`tools/`, `.github/scripts/`).

## Build and test

```bash
# What CI runs for every push and pull request (:app:lintVitalRelease runs via assembleRelease)
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease

# Unit tests only, while iterating (fastest; skips lintVitalRelease and the APKs)
./gradlew :app:testDebugUnitTest

# Instrumented tests: need a device or emulator. CI only *compiles* them.
./gradlew :app:connectedDebugAndroidTest

# Python suites, all standard library only
python3 -m unittest discover -s server -v
python3 -m unittest discover -s tools -p 'test_*.py'
python3 -m unittest discover -s .github/scripts -p 'test_*.py'

# F-Droid gates. fdroid_check.py needs nothing; fdroid_lint.py needs fdroidserver, see below.
python3 tools/fdroid_check.py
python3 tools/fdroid_recipe_sync.py --check
python3 -m venv .venv-fdroid && .venv-fdroid/bin/pip install fdroidserver
.venv-fdroid/bin/python tools/fdroid_lint.py --require
```

Toolchain: **JDK 17**, **Android SDK Platform 35**, Gradle 8.9 (via the committed wrapper),
**Kotlin 2.0.21**, AGP 8.7.3. `local.properties` is git-ignored; don't commit it.

If Gradle or the SDK cannot be downloaded in your environment, say so plainly and lean on CI rather
than claiming a build passed. Do not guess that it compiled.

## Layout

```
app/src/main/java/mob5824/soundtrail/app/
  MainActivity.kt, MainViewModel.kt   Compose host and the one state holder for the whole app
  ui/                                 Screens and drawing (Compose). MapMath.kt is pure and tested.
  playback/                           PlaybackHub (queue), JellyfinPlayer, media session / Auto tree
  integrations/                       Jellyfin, AddressGeocoder (Photon/Nominatim), CoverArt,
                                      Http.kt (the only HTTP transport), EndpointPolicy,
                                      MusicLinkParser, SecretStore
  integrations/youtube/               InnerTube client — the only Java in the app
  mood/                               On-device mood engine & mixer (standalone Mood tab removed)
  taste/                              Local, skippable Taste Quiz (up to 10 genres, artist picker)
  sync/                               E2E-encrypted sync client against server/
  scrobble/                           ListenBrainz client, ScrobblePolicy (the listen rule)
  data/                               Pins, Sound Trails, Passport & pure-Kotlin QrMatrix,
                                      ReleaseNotes, playlists, automations, backups, AppSettings,
                                      legacy cleanup
  update/                             Verified GitHub Releases in-app updater (SHA-256 + X.509)
  voice/                              VoiceSpeaker (3 local offline VoicePresets), CarWakeWordService
  widget/                             Home-screen widget & Quick Settings tiles (Pin Here, Play Taste)
  assistant/, auto/, automation/, location/
docs/                                 Installation walkthrough video (`installation-video.mp4`)
server/                               Self-hosted sync API and its tests
tools/                                F-Droid gates, keystore helper, and icon/brand generation
.github/scripts/                      bump_version.py, generate_release_notes.py, sign_release.py
fdroid/                               The build recipe F-Droid consumes, plus a lint config stub
fastlane/metadata/                    Store listing, descriptions, and per-versionCode changelogs
```

Architecture in one line: one `MainViewModel` holds an immutable `AppState` exposed as `StateFlow`;
screens are stateless Composables taking that state and callbacks; all network work is
`Dispatchers.IO` or a purpose-built single-thread executor.

## Hard rules

These are not style preferences. Several are enforced by tests that **read the source tree**
(`MainSources.kt` exists for exactly this), so a violation fails the build rather than being caught
in review.

1. **No Google Play services, Firebase, ads, analytics, or tracking.** No billing, no Play Sign-In.
   The only Google string left in the manifest is the `com.google.android.gms.car.application`
   meta-data key, which Android Auto requires and which pulls in no library.
2. **No new third-party dependency without a real reason.** The HTTP client is hand-written
   (`integrations/Http.kt`) so the transport policy is enforceable. QR code generation for Passports
   is pure Kotlin (`data/QrMatrix.kt`, no ZXing). `androidx.media:media` (not media3) is deliberate.
   `androidx.biometric` is deliberately *not* used — a test asserts the recovery-key gate costs no
   dependency, no base class and no theme change.
3. **Every outbound request goes through `httpRequest()` in `integrations/Http.kt`.** It applies
   `EndpointPolicy`: HTTPS everywhere, plain HTTP only for a caller that names
   `TransportRule.JELLYFIN` in writing. **Redirects are never followed** — a 3xx is an error.
   Certificates validate against the system trust store; no pinning, no custom `TrustManager`.
   Do not add a file-upload, WebView, or second HTTP path that bypasses this.
4. **The app keeps no logs at all.** Not "no secrets in logs" — no `Log.d`, no `println`, nothing.
   That is how no credential can ever be logged, and `CredentialLoggingTest` fails the build over a
   single logging call anywhere in `src/main`. If a diagnostic is genuinely needed, guard it with
   `BuildConfig.DEBUG`, redact through `redactAuthorization()`, and update that test deliberately in
   the same commit.
5. **Credentials never touch disk in plaintext and never enter a URL.** Use `SecretStore` (Android
   Keystore, non-exportable key); a test fails if it ever grows a plaintext fallback. Git-ignore new
   keystores. `keystore/soundtrail-debug.p12` is the one committed key on purpose (public debug
   credentials, debug builds only — F-Droid signs its own release APKs).
6. **Song links carry only an opaque id.** Exactly two shapes: `jellyfin:item:<id>` (16–64 of
   `[A-Za-z0-9-]`) and `ytmusic:track:<videoId>` (11 of `[A-Za-z0-9_-]`). Never a server address,
   token, or web URL. `MusicLinkParser` is the one place that reads them.
7. **Backups are an allowlist.** `res/xml/backup_rules.xml` and `data_extraction_rules.xml` include
   only pins, playlists and automations. A preference file that can hold a credential must be added
   to **neither** — leaving it out *is* the exclusion. Adding a redundant `<exclude>` is a fatal
   Android lint error. `BackupRulesTest` enforces all of this; when you add a credential-bearing
   prefs file, also add it to the "deliberately not included" comment in both files.
8. **No release signing config.** `assembleRelease` must yield `app-release-unsigned.apk`; F-Droid
   signs what it publishes. `tools/fdroid_check.py` and the release workflow assert this.
9. **Cleartext HTTP is for the user's own Jellyfin server and nothing else.** Sync, YouTube Music,
   OpenFreeMap/VersaTiles, Photon/Nominatim, ListenBrainz, and GitHub Releases are HTTPS-only.

## Conventions

- **Kotlin 2.0.21 only.** Do not use language features from newer releases — in particular
  `break`/`continue` inside an inline lambda is **not available** (it landed in Kotlin 2.2) and
  fails the build. This exact mistake broke the release once; restructure so the decision is made
  inside the lambda and acted on after it returns.
- **Java is limited to `integrations/youtube/`** (InnerTube). New app code should be Kotlin.
- Comments explain *why*, in prose, and the codebase is dense with them. Match that: a comment that
  restates the code is noise, but a comment recording a non-obvious constraint is expected. Do not
  strip existing rationale comments.
- Test names are backticked sentences describing the guarantee
  (``@Test fun `the sync server rejects plain http, even on a local address`()``). Follow that.
- Security- and policy-critical rules are pure objects (`EndpointPolicy`, `ScrobblePolicy`,
  `MusicLinkParser`, `MapMath`, `SyncRetry`) so they can be unit-tested on the JVM. Prefer that shape
  over burying logic in an Android type.
- Keep `AppState` immutable; update it with `_state.update { it.copy(...) }`.
- Anything that leaves the device must be visible in the README's network/privacy sections.

## Pinned product decisions

Change these only if the user asks for a change; they were chosen deliberately and are documented.

- **ListenBrainz**: off by default; opt-in per token; a listen counts after **half the track or four
  minutes, whichever comes first**; `playing_now` is a separate switch; listens queue on disk
  (cap 1,000) and requests are spaced ≥1 s. The user token is stored in private prefs — masked in
  the UI, never logged, **not** Keystore-encrypted, and not backed up or synced.
- **YouTube Music**: no account, no sign-in, no cookies, no audio downloaded for keeps. Streams are
  resolved on demand. Provider refusals (age, region, bot check) are surfaced as errors and **never
  bypassed** — do not add signature deciphering, cookie harvesting, or PO-token workarounds.
- **A YouTube Music playlist import is a snapshot, not a subscription.** It writes ordinary
  `ytmusic:track:` rows through `PlaylistImporter`, is additive and idempotent (ids derive from the
  link), and never overwrites a playlist or a hand-added song. Do not add background re-syncing of a
  remote playlist without saying so in the UI.
- **The entry quiz is local, skippable, and only a hint.** It supports up to 10 genres (including
  Classic rock and Christian / worship) with auto-capitalized artist entry, stores option ids in the
  existing `soundtrail_mood` preferences file — never a new file, which would fall outside the
  backup exclusions — and its profile may tilt a mood mix by at most `TasteProfile.strength` (12%).
  Generic `"play music"` Ask requests play directly from Taste Quiz answers and reply simply
  `"Playing from your Taste Quiz."` Do not sync it and do not add analytics to it.
  `TastePrivacyTest` enforces the storage and network sides of that.
- **Removed features stay removed.** Spotify, SoundCloud, TheAudioDB song lookup, synced lyrics
  (LRCLIB), the standalone Mood tab, external Mood AI model settings, and High Contrast theme were
  removed deliberately. Do not reintroduce them. `LegacyServiceCleanup` strips dead Spotify /
  SoundCloud rows once on upgrade.
- **No persistent ongoing status notifications.** Background playback, Arrival & location watch, and
  Car Play run without persistent notifications (guided by the Unrestricted background battery
  shortcut in Quick Setup and Settings). Notifications only ask if the listener wants to play.
- **Local spoken voices only.** Spoken replies offer 3 selectable on-device presets (`Warm`,
  `Bright`, `Calm` in `voice/VoicePreset.kt` & `VoiceSpeaker.kt`). Voice selection strictly filters
  to installed offline TTS voices (`!isNetworkConnectionRequired`) — never network TTS.
- **SoundTrail Passport is strictly local & credential-free.** `data/Passport.kt` exports/imports
  pins, Sound Trails, and referenced leg playlists via pure-Kotlin QR (`soundtrail://passport/...`)
  or `.json` file. Only `MusicLinkParser`-validated opaque song IDs are ever exported.
- **Pin Editor supports songs, albums, and playlists.** Pinning an album or playlist titles the pin
  after the album/playlist (no duplicate first-song card) and saves the full collection as a
  place-linked playlist. Dropping a pin via map long-press collapses the address/coordinate picker
  by default behind a `"Change spot"` toggle.
- **4 WCAG-AA themes & version-specific Release Notes.** Default Mint, Christmas (optional gentle
  snowfall + December-only prompt), Autumn Warm, and Ocean Midnight (`ThemeContrastTest` enforces
  ≥ 4.5:1). Post-update Release Notes match `versionCode`/`versionName` via
  `ReleaseNotesPolicy.catalog` or the build-time bundled changelog (`R.string.release_changelog_b64`).
- **Motion comes from GPS speed**, not Activity Recognition (which would need Play services).

## Releases

The workflow is `.github/workflows/release.yml` ("Release"). It is **manual-only**, triggered via
*Actions → Release → Run workflow* with five inputs: `release_type` (`patch`, `update`, or `main`),
`version` (an optional exact `X.Y.Z` override), `ref` (branch or tag), `dry_run`, and
`require_release_signing`.

Version selection lives in `.github/scripts/bump_version.py` and is unit-tested in
`.github/scripts/test_bump_version.py`. For `patch` (default), the configured version is released if
untagged and otherwise the next patch (`+0.0.1`) is chosen; `update` bumps the minor version
(`X.Y+1.0`); `main` bumps the major version (`X+1.0.0`); an explicit `version` overrides
`release_type`. `versionCode` only ever moves forward, and **a tag is never moved** — a version
whose tag exists is refused.

Order of operations, which matters: version selection → `tools/fdroid_recipe_sync.py` →
`.github/scripts/generate_release_notes.py` (auto-generates update-specific changelog from commits
since the previous `v*` tag when missing) → `tools/fdroid_check.py --write-missing-changelog` →
`tools/fdroid_lint.py` → build and test (`testDebugUnitTest`, `assembleDebug`,
`assembleDebugAndroidTest`, `assembleRelease`) → `.github/scripts/sign_release.py` (signs GitHub
Release APK out-of-tree while keeping `app-release-unsigned.apk` unsigned for F-Droid) → **only
then** commit, tag, push and publish. Everything up to the commit is local to the runner, so a
failure anywhere in the chain leaves `main` and the tags untouched.

Things that will bite you:

- `fdroid/mob5824.soundtrail.app.yml` must stay **byte-for-byte** what `fdroid rewritemeta` writes.
  `fdroid lint -f` fails otherwise. After editing the recipe, run
  `.venv-fdroid/bin/python tools/fdroid_lint.py --require` and paste rewritemeta's output rather
  than hand-wrapping prose.
- Store metadata has hard character limits (`tools/fdroid_check.py`): name 50, summary 80,
  description 4000, whatsNew 500. fdroiddata truncates silently, so over-length text ships broken.
- Each `versionCode` needs `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`.
- The version bump is pushed with `GITHUB_TOKEN`, so it does not re-trigger workflows ("`[skip ci]`").

## GitHub Actions

Three workflows: `Android build` (build + tests + F-Droid gates), `Server tests` (Python, 3.10 and
3.14), `Release` (manual `workflow_dispatch`). `android.yml` deliberately surfaces failures as **check annotations**,
because Actions log archives are not always retrievable. If you add a failure path, make sure the
annotation names the file, line and cause — a bare "`Something FAILED`" is not diagnosable.

## Documentation that must stay in sync

A change is not done until these agree with the code:

| Changed | Also update |
| --- | --- |
| User-visible behaviour | `README.md` (feature prose, privacy/networking claims) |
| Store listing facts | `fastlane/metadata/android/en-US/full_description.txt` |
| New network destination or non-free service | `README.md` network section **and** the `NonFreeNet` text in `fdroid/mob5824.soundtrail.app.yml` |
| New dependency or permission | `README.md`, `fdroid/README.md`, and the recipe's `MaintainerNotes` if a reviewer would ask |
| New credential-bearing prefs file | The comments in both backup rule files |

## Working style

- Find the root cause before editing. This repository has already paid for two guesses: a Kotlin
  feature that does not exist in 2.0.21, and a Java call to a method that did not exist. Both were
  one line; both were found by reading the actual error, not by pattern-matching.
- Prefer the smallest change that fixes the cause. Do not refactor adjacent code, rename things, or
  reformat files you were not asked to touch — the diffs here are read carefully.
- Verify with the real tool. `fdroidserver` is installable; use it instead of guessing at YAML
  formatting. If a fix depends on a compiler, run it.
- When a test encodes an obsolete premise, fix the test *and* say so in the commit message. Do not
  delete an assertion to make a build green.
- Report what you actually verified versus what you expect. If you could not run a build, say that.
