#!/usr/bin/env python3
"""Select the Android version for a manual release.

Supports three release types (`--type`):
  - `patch` (default): uses the version configured in `app/build.gradle.kts` when its
    `vX.Y.Z` tag does not exist yet; otherwise bumps `versionCode` and the patch version
    (`X.Y.Z+1`), skipping any already-used tags.
  - `update`: bumps `versionCode` and the minor version (`X.Y+1.0`), skipping already-used
    tags.
  - `main`: bumps `versionCode` and the major version (`X+1.0.0`), skipping already-used
    tags.

`--version X.Y.Z` overrides `--type` and releases exactly that version (refusing if that
tag already exists). `--dry-run` prints the decision and writes nothing.

Reports the selected version and APK asset name through `$GITHUB_OUTPUT` when set.

Usage
-----
    bump_version.py [repository root] [--type patch|update|main] [--version X.Y.Z] [--dry-run]
"""

from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
from pathlib import Path

VERSION_PATTERN = re.compile(r"^(\d+)\.(\d+)\.(\d+)$")
RELEASE_TYPES = ("patch", "update", "main")


def taken_tags(root: Path) -> set[str]:
    """Every tag in the checkout; the release job fetches them before it runs this."""
    return set(
        subprocess.run(
            ["git", "tag", "--list"], cwd=root, capture_output=True, text=True, check=True
        ).stdout.split()
    )


def next_patch(major: int, minor: int, patch: int, taken: set[str]) -> tuple[int, int, int]:
    """The first patch of this minor version whose tag does not exist yet."""
    patch += 1
    while f"v{major}.{minor}.{patch}" in taken:
        patch += 1
    return major, minor, patch


def next_update(major: int, minor: int, taken: set[str]) -> tuple[int, int, int]:
    """The first minor (update) version X.(Y+1).0 whose tag does not exist yet."""
    minor += 1
    while f"v{major}.{minor}.0" in taken:
        minor += 1
    return major, minor, 0


def next_main(major: int, taken: set[str]) -> tuple[int, int, int]:
    """The first major (main) version (X+1).0.0 whose tag does not exist yet."""
    major += 1
    while f"v{major}.0.0" in taken:
        major += 1
    return major, 0, 0


def select_version(
    version_code: int,
    current_name: str,
    taken: set[str],
    requested: str | None = None,
    release_type: str = "patch",
) -> tuple[int, str, bool]:
    """Decide the version to release.

    Returns (version_code, version_name, bump_needed).
    - When `requested` is given, it overrides `release_type` and pins the version (refused
      if that tag already exists because tags are never moved).
    - For `patch` (default), an untagged configured version is released as-is; otherwise
      the next free patch is chosen.
    - For `update`, the next free minor release (`X.Y+1.0`) is chosen.
    - For `main`, the next free major release (`X+1.0.0`) is chosen.
    """
    if release_type not in RELEASE_TYPES:
        raise ValueError(
            f"Unknown release_type {release_type!r}; expected one of {', '.join(RELEASE_TYPES)}."
        )

    major, minor, patch = (int(part) for part in VERSION_PATTERN.match(current_name).groups())

    if requested is not None:
        if f"v{requested}" in taken:
            raise ValueError(
                f"v{requested} has already been released, and a tag is never moved. "
                "Pick a version that has not been tagged yet."
            )
        if requested == current_name:
            return version_code, current_name, False
        # versionCode only ever moves forward: Android refuses to install a build whose
        # versionCode is lower than the installed one, so a manual release can raise the
        # version but never step it back.
        return version_code + 1, requested, True

    if release_type == "update":
        major, minor, patch = next_update(major, minor, taken)
        return version_code + 1, f"{major}.{minor}.{patch}", True

    if release_type == "main":
        major, minor, patch = next_main(major, taken)
        return version_code + 1, f"{major}.{minor}.{patch}", True

    # Default `patch` release: release the configured version if untagged, else next patch.
    if f"v{current_name}" not in taken:
        return version_code, current_name, False

    major, minor, patch = next_patch(major, minor, patch, taken)
    return version_code + 1, f"{major}.{minor}.{patch}", True


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("root", nargs="?", default=".", help="repository root")
    parser.add_argument(
        "--type",
        dest="release_type",
        choices=RELEASE_TYPES,
        default="patch",
        help="release kind when --version is omitted: patch (default), update (minor), or main (major)",
    )
    parser.add_argument(
        "--version",
        metavar="X.Y.Z",
        help="release exactly this version (overrides --type)",
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="print the version a real run would release and change nothing",
    )
    args = parser.parse_args()

    requested = None
    if args.version is not None:
        if not VERSION_PATTERN.match(args.version):
            parser.error(f"--version must look like 1.2.3, not {args.version!r}")
        requested = args.version

    root = Path(args.root)
    gradle_file = root / "app" / "build.gradle.kts"
    text = gradle_file.read_text(encoding="utf-8")

    code_match = re.search(r"versionCode\s*=\s*(\d+)", text)
    name_match = re.search(r'versionName\s*=\s*"(\d+\.\d+\.\d+)"', text)
    if not code_match or not name_match:
        sys.exit(f"Could not find versionCode/versionName in {gradle_file}")

    version_code = int(code_match.group(1))
    current_name = name_match.group(1)

    try:
        version_code, version_name, bump_needed = select_version(
            version_code,
            current_name,
            taken_tags(root),
            requested=requested,
            release_type=args.release_type,
        )
    except ValueError as error:
        sys.exit(str(error))

    kind = "custom" if requested is not None else args.release_type
    print(f"Release kind: {kind}")

    if bump_needed:
        text = re.sub(r"versionCode\s*=\s*\d+", f"versionCode = {version_code}", text, count=1)
        text = re.sub(
            r'versionName\s*=\s*"\d+\.\d+\.\d+"',
            f'versionName = "{version_name}"',
            text,
            count=1,
        )
        print(f"versionCode {code_match.group(1)} -> {version_code}")
        print(f"versionName {current_name} -> {version_name}")
        if not args.dry_run:
            gradle_file.write_text(text, encoding="utf-8")
    else:
        print(
            f"Using untagged version {version_name} for its first release "
            f"(versionCode {version_code})."
        )

    if args.dry_run:
        print(f"Dry run: v{version_name} would be tagged and published; nothing was committed.")

    # Reported even for a dry run: the workflow prints the version a real run would tag,
    # and the file itself is what a dry run leaves alone.
    asset_name = f"soundtrail-{version_name}-debug.apk"
    release_asset_name = f"soundtrail-{version_name}.apk"
    output = os.environ.get("GITHUB_OUTPUT")
    if output:
        with open(output, "a", encoding="utf-8") as handle:
            handle.write(f"version={version_name}\n")
            handle.write(f"version_code={version_code}\n")
            handle.write(f"asset={asset_name}\n")
            handle.write(f"release_asset={release_asset_name}\n")
            handle.write(f"release_kind={kind}\n")

    return 0


if __name__ == "__main__":
    sys.exit(main())
