"""Controlled HTTP replies for the lesson 04 integration check."""
import json
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


class Fixture(BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200 if self.path == "/health" else 404)
        self.end_headers()

    def do_POST(self):
        body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        if self.path != "/score" or set(body) != {"resume_text", "vacancy_text"}:
            self.send_error(400)
            return
        vacancy = body["vacancy_text"]
        if vacancy == "fixture-slow":
            time.sleep(5)
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.end_headers()
        self.wfile.write(b"{}" if vacancy == "fixture-missing" else b'{"score":0}')


ThreadingHTTPServer(("", 8090), Fixture).serve_forever()
