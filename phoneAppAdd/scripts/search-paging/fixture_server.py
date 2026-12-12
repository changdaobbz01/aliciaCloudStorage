"""Loopback adapter for the real Storage API, with controlled transport failures."""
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
        self.offline = name == "outage"
        self.waiting = False
        self.delivered = False
        self.release = threading.Event()
        self.trace = []


class FixtureServer(ThreadingHTTPServer):
    def __init__(self, report_dir):
        super().__init__(("127.0.0.1", 18787), Handler)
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
            pass  # The app may have cancelled the held request.

    def control(self, action):
        with self.server.lock:
            scenario = self.server.scenario
            if action == "fixture":
                return self.reply(200, self.server.manifest)
            if action == "online":
                scenario.offline = False
            elif action == "release":
                scenario.release.set()
            elif action in {"local", "global", "outage", "late-word", "late-folder", "late-scope", "selection", "grid"}:
                scenario.release.set()
                scenario = self.server.scenario = Scenario(action)
            elif action != "status":
                return self.reply(404, {})
            self.reply(200, dict(waiting=scenario.waiting, delivered=scenario.delivered, trace=scenario.trace))

    def handle_api(self):
        url = urlsplit(self.path)
        if url.path.startswith("/lab/"):
            return self.control(url.path.removeprefix("/lab/"))
        user = dict(id=87, phoneNumber="fixture", nickname="分页验收", role="USER", status="ACTIVE",
                    createdAt="2026-12-12T00:00:00", storageQuotaBytes=1000000000, usedBytes=0,
                    remainingBytes=1000000000, appRoles={})
        if url.path.startswith("/api/identity/auth/"):
            return self.reply(200, dict(token="isolated-device", refreshToken="isolated-refresh", user=user))
        if url.path == "/api/cloud-profile/me":
            return self.reply(200, user)
        if self.command != "GET" or not url.path.startswith("/api/storage/"):
            return self.reply(404, {})

        conn = http.client.HTTPConnection("127.0.0.1", 18786, timeout=15)
        try:
            conn.request("GET", self.path, headers={"Authorization": self.headers.get("Authorization", "")})
            response = conn.getresponse()
            status, body = response.status, response.read()
        finally:
            conn.close()
        query = parse_qs(url.query)
        if status != 200 or url.path != "/api/storage/nodes" or not ({"parentId", "keyword"} & query.keys()):
            return self.reply(status, body)

        folder = int(query.get("parentId", ["0"])[0])
        page = int(query["page"][0])
        with self.server.lock:
            scenario = self.server.scenario
            second = folder == self.server.manifest["a"] and page == 2
            drop = second and scenario.offline
            hold = second and scenario.name.startswith("late-") and not scenario.waiting
            record = dict(mode=scenario.name, folder=folder, keyword=query.get("keyword", [""])[0],
                          recursive=query.get("recursive", ["false"])[0] == "true", page=page,
                          size=int(query["size"][0]), ids=[node["id"] for node in json.loads(body)["items"]],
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
            return self.reply(504, {"message": "Test did not release the delayed response"})
        self.reply(status, body)
        if hold:
            with self.server.lock:
                scenario.delivered = True

    do_GET = do_POST = handle_api
