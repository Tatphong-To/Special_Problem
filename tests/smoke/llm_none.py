"""ตรวจว่า backend ที่ตั้ง LLM_PROVIDER=none ยังตอบ endpoint ที่ใช้ LLM ได้ด้วยข้อความ template (ไม่ 500, ไม่ค้าง)

  python tests/smoke/llm_none.py http://localhost:8080

- ผลวิเคราะห์พฤติกรรมการกิน: สมัคร → ถูกใจ 3 เมนู → POST /api/analyses → รอ DONE → adviceSource = template และมีคำแนะนำ
- แชต AI (guest): คำขอมื้อเดียว + หลายมื้อ → 200, มี reply, source ไม่ใช่ llm
ใช้ stdlib อย่างเดียว (CI ไม่ต้องติดตั้งอะไรเพิ่ม). สร้างบัญชีทดสอบ smoke_<สุ่ม>@example.com ทิ้งไว้ — ใช้กับ DB ที่ทิ้งได้ (CI / ซ้อมในเครื่อง)
"""
import http.cookiejar
import json
import random
import string
import sys
import time
import urllib.error
import urllib.request

sys.stdout.reconfigure(encoding="utf-8")   # console Windows (cp1252) พิมพ์ภาษาไทยไม่ได้
BASE = (sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8080").rstrip("/")
FAILS = []


def check(name, ok, detail=""):
    print(("PASS " if ok else "FAIL ") + name + (f" — {detail}" if detail and not ok else ""))
    if not ok:
        FAILS.append(name)


def call(opener, method, path, body=None, token=None, timeout=90):
    data = None if body is None else json.dumps(body).encode("utf-8")
    req = urllib.request.Request(BASE + path, data=data, method=method)
    if data is not None:
        req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with opener.open(req, timeout=timeout) as res:
            raw = res.read().decode("utf-8")
            return res.status, (json.loads(raw) if raw else None)
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", "replace")
        try:
            return e.code, json.loads(raw)
        except ValueError:
            return e.code, raw[:300]


def password():
    # กฎ backend: 9 ตัว = พิมพ์เล็ก 1, พิมพ์ใหญ่ 1, อักขระพิเศษ 1, ตัวเลข 6
    return "Sm" + "".join(random.choice(string.digits) for _ in range(6)) + "!"


def analysis(opener):
    suffix = "".join(random.choice(string.ascii_lowercase + string.digits) for _ in range(8))
    pw = password()
    st, _ = call(opener, "POST", "/api/auth/register", {
        "username": "smoke" + suffix, "email": f"smoke_{suffix}@example.com",
        "password": pw, "confirmPassword": pw, "rememberMe": False})
    check("register", st == 201, f"HTTP {st}")
    st, login = call(opener, "POST", "/api/auth/login", {"username": "smoke" + suffix, "password": pw})
    check("login", st == 200 and isinstance(login, dict) and login.get("accessToken"), f"HTTP {st}")
    if FAILS:
        return
    token = login["accessToken"]

    st, page = call(opener, "GET", "/api/recipes?size=20")
    items = (page or {}).get("content") or (page or {}).get("items") or []
    check("GET /api/recipes", st == 200 and len(items) >= 3, f"HTTP {st}, {len(items)} items")
    for r in items[:3]:
        st, _ = call(opener, "POST", f"/api/recipes/{r['id']}/like", {"source": "DETAIL"}, token)
        check(f"like {r['id'][:8]}", st in (200, 201, 204), f"HTTP {st}")

    # "วันนี้" ต้องเป็นวันของ backend (Asia/Bangkok — DayMeals.today) ไม่ใช่วันของเครื่องที่รันสคริปต์:
    # runner ของ CI เป็น UTC → 17:00–24:00 UTC วันที่ต่างกัน 1 วัน แล้วถูกใจที่เพิ่งกดไม่อยู่ในวันที่ส่งไป (400 "date")
    st, config = call(opener, "GET", "/api/analyses/config", token=token)
    today = (config or {}).get("today") if isinstance(config, dict) else None
    check("GET /api/analyses/config today", st == 200 and bool(today), f"HTTP {st} {config}")
    if not today:
        return
    st, created = call(opener, "POST", "/api/analyses", {
        "date": today, "weightKg": 60.0, "heightCm": 165.0, "age": 30, "gender": "other",
        # แบบสอบถามบังคับตอบครบ — ชุดเดียวกับ AnalysisControllerTest
        "answers": {"snack": "once", "sweet_drink": "1", "extra_seasoning": "some",
                    "breakfast": "yes", "on_time": "yes", "grazing": "some"}}, token)
    check("POST /api/analyses", st == 201 and isinstance(created, dict) and created.get("id"), f"HTTP {st} {created}")
    if st != 201:
        return
    status = None
    for _ in range(120):   # สูงสุด ~60 วิ — none ไม่เรียก LLM ควรเสร็จในไม่กี่วินาที
        _, s = call(opener, "GET", f"/api/analyses/{created['id']}/status", token=token)
        status = (s or {}).get("status")
        if status in ("DONE", "FAILED"):
            break
        time.sleep(0.5)
    check("analysis DONE", status == "DONE", f"status={status}")
    st, result = call(opener, "GET", f"/api/analyses/{created['id']}", token=token)
    advice = (result or {}).get("advice") or ""
    check("analysis advice from template", st == 200 and (result or {}).get("adviceSource") == "template" and len(advice) > 20,
          f"HTTP {st} adviceSource={(result or {}).get('adviceSource')} advice={len(advice)} chars")


def chat(opener):
    for name, message in (("single meal", "อยากกินอะไรเผ็ด ๆ 2 เมนู"), ("multi meal", "ขอเมนูมื้อเช้ากับมื้อเย็น")):
        started = time.monotonic()
        st, r = call(opener, "POST", "/api/recommend/ai/chat", {"message": message, "history": []})
        took = time.monotonic() - started
        ok = st == 200 and isinstance(r, dict) and (r.get("reply") or "").strip() and r.get("source") != "llm"
        check(f"AI chat {name}", ok, f"HTTP {st} source={(r or {}).get('source') if isinstance(r, dict) else r}")
        check(f"AI chat {name} fast (<10s)", took < 10, f"{took:.1f}s")


def main():
    # cookie jar: แชต guest ใช้ cookie kr_anon
    opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    analysis(opener)
    chat(opener)
    print(f"\n{'OK' if not FAILS else 'FAILED'}: {len(FAILS)} failure(s)")
    sys.exit(1 if FAILS else 0)


if __name__ == "__main__":
    main()
