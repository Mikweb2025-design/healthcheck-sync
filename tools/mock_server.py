#!/usr/bin/env python3
"""Tiny mock of the Health Check ingest endpoint for testing the app without a Nextcloud.

Validates every POST body against docs/android-sync-contract.md (payload v1) and prints a summary.
Usage: tools/mock_server.py [--port 18099] [--token hc_<...>]
Emulator reaches the host at http://10.0.2.2:<port> (the debug build allows that host over http).
Stdlib only. Not for production.
"""
import argparse, json, re, sys, time
from http.server import BaseHTTPRequestHandler, HTTPServer

ISO = re.compile(r"^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(Z|[+-]\d\d:\d\d)$")
DAY = re.compile(r"^\d{4}-\d\d-\d\d$")
MAX_BYTES = 3_000_000
STAGES = {"awake", "light", "deep", "rem", "sleeping", "out_of_bed", "in_bed", "unknown"}
STATS = {"requests": 0, "rows": 0, "errors": 0}


def validate(p):
    errs = []
    def need(c, msg):
        if not c: errs.append(msg)
    need(isinstance(p, dict), "body is not an object")
    if errs: return errs
    need(p.get("v") == 1, "v must be 1")
    dev = p.get("device", {})
    need(isinstance(dev, dict) and 0 < len(str(dev.get("label", ""))) <= 60, "device.label 1..60 chars")
    for k in ("since", "until"):
        need(k not in p or ISO.match(str(p[k])), f"{k} not ISO 8601 with offset")
    rows = 0
    for d in p.get("days", []):
        need(DAY.match(str(d.get("day", ""))), "days[].day format")
        for f in ("restingHr", "hrv", "spo2", "vo2max", "weightKg", "bodyFatPct"):
            need(f not in d or isinstance(d[f], (int, float)), f"days[].{f} number")
        rows += 1
    for name, arr in p.get("hourly", {}).items():
        need(name in ("steps", "distanceM", "activeKcal", "floors"), f"hourly.{name} unknown")
        for b in arr:
            need(ISO.match(str(b.get("t", ""))), f"hourly.{name}.t ISO")
            need(isinstance(b.get("v"), (int, float)) and b["v"] > 0, f"hourly.{name}.v > 0 (no zero buckets)")
            need(ISO.match(str(b.get("t", ""))) and str(b["t"])[14:19] == "00:00", f"hourly.{name}.t must be on the hour")
            rows += 1
    s = p.get("samples", {})
    for h in s.get("heartRate", []):
        need(ISO.match(str(h.get("t", ""))) and 20 <= h.get("bpm", 0) <= 250, "heartRate t/bpm")
        rows += 1
    mins = [h["t"][:16] for h in s.get("heartRate", [])]
    need(len(mins) == len(set(mins)), "heartRate: more than one sample per minute")
    for g in s.get("sleep", []):
        need(ISO.match(str(g.get("start", ""))) and ISO.match(str(g.get("end", ""))) and g.get("stage") in STAGES, "sleep segment")
        rows += 1
    for b in s.get("bloodPressure", []):
        need(60 <= b.get("sys", 0) <= 260 and 30 <= b.get("dia", 0) <= 160, "bloodPressure range")
        rows += 1
    for g in s.get("glucose", []):
        need(("mgdl" in g) or ("mmol" in g), "glucose mgdl|mmol")
        need(g.get("meal") in (None, "fasting", "before_meal", "after_meal", "general"), "glucose meal")
        rows += 1
    for w in s.get("weight", []):
        need(isinstance(w.get("kg"), (int, float)), "weight kg"); rows += 1
    for w in s.get("workouts", []):
        need(ISO.match(str(w.get("start", ""))) and ISO.match(str(w.get("end", ""))) and w.get("type"), "workout fields"); rows += 1
    return errs, rows


class H(BaseHTTPRequestHandler):
    token = None

    def _send(self, code, obj):
        b = json.dumps(obj).encode()
        self.send_response(code); self.send_header("Content-Type", "application/json"); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)

    def _auth(self):
        a = self.headers.get("Authorization", "")
        t = a[7:] if a.lower().startswith("bearer ") else self.headers.get("X-HC-Token", "")
        if not t or (H.token and t != H.token):
            self._send(401, {"error": "unauthorized"}); return False
        return True

    def do_GET(self):
        print(f"GET {self.path} UA={self.headers.get('User-Agent')}", flush=True)
        if self.path.endswith("/apps/healthcheck/api/ingest/ping"):
            if self._auth(): self._send(200, {"ok": True, "v": 1, "server_time": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()), "user_label": "mock"})
        elif self.path == "/stats": self._send(200, STATS)
        else: self._send(404, {"error": "not_found"})

    def do_POST(self):
        if not self.path.endswith("/apps/healthcheck/api/ingest"): return self._send(404, {"error": "not_found"})
        if not self._auth(): return
        n = int(self.headers.get("Content-Length", 0))
        if n > MAX_BYTES: return self._send(413, {"error": "too_large"})
        raw = self.rfile.read(n)
        try: p = json.loads(raw)
        except Exception: return self._send(400, {"error": "bad_json"})
        if not isinstance(p, dict) or not p: return self._send(400, {"error": "empty"})
        res = validate(p)
        errs, rows = res if isinstance(res, tuple) else (res, 0)
        STATS["requests"] += 1
        if errs:
            STATS["errors"] += 1
            print("INVALID:", errs[:5], flush=True)
            return self._send(400, {"error": "invalid_payload", "detail": "; ".join(errs[:3])})
        STATS["rows"] += rows
        summary = {k: len(v) for k, v in p.get("hourly", {}).items()} | {"days": len(p.get("days", []))} | {k: len(v) for k, v in p.get("samples", {}).items()}
        print(f"POST ok {len(raw)}B rows={rows} {summary} UA={self.headers.get('User-Agent')} since={p.get('since')} until={p.get('until')}", flush=True)
        self._send(200, {"ok": True, "v": 1, "received": rows, "stored_new": rows, "rejected": 0, "next_sync_hint_s": 21600})

    def log_message(self, *a): pass


if __name__ == "__main__":
    ap = argparse.ArgumentParser(); ap.add_argument("--port", type=int, default=18099); ap.add_argument("--token", default=None)
    a = ap.parse_args(); H.token = a.token
    print(f"mock ingest on :{a.port}", flush=True)
    HTTPServer(("0.0.0.0", a.port), H).serve_forever()
