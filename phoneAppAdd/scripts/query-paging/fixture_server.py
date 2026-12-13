"""Loopback-only transport faults in front of the real isolated Storage API."""
import http.client
import json
import socket
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlsplit

class Scenario:
    def __init__(self, name):
        self.name = name
        self.offline = "outage" in name
        self.waiting = False
        self.delivered = False
        self.release = threading.Event()
        self.trace = []

class FixtureServer(ThreadingHTTPServer):
    daemon_threads = True
    def __init__(self, report_dir):
        super().__init__(("127.0.0.1", 18789), Handler)
        self.manifest = json.loads(Path(__file__).with_name("fixture.json").read_bytes())
        self.history = report_dir / "http-pages.jsonl"
        self.scenario = Scenario("setup")
        self.lock = threading.Lock()

class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def reply(self, status, payload):
        body = payload if isinstance(payload, bytes) else json.dumps(payload).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        try:
            self.wfile.write(body)
        except OSError:
            pass

    def control(self, action):
        with self.server.lock:
            scenario = self.server.scenario
            if action == "fixture":
                return self.reply(200, self.server.manifest)
            if action.startswith("mode/"):
                scenario.release.set()
                scenario = self.server.scenario = Scenario(action.removeprefix("mode/"))
            elif action == "online":
                scenario.offline = False
            elif action == "release":
                scenario.release.set()
            elif action != "status":
                return self.reply(404, {})
            self.reply(200, dict(waiting=scenario.waiting, delivered=scenario.delivered, trace=scenario.trace))

    def handle_api(self):
        url = urlsplit(self.path)
        if url.path.startswith("/lab/"):
            return self.control(url.path.removeprefix("/lab/"))
        user = dict(id=87, phoneNumber="fixture", nickname="查询分页验收", role="USER", status="ACTIVE",
                    createdAt="2026-12-13T00:00:00", storageQuotaBytes=1000000000, usedBytes=0,
                    remainingBytes=1000000000, appRoles={})
        if url.path.startswith("/api/identity/auth/"):
            return self.reply(200, dict(token="isolated-device", refreshToken="isolated-refresh", user=user))
        if url.path == "/api/cloud-profile/me":
            return self.reply(200, user)
        mutations = {"/api/storage/trash/batch/restore", "/api/storage/trash/batch/delete"}
        if not url.path.startswith("/api/storage/") or (self.command != "GET" and url.path not in mutations):
            return self.reply(404, {})
        payload = self.rfile.read(int(self.headers.get("Content-Length", "0")))
        conn = http.client.HTTPConnection("127.0.0.1", 18788, timeout=20)
        try:
            conn.request(self.command, self.path, body=payload,
                         headers={"Authorization": self.headers.get("Authorization", ""), "Content-Type": "application/json"})
            response = conn.getresponse()
            status, body = response.status, response.read()
        finally:
            conn.close()
        query = parse_qs(url.query)
        if status != 200 or url.path not in {"/api/storage/nodes", "/api/storage/trash"}:
            return self.reply(status, body)
        page = int(query["page"][0])
        data = json.loads(body)
        with self.server.lock:
            scenario = self.server.scenario
            drop = page == 2 and scenario.offline
            hold = page == 2 and scenario.name.startswith("late-") and not scenario.waiting
            record = dict(mode=scenario.name, endpoint=url.path,
                          folder=int(query.get("parentId", ["0"])[0]), keyword=query.get("keyword", [""])[0],
                          category=query.get("category", [""])[0], type=query.get("type", [""])[0],
                          recursive=query.get("recursive", ["false"])[0] == "true",
                          sortBy=query.get("sortBy", [""])[0], sortDirection=query.get("sortDirection", [""])[0],
                          page=page, size=int(query["size"][0]), totalItems=data["totalItems"],
                          ids=[node["id"] for node in data["items"]],
                          result="offline" if drop else "held" if hold else "ok")
            scenario.trace.append(record)
            with self.server.history.open("a", encoding="utf-8") as out:
                out.write(json.dumps(record) + "\n")
            if hold:
                scenario.waiting = True
        if drop:
            self.connection.shutdown(socket.SHUT_RDWR)
            return
        if hold and not scenario.release.wait(45):
            return self.reply(504, {"message": "Test did not release delayed response"})
        self.reply(status, body)
        if hold:
            with self.server.lock:
                scenario.delivered = True

    do_GET = do_POST = handle_api
