"""เช็กว่าแชต AI ตอบด้วย LLM จริงไหม (Deploy workflow หลัง smoke test ผ่าน) — แจ้งเท่านั้น ไม่ทำให้ deploy fail

  python tests/smoke/ai_check.py https://kinraidee.tech

- ส่งแชต guest 1 ข้อ (โควตา guest 5/วันต่อ cookie, IP 30/วัน — ใช้ 1 ครั้งต่อการ deploy)
- source=llm → ✅ ลง $GITHUB_STEP_SUMMARY พร้อมเวลา · fallback/template → ::warning:: (โน้ตบุ๊ก/Ollama อาจปิด)
- เรียกไม่ได้ / HTTP ไม่ใช่ 200 → ::warning:: เช่นกัน · exit 0 เสมอ; รอคำตอบไม่เกิน 85 วิ (step จำกัดรวม 90 วิ)
stdlib อย่างเดียว
"""
import http.cookiejar
import json
import os
import sys
import time
import urllib.error
import urllib.request

sys.stdout.reconfigure(encoding="utf-8")

BASE = (sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8080").rstrip("/")
MESSAGE = "ขอเมนูอาหารเย็น 1 เมนู"
GHA = os.environ.get("GITHUB_ACTIONS") == "true"


def report(line, warning=None):
    print(line)
    if warning and GHA:
        print(f"::warning::{warning}")
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as f:
            f.write(f"### แชต AI หลัง deploy\n{line}\n")


def main():
    opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    req = urllib.request.Request(BASE + "/api/recommend/ai/chat", method="POST",
                                 data=json.dumps({"message": MESSAGE, "history": []}).encode("utf-8"),
                                 headers={"Content-Type": "application/json"})
    started = time.monotonic()
    try:
        with opener.open(req, timeout=85) as res:
            r = json.loads(res.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        report(f"⚠️ แชต AI ตอบ HTTP {e.code} ({time.monotonic() - started:.1f} วิ)",
               f"แชต AI ตอบ HTTP {e.code} — ดู log backend (โควตา guest/IP เต็มก็ได้ 429)")
        return
    except Exception as e:  # noqa: BLE001 — ไม่ให้ deploy fail
        report(f"⚠️ เรียกแชต AI ไม่สำเร็จ: {type(e).__name__} ({time.monotonic() - started:.1f} วิ)",
               f"เรียกแชต AI ไม่สำเร็จ: {type(e).__name__}")
        return
    took = time.monotonic() - started
    source = r.get("source")
    menus = ", ".join(x.get("displayName", "?") for x in r.get("recipes") or []) or "-"
    if source == "llm":
        report(f"✅ AI ตอบจริง (source=llm) ใน {took:.1f} วิ — \"{MESSAGE}\" → {menus}")
    else:
        report(f"⚠️ แชต AI ใช้คำตอบสำรอง (source={source}) ใน {took:.1f} วิ — \"{MESSAGE}\" → {menus}",
               f"แชต AI ไม่ได้ตอบด้วย LLM (source={source}) — โน้ตบุ๊ก/Ollama อาจปิดอยู่ หรือ LLM_PROVIDER=none")


if __name__ == "__main__":
    main()
