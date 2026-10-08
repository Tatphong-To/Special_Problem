"""proxy ระหว่าง backend ทดสอบ (8082) กับ Ollama (11434) — ใช้เฉพาะการเปรียบเทียบโมเดล (compare/)

backend 8082 ชี้ OLLAMA_BASE_URL มาที่นี่ (127.0.0.1:11502). proxy เปลี่ยนเฉพาะ model / think / options / keep_alive
ของแต่ละคำขอตามเงื่อนไขปัจจุบัน แล้วส่งต่อ Ollama ไม่แก้ messages (system prompt + prompt ที่มีรายการเมนูผู้สมัคร) และ format
บันทึกทุกคำขอ (body ที่ backend ส่งมา + body ที่ส่งต่อจริง + คำตอบดิบเต็มจาก Ollama) ลง raw/llm_calls.jsonl ทันที

ควบคุมด้วย POST /__control {"cond": "C1", "round": 1, "phase": "main", "case": "M1", "rep_key": "..."}
GET /__inflight → {"inflight": n} (ผู้เรียกรอให้เป็น 0 ก่อนส่งข้อความถัดไป — กันคำขอที่ backend หมดเวลาแล้วแต่ Ollama ยังทำอยู่)
GET /__conds → ตารางเงื่อนไข
"""
import json, os, sys, threading, time, urllib.request, urllib.error
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HERE = os.path.dirname(os.path.abspath(__file__))
RAW = os.path.join(HERE, "raw")
OLLAMA = os.environ.get("CMP_OLLAMA", "http://127.0.0.1:11434")
PORT = int(os.environ.get("CMP_PROXY_PORT", "11502"))
LOG = os.path.join(RAW, os.environ.get("CMP_CALL_LOG", "llm_calls.jsonl"))

# ค่าที่ตั้งเท่ากัน (ยืนยันโดยเจ้าของ 2026-10-08) — seed = 1000 + เลขรอบ
EQUAL = {"temperature": 0.3, "num_predict": 400, "top_p": 0.9, "top_k": 40, "presence_penalty": 0, "num_ctx": 8192}

CONDS = {
    # C1: qwen2.5:7b ค่าเท่ากัน — think คงตามที่ backend ส่ง (false) เพราะ qwen2.5 ไม่มีโหมดคิด
    "C1": {"model": "qwen2.5:7b", "think": "keep", "options": "equal", "num_predict": 400},
    # C2: qwen3.5:9b ปิดคิด (ค่าที่ระบบใช้) ค่าเท่ากัน
    "C2": {"model": "qwen3.5:9b", "think": False, "options": "equal", "num_predict": 400},
    # C2b: qwen3.5:9b ปิดคิด ค่าเหมือนระบบจริงทุกอย่าง — ส่ง options ตามที่ backend ส่ง (temperature 0.3, num_predict 400)
    #      ไม่ส่ง top_p/top_k/presence_penalty (ได้ค่าจาก Modelfile), ไม่ส่ง num_ctx, ไม่ส่ง seed
    "C2b": {"model": "qwen3.5:9b", "think": False, "options": "passthrough"},
    # C3a / C3b: qwen3.5:9b เปิดคิด ค่าเท่ากัน ต่างกันที่ num_predict
    "C3a": {"model": "qwen3.5:9b", "think": True, "options": "equal", "num_predict": 400},
    "C3b": {"model": "qwen3.5:9b", "think": True, "options": "equal", "num_predict": 2048},
}

state = {"cond": None, "round": 0, "phase": "idle", "case": None, "rep_key": None}
lock = threading.Lock()
inflight = [0]
seq = [0]


def rewrite(body):
    c = CONDS[state["cond"]]
    out = dict(body)
    out["model"] = c["model"]
    if c["think"] != "keep":
        out["think"] = c["think"]
    out["keep_alive"] = "30m"
    if c["options"] == "equal":
        opts = dict(EQUAL)
        opts["num_predict"] = c["num_predict"]
        opts["seed"] = 1000 + int(state["round"])
        out["options"] = opts
    else:  # passthrough
        out["options"] = dict(body.get("options") or {})
    return out


def write_log(rec):
    with lock:
        with open(LOG, "a", encoding="utf-8") as f:
            f.write(json.dumps(rec, ensure_ascii=False) + "\n")
            f.flush()
            os.fsync(f.fileno())


class H(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def _send(self, code, data, ctype="application/json"):
        b = data if isinstance(data, bytes) else json.dumps(data, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(b)))
        self.end_headers()
        self.wfile.write(b)

    def do_GET(self):
        if self.path == "/__inflight":
            return self._send(200, {"inflight": inflight[0], "state": state})
        if self.path == "/__conds":
            return self._send(200, {"conds": CONDS, "equal": EQUAL})
        # อื่น ๆ (เช่น /api/ps, /api/tags) ส่งต่อตรง ๆ
        try:
            with urllib.request.urlopen(OLLAMA + self.path, timeout=30) as r:
                return self._send(r.status, r.read(), r.headers.get("Content-Type", "application/json"))
        except urllib.error.HTTPError as e:
            return self._send(e.code, e.read())

    def do_POST(self):
        n = int(self.headers.get("Content-Length", "0"))
        raw = self.rfile.read(n)
        if self.path == "/__control":
            upd = json.loads(raw or b"{}")
            with lock:
                if "cond" in upd and upd["cond"] not in CONDS:
                    return self._send(400, {"error": "unknown cond"})
                state.update(upd)
            return self._send(200, {"ok": True, "state": state})
        if self.path not in ("/api/chat", "/api/generate"):
            return self._send(404, {"error": "proxy: path not allowed"})
        if state["cond"] is None:
            return self._send(503, {"error": "proxy: no condition set"})
        body_in = json.loads(raw)
        body_out = rewrite(body_in)
        with lock:
            seq[0] += 1
            call_id = seq[0]
            inflight[0] += 1
            snap = dict(state)
        t0 = time.time()
        rec = {"call_id": call_id, "ts_start": t0, "path": self.path, **{k: snap[k] for k in ("cond", "round", "phase", "case", "rep_key")},
               "in_model": body_in.get("model"), "in_think": body_in.get("think"), "in_options": body_in.get("options"),
               "in_keep_alive": body_in.get("keep_alive"), "out_body": body_out}
        status, resp_bytes, err = None, b"", None
        try:
            req = urllib.request.Request(OLLAMA + self.path, data=json.dumps(body_out, ensure_ascii=False).encode("utf-8"),
                                         headers={"Content-Type": "application/json"}, method="POST")
            with urllib.request.urlopen(req, timeout=900) as r:
                status, resp_bytes = r.status, r.read()
        except urllib.error.HTTPError as e:
            status, resp_bytes, err = e.code, e.read(), f"HTTPError {e.code}"
        except Exception as e:  # noqa: BLE001
            status, err = 599, f"{type(e).__name__}: {e}"
        rec["wall_ms"] = round((time.time() - t0) * 1000, 1)
        rec["status"] = status
        rec["error"] = err
        try:
            rec["response"] = json.loads(resp_bytes) if resp_bytes else None
        except ValueError:
            rec["response_text"] = resp_bytes.decode("utf-8", "replace")
        client_gone = False
        try:
            self._send(status if status and status < 599 else 502, resp_bytes or json.dumps({"error": err}).encode())
        except (ConnectionError, OSError):
            client_gone = True   # backend หมดเวลาแล้วปิดการเชื่อมต่อไปก่อน
        rec["client_gone"] = client_gone
        write_log(rec)
        with lock:
            inflight[0] -= 1


if __name__ == "__main__":
    os.makedirs(RAW, exist_ok=True)
    srv = ThreadingHTTPServer(("127.0.0.1", PORT), H)
    print(f"proxy :{PORT} → {OLLAMA}, log {LOG}", flush=True)
    srv.serve_forever()
