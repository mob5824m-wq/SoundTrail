#!/usr/bin/env python3
"""Generate a private production Android release keystore and print GitHub Repo Secret values.

By default writes the PKCS#12 keystore OUTSIDE the repository (`~/.soundtrail-signing/`)
so it can never be committed to Git, prints the X.509 SHA-256 signing certificate
fingerprint (for Play Protect / Digital Asset Links / `soundtrail-release-manifest.json`),
and prints ready-to-run `gh secret set` commands for:

  - RELEASE_KEYSTORE_BASE64
  - RELEASE_KEYSTORE_PASSWORD
  - RELEASE_KEY_ALIAS
  - RELEASE_KEY_PASSWORD
"""

from __future__ import annotations

import argparse
import base64
import json
import os
import re
import secrets
import shutil
import subprocess
import sys
from pathlib import Path

DEFAULT_ALIAS = "soundtrail-release"
DEFAULT_VALIDITY_DAYS = 10_000
DEFAULT_DNAME = "CN=Soundtrail Release, OU=Mobile, O=Soundtrail, C=CA"


def generate_password(length: int = 32) -> str:
    alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
    return "".join(secrets.choice(alphabet) for _ in range(length))


def extract_colon_sha256(keytool_output: str) -> str:
    match = re.search(r"(?:[0-9A-Fa-f]{2}:){31}[0-9A-Fa-f]{2}", keytool_output)
    if not match:
        raise RuntimeError("Could not read SHA-256 fingerprint from keytool output.")
    return match.group(0).upper()


def create_release_keystore(
    output_path: Path,
    password: str,
    alias: str = DEFAULT_ALIAS,
    dname: str = DEFAULT_DNAME,
    validity_days: int = DEFAULT_VALIDITY_DAYS,
    keytool_bin: str = "keytool",
) -> dict[str, str]:
    if not shutil.which(keytool_bin) and not Path(keytool_bin).is_file():
        raise RuntimeError("JDK `keytool` is required to generate an Android keystore.")
    if len(password) < 12:
        raise ValueError("Keystore password must be at least 12 characters.")
    if output_path.exists():
        raise FileExistsError(
            f"{output_path} already exists; refusing to overwrite a release signing key."
        )

    output_path.parent.mkdir(parents=True, exist_ok=True)
    env = os.environ.copy()
    env["ST_NEW_KS_PASS"] = password
    subprocess.run(
        [
            keytool_bin,
            "-genkeypair",
            "-v",
            "-storetype",
            "PKCS12",
            "-keystore",
            str(output_path),
            "-storepass:env",
            "ST_NEW_KS_PASS",
            "-keypass:env",
            "ST_NEW_KS_PASS",
            "-alias",
            alias,
            "-keyalg",
            "RSA",
            "-keysize",
            "4096",
            "-validity",
            str(validity_days),
            "-dname",
            dname,
        ],
        env=env,
        capture_output=True,
        text=True,
        check=True,
    )
    os.chmod(output_path, 0o600)

    listed = subprocess.run(
        [
            keytool_bin,
            "-list",
            "-v",
            "-storetype",
            "PKCS12",
            "-keystore",
            str(output_path),
            "-storepass:env",
            "ST_NEW_KS_PASS",
            "-alias",
            alias,
        ],
        env=env,
        capture_output=True,
        text=True,
        check=True,
    )
    colon_fp = extract_colon_sha256(listed.stdout)
    hex_fp = colon_fp.replace(":", "").lower()
    b64_keystore = base64.b64encode(output_path.read_bytes()).decode("ascii")
    return {
        "keystore_path": str(output_path),
        "alias": alias,
        "password": password,
        "cert_sha256_colon": colon_fp,
        "cert_sha256_hex": hex_fp,
        "keystore_base64": b64_keystore,
    }


def assetlinks_json(colon_sha256: str, package_name: str = "mob5824.soundtrail.app") -> str:
    payload = [
        {
            "relation": ["delegate_permission/common.handle_all_urls"],
            "target": {
                "namespace": "android_app",
                "package_name": package_name,
                "sha256_cert_fingerprints": [colon_sha256],
            },
        }
    ]
    return json.dumps(payload, indent=2)


def main(argv: list[str] | None = None) -> int:
    default_out = Path.home() / ".soundtrail-signing" / "soundtrail-release.p12"
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument(
        "--out",
        default=str(default_out),
        help=f"Output PKCS#12 keystore path (default: {default_out}, outside git)",
    )
    parser.add_argument("--alias", default=DEFAULT_ALIAS, help="Key alias")
    parser.add_argument(
        "--password",
        default="",
        help="Keystore/key password (>= 12 chars; auto-generated when omitted)",
    )
    parser.add_argument("--dname", default=DEFAULT_DNAME, help="X.509 distinguished name")
    args = parser.parse_args(argv)

    password = args.password or generate_password(32)
    out_path = Path(args.out).expanduser().resolve()
    repo_root = Path(__file__).resolve().parents[1]
    try:
        out_path.relative_to(repo_root)
        in_repo = True
    except ValueError:
        in_repo = False
    if in_repo:
        print(
            f"error: refusing to write a production release keystore inside the git "
            f"repository ({out_path}). Choose a path outside {repo_root}.",
            file=sys.stderr,
        )
        return 2

    info = create_release_keystore(
        output_path=out_path,
        password=password,
        alias=args.alias,
        dname=args.dname,
    )
    b64_path = out_path.with_suffix(".p12.base64")
    b64_path.write_text(info["keystore_base64"] + "\n", encoding="utf-8")
    os.chmod(b64_path, 0o600)

    print("=== Soundtrail Production Release Keystore Created ===")
    print(f"Keystore file (back this up safely!): {info['keystore_path']}")
    print(f"Base64 file (0600)                  : {b64_path}")
    print(f"Key alias                           : {info['alias']}")
    print(f"Password                            : {info['password']}")
    print(f"X.509 SHA-256 (Play / Asset Links)  : {info['cert_sha256_colon']}")
    print(f"X.509 SHA-256 (hex)                 : {info['cert_sha256_hex']}")
    print("\n=== Configure GitHub Repository Secrets ===")
    print(f"gh secret set RELEASE_KEYSTORE_BASE64 < {b64_path}")
    print(f"printf '%s' '{info['alias']}' | gh secret set RELEASE_KEY_ALIAS")
    print(f"printf '%s' '{info['password']}' | gh secret set RELEASE_KEYSTORE_PASSWORD")
    print(f"printf '%s' '{info['password']}' | gh secret set RELEASE_KEY_PASSWORD")
    print("\n=== Optional .well-known/assetlinks.json ===")
    print(assetlinks_json(info["cert_sha256_colon"]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
