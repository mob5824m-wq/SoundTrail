#!/usr/bin/env python3
"""Soundtrail's self-hosted account, encrypted-sync, and privacy-safe analytics API.

Python 3.10+ standard library only.

The service knows account email addresses, salted scrypt authentication hashes, session hashes,
event ids, sequence numbers, ciphertext sizes, and coarse hourly request/sync metrics. Sync event
and checkpoint contents are encrypted on the Android device with AES-256-GCM; this server never
receives a decryption key. Opt-in app analytics (`POST /v1/analytics`) accept only a closed
allowlist of anonymous feature counters — never account ids, song links, coordinates, or free text.
"""
from __future__ import annotations

import base64
from collections import defaultdict, deque
from contextlib import contextmanager
import hashlib
import hmac
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import ipaddress
import json
import os
from pathlib import Path
import re
import secrets
import signal
import sqlite3
import threading
import time
from typing import Any
from urllib.parse import parse_qs, unquote, urlsplit
import uuid

try:
    import analytics as server_analytics
    import backup as managed_backups
except ImportError:  # pragma: no cover - package import from repository root
    from server import analytics as server_analytics  # type: ignore[no-redef]
    from server import backup as managed_backups  # type: ignore[no-redef]

API_VERSION = "v1"
SCHEMA_VERSION = 2
# Platform-neutral default: a "data" folder next to this file (works on Linux, macOS, Windows, BSD).
# Override with SOUNDTRAIL_DB to keep the database on a dedicated disk or volume.
DEFAULT_DB_PATH = Path(__file__).resolve().parent / "data" / "soundtrail.sqlite3"
MAX_BODY_BYTES = 16 * 1024 * 1024
MAX_EVENT_BYTES = 1024 * 1024
MAX_SNAPSHOT_BYTES = 8 * 1024 * 1024
MAX_ACCOUNT_SYNC_BYTES = 64 * 1024 * 1024
MAX_BATCH_EVENTS = 100
MAX_PAGE_SIZE = 500
COMPACT_AFTER_EVENTS = 1_000
SESSION_SECONDS = 30 * 24 * 60 * 60
SESSION_MILLIS = SESSION_SECONDS * 1_000
MAX_SESSIONS_PER_ACCOUNT = 10
PASSWORD_MIN_LENGTH = 10
PASSWORD_MAX_LENGTH = 128
MAINTENANCE_INTERVAL_SECONDS = 6 * 60 * 60
# Any epoch timestamp below 10^11 (~year 5138 in seconds, ~Mar 1973 in ms) was stored in seconds
# by schema v1 and is upgraded to milliseconds on migration.
_LEGACY_SECONDS_CUTOFF = 100_000_000_000

EMAIL_RE = re.compile(r"^[^\s@]+@[^\s@]+\.[^\s@]+$")
BASE64URL_RE = re.compile(r"^[A-Za-z0-9_-]+$")


class QuotaExceededError(ValueError):
    """The account has reached its configured encrypted-storage allowance."""


class ForbiddenPasswordError(ValueError):
    """The caller's current password did not match during an authenticated password change."""


class RateLimiter:
    """Small in-process sliding-window limiter; use a proxy limiter for multi-worker deployments."""

    def __init__(self) -> None:
        self._hits: dict[tuple[str, str], deque[float]] = defaultdict(deque)
        self._lock = threading.Lock()

    def allow(self, category: str, key: str, limit: int, window_seconds: int) -> bool:
        now = time.monotonic()
        with self._lock:
            bucket = self._hits[(category, key)]
            cutoff = now - window_seconds
            while bucket and bucket[0] <= cutoff:
                bucket.popleft()
            if len(bucket) >= limit:
                return False
            bucket.append(now)
            if len(self._hits) > 4096:
                for item in list(self._hits):
                    history = self._hits[item]
                    while history and history[0] <= cutoff:
                        history.popleft()
                    if not history:
                        self._hits.pop(item, None)
            return True


def _now_ms() -> int:
    return int(time.time() * 1_000)


def _to_ms(value: int) -> int:
    if 0 < value < _LEGACY_SECONDS_CUTOFF:
        return value * 1_000
    return value


@contextmanager
def db_session(path: str):
    Path(path).parent.mkdir(parents=True, exist_ok=True)
    db = sqlite3.connect(path, timeout=15)
    db.row_factory = sqlite3.Row
    db.execute("PRAGMA foreign_keys = ON")
    db.execute("PRAGMA busy_timeout = 15000")
    db.execute("PRAGMA synchronous = NORMAL")
    try:
        yield db
        db.commit()
    except Exception:
        db.rollback()
        raise
    finally:
        db.close()


def initialize_db(path: str) -> None:
    with db_session(path) as db:
        db.execute("PRAGMA journal_mode = WAL")
        db.executescript(
            """
            CREATE TABLE IF NOT EXISTS accounts (
                id TEXT PRIMARY KEY,
                email TEXT NOT NULL UNIQUE,
                password_salt BLOB NOT NULL,
                password_hash BLOB NOT NULL,
                created_at INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS sessions (
                token_hash BLOB PRIMARY KEY,
                account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
                expires_at INTEGER NOT NULL,
                created_at INTEGER NOT NULL,
                session_id TEXT NOT NULL DEFAULT '',
                last_seen_at INTEGER NOT NULL DEFAULT 0
            );
            CREATE INDEX IF NOT EXISTS sessions_account_idx ON sessions(account_id);
            CREATE INDEX IF NOT EXISTS sessions_expires_idx ON sessions(expires_at);
            CREATE TABLE IF NOT EXISTS sync_events (
                account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
                sequence INTEGER NOT NULL,
                event_id TEXT NOT NULL,
                iv TEXT NOT NULL,
                ciphertext TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                PRIMARY KEY(account_id, sequence),
                UNIQUE(account_id, event_id)
            );
            CREATE TABLE IF NOT EXISTS sync_event_receipts (
                account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
                event_id TEXT NOT NULL,
                iv_hash BLOB NOT NULL,
                ciphertext_hash BLOB NOT NULL,
                sequence INTEGER NOT NULL,
                PRIMARY KEY(account_id, event_id)
            );
            CREATE TABLE IF NOT EXISTS sync_snapshots (
                account_id TEXT PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE,
                through_sequence INTEGER NOT NULL,
                snapshot_id TEXT NOT NULL,
                iv TEXT NOT NULL,
                ciphertext TEXT NOT NULL,
                created_at INTEGER NOT NULL
            );
            """
        )

        # Non-destructive upgrade from schema v1: add session_id + last_seen_at and normalize
        # legacy second-precision timestamps to epoch milliseconds so Android's SessionPolicy and
        # device-list date labels agree with the server.
        session_columns = {
            row["name"] for row in db.execute("PRAGMA table_info(sessions)").fetchall()
        }
        if "session_id" not in session_columns:
            db.execute("ALTER TABLE sessions ADD COLUMN session_id TEXT NOT NULL DEFAULT ''")
        if "last_seen_at" not in session_columns:
            db.execute("ALTER TABLE sessions ADD COLUMN last_seen_at INTEGER NOT NULL DEFAULT 0")

        db.execute(
            "UPDATE sessions SET session_id = lower(hex(substr(token_hash, 1, 16))) "
            "WHERE session_id = '' OR session_id IS NULL"
        )
        for table, column in (
            ("accounts", "created_at"),
            ("sessions", "created_at"),
            ("sessions", "expires_at"),
            ("sessions", "last_seen_at"),
            ("sync_events", "created_at"),
            ("sync_snapshots", "created_at"),
        ):
            db.execute(
                f"UPDATE {table} SET {column} = {column} * 1000 "
                f"WHERE {column} > 0 AND {column} < ?",
                (_LEGACY_SECONDS_CUTOFF,),
            )
        db.execute(
            "UPDATE sessions SET last_seen_at = created_at WHERE last_seen_at <= 0"
        )
        db.execute(
            "CREATE UNIQUE INDEX IF NOT EXISTS sessions_account_session_id_idx "
            "ON sessions(account_id, session_id)"
        )

        # Keep retry idempotency after old ciphertext rows are compacted away.
        rows = db.execute(
            "SELECT account_id, event_id, iv, ciphertext, sequence FROM sync_events"
        ).fetchall()
        for row in rows:
            db.execute(
                "INSERT OR IGNORE INTO sync_event_receipts "
                "(account_id, event_id, iv_hash, ciphertext_hash, sequence) VALUES (?, ?, ?, ?, ?)",
                (
                    row["account_id"],
                    row["event_id"],
                    hashlib.sha256(row["iv"].encode("ascii")).digest(),
                    hashlib.sha256(row["ciphertext"].encode("ascii")).digest(),
                    int(row["sequence"]),
                ),
            )

        server_analytics.ensure_schema(db)
        db.execute(f"PRAGMA user_version = {SCHEMA_VERSION}")


def check_db_health(db_path: str) -> bool:
    try:
        with db_session(db_path) as db:
            row = db.execute("SELECT 1").fetchone()
            return bool(row and row[0] == 1)
    except sqlite3.Error:
        return False


def _password_bytes(password: str) -> bytes:
    return password.encode("utf-8")


def password_digest(password: str, salt: bytes) -> bytes:
    return hashlib.scrypt(_password_bytes(password), salt=salt, n=1 << 14, r=8, p=1, dklen=32)


def _validate_email(raw: Any) -> str:
    if not isinstance(raw, str):
        raise ValueError("Enter a valid email address.")
    email = raw.strip().lower()
    if len(email) > 254 or not EMAIL_RE.fullmatch(email):
        raise ValueError("Enter a valid email address.")
    return email


def _validate_password(raw: Any) -> str:
    if not isinstance(raw, str) or not PASSWORD_MIN_LENGTH <= len(raw) <= PASSWORD_MAX_LENGTH:
        raise ValueError(
            f"Use a password of {PASSWORD_MIN_LENGTH} to {PASSWORD_MAX_LENGTH} characters."
        )
    return raw


def _token_hash(token: str) -> bytes:
    return hashlib.sha256(token.encode("ascii", errors="ignore")).digest()


def _issue_session(
    db: sqlite3.Connection,
    account_id: str,
    now_ms: int | None = None,
    *,
    max_sessions: int | None = None,
) -> tuple[str, str, int]:
    issued_at = _now_ms() if now_ms is None else _to_ms(now_ms)
    cap = max(1, MAX_SESSIONS_PER_ACCOUNT if max_sessions is None else int(max_sessions))
    db.execute("DELETE FROM sessions WHERE expires_at <= ?", (issued_at,))

    # Bound active sessions per account by evicting the oldest ones when a new device signs in.
    existing = db.execute(
        "SELECT token_hash FROM sessions WHERE account_id = ? ORDER BY created_at ASC",
        (account_id,),
    ).fetchall()
    overflow = len(existing) - (cap - 1)
    if overflow > 0:
        for stale in existing[:overflow]:
            db.execute("DELETE FROM sessions WHERE token_hash = ?", (stale["token_hash"],))

    token = secrets.token_urlsafe(32)
    session_id = str(uuid.uuid4())
    expires_at = issued_at + SESSION_MILLIS
    db.execute(
        """
        INSERT INTO sessions(token_hash, account_id, expires_at, created_at, session_id, last_seen_at)
        VALUES (?, ?, ?, ?, ?, ?)
        """,
        (_token_hash(token), account_id, expires_at, issued_at, session_id, issued_at),
    )
    return token, session_id, expires_at


def create_account(db_path: str, raw_email: Any, raw_password: Any) -> dict[str, Any]:
    email = _validate_email(raw_email)
    password = _validate_password(raw_password)
    now_ms = _now_ms()
    account_id = str(uuid.uuid4())
    salt = secrets.token_bytes(16)
    digest = password_digest(password, salt)
    try:
        with db_session(db_path) as db:
            db.execute(
                "INSERT INTO accounts(id, email, password_salt, password_hash, created_at) "
                "VALUES (?, ?, ?, ?, ?)",
                (account_id, email, salt, digest, now_ms),
            )
            token, session_id, expires = _issue_session(db, account_id, now_ms)
    except sqlite3.IntegrityError as exc:
        raise ValueError("An account with that email already exists.") from exc
    return {
        "accountId": account_id,
        "email": email,
        "token": token,
        "sessionId": session_id,
        "expiresAt": expires,
    }


def login(db_path: str, raw_email: Any, raw_password: Any) -> dict[str, Any]:
    email = _validate_email(raw_email)
    if not isinstance(raw_password, str) or not 1 <= len(raw_password) <= PASSWORD_MAX_LENGTH:
        raise ValueError("Email or password is incorrect.")
    now_ms = _now_ms()
    with db_session(db_path) as db:
        row = db.execute(
            "SELECT id, password_salt, password_hash FROM accounts WHERE email = ?", (email,)
        ).fetchone()
        # Perform a scrypt even for a missing account, to reduce email enumeration by timing.
        salt = bytes(row["password_salt"]) if row else bytes(16)
        actual = password_digest(raw_password, salt)
        if row is None or not hmac.compare_digest(actual, bytes(row["password_hash"])):
            raise ValueError("Email or password is incorrect.")
        token, session_id, expires = _issue_session(db, row["id"], now_ms)
    return {
        "accountId": row["id"],
        "email": email,
        "token": token,
        "sessionId": session_id,
        "expiresAt": expires,
    }


def authenticate_session(
    db_path: str, token: str, now_ms: int | None = None
) -> dict[str, Any] | None:
    if not token or len(token) > 256:
        return None
    digest = _token_hash(token)
    current = _now_ms() if now_ms is None else _to_ms(now_ms)
    with db_session(db_path) as db:
        row = db.execute(
            """
            SELECT account_id, session_id, created_at, expires_at, last_seen_at
            FROM sessions
            WHERE token_hash = ? AND expires_at > ?
            """,
            (digest, current),
        ).fetchone()
        if not row:
            return None
        # Coalesce last_seen_at updates to once every 5 minutes to avoid extra WAL churn on bursts.
        if current - int(row["last_seen_at"]) >= 300_000:
            db.execute(
                "UPDATE sessions SET last_seen_at = ? WHERE token_hash = ?",
                (current, digest),
            )
    return {
        "accountId": row["account_id"],
        "sessionId": row["session_id"],
        "createdAt": int(row["created_at"]),
        "expiresAt": int(row["expires_at"]),
    }


def authenticate(db_path: str, token: str, now: int | None = None) -> str | None:
    session = authenticate_session(db_path, token, now)
    return session["accountId"] if session else None


def list_sessions(
    db_path: str, account_id: str, current_token: str, now_ms: int | None = None
) -> dict[str, Any]:
    current = _now_ms() if now_ms is None else _to_ms(now_ms)
    caller_hash = _token_hash(current_token)
    with db_session(db_path) as db:
        db.execute("DELETE FROM sessions WHERE expires_at <= ?", (current,))
        rows = db.execute(
            """
            SELECT token_hash, session_id, created_at, expires_at, last_seen_at
            FROM sessions
            WHERE account_id = ? AND expires_at > ?
            ORDER BY created_at DESC, session_id ASC
            """,
            (account_id, current),
        ).fetchall()
    sessions = [
        {
            "id": row["session_id"],
            "createdAt": int(row["created_at"]),
            "expiresAt": int(row["expires_at"]),
            "lastSeenAt": int(row["last_seen_at"]),
            "current": hmac.compare_digest(bytes(row["token_hash"]), caller_hash),
        }
        for row in rows
    ]
    return {"sessions": sessions, "maxSessions": MAX_SESSIONS_PER_ACCOUNT}


def revoke_session(db_path: str, token: str) -> None:
    digest = _token_hash(token)
    with db_session(db_path) as db:
        db.execute("DELETE FROM sessions WHERE token_hash = ?", (digest,))


def revoke_session_by_id(
    db_path: str, account_id: str, session_id: str, current_token: str
) -> dict[str, Any] | None:
    clean_id = session_id.strip()
    if not clean_id or len(clean_id) > 128:
        return None
    caller_hash = _token_hash(current_token)
    with db_session(db_path) as db:
        db.execute("BEGIN IMMEDIATE")
        row = db.execute(
            "SELECT token_hash FROM sessions WHERE account_id = ? AND session_id = ?",
            (account_id, clean_id),
        ).fetchone()
        if not row:
            return None
        db.execute(
            "DELETE FROM sessions WHERE account_id = ? AND session_id = ?",
            (account_id, clean_id),
        )
    is_caller = hmac.compare_digest(bytes(row["token_hash"]), caller_hash)
    return {"revoked": True, "signedOut": is_caller}


def renew_current_session(
    db_path: str, current_token: str, now_ms: int | None = None
) -> dict[str, Any] | None:
    if not current_token or len(current_token) > 256:
        return None
    current = _now_ms() if now_ms is None else _to_ms(now_ms)
    old_hash = _token_hash(current_token)
    with db_session(db_path) as db:
        db.execute("BEGIN IMMEDIATE")
        row = db.execute(
            "SELECT account_id FROM sessions WHERE token_hash = ? AND expires_at > ?",
            (old_hash, current),
        ).fetchone()
        if not row:
            return None
        account_id = row["account_id"]
        db.execute("DELETE FROM sessions WHERE token_hash = ?", (old_hash,))
        new_token, new_session_id, expires_at = _issue_session(db, account_id, current)
    return {
        "accountId": account_id,
        "token": new_token,
        "sessionId": new_session_id,
        "expiresAt": expires_at,
    }


def change_password(
    db_path: str, account_id: str, raw_current: Any, raw_new: Any, now_ms: int | None = None
) -> dict[str, Any]:
    new_password = _validate_password(raw_new)
    if not isinstance(raw_current, str) or not 1 <= len(raw_current) <= PASSWORD_MAX_LENGTH:
        raise ForbiddenPasswordError("Current password is incorrect.")

    current = _now_ms() if now_ms is None else _to_ms(now_ms)
    with db_session(db_path) as db:
        db.execute("BEGIN IMMEDIATE")
        row = db.execute(
            "SELECT password_salt, password_hash FROM accounts WHERE id = ?",
            (account_id,),
        ).fetchone()
        salt = bytes(row["password_salt"]) if row else bytes(16)
        actual = password_digest(raw_current, salt)
        if row is None or not hmac.compare_digest(actual, bytes(row["password_hash"])):
            raise ForbiddenPasswordError("Current password is incorrect.")
        if new_password == raw_current:
            raise ValueError("The new password has to differ from the current one.")

        new_salt = secrets.token_bytes(16)
        new_digest = password_digest(new_password, new_salt)
        db.execute(
            "UPDATE accounts SET password_salt = ?, password_hash = ? WHERE id = ?",
            (new_salt, new_digest, account_id),
        )
        revoked = db.execute(
            "DELETE FROM sessions WHERE account_id = ?", (account_id,)
        ).rowcount
        token, session_id, expires_at = _issue_session(db, account_id, current)
    return {
        "token": token,
        "sessionId": session_id,
        "expiresAt": expires_at,
        "revokedSessions": int(revoked),
    }


def delete_account(db_path: str, account_id: str) -> None:
    with db_session(db_path) as db:
        db.execute("DELETE FROM accounts WHERE id = ?", (account_id,))


def prune_expired_sessions(db_path: str, now_ms: int | None = None) -> int:
    current = _now_ms() if now_ms is None else _to_ms(now_ms)
    with db_session(db_path) as db:
        deleted = db.execute(
            "DELETE FROM sessions WHERE expires_at <= ?", (current,)
        ).rowcount
    return int(deleted)


def account_stats(db_path: str, account_id: str, now_ms: int | None = None) -> dict[str, Any]:
    """Returns the signed-in listener's own encrypted storage, event log, and session metrics."""
    current = _now_ms() if now_ms is None else _to_ms(now_ms)
    with db_session(db_path) as db:
        account = db.execute(
            "SELECT created_at FROM accounts WHERE id = ?", (account_id,)
        ).fetchone()
        if not account:
            raise ValueError("Account not found.")
        event_row = db.execute(
            """
            SELECT
                COUNT(*) AS count,
                COALESCE(SUM(LENGTH(iv) + LENGTH(ciphertext)), 0) AS size
            FROM sync_events
            WHERE account_id = ?
            """,
            (account_id,),
        ).fetchone()
        snapshot = db.execute(
            """
            SELECT through_sequence, LENGTH(iv) + LENGTH(ciphertext) AS size, created_at
            FROM sync_snapshots
            WHERE account_id = ?
            """,
            (account_id,),
        ).fetchone()
        active_sessions = int(
            db.execute(
                "SELECT COUNT(*) FROM sessions WHERE account_id = ? AND expires_at > ?",
                (account_id, current),
            ).fetchone()[0]
        )
        latest = _latest_sequence(db, account_id)

    event_bytes = int(event_row["size"])
    snapshot_bytes = int(snapshot["size"]) if snapshot else 0
    used_bytes = event_bytes + snapshot_bytes
    quota_bytes = max(1, MAX_ACCOUNT_SYNC_BYTES)
    return {
        "accountId": account_id,
        "createdAt": int(account["created_at"]),
        "storageUsedBytes": used_bytes,
        "eventBytes": event_bytes,
        "snapshotBytes": snapshot_bytes,
        "storageQuotaBytes": MAX_ACCOUNT_SYNC_BYTES,
        "storageUsedPercent": round((used_bytes / quota_bytes) * 100.0, 2),
        "retainedEvents": int(event_row["count"]),
        "latestSequence": latest,
        "snapshotThrough": int(snapshot["through_sequence"]) if snapshot else 0,
        "snapshotCreatedAt": int(snapshot["created_at"]) if snapshot else 0,
        "activeSessions": active_sessions,
        "maxSessions": MAX_SESSIONS_PER_ACCOUNT,
        "compactAfterEvents": COMPACT_AFTER_EVENTS,
    }


def _valid_b64(value: Any, *, max_chars: int) -> bool:
    return (
        isinstance(value, str)
        and 1 <= len(value) <= max_chars
        and bool(BASE64URL_RE.fullmatch(value))
    )


def _latest_sequence(db: sqlite3.Connection, account_id: str) -> int:
    event_row = db.execute(
        "SELECT COALESCE(MAX(sequence), 0) AS sequence FROM sync_events WHERE account_id = ?",
        (account_id,),
    ).fetchone()
    snapshot_row = db.execute(
        "SELECT through_sequence FROM sync_snapshots WHERE account_id = ?", (account_id,)
    ).fetchone()
    return max(
        int(event_row["sequence"]),
        int(snapshot_row["through_sequence"]) if snapshot_row else 0,
    )


def append_events(db_path: str, account_id: str, raw_events: Any) -> dict[str, Any]:
    if not isinstance(raw_events, list) or not raw_events or len(raw_events) > MAX_BATCH_EVENTS:
        raise ValueError(f"Send between 1 and {MAX_BATCH_EVENTS} events per request.")
    normalized: list[tuple[str, str, str, bytes, bytes]] = []
    for event in raw_events:
        if not isinstance(event, dict):
            raise ValueError("Each event must be an object.")
        event_id = event.get("id")
        try:
            canonical_id = str(uuid.UUID(event_id)) if isinstance(event_id, str) else ""
        except (ValueError, AttributeError):
            canonical_id = ""
        iv, ciphertext = event.get("iv"), event.get("ciphertext")
        if (
            not canonical_id
            or not _valid_b64(iv, max_chars=64)
            or not _valid_b64(ciphertext, max_chars=MAX_EVENT_BYTES * 2)
        ):
            raise ValueError("An encrypted event has an invalid id or payload.")
        try:
            iv_bytes = base64.urlsafe_b64decode(iv + "=" * (-len(iv) % 4))
            cipher_bytes = base64.urlsafe_b64decode(ciphertext + "=" * (-len(ciphertext) % 4))
        except Exception as exc:
            raise ValueError("An encrypted event has an invalid payload.") from exc
        if len(iv_bytes) != 12 or not 16 <= len(cipher_bytes) <= MAX_EVENT_BYTES:
            raise ValueError("An encrypted event has an invalid size.")
        normalized.append(
            (
                canonical_id,
                iv,
                ciphertext,
                hashlib.sha256(iv.encode("ascii")).digest(),
                hashlib.sha256(ciphertext.encode("ascii")).digest(),
            )
        )

    now_ms = _now_ms()
    accepted: list[dict[str, Any]] = []
    newly_inserted = 0
    newly_added_bytes = 0
    with db_session(db_path) as db:
        db.execute("BEGIN IMMEDIATE")
        used = int(
            db.execute(
                "SELECT COALESCE(SUM(LENGTH(iv) + LENGTH(ciphertext)), 0) AS size "
                "FROM sync_events WHERE account_id = ?",
                (account_id,),
            ).fetchone()["size"]
        )
        snapshot = db.execute(
            "SELECT iv, ciphertext FROM sync_snapshots WHERE account_id = ?", (account_id,)
        ).fetchone()
        if snapshot:
            used += len(snapshot["iv"]) + len(snapshot["ciphertext"])
        latest = _latest_sequence(db, account_id)
        for event_id, iv, ciphertext, iv_hash, ciphertext_hash in normalized:
            existing = db.execute(
                "SELECT sequence, iv_hash, ciphertext_hash FROM sync_event_receipts "
                "WHERE account_id = ? AND event_id = ?",
                (account_id, event_id),
            ).fetchone()
            if existing:
                if (
                    existing["iv_hash"] != iv_hash
                    or existing["ciphertext_hash"] != ciphertext_hash
                ):
                    raise ValueError(
                        "An event id cannot be reused with a different encrypted payload."
                    )
                sequence = int(existing["sequence"])
            else:
                added_size = len(iv) + len(ciphertext)
                if used + added_size > MAX_ACCOUNT_SYNC_BYTES:
                    raise QuotaExceededError(
                        "This account has reached its encrypted sync storage limit."
                    )
                latest += 1
                sequence = latest
                db.execute(
                    "INSERT INTO sync_events(account_id, sequence, event_id, iv, ciphertext, created_at) "
                    "VALUES (?, ?, ?, ?, ?, ?)",
                    (account_id, sequence, event_id, iv, ciphertext, now_ms),
                )
                db.execute(
                    "INSERT INTO sync_event_receipts(account_id, event_id, iv_hash, ciphertext_hash, sequence) "
                    "VALUES (?, ?, ?, ?, ?)",
                    (account_id, event_id, iv_hash, ciphertext_hash, sequence),
                )
                used += added_size
                newly_inserted += 1
                newly_added_bytes += added_size
            accepted.append({"id": event_id, "sequence": sequence})
    return {
        "accepted": accepted,
        "latestSequence": latest,
        "_newEvents": newly_inserted,
        "_newBytes": newly_added_bytes,
    }


def read_events(db_path: str, account_id: str, after: int, limit: int) -> dict[str, Any]:
    if after < 0:
        raise ValueError("Cursor must be zero or greater.")
    if not 1 <= limit <= MAX_PAGE_SIZE:
        raise ValueError(f"Page size must be 1–{MAX_PAGE_SIZE}.")
    with db_session(db_path) as db:
        snapshot = db.execute(
            "SELECT through_sequence, snapshot_id, iv, ciphertext "
            "FROM sync_snapshots WHERE account_id = ?",
            (account_id,),
        ).fetchone()
        snapshot_through = int(snapshot["through_sequence"]) if snapshot else 0
        effective_after = after
        snapshot_json = None
        if snapshot and after < snapshot_through:
            effective_after = snapshot_through
            snapshot_json = {
                "id": snapshot["snapshot_id"],
                "throughCursor": snapshot_through,
                "iv": snapshot["iv"],
                "ciphertext": snapshot["ciphertext"],
            }
        rows = db.execute(
            "SELECT sequence, event_id, iv, ciphertext FROM sync_events "
            "WHERE account_id = ? AND sequence > ? ORDER BY sequence ASC LIMIT ?",
            (account_id, effective_after, limit + 1),
        ).fetchall()
        latest = _latest_sequence(db, account_id)
        event_count = int(
            db.execute(
                "SELECT COUNT(*) AS count FROM sync_events WHERE account_id = ?", (account_id,)
            ).fetchone()["count"]
        )
    has_more = len(rows) > limit
    rows = rows[:limit]
    events = [
        {
            "sequence": int(row["sequence"]),
            "id": row["event_id"],
            "iv": row["iv"],
            "ciphertext": row["ciphertext"],
        }
        for row in rows
    ]
    next_cursor = int(rows[-1]["sequence"]) if rows else effective_after
    return {
        "events": events,
        "nextCursor": next_cursor,
        "hasMore": has_more,
        "snapshot": snapshot_json,
        "snapshotThrough": snapshot_through,
        "latestSequence": latest,
        "eventCount": event_count,
    }


def compact_history(db_path: str, account_id: str, raw_snapshot: Any) -> dict[str, Any]:
    if not isinstance(raw_snapshot, dict):
        raise ValueError("A snapshot envelope is required.")
    through = raw_snapshot.get("throughCursor")
    if type(through) is not int or through < 0:
        raise ValueError("Snapshot cursor must be a non-negative integer.")
    snapshot_id = raw_snapshot.get("id")
    try:
        snapshot_id = str(uuid.UUID(snapshot_id)) if isinstance(snapshot_id, str) else ""
    except (ValueError, AttributeError):
        snapshot_id = ""
    iv, ciphertext = raw_snapshot.get("iv"), raw_snapshot.get("ciphertext")
    if (
        not snapshot_id
        or not _valid_b64(iv, max_chars=64)
        or not _valid_b64(ciphertext, max_chars=((MAX_SNAPSHOT_BYTES + 2) // 3) * 4 + 4)
    ):
        raise ValueError("The encrypted snapshot has an invalid id or payload.")
    try:
        iv_bytes = base64.urlsafe_b64decode(iv + "=" * (-len(iv) % 4))
        cipher_bytes = base64.urlsafe_b64decode(ciphertext + "=" * (-len(ciphertext) % 4))
    except Exception as exc:
        raise ValueError("The encrypted snapshot payload is invalid.") from exc
    if len(iv_bytes) != 12 or not 16 <= len(cipher_bytes) <= MAX_SNAPSHOT_BYTES:
        raise ValueError("The encrypted snapshot has an invalid size.")

    with db_session(db_path) as db:
        db.execute("BEGIN IMMEDIATE")
        current = db.execute(
            "SELECT through_sequence FROM sync_snapshots WHERE account_id = ?", (account_id,)
        ).fetchone()
        current_through = int(current["through_sequence"]) if current else 0
        latest = _latest_sequence(db, account_id)
        if through < current_through:
            return {"compacted": False, "snapshotThrough": current_through, "prunedEvents": 0}
        if through > latest:
            raise ValueError("Snapshot cursor is ahead of this account's event history.")
        remaining = int(
            db.execute(
                "SELECT COALESCE(SUM(LENGTH(iv) + LENGTH(ciphertext)), 0) AS size FROM sync_events "
                "WHERE account_id = ? AND sequence > ?",
                (account_id, through),
            ).fetchone()["size"]
        )
        if remaining + len(iv) + len(ciphertext) > MAX_ACCOUNT_SYNC_BYTES:
            raise QuotaExceededError(
                "The encrypted snapshot would exceed this account's storage limit."
            )
        db.execute(
            "INSERT INTO sync_snapshots(account_id, through_sequence, snapshot_id, iv, ciphertext, created_at) "
            "VALUES (?, ?, ?, ?, ?, ?) "
            "ON CONFLICT(account_id) DO UPDATE SET through_sequence = excluded.through_sequence, "
            "snapshot_id = excluded.snapshot_id, iv = excluded.iv, ciphertext = excluded.ciphertext, "
            "created_at = excluded.created_at",
            (account_id, through, snapshot_id, iv, ciphertext, _now_ms()),
        )
        pruned = db.execute(
            "DELETE FROM sync_events WHERE account_id = ? AND sequence <= ?",
            (account_id, through),
        ).rowcount
        # Old delivery IDs are represented by the authenticated checkpoint now. Keep receipt
        # metadata bounded too; an old retry may be re-appended, but LWW clocks make it harmless.
        db.execute(
            "DELETE FROM sync_event_receipts WHERE account_id = ? AND sequence <= ?",
            (account_id, through),
        )
    return {"compacted": True, "snapshotThrough": through, "prunedEvents": int(pruned)}


def _configured_admin_token(override: str | None) -> str:
    if override is not None:
        return override.strip()
    return os.environ.get("SOUNDTRAIL_ADMIN_TOKEN", "").strip()


def make_handler(
    db_path: str,
    *,
    admin_token: str | None = None,
    recorder: server_analytics.ServerAnalyticsRecorder | None = None,
):
    limiter = RateLimiter()
    metrics = recorder or server_analytics.ServerAnalyticsRecorder(db_path)

    class Handler(BaseHTTPRequestHandler):
        server_version = "SoundtrailSync/2"
        sys_version = ""

        def _begin_request(self) -> None:
            self._started_perf = time.perf_counter()
            self._bytes_in = 0

        def log_message(self, fmt: str, *args: Any) -> None:
            # Do not print authorization headers or request bodies. The URL contains no tokens.
            print("%s - %s" % (self.address_string(), fmt % args))

        def _record_completion(self, status: int, bytes_out: int) -> None:
            started = getattr(self, "_started_perf", None)
            latency_ms = (
                (time.perf_counter() - started) * 1000.0 if started is not None else 0.0
            )
            metrics.record_request(
                raw_path=self.path,
                method=self.command,
                status=status,
                latency_ms=latency_ms,
                bytes_in=getattr(self, "_bytes_in", 0),
                bytes_out=bytes_out,
            )

        def _send(
            self,
            status: int,
            payload: dict[str, Any],
            extra_headers: dict[str, str] | None = None,
            *,
            head_only: bool = False,
        ) -> None:
            body = json.dumps(payload, separators=(",", ":")).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("X-Frame-Options", "DENY")
            self.send_header("Referrer-Policy", "no-referrer")
            for name, value in (extra_headers or {}).items():
                self.send_header(name, value)
            self.end_headers()
            if not head_only:
                self.wfile.write(body)
            self._record_completion(status, 0 if head_only else len(body))

        def _send_html(self, status: int, html_bytes: bytes, *, head_only: bool = False) -> None:
            self.send_response(status)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(html_bytes)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("X-Frame-Options", "DENY")
            self.send_header("Referrer-Policy", "no-referrer")
            self.send_header(
                "Content-Security-Policy",
                "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; "
                "connect-src 'self'; img-src 'self' data:; base-uri 'none'; form-action 'none'; "
                "frame-ancestors 'none'",
            )
            self.end_headers()
            if not head_only:
                self.wfile.write(html_bytes)
            self._record_completion(status, 0 if head_only else len(html_bytes))

        def _body(self, *, allow_empty: bool = False) -> dict[str, Any]:
            raw_length = self.headers.get("Content-Length", "").strip()
            if allow_empty and (raw_length == "" or raw_length == "0"):
                self._bytes_in = 0
                return {}
            if not raw_length.isdigit():
                raise ValueError("Content-Length is required.")
            length = int(raw_length)
            if length > MAX_BODY_BYTES:
                raise OverflowError("Request body is too large.")
            self._bytes_in = length
            if allow_empty and length == 0:
                return {}
            try:
                body = json.loads(self.rfile.read(length))
            except (json.JSONDecodeError, UnicodeDecodeError) as exc:
                raise ValueError("Request body must be valid JSON.") from exc
            if not isinstance(body, dict):
                raise ValueError("Request body must be a JSON object.")
            return body

        def _raw_bearer_token(self) -> str | None:
            header = self.headers.get("Authorization", "")
            prefix, _, token = header.partition(" ")
            if prefix.lower() != "bearer" or not token.strip():
                return None
            return token.strip()

        def _bearer_session(self) -> tuple[dict[str, Any], str] | None:
            token = self._raw_bearer_token()
            if not token:
                return None
            session = authenticate_session(db_path, token)
            return (session, token) if session else None

        def _require_admin(self) -> bool:
            expected = _configured_admin_token(admin_token)
            if len(expected) < server_analytics.MIN_ADMIN_TOKEN_LENGTH:
                self._send(
                    503,
                    {
                        "error": (
                            "Server analytics admin access is not configured. Set "
                            f"SOUNDTRAIL_ADMIN_TOKEN (at least {server_analytics.MIN_ADMIN_TOKEN_LENGTH} characters)."
                        )
                    },
                )
                return False
            if not limiter.allow("admin-analytics", self._rate_limit_ip(), limit=60, window_seconds=60):
                self._send(
                    429,
                    {"error": "Too many admin analytics requests. Try again shortly."},
                    {"Retry-After": "60"},
                )
                return False
            supplied = self._raw_bearer_token()
            if not supplied or not hmac.compare_digest(
                supplied.encode("utf-8"), expected.encode("utf-8")
            ):
                self._send(401, {"error": "Valid admin bearer token required."})
                return False
            return True

        def _rate_limit_ip(self) -> str:
            peer = self.client_address[0]
            forwarded = self.headers.get("X-Forwarded-For", "").split(",", 1)[0].strip()
            if not forwarded:
                return peer
            try:
                address = ipaddress.ip_address(peer)
                forwarded_address = ipaddress.ip_address(forwarded)
                if address.is_private or address.is_loopback:
                    return str(forwarded_address)
            except ValueError:
                pass
            return peer

        def _handle_health(self, *, head_only: bool = False) -> None:
            healthy = check_db_health(db_path)
            status = 200 if healthy else 503
            self._send(
                status,
                {
                    "status": "ok" if healthy else "degraded",
                    "version": API_VERSION,
                    "database": "ok" if healthy else "unreachable",
                    "schemaVersion": SCHEMA_VERSION,
                    "uptimeSeconds": metrics.uptime_seconds(),
                },
                head_only=head_only,
            )

        def do_HEAD(self) -> None:
            self._begin_request()
            parsed = urlsplit(self.path)
            if parsed.path == "/health":
                self._handle_health(head_only=True)
                return
            self._send(404, {"error": "Not found."}, head_only=True)

        def do_GET(self) -> None:
            self._begin_request()
            parsed = urlsplit(self.path)
            path = parsed.path
            peer = self._rate_limit_ip()

            if path == "/health":
                self._handle_health()
                return

            if path == "/admin/analytics":
                expected = _configured_admin_token(admin_token)
                if len(expected) < server_analytics.MIN_ADMIN_TOKEN_LENGTH:
                    self._send(
                        503,
                        {
                            "error": (
                                "Server analytics admin access is not configured. Set "
                                f"SOUNDTRAIL_ADMIN_TOKEN (at least {server_analytics.MIN_ADMIN_TOKEN_LENGTH} characters)."
                            )
                        },
                    )
                    return
                if "Authorization" in self.headers:
                    if not self._require_admin():
                        return
                self._send_html(200, server_analytics.render_dashboard_html())
                return

            if path == "/v1/admin/analytics":
                if not self._require_admin():
                    return
                query = parse_qs(parsed.query)
                try:
                    hours = int(query.get("hours", ["24"])[0])
                    if not 1 <= hours <= 24 * 365:
                        raise ValueError("hours must be between 1 and 8760.")
                    report = server_analytics.build_analytics_report(
                        db_path,
                        recorder=metrics,
                        window_hours=hours,
                        account_quota_bytes=MAX_ACCOUNT_SYNC_BYTES,
                    )
                    self._send(200, report)
                except (ValueError, TypeError) as exc:
                    self._send(400, {"error": str(exc)})
                except (sqlite3.Error, OSError) as exc:
                    print(f"request failed: {type(exc).__name__}")
                    self._send(500, {"error": "The sync server could not complete that request."})
                return

            if path == "/v1/sessions":
                if not limiter.allow("sessions-read", peer, limit=120, window_seconds=60):
                    self._send(
                        429,
                        {"error": "Too many session checks. Try again shortly."},
                        {"Retry-After": "60"},
                    )
                    return
                auth = self._bearer_session()
                if not auth:
                    self._send(401, {"error": "Sign in to sync."})
                    return
                self._send(200, list_sessions(db_path, auth[0]["accountId"], auth[1]))
                return

            if path == "/v1/session/current":
                if not limiter.allow("sessions-read", peer, limit=120, window_seconds=60):
                    self._send(
                        429,
                        {"error": "Too many session checks. Try again shortly."},
                        {"Retry-After": "60"},
                    )
                    return
                auth = self._bearer_session()
                if not auth:
                    self._send(401, {"error": "Sign in to sync."})
                    return
                self._send(200, auth[0])
                return

            if path == "/v1/account/stats":
                if not limiter.allow("account-stats", peer, limit=120, window_seconds=60):
                    self._send(
                        429,
                        {"error": "Too many stats requests. Try again shortly."},
                        {"Retry-After": "60"},
                    )
                    return
                auth = self._bearer_session()
                if not auth:
                    self._send(401, {"error": "Sign in to sync."})
                    return
                try:
                    self._send(200, account_stats(db_path, auth[0]["accountId"]))
                except ValueError as exc:
                    self._send(404, {"error": str(exc)})
                return

            if path != "/v1/events":
                self._send(404, {"error": "Not found."})
                return
            if not limiter.allow("events-read", peer, limit=600, window_seconds=60):
                self._send(
                    429,
                    {"error": "Too many sync reads. Try again shortly."},
                    {"Retry-After": "60"},
                )
                return
            auth = self._bearer_session()
            if not auth:
                self._send(401, {"error": "Sign in to sync."})
                return
            query = parse_qs(parsed.query)
            try:
                after = int(query.get("after", ["0"])[0])
                limit = int(query.get("limit", [str(MAX_PAGE_SIZE)])[0])
                result = read_events(db_path, auth[0]["accountId"], after, limit)
                if result["events"]:
                    metrics.record_sync_activity(events_read=len(result["events"]))
                self._send(200, result)
            except (ValueError, TypeError) as exc:
                self._send(400, {"error": str(exc)})
            except (sqlite3.Error, OSError) as exc:
                print(f"request failed: {type(exc).__name__}")
                self._send(500, {"error": "The sync server could not complete that request."})

        def do_POST(self) -> None:
            self._begin_request()
            parsed = urlsplit(self.path)
            path = parsed.path
            peer = self._rate_limit_ip()
            limiter_config = {
                "/v1/accounts": ("account-create", 5, 3600),
                "/v1/sessions": ("login", 20, 60),
                "/v1/sessions/current/renew": ("session-renew", 30, 3600),
                "/v1/account/current/password": ("password-change", 10, 3600),
                "/v1/events": ("events-write", 600, 60),
                "/v1/snapshots": ("snapshot-write", 10, 60),
                "/v1/analytics": ("analytics-ingest", 60, 3600),
            }
            if path not in limiter_config:
                self._send(404, {"error": "Not found."})
                return
            bucket, allowance, window = limiter_config[path]
            if not limiter.allow(bucket, peer, limit=allowance, window_seconds=window):
                self._send(
                    429,
                    {"error": "Too many requests. Try again shortly."},
                    {"Retry-After": str(window)},
                )
                return

            auth: tuple[dict[str, Any], str] | None = None
            if path in (
                "/v1/events",
                "/v1/snapshots",
                "/v1/sessions/current/renew",
                "/v1/account/current/password",
            ):
                auth = self._bearer_session()
                if not auth:
                    self._send(401, {"error": "Sign in to sync."})
                    return

            try:
                body = self._body(allow_empty=(path == "/v1/sessions/current/renew"))
                if path == "/v1/accounts":
                    result = create_account(db_path, body.get("email"), body.get("password"))
                    metrics.record_sync_activity(registrations=1)
                    self._send(201, result)
                elif path == "/v1/sessions":
                    result = login(db_path, body.get("email"), body.get("password"))
                    metrics.record_sync_activity(logins=1)
                    self._send(200, result)
                elif path == "/v1/sessions/current/renew":
                    assert auth is not None
                    renewed = renew_current_session(db_path, auth[1])
                    if renewed is None:
                        self._send(401, {"error": "Sign in to sync."})
                        return
                    metrics.record_sync_activity(session_renewals=1)
                    self._send(200, renewed)
                elif path == "/v1/account/current/password":
                    assert auth is not None
                    changed = change_password(
                        db_path,
                        auth[0]["accountId"],
                        body.get("currentPassword"),
                        body.get("newPassword"),
                    )
                    metrics.record_sync_activity(password_changes=1)
                    self._send(200, changed)
                elif path == "/v1/events":
                    assert auth is not None
                    appended = append_events(db_path, auth[0]["accountId"], body.get("events"))
                    new_events = int(appended.pop("_newEvents", 0))
                    new_bytes = int(appended.pop("_newBytes", 0))
                    if new_events > 0:
                        metrics.record_sync_activity(
                            events_appended=new_events,
                            event_bytes_appended=new_bytes,
                        )
                    self._send(200, appended)
                elif path == "/v1/snapshots":
                    assert auth is not None
                    compacted = compact_history(db_path, auth[0]["accountId"], body.get("snapshot"))
                    if compacted.get("compacted"):
                        metrics.record_sync_activity(
                            compactions=1,
                            events_pruned=int(compacted.get("prunedEvents", 0)),
                        )
                    self._send(200, compacted)
                else:
                    # /v1/analytics deliberately ignores any Authorization header so anonymous
                    # counters are never joined to an account.
                    ingested = server_analytics.ingest_app_analytics(db_path, body)
                    self._send(202, ingested)
            except OverflowError as exc:
                self._send(413, {"error": str(exc)})
            except QuotaExceededError as exc:
                self._send(507, {"error": str(exc)})
            except ForbiddenPasswordError as exc:
                self._send(403, {"error": str(exc)})
            except ValueError as exc:
                status = 409 if "already exists" in str(exc) else 400
                if str(exc) == "Email or password is incorrect.":
                    status = 401
                self._send(status, {"error": str(exc)})
            except (sqlite3.Error, OSError) as exc:
                print(f"request failed: {type(exc).__name__}")
                self._send(500, {"error": "The sync server could not complete that request."})

        def do_DELETE(self) -> None:
            self._begin_request()
            path = urlsplit(self.path).path
            peer = self._rate_limit_ip()

            named_session_id: str | None = None
            if path.startswith("/v1/sessions/") and path != "/v1/sessions/current":
                suffix = path[len("/v1/sessions/") :]
                if suffix and "/" not in suffix:
                    named_session_id = unquote(suffix).strip()

            if path not in ("/v1/sessions/current", "/v1/account/current") and not named_session_id:
                self._send(404, {"error": "Not found."})
                return

            auth = self._bearer_session()
            if not auth:
                self._send(401, {"error": "Sign in to sync."})
                return

            if named_session_id is not None:
                if not limiter.allow("session-revoke", peer, limit=60, window_seconds=60):
                    self._send(
                        429,
                        {"error": "Too many session sign-out requests."},
                        {"Retry-After": "60"},
                    )
                    return
                revoked = revoke_session_by_id(
                    db_path, auth[0]["accountId"], named_session_id, auth[1]
                )
                if revoked is None:
                    self._send(404, {"error": "That session is not on this account any more."})
                    return
                self._send(200, revoked)
                return

            if path == "/v1/account/current" and not limiter.allow(
                "account-delete", peer, limit=5, window_seconds=3600
            ):
                self._send(
                    429,
                    {"error": "Too many account deletion requests."},
                    {"Retry-After": "3600"},
                )
                return
            if path == "/v1/sessions/current":
                revoke_session(db_path, auth[1])
                self._send(200, {"signedOut": True})
                return
            delete_account(db_path, auth[0]["accountId"])
            metrics.record_sync_activity(account_deletions=1)
            self._send(200, {"deleted": True})

        def do_PUT(self) -> None:
            self._begin_request()
            self._send(405, {"error": "Method not allowed."})

        def do_OPTIONS(self) -> None:
            self._begin_request()
            self._send(405, {"error": "Method not allowed."})

    return Handler


def _env_int(name: str, default: int) -> int:
    raw = os.environ.get(name)
    if raw is None or raw == "":
        return default
    try:
        return int(raw)
    except ValueError:
        print(f"Ignoring {name}: expected a whole number, got {raw!r}.", flush=True)
        return default


def _maintenance_loop(
    db_path: str, retention_days: int, stop: threading.Event
) -> None:
    while not stop.is_set():
        try:
            prune_expired_sessions(db_path)
            server_analytics.prune_old_rollups(db_path, retention_days=retention_days)
        except Exception as exc:  # noqa: BLE001 - maintenance must never take down the server
            print(f"Background maintenance failed: {type(exc).__name__}", flush=True)
        if stop.wait(MAINTENANCE_INTERVAL_SECONDS):
            return


def serve() -> None:
    global MAX_ACCOUNT_SYNC_BYTES, MAX_SESSIONS_PER_ACCOUNT
    db_path = os.environ.get("SOUNDTRAIL_DB") or str(DEFAULT_DB_PATH)
    host = os.environ.get("SOUNDTRAIL_HOST", "127.0.0.1")
    port = _env_int("PORT", 8080)
    MAX_ACCOUNT_SYNC_BYTES = max(
        1024 * 1024, _env_int("SOUNDTRAIL_ACCOUNT_QUOTA_BYTES", MAX_ACCOUNT_SYNC_BYTES)
    )
    MAX_SESSIONS_PER_ACCOUNT = max(
        1, _env_int("SOUNDTRAIL_MAX_SESSIONS", MAX_SESSIONS_PER_ACCOUNT)
    )
    retention_days = max(
        1,
        _env_int(
            "SOUNDTRAIL_ANALYTICS_RETENTION_DAYS",
            server_analytics.DEFAULT_RETENTION_DAYS,
        ),
    )

    initialize_db(db_path)
    recorder = server_analytics.ServerAnalyticsRecorder(db_path)

    stop_event = threading.Event()
    backup_interval = max(
        0,
        _env_int("SOUNDTRAIL_BACKUP_INTERVAL_SECONDS", managed_backups.DEFAULT_INTERVAL_SECONDS),
    )
    backup_keep = max(1, _env_int("SOUNDTRAIL_BACKUP_KEEP", managed_backups.DEFAULT_KEEP))
    if backup_interval > 0:
        threading.Thread(
            target=managed_backups.backup_loop,
            args=(db_path, None, backup_keep, backup_interval, stop_event),
            name="soundtrail-managed-backups",
            daemon=True,
        ).start()

    threading.Thread(
        target=_maintenance_loop,
        args=(db_path, retention_days, stop_event),
        name="soundtrail-maintenance",
        daemon=True,
    ).start()

    httpd = ThreadingHTTPServer((host, port), make_handler(db_path, recorder=recorder))
    httpd.daemon_threads = True

    def _request_shutdown(signum: int, _frame: Any) -> None:
        print(f"Received signal {signum}; shutting down cleanly...", flush=True)
        threading.Thread(target=httpd.shutdown, daemon=True).start()

    for sig in (signal.SIGINT, signal.SIGTERM):
        try:
            signal.signal(sig, _request_shutdown)
        except (ValueError, OSError):
            pass

    admin_enabled = (
        len(_configured_admin_token(None)) >= server_analytics.MIN_ADMIN_TOKEN_LENGTH
    )
    print(f"Soundtrail encrypted-sync API listening on {host}:{port}; database={db_path}")
    print(
        f"Server analytics dashboard: {'enabled (/admin/analytics)' if admin_enabled else 'disabled (set SOUNDTRAIL_ADMIN_TOKEN to enable)'}; "
        f"retention={retention_days}d"
    )
    if backup_interval > 0:
        folder = managed_backups.default_backup_dir(Path(db_path))
        print(
            f"Managed backups: every {backup_interval}s into {folder} "
            f"(keeping {backup_keep}); set SOUNDTRAIL_BACKUP_INTERVAL_SECONDS=0 to disable."
        )
    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        stop_event.set()
        recorder.flush()
        httpd.server_close()


if __name__ == "__main__":
    serve()
