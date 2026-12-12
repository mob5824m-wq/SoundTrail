#!/usr/bin/env python3
"""Tests for .github/scripts/sign_release.py."""

from __future__ import annotations

import base64
import json
import os
import shutil
import sys
import tempfile
import unittest
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(Path(__file__).resolve().parent))
sys.path.insert(0, str(REPO_ROOT / "tools"))

import generate_release_keystore  # noqa: E402
import sign_release  # noqa: E402


class SignReleaseTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.tmp_path = Path(self.tmp.name)

    def tearDown(self):
        self.tmp.cleanup()

    def test_committed_debug_keystore_is_refused_for_production_signing(self):
        debug_ks = REPO_ROOT / "keystore" / "soundtrail-debug.p12"
        self.assertTrue(debug_ks.is_file())
        with self.assertRaises(sign_release.ReleaseSigningError) as ctx:
            sign_release.inspect_keystore_certificate(
                debug_ks, "android", "androiddebugkey"
            )
        self.assertIn("Android Debug", str(ctx.exception))

    @unittest.skipUnless(shutil.which("keytool"), "keytool is required")
    def test_generated_production_keystore_passes_certificate_inspection(self):
        ks_path = self.tmp_path / "prod-release.p12"
        info = generate_release_keystore.create_release_keystore(
            output_path=ks_path,
            password="StrongReleasePassword1234",
            alias="soundtrail-prod",
        )
        cert_sha = sign_release.inspect_keystore_certificate(
            ks_path, "StrongReleasePassword1234", "soundtrail-prod"
        )
        self.assertEqual(cert_sha, info["cert_sha256_hex"])
        self.assertNotEqual(cert_sha, sign_release.SHARED_DEBUG_CERT_SHA256)

    def test_decode_keystore_validates_base64_and_sets_0600_permissions(self):
        payload = os.urandom(128)
        b64 = base64.b64encode(payload).decode("ascii")
        dest = self.tmp_path / "decoded.p12"
        sign_release.decode_keystore(b64, dest)
        self.assertEqual(dest.read_bytes(), payload)
        self.assertEqual(dest.stat().st_mode & 0o777, 0o600)

        with self.assertRaises(sign_release.ReleaseSigningError):
            sign_release.decode_keystore("not-valid-base64!!!", self.tmp_path / "bad.p12")

    def test_build_manifest_and_write_verification_files(self):
        fake_apk = self.tmp_path / "soundtrail-1.3.0.apk"
        fake_apk.write_bytes(b"fake-signed-apk-content")
        cert = "a1" * 32
        manifest = sign_release.build_manifest(
            version_name="1.3.0",
            version_code=26,
            apk_path=fake_apk,
            signer_cert_sha256=cert,
            channel="production",
            release_notes="Verified release.",
        )
        checksum_path, manifest_path = sign_release.write_verification_files(
            self.tmp_path, fake_apk, manifest
        )
        self.assertTrue(checksum_path.is_file())
        self.assertIn("soundtrail-1.3.0.apk", checksum_path.read_text(encoding="utf-8"))
        loaded = json.loads(manifest_path.read_text(encoding="utf-8"))
        self.assertEqual(loaded["applicationId"], "mob5824.soundtrail.app")
        self.assertEqual(loaded["versionCode"], 26)
        self.assertEqual(loaded["signerCertSha256"], cert)
        self.assertEqual(loaded["channel"], "production")

    def test_missing_secrets_fails_without_fallback_and_succeeds_with_debug_fallback(self):
        unsigned = self.tmp_path / "app-release-unsigned.apk"
        debug = self.tmp_path / "app-debug.apk"
        unsigned.write_bytes(b"unsigned")
        debug.write_bytes(b"debug-apk")
        out_dir = self.tmp_path / "out"

        old_env = os.environ.copy()
        try:
            for key in (
                "RELEASE_KEYSTORE_BASE64",
                "RELEASE_KEYSTORE_PASSWORD",
                "RELEASE_KEY_ALIAS",
                "RELEASE_KEY_PASSWORD",
                "GITHUB_OUTPUT",
            ):
                os.environ.pop(key, None)

            rc_strict = sign_release.main(
                [
                    "--unsigned-apk",
                    str(unsigned),
                    "--debug-apk",
                    str(debug),
                    "--out-dir",
                    str(out_dir),
                    "--version-name",
                    "1.3.0",
                    "--version-code",
                    "26",
                ]
            )
            self.assertEqual(rc_strict, 1)

            rc_fallback = sign_release.main(
                [
                    "--unsigned-apk",
                    str(unsigned),
                    "--debug-apk",
                    str(debug),
                    "--out-dir",
                    str(out_dir),
                    "--version-name",
                    "1.3.0",
                    "--version-code",
                    "26",
                    "--allow-debug-fallback",
                ]
            )
            self.assertEqual(rc_fallback, 0)
            manifest = json.loads(
                (out_dir / "soundtrail-release-manifest.json").read_text(encoding="utf-8")
            )
            self.assertEqual(manifest["channel"], "debug-fallback")
            self.assertEqual(
                manifest["signerCertSha256"], sign_release.SHARED_DEBUG_CERT_SHA256
            )
        finally:
            os.environ.clear()
            os.environ.update(old_env)


if __name__ == "__main__":
    unittest.main()
