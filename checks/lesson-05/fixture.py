"""Synthetic replies only. Never tag this service as the course image."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import re
import time

seen = set()


class Fixture(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def do_GET(self):
        self.send_response(200 if self.path == "/health" else 404)
        self.end_headers()

    def do_POST(self):
        data = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        if self.path != "/score" or set(data) != {"resume_text", "vacancy_text"}:
            self.send_error(400)
            return
        cid = self.headers.get("X-Correlation-Id", "probe")
        assert re.fullmatch(r"[a-zA-Z0-9._-]{5,64}", cid)
        case = data["vacancy_text"].split()[0]
        status, body = 200, b'{"score":100}'
        if case == "two":
            body += b'{}'
        elif case == "missing":
            body = b'{"score":null}'
        elif case == "recover" and cid not in seen:
            seen.add(cid)
            status = 503
        print(f"fixture=score correlation_id={cid} planned_status={status}")
        if case == "slow":
            time.sleep(4)
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        try:
            self.wfile.write(body)
        except (BrokenPipeError, ConnectionResetError):
            pass


ThreadingHTTPServer(("", 8090), Fixture).serve_forever()
