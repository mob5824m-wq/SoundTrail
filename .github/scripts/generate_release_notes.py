#!/usr/bin/env python3
"""Generate update-specific Fastlane / in-app release notes from git commits since the last tag.

Used by `.github/workflows/release.yml` right after `bump_version.py` so every release gets a
real, version-specific changelog under `fastlane/metadata/android/en-US/changelogs/<code >.txt`
(within F-Droid's 500-character limit) instead of a generic `"Soundtrail X.Y.Z"` placeholder.
Existing hand-written changelog files are never overwritten unless `--force` is passed.
"""

from __future__ import annotations

import argparse
import re
import subprocess
import sys
from pathlib import Path

MAX_CHANGELOG_CHARS = 500
CHANGELOG_DIR = Path("fastlane/metadata/android/en-US/changelogs")

_SKIP_PATTERNS = (
    re.compile(r"^bump version to\b", re.IGNORECASE),
    re.compile(r"^merge (branch|remote-tracking branch)\b", re.IGNORECASE),
    re.compile(r"^use palette\.", re.IGNORECASE),
    re.compile(r"^fix compile\b", re.IGNORECASE),
    re.compile(r"^revert\b", re.IGNORECASE),
)

_PR_SUFFIX = re.compile(r"\s*\(#\d+\)\s*$")


def clean_subject(subject: str) -> str:
    """Normalize a commit subject into a readable bullet line."""
    line = _PR_SUFFIX.sub("", subject.strip()).strip()
    if line and not line.endswith("."):
        line += "."
    return line


def should_skip_subject(subject: str) -> bool:
    clean = subject.strip()
    if not clean:
        return True
    return any(pattern.search(clean) for pattern in _SKIP_PATTERNS)


def classify_subject(subject: str) -> str:
    """Bucket a commit subject into `added`, `removed`, or `changed`."""
    lower = subject.strip().lower()
    if lower.startswith(("add ", "added ", "introduce ", "new ")):
        return "added"
    if lower.startswith(("remove ", "removed ", "drop ", "dropped ", "delete ")):
        return "removed"
    return "changed"


def format_release_notes(
    subjects: list[str],
    version: str,
    max_chars: int = MAX_CHANGELOG_CHARS,
) -> str:
    """Format categorized commits into a concise <= max_chars changelog."""
    buckets: dict[str, list[str]] = {"Added": [], "Changed": [], "Removed": []}
    seen: set[str] = set()
    for raw in subjects:
        if should_skip_subject(raw):
            continue
        cleaned = clean_subject(raw)
        key = cleaned.lower()
        if key in seen:
            continue
        seen.add(key)
        category = classify_subject(cleaned)
        heading = {"added": "Added", "removed": "Removed"}.get(category, "Changed")
        buckets[heading].append(cleaned)

    if not any(buckets.values()):
        return f"Bug fixes and improvements in Soundtrail {version}."

    lines: list[str] = []
    for heading in ("Added", "Changed", "Removed"):
        items = buckets[heading]
        if not items:
            continue
        section_lines = [f"{heading}:"]
        for item in items:
            candidate = "\n".join(lines + section_lines + [f"- {item}"])
            if len(candidate) <= max_chars:
                section_lines.append(f"- {item}")
            elif len(section_lines) == 1:
                # Try fitting a truncated first item for this section.
                prefix = "\n".join(lines + section_lines) + "\n- "
                budget = max_chars - len(prefix) - 3
                if budget >= 20:
                    section_lines.append(f"- {item[:budget].rstrip()}...")
                break
            else:
                break
        if len(section_lines) > 1:
            lines.extend(section_lines)

    if not lines:
        fallback = f"Bug fixes and improvements in Soundtrail {version}."
        return fallback[:max_chars]
    return "\n".join(lines)


def previous_version_tag(root: Path, current_tag: str | None = None) -> str | None:
    """Find the most recent `v*` tag reachable from HEAD, excluding [current_tag]."""
    proc = subprocess.run(
        ["git", "tag", "--merged", "HEAD", "--sort=-v:refname", "--list", "v*"],
        cwd=root,
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        return None
    for line in proc.stdout.splitlines():
        tag = line.strip()
        if tag and tag != current_tag:
            return tag
    return None


def commits_since(root: Path, since_tag: str | None) -> list[str]:
    """Return commit subjects since [since_tag] (or the latest 10 commits if no tag exists)."""
    rev_range = f"{since_tag}..HEAD" if since_tag else "HEAD"
    cmd = ["git", "log", "--no-merges", "--format=%s"]
    if since_tag is None:
        cmd.extend(["-n", "10"])
    cmd.append(rev_range)
    proc = subprocess.run(cmd, cwd=root, capture_output=True, text=True, check=False)
    if proc.returncode != 0:
        return []
    return [line.strip() for line in proc.stdout.splitlines() if line.strip()]


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", required=True, help="Release versionName (e.g. 2.0.3)")
    parser.add_argument("--version-code", required=True, help="Release versionCode (e.g. 32)")
    parser.add_argument("--root", default=".", help="Repository root directory")
    parser.add_argument("--force", action="store_true", help="Overwrite an existing changelog file")
    args = parser.parse_args(argv)

    root = Path(args.root).resolve()
    target = root / CHANGELOG_DIR / f"{args.version_code}.txt"
    if target.is_file() and not args.force:
        print(f"Keeping existing changelog {target.relative_to(root)}")
        return 0

    prev_tag = previous_version_tag(root, current_tag=f"v{args.version}")
    subjects = commits_since(root, prev_tag)
    text = format_release_notes(subjects, version=args.version)

    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(text + "\n", encoding="utf-8")
    print(f"Wrote update-specific changelog to {target.relative_to(root)} ({len(text)} chars)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
