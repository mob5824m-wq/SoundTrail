"""Tests for the overhauled sync session/password endpoints and server/app analytics."""
from __future__ import annotations

import base64
import io
import json
from pathlib import Path
import sqlite3
import tempfile
import threading
import unittest
from unittest.mock import patch
import urllib.error
import urllib.request
import uuid

import analytics
import app
import run as server_runner


class OverhauledServerAndAnalyticsTests(unittest.TestCase):
    ADMIN_TOKEN = "admin-secret-token-at-least-sixteen-chars"

    def setUp(self) -> None:
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.db_path = str(Path(self.temp.name) / "sync.sqlite3")
        app.initialize_db(self.db_path)
        self.recorder = analytics.ServerAnalyticsRecorder(self.db_path)
        self.httpd = app.ThreadingHTTPServer(
            ("127.0.0.1", 0),
            app.make_handler(
                self.db_path,
                admin_token=self.ADMIN_TOKEN,
                recorder=self.recorder,
            ),
        )
        self.httpd.daemon_threads = True
        self.thread = threading.Thread(target=self.httpd.serve_forever, daemon=True)
        self.thread.start()
        self.base = f"http://127.0.0.1:{self.httpd.server_address[1]}"
        _, self.account = self.request(
            "POST",
            "/v1/accounts",
            {"email": "walker@example.net", "password": "correct horse battery"},
        )

    def tearDown(self) -> None:
        self.httpd.shutdown()
        self.httpd.server_close()
        self.thread.join(timeout=2)

    def request(
        self,
        method: str,
        path: str,
        payload: dict | list | None = None,
        token: str | None = None,
        extra_headers: dict[str, str] | None = None,
        *,
        raw_response: bool = False,
    ):
        body = None if payload is None else json.dumps(payload).encode("utf-8")
        headers = {"Content-Type": "application/json"} if body is not None else {}
        headers.update(extra_headers or {})
        if token:
            headers["Authorization"] = f"Bearer {token}"
        req = urllib.request.Request(self.base + path, data=body, headers=headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=5) as response:
                raw = response.read()
                if raw_response:
                    return response.status, raw, dict(response.headers)
                return response.status, (json.loads(raw) if raw else {})
        except urllib.error.HTTPError as error:
            raw = error.read()
            if raw_response:
                return error.code, raw, dict(error.headers)
            return error.code, (json.loads(raw) if raw else {})

    @staticmethod
    def encrypted_event(marker: str = "opaque-ciphertext") -> dict[str, str]:
        return {
            "id": str(uuid.uuid4()),
            "iv": base64.urlsafe_b64encode(b"0123456789ab").decode().rstrip("="),
            "ciphertext": base64.urlsafe_b64encode(
                marker.encode("utf-8") + b"0123456789abcdef"
            )
            .decode()
            .rstrip("="),
        }

    def test_sessions_list_current_check_renewal_and_named_revocation(self) -> None:
        first_token = self.account["token"]
        first_session_id = self.account["sessionId"]
        self.assertTrue(first_session_id)
        # Timestamps are epoch milliseconds so Android's SessionPolicy and Date() agree.
        self.assertGreater(self.account["expiresAt"], 1_700_000_000_000)

        status, second = self.request(
            "POST",
            "/v1/sessions",
            {"email": "walker@example.net", "password": "correct horse battery"},
        )
        self.assertEqual(200, status)
        second_token = second["token"]
        second_session_id = second["sessionId"]
        self.assertNotEqual(first_session_id, second_session_id)

        status, current = self.request("GET", "/v1/session/current", token=first_token)
        self.assertEqual(200, status)
        self.assertEqual(first_session_id, current["sessionId"])
        self.assertEqual(self.account["accountId"], current["accountId"])

        status, listed = self.request("GET", "/v1/sessions", token=first_token)
        self.assertEqual(200, status)
        self.assertEqual(app.MAX_SESSIONS_PER_ACCOUNT, listed["maxSessions"])
        self.assertEqual(2, len(listed["sessions"]))
        by_id = {entry["id"]: entry for entry in listed["sessions"]}
        self.assertTrue(by_id[first_session_id]["current"])
        self.assertFalse(by_id[second_session_id]["current"])
        self.assertNotIn("token", by_id[first_session_id])

        # Revoking another device's session keeps this device signed in (signedOut=False).
        status, revoked_other = self.request(
            "DELETE", f"/v1/sessions/{second_session_id}", token=first_token
        )
        self.assertEqual(200, status)
        self.assertFalse(revoked_other["signedOut"])
        self.assertEqual(401, self.request("GET", "/v1/session/current", token=second_token)[0])

        # Another account's session id answers 404, indistinguishable from an unknown id.
        _, stranger = self.request(
            "POST",
            "/v1/accounts",
            {"email": "stranger@example.net", "password": "another strong pass"},
        )
        self.assertEqual(
            404,
            self.request(
                "DELETE", f"/v1/sessions/{stranger['sessionId']}", token=first_token
            )[0],
        )

        # Renewing with an empty POST body (what CloudSyncService sends) rotates token + sessionId.
        status, renewed = self.request(
            "POST", "/v1/sessions/current/renew", payload=None, token=first_token
        )
        self.assertEqual(200, status)
        self.assertNotEqual(first_token, renewed["token"])
        self.assertNotEqual(first_session_id, renewed["sessionId"])
        self.assertEqual(401, self.request("GET", "/v1/session/current", token=first_token)[0])
        self.assertEqual(
            200, self.request("GET", "/v1/session/current", token=renewed["token"])[0]
        )

        # Revoking this device's own session id sets signedOut=True.
        status, revoked_self = self.request(
            "DELETE", f"/v1/sessions/{renewed['sessionId']}", token=renewed["token"]
        )
        self.assertEqual(200, status)
        self.assertTrue(revoked_self["signedOut"])

    def test_password_change_enforces_403_400_and_revokes_all_prior_sessions(self) -> None:
        first_token = self.account["token"]
        _, second = self.request(
            "POST",
            "/v1/sessions",
            {"email": "walker@example.net", "password": "correct horse battery"},
        )

        # Wrong current password -> 403 (PasswordChange.WrongCurrentPassword on Android).
        status, _ = self.request(
            "POST",
            "/v1/account/current/password",
            {"currentPassword": "wrong current pass", "newPassword": "fresh horse battery"},
            token=first_token,
        )
        self.assertEqual(403, status)

        # Identical password or out-of-range length -> 400.
        status, same_err = self.request(
            "POST",
            "/v1/account/current/password",
            {
                "currentPassword": "correct horse battery",
                "newPassword": "correct horse battery",
            },
            token=first_token,
        )
        self.assertEqual(400, status)
        self.assertIn("differ", same_err["error"])

        status, short_err = self.request(
            "POST",
            "/v1/account/current/password",
            {"currentPassword": "correct horse battery", "newPassword": "short"},
            token=first_token,
        )
        self.assertEqual(400, status)
        self.assertIn("10 to 128", short_err["error"])

        # Valid change revokes both prior sessions and issues one working token.
        status, changed = self.request(
            "POST",
            "/v1/account/current/password",
            {"currentPassword": "correct horse battery", "newPassword": "fresh horse battery"},
            token=first_token,
        )
        self.assertEqual(200, status)
        self.assertEqual(2, changed["revokedSessions"])
        self.assertTrue(changed["token"])
        self.assertTrue(changed["sessionId"])
        self.assertEqual(401, self.request("GET", "/v1/events", token=first_token)[0])
        self.assertEqual(401, self.request("GET", "/v1/events", token=second["token"])[0])
        self.assertEqual(200, self.request("GET", "/v1/events", token=changed["token"])[0])

    def test_schema_v1_database_upgrades_timestamps_and_session_ids_in_place(self) -> None:
        v1_db = str(Path(self.temp.name) / "legacy-v1.sqlite3")
        with sqlite3.connect(v1_db) as db:
            db.executescript(
                """
                CREATE TABLE accounts (
                    id TEXT PRIMARY KEY,
                    email TEXT NOT NULL UNIQUE,
                    password_salt BLOB NOT NULL,
                    password_hash BLOB NOT NULL,
                    created_at INTEGER NOT NULL
                );
                CREATE TABLE sessions (
                    token_hash BLOB PRIMARY KEY,
                    account_id TEXT NOT NULL,
                    expires_at INTEGER NOT NULL,
                    created_at INTEGER NOT NULL
                );
                CREATE TABLE sync_events (
                    account_id TEXT NOT NULL,
                    sequence INTEGER NOT NULL,
                    event_id TEXT NOT NULL,
                    iv TEXT NOT NULL,
                    ciphertext TEXT NOT NULL,
                    created_at INTEGER NOT NULL,
                    PRIMARY KEY(account_id, sequence)
                );
                CREATE TABLE sync_event_receipts (
                    account_id TEXT NOT NULL,
                    event_id TEXT NOT NULL,
                    iv_hash BLOB NOT NULL,
                    ciphertext_hash BLOB NOT NULL,
                    sequence INTEGER NOT NULL,
                    PRIMARY KEY(account_id, event_id)
                );
                CREATE TABLE sync_snapshots (
                    account_id TEXT PRIMARY KEY,
                    through_sequence INTEGER NOT NULL,
                    snapshot_id TEXT NOT NULL,
                    iv TEXT NOT NULL,
                    ciphertext TEXT NOT NULL,
                    created_at INTEGER NOT NULL
                );
                """
            )
            db.execute(
                "INSERT INTO accounts VALUES ('acc-1', 'v1@example.net', X'00', X'00', 1700000000)"
            )
            db.execute(
                "INSERT INTO sessions VALUES (X'0102030405060708090a0b0c0d0e0f10', 'acc-1', 1900000000, 1700000000)"
            )
            db.commit()

        app.initialize_db(v1_db)
        with app.db_session(v1_db) as db:
            row = db.execute("SELECT session_id, created_at, expires_at FROM sessions").fetchone()
            self.assertEqual("0102030405060708090a0b0c0d0e0f10", row["session_id"])
            self.assertEqual(1_700_000_000_000, row["created_at"])
            self.assertEqual(1_900_000_000_000, row["expires_at"])

    def test_account_stats_reports_authenticated_sync_storage_and_sessions(self) -> None:
        token = self.account["token"]
        self.request(
            "POST",
            "/v1/events",
            {"events": [self.encrypted_event("one"), self.encrypted_event("two")]},
            token=token,
        )
        status, stats = self.request("GET", "/v1/account/stats", token=token)
        self.assertEqual(200, status)
        self.assertEqual(self.account["accountId"], stats["accountId"])
        self.assertEqual(2, stats["retainedEvents"])
        self.assertEqual(2, stats["latestSequence"])
        self.assertEqual(1, stats["activeSessions"])
        self.assertGreater(stats["storageUsedBytes"], 0)
        self.assertEqual(app.MAX_ACCOUNT_SYNC_BYTES, stats["storageQuotaBytes"])
        self.assertEqual(401, self.request("GET", "/v1/account/stats")[0])

    def test_opt_in_app_analytics_enforces_strict_allowlist_and_zero_pii(self) -> None:
        status, accepted = self.request(
            "POST",
            "/v1/analytics",
            {
                "schema": 1,
                "appVersion": "0.1.3",
                "platform": "android",
                "metrics": {
                    "app_launches": 4,
                    "plays_youtube_music": 9,
                    "pins_created": 2,
                    "car_wake_commands": 3,
                },
            },
        )
        self.assertEqual(202, status)
        self.assertEqual(4, accepted["accepted"])
        self.assertEqual(18, accepted["totalEvents"])

        # Reject any unexpected top-level PII field, unknown metric key, boolean, or negative count.
        for bad_payload in (
            {
                "schema": 1,
                "email": "leak@example.net",
                "metrics": {"app_launches": 1},
            },
            {
                "schema": 1,
                "metrics": {"song_title": 1},
            },
            {
                "schema": 1,
                "metrics": {"app_launches": True},
            },
            {
                "schema": 1,
                "metrics": {"app_launches": 0},
            },
            {
                "schema": 1,
                "appVersion": "bad version with spaces",
                "metrics": {"app_launches": 1},
            },
        ):
            status, _ = self.request("POST", "/v1/analytics", bad_payload)
            self.assertEqual(400, status)

    def test_admin_analytics_is_gated_by_token_and_reports_traffic_sync_and_app_rollups(self) -> None:
        token = self.account["token"]
        self.request("POST", "/v1/events", {"events": [self.encrypted_event("alpha")]}, token=token)
        self.request("GET", "/v1/events?after=0&limit=10", token=token)
        self.request(
            "POST",
            "/v1/analytics",
            {
                "schema": 1,
                "appVersion": "0.1.3",
                "platform": "android",
                "metrics": {"mood_mixes": 5, "plays_jellyfin": 7},
            },
        )

        # Unauthenticated or user-session token cannot read /v1/admin/analytics.
        self.assertEqual(401, self.request("GET", "/v1/admin/analytics")[0])
        self.assertEqual(401, self.request("GET", "/v1/admin/analytics", token=token)[0])

        status, report = self.request(
            "GET", "/v1/admin/analytics?hours=24", token=self.ADMIN_TOKEN
        )
        self.assertEqual(200, status)
        self.assertEqual(1, report["storage"]["totalAccounts"])
        self.assertEqual(1, report["storage"]["retainedEvents"])
        self.assertGreaterEqual(report["traffic"]["windowRequests"], 5)
        self.assertGreaterEqual(report["syncActivity"]["registrations"], 1)
        self.assertEqual(1, report["syncActivity"]["eventsAppended"])
        self.assertEqual(1, report["syncActivity"]["eventsRead"])
        app_counts = {row["key"]: row["count"] for row in report["appAnalytics"]["last30Days"]}
        self.assertEqual({"mood_mixes": 5, "plays_jellyfin": 7}, app_counts)

        # Static zero-data HTML dashboard shell has strict CSP and embeds no account email.
        html_status, html_bytes, headers = self.request(
            "GET", "/admin/analytics", raw_response=True
        )
        self.assertEqual(200, html_status)
        html_text = html_bytes.decode("utf-8")
        self.assertIn("Soundtrail Server &amp; App Analytics", html_text)
        self.assertNotIn("walker@example.net", html_text)
        self.assertIn("Content-Security-Policy", headers)

        # HEAD /health succeeds with empty body and security headers.
        head_status, head_bytes, head_headers = self.request(
            "HEAD", "/health", raw_response=True
        )
        self.assertEqual(200, head_status)
        self.assertEqual(b"", head_bytes)
        self.assertEqual("DENY", head_headers.get("X-Frame-Options"))

    def test_admin_endpoints_fail_closed_with_503_when_token_is_not_configured(self) -> None:
        unconfigured = app.ThreadingHTTPServer(
            ("127.0.0.1", 0), app.make_handler(self.db_path, admin_token="")
        )
        thread = threading.Thread(target=unconfigured.serve_forever, daemon=True)
        thread.start()
        try:
            url = f"http://127.0.0.1:{unconfigured.server_address[1]}"
            for path in ("/v1/admin/analytics", "/admin/analytics"):
                req = urllib.request.Request(url + path, headers={"Authorization": "Bearer anything"})
                with self.assertRaises(urllib.error.HTTPError) as caught:
                    urllib.request.urlopen(req, timeout=5)
                self.assertEqual(503, caught.exception.code)
        finally:
            unconfigured.shutdown()
            unconfigured.server_close()
            thread.join(timeout=2)

    def test_cli_analytics_and_prune_commands_work_directly_against_sqlite(self) -> None:
        self.recorder.flush()
        analytics.ingest_app_analytics(
            self.db_path,
            {"schema": 1, "appVersion": "0.1.3", "metrics": {"app_launches": 2}},
            now_seconds=1_700_000_000,
        )
        buf = io.StringIO()
        with patch("sys.stdout", buf):
            code = analytics.main(["--db", self.db_path, "--json"])
        self.assertEqual(0, code)
        parsed = json.loads(buf.getvalue())
        self.assertEqual(1, parsed["storage"]["totalAccounts"])

        prune_out = io.StringIO()
        with patch("sys.stdout", prune_out):
            prune_code = server_runner.main(["prune", "--db", self.db_path, "--days", "30"])
        self.assertEqual(0, prune_code)
        self.assertIn("Pruned", prune_out.getvalue())


if __name__ == "__main__":
    unittest.main()
