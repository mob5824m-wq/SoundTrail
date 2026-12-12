#!/usr/bin/env python3
"""Sign and cryptographically verify a Soundtrail release APK using repository secrets.

F-Droid builds `app-release-unsigned.apk` directly from the Git tag and signs with its
own key, so `app/build.gradle.kts` deliberately keeps `release` unsigned. For GitHub
Releases and the in-app self-updater, this script runs *after* `assembleRelease`:

1. Decodes `RELEASE_KEYSTORE_BASE64` into a 0600 temporary file (wiped on exit).
2. Verifies via `keytool` that the keystore is NOT the public `androiddebugkey` /
   `CN=Android Debug` certificate committed at `keystore/soundtrail-debug.p12`.
3. Page-aligns `app-release-unsigned.apk` with `zipalign -p -f 4`.
4. Signs the aligned APK with `apksigner` using APK Signature Scheme v1 + v2 + v3
   (Play Store / Play Protect standard).
5. Verifies the signed APK with `apksigner verify --verbose --print-certs` and extracts
   the X.509 signing certificate SHA-256 digest.
6. Emits `<apk>.sha256` and `soundtrail-release-manifest.json` so the in-app updater can
   verify monotonic `versionCode`, file size, SHA-256 digest, and X.509 signing
   certificate before handing anything to Android's `PackageInstaller`.

When repository secrets are not configured yet and `--allow-debug-fallback` is passed,
packages `app-debug.apk` with an explicit `"channel": "debug-fallback"` manifest and
emits a clear setup warning naming the four repository secrets.
"""

from __future__ import annotations

import argparse
import base64
import binascii
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

SHARED_DEBUG_CERT_SHA256 = (
    "b8b1bc42a817206d7125a3d745f735465558139841eb96bc694a75390fa6d4c8"
)
APPLICATION_ID = "mob5824.soundtrail.app"
MANIFEST_FILENAME = "soundtrail-release-manifest.json"
MIN_SDK = 26


class ReleaseSigningError(RuntimeError):
    """Raised when release signing or verification fails."""


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        while True:
            chunk = handle.read(65536)
            if not chunk:
                break
            digest.update(chunk)
    return digest.hexdigest()


def normalize_hex_sha256(text: str) -> str | None:
    cleaned = re.sub(r"[^0-9a-fA-F]", "", text).lower()
    return cleaned if len(cleaned) == 64 else None


def extract_sha256_from_keytool(output: str) -> str | None:
    for line in output.splitlines():
        if "sha256:" in line.lower() or "fingerprint (sha-256)" in line.lower():
            part = line.split(":", 1)[1] if ":" in line else line
            # Strip prefix label if "SHA256: AA:BB:..."
            match = re.search(r"(?:[0-9A-Fa-f]{2}:){31}[0-9A-Fa-f]{2}", part)
            if match:
                return normalize_hex_sha256(match.group(0))
    match = re.search(r"(?:[0-9A-Fa-f]{2}:){31}[0-9A-Fa-f]{2}", output)
    return normalize_hex_sha256(match.group(0)) if match else None


def extract_sha256_from_apksigner(output: str) -> str | None:
    for line in output.splitlines():
        if "certificate sha-256 digest" in line.lower():
            match = re.search(r"[0-9a-fA-F]{64}", line.replace(":", ""))
            if match:
                return match.group(0).lower()
    return None


def find_build_tool(tool_name: str, android_home: str | None = None) -> str:
    sdk = android_home or os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if sdk:
        bt_root = Path(sdk) / "build-tools"
        if bt_root.is_dir():
            versions = sorted(bt_root.iterdir(), key=lambda p: p.name)
            for folder in reversed(versions):
                candidate = folder / tool_name
                if candidate.is_file() and os.access(candidate, os.X_OK):
                    return str(candidate)
    which = shutil.which(tool_name)
    if which:
        return which
    raise ReleaseSigningError(
        f"Could not find Android build tool '{tool_name}' in ANDROID_HOME or PATH."
    )


def decode_keystore(b64_value: str, dest: Path) -> None:
    cleaned = "".join(b64_value.split())
    if not cleaned:
        raise ReleaseSigningError("RELEASE_KEYSTORE_BASE64 is empty.")
    try:
        raw = base64.b64decode(cleaned, validate=True)
    except binascii.Error as exc:
        raise ReleaseSigningError(
            f"RELEASE_KEYSTORE_BASE64 is not valid base64 ({exc})."
        ) from exc
    if len(raw) < 64:
        raise ReleaseSigningError(
            "Decoded RELEASE_KEYSTORE_BASE64 is too small to be a valid keystore."
        )
    dest.write_bytes(raw)
    os.chmod(dest, 0o600)


def inspect_keystore_certificate(
    keystore_path: Path,
    store_password: str,
    key_alias: str,
    keytool_bin: str = "keytool",
) -> str:
    """Inspect the keystore entry and refuse debug certificates for production releases."""
    env = os.environ.copy()
    env["ST_STORE_PASS"] = store_password
    proc = subprocess.run(
        [
            keytool_bin,
            "-list",
            "-v",
            "-keystore",
            str(keystore_path),
            "-storepass:env",
            "ST_STORE_PASS",
            "-alias",
            key_alias,
        ],
        env=env,
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        raise ReleaseSigningError(
            f"keytool could not read alias '{key_alias}' from the release keystore. "
            "Check RELEASE_KEYSTORE_PASSWORD and RELEASE_KEY_ALIAS."
        )
    cert_sha = extract_sha256_from_keytool(proc.stdout)
    if not cert_sha:
        raise ReleaseSigningError(
            "Could not extract a SHA-256 certificate fingerprint from the release keystore."
        )
    lower_out = proc.stdout.lower()
    if (
        cert_sha == SHARED_DEBUG_CERT_SHA256
        or "cn=android debug" in lower_out
        or key_alias.strip().lower() == "androiddebugkey"
    ):
        raise ReleaseSigningError(
            "Refusing to sign a production release with an Android Debug certificate "
            "(keystore/soundtrail-debug.p12 or CN=Android Debug). Generate a private "
            "production keystore with `python3 tools/generate_release_keystore.py`."
        )
    return cert_sha


def build_manifest(
    *,
    version_name: str,
    version_code: int,
    apk_path: Path,
    signer_cert_sha256: str,
    channel: str,
    release_notes: str = "",
) -> dict[str, object]:
    colon_fp = ":".join(
        signer_cert_sha256.upper()[i : i + 2] for i in range(0, 64, 2)
    )
    return {
        "schema": 1,
        "applicationId": APPLICATION_ID,
        "versionName": version_name,
        "versionCode": version_code,
        "tag": f"v{version_name}",
        "minSdk": MIN_SDK,
        "channel": channel,
        "apkAssetName": apk_path.name,
        "apkSizeBytes": apk_path.stat().st_size,
        "apkSha256": sha256_file(apk_path),
        "signerCertSha256": signer_cert_sha256.lower(),
        "assetLinksRelation": ["delegate_permission/common.handle_all_urls"],
        "assetLinksSha256Fingerprint": colon_fp,
        "releaseNotes": release_notes.strip(),
    }


def write_verification_files(
    out_dir: Path,
    apk_path: Path,
    manifest: dict[str, object],
) -> tuple[Path, Path]:
    out_dir.mkdir(parents=True, exist_ok=True)
    checksum_path = out_dir / f"{apk_path.name}.sha256"
    checksum_path.write_text(
        f"{manifest['apkSha256']}  {apk_path.name}\n",
        encoding="utf-8",
    )
    manifest_path = out_dir / MANIFEST_FILENAME
    manifest_path.write_text(
        json.dumps(manifest, indent=2, sort_keys=False) + "\n",
        encoding="utf-8",
    )
    return checksum_path, manifest_path


def sign_and_verify_release(
    *,
    unsigned_apk: Path,
    output_apk: Path,
    keystore_b64: str,
    keystore_password: str,
    key_alias: str,
    key_password: str | None,
    version_name: str,
    version_code: int,
    release_notes: str = "",
    android_home: str | None = None,
) -> tuple[dict[str, object], Path, Path]:
    if not unsigned_apk.is_file():
        raise ReleaseSigningError(f"Unsigned release APK not found at {unsigned_apk}")
    if not keystore_password:
        raise ReleaseSigningError("RELEASE_KEYSTORE_PASSWORD is required.")
    if not key_alias:
        raise ReleaseSigningError("RELEASE_KEY_ALIAS is required.")

    effective_key_pass = key_password if key_password else keystore_password
    zipalign = find_build_tool("zipalign", android_home)
    apksigner = find_build_tool("apksigner", android_home)

    with tempfile.TemporaryDirectory() as tmp:
        tmp_dir = Path(tmp)
        ks_path = tmp_dir / "release-signing.keystore"
        aligned_path = tmp_dir / "app-release-aligned.apk"

        decode_keystore(keystore_b64, ks_path)
        expected_cert_sha = inspect_keystore_certificate(
            ks_path, keystore_password, key_alias
        )

        subprocess.run(
            [zipalign, "-p", "-f", "4", str(unsigned_apk), str(aligned_path)],
            check=True,
        )

        output_apk.parent.mkdir(parents=True, exist_ok=True)
        sign_env = os.environ.copy()
        sign_env["ST_KS_PASS"] = keystore_password
        sign_env["ST_KEY_PASS"] = effective_key_pass
        sign_proc = subprocess.run(
            [
                apksigner,
                "sign",
                "--ks",
                str(ks_path),
                "--ks-key-alias",
                key_alias,
                "--ks-pass",
                "env:ST_KS_PASS",
                "--key-pass",
                "env:ST_KEY_PASS",
                "--v1-signing-enabled",
                "true",
                "--v2-signing-enabled",
                "true",
                "--v3-signing-enabled",
                "true",
                "--v4-signing-enabled",
                "false",
                "--out",
                str(output_apk),
                str(aligned_path),
            ],
            env=sign_env,
            capture_output=True,
            text=True,
            check=False,
        )
        if sign_proc.returncode != 0:
            raise ReleaseSigningError(
                f"apksigner failed to sign release APK (exit {sign_proc.returncode})."
            )

        verify_proc = subprocess.run(
            [apksigner, "verify", "--verbose", "--print-certs", str(output_apk)],
            capture_output=True,
            text=True,
            check=False,
        )
        if verify_proc.returncode != 0:
            raise ReleaseSigningError(
                f"apksigner verification failed on signed APK: {verify_proc.stderr.strip()}"
            )

        verified_out = verify_proc.stdout
        if "Verified using v2 scheme (APK Signature Scheme v2): true" not in verified_out:
            raise ReleaseSigningError("Signed APK is missing APK Signature Scheme v2.")
        if "Verified using v3 scheme (APK Signature Scheme v3): true" not in verified_out:
            raise ReleaseSigningError("Signed APK is missing APK Signature Scheme v3.")

        apk_cert_sha = extract_sha256_from_apksigner(verified_out)
        if apk_cert_sha != expected_cert_sha:
            raise ReleaseSigningError(
                f"Signed APK certificate SHA-256 ({apk_cert_sha}) did not match "
                f"keystore certificate SHA-256 ({expected_cert_sha})."
            )

    manifest = build_manifest(
        version_name=version_name,
        version_code=version_code,
        apk_path=output_apk,
        signer_cert_sha256=expected_cert_sha,
        channel="production",
        release_notes=release_notes,
    )
    checksum_path, manifest_path = write_verification_files(
        output_apk.parent, output_apk, manifest
    )
    return manifest, checksum_path, manifest_path


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--unsigned-apk", required=True, help="Path to app-release-unsigned.apk")
    parser.add_argument("--debug-apk", default="", help="Fallback app-debug.apk when allowed")
    parser.add_argument("--out-dir", required=True, help="Directory for signed release assets")
    parser.add_argument("--version-name", required=True, help="Release versionName (e.g. 1.2.2)")
    parser.add_argument("--version-code", required=True, type=int, help="Release versionCode")
    parser.add_argument("--release-notes", default="", help="Optional changelog text for manifest")
    parser.add_argument(
        "--allow-debug-fallback",
        action="store_true",
        help="Fall back to debug APK with warning if RELEASE_KEYSTORE_BASE64 is unset",
    )
    args = parser.parse_args(argv)

    ks_b64 = os.environ.get("RELEASE_KEYSTORE_BASE64", "").strip()
    ks_pass = os.environ.get("RELEASE_KEYSTORE_PASSWORD", "").strip()
    key_alias = os.environ.get("RELEASE_KEY_ALIAS", "").strip()
    key_pass = os.environ.get("RELEASE_KEY_PASSWORD", "").strip() or None

    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    if ks_b64:
        output_apk = out_dir / f"soundtrail-{args.version_name}.apk"
        try:
            manifest, checksum_path, manifest_path = sign_and_verify_release(
                unsigned_apk=Path(args.unsigned_apk),
                output_apk=output_apk,
                keystore_b64=ks_b64,
                keystore_password=ks_pass,
                key_alias=key_alias,
                key_password=key_pass,
                version_name=args.version_name,
                version_code=args.version_code,
                release_notes=args.release_notes,
            )
        except ReleaseSigningError as exc:
            print(f"::error title=Release signing failed::{exc}", file=sys.stderr)
            return 1
    elif args.allow_debug_fallback and args.debug_apk and Path(args.debug_apk).is_file():
        print(
            "::warning title=Production release signing secrets not configured::"
            "RELEASE_KEYSTORE_BASE64 is not set in repository secrets; falling back to "
            "shared debug APK. Run `python3 tools/generate_release_keystore.py` and add "
            "RELEASE_KEYSTORE_BASE64, RELEASE_KEYSTORE_PASSWORD, RELEASE_KEY_ALIAS, and "
            "RELEASE_KEY_PASSWORD in Settings -> Secrets and variables -> Actions."
        )
        output_apk = out_dir / f"soundtrail-{args.version_name}-debug.apk"
        shutil.copyfile(args.debug_apk, output_apk)
        manifest = build_manifest(
            version_name=args.version_name,
            version_code=args.version_code,
            apk_path=output_apk,
            signer_cert_sha256=SHARED_DEBUG_CERT_SHA256,
            channel="debug-fallback",
            release_notes=args.release_notes,
        )
        checksum_path, manifest_path = write_verification_files(
            out_dir, output_apk, manifest
        )
    else:
        print(
            "::error title=Missing release signing secrets::"
            "Configure RELEASE_KEYSTORE_BASE64, RELEASE_KEYSTORE_PASSWORD, "
            "RELEASE_KEY_ALIAS, and RELEASE_KEY_PASSWORD in GitHub repository secrets "
            "(generate a keystore locally with `python3 tools/generate_release_keystore.py`).",
            file=sys.stderr,
        )
        return 1

    print(
        f"::notice title=Verified release APK::"
        f"{output_apk.name} ({manifest['channel']}) "
        f"apkSha256={manifest['apkSha256']} "
        f"signerCertSha256={manifest['signerCertSha256']}"
    )

    gh_out = os.environ.get("GITHUB_OUTPUT")
    if gh_out:
        with open(gh_out, "a", encoding="utf-8") as handle:
            handle.write(f"apk_path={output_apk}\n")
            handle.write(f"apk_name={output_apk.name}\n")
            handle.write(f"checksum_path={checksum_path}\n")
            handle.write(f"manifest_path={manifest_path}\n")
            handle.write(f"channel={manifest['channel']}\n")
            handle.write(f"apk_sha256={manifest['apkSha256']}\n")
            handle.write(f"signer_sha256={manifest['signerCertSha256']}\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
