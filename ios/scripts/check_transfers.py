"""Exercise the production Swift transport against a disposable loopback server."""
import json
import subprocess
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

HERE = Path(__file__).resolve().parent
SIZE = 4 * 1024 * 1024 + 3


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        # Never log the request URL. Signed URLs contain upload capabilities.
        pass

    def reply(self, status, body=b"", **headers):
        bearer = "Bearer sample" if self.path.startswith("/api/v1/") else None
        self.server.test.assertEqual(self.headers.get("Authorization"), bearer)
        self.send_response(status)
        for name, value in headers.items():
            self.send_header(name, value)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if self.path == "/api/v1/models/m/archive":
            self.reply(302, Location="/raw?signature=test")
        elif self.path == "/raw?signature=test":
            self.reply(200, b"download")
        elif self.path == "/api/v1/files/f/content":
            self.reply(302, Location="https://other.invalid/file")
        else:
            self.reply(404)

    def do_OPTIONS(self):
        methods = {"/api/v1/old": "GET, HEAD, OPTIONS", "/api/v1/new": "DELETE, GET, OPTIONS"}
        self.reply(204, Allow=methods[self.path])

    def do_POST(self):
        test = self.server.test
        if self.path == "/api/v1/uploads":
            test.assertTrue(self.headers["Idempotency-Key"])
            body = self.rfile.read(int(self.headers["Content-Length"]))
            test.assertEqual(json.loads(body), dict(libraryId="library", path="example.stl", size=SIZE))
            ticket = dict(id="ticket", uploadUrl=self.server.base + "/upload?signature=test")
            self.reply(201, json.dumps(ticket).encode())
        else:
            test.assertEqual(self.path, "/upload?signature=test")
            test.assertEqual(self.headers["Upload-Length"], str(SIZE))
            self.reply(201, Location="/upload/1?signature=test")

    def do_PATCH(self):
        test = self.server.test
        test.assertEqual(self.path, "/upload/1?signature=test")
        test.assertEqual(self.headers["Tus-Resumable"], "1.0.0")
        test.assertEqual(self.headers["Content-Type"], "application/offset+octet-stream")
        test.assertEqual(int(self.headers["Upload-Offset"]), self.server.offset)
        body = self.rfile.read(int(self.headers["Content-Length"]))
        test.assertEqual(body, b"x" * min(4194304, SIZE - self.server.offset))
        self.server.offset += len(body)
        self.reply(204, **{"Upload-Offset": str(self.server.offset)})


class Transfers(unittest.TestCase):
    def test_signed_transfers(self):
        with tempfile.TemporaryDirectory() as tmp, HTTPServer(("127.0.0.1", 0), Handler) as server:
            runner = Path(tmp) / "check"
            subprocess.run([
                "xcrun", "swiftc", HERE.parent / "Pocket/API.swift",
                HERE / "TransferCheck.swift", "-o", runner,
            ], check=True)
            server.test = self
            server.base = "http://127.0.0.1:" + str(server.server_port)
            server.offset = 0
            source = Path(tmp) / "example.stl"
            source.write_bytes(b"x" * SIZE)
            threading.Thread(target=server.serve_forever, daemon=True).start()
            try:
                subprocess.run([runner, server.base, source], check=True, timeout=30)
                self.assertEqual(server.offset, SIZE)
            finally:
                server.shutdown()


if __name__ == "__main__":
    unittest.main()
