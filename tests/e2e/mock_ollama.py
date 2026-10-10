"""Ollama จำลองสำหรับเทสต์ (พอร์ต 11501): /api/chat ตอบ JSON {advice} คงที่หลังหน่วง DELAY วิ, /api/generate = warm-up.
โหมดปรับได้ระหว่างรัน: GET /__mode?delay=3&fail=0  (fail=1 → HTTP 500)"""
import json, sys, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs

STATE = {"delay": 2.5, "fail": False, "chat_calls": 0, "warmups": 0, "last_body": None}
ADVICE = "วันนี้คุณควรเพิ่มผักและผลไม้ในมื้อถัดไป และลดเครื่องดื่มหวานลง เพื่อให้ได้รับวิตามินและเกลือแร่ครบถ้วนในระยะยาว"


class H(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def _json(self, code, obj):
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        u = urlparse(self.path)
        if u.path == "/__mode":
            q = parse_qs(u.query)
            if "delay" in q: STATE["delay"] = float(q["delay"][0])
            if "fail" in q: STATE["fail"] = q["fail"][0] == "1"
            return self._json(200, {k: v for k, v in STATE.items() if k != "last_body"})
        if u.path == "/__last":
            return self._json(200, STATE["last_body"] or {})
        self._json(200, {"models": [{"name": "mock"}]})

    def do_POST(self):
        n = int(self.headers.get("Content-Length", 0))
        body = json.loads(self.rfile.read(n) or b"{}")
        if self.path == "/api/generate":
            STATE["warmups"] += 1
            return self._json(200, {"done": True})
        if self.path == "/api/chat":
            STATE["chat_calls"] += 1
            STATE["last_body"] = body
            time.sleep(STATE["delay"])
            if STATE["fail"]:
                return self._json(500, {"error": "mock failure"})
            content = json.dumps({"advice": ADVICE}, ensure_ascii=False)
            fmt = json.dumps(body.get("format", {}))
            if '"reply"' in fmt and "recipeIds" not in fmt:   # แชต AI หลายมื้อ: เมนูเลือกโดยโค้ดแล้ว — เขียนข้อความอย่างเดียว
                p = json.loads(body["messages"][1]["content"])
                meals = [m["มื้อ"] for m in p.get("เมนูที่เลือกแล้ว", [])]
                content = json.dumps({"reply": "แนะนำเมนู" + " ".join(meals) + "ให้แล้วนะ ลองดูได้เลย"}, ensure_ascii=False)
            elif "recipeIds" in fmt:   # แชตแนะนำเมนู AI
                p = json.loads(body["messages"][1]["content"])
                if "เรื่องตลก" in p.get("คำขอ", ""):
                    content = json.dumps({"offTopic": True, "recipeIds": [],
                                          "reply": "ขอโทษนะ ช่วยแนะนำได้เฉพาะเมนูอาหาร ลองถามว่าอยากกินอะไรเผ็ดๆ ดูนะ"}, ensure_ascii=False)
                else:
                    n = p["จำนวนที่ต้องเลือก"]
                    ids = list(p.get("ต้องเลือก id เหล่านี้ด้วย", []))
                    for i in range(1, len(p["ตัวเลือก"]) + 1):
                        if len(ids) < n and i not in ids:
                            ids.append(i)
                    content = json.dumps({"offTopic": False, "recipeIds": ids,
                                          "reply": "ลองเมนูนี้ดูนะ น่าจะถูกใจ" if n == 1 else f"ลอง {n} เมนูนี้ดูนะ คละแบบให้แล้ว"},
                                         ensure_ascii=False)
            return self._json(200, {"model": body.get("model"), "done": True,
                                    "message": {"role": "assistant", "content": content}})
        self._json(404, {})


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 11501
    ThreadingHTTPServer(("127.0.0.1", port), H).serve_forever()
