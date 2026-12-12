#!/usr/bin/env python3
"""Privacy-preserving operational and opt-in app analytics for the Soundtrail sync server.

What is stored here, and what is deliberately impossible to store:

- Operational request metrics are aggregated into hourly buckets by normalized route template,
  HTTP method, and status class (`2xx`, `4xx`, `401`, `429`, `5xx`) alongside a bounded in-memory
  latency ring buffer for live `p50`/`p95`/`p99` percentiles. Raw URLs, query strings, IP
  addresses, bearer tokens, account ids, and email addresses are never written to any analytics
  table.
- Sync activity counters track aggregate volume (registrations, sign-ins, session renewals,
  password changes, account deletions, encrypted events appended/read, ciphertext bytes, and
  history compactions) per hour, with no foreign key to an account.
- Anonymous app analytics (`POST /v1/analytics`) accept only a closed allowlist of positive integer
  feature counters (`ALLOWED_APP_METRICS`), a short app version label, and a platform enum. Any
  unknown field, free-text string, song identifier, coordinate, or negative/non-integer count is
  refused with HTTP 400 before touching SQLite.

Python 3.10+ standard library only.
"""
from __future__ import annotations

import argparse
from collections import deque
from contextlib import closing
from datetime import datetime, timezone
import json
import math
import os
from pathlib import Path
import re
import sqlite3
import sys
import threading
import time
from typing import Any

try:
    import backup as managed_backups
except ImportError:  # pragma: no cover - package import from repository root
    from server import backup as managed_backups  # type: ignore[no-redef]

ANALYTICS_SCHEMA_VERSION = 1
DEFAULT_RETENTION_DAYS = 90
MIN_ADMIN_TOKEN_LENGTH = 16
MAX_METRIC_DELTA = 10_000
LATENCY_WINDOW_SIZE = 2_048
FLUSH_INTERVAL_SECONDS = 2.0
FLUSH_PENDING_THRESHOLD = 64

APP_VERSION_RE = re.compile(r"^[0-9A-Za-z._+-]{1,32}$")
ALLOWED_PLATFORMS = frozenset({"android", "cli", "unknown"})

# Closed allowlist of coarse feature counters an opted-in Soundtrail app may report.
# Never add free-text values, coordinates, song ids, place names, or taste-quiz answers here.
ALLOWED_APP_METRICS: dict[str, str] = {
    "app_launches": "App launches",
    "plays_youtube_music": "YouTube Music plays",
    "plays_jellyfin": "Jellyfin plays",
    "plays_local_audio": "Local audio plays",
    "pins_created": "Pins created",
    "pins_edited": "Pins edited",
    "postcards_shared": "Postcards & cards shared",
    "trails_created": "Sound Trails created",
    "walk_mode_sessions": "Walk Mode runs",
    "mood_mixes": "Mood mixes built",
    "assistant_queries": "Ask & destination queries",
    "car_wake_commands": "Car wake-word commands",
    "community_playlists_used": "Community playlists used",
    "lyrics_opened": "Lyrics views opened",
    "sync_runs": "Encrypted sync runs",
    "backups_created": "Local backups created",
    "searches_run": "Music searches run",
}

SYNC_ACTIVITY_COLUMNS = frozenset(
    {
        "registrations",
        "logins",
        "password_changes",
        "session_renewals",
        "account_deletions",
        "events_appended",
        "event_bytes_appended",
        "events_read",
        "compactions",
        "events_pruned",
    }
)

KNOWN_ROUTES = frozenset(
    {
        "/health",
        "/v1/accounts",
        "/v1/sessions",
        "/v1/sessions/:id",
        "/v1/sessions/current",
        "/v1/sessions/current/renew",
        "/v1/session/current",
        "/v1/account/current",
        "/v1/account/current/password",
        "/v1/account/stats",
        "/v1/events",
        "/v1/snapshots",
        "/v1/analytics",
        "/v1/admin/analytics",
        "/admin/analytics",
    }
)


def hour_bucket(epoch_seconds: float | int | None = None) -> int:
    """UTC hour start in epoch seconds (divisible by 3600)."""
    stamp = int(time.time() if epoch_seconds is None else epoch_seconds)
    return (stamp // 3600) * 3600


def normalize_route(raw_path: str) -> str:
    """Reduces a URL path to a fixed template so mistyped paths never enter analytics storage."""
    clean = raw_path.split("?", 1)[0].rstrip("/") or "/"
    if clean in KNOWN_ROUTES:
        return clean
    if clean.startswith("/v1/sessions/"):
        suffix = clean[len("/v1/sessions/") :]
        if suffix and "/" not in suffix and suffix != "current":
            return "/v1/sessions/:id"
    return "other"


def classify_status(status: int) -> str:
    if status == 401:
        return "401"
    if status == 429:
        return "429"
    if 200 <= status < 300:
        return "2xx"
    if 300 <= status < 400:
        return "3xx"
    if 400 <= status < 500:
        return "4xx"
    return "5xx"


def ensure_schema(db: sqlite3.Connection) -> None:
    """Creates the hourly rollup tables when absent."""
    db.executescript(
        """
        CREATE TABLE IF NOT EXISTS server_metrics_hourly (
            hour_bucket INTEGER NOT NULL,
            route TEXT NOT NULL,
            method TEXT NOT NULL,
            status_class TEXT NOT NULL,
            request_count INTEGER NOT NULL DEFAULT 0,
            error_count INTEGER NOT NULL DEFAULT 0,
            rate_limited_count INTEGER NOT NULL DEFAULT 0,
            latency_sum_ms REAL NOT NULL DEFAULT 0,
            latency_max_ms REAL NOT NULL DEFAULT 0,
            bytes_in INTEGER NOT NULL DEFAULT 0,
            bytes_out INTEGER NOT NULL DEFAULT 0,
            PRIMARY KEY (hour_bucket, route, method, status_class)
        );
        CREATE INDEX IF NOT EXISTS server_metrics_hour_idx
            ON server_metrics_hourly(hour_bucket);

        CREATE TABLE IF NOT EXISTS sync_activity_hourly (
            hour_bucket INTEGER PRIMARY KEY,
            registrations INTEGER NOT NULL DEFAULT 0,
            logins INTEGER NOT NULL DEFAULT 0,
            password_changes INTEGER NOT NULL DEFAULT 0,
            session_renewals INTEGER NOT NULL DEFAULT 0,
            account_deletions INTEGER NOT NULL DEFAULT 0,
            events_appended INTEGER NOT NULL DEFAULT 0,
            event_bytes_appended INTEGER NOT NULL DEFAULT 0,
            events_read INTEGER NOT NULL DEFAULT 0,
            compactions INTEGER NOT NULL DEFAULT 0,
            events_pruned INTEGER NOT NULL DEFAULT 0
        );

        CREATE TABLE IF NOT EXISTS app_analytics_hourly (
            hour_bucket INTEGER NOT NULL,
            metric_key TEXT NOT NULL,
            app_version TEXT NOT NULL,
            platform TEXT NOT NULL,
            total_count INTEGER NOT NULL DEFAULT 0,
            batch_count INTEGER NOT NULL DEFAULT 0,
            PRIMARY KEY (hour_bucket, metric_key, app_version, platform)
        );
        CREATE INDEX IF NOT EXISTS app_analytics_hour_idx
            ON app_analytics_hourly(hour_bucket);
        """
    )


def validate_app_analytics_payload(payload: Any) -> tuple[str, str, dict[str, int]]:
    """Validates an opt-in anonymous app analytics batch and returns `(app_version, platform, metrics)`.

    Raises ValueError on any unexpected key, non-allowlisted metric, boolean/float count, or
    out-of-range delta so personal data cannot sneak through an untyped field.
    """
    if not isinstance(payload, dict):
        raise ValueError("Analytics payload must be a JSON object.")
    allowed_fields = {"schema", "appVersion", "platform", "metrics"}
    extra_fields = set(payload.keys()) - allowed_fields
    if extra_fields:
        unexpected = sorted(str(item) for item in extra_fields)[0]
        raise ValueError(f"Unexpected analytics field: {unexpected}.")

    schema = payload.get("schema", ANALYTICS_SCHEMA_VERSION)
    if type(schema) is not int or schema != ANALYTICS_SCHEMA_VERSION:
        raise ValueError(f"Unsupported analytics schema; expected {ANALYTICS_SCHEMA_VERSION}.")

    raw_version = payload.get("appVersion", "unknown")
    if not isinstance(raw_version, str):
        raise ValueError("appVersion must be a short string.")
    app_version = raw_version.strip() or "unknown"
    if not APP_VERSION_RE.fullmatch(app_version):
        raise ValueError("appVersion contains disallowed characters.")

    raw_platform = payload.get("platform", "android")
    if not isinstance(raw_platform, str):
        raise ValueError("platform must be a string.")
    platform = raw_platform.strip().lower() or "unknown"
    if platform not in ALLOWED_PLATFORMS:
        raise ValueError("Unsupported analytics platform.")

    raw_metrics = payload.get("metrics")
    if not isinstance(raw_metrics, dict) or not raw_metrics:
        raise ValueError("metrics must be a non-empty object of allowlisted counters.")
    if len(raw_metrics) > len(ALLOWED_APP_METRICS):
        raise ValueError("Too many metric keys in one batch.")

    cleaned: dict[str, int] = {}
    for key, value in raw_metrics.items():
        if not isinstance(key, str) or key not in ALLOWED_APP_METRICS:
            raise ValueError(f"Metric {key!r} is not in the anonymous counter allowlist.")
        # In Python bool is a subclass of int; reject booleans explicitly.
        if type(value) is not int or not 1 <= value <= MAX_METRIC_DELTA:
            raise ValueError(
                f"Metric {key!r} must be an integer between 1 and {MAX_METRIC_DELTA}."
            )
        cleaned[key] = value
    return app_version, platform, cleaned


def ingest_app_analytics(
    db_path: str, payload: Any, *, now_seconds: float | int | None = None
) -> dict[str, Any]:
    """Validates and persists one anonymous app analytics batch into the current UTC hour bucket."""
    app_version, platform, metrics = validate_app_analytics_payload(payload)
    bucket = hour_bucket(now_seconds)
    Path(db_path).parent.mkdir(parents=True, exist_ok=True)
    with closing(sqlite3.connect(db_path, timeout=15)) as db:
        db.execute("PRAGMA busy_timeout = 15000")
        ensure_schema(db)
        for metric_key, delta in metrics.items():
            db.execute(
                """
                INSERT INTO app_analytics_hourly(
                    hour_bucket, metric_key, app_version, platform, total_count, batch_count
                )
                VALUES (?, ?, ?, ?, ?, 1)
                ON CONFLICT(hour_bucket, metric_key, app_version, platform) DO UPDATE SET
                    total_count = app_analytics_hourly.total_count + excluded.total_count,
                    batch_count = app_analytics_hourly.batch_count + 1
                """,
                (bucket, metric_key, app_version, platform, delta),
            )
        db.commit()
    return {
        "accepted": len(metrics),
        "totalEvents": sum(metrics.values()),
        "hourBucket": bucket,
    }


def prune_old_rollups(
    db_path: str,
    *,
    retention_days: int = DEFAULT_RETENTION_DAYS,
    now_seconds: float | int | None = None,
) -> dict[str, int]:
    """Deletes hourly analytics buckets older than `retention_days`."""
    days = max(1, int(retention_days))
    cutoff = hour_bucket(now_seconds) - days * 86_400
    with closing(sqlite3.connect(db_path, timeout=15)) as db:
        db.execute("PRAGMA busy_timeout = 15000")
        ensure_schema(db)
        server_deleted = db.execute(
            "DELETE FROM server_metrics_hourly WHERE hour_bucket < ?", (cutoff,)
        ).rowcount
        sync_deleted = db.execute(
            "DELETE FROM sync_activity_hourly WHERE hour_bucket < ?", (cutoff,)
        ).rowcount
        app_deleted = db.execute(
            "DELETE FROM app_analytics_hourly WHERE hour_bucket < ?", (cutoff,)
        ).rowcount
        db.commit()
    return {
        "cutoffHourBucket": cutoff,
        "serverMetricRowsPruned": int(server_deleted),
        "syncActivityRowsPruned": int(sync_deleted),
        "appAnalyticsRowsPruned": int(app_deleted),
    }


def _percentile(sorted_values: list[float], quantile: float) -> float:
    if not sorted_values:
        return 0.0
    if len(sorted_values) == 1:
        return round(sorted_values[0], 2)
    rank = max(0, min(len(sorted_values) - 1, math.ceil(quantile * len(sorted_values)) - 1))
    return round(sorted_values[rank], 2)


class ServerAnalyticsRecorder:
    """Thread-safe request & sync telemetry collector with buffered SQLite hourly rollups."""

    def __init__(self, db_path: str, *, started_at: float | None = None) -> None:
        self._db_path = db_path
        self._started_at = time.time() if started_at is None else float(started_at)
        self._lock = threading.Lock()
        self._latencies_ms: deque[tuple[float, float]] = deque(maxlen=LATENCY_WINDOW_SIZE)
        self._pending_requests: dict[tuple[int, str, str, str], list[float | int]] = {}
        self._pending_sync: dict[int, dict[str, int]] = {}
        self._pending_ops = 0
        self._last_flush = time.monotonic()
        self._total_requests_since_start = 0

    @property
    def started_at(self) -> float:
        return self._started_at

    def uptime_seconds(self, now: float | None = None) -> int:
        current = time.time() if now is None else now
        return max(0, int(current - self._started_at))

    def record_request(
        self,
        *,
        raw_path: str,
        method: str,
        status: int,
        latency_ms: float,
        bytes_in: int = 0,
        bytes_out: int = 0,
        now_seconds: float | None = None,
    ) -> None:
        now = time.time() if now_seconds is None else float(now_seconds)
        route = normalize_route(raw_path)
        clean_method = (method or "UNKNOWN").upper()[:12]
        status_class = classify_status(status)
        safe_latency = max(0.0, float(latency_ms))
        bucket = hour_bucket(now)
        is_error = 1 if status >= 500 else 0
        is_rate_limited = 1 if status == 429 else 0

        should_flush = False
        with self._lock:
            self._total_requests_since_start += 1
            self._latencies_ms.append((now, safe_latency))
            key = (bucket, route, clean_method, status_class)
            entry = self._pending_requests.get(key)
            if entry is None:
                self._pending_requests[key] = [
                    1,
                    is_error,
                    is_rate_limited,
                    safe_latency,
                    safe_latency,
                    max(0, int(bytes_in)),
                    max(0, int(bytes_out)),
                ]
            else:
                entry[0] = int(entry[0]) + 1
                entry[1] = int(entry[1]) + is_error
                entry[2] = int(entry[2]) + is_rate_limited
                entry[3] = float(entry[3]) + safe_latency
                entry[4] = max(float(entry[4]), safe_latency)
                entry[5] = int(entry[5]) + max(0, int(bytes_in))
                entry[6] = int(entry[6]) + max(0, int(bytes_out))
            self._pending_ops += 1
            if (
                self._pending_ops >= FLUSH_PENDING_THRESHOLD
                or (time.monotonic() - self._last_flush) >= FLUSH_INTERVAL_SECONDS
            ):
                should_flush = True

        if should_flush:
            self.flush()

    def record_sync_activity(
        self, *, now_seconds: float | None = None, **deltas: int
    ) -> None:
        filtered = {
            name: int(value)
            for name, value in deltas.items()
            if name in SYNC_ACTIVITY_COLUMNS and int(value) > 0
        }
        if not filtered:
            return
        bucket = hour_bucket(now_seconds)
        with self._lock:
            row = self._pending_sync.setdefault(bucket, {})
            for name, delta in filtered.items():
                row[name] = row.get(name, 0) + delta
            self._pending_ops += 1

    def live_latency_summary(self, *, now_seconds: float | None = None) -> dict[str, Any]:
        now = time.time() if now_seconds is None else float(now_seconds)
        with self._lock:
            samples = list(self._latencies_ms)
            total_since_start = self._total_requests_since_start
        values = sorted(ms for _, ms in samples)
        last_5m = sum(1 for stamp, _ in samples if now - stamp <= 300)
        avg = round(sum(values) / len(values), 2) if values else 0.0
        return {
            "sampleCount": len(values),
            "requestsSinceStart": total_since_start,
            "requestsLast5Minutes": last_5m,
            "p50Ms": _percentile(values, 0.50),
            "p95Ms": _percentile(values, 0.95),
            "p99Ms": _percentile(values, 0.99),
            "avgMs": avg,
            "maxMs": round(values[-1], 2) if values else 0.0,
        }

    def flush(self) -> None:
        with self._lock:
            if not self._pending_requests and not self._pending_sync:
                self._last_flush = time.monotonic()
                return
            requests_batch = self._pending_requests
            sync_batch = self._pending_sync
            self._pending_requests = {}
            self._pending_sync = {}
            self._pending_ops = 0
            self._last_flush = time.monotonic()

        try:
            Path(self._db_path).parent.mkdir(parents=True, exist_ok=True)
            with closing(sqlite3.connect(self._db_path, timeout=15)) as db:
                db.execute("PRAGMA busy_timeout = 15000")
                ensure_schema(db)
                for (bucket, route, method, status_class), stats in requests_batch.items():
                    db.execute(
                        """
                        INSERT INTO server_metrics_hourly(
                            hour_bucket, route, method, status_class,
                            request_count, error_count, rate_limited_count,
                            latency_sum_ms, latency_max_ms, bytes_in, bytes_out
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        ON CONFLICT(hour_bucket, route, method, status_class) DO UPDATE SET
                            request_count = server_metrics_hourly.request_count + excluded.request_count,
                            error_count = server_metrics_hourly.error_count + excluded.error_count,
                            rate_limited_count = server_metrics_hourly.rate_limited_count + excluded.rate_limited_count,
                            latency_sum_ms = server_metrics_hourly.latency_sum_ms + excluded.latency_sum_ms,
                            latency_max_ms = MAX(server_metrics_hourly.latency_max_ms, excluded.latency_max_ms),
                            bytes_in = server_metrics_hourly.bytes_in + excluded.bytes_in,
                            bytes_out = server_metrics_hourly.bytes_out + excluded.bytes_out
                        """,
                        (
                            bucket,
                            route,
                            method,
                            status_class,
                            int(stats[0]),
                            int(stats[1]),
                            int(stats[2]),
                            float(stats[3]),
                            float(stats[4]),
                            int(stats[5]),
                            int(stats[6]),
                        ),
                    )
                for bucket, deltas in sync_batch.items():
                    db.execute(
                        "INSERT OR IGNORE INTO sync_activity_hourly(hour_bucket) VALUES (?)",
                        (bucket,),
                    )
                    assignments = ", ".join(f"{col} = {col} + ?" for col in deltas)
                    params = [*deltas.values(), bucket]
                    db.execute(
                        f"UPDATE sync_activity_hourly SET {assignments} WHERE hour_bucket = ?",
                        params,
                    )
                db.commit()
        except sqlite3.Error:
            # Never crash a sync call over a metrics flush; restore pending deltas best-effort.
            with self._lock:
                for key, stats in requests_batch.items():
                    existing = self._pending_requests.get(key)
                    if existing is None:
                        self._pending_requests[key] = stats
                    else:
                        existing[0] = int(existing[0]) + int(stats[0])
                        existing[1] = int(existing[1]) + int(stats[1])
                        existing[2] = int(existing[2]) + int(stats[2])
                        existing[3] = float(existing[3]) + float(stats[3])
                        existing[4] = max(float(existing[4]), float(stats[4]))
                        existing[5] = int(existing[5]) + int(stats[5])
                        existing[6] = int(existing[6]) + int(stats[6])
                for bucket, deltas in sync_batch.items():
                    row = self._pending_sync.setdefault(bucket, {})
                    for col, val in deltas.items():
                        row[col] = row.get(col, 0) + val


def build_analytics_report(
    db_path: str,
    *,
    recorder: ServerAnalyticsRecorder | None = None,
    window_hours: int = 24,
    account_quota_bytes: int = 64 * 1024 * 1024,
    now_seconds: float | None = None,
) -> dict[str, Any]:
    """Builds a comprehensive, PII-free server and anonymous app analytics report from SQLite."""
    if recorder is not None:
        recorder.flush()

    now = time.time() if now_seconds is None else float(now_seconds)
    now_ms = int(now * 1000)
    hours = max(1, min(24 * 365, int(window_hours)))
    current_bucket = hour_bucket(now)
    since_bucket = current_bucket - (hours - 1) * 3600
    since_7d_bucket = current_bucket - (7 * 24 - 1) * 3600
    since_30d_bucket = current_bucket - (30 * 24 - 1) * 3600

    db_file = Path(db_path)
    db_bytes = db_file.stat().st_size if db_file.is_file() else 0
    wal_file = db_file.with_name(db_file.name + "-wal")
    wal_bytes = wal_file.stat().st_size if wal_file.is_file() else 0

    backups = managed_backups.list_backups(managed_backups.default_backup_dir(db_file))
    latest_backup_info = None
    if backups:
        newest = backups[0]
        latest_backup_info = {
            "name": newest["name"],
            "sizeBytes": int(newest["size"]),
            "modifiedAtMs": int(float(newest["modified"]) * 1000),
            "hasChecksum": bool(newest["checksum"]),
        }

    with closing(sqlite3.connect(db_path, timeout=15)) as db:
        db.row_factory = sqlite3.Row
        db.execute("PRAGMA busy_timeout = 15000")
        ensure_schema(db)

        def scalar(query: str, params: tuple[Any, ...] = ()) -> int:
            try:
                row = db.execute(query, params).fetchone()
                return int(row[0]) if row and row[0] is not None else 0
            except sqlite3.OperationalError:
                return 0

        total_accounts = scalar("SELECT COUNT(*) FROM accounts")
        active_sessions = scalar(
            "SELECT COUNT(*) FROM sessions WHERE expires_at > ?", (now_ms,)
        )
        retained_events = scalar("SELECT COUNT(*) FROM sync_events")
        snapshots_stored = scalar("SELECT COUNT(*) FROM sync_snapshots")
        event_cipher_bytes = scalar(
            "SELECT COALESCE(SUM(LENGTH(iv) + LENGTH(ciphertext)), 0) FROM sync_events"
        )
        snapshot_cipher_bytes = scalar(
            "SELECT COALESCE(SUM(LENGTH(iv) + LENGTH(ciphertext)), 0) FROM sync_snapshots"
        )
        total_cipher_bytes = event_cipher_bytes + snapshot_cipher_bytes
        total_quota_capacity = max(1, total_accounts * account_quota_bytes) if total_accounts > 0 else account_quota_bytes

        # Windowed HTTP traffic summary
        traffic_row = db.execute(
            """
            SELECT
                COALESCE(SUM(request_count), 0) AS requests,
                COALESCE(SUM(error_count), 0) AS errors,
                COALESCE(SUM(rate_limited_count), 0) AS rate_limited,
                COALESCE(SUM(latency_sum_ms), 0.0) AS latency_sum,
                COALESCE(MAX(latency_max_ms), 0.0) AS latency_max,
                COALESCE(SUM(bytes_in), 0) AS bytes_in,
                COALESCE(SUM(bytes_out), 0) AS bytes_out
            FROM server_metrics_hourly
            WHERE hour_bucket >= ?
            """,
            (since_bucket,),
        ).fetchone()

        window_requests = int(traffic_row["requests"])
        window_errors = int(traffic_row["errors"])
        window_rate_limited = int(traffic_row["rate_limited"])
        window_avg_ms = (
            round(float(traffic_row["latency_sum"]) / window_requests, 2)
            if window_requests > 0
            else 0.0
        )

        status_rows = db.execute(
            """
            SELECT status_class, SUM(request_count) AS count
            FROM server_metrics_hourly
            WHERE hour_bucket >= ?
            GROUP BY status_class
            ORDER BY count DESC
            """,
            (since_bucket,),
        ).fetchall()
        by_status = {row["status_class"]: int(row["count"]) for row in status_rows}

        route_rows = db.execute(
            """
            SELECT
                route,
                method,
                SUM(request_count) AS requests,
                SUM(error_count) AS errors,
                SUM(rate_limited_count) AS rate_limited,
                SUM(latency_sum_ms) AS latency_sum,
                MAX(latency_max_ms) AS latency_max
            FROM server_metrics_hourly
            WHERE hour_bucket >= ?
            GROUP BY route, method
            ORDER BY requests DESC, route ASC
            LIMIT 25
            """,
            (since_bucket,),
        ).fetchall()
        routes = [
            {
                "route": row["route"],
                "method": row["method"],
                "requests": int(row["requests"]),
                "errors": int(row["errors"]),
                "rateLimited": int(row["rate_limited"]),
                "avgLatencyMs": round(float(row["latency_sum"]) / max(1, int(row["requests"])), 2),
                "maxLatencyMs": round(float(row["latency_max"]), 2),
            }
            for row in route_rows
        ]

        hourly_rows = db.execute(
            """
            SELECT
                hour_bucket,
                SUM(request_count) AS requests,
                SUM(error_count) AS errors,
                SUM(rate_limited_count) AS rate_limited
            FROM server_metrics_hourly
            WHERE hour_bucket >= ?
            GROUP BY hour_bucket
            ORDER BY hour_bucket ASC
            """,
            (since_bucket,),
        ).fetchall()
        hourly_series = [
            {
                "hourBucket": int(row["hour_bucket"]),
                "requests": int(row["requests"]),
                "errors": int(row["errors"]),
                "rateLimited": int(row["rate_limited"]),
            }
            for row in hourly_rows
        ]

        sync_row = db.execute(
            """
            SELECT
                COALESCE(SUM(registrations), 0) AS registrations,
                COALESCE(SUM(logins), 0) AS logins,
                COALESCE(SUM(password_changes), 0) AS password_changes,
                COALESCE(SUM(session_renewals), 0) AS session_renewals,
                COALESCE(SUM(account_deletions), 0) AS account_deletions,
                COALESCE(SUM(events_appended), 0) AS events_appended,
                COALESCE(SUM(event_bytes_appended), 0) AS event_bytes_appended,
                COALESCE(SUM(events_read), 0) AS events_read,
                COALESCE(SUM(compactions), 0) AS compactions,
                COALESCE(SUM(events_pruned), 0) AS events_pruned
            FROM sync_activity_hourly
            WHERE hour_bucket >= ?
            """,
            (since_bucket,),
        ).fetchone()

        app_7d_rows = db.execute(
            """
            SELECT metric_key, SUM(total_count) AS total, SUM(batch_count) AS batches
            FROM app_analytics_hourly
            WHERE hour_bucket >= ?
            GROUP BY metric_key
            ORDER BY total DESC, metric_key ASC
            """,
            (since_7d_bucket,),
        ).fetchall()

        app_30d_rows = db.execute(
            """
            SELECT metric_key, SUM(total_count) AS total, SUM(batch_count) AS batches
            FROM app_analytics_hourly
            WHERE hour_bucket >= ?
            GROUP BY metric_key
            ORDER BY total DESC, metric_key ASC
            """,
            (since_30d_bucket,),
        ).fetchall()

        version_rows = db.execute(
            """
            SELECT app_version, platform, SUM(total_count) AS total_events, SUM(batch_count) AS batches
            FROM app_analytics_hourly
            WHERE hour_bucket >= ?
            GROUP BY app_version, platform
            ORDER BY total_events DESC
            LIMIT 12
            """,
            (since_30d_bucket,),
        ).fetchall()

    live = (
        recorder.live_latency_summary(now_seconds=now)
        if recorder is not None
        else {
            "sampleCount": 0,
            "requestsSinceStart": window_requests,
            "requestsLast5Minutes": 0,
            "p50Ms": 0.0,
            "p95Ms": 0.0,
            "p99Ms": 0.0,
            "avgMs": window_avg_ms,
            "maxMs": round(float(traffic_row["latency_max"]), 2),
        }
    )

    return {
        "generatedAtMs": now_ms,
        "windowHours": hours,
        "uptimeSeconds": recorder.uptime_seconds(now) if recorder is not None else 0,
        "storage": {
            "databaseBytes": db_bytes,
            "walBytes": wal_bytes,
            "encryptedTotalBytes": total_cipher_bytes,
            "encryptedEventBytes": event_cipher_bytes,
            "encryptedSnapshotBytes": snapshot_cipher_bytes,
            "perAccountQuotaBytes": account_quota_bytes,
            "aggregateQuotaUtilizationPercent": round(
                (total_cipher_bytes / total_quota_capacity) * 100.0, 2
            )
            if total_accounts > 0
            else 0.0,
            "totalAccounts": total_accounts,
            "activeSessions": active_sessions,
            "retainedEvents": retained_events,
            "snapshotsStored": snapshots_stored,
        },
        "backups": {
            "snapshotCount": len(backups),
            "totalBackupBytes": sum(int(item["size"]) for item in backups),
            "latest": latest_backup_info,
        },
        "traffic": {
            "windowRequests": window_requests,
            "windowErrors": window_errors,
            "windowRateLimited": window_rate_limited,
            "windowAvgLatencyMs": window_avg_ms,
            "windowMaxLatencyMs": round(float(traffic_row["latency_max"]), 2),
            "bytesIn": int(traffic_row["bytes_in"]),
            "bytesOut": int(traffic_row["bytes_out"]),
            "byStatusClass": by_status,
            "liveLatency": live,
            "routes": routes,
            "hourly": hourly_series,
        },
        "syncActivity": {
            "registrations": int(sync_row["registrations"]),
            "logins": int(sync_row["logins"]),
            "passwordChanges": int(sync_row["password_changes"]),
            "sessionRenewals": int(sync_row["session_renewals"]),
            "accountDeletions": int(sync_row["account_deletions"]),
            "eventsAppended": int(sync_row["events_appended"]),
            "eventBytesAppended": int(sync_row["event_bytes_appended"]),
            "eventsRead": int(sync_row["events_read"]),
            "compactions": int(sync_row["compactions"]),
            "eventsPruned": int(sync_row["events_pruned"]),
        },
        "appAnalytics": {
            "optInOnly": True,
            "allowedMetrics": ALLOWED_APP_METRICS,
            "last7Days": [
                {
                    "key": row["metric_key"],
                    "label": ALLOWED_APP_METRICS.get(row["metric_key"], row["metric_key"]),
                    "count": int(row["total"]),
                    "batches": int(row["batches"]),
                }
                for row in app_7d_rows
            ],
            "last30Days": [
                {
                    "key": row["metric_key"],
                    "label": ALLOWED_APP_METRICS.get(row["metric_key"], row["metric_key"]),
                    "count": int(row["total"]),
                    "batches": int(row["batches"]),
                }
                for row in app_30d_rows
            ],
            "versions": [
                {
                    "appVersion": row["app_version"],
                    "platform": row["platform"],
                    "totalEvents": int(row["total_events"]),
                    "batches": int(row["batches"]),
                }
                for row in version_rows
            ],
        },
    }


def render_dashboard_html() -> bytes:
    """Self-contained, zero-CDN HTML shell for `/admin/analytics`.

    Contains no database figures of its own: the operator pastes `SOUNDTRAIL_ADMIN_TOKEN` into the
    browser prompt (held only in `sessionStorage`, never in the URL or query string), and the page
    fetches `/v1/admin/analytics` with an `Authorization: Bearer` header.
    """
    html = """<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Soundtrail Server &amp; App Analytics</title>
<style>
  :root {
    --bg: #0B0E11;
    --card: #13181E;
    --elevated: #1B222B;
    --border: #283240;
    --text: #F2F5F8;
    --muted: #94A3B8;
    --primary: #C6F135;
    --lilac: #B39DFF;
    --coral: #FF7E6B;
    --cyan: #4DD4EE;
  }
  * { box-sizing: border-box; }
  body {
    margin: 0;
    background: var(--bg);
    color: var(--text);
    font: 14px/1.5 system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
  }
  .wrap { max-width: 1120px; margin: 0 auto; padding: 28px 20px 56px; }
  .eyebrow {
    font-size: 11px; font-weight: 700; letter-spacing: 0.14em;
    text-transform: uppercase; color: var(--primary);
  }
  h1 { margin: 4px 0 6px; font-size: 28px; letter-spacing: -0.02em; }
  .sub { color: var(--muted); margin: 0 0 20px; max-width: 720px; }
  .toolbar {
    display: flex; flex-wrap: wrap; gap: 10px; align-items: center;
    background: var(--card); border: 1px solid var(--border);
    border-radius: 14px; padding: 14px; margin-bottom: 20px;
  }
  input, select, button {
    background: var(--elevated); color: var(--text);
    border: 1px solid var(--border); border-radius: 10px;
    padding: 9px 12px; font: inherit;
  }
  input[type="password"] { flex: 1; min-width: 220px; }
  button {
    background: var(--primary); color: #0B0E11; border-color: var(--primary);
    font-weight: 700; cursor: pointer;
  }
  button.secondary {
    background: var(--elevated); color: var(--text); border-color: var(--border);
    font-weight: 600;
  }
  .notice {
    padding: 12px 14px; border-radius: 12px; margin-bottom: 16px;
    background: rgba(255, 126, 107, 0.14); border: 1px solid rgba(255, 126, 107, 0.4);
    color: #FFB4A8; display: none;
  }
  .grid {
    display: grid; grid-template-columns: repeat(auto-fit, minmax(210px, 1fr));
    gap: 12px; margin-bottom: 18px;
  }
  .card {
    background: var(--card); border: 1px solid var(--border);
    border-radius: 16px; padding: 16px;
  }
  .stat-label { color: var(--muted); font-size: 12px; font-weight: 600; }
  .stat-value { font-size: 26px; font-weight: 800; margin: 4px 0 2px; color: var(--primary); }
  .stat-sub { color: var(--muted); font-size: 12px; }
  .two-col {
    display: grid; grid-template-columns: repeat(auto-fit, minmax(340px, 1fr));
    gap: 14px; margin-bottom: 16px;
  }
  h2 { margin: 0 0 12px; font-size: 16px; }
  table { width: 100%; border-collapse: collapse; font-size: 13px; }
  th, td { text-align: left; padding: 8px 6px; border-bottom: 1px solid var(--border); }
  th { color: var(--muted); font-weight: 600; font-size: 11px; text-transform: uppercase; }
  .bar-row { margin-bottom: 10px; }
  .bar-head { display: flex; justify-content: space-between; font-size: 13px; margin-bottom: 4px; }
  .bar-track { height: 7px; background: var(--elevated); border-radius: 4px; overflow: hidden; }
  .bar-fill { height: 100%; background: var(--primary); border-radius: 4px; }
  .bar-fill.lilac { background: var(--lilac); }
  .bar-fill.cyan { background: var(--cyan); }
  .pill {
    display: inline-block; padding: 2px 8px; border-radius: 999px;
    background: var(--elevated); font-size: 11px; color: var(--muted);
  }
</style>
</head>
<body>
<div class="wrap">
  <div class="eyebrow">Self-Hosted Telemetry · Zero PII</div>
  <h1>Soundtrail Server &amp; App Analytics</h1>
  <p class="sub">
    Encrypted sync payloads stay unreadable on this server. Request timings, status classes,
    storage quotas, and opt-in anonymous app counters are aggregated hourly without account IDs,
    IP addresses, song links, or coordinates.
  </p>

  <div class="toolbar">
    <input id="token" type="password" placeholder="SOUNDTRAIL_ADMIN_TOKEN (held in session memory only)" autocomplete="off">
    <select id="hours">
      <option value="24">Last 24 hours</option>
      <option value="168">Last 7 days</option>
      <option value="720">Last 30 days</option>
    </select>
    <button id="loadBtn" type="button">Load analytics</button>
    <button id="clearBtn" class="secondary" type="button">Forget token</button>
  </div>

  <div id="errorBox" class="notice"></div>

  <div id="dashboard" style="display:none">
    <div class="grid" id="summaryTiles"></div>
    <div class="two-col">
      <div class="card">
        <h2>Live &amp; Window Latency</h2>
        <div id="latencyBox"></div>
      </div>
      <div class="card">
        <h2>Encrypted Sync Activity</h2>
        <div id="syncBox"></div>
      </div>
    </div>
    <div class="two-col">
      <div class="card">
        <h2>Opt-In App Feature Counters (30 days)</h2>
        <div id="appMetricsBox"></div>
      </div>
      <div class="card">
        <h2>Storage, Quotas &amp; Managed Backups</h2>
        <div id="storageBox"></div>
      </div>
    </div>
    <div class="card">
      <h2>HTTP Routes Breakdown</h2>
      <div style="overflow-x:auto">
        <table>
          <thead>
            <tr>
              <th>Method</th><th>Route</th><th>Requests</th>
              <th>Avg ms</th><th>Max ms</th><th>429</th><th>5xx</th>
            </tr>
          </thead>
          <tbody id="routesBody"></tbody>
        </table>
      </div>
    </div>
  </div>
</div>
<script>
(function() {
  const tokenInput = document.getElementById('token');
  const hoursSelect = document.getElementById('hours');
  const errorBox = document.getElementById('errorBox');
  const dashboard = document.getElementById('dashboard');
  const saved = sessionStorage.getItem('soundtrail_admin_token');
  if (saved) tokenInput.value = saved;

  function fmtBytes(n) {
    const v = Number(n || 0);
    if (v < 1024) return v + ' B';
    if (v < 1048576) return (v / 1024).toFixed(1) + ' KiB';
    if (v < 1073741824) return (v / 1048576).toFixed(2) + ' MiB';
    return (v / 1073741824).toFixed(2) + ' GiB';
  }
  function fmtDuration(sec) {
    const s = Math.max(0, Number(sec || 0));
    const d = Math.floor(s / 86400);
    const h = Math.floor((s % 86400) / 3600);
    const m = Math.floor((s % 3600) / 60);
    if (d > 0) return d + 'd ' + h + 'h';
    if (h > 0) return h + 'h ' + m + 'm';
    return m + 'm ' + (s % 60) + 's';
  }
  function el(tag, attrs, text) {
    const node = document.createElement(tag);
    if (attrs) Object.entries(attrs).forEach(([k, v]) => node.setAttribute(k, v));
    if (text !== undefined) node.textContent = String(text);
    return node;
  }
  function renderBars(container, items, fillClass) {
    container.replaceChildren();
    if (!items.length) {
      container.appendChild(el('div', {class: 'stat-sub'}, 'No events recorded in this window yet.'));
      return;
    }
    const max = Math.max(1, ...items.map(i => i.count));
    items.forEach(item => {
      const row = el('div', {class: 'bar-row'});
      const head = el('div', {class: 'bar-head'});
      head.appendChild(el('span', null, item.label));
      head.appendChild(el('strong', null, item.count.toLocaleString()));
      const track = el('div', {class: 'bar-track'});
      const pct = Math.max(4, Math.round((item.count / max) * 100));
      track.appendChild(el('div', {class: 'bar-fill ' + (fillClass || ''), style: 'width:' + pct + '%'}));
      row.appendChild(head);
      row.appendChild(track);
      container.appendChild(row);
    });
  }

  async function load() {
    errorBox.style.display = 'none';
    const token = tokenInput.value.trim();
    if (!token) {
      errorBox.textContent = 'Enter SOUNDTRAIL_ADMIN_TOKEN to query /v1/admin/analytics.';
      errorBox.style.display = 'block';
      return;
    }
    sessionStorage.setItem('soundtrail_admin_token', token);
    try {
      const res = await fetch('/v1/admin/analytics?hours=' + encodeURIComponent(hoursSelect.value), {
        headers: { 'Authorization': 'Bearer ' + token }
      });
      const data = await res.json();
      if (!res.ok) {
        throw new Error(data.error || ('HTTP ' + res.status));
      }
      dashboard.style.display = 'block';
      const tiles = document.getElementById('summaryTiles');
      tiles.replaceChildren();
      const summary = [
        ['Requests (' + data.windowHours + 'h)', data.traffic.windowRequests.toLocaleString(),
         data.traffic.liveLatency.requestsLast5Minutes + ' in last 5m'],
        ['p95 Latency', data.traffic.liveLatency.p95Ms + ' ms',
         'p50 ' + data.traffic.liveLatency.p50Ms + ' ms · max ' + data.traffic.windowMaxLatencyMs + ' ms'],
        ['Accounts & Sessions', data.storage.totalAccounts.toLocaleString(),
         data.storage.activeSessions + ' active sessions'],
        ['Encrypted Sync Store', fmtBytes(data.storage.encryptedTotalBytes),
         data.storage.retainedEvents + ' events · ' + data.storage.snapshotsStored + ' checkpoints'],
        ['Uptime & Backups', fmtDuration(data.uptimeSeconds),
         data.backups.snapshotCount + ' verified snapshots']
      ];
      summary.forEach(([label, val, sub]) => {
        const c = el('div', {class: 'card'});
        c.appendChild(el('div', {class: 'stat-label'}, label));
        c.appendChild(el('div', {class: 'stat-value'}, val));
        c.appendChild(el('div', {class: 'stat-sub'}, sub));
        tiles.appendChild(c);
      });

      const lat = data.traffic.liveLatency;
      const statusItems = Object.entries(data.traffic.byStatusClass || {}).map(([k, v]) => ({
        label: 'HTTP ' + k + ' (p50 ' + lat.p50Ms + 'ms / p99 ' + lat.p99Ms + 'ms)', count: v
      }));
      renderBars(document.getElementById('latencyBox'), statusItems, 'cyan');

      const sa = data.syncActivity;
      renderBars(document.getElementById('syncBox'), [
        {label: 'Encrypted events appended', count: sa.eventsAppended},
        {label: 'Encrypted events read', count: sa.eventsRead},
        {label: 'Sign-ins', count: sa.logins},
        {label: 'Session renewals', count: sa.sessionRenewals},
        {label: 'Registrations', count: sa.registrations},
        {label: 'History compactions', count: sa.compactions}
      ].filter(i => i.count > 0), '');

      renderBars(document.getElementById('appMetricsBox'), data.appAnalytics.last30Days || [], 'lilac');

      const st = document.getElementById('storageBox');
      st.replaceChildren();
      const lines = [
        'SQLite file: ' + fmtBytes(data.storage.databaseBytes) + ' (WAL ' + fmtBytes(data.storage.walBytes) + ')',
        'Ciphertext stored: ' + fmtBytes(data.storage.encryptedTotalBytes) + ' (' + data.storage.aggregateQuotaUtilizationPercent + '% of aggregate account quota)',
        'Traffic volume: ' + fmtBytes(data.traffic.bytesIn) + ' in / ' + fmtBytes(data.traffic.bytesOut) + ' out',
        'Backups: ' + data.backups.snapshotCount + ' snapshots (' + fmtBytes(data.backups.totalBackupBytes) + ')' +
          (data.backups.latest ? ' · newest ' + data.backups.latest.name : '')
      ];
      lines.forEach(line => {
        const p = el('p', {style: 'margin:0 0 8px;color:var(--muted)'}, line);
        st.appendChild(p);
      });

      const tbody = document.getElementById('routesBody');
      tbody.replaceChildren();
      (data.traffic.routes || []).forEach(r => {
        const tr = el('tr');
        tr.appendChild(el('td', null, r.method));
        tr.appendChild(el('td', null, r.route));
        tr.appendChild(el('td', null, r.requests.toLocaleString()));
        tr.appendChild(el('td', null, r.avgLatencyMs));
        tr.appendChild(el('td', null, r.maxLatencyMs));
        tr.appendChild(el('td', null, r.rateLimited));
        tr.appendChild(el('td', null, r.errors));
        tbody.appendChild(tr);
      });
    } catch (err) {
      errorBox.textContent = 'Could not load analytics: ' + err.message;
      errorBox.style.display = 'block';
    }
  }

  document.getElementById('loadBtn').addEventListener('click', load);
  document.getElementById('clearBtn').addEventListener('click', function() {
    sessionStorage.removeItem('soundtrail_admin_token');
    tokenInput.value = '';
    dashboard.style.display = 'none';
  });
  if (saved) load();
})();
</script>
</body>
</html>
"""
    return html.encode("utf-8")


def _fmt_bytes(num_bytes: int) -> str:
    value = float(max(0, num_bytes))
    for unit in ("B", "KiB", "MiB", "GiB"):
        if value < 1024.0 or unit == "GiB":
            return f"{int(value)} B" if unit == "B" else f"{value:.2f} {unit}"
        value /= 1024.0
    return f"{value:.2f} GiB"


def format_cli_report(report: dict[str, Any]) -> str:
    """Renders `build_analytics_report()` as a clean terminal summary for `run.py analytics`."""
    storage = report["storage"]
    traffic = report["traffic"]
    sync = report["syncActivity"]
    backups = report["backups"]
    app_30d = report["appAnalytics"]["last30Days"]
    generated = datetime.fromtimestamp(
        report["generatedAtMs"] / 1000.0, tz=timezone.utc
    ).strftime("%Y-%m-%d %H:%M:%S UTC")

    lines = [
        f"Soundtrail Server & App Analytics ({generated}, window={report['windowHours']}h)",
        "=" * 74,
        "Storage & Accounts:",
        f"  Accounts:           {storage['totalAccounts']} ({storage['activeSessions']} active sessions)",
        f"  Encrypted sync:     {_fmt_bytes(storage['encryptedTotalBytes'])} across "
        f"{storage['retainedEvents']} events + {storage['snapshotsStored']} checkpoints",
        f"  SQLite on disk:     {_fmt_bytes(storage['databaseBytes'])} (WAL {_fmt_bytes(storage['walBytes'])})",
        f"  Managed backups:    {backups['snapshotCount']} snapshots ({_fmt_bytes(backups['totalBackupBytes'])})",
        "",
        f"HTTP Traffic (last {report['windowHours']}h):",
        f"  Requests:           {traffic['windowRequests']} "
        f"(avg {traffic['windowAvgLatencyMs']} ms, max {traffic['windowMaxLatencyMs']} ms, "
        f"429s={traffic['windowRateLimited']}, 5xx={traffic['windowErrors']})",
        f"  Bandwidth:          {_fmt_bytes(traffic['bytesIn'])} in / {_fmt_bytes(traffic['bytesOut'])} out",
        f"  By status:          {traffic['byStatusClass'] or {'none': 0}}",
        "",
        f"Encrypted Sync Activity (last {report['windowHours']}h):",
        f"  Auth lifecycle:     +{sync['registrations']} registrations, {sync['logins']} logins, "
        f"{sync['sessionRenewals']} renewals, {sync['passwordChanges']} password changes, "
        f"-{sync['accountDeletions']} deletions",
        f"  Event log:          {sync['eventsAppended']} appended ({_fmt_bytes(sync['eventBytesAppended'])}), "
        f"{sync['eventsRead']} read, {sync['compactions']} compactions ({sync['eventsPruned']} pruned)",
        "",
        "Opt-In Anonymous App Counters (last 30 days):",
    ]
    if not app_30d:
        lines.append("  (no opt-in app analytics batches received yet)")
    else:
        for row in app_30d:
            lines.append(f"  {row['label']:<28} {row['count']:>8}  ({row['batches']} batches)")
    return "\n".join(lines)


def build_cli_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Inspect or prune privacy-preserving analytics for the Soundtrail sync server."
    )
    parser.add_argument(
        "--db",
        help="database file (default: SOUNDTRAIL_DB or server/data/soundtrail.sqlite3)",
    )
    parser.add_argument(
        "--hours",
        type=int,
        default=24,
        help="traffic and sync activity lookback window in hours (default: 24)",
    )
    parser.add_argument(
        "--json",
        action="store_true",
        help="print machine-readable JSON instead of the human table",
    )
    parser.add_argument(
        "--prune-days",
        type=int,
        default=0,
        help="when positive, prune hourly analytics buckets older than this many days",
    )
    return parser


def main(argv: list[str] | None = None) -> int:
    args = build_cli_parser().parse_args(argv)
    database = Path(args.db) if args.db else managed_backups.default_db_path()
    if not database.is_file():
        print(f"error: No database at {database}", file=sys.stderr)
        return 1
    try:
        if args.prune_days > 0:
            pruned = prune_old_rollups(str(database), retention_days=args.prune_days)
            if args.json:
                print(json.dumps(pruned, indent=2))
            else:
                total = (
                    pruned["serverMetricRowsPruned"]
                    + pruned["syncActivityRowsPruned"]
                    + pruned["appAnalyticsRowsPruned"]
                )
                print(f"Pruned {total} hourly rollup rows older than {args.prune_days} days.")
            return 0
        report = build_analytics_report(str(database), window_hours=args.hours)
        if args.json:
            print(json.dumps(report, indent=2))
        else:
            print(format_cli_report(report))
        return 0
    except (OSError, sqlite3.Error, ValueError) as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
