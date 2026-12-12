#!/usr/bin/env python3
"""Generate Soundtrail's brand kit SVGs and W3C-style design tokens from source of truth.

Logo paths come directly from `tools/build_icon.py` so the brand marks, wordmark lockups,
and feature banner share the exact geometry shipped in the Android APK. Palette and map
colours are read and cross-checked against `ui/Theme.kt` and `ui/PinMapView.kt` so design
tokens never drift from the app.

Usage
-----
    python3 tools/build_brand_kit.py           # write brand/assets/*.svg and brand/tokens.json
    python3 tools/build_brand_kit.py --check   # exit 1 if committed brand files are out of date
"""

from __future__ import annotations

import json
import math
import pathlib
import re
import sys

TOOLS_DIR = pathlib.Path(__file__).resolve().parent
if str(TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(TOOLS_DIR))

import build_icon  # noqa: E402

THEME_REL = pathlib.Path("app/src/main/java/mob5824/soundtrail/app/ui/Theme.kt")
MAP_REL = pathlib.Path("app/src/main/java/mob5824/soundtrail/app/ui/PinMapView.kt")

SYSTEM_SANS = "system-ui, -apple-system, 'Segoe UI', Roboto, 'Noto Sans', Ubuntu, Cantarell, Helvetica, Arial, sans-serif"
SYSTEM_MONO = "ui-monospace, 'SFMono-Regular', Menlo, Monaco, Consolas, 'Liberation Mono', monospace"

PALETTE_META: dict[str, tuple[str, str]] = {
    "background": ("Nocturnal Ink", "Primary app backdrop, system bars, and adaptive icon tile"),
    "surface": ("Obsidian Card", "Standard cards, track rows, bottom sheets, and dialogs"),
    "elevated": ("Elevated Slate", "Active navigation pill, secondary chips, and floating controls"),
    "controlTrack": ("Control Track", "Unchecked switch tracks and highest container tier"),
    "border": ("Hairline Slate", "Subtle 1dp card and container borders (typically 42%-70% alpha)"),
    "outline": ("Interactive Outline", "Text input outlines and unchecked switch thumbs (>= 3.9:1)"),
    "primary": ("Electric Chartreuse", "Primary pin mark, CTA buttons, eyebrows, active icons, and route lines"),
    "primaryDark": ("Deep Olive", "Primary container fill behind chartreuse accents"),
    "text": ("Warm Ivory", "Primary headlines, titles, and body copy"),
    "secondary": ("Mist Grey", "Artist names, supporting body copy, and inactive tab labels"),
    "muted": ("Slate Caption", "Timestamps, helper captions, and subtle actions (>= 6.3:1)"),
    "coral": ("Warm Peach-Coral", "Mood warmth accents, warnings, and destructive prompts"),
    "lilac": ("Soft Lavender", "Sleep timer, E2EE sync indicators, local audio accents, and secondary highlights"),
    "ember": ("Warm Ember", "Mood reading energy and tempo meter bars"),
    "jellyfin": ("Orchid Purple", "Self-hosted Jellyfin provider pills and progress accents"),
    "youTubeMusic": ("Coral Red", "YouTube Music provider pills and progress accents"),
}

MAP_META: dict[str, str] = {
    "graticule": "Fallback map coordinate grid lines",
    "park": "Parks, forests, and green landcover polygons",
    "waterArea": "Oceans, lakes, and river polygons",
    "waterway": "Streams, canals, and river centerlines",
    "buildingFill": "Building footprint fill at street zoom",
    "buildingStroke": "Building footprint hairline outline",
    "boundary": "Administrative borders",
    "railway": "Rail and transit lines",
    "roadMinor": "Footpaths, service alleys, and minor tracks",
    "roadResidential": "Residential and local streets",
    "roadTertiary": "Neighborhood collector streets",
    "roadSecondary": "Secondary arterial roads",
    "roadPrimary": "Primary arterial roads",
    "roadMotorway": "Highways and freeways",
    "waterLabel": "High-contrast water body labels (>= 7.8:1 on waterArea)",
}


def parse_kotlin_colors(text: str) -> dict[str, str]:
    """Extract `val name = Color(0xFFRRGGBB)` constants from a Kotlin source file."""
    found: dict[str, str] = {}
    for match in re.finditer(r"val\s+([A-Za-z0-9_]+)\s*=\s*Color\(0xFF([0-9A-Fa-f]{6})\)", text):
        found[match.group(1)] = f"#{match.group(2).upper()}"
    return found


def hex_to_rgb(hex_color: str) -> tuple[int, int, int]:
    raw = hex_color.lstrip("#")
    return int(raw[0:2], 16), int(raw[2:4], 16), int(raw[4:6], 16)


def relative_luminance(hex_color: str) -> float:
    def linear(channel: int) -> float:
        v = channel / 255.0
        return v / 12.92 if v <= 0.04045 else ((v + 0.055) / 1.055) ** 2.4

    r, g, b = hex_to_rgb(hex_color)
    return 0.2126 * linear(r) + 0.7152 * linear(g) + 0.0722 * linear(b)


def contrast_ratio(fg_hex: str, bg_hex: str) -> float:
    l1 = relative_luminance(fg_hex)
    l2 = relative_luminance(bg_hex)
    hi, lo = max(l1, l2), min(l1, l2)
    return round((hi + 0.05) / (lo + 0.05), 2)


# ---------------------------------------------------------------------------
# SVG generators (exact geometry from tools/build_icon.py)
# ---------------------------------------------------------------------------


def _svg_header(view_box: str, width: int, height: int, title: str, desc: str) -> str:
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        "<!-- Generated by tools/build_brand_kit.py from tools/build_icon.py — do not hand-edit. -->\n"
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{view_box}" width="{width}" height="{height}" role="img" aria-label="{title}">\n'
        f"  <title>{title}</title>\n"
        f"  <desc>{desc}</desc>\n"
    )


def _knockout_mask_defs(mask_id: str) -> str:
    stem = build_icon.validate(build_icon.stem_path(), "stem")
    head = build_icon.validate(
        build_icon.circle_path(build_icon.NOTE_HEAD_X, build_icon.NOTE_HEAD_Y, build_icon.NOTE_HEAD_R),
        "note_head",
    )
    flag = build_icon.validate(build_icon.flag_path(), "flag")
    wave_lines = []
    for (start, control, end), width in build_icon.WAVES:
        q = build_icon.validate(build_icon.quad_path(start, control, end), "wave")
        wave_lines.append(
            f'      <path d="{q}" fill="none" stroke="#000000" stroke-width="{width}" '
            'stroke-linecap="round" stroke-linejoin="round" />'
        )
    waves_xml = "\n".join(wave_lines)
    return (
        "  <defs>\n"
        f'    <mask id="{mask_id}" maskUnits="userSpaceOnUse" x="0" y="0" width="108" height="108">\n'
        '      <rect x="0" y="0" width="108" height="108" fill="#FFFFFF" />\n'
        f'      <path d="{stem}" fill="#000000" />\n'
        f'      <path d="{head}" fill="#000000" />\n'
        f'      <path d="{flag}" fill="#000000" />\n'
        f"{waves_xml}\n"
        "    </mask>\n"
        "  </defs>\n"
    )


def _primary_mark_elements(mask_id: str, indent: str = "  ") -> str:
    pin = build_icon.validate(build_icon.pin_path(), "pin")
    coral_dot = build_icon.validate(
        build_icon.circle_path(build_icon.NOTE_HEAD_X, build_icon.NOTE_HEAD_Y, build_icon.CORAL_R),
        "coral_dot",
    )
    return (
        f'{indent}<path d="{pin}" fill="{build_icon.LIME}" mask="url(#{mask_id})" />\n'
        f'{indent}<path d="{coral_dot}" fill="{build_icon.CORAL}" />\n'
    )


def svg_app_icon() -> str:
    """Rounded-square app icon (108x108 adaptive viewport, rendered at 512x512)."""
    tile = build_icon.validate(build_icon.tile_path(), "tile")
    out = _svg_header(
        "0 0 108 108",
        512,
        512,
        "Soundtrail App Icon",
        "Chartreuse location pin with knocked-out eighth note, coral center dot, and sound ripples on a nocturnal ink rounded tile.",
    )
    out += _knockout_mask_defs("st-icon-knockout")
    out += f'  <path d="{tile}" fill="{build_icon.BACKGROUND}" />\n'
    out += _primary_mark_elements("st-icon-knockout")
    out += "</svg>\n"
    return out


def svg_app_icon_circle() -> str:
    """Circular adaptive launcher mask variant (108x108 viewport, rendered at 512x512)."""
    out = _svg_header(
        "0 0 108 108",
        512,
        512,
        "Soundtrail Circular Launcher Icon",
        "Circular launcher mask variant of the Soundtrail adaptive icon.",
    )
    out += _knockout_mask_defs("st-circle-knockout")
    out += f'  <circle cx="54" cy="54" r="54" fill="{build_icon.BACKGROUND}" />\n'
    out += _primary_mark_elements("st-circle-knockout")
    out += "</svg>\n"
    return out


def svg_mark_primary() -> str:
    """Standalone primary pin mark on a transparent background (72x72 tight square around centre)."""
    out = _svg_header(
        "18 18 72 72",
        512,
        512,
        "Soundtrail Primary Mark",
        "Standalone Soundtrail pin mark with true transparent note and ripple knockouts for dark surfaces.",
    )
    out += _knockout_mask_defs("st-mark-knockout")
    out += _primary_mark_elements("st-mark-knockout")
    out += "</svg>\n"
    return out


def svg_mark_monochrome(fill_hex: str, variant_label: str) -> str:
    """Single-colour silhouette using tools/build_icon.py's heavier monochrome_mark()."""
    combined = " ".join((build_icon.pin_path(),) + build_icon.bold_note())
    build_icon.validate(combined, "monochrome")
    out = _svg_header(
        "18 18 72 72",
        512,
        512,
        f"Soundtrail Monochrome Mark ({variant_label})",
        f"Single-colour Soundtrail silhouette ({fill_hex}) with bold negative-space musical note.",
    )
    out += f'  <path d="{combined}" fill="{fill_hex}" fill-rule="evenodd" clip-rule="evenodd" />\n'
    out += "</svg>\n"
    return out


def svg_wordmark_dark() -> str:
    """Horizontal lockup for dark backgrounds: standalone mark + lowercase bold 'soundtrail'."""
    out = _svg_header(
        "0 0 348 88",
        696,
        176,
        "Soundtrail Wordmark (Dark Surface)",
        "Horizontal Soundtrail brand lockup for dark backgrounds.",
    )
    out += _knockout_mask_defs("st-wordmark-dark-knockout")
    out += '  <g transform="translate(-6, -4) scale(0.9)">\n'
    out += _primary_mark_elements("st-wordmark-dark-knockout", indent="    ")
    out += "  </g>\n"
    out += (
        f'  <text x="82" y="59" fill="#F7F7F4" font-family="{SYSTEM_SANS}" '
        'font-size="46" font-weight="700" letter-spacing="-1.5">soundtrail</text>\n'
    )
    out += "</svg>\n"
    return out


def svg_wordmark_light() -> str:
    """Horizontal lockup for light backgrounds: rounded dark app tile + ink 'soundtrail'."""
    tile = build_icon.validate(build_icon.tile_path(), "tile")
    out = _svg_header(
        "0 0 384 88",
        768,
        176,
        "Soundtrail Wordmark (Light Surface)",
        "Horizontal Soundtrail brand lockup for light surfaces, keeping the chartreuse mark inside its high-contrast dark tile.",
    )
    out += _knockout_mask_defs("st-wordmark-light-knockout")
    out += '  <g transform="translate(8, 8) scale(0.666667)">\n'
    out += f'    <path d="{tile}" fill="{build_icon.BACKGROUND}" />\n'
    out += _primary_mark_elements("st-wordmark-light-knockout", indent="    ")
    out += "  </g>\n"
    out += (
        f'  <text x="98" y="58" fill="#101114" font-family="{SYSTEM_SANS}" '
        'font-size="46" font-weight="700" letter-spacing="-1.5">soundtrail</text>\n'
    )
    out += "</svg>\n"
    return out


def svg_banner() -> str:
    """1024x500 feature and repository banner modeled on HomeHero in SoundtrailApp.kt."""
    tile = build_icon.validate(build_icon.tile_path(), "tile")
    out = _svg_header(
        "0 0 1024 500",
        1024,
        500,
        "Soundtrail — Music for the places you love",
        "Feature banner showing Soundtrail's nocturnal moss-slate hero gradient, radar sound rings, trail path, and brand lockup.",
    )
    out += (
        "  <defs>\n"
        '    <linearGradient id="st-hero-bg" x1="0%" y1="0%" x2="100%" y2="100%">\n'
        '      <stop offset="0%" stop-color="#344238" />\n'
        '      <stop offset="52%" stop-color="#242D29" />\n'
        '      <stop offset="100%" stop-color="#20252C" />\n'
        "    </linearGradient>\n"
        '    <mask id="st-banner-knockout" maskUnits="userSpaceOnUse" x="0" y="0" width="108" height="108">\n'
        '      <rect x="0" y="0" width="108" height="108" fill="#FFFFFF" />\n'
        f'      <path d="{build_icon.stem_path()}" fill="#000000" />\n'
        f'      <path d="{build_icon.circle_path(build_icon.NOTE_HEAD_X, build_icon.NOTE_HEAD_Y, build_icon.NOTE_HEAD_R)}" fill="#000000" />\n'
        f'      <path d="{build_icon.flag_path()}" fill="#000000" />\n'
        f'      <path d="{build_icon.quad_path(*build_icon.WAVES[0][0])}" fill="none" stroke="#000000" stroke-width="4.0" stroke-linecap="round" stroke-linejoin="round" />\n'
        f'      <path d="{build_icon.quad_path(*build_icon.WAVES[1][0])}" fill="none" stroke="#000000" stroke-width="3.4" stroke-linecap="round" stroke-linejoin="round" />\n'
        "    </mask>\n"
        "  </defs>\n"
    )
    out += '  <rect width="1024" height="500" rx="28" fill="url(#st-hero-bg)" />\n'
    out += '  <rect x="1" y="1" width="1022" height="498" rx="27" fill="none" stroke="#4A505A" stroke-opacity="0.45" stroke-width="2" />\n'

    # Concentric radar / sound rings matching HomeHero
    for radius in (110, 195, 285, 375):
        out += (
            f'  <circle cx="818" cy="236" r="{radius}" fill="none" '
            'stroke="#D9F67A" stroke-opacity="0.16" stroke-width="1.5" />\n'
        )

    # Dashed Sound Trail path connecting soundspots across the right-hand canvas
    out += (
        '  <path d="M642,386 C690,310 726,332 768,266 C804,210 854,178 914,132" '
        'fill="none" stroke="#D9F67A" stroke-opacity="0.48" stroke-width="3" '
        'stroke-dasharray="7 8" stroke-linecap="round" />\n'
    )
    out += '  <circle cx="642" cy="386" r="7" fill="#FFB69A" fill-opacity="0.88" />\n'
    out += '  <circle cx="642" cy="386" r="14" fill="none" stroke="#FFB69A" stroke-opacity="0.30" stroke-width="2" />\n'
    out += '  <circle cx="754" cy="118" r="6" fill="#CFC0FC" fill-opacity="0.80" />\n'
    out += '  <circle cx="914" cy="132" r="8" fill="#D9F67A" fill-opacity="0.90" />\n'
    out += '  <circle cx="944" cy="378" r="5" fill="#D9F67A" fill-opacity="0.65" />\n'

    # Featured central app icon badge over the radar origin
    out += '  <g transform="translate(740, 158) scale(1.444444)">\n'
    out += f'    <path d="{tile}" fill="{build_icon.BACKGROUND}" stroke="#4A505A" stroke-opacity="0.55" stroke-width="1.2" />\n'
    out += _primary_mark_elements("st-banner-knockout", indent="    ")
    out += "  </g>\n"

    # Left column brand header, eyebrow, display headline, and feature pills
    out += '  <g transform="translate(64, 54)">\n'
    out += '    <g transform="scale(0.407407)">\n'
    out += f'      <path d="{tile}" fill="{build_icon.BACKGROUND}" />\n'
    out += _primary_mark_elements("st-banner-knockout", indent="      ")
    out += "    </g>\n"
    out += (
        f'    <text x="56" y="31" fill="#F7F7F4" font-family="{SYSTEM_SANS}" '
        'font-size="28" font-weight="700" letter-spacing="-0.9">soundtrail</text>\n'
    )
    out += (
        f'    <text x="0" y="96" fill="#D9F67A" font-family="{SYSTEM_SANS}" '
        'font-size="14" font-weight="600" letter-spacing="2.4">MUSIC, TIED TO PLACE</text>\n'
    )
    out += (
        f'    <text x="0" y="164" fill="#F7F7F4" font-family="{SYSTEM_SANS}" '
        'font-size="64" font-weight="700" letter-spacing="-2.3">Every place</text>\n'
    )
    out += (
        f'    <text x="0" y="230" fill="#F7F7F4" font-family="{SYSTEM_SANS}" '
        'font-size="64" font-weight="700" letter-spacing="-2.3">has a song.</text>\n'
    )
    out += (
        f'    <text x="0" y="274" fill="#D2DCCE" font-family="{SYSTEM_SANS}" '
        'font-size="19" font-weight="400">Pin songs to places, walk your trails, and build</text>\n'
    )
    out += (
        f'    <text x="0" y="302" fill="#D2DCCE" font-family="{SYSTEM_SANS}" '
        'font-size="19" font-weight="400">private mood mixes — zero trackers, 100% free software.</text>\n'
    )

    pills = [
        (0, 152, "YouTube Music", "#FF8888", "#2B1E22"),
        (164, 112, "Jellyfin", "#D8A1F2", "#282033"),
        (288, 158, "On-Device Mood", "#D9F67A", "#26301F"),
        (458, 138, "F-Droid · MIT", "#CFC0FC", "#252436"),
    ]
    for x, w, label, fg, bg in pills:
        cx = x + w / 2
        out += (
            f'    <rect x="{x}" y="344" width="{w}" height="38" rx="19" fill="{bg}" '
            f'stroke="{fg}" stroke-opacity="0.55" stroke-width="1.2" />\n'
            f'    <text x="{cx:g}" y="368" text-anchor="middle" fill="{fg}" '
            f'font-family="{SYSTEM_SANS}" font-size="14" font-weight="600">{label}</text>\n'
        )
    out += "  </g>\n"
    out += "</svg>\n"
    return out


def build_tokens(root: pathlib.Path) -> dict[str, object]:
    """Build the machine-readable design token manifest from Theme.kt, PinMapView.kt, and build_icon.py."""
    palette = parse_kotlin_colors((root / THEME_REL).read_text(encoding="utf-8"))
    map_palette = parse_kotlin_colors((root / MAP_REL).read_text(encoding="utf-8"))

    missing_palette = set(PALETTE_META) - set(palette)
    if missing_palette:
        raise SystemExit(f"Theme.kt is missing expected Palette entries: {sorted(missing_palette)}")
    missing_map = set(MAP_META) - set(map_palette)
    if missing_map:
        raise SystemExit(f"PinMapView.kt is missing expected MapPalette entries: {sorted(missing_map)}")

    surfaces = ("background", "surface", "elevated")
    foregrounds = (
        "text",
        "secondary",
        "muted",
        "primary",
        "coral",
        "lilac",
        "ember",
        "jellyfin",
        "youTubeMusic",
    )

    color_tokens: dict[str, object] = {}
    for key, (display_name, usage) in PALETTE_META.items():
        hex_val = palette[key]
        r, g, b = hex_to_rgb(hex_val)
        entry: dict[str, object] = {
            "$type": "color",
            "$value": hex_val,
            "name": display_name,
            "rgb": [r, g, b],
            "description": usage,
        }
        if key in foregrounds:
            entry["contrast"] = {
                f"on_{bg}": contrast_ratio(hex_val, palette[bg]) for bg in surfaces
            }
        color_tokens[key] = entry

    color_tokens["iconCoralDot"] = {
        "$type": "color",
        "$value": build_icon.CORAL,
        "name": "Icon Jewel Coral",
        "rgb": list(hex_to_rgb(build_icon.CORAL)),
        "description": "High-chroma center dot inside the launcher icon's knocked-out note head",
    }
    color_tokens["errorContainer"] = {
        "$type": "color",
        "$value": "#4A2520",
        "name": "Deep Rust Container",
        "rgb": [74, 37, 32],
        "description": "Material 3 errorContainer backdrop paired with coral (#FFB69A) text",
    }
    color_tokens["heroBody"] = {
        "$type": "color",
        "$value": "#D2DCCE",
        "name": "Sage Mist",
        "rgb": [210, 220, 206],
        "description": "Supporting body copy over the HomeHero moss-slate gradient",
    }

    map_tokens: dict[str, object] = {}
    for key, usage in MAP_META.items():
        hex_val = map_palette[key]
        map_tokens[key] = {
            "$type": "color",
            "$value": hex_val,
            "rgb": list(hex_to_rgb(hex_val)),
            "description": usage,
        }

    return {
        "brand": {
            "name": "Soundtrail",
            "wordmark": "soundtrail",
            "applicationId": "mob5824.soundtrail.app",
            "license": "MIT",
            "tagline": "Music for the places you love.",
            "heroEyebrow": "MUSIC, TIED TO PLACE",
            "heroHeadline": "Every place has a song.",
            "storeSummary": "Pin songs to places on a map, and get mixes from your own library.",
        },
        "logo": {
            "canvasDp": build_icon.SIZE,
            "safeZoneDiameterDp": 66.0,
            "pinHead": {
                "cx": build_icon.CX,
                "cy": build_icon.HEAD_CY,
                "r": build_icon.HEAD_R,
            },
            "pinTip": {"x": build_icon.CX, "y": build_icon.TIP_Y},
            "tangents": {
                "left": [round(build_icon.P_LEFT[0], 2), round(build_icon.P_LEFT[1], 2)],
                "right": [round(build_icon.P_RIGHT[0], 2), round(build_icon.P_RIGHT[1], 2)],
            },
            "note": {
                "headCx": build_icon.NOTE_HEAD_X,
                "headCy": build_icon.NOTE_HEAD_Y,
                "headRadius": build_icon.NOTE_HEAD_R,
                "coralDotRadius": build_icon.CORAL_R,
                "stemX": build_icon.STEM_X,
                "stemWidth": build_icon.STEM_W,
                "stemTop": build_icon.STEM_TOP,
            },
            "tileCornerRadiusDp": 24.0,
            "minimumSizes": {
                "fullColorMarkPx": 40,
                "inAppHeaderDp": 34,
                "monochromeNotificationDp": 24,
                "faviconPx": 16,
            },
        },
        "color": {
            "ui": color_tokens,
            "map": map_tokens,
            "gradients": {
                "homeHero": {
                    "stops": ["#344238", "#242D29", "#20252C"],
                    "angleDeg": 135,
                    "description": "Nocturnal moss-to-slate linear gradient on HomeHero and brand banner",
                },
                "jellyfinArtwork": {
                    "stops": ["#2E2440", "#7A4E9B"],
                    "description": "Fallback artwork tile gradient for Jellyfin tracks",
                },
                "youTubeMusicArtwork": {
                    "stops": ["#3A1A1A", "#CC3333"],
                    "description": "Fallback artwork tile gradient for YouTube Music tracks",
                },
                "localAudioArtwork": {
                    "stops": ["#2A263D", "#6B5B95"],
                    "description": "Fallback artwork tile gradient for user-attached local audio files",
                },
            },
        },
        "typography": {
            "fontFamily": {
                "android": "FontFamily.SansSerif (system Roboto / Noto Sans, zero network font requests)",
                "web": SYSTEM_SANS,
                "mono": SYSTEM_MONO,
            },
            "scale": {
                "displayLarge": {"sizeSp": 46, "lineHeightSp": 49, "weight": 700, "letterSpacingSp": -1.7},
                "headlineLarge": {"sizeSp": 34, "lineHeightSp": 39, "weight": 700, "letterSpacingSp": -1.0},
                "headlineMedium": {"sizeSp": 27, "lineHeightSp": 32, "weight": 700, "letterSpacingSp": -0.7},
                "headlineSmall": {"sizeSp": 23, "lineHeightSp": 29, "weight": 700, "letterSpacingSp": -0.4},
                "wordmark": {"sizeSp": 21, "lineHeightSp": 26, "weight": 700, "letterSpacingSp": -0.7, "transform": "lowercase"},
                "titleLarge": {"sizeSp": 21, "lineHeightSp": 26, "weight": 600, "letterSpacingSp": 0.0},
                "titleMedium": {"sizeSp": 16, "lineHeightSp": 22, "weight": 600, "letterSpacingSp": 0.0},
                "titleSmall": {"sizeSp": 14, "lineHeightSp": 20, "weight": 600, "letterSpacingSp": 0.0},
                "bodyLarge": {"sizeSp": 16, "lineHeightSp": 24, "weight": 400, "letterSpacingSp": 0.0},
                "bodyMedium": {"sizeSp": 14, "lineHeightSp": 20, "weight": 400, "letterSpacingSp": 0.0},
                "bodySmall": {"sizeSp": 12.5, "lineHeightSp": 18, "weight": 400, "letterSpacingSp": 0.0},
                "eyebrow": {"sizeSp": 12.5, "lineHeightSp": 17, "weight": 600, "letterSpacingSp": 1.7, "transform": "uppercase"},
                "labelMedium": {"sizeSp": 12.5, "lineHeightSp": 17, "weight": 600, "letterSpacingSp": 0.0},
                "labelSmall": {"sizeSp": 11.5, "lineHeightSp": 16, "weight": 500, "letterSpacingSp": 0.0},
            },
        },
        "shape": {
            "heroRadiusDp": 24,
            "surfaceCardRadiusDp": 18,
            "trackRowRadiusDp": 16,
            "navItemRadiusDp": 16,
            "primaryButtonRadiusDp": 15,
            "artworkRadiusDp": 15,
            "dialogOptionRadiusDp": 12,
            "nowPlayingArtworkRadiusDp": 10,
            "pillRadiusPercent": 50,
            "primaryButtonHeightDp": 50,
            "cardPaddingDp": 16,
            "screenHorizontalPaddingDp": 20,
        },
    }


def expected_outputs(root: pathlib.Path) -> dict[pathlib.Path, str]:
    tokens_json = json.dumps(build_tokens(root), indent=2, ensure_ascii=False) + "\n"
    return {
        pathlib.Path("brand/tokens.json"): tokens_json,
        pathlib.Path("brand/assets/soundtrail-app-icon.svg"): svg_app_icon(),
        pathlib.Path("brand/assets/soundtrail-app-icon-circle.svg"): svg_app_icon_circle(),
        pathlib.Path("brand/assets/soundtrail-mark-primary.svg"): svg_mark_primary(),
        pathlib.Path("brand/assets/soundtrail-mark-monochrome-light.svg"): svg_mark_monochrome(
            "#F7F7F4", "Light on Dark"
        ),
        pathlib.Path("brand/assets/soundtrail-mark-monochrome-dark.svg"): svg_mark_monochrome(
            "#101114", "Dark on Light"
        ),
        pathlib.Path("brand/assets/soundtrail-wordmark-dark.svg"): svg_wordmark_dark(),
        pathlib.Path("brand/assets/soundtrail-wordmark-light.svg"): svg_wordmark_light(),
        pathlib.Path("brand/assets/soundtrail-banner.svg"): svg_banner(),
    }


def write_brand_kit(root: pathlib.Path) -> None:
    outputs = expected_outputs(root)
    for rel_path, content in outputs.items():
        full = root / rel_path
        full.parent.mkdir(parents=True, exist_ok=True)
        full.write_text(content, encoding="utf-8")


def check(root: pathlib.Path, verbose: bool = True) -> int:
    outputs = expected_outputs(root)
    problems: list[str] = []
    for rel_path, expected in outputs.items():
        full = root / rel_path
        if not full.is_file():
            problems.append(f"{rel_path.as_posix()} is missing — run: python3 tools/build_brand_kit.py")
            continue
        actual = full.read_text(encoding="utf-8")
        if actual != expected:
            problems.append(f"{rel_path.as_posix()} is out of date — run: python3 tools/build_brand_kit.py")

    if problems:
        for problem in problems:
            print(f"error: {problem}", file=sys.stderr)
        return 1
    if verbose:
        print(f"brand kit assets ({len(outputs)} files) match tools/build_icon.py and ui/Theme.kt")
    return 0


def main(argv: list[str] | None = None) -> int:
    args = sys.argv[1:] if argv is None else argv
    root = pathlib.Path(__file__).resolve().parents[1]
    if "--check" in args:
        return check(root)
    write_brand_kit(root)
    print("wrote brand/tokens.json and 8 SVG brand assets in brand/assets/")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
