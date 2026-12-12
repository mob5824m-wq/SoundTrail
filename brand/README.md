# Soundtrail Brand Kit

![Soundtrail Feature Banner](assets/soundtrail-banner.svg)

Official brand guidelines, scalable vector marks, and machine-readable design tokens for **Soundtrail** — the privacy-first, free-software Android app for pinning songs to places, walking routes, and building on-device mood mixes.

Every logo SVG in [`brand/assets/`](assets/) and every token in [`brand/tokens.json`](tokens.json) is generated deterministically from [`tools/build_icon.py`](../tools/build_icon.py), [`ui/Theme.kt`](../app/src/main/java/mob5824/soundtrail/app/ui/Theme.kt), and [`ui/PinMapView.kt`](../app/src/main/java/mob5824/soundtrail/app/ui/PinMapView.kt) via [`tools/build_brand_kit.py`](../tools/build_brand_kit.py) so the brand kit and the shipped APK can never drift apart.

- **Offline visual style sheet:** Open [`brand/brand-kit.html`](brand-kit.html) in any browser (100% offline, zero external CDNs or network requests).
- **Design tokens (JSON):** [`brand/tokens.json`](tokens.json)
- **Vector assets (SVG):** [`brand/assets/`](assets/)

---

## 1. Brand Foundation & Naming

### Positioning & Pillars

1. **Tied to place** — Songs belong to street corners, train platforms, late-night drives, and trailheads, not engagement feeds.
2. **Private by architecture** — Local by default, hardware-backed Android Keystore secrets, zero analytics, zero ads, and zero Google Play services.
3. **Nocturnal clarity** — A calm, dark-first interface engineered so high-chroma chartreuse pins and warm ivory typography read effortlessly outdoors at night or in a car.
4. **100% free software** — MIT-licensed, reproducible, and distributed through F-Droid without proprietary SDKs, web font trackers, or binary blobs.

### Naming & Casing

| Context | Form | Notes |
| --- | --- | --- |
| **Prose, documentation & store listings** | **Soundtrail** | Single word, capital `S`, lowercase `t`. (Note: the GitHub repository slug `SoundTrail` uses historical CamelCase; user-facing prose always uses **Soundtrail**.) |
| **In-app header wordmark (`BrandHeader`)** | **soundtrail** | Strictly lowercase, `SansSerif Bold`, tight `-0.7sp` (`-0.033em`) tracking, paired to the right of the app mark. |
| **Application ID** | `mob5824.soundtrail.app` | Package & F-Droid metadata identifier. |

### Taglines & Core Vocabulary

- **Primary tagline:** *"Music for the places you love."*
- **Hero headline:** *"Every place has a song."*
- **Hero eyebrow:** `MUSIC, TIED TO PLACE`
- **Store short summary (≤ 80 chars):** *"Pin songs to places on a map, and get mixes from your own library."*

| Product term | Meaning & styling |
| --- | --- |
| **soundspot** (or **pin**) | A song saved to a physical place with an optional note (lowercase in prose: *"Add a soundspot"*). |
| **Sound Trail** | An ordered walking or driving route connecting two or more soundspots on the map. |
| **Walk mode** | Hands-free GPS route playback that advances tracks automatically as the listener reaches each stop. |
| **Mood mix** | An on-device ranked playlist built from how the listener describes their mood (gently tilted up to 12% by the local taste quiz). |
| **Your Sound Map** | Strict on-device listening insights (top pinned places, artists, vibes, and time-of-day patterns). |

---

## 2. Voice & Copy Principles

Soundtrail speaks like a thoughtful, technically honest tool built for a listener — never like an ad network or growth funnel.

- **Lead with the listener's moment, not plumbing:** Say *"Save a song to remember the moment"* rather than *"Create a geospatial media metadata record"*.
- **State privacy and network facts plainly:** Whenever data can leave the phone (an opted-in mood model, OpenStreetMap address lookup, ListenBrainz, or E2EE sync), name the exact destination and what is *not* sent.
- **No dark patterns, no hype, no exclamation spam:** Prefer calm imperatives (*"Add a soundspot"*, *"View place"*, *"Turn off sleep timer"*) over pushy prompts.
- **Surface provider refusals honestly:** When YouTube Music refuses a track (age, region, or bot check), explain the refusal plainly without workarounds.

| Do | Don't |
| --- | --- |
| *"Say how you feel; get a mix from your own library."* | *"Unlock AI-supercharged hyper-personalized vibes!"* |
| *"Sends only the typed query text — never device GPS or saved pins."* | *"We care deeply about your privacy."* (vague platitude) |
| *"Album covers load in memory and can be toggled off anytime in Settings."* | Hide network requests behind silent background fetches. |

---

## 3. Logo System

### Construction & Geometry

The Soundtrail mark unifies three ideas inside a single silhouette: a **map pin**, a **negative-space eighth note** with a **coral jewel center**, and **two concentric sound ripples** radiating toward the pin's tip.

- **Master grid:** `108 × 108` units (Android adaptive icon standard), with every visible contour contained inside the `66dp` (`r = 33`) circular launcher safe zone around `(54, 54)`.
- **Pin silhouette:** Head circle centered at `(54.0, 47.5)` with radius `25.5`, meeting straight tangent sides at `(36.89, 66.41)` and `(71.11, 66.41)` that converge at the tip `(54.0, 85.5)`.
- **Eighth-note knockout & jewel dot:** Note head centered at `(51.0, 53.5)` (`r = 6.2` knockout), rounded vertical stem at `x = 55.4` (`w = 3.2`, top `y = 33.5`), cubic Bezier flag `M55.40,33.50 C63.50,35.60 65.50,41.00 59.00,46.00`, and an inner coral dot (`#FF645E`, `r = 2.6`) floating at `(51.0, 53.5)`.
- **Sound ripples:** Two quadratic Bezier arcs knocked out below the note (`strokeWidth = 4.0` at `y = 66.0→69.6` and `strokeWidth = 3.4` at `y = 75.4→77.4`, round caps) spaced specifically so they never blur together at `40dp` launcher size.
- **Monochrome adaptation:** Below `32px` or in single-tint contexts (Android 13+ themed icons and `24dp` status-bar notifications), the coral dot and fine ripples are dropped and the note knockout is thickened (`bold_note()`) inside a single `evenOdd` compound path.

### Vector Asset Catalog

| Preview | File | ViewBox / Export | Intended Use |
| :---: | --- | --- | --- |
| <img src="assets/soundtrail-app-icon.svg" width="72" alt="App Icon" /> | [`assets/soundtrail-app-icon.svg`](assets/soundtrail-app-icon.svg) | `0 0 108 108` (`512×512`) | Primary app icon on its `#101114` rounded-square tile (`rx = 24`). Works on **any** light or dark backdrop. |
| <img src="assets/soundtrail-app-icon-circle.svg" width="72" alt="Circular App Icon" /> | [`assets/soundtrail-app-icon-circle.svg`](assets/soundtrail-app-icon-circle.svg) | `0 0 108 108` (`512×512`) | Pixel/AOSP circular adaptive launcher mask preview and avatar badge. |
| <img src="assets/soundtrail-mark-primary.svg" width="64" alt="Primary Mark" /> | [`assets/soundtrail-mark-primary.svg`](assets/soundtrail-mark-primary.svg) | `18 18 72 72` (`512×512`) | Standalone chartreuse mark with **true SVG mask knockouts**. Place **only on dark surfaces** (`#101114`–`#24272D` or dark hero gradients). |
| <img src="assets/soundtrail-mark-monochrome-light.svg" width="64" alt="Monochrome Light Mark" /> | [`assets/soundtrail-mark-monochrome-light.svg`](assets/soundtrail-mark-monochrome-light.svg) | `18 18 72 72` (`512×512`) | Single-color Warm Ivory (`#F7F7F4`) `evenOdd` silhouette for dark surfaces, small UI chrome (`16–32px`), and watermarks. |
| <img src="assets/soundtrail-mark-monochrome-dark.svg" width="64" alt="Monochrome Dark Mark" /> | [`assets/soundtrail-mark-monochrome-dark.svg`](assets/soundtrail-mark-monochrome-dark.svg) | `18 18 72 72` (`512×512`) | Single-color Nocturnal Ink (`#101114`) `evenOdd` silhouette for light paper, print, e-ink, and laser/emboss applications. |
| <img src="assets/soundtrail-wordmark-dark.svg" width="180" alt="Dark Wordmark Lockup" /> | [`assets/soundtrail-wordmark-dark.svg`](assets/soundtrail-wordmark-dark.svg) | `0 0 348 88` (`696×176`) | Primary horizontal lockup (`mark` + lowercase `soundtrail`) for dark headers, slides, and dark-mode READMEs. |
| <img src="assets/soundtrail-wordmark-light.svg" width="180" alt="Light Wordmark Lockup" /> | [`assets/soundtrail-wordmark-light.svg`](assets/soundtrail-wordmark-light.svg) | `0 0 384 88` (`768×176`) | Horizontal lockup for white/light backgrounds — keeps the chartreuse pin inside its high-contrast `#101114` tile paired with `#101114` type. |
| <img src="assets/soundtrail-banner.svg" width="220" alt="Feature Banner" /> | [`assets/soundtrail-banner.svg`](assets/soundtrail-banner.svg) | `0 0 1024 500` (`1024×500`) | Repository hero, release announcement banner, and `1024×500` store feature graphic. |

### Clear Space, Minimum Sizes & Misuse Rules

- **Clear space:** Maintain clear space around the standalone mark of at least **25% of the mark's height** on all sides (matching the adaptive icon's `21dp` safe margin around the `66dp` safe zone). For wordmark lockups, keep at least **50% of the icon tile height** clear on all four sides.
- **Minimum sizes:**
  - Full-color mark (with ripples and coral dot): **`40px` / `34dp` minimum** (`34dp` in `BrandHeader`).
  - Monochrome silhouette (`soundtrail-mark-monochrome-*.svg`): **`16px`–`24dp`** (notifications, favicons, small badges).
- **Logo Don'ts:**
  - **Never place bare `#D9F67A` chartreuse directly on white or light backgrounds** (`1.25:1` contrast). On light surfaces, always use `soundtrail-app-icon.svg`, `soundtrail-wordmark-light.svg` (which frames the mark in its `#101114` tile), or `soundtrail-mark-monochrome-dark.svg`.
  - **Never capitalize the wordmark lockup** (`SoundTrail` or `SOUNDTRAIL`) next to the icon — the lockup is always lowercase `soundtrail`.
  - **Never recolor the pin** to third-party streaming brand greens/reds, add drop shadows/glows, stretch proportions, or fill in the knocked-out musical note.

---

## 4. Color System & WCAG Contrast

Soundtrail is **dark-only by design** (`android:forceDarkAllowed="false"` prevents OEM dark-mode inversion). Every foreground text and accent color in [`ui/Theme.kt`](../app/src/main/java/mob5824/soundtrail/app/ui/Theme.kt) is unit-tested by [`ThemeContrastTest.kt`](../app/src/test/java/mob5824/soundtrail/app/ui/ThemeContrastTest.kt) to exceed **WCAG 2.1 AA (4.5:1)** on every surface tier, with primary copy and brand chartreuse achieving **WCAG AAA (12.4:1–17.6:1)**.

### Surfaces & Structural Chrome

| Token | Name | Hex | RGB | Role |
| --- | --- | --- | --- | --- |
| `Palette.background` | **Nocturnal Ink** | `#101114` | `16, 17, 20` | App canvas, status/navigation bars, icon tile, text on `PrimaryButton` |
| `Palette.surface` | **Obsidian Card** | `#1B1D22` | `27, 29, 34` | `SurfaceCard`, `TrackRow`, `NowPlayingBar`, modal dialogs |
| `Palette.elevated` | **Elevated Slate** | `#24272D` | `36, 39, 45` | Active bottom-nav pill, circular header buttons, secondary chips |
| `Palette.controlTrack` | **Control Track** | `#2D3139` | `45, 49, 57` | `surfaceContainerHighest`, unchecked switch tracks |
| `Palette.border` | **Hairline Slate** | `#4A505A` | `74, 80, 90` | `1dp` structural hairlines (`42%` alpha on cards, `55%–70%` on chrome) |
| `Palette.outline` | **Interactive Outline** | `#868E9A` | `134, 142, 154` | Text-field outlines & off-state switch thumbs (`5.10:1` on `surface`, `3.95:1` on `controlTrack`) |

### Brand, Typography & Source Accents (with Verified Contrast Ratios)

| Token | Name | Hex | On `#101114` | On `#1B1D22` | On `#24272D` | Semantic Role |
| --- | --- | --- | :---: | :---: | :---: | --- |
| `Palette.primary` | **Electric Chartreuse** | `#D9F67A` | **15.66:1** (AAA) | **13.98:1** (AAA) | **12.41:1** (AAA) | Pin mark, primary CTAs, eyebrows, active icons, Sound Trail lines |
| `Palette.text` | **Warm Ivory** | `#F7F7F4` | **17.59:1** (AAA) | **15.71:1** (AAA) | **13.94:1** (AAA) | Primary headlines, song titles, wordmark, primary body text |
| `Palette.secondary` | **Mist Grey** | `#C9CDCC` | **11.77:1** (AAA) | **10.51:1** (AAA) | **9.33:1** (AAA) | Artist names, supporting descriptions, inactive tab icons/labels |
| `Palette.muted` | **Slate Caption** | `#A4AAA8` | **8.00:1** (AAA) | **7.14:1** (AAA) | **6.34:1** (AA+) | Helper captions, timestamps, dismiss/remove actions |
| `Palette.lilac` | **Soft Lavender** | `#CFC0FC` | **11.33:1** (AAA) | **10.12:1** (AAA) | **8.98:1** (AAA) | Sleep timer active state, E2EE cloud sync, local audio progress |
| `Palette.coral` | **Warm Peach-Coral** | `#FFB69A` | **11.16:1** (AAA) | **9.96:1** (AAA) | **8.84:1** (AAA) | Warm mood accents, playback errors, destructive confirmations |
| `Palette.ember` | **Warm Ember** | `#FF7A75` | **7.46:1** (AAA) | **6.66:1** (AA+) | **5.91:1** (AA+) | Mood reading energy and tempo meter bars |
| `Palette.jellyfin` | **Orchid Purple** | `#D8A1F2` | **9.26:1** (AAA) | **8.27:1** (AAA) | **7.34:1** (AAA) | Self-hosted Jellyfin `ProviderPill` and playback bar |
| `Palette.youTubeMusic` | **Coral Red** | `#FF8888` | **8.21:1** (AAA) | **7.33:1** (AAA) | **6.51:1** (AA+) | YouTube Music `ProviderPill` and playback bar |

Supporting container & artwork colors:
- **`Palette.primaryDark` (`#303D19` — Deep Olive):** Material 3 `primaryContainer` fill paired with `#D9F67A` foreground.
- **`errorContainer` (`#4A2520` — Deep Rust):** Material 3 error container paired with `#FFB69A` foreground.
- **`iconCoralDot` (`#FF645E` — Icon Jewel Coral):** High-chroma coral dot used strictly inside the `tools/build_icon.py` mark so the `2.6dp` center reads vividly at `40dp` launcher size.
- **`HomeHero` Gradient:** `135°` linear gradient `#344238` → `#242D29` → `#20252C` with `#D2DCCE` (**Sage Mist**) supporting copy.
- **`ProviderArtwork` Fallback Gradients** (shown when album covers are toggled off or unavailable):
  - **Jellyfin:** `#2E2440` → `#7A4E9B`
  - **YouTube Music:** `#3A1A1A` → `#CC3333`
  - **Local Audio (`♪`):** `#2A263D` → `#6B5B95`

### Dark Cartographic Palette (`MapPalette`)

Soundtrail renders OpenStreetMap vector tiles directly on a Compose `Canvas` in muted nocturnal hues so `#D9F67A` pins and route lines always remain the brightest focal layer on screen:

| Layer | Token | Hex | Layer | Token | Hex |
| --- | --- | --- | --- | --- | --- |
| Coordinate grid | `graticule` | `#17191E` | Minor path / alley | `roadMinor` | `#252932` |
| Parks & forest | `park` | `#17261C` | Residential street | `roadResidential` | `#313642` |
| Lakes & ocean | `waterArea` | `#12263A` | Collector street | `roadTertiary` | `#3E4554` |
| Rivers & canals | `waterway` | `#1E3E5C` | Secondary arterial | `roadSecondary` | `#4D5668` |
| Building fill | `buildingFill` | `#1C2028` | Primary arterial | `roadPrimary` | `#606B80` |
| Building outline | `buildingStroke` | `#282D38` | Highway / motorway | `roadMotorway` | `#77849E` |
| Admin boundary | `boundary` | `#343A48` | Rail & transit | `railway` | `#3B4150` |
| Water body label | `waterLabel` | `#90BEEA` (`7.87:1` on `waterArea`, `3.5dp` halo) | | | |

---

## 5. Typography

### Font Stack & FOSS Policy

Soundtrail uses the platform's native geometric/neo-grotesque sans-serif (`FontFamily.SansSerif` → **Roboto** / **Noto Sans** on Android; `system-ui, -apple-system, 'Segoe UI', Roboto, 'Noto Sans', sans-serif` on web).

> **Hard rule:** Never load fonts from Google Fonts (`fonts.googleapis.com` / `fonts.gstatic.com`) or bundle non-free `.ttf`/`.woff2` files in web views, documentation, or sync dashboards. System fonts load instantaneously offline and leak zero IP addresses.

### Type Scale (`ui/Theme.kt`)

| Role | Size | Line Height | Weight | Tracking | Typical Usage |
| --- | :---: | :---: | :---: | :---: | --- |
| `displayLarge` | `46sp` | `49sp` | Bold (`700`) | `-1.7sp` | Hero statement (*"Every place has a song."*) |
| `headlineLarge` | `34sp` | `39sp` | Bold (`700`) | `-1.0sp` | Full-screen modal / recap hero numbers |
| `headlineMedium` | `27sp` | `32sp` | Bold (`700`) | `-0.7sp` | Screen titles (Settings, Insights, Trail Creator) |
| `headlineSmall` | `23sp` | `29sp` | Bold (`700`) | `-0.4sp` | Major card headlines & empty-state headers |
| **Wordmark** | `21sp` | `26sp` | Bold (`700`) | `-0.7sp` | `BrandHeader` lowercase `soundtrail` lockup |
| `titleLarge` | `21sp` | `26sp` | SemiBold (`600`) | `0sp` | `SectionHeading` (*"Around you"*, *"Your soundspots"*) |
| `titleMedium` | `16sp` | `22sp` | SemiBold (`600`) | `0sp` | Song titles in `PinCard`, `TrackRow`, and `NowPlayingBar` |
| `titleSmall` | `14sp` | `20sp` | SemiBold (`600`) | `0sp` | Sub-card headings and dialog preset tiles |
| `bodyLarge` | `16sp` | `24sp` | Regular (`400`) | `0sp` | Primary reading prose and text inputs |
| `bodyMedium` | `14sp` | `20sp` | Regular (`400`) | `0sp` | Artist names, pin notes, `PrimaryButton` labels (Bold) |
| `bodySmall` | `12.5sp` | `18sp` | Regular (`400`) | `0sp` | Dense technical metadata & secondary hints |
| **Eyebrow** | `12.5sp` | `17sp` | SemiBold (`600`) | `+1.7sp` | `UPPERCASE` chartreuse category kickers (`MUSIC, TIED TO PLACE`) |
| `labelMedium` | `12.5sp` | `17sp` | SemiBold (`600`) | `0sp` | `ProviderPill`, distance readouts, bottom-nav tab labels |
| `labelSmall` | `11.5sp` | `16sp` | Medium (`500`) | `0sp` | Compact badges and map attribution |

---

## 6. UI Component & Shape Language

Soundtrail separates layers through **tonal surface steps and 1dp hairline borders** — never drop shadows or blurred glassmorphism.

- **Corner Radius Ladder:**
  - `24dp` — Hero feature banners (`HomeHero`)
  - `18dp` — Standard content cards (`SurfaceCard`, `16dp` internal padding, `1dp` `#4A505A` border at `42%` alpha)
  - `16dp` — Interactive list items (`TrackRow`) and selected bottom-navigation tab indicator
  - `15dp` — `PrimaryButton` (`50dp` height, `#D9F67A` fill, `#101114` bold label) and `55dp` `ProviderArtwork` tiles
  - `12dp` — Modal option tiles (e.g., Sleep Timer duration presets)
  - `10dp` — Compact `38dp` album-cover thumbnail inside `NowPlayingBar`
  - `50%` (Stadium / Circle) — `ProviderPill` (`13%` accent background tint, `10dp × 5dp` padding), Settings filter chips (`18%` selected tint + `70%` border), `42dp` circular Play button, and `40dp` circular header Settings button.
- **Signature Visual Motif (Radar Sound Rings):**
  - Hero banners and empty-map backdrops echo the logo's ripples using 3–4 concentric `1dp–1.5dp` hairline circles in `#D9F67A` at `16%` opacity, accented with small `3dp–8dp` soundspot dots in `#D9F67A`, `#FFB69A`, and `#CFC0FC`.

---

## 7. Regenerating & Verifying the Brand Kit

Whenever [`tools/build_icon.py`](../tools/build_icon.py), [`ui/Theme.kt`](../app/src/main/java/mob5824/soundtrail/app/ui/Theme.kt), or [`ui/PinMapView.kt`](../app/src/main/java/mob5824/soundtrail/app/ui/PinMapView.kt) changes, regenerate and verify the brand kit from the repository root:

```bash
# Regenerate brand/tokens.json and all 8 SVGs in brand/assets/
python3 tools/build_brand_kit.py

# Verify committed brand files match the app source of truth
python3 tools/build_brand_kit.py --check
python3 -m unittest discover -s tools -p 'test_build_brand_kit.py'
```

All brand assets in this directory are released under the repository's [MIT License](../LICENSE).
