"""Cloudinary จำลองสำหรับเทสต์อัปโหลดรูปเมนูผ่านหน้าแอดมิน (พอร์ต 11502) — ไม่ยิง Cloudinary จริง.

backend เทสต์ชี้มาที่นี่ด้วย argument (ค่าใน backend/.env ไม่ถูกใช้):
  --app.cloudinary.url=cloudinary://mockkey:mocksecret@mockcloud?upload_prefix=http://localhost:11502
รองรับ Upload API ที่ backend ใช้: image/upload, image/rename, image/destroy (ไม่ตรวจลายเซ็น)
  GET /img/<public_id>        รูปที่อัปโหลด (bytes เดิม)
  GET /__state                {"assets": [...public_id], "calls": [{action, public_id / from / to}]}
  GET /__reset                ล้างทุกอย่าง; ?seed=<public_id> สร้างรูปต้นทางไว้ก่อน (จำลองรูปที่สคริปต์อัปโหลดไว้แล้ว)

    python tests/e2e/mock_cloudinary.py
"""
import json
from email import policy
from email.parser import BytesParser
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

PORT = 11502
ASSETS: dict[str, bytes] = {}
CALLS: list[dict] = []
# PNG 1x1 สีแดง — รูปต้นทางที่ seed ไว้
SEED_PNG = bytes.fromhex("89504e470d0a1a0a0000000d4948445200000001000000010806000000"
                         "1f15c4890000000d49444154789c63f8cfc0f01f0005000201e5b1d3eb0000000049454e44ae426082")


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def _json(self, code: int, body: dict):
        data = json.dumps(body).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def _form(self) -> dict:
        ctype = self.headers.get("Content-Type", "")
        length = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(length)
        if ctype.startswith("multipart/form-data"):
            msg = BytesParser(policy=policy.default).parsebytes(f"Content-Type: {ctype}\r\n\r\n".encode() + raw)
            out = {}
            for part in msg.iter_parts():
                name = part.get_param("name", header="content-disposition")
                data = part.get_payload(decode=True) or b""
                out[name] = data if part.get_filename() or name == "file" else data.decode("utf-8", "replace")
            return out
        return {k: v[0] for k, v in parse_qs(raw.decode()).items()}

    def do_GET(self):
        u = urlparse(self.path)
        if u.path == "/__state":
            return self._json(200, {"assets": sorted(ASSETS), "calls": CALLS})
        if u.path == "/__reset":
            ASSETS.clear()
            CALLS.clear()
            for pid in parse_qs(u.query).get("seed", []):
                ASSETS[pid] = SEED_PNG
            return self._json(200, {"ok": True})
        if u.path.startswith("/img/"):
            pid = u.path[len("/img/"):].rsplit(".", 1)[0]
            data = ASSETS.get(pid)
            if data is None:
                self.send_response(404)
                self.end_headers()
                return
            self.send_response(200)
            self.send_header("Content-Type", "image/png" if data[:4] == b"\x89PNG" else "image/jpeg")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)
            return
        self.send_response(404)
        self.end_headers()

    def do_POST(self):
        parts = urlparse(self.path).path.strip("/").split("/")   # v1_1/<cloud>/image/<action>
        action = parts[-1] if len(parts) >= 4 else ""
        form = self._form()
        if action == "upload":
            pid = str(form.get("public_id"))
            data = form.get("file")
            ASSETS[pid] = data if isinstance(data, bytes) else b""
            version = int(time.time())
            CALLS.append({"action": "upload", "public_id": pid})
            return self._json(200, {"public_id": pid, "version": version, "format": "webp", "resource_type": "image",
                                    "secure_url": f"http://localhost:{PORT}/img/{pid}.webp?v={version}"})
        if action == "rename":
            src, dst = str(form.get("from_public_id")), str(form.get("to_public_id"))
            CALLS.append({"action": "rename", "from": src, "to": dst})
            if src not in ASSETS:
                return self._json(404, {"error": {"message": f"Resource not found - {src}"}})
            ASSETS[dst] = ASSETS.pop(src)
            return self._json(200, {"public_id": dst, "version": int(time.time())})
        if action == "destroy":
            pid = str(form.get("public_id"))
            CALLS.append({"action": "destroy", "public_id": pid})
            return self._json(200, {"result": "ok" if ASSETS.pop(pid, None) is not None else "not found"})
        self._json(404, {"error": {"message": "unknown action"}})


if __name__ == "__main__":
    print(f"mock cloudinary on http://localhost:{PORT}")
    ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
