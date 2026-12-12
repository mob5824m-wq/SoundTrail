#!/usr/bin/env python3
"""Cross-platform launcher for the Soundtrail sync server (no Docker, any OS/CPU).

    python3 run.py              # create .venv if needed, start the server
    python3 run.py --setup      # only prepare the environment, do not start
    python3 run.py --test       # run the API test suite inside the environment

Managed backups and privacy-safe server analytics use the standard library only, so they work
even before (or without) a venv:

    python3 run.py backup               # write a verified snapshot now
    python3 run.py list                 # snapshots, newest first
    python3 run.py verify               # check the newest snapshot
    python3 run.py restore NAME --yes   # replace the database (stop the server first)
    python3 run.py analytics            # print live server & opt-in app analytics summary
    python3 run.py analytics --json     # machine-readable JSON analytics report
    python3 run.py prune                # prune expired sessions and old analytics rollups

Requires Python 3.10+ on the PATH (`py -3` on Windows). The server uses only the
Python standard library, so there are no packages to install.
"""
from __future__ import annotations

import os
from pathlib import Path
import subprocess
import sys
import venv

SERVER_DIR = Path(__file__).resolve().parent
VENV_DIR = SERVER_DIR / ".venv"
MIN_PYTHON = (3, 10)


def venv_python() -> Path:
    if os.name == "nt":
        return VENV_DIR / "Scripts" / "python.exe"
    return VENV_DIR / "bin" / "python"


def run(command: list[str]) -> int:
    print("+ " + " ".join(command), flush=True)
    return subprocess.call(command, cwd=SERVER_DIR)


def ensure_environment() -> None:
    if sys.version_info < MIN_PYTHON:
        sys.exit(
            f"Soundtrail needs Python {MIN_PYTHON[0]}.{MIN_PYTHON[1]}+; found {sys.version.split()[0]}."
        )

    if not venv_python().exists():
        print(f"Creating virtual environment in {VENV_DIR} ...", flush=True)
        venv.EnvBuilder(with_pip=False, clear=True).create(VENV_DIR)


def _run_prune(extra_args: list[str]) -> int:
    sys.path.insert(0, str(SERVER_DIR))
    import analytics as server_analytics  # noqa: PLC0415
    import app as sync_app  # noqa: PLC0415
    import backup as managed_backups  # noqa: PLC0415

    days = server_analytics.DEFAULT_RETENTION_DAYS
    db_path = managed_backups.default_db_path()
    idx = 0
    while idx < len(extra_args):
        arg = extra_args[idx]
        if arg == "--db" and idx + 1 < len(extra_args):
            db_path = Path(extra_args[idx + 1])
            idx += 2
        elif arg == "--days" and idx + 1 < len(extra_args):
            days = max(1, int(extra_args[idx + 1]))
            idx += 2
        else:
            print(f"error: unknown prune option {arg!r}", file=sys.stderr)
            return 2
    if not db_path.is_file():
        print(f"error: No database at {db_path}", file=sys.stderr)
        return 1
    expired = sync_app.prune_expired_sessions(str(db_path))
    rollups = server_analytics.prune_old_rollups(str(db_path), retention_days=days)
    removed_rollups = (
        rollups["serverMetricRowsPruned"]
        + rollups["syncActivityRowsPruned"]
        + rollups["appAnalyticsRowsPruned"]
    )
    print(
        f"Pruned {expired} expired sessions and {removed_rollups} hourly analytics rows "
        f"(older than {days} days)."
    )
    return 0


def main(argv: list[str]) -> int:
    # Backup and analytics tools are stdlib-only and deliberately usable before the venv exists.
    if argv and argv[0] in {"backup", "list", "verify", "restore"}:
        command = [sys.executable, str(SERVER_DIR / "backup.py"), *argv]
        try:
            return subprocess.call(command, cwd=SERVER_DIR)
        except KeyboardInterrupt:
            return 0
    if argv and argv[0] in {"analytics", "stats"}:
        command = [sys.executable, str(SERVER_DIR / "analytics.py"), *argv[1:]]
        try:
            return subprocess.call(command, cwd=SERVER_DIR)
        except KeyboardInterrupt:
            return 0
    if argv and argv[0] == "prune":
        try:
            return _run_prune(argv[1:])
        except (KeyboardInterrupt, ValueError) as exc:
            if isinstance(exc, ValueError):
                print(f"error: {exc}", file=sys.stderr)
                return 2
            return 0

    ensure_environment()
    if "--setup" in argv:
        print("Environment ready.", flush=True)
        return 0
    if "--test" in argv:
        return run([str(venv_python()), "-m", "unittest", "discover", "-s", str(SERVER_DIR), "-v"])

    env = os.environ.copy()
    env.setdefault("PYTHONUNBUFFERED", "1")
    try:
        return subprocess.call(
            [str(venv_python()), str(SERVER_DIR / "app.py")], cwd=SERVER_DIR, env=env
        )
    except KeyboardInterrupt:
        return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
