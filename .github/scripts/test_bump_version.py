#!/usr/bin/env python3
"""Tests for .github/scripts/bump_version.py.

This script decides which version a release publishes and edits the file the release
workflow commits and tags, so its decision has to be right the first time: a wrong
versionCode ships an APK Android refuses to install over the previous one, and a version
that was already tagged cannot be released again at all.

Run with:  python3 -m unittest discover -s .github/scripts -p 'test_*.py' -v
"""

from __future__ import annotations

import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import bump_version  # noqa: E402

GRADLE = """\
android {{
    defaultConfig {{
        versionCode = 19
        versionName = "1.0.18"
    }}
}}
"""


class SelectVersionTest(unittest.TestCase):
    def test_untagged_configured_version_is_released_as_is(self):
        # The first release of a version never bumps: the tag does not exist yet.
        self.assertEqual(
            bump_version.select_version(19, "1.0.18", {"v1.0.17"}),
            (19, "1.0.18", False),
        )

    def test_tagged_version_moves_to_the_next_patch(self):
        self.assertEqual(
            bump_version.select_version(19, "1.0.18", {"v1.0.18"}),
            (20, "1.0.19", True),
        )

    def test_existing_patch_tags_are_skipped(self):
        # A patch can already be tagged when an earlier release was rolled back after
        # tagging; tags are never moved, so the next free patch is chosen.
        self.assertEqual(
            bump_version.select_version(19, "1.0.18", {"v1.0.18", "v1.0.19", "v1.0.20"}),
            (20, "1.0.21", True),
        )

    def test_requested_version_is_used_verbatim(self):
        # A manual release for a feature, not a fix: the minor version moves.
        self.assertEqual(
            bump_version.select_version(19, "1.0.18", {"v1.0.18"}, requested="1.1.0"),
            (20, "1.1.0", True),
        )

    def test_requested_version_equal_to_the_configured_one_needs_no_bump(self):
        self.assertEqual(
            bump_version.select_version(19, "2.0.0", {"v1.0.18"}, requested="2.0.0"),
            (19, "2.0.0", False),
        )

    def test_requested_version_that_is_already_tagged_is_refused(self):
        with self.assertRaises(ValueError) as caught:
            bump_version.select_version(19, "1.0.18", {"v1.0.18"}, requested="1.0.18")
        self.assertIn("never moved", str(caught.exception))

    def test_requested_version_never_lowers_version_code(self):
        # Android refuses an install whose versionCode is lower than the installed one,
        # so a manual release raises the code even when it only names a new version.
        _, _, bump_needed = bump_version.select_version(
            19, "1.0.18", {"v1.0.18"}, requested="1.0.5"
        )
        self.assertTrue(bump_needed)

    def test_update_release_bumps_minor_and_resets_patch(self):
        self.assertEqual(
            bump_version.select_version(19, "1.0.18", {"v1.0.18"}, release_type="update"),
            (20, "1.1.0", True),
        )
        # Even if the current configured version is untagged, asking for an update release
        # explicitly moves to the next minor version.
        self.assertEqual(
            bump_version.select_version(19, "1.0.18", set(), release_type="update"),
            (20, "1.1.0", True),
        )

    def test_update_release_skips_taken_minor_tags(self):
        self.assertEqual(
            bump_version.select_version(
                19, "1.0.18", {"v1.0.18", "v1.1.0", "v1.2.0"}, release_type="update"
            ),
            (20, "1.3.0", True),
        )

    def test_main_release_bumps_major_and_resets_minor_and_patch(self):
        self.assertEqual(
            bump_version.select_version(19, "1.4.18", {"v1.4.18"}, release_type="main"),
            (20, "2.0.0", True),
        )
        self.assertEqual(
            bump_version.select_version(19, "1.4.18", set(), release_type="main"),
            (20, "2.0.0", True),
        )

    def test_main_release_skips_taken_major_tags(self):
        self.assertEqual(
            bump_version.select_version(
                19, "1.4.18", {"v1.4.18", "v2.0.0", "v3.0.0"}, release_type="main"
            ),
            (20, "4.0.0", True),
        )

    def test_requested_version_overrides_release_type(self):
        self.assertEqual(
            bump_version.select_version(
                19, "1.0.18", {"v1.0.18"}, requested="1.5.2", release_type="main"
            ),
            (20, "1.5.2", True),
        )

    def test_unknown_release_type_is_refused(self):
        with self.assertRaises(ValueError):
            bump_version.select_version(19, "1.0.18", {"v1.0.18"}, release_type="nightly")


class MainTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        (self.root / "app").mkdir()
        self.gradle = self.root / "app" / "build.gradle.kts"
        self.gradle.write_text(GRADLE, encoding="utf-8")
        # The script reads the tags in the checkout to decide what is free.
        subprocess.run(["git", "init", "-q", str(self.root)], check=True)

    def tearDown(self):
        self.tmp.cleanup()

    def test_dry_run_writes_nothing(self):
        # --dry-run exists so a maintainer can see what a manual release would publish.
        # It must not leave the checkout dirty: the real run edits this same file.
        before = self.gradle.read_text(encoding="utf-8")
        original = sys.argv
        sys.argv = ["bump_version.py", str(self.root), "--version", "2.0.0", "--dry-run"]
        try:
            self.assertEqual(bump_version.main(), 0)
        finally:
            sys.argv = original
        self.assertEqual(self.gradle.read_text(encoding="utf-8"), before)

    def test_real_run_rewrites_the_version(self):
        original = sys.argv
        sys.argv = ["bump_version.py", str(self.root), "--version", "2.0.0"]
        try:
            self.assertEqual(bump_version.main(), 0)
        finally:
            sys.argv = original
        text = self.gradle.read_text(encoding="utf-8")
        self.assertIn("versionCode = 20", text)
        self.assertIn('versionName = "2.0.0"', text)

    def test_cli_update_and_main_release_types(self):
        original = sys.argv
        sys.argv = ["bump_version.py", str(self.root), "--type", "update"]
        try:
            self.assertEqual(bump_version.main(), 0)
        finally:
            sys.argv = original
        text = self.gradle.read_text(encoding="utf-8")
        self.assertIn("versionCode = 20", text)
        self.assertIn('versionName = "1.1.0"', text)

        sys.argv = ["bump_version.py", str(self.root), "--type", "main"]
        try:
            self.assertEqual(bump_version.main(), 0)
        finally:
            sys.argv = original
        text = self.gradle.read_text(encoding="utf-8")
        self.assertIn("versionCode = 21", text)
        self.assertIn('versionName = "2.0.0"', text)


if __name__ == "__main__":
    unittest.main()
