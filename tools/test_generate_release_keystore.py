#!/usr/bin/env python3
"""Tests for tools/generate_release_keystore.py."""

from __future__ import annotations

import base64
import json
import shutil
import sys
import tempfile
import unittest
from pathlib import Path

TOOLS_DIR = Path(__file__).resolve().parent
sys.path.insert(0, str(TOOLS_DIR))

import generate_release_keystore  # noqa: E402


class GenerateReleaseKeystoreTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.tmp_path = Path(self.tmp.name)

    def tearDown(self):
        self.tmp.cleanup()

    @unittest.skipUnless(shutil.which("keytool"), "keytool is required")
    def test_creates_4096_bit_pkcs12_keystore_and_refuses_overwrite(self):
        ks_path = self.tmp_path / "release.p12"
        info = generate_release_keystore.create_release_keystore(
            output_path=ks_path,
            password="VeryStrongKeystorePassword99",
            alias="soundtrail-release",
        )
        self.assertTrue(ks_path.is_file())
        self.assertEqual(ks_path.stat().st_mode & 0o777, 0o600)
        self.assertEqual(len(info["cert_sha256_hex"]), 64)
        self.assertEqual(
            base64.b64decode(info["keystore_base64"]),
            ks_path.read_bytes(),
        )

        # Refuses to overwrite an existing signing key
        with self.assertRaises(FileExistsError):
            generate_release_keystore.create_release_keystore(
                output_path=ks_path,
                password="VeryStrongKeystorePassword99",
                alias="soundtrail-release",
            )

    def test_refuses_writing_keystore_inside_git_repository(self):
        inside_repo = TOOLS_DIR.parent / "keystore" / "should-never-exist.p12"
        rc = generate_release_keystore.main(
            ["--out", str(inside_repo), "--password", "VeryStrongKeystorePassword99"]
        )
        self.assertEqual(rc, 2)
        self.assertFalse(inside_repo.exists())

    def test_assetlinks_json_embeds_package_and_fingerprint(self):
        fp = "AA:" * 31 + "BB"
        parsed = json.loads(generate_release_keystore.assetlinks_json(fp))
        self.assertEqual(parsed[0]["target"]["package_name"], "mob5824.soundtrail.app")
        self.assertEqual(parsed[0]["target"]["sha256_cert_fingerprints"], [fp])


if __name__ == "__main__":
    unittest.main()
