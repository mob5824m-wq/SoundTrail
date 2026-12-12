import json
import pathlib
import sys
import unittest
import xml.etree.ElementTree as ET

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))

import build_brand_kit  # noqa: E402


ROOT = pathlib.Path(__file__).resolve().parents[1]


class BuildBrandKitTests(unittest.TestCase):

    def test_committed_brand_assets_match_generator(self) -> None:
        self.assertEqual(
            build_brand_kit.check(ROOT, verbose=False),
            0,
            "brand/ assets drifted from tools/build_icon.py or ui/Theme.kt; run python3 tools/build_brand_kit.py",
        )

    def test_offline_brand_sheet_and_guidelines_have_no_external_cdns(self) -> None:
        html = (ROOT / "brand/brand-kit.html").read_text(encoding="utf-8")
        self.assertNotIn("https://", html.lower(), "brand/brand-kit.html must stay 100% offline")
        self.assertNotIn("http://", html.lower(), "brand/brand-kit.html must stay 100% offline")
        readme = (ROOT / "brand/README.md").read_text(encoding="utf-8")
        self.assertIn("soundtrail-banner.svg", readme)
        self.assertIn("tokens.json", readme)

    def test_every_generated_svg_is_valid_xml_without_external_urls(self) -> None:
        outputs = build_brand_kit.expected_outputs(ROOT)
        svg_items = {k: v for k, v in outputs.items() if k.suffix == ".svg"}
        self.assertEqual(len(svg_items), 8)
        for rel_path, content in svg_items.items():
            root_el = ET.fromstring(content)
            self.assertTrue(root_el.tag.endswith("svg"), f"{rel_path} root is not <svg>")
            # No external fonts, stylesheets, images, or scripts may be referenced.
            lowered = content.lower()
            self.assertNotIn("https://", lowered, f"{rel_path} references an external https URL")
            self.assertNotIn("<script", lowered, f"{rel_path} embeds a <script> tag")
            self.assertNotIn("@import", lowered, f"{rel_path} imports external CSS")

    def test_tokens_json_meets_wcag_aa_across_all_surfaces(self) -> None:
        tokens = json.loads(build_brand_kit.expected_outputs(ROOT)[pathlib.Path("brand/tokens.json")])
        ui_colors = tokens["color"]["ui"]
        for name, entry in ui_colors.items():
            contrasts = entry.get("contrast")
            if not contrasts:
                continue
            for surface_key, ratio in contrasts.items():
                self.assertGreaterEqual(
                    ratio,
                    4.5,
                    f"{name} {surface_key} contrast {ratio}:1 fell below WCAG AA (4.5:1)",
                )


if __name__ == "__main__":
    unittest.main()
