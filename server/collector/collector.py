#!/usr/bin/env python3
"""Activity-triggered CLIProxyAPI quota collector and browser dashboard.

The collector is intentionally dependency-free. It is the only component that
should read CLIProxyAPI's consuming usage queue.
"""
from __future__ import annotations

import datetime as dt
import json
import os
import re
import sqlite3
import threading
import time
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any
from urllib.error import HTTPError, URLError
from urllib.parse import parse_qs, urlparse
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parent
DEFAULT_DB = ROOT / "data" / "collector.sqlite3"
CODEX_USAGE_URL = "https://chatgpt.com/backend-api/wham/usage"
ANTIGRAVITY_URLS = (
    "https://daily-cloudcode-pa.googleapis.com/v1internal:retrieveUserQuotaSummary",
    "https://daily-cloudcode-pa.sandbox.googleapis.com/v1internal:retrieveUserQuotaSummary",
    "https://cloudcode-pa.googleapis.com/v1internal:retrieveUserQuotaSummary",
)


def now_iso() -> str:
    return dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds")


def number(value: Any) -> float | None:
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


def reset_datetime(value: Any) -> dt.datetime | None:
    """Parse provider ISO timestamps and Unix timestamps into UTC."""
    if value is None or value == "":
        return None
    try:
        if isinstance(value, (int, float)) or (isinstance(value, str) and re.fullmatch(r"\d+(?:\.\d+)?", value.strip())):
            epoch = float(value)
            # Provider APIs may return seconds or milliseconds.
            if epoch > 10_000_000_000:
                epoch /= 1000
            return dt.datetime.fromtimestamp(epoch, dt.timezone.utc)
        parsed = dt.datetime.fromisoformat(str(value).replace("Z", "+00:00"))
        return parsed.replace(tzinfo=dt.timezone.utc) if parsed.tzinfo is None else parsed.astimezone(dt.timezone.utc)
    except (ValueError, OverflowError, OSError):
        return None


class Store:
    def __init__(self, path: str | Path):
        self.path = str(path)
        Path(self.path).parent.mkdir(parents=True, exist_ok=True)
        self.lock = threading.RLock()
        self.db = sqlite3.connect(self.path, check_same_thread=False)
        self.db.row_factory = sqlite3.Row
        self.db.executescript(
            """
            PRAGMA journal_mode=WAL;
            CREATE TABLE IF NOT EXISTS credentials (
              auth_index TEXT PRIMARY KEY, name TEXT, provider TEXT, account_id TEXT,
              project_id TEXT, disabled INTEGER NOT NULL DEFAULT 0, unavailable INTEGER NOT NULL DEFAULT 0,
              raw_json TEXT NOT NULL, updated_at TEXT NOT NULL
            );
            CREATE TABLE IF NOT EXISTS usage_events (
              id INTEGER PRIMARY KEY AUTOINCREMENT, auth_index TEXT, provider TEXT,
              request_id TEXT, event_at TEXT NOT NULL, raw_json TEXT NOT NULL
            );
            CREATE TABLE IF NOT EXISTS counters (
              auth_index TEXT PRIMARY KEY, request_count INTEGER NOT NULL DEFAULT 0,
              last_sample_at TEXT
            );
            CREATE TABLE IF NOT EXISTS quota_samples (
              id INTEGER PRIMARY KEY AUTOINCREMENT, sampled_at TEXT NOT NULL,
              auth_index TEXT NOT NULL, provider TEXT NOT NULL, label TEXT NOT NULL,
              remaining_percent REAL, reset_at TEXT, status TEXT NOT NULL, detail TEXT
            );
            CREATE TABLE IF NOT EXISTS reset_checks (
              auth_index TEXT NOT NULL, label TEXT NOT NULL, reset_at TEXT NOT NULL,
              due_at TEXT NOT NULL, next_attempt_at TEXT, attempts INTEGER NOT NULL DEFAULT 0, completed_at TEXT,
              PRIMARY KEY(auth_index,label,reset_at)
            );
            CREATE INDEX IF NOT EXISTS quota_samples_time ON quota_samples(sampled_at);
            """
        )
        self.db.commit()

    def replace_credentials(self, records: list[dict[str, Any]]) -> None:
        with self.lock:
            for raw in records:
                auth = str(raw.get("auth_index", raw.get("authIndex", ""))).strip()
                if not auth:
                    continue
                self.db.execute(
                    """INSERT INTO credentials(auth_index,name,provider,account_id,project_id,disabled,unavailable,raw_json,updated_at)
                    VALUES(?,?,?,?,?,?,?,?,?) ON CONFLICT(auth_index) DO UPDATE SET
                    name=excluded.name,provider=excluded.provider,account_id=excluded.account_id,
                    project_id=excluded.project_id,disabled=excluded.disabled,unavailable=excluded.unavailable,
                    raw_json=excluded.raw_json,updated_at=excluded.updated_at""",
                    (auth, raw.get("name", ""), provider(raw), raw.get("account_id", raw.get("accountId", "")),
                     raw.get("project_id", raw.get("projectId", "")), int(bool(raw.get("disabled"))),
                     int(bool(raw.get("unavailable"))), json.dumps(raw, separators=(",", ":")), now_iso()),
                )
            self.db.commit()

    def credentials(self) -> dict[str, sqlite3.Row]:
        with self.lock:
            return {r["auth_index"]: r for r in self.db.execute("SELECT * FROM credentials")}

    def add_usage(self, events: list[dict[str, Any]]) -> list[str]:
        touched: list[str] = []
        with self.lock:
            for event in events:
                auth = str(event.get("auth_index", event.get("authIndex", ""))).strip()
                if not auth:
                    continue
                touched.append(auth)
                self.db.execute("INSERT INTO usage_events(auth_index,provider,request_id,event_at,raw_json) VALUES(?,?,?,?,?)",
                                (auth, event.get("provider", ""), event.get("request_id", event.get("requestId", "")),
                                 now_iso(), json.dumps(event, separators=(",", ":"))))
                self.db.execute("INSERT INTO counters(auth_index,request_count) VALUES(?,1) ON CONFLICT(auth_index) DO UPDATE SET request_count=request_count+1", (auth,))
            self.db.commit()
        return touched

    def should_sample(self, auth: str, threshold: int, min_seconds: int) -> bool:
        with self.lock:
            row = self.db.execute("SELECT request_count,last_sample_at FROM counters WHERE auth_index=?", (auth,)).fetchone()
            if not row or row["request_count"] < threshold:
                return False
            if row["last_sample_at"]:
                try:
                    elapsed = dt.datetime.now(dt.timezone.utc) - dt.datetime.fromisoformat(row["last_sample_at"])
                    if elapsed.total_seconds() < min_seconds:
                        return False
                except ValueError:
                    pass
            return True

    def mark_sampled(self, auth: str) -> None:
        with self.lock:
            self.db.execute("UPDATE counters SET request_count=0,last_sample_at=? WHERE auth_index=?", (now_iso(), auth))
            self.db.commit()

    def add_samples(self, auth: str, provider_name: str, samples: list[dict[str, Any]], status: str = "ok", detail: str = "") -> None:
        with self.lock:
            for sample in samples or [{"label": "quota", "remaining_percent": None, "reset_at": None}]:
                reset_at = sample.get("reset_at")
                reset = reset_datetime(reset_at)
                if reset:
                    reset_at = reset.isoformat(timespec="seconds")
                self.db.execute("INSERT INTO quota_samples(sampled_at,auth_index,provider,label,remaining_percent,reset_at,status,detail) VALUES(?,?,?,?,?,?,?,?)",
                                (now_iso(), auth, provider_name, str(sample.get("label", "quota")), sample.get("remaining_percent"), reset_at, status, detail))
                if status == "ok" and reset and reset > dt.datetime.now(dt.timezone.utc):
                    self.db.execute("INSERT OR IGNORE INTO reset_checks(auth_index,label,reset_at,due_at) VALUES(?,?,?,?)",
                                    (auth, str(sample.get("label", "quota")), reset_at,
                                     (reset + dt.timedelta(seconds=int(os.environ.get("RESET_CHECK_DELAY_SECONDS", "60")))).isoformat(timespec="seconds")))
            self.db.commit()

    def due_reset_auths(self) -> list[str]:
        with self.lock:
            now = now_iso()
            rows = self.db.execute("SELECT DISTINCT auth_index FROM reset_checks WHERE completed_at IS NULL AND due_at<=? AND (next_attempt_at IS NULL OR next_attempt_at<=?)", (now, now)).fetchall()
            return [row["auth_index"] for row in rows]

    def complete_due_resets(self, auth: str) -> None:
        with self.lock:
            self.db.execute("UPDATE reset_checks SET completed_at=? WHERE auth_index=? AND completed_at IS NULL AND due_at<=?", (now_iso(), auth, now_iso()))
            self.db.commit()

    def defer_due_reset(self, auth: str) -> None:
        with self.lock:
            retry_at = (dt.datetime.now(dt.timezone.utc) + dt.timedelta(seconds=60)).isoformat(timespec="seconds")
            self.db.execute("UPDATE reset_checks SET attempts=attempts+1,next_attempt_at=? WHERE auth_index=? AND completed_at IS NULL AND due_at<=?", (retry_at, auth, now_iso()))
            self.db.commit()

    def summary(self, days: int = 30) -> dict[str, Any]:
        cutoff = (dt.datetime.now(dt.timezone.utc) - dt.timedelta(days=days)).isoformat()
        with self.lock:
            creds = [dict(r) for r in self.db.execute("SELECT auth_index,name,provider,account_id,disabled,unavailable,updated_at FROM credentials ORDER BY provider,name,auth_index")]
            samples = [dict(r) for r in self.db.execute("SELECT sampled_at,auth_index,provider,label,remaining_percent,reset_at,status,detail FROM quota_samples WHERE sampled_at>=? ORDER BY sampled_at", (cutoff,))]
            usage = self.db.execute("SELECT COUNT(*) AS total, MAX(event_at) AS last FROM usage_events").fetchone()
        return {"generated_at": now_iso(), "credentials": creds, "samples": samples, "usage": {"events": usage["total"], "last_event_at": usage["last"]}}


def provider(raw: dict[str, Any]) -> str:
    value = str(raw.get("provider", raw.get("type", "unknown"))).lower()
    if "antigravity" in value:
        return "antigravity"
    if "codex" in value or "openai" in value:
        return "codex"
    return value or "unknown"


class CPAClient:
    def __init__(self, base_url: str, key: str, timeout: int = 15):
        self.base = base_url.rstrip("/")
        self.key = key
        self.timeout = timeout

    def request(self, method: str, path: str, body: dict[str, Any] | None = None) -> Any:
        data = json.dumps(body).encode() if body is not None else None
        req = Request(self.base + path, data=data, method=method, headers={"Authorization": "Bearer " + self.key, "Accept": "application/json", "Content-Type": "application/json"})
        with urlopen(req, timeout=self.timeout) as response:
            return json.loads(response.read().decode() or "null")

    def credentials(self) -> list[dict[str, Any]]:
        result = self.request("GET", "/v8/management/credentials")
        if isinstance(result, list):
            return result
        return result.get("credentials", result.get("files", result.get("data", []))) if isinstance(result, dict) else []

    def usage_queue(self, count: int) -> list[dict[str, Any]]:
        result = self.request("GET", f"/v8/management/observability/usage/queue?count={count}")
        return result if isinstance(result, list) else []

    def api_call(self, auth_index: str, method: str, url: str, headers: dict[str, str], data: str | None = None) -> dict[str, Any]:
        body: dict[str, Any] = {"auth_index": auth_index, "method": method, "url": url, "header": headers}
        if data is not None:
            body["data"] = data
        result = self.request("POST", "/v8/management/requests/api-call", body)
        return result if isinstance(result, dict) else {}


def unwrap_body(outer: dict[str, Any]) -> dict[str, Any] | None:
    if outer.get("status_code") != 200:
        return None
    body = outer.get("body")
    if isinstance(body, str):
        try:
            body = json.loads(body)
        except json.JSONDecodeError:
            return None
    return body if isinstance(body, dict) else None


def codex_samples(client: CPAClient, auth: str, account_id: str | None) -> tuple[list[dict[str, Any]], str]:
    headers = {"Authorization": "Bearer $TOKEN$"}
    if account_id:
        headers["ChatGPT-Account-Id"] = account_id
    root = unwrap_body(client.api_call(auth, "GET", CODEX_USAGE_URL, headers))
    if not root:
        return [], "provider quota response unavailable"
    limits = root.get("rate_limit", root)
    result = []
    for field, label in (("primary_window", "5-hour"), ("secondary_window", "weekly")):
        window = limits.get(field) if isinstance(limits, dict) else None
        used = number(window.get("used_percent")) if isinstance(window, dict) else None
        if used is not None:
            result.append({"label": label, "remaining_percent": max(0, min(100, 100 - used)), "reset_at": window.get("reset_at")})
    return result, "" if result else "quota fields unavailable"


def antigravity_samples(client: CPAClient, auth: str, project_id: str | None) -> tuple[list[dict[str, Any]], str]:
    if not project_id:
        return [], "project id unavailable"
    for url in ANTIGRAVITY_URLS:
        outer = client.api_call(auth, "POST", url, {"Authorization": "Bearer $TOKEN$", "Content-Type": "application/json", "User-Agent": "antigravity/hub/2.23.0 darwin/arm64"}, json.dumps({"project": project_id}))
        root = unwrap_body(outer)
        if not root:
            continue
        result = []
        for group in root.get("groups", []):
            group_id = group.get("displayName", group.get("id", group.get("name", "")))
            for bucket in group.get("buckets", []):
                bucket_id = bucket.get("bucketId", bucket.get("id", bucket.get("modelId", "")))
                if not str(bucket_id).lower().startswith(("gemini-", "gemini_")):
                    continue
                fraction = number(bucket.get("remainingFraction"))
                result.append({"label": f"{group_id} · {bucket_id}".strip(" ·"), "remaining_percent": fraction * 100 if fraction is not None and 0 <= fraction <= 1 else None, "reset_at": bucket.get("resetTime", bucket.get("reset_time"))})
        if result:
            return result, ""
    return [], "Gemini quota groups unavailable or response was partial"


class Collector:
    def __init__(self, client: CPAClient, store: Store, threshold: int, interval: int, min_sample_seconds: int):
        self.client, self.store = client, store
        self.threshold, self.interval, self.min_sample_seconds = threshold, interval, min_sample_seconds
        self.last_credentials = 0.0

    def poll_once(self) -> dict[str, Any]:
        if time.time() - self.last_credentials >= 60:
            self.store.replace_credentials(self.client.credentials())
            self.last_credentials = time.time()
        events = self.client.usage_queue(200)
        touched = self.store.add_usage(events)
        credentials = self.store.credentials()
        sampled = 0
        for auth in set(touched):
            if not self.store.should_sample(auth, self.threshold, self.min_sample_seconds):
                continue
            row = credentials.get(auth)
            if not row or row["disabled"] or row["unavailable"]:
                self.store.mark_sampled(auth)
                continue
            p = row["provider"]
            try:
                if p == "codex":
                    samples, detail = codex_samples(self.client, auth, row["account_id"])
                elif p == "antigravity":
                    samples, detail = antigravity_samples(self.client, auth, row["project_id"])
                else:
                    samples, detail = [], "provider quota adapter unavailable"
                self.store.add_samples(auth, p, samples, "ok" if samples else "unavailable", detail)
            except (HTTPError, URLError, TimeoutError, ValueError) as exc:
                self.store.add_samples(auth, p, [], "error", type(exc).__name__)
            self.store.mark_sampled(auth)
            sampled += 1
        reset_sampled = 0
        for auth in self.store.due_reset_auths():
            row = credentials.get(auth)
            if not row or row["disabled"] or row["unavailable"]:
                # Leave checks pending while an account is unavailable so a later poll retries.
                continue
            try:
                samples, detail = self.fetch_quota(row, auth)
                self.store.add_samples(auth, row["provider"], samples, "ok" if samples else "unavailable", detail)
                if samples:
                    self.store.complete_due_resets(auth)
                    reset_sampled += 1
            except (HTTPError, URLError, TimeoutError, ValueError) as exc:
                self.store.add_samples(auth, row["provider"], [], "error", type(exc).__name__)
                self.store.defer_due_reset(auth)
            else:
                if not samples:
                    self.store.defer_due_reset(auth)
        return {"events": len(events), "accounts_sampled": sampled, "reset_accounts_sampled": reset_sampled}

    def fetch_quota(self, row: sqlite3.Row, auth: str) -> tuple[list[dict[str, Any]], str]:
        p = row["provider"]
        if p == "codex":
            return codex_samples(self.client, auth, row["account_id"])
        if p == "antigravity":
            return antigravity_samples(self.client, auth, row["project_id"])
        return [], "provider quota adapter unavailable"

    def run(self) -> None:
        while True:
            try:
                self.poll_once()
            except (HTTPError, URLError, TimeoutError, ValueError) as exc:
                print(f"collector poll failed: {type(exc).__name__}", flush=True)
            time.sleep(self.interval)


DASHBOARD = (ROOT / "dashboard.html").read_text()


class Handler(BaseHTTPRequestHandler):
    store: Store
    dashboard_token: str
    management_key: str

    def authorized(self) -> bool:
        if not self.dashboard_token:
            return True
        if self.headers.get("Authorization", "") == "Bearer " + self.dashboard_token or self.headers.get("X-Dashboard-Token", "") == self.dashboard_token:
            return True
        if self.management_key and self.headers.get("Authorization", "") == "Bearer " + self.management_key:
            return True
        cookies = self.headers.get("Cookie", "")
        return any(part.strip() == "dashboard_token=" + self.dashboard_token for part in cookies.split(";"))

    def send_json(self, value: Any, status: int = 200) -> None:
        payload = json.dumps(value).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    def do_GET(self) -> None:
        parsed = urlparse(self.path)
        path = parsed.path
        query_token = parse_qs(parsed.query).get("token", [""])[0]
        query_authorized = path in ("/", "/index.html") and bool(self.dashboard_token) and query_token == self.dashboard_token
        if not self.authorized() and not query_authorized:
            self.send_json({"error": "unauthorized"}, HTTPStatus.UNAUTHORIZED)
            return
        if path in ("/", "/index.html"):
            payload = DASHBOARD.encode()
            self.send_response(200); self.send_header("Content-Type", "text/html; charset=utf-8"); self.send_header("Content-Length", str(len(payload)))
            if self.dashboard_token and query_token == self.dashboard_token:
                self.send_header("Set-Cookie", "dashboard_token=" + self.dashboard_token + "; HttpOnly; SameSite=Strict; Path=/")
            self.end_headers(); self.wfile.write(payload)
        elif path == "/api/summary":
            self.send_json(self.store.summary())
        elif path == "/healthz":
            self.send_json({"ok": True, "generated_at": now_iso()})
        else:
            self.send_json({"error": "not found"}, HTTPStatus.NOT_FOUND)

    def log_message(self, *_: Any) -> None:
        return


def main() -> None:
    base = os.environ.get("CPA_BASE_URL", "http://127.0.0.1:8317")
    key = os.environ.get("CPA_MANAGEMENT_KEY", "")
    if not key:
        raise SystemExit("CPA_MANAGEMENT_KEY is required")
    db = os.environ.get("COLLECTOR_DB", str(DEFAULT_DB))
    client = CPAClient(base, key)
    store = Store(db)
    collector = Collector(client, store, int(os.environ.get("REQUEST_THRESHOLD", "10")), int(os.environ.get("POLL_INTERVAL_SECONDS", "15")), int(os.environ.get("MIN_SAMPLE_SECONDS", "60")))
    threading.Thread(target=collector.run, daemon=True, name="quota-collector").start()
    host, port = os.environ.get("DASHBOARD_HOST", "127.0.0.1"), int(os.environ.get("DASHBOARD_PORT", "8787"))
    Handler.store = store; Handler.dashboard_token = os.environ.get("DASHBOARD_TOKEN", ""); Handler.management_key = key
    print(f"dashboard listening on http://{host}:{port}", flush=True)
    ThreadingHTTPServer((host, port), Handler).serve_forever()


if __name__ == "__main__":
    main()
