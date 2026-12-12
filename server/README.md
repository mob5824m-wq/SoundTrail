# Soundtrail self-hosted sync & analytics service

This service provides Soundtrail account sessions, an end-to-end-encrypted sync log with encrypted checkpoints, and privacy-preserving operational + opt-in app usage analytics. Deploy it on infrastructure you control, behind HTTPS.

## What the server can see

For cloud sync, the Android app encrypts each entity event and checkpoint on-device with AES-256-GCM. The server cannot decrypt pins, coordinates, playlist details, automation rules, song links, or the recovery key. It does see account email addresses, salted scrypt password hashes, hashed session metadata (`sessionId`, creation/expiry/last-seen timestamps in epoch milliseconds), event IDs/sequences, ciphertext sizes, client IPs in proxy/server logs, and request timing.

For analytics, the server aggregates **zero-PII hourly rollups** in SQLite (`server_metrics_hourly`, `sync_activity_hourly`, `app_analytics_hourly`) alongside a bounded in-memory latency window for live `p50`/`p95`/`p99` percentiles:

- **Operational & sync metrics** record normalized route templates (unknown 404 paths collapse to `"other"`), HTTP method, status class (`2xx`, `4xx`, `401`, `429`, `5xx`), latency, byte counts, and aggregate sync lifecycle totals (registrations, logins, session renewals, password changes, account deletions, encrypted events appended/read, compactions). No account IDs, email addresses, bearer tokens, or IP addresses are written to any analytics table.
- **Opt-in anonymous app usage counters (`POST /v1/analytics`)** are **off by default** in the Android app. When a listener switches them on in **Settings → Sync & Data**, the app sends unauthenticated batches containing only `schema`, `appVersion`, `platform`, and positive integer deltas from a closed 17-key allowlist (`app_launches`, `plays_youtube_music`, `plays_jellyfin`, `plays_local_audio`, `pins_created`, `pins_edited`, `postcards_shared`, `trails_created`, `walk_mode_sessions`, `mood_mixes`, `assistant_queries`, `car_wake_commands`, `community_playlists_used`, `lyrics_opened`, `sync_runs`, `backups_created`, `searches_run`). Any unexpected field, unknown metric name, free-text string, coordinate, or song ID is rejected with HTTP `400`.

Keep the machine, database volume, TLS proxy, backups, and logs secured. By default each account has a **64 MiB encrypted-storage quota** (`SOUNDTRAIL_ACCOUNT_QUOTA_BYTES`) and up to **10 active sessions** (`SOUNDTRAIL_MAX_SESSIONS`, evicting the oldest session when exceeded). Event rows and retry-receipt metadata are pruned into a client-encrypted checkpoint (up to 8 MiB) during history compaction.

The server applies in-process sliding-window rate limits per client IP (trusting `X-Forwarded-For` only when the direct peer is loopback or private). Keep the API behind a reverse proxy that enforces TLS, body-size limits, and overwrites client-supplied `X-Forwarded-For` headers (see [`Caddyfile.example`](Caddyfile.example)).

## Run natively (no Docker, any OS and CPU)

The server uses only the **Python 3.10+ standard library** (`app.py`, `analytics.py`, `backup.py`, `run.py`). It runs on Linux, macOS, Windows, and BSD across x86-64, ARM64, and other CPUs without Docker or third-party packages.

1. Point a DNS name such as `sync.example.net` at your server.
2. Install Python 3.10 or newer (`python3 --version`, or `py -3 --version` on Windows).
3. Start the service from the `server` folder:

   ```bash
   cd server
   python3 run.py          # Windows: py -3 run.py
   ```

   Other launcher commands:

   - `python3 run.py --setup` — prepares `.venv` without starting the server.
   - `python3 run.py --test` — runs the full server, backup, and analytics test suite.
   - `python3 run.py analytics` — prints a live terminal report of server & opt-in app analytics directly from SQLite (`--hours 168` for 7 days, `--json` for machine-readable output).
   - `python3 run.py prune` — prunes expired sessions and hourly analytics rollups older than `--days N` (default `90`).

4. Put a TLS reverse proxy in front of `127.0.0.1:8080` (for example [`Caddyfile.example`](Caddyfile.example)). Never expose port 8080 directly over plain HTTP.

## Server & App Analytics Dashboard

All server and opt-in app analytics are viewed on the server (there is no analytics viewer inside the Android app):

1. **CLI (over SSH, no admin token required):**

   ```bash
   cd server
   python3 run.py analytics
   python3 run.py analytics --hours 168 --json
   ```

2. **Web dashboard (`/admin/analytics`) & JSON API (`GET /v1/admin/analytics?hours=24`):**
   - Fail-closed by default: returns `503` unless `SOUNDTRAIL_ADMIN_TOKEN` is configured to a secret of **at least 16 characters** (for example `python3 -c 'import secrets; print(secrets.token_urlsafe(32))'`).
   - Open `https://sync.example.net/admin/analytics` in a browser. The HTML shell embeds zero database figures and zero external CDN assets (`Content-Security-Policy: default-src 'none'; ...`); pasting `SOUNDTRAIL_ADMIN_TOKEN` stores it only in tab `sessionStorage` (never in a URL or query parameter) and queries `/v1/admin/analytics` via `Authorization: Bearer <token>`.

## Managed backups

A background thread snapshots the live SQLite WAL database at startup and every 24 hours via SQLite's online backup API, verifies `PRAGMA integrity_check`, writes a `.sha256` sidecar, and prunes older snapshots:

```bash
cd server
python3 run.py backup                 # write and verify a snapshot now
python3 run.py list                   # newest first, with sizes and checksum state
python3 run.py verify                 # verify the newest snapshot
python3 run.py restore NAME --yes     # replace the live database (stop the server first)
```

## Run as a background service (systemd)

Save as `/etc/systemd/system/soundtrail-sync.service`, adjusting `User`, `WorkingDirectory`, paths, and `SOUNDTRAIL_ADMIN_TOKEN`:

```ini
[Unit]
Description=Soundtrail encrypted sync & analytics API
After=network-online.target
Wants=network-online.target

[Service]
User=soundtrail
WorkingDirectory=/opt/soundtrail/server
Environment=SOUNDTRAIL_HOST=127.0.0.1
Environment=PORT=8080
Environment=SOUNDTRAIL_DB=/var/lib/soundtrail/soundtrail.sqlite3
Environment=SOUNDTRAIL_ADMIN_TOKEN=replace-with-32-byte-random-secret
ExecStart=/usr/bin/python3 /opt/soundtrail/server/run.py
Restart=on-failure

[Install]
WantedBy=multi-user.target
```

Then run `sudo systemctl daemon-reload && sudo systemctl enable --now soundtrail-sync`.

## HTTP API

`GET /health` and `HEAD /health` report liveness, SQLite readability, schema version, and uptime (`200` when healthy, `503` if SQLite is unreachable). Application routes live under `/v1`:

- `POST /v1/accounts` — `{ "email": "…", "password": "…" }` → `201 { "accountId", "email", "token", "sessionId", "expiresAt" }`.
- `POST /v1/sessions` — `{ "email": "…", "password": "…" }` → `200 { "accountId", "email", "token", "sessionId", "expiresAt" }`.
- `GET /v1/sessions` — lists active sessions (`id`, `createdAt`, `expiresAt`, `lastSeenAt`, `current`) and `maxSessions` (never tokens).
- `GET /v1/session/current` — returns `{ "accountId", "sessionId", "createdAt", "expiresAt" }` for the bearer token.
- `POST /v1/sessions/current/renew` — atomically replaces the current bearer token and `sessionId` with a fresh 30-day pair.
- `DELETE /v1/sessions/current` — revokes the current bearer session (`{ "signedOut": true }`).
- `DELETE /v1/sessions/<id>` — revokes one session on the caller's account (`{ "revoked": true, "signedOut": <bool> }`, or `404` if absent/foreign).
- `POST /v1/account/current/password` — `{ "currentPassword": "…", "newPassword": "…" }`, verifies current password (`403` if wrong, `400` if invalid/unchanged), revokes all sessions on the account, and returns one fresh `{ "token", "sessionId", "expiresAt", "revokedSessions" }`.
- `DELETE /v1/account/current` — permanently deletes the authenticated account, sessions, encrypted events, receipts, and checkpoint.
- `GET /v1/account/stats` — returns the authenticated account's encrypted storage usage, quota, event count, latest sequence, checkpoint status, and active session count.
- `GET /v1/events?after=<sequence>&limit=<1..500>` — returns ordered encrypted events, cursor metadata, and any needed encrypted checkpoint.
- `POST /v1/events` — `{ "events": [{ "id": "UUID", "iv": "base64url", "ciphertext": "base64url" }] }` (idempotent by event UUID; `507` on quota exhaustion).
- `POST /v1/snapshots` — stores a client-encrypted full-state checkpoint through `throughCursor` and prunes covered event rows.
- `POST /v1/analytics` — ingests unauthenticated, opt-in anonymous app feature counter batches (`202 Accepted`).
- `GET /v1/admin/analytics?hours=<1..8760>` — returns server traffic, live latency percentiles, storage/backup health, sync activity, and aggregated anonymous app counters (requires `Authorization: Bearer <SOUNDTRAIL_ADMIN_TOKEN>`).
- `GET /admin/analytics` — serves the self-contained offline HTML analytics dashboard shell when `SOUNDTRAIL_ADMIN_TOKEN` is configured.

## Configuration

| Variable | Default | Meaning |
| --- | --- | --- |
| `PORT` | `8080` | Listen port. |
| `SOUNDTRAIL_HOST` | `127.0.0.1` | Listen address (keep on loopback behind a TLS reverse proxy). |
| `SOUNDTRAIL_DB` | `server/data/soundtrail.sqlite3` | SQLite database file path. |
| `SOUNDTRAIL_ADMIN_TOKEN` | *(unset — admin disabled)* | Secret (`>= 16` chars) enabling `/admin/analytics` and `/v1/admin/analytics`. |
| `SOUNDTRAIL_ACCOUNT_QUOTA_BYTES` | `67108864` (64 MiB) | Per-account encrypted sync storage limit. |
| `SOUNDTRAIL_MAX_SESSIONS` | `10` | Maximum concurrent active sessions per account. |
| `SOUNDTRAIL_ANALYTICS_RETENTION_DAYS` | `90` | Days of hourly analytics rollups retained by automatic maintenance. |
| `SOUNDTRAIL_BACKUP_DIR` | `<database folder>/backups` | Snapshot folder for managed SQLite backups. |
| `SOUNDTRAIL_BACKUP_INTERVAL_SECONDS` | `86400` | Seconds between automatic snapshots (`0` disables background backups). |
| `SOUNDTRAIL_BACKUP_KEEP` | `7` | Number of verified snapshots kept after pruning. |

## Run the API tests

```bash
python3 run.py --test   # or from repo root: python3 -m unittest discover -s server -v
```
