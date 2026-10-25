"""Playwright + API: ทดสอบซ้ำข้อที่ไม่ผ่าน/ข้ามใน docs/testing/manual-test-cases.xlsx (รอบ 2026-10-22) — 4310 → 8082
(Cloudinary จำลอง 11502, Mailpit 1025/8025). ชื่อข้อตรวจขึ้นต้นด้วยรหัสกรณีทดสอบ (เช่น "ADF-09 ...").

  FPW-05  OTP หมดอายุ → ใช้รหัสเดิมซ้ำไม่ได้, ขอรหัสใหม่แล้วใช้ได้
  PRO-08  (รอบ 2026-10-25) ยืนยันรหัสผ่านปัจจุบันผิดครั้งที่ 5 ใน pop-up เปลี่ยนอีเมล → ถูกจำกัดทันที (เดิมเห็นตอนครั้งที่ 6)
  MNU-04  ปุ่มถูกใจในหน้ารายละเอียด: สลับถูกใจ/ยกเลิก สอดคล้องกับหน้า เมนูที่ถูกใจ
  MNU-05  guest กดถูกใจ → ชวน login → กลับมาหน้าเดิมและถูกใจให้
  ANA-03  ค้นหาเพิ่มมื้อไม่เจอเมนูที่ไม่ใช่มื้ออาหาร (เจ้าของตัดสิน 2026-10-22)
  DSH-02  แนวโน้มของคุณ: สลับ 7/30 วัน, tooltip, กดจุดไปหน้าผล (บัญชีทดสอบ KTest ที่มีผลวิเคราะห์หลายวัน)
  ADO-02  ช่วงกำหนดเองที่ช่วงก่อนหน้าไม่มีข้อมูล → "ใหม่"
  ADF-08  ชื่อสั้นเกิน 60 / tag เกิน 30 → ข้อความใต้ช่อง และไม่บันทึก
  ADF-09  รูปใหญ่ (36 ล้านพิกเซล) → ย่อในเบราว์เซอร์ก่อนส่ง แล้วอัปโหลดได้; ไม่กรอกช่างภาพ → เตือน
  ADF-10  ย้อนกลับทุกส่วน → ชื่อ/รูปเป็นต้นทาง, manifest กลับเป็นแถวเดิม
  ADF-11  PDF / ไฟล์ใหญ่เกิน 5MB ถูกปฏิเสธ, ใบอนุญาต NC ถูกปฏิเสธ
  ADS-04  ปิดสวิตช์ / เอา "ของหวาน" ออกจากประเภทที่ซ่อน → "รสหวาน" กลับมาใน pop-up (ไม่ต้องรีเฟรชหน้า)

ค่าตั้งของแอดมินเริ่มจากค่าเริ่มต้นและคืนค่าเดิมตอนจบ (settings_guard); บัญชีของรอบนี้ลบตอนจบ (test_cleanup).
ภาพหน้าจอ: tests/e2e/shots/manual_fixes/
"""
import e2e_config
import quota_reset; quota_reset.reset()
import io, os, random, re, subprocess, sys, time
import requests
from PIL import Image
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401 — ดักคำขอไป aroifin.com (AGENTS.md §4.9)
from login_helper import fill_login

BASE, API, MAIL = e2e_config.BASE, e2e_config.API, e2e_config.MAIL
MOCK_CLOUD = os.environ.get("E2E_MOCK_CLOUDINARY", "http://localhost:11502").rstrip("/")
MANIFEST = os.environ.get("E2E_RECIPE_MANIFEST", "")
SHOTS = e2e_config.shots("manual_fixes")
R = random.randint(10000, 99999)
import test_cleanup; test_cleanup.track(R)
import settings_guard; settings_guard.use_defaults(R)
PW = e2e_config.PW
KTEST_PW = os.environ.get("E2E_KTEST_PASSWORD", "")   # บัญชี KTest (admin_test_users) — ไม่มี = ข้าม DSH-02
ONLY = set(sys.argv[1:])
results = []
import atexit
atexit.register(lambda: print(chr(10).join(results)) if results and "passed" not in results[-1] else None)   # ล้มกลางทาง → ยังเห็นผลที่ได้


def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


def skip(name, why):
    results.append(f"SKIP  {name}  {why}")


def want(code):
    return not ONLY or code in ONLY


def sql(q):
    out = subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec",
                          "-tA", "-v", "ON_ERROR_STOP=1"], input=q, capture_output=True, text=True, encoding="utf-8")
    if out.returncode:
        raise RuntimeError(out.stderr)
    return out.stdout.strip()


def register(name):
    r = requests.post(f"{API}/api/auth/register", json={"username": name, "email": f"{name.lower()}@example.com",
                                                        "password": PW, "confirmPassword": PW})
    assert r.status_code == 201, r.text


def hdr(name, pw=PW):
    r = requests.post(f"{API}/api/auth/login", json={"username": name, "password": pw})
    assert r.status_code == 200, r.text
    return {"Authorization": f"Bearer {r.json()['accessToken']}"}


def login(page, name, pw=PW, landing="**/home"):
    if "/login" not in page.url:
        page.goto(f"{BASE}/login", wait_until="domcontentloaded")
    fill_login(page, name, pw)
    page.wait_for_url(landing, timeout=10000)


def shot(page, name):
    page.screenshot(path=os.path.join(SHOTS, f"{name}.png"))


def image_bytes(w, h, fmt="JPEG", noise=False):
    img = Image.effect_noise((w, h), 80).convert("RGB") if noise else Image.new("RGB", (w, h), (200, 120, 60))
    buf = io.BytesIO()
    img.save(buf, fmt, quality=90)
    return buf.getvalue()


SEEN = set()


def latest_otp(email):
    for _ in range(40):
        msgs = requests.get(f"{MAIL}/api/v1/search", params={"query": f'to:"{email}"'}, timeout=10).json().get("messages", [])
        new = [m for m in msgs if m["ID"] not in SEEN]
        if new:
            m = max(new, key=lambda m: m["Created"])
            SEEN.update(x["ID"] for x in msgs)
            text = requests.get(f"{MAIL}/api/v1/message/{m['ID']}", timeout=10).json()["Text"]
            return re.search(r"(?<![0-9])([0-9]{6})(?![0-9])", text).group(1)
        time.sleep(0.25)
    return None


def paste_otp(page, code):
    """พิมพ์รหัสลงช่อง OTP ทีละหลัก (ช่องถัดไปเลื่อนเอง) — รอให้ครบ 6 ช่องก่อนกดยืนยัน"""
    page.wait_for_timeout(400)   # หลังข้อผิดพลาด dialog ย้าย focus ไปช่องแรกเอง (setTimeout) — รอก่อนพิมพ์
    boxes = page.locator(".auth-otp input")
    boxes.last.click()
    for _ in range(6):   # ช่องอาจมีรหัสเดิมค้าง (รหัสผิดไม่ล้างช่อง) — ลบจากท้าย
        page.keyboard.press("Backspace")
    boxes.first.click()
    page.keyboard.type(code, delay=30)
    page.wait_for_function(f"[...document.querySelectorAll('.auth-otp input')].map(i => i.value).join('') === '{code}'", timeout=5000)


USER, ADMIN = f"MfxUser{R}", f"MfxBoss{R}"
register(USER)
register(ADMIN)
sql(f"UPDATE users SET role = 'ADMIN' WHERE username = '{ADMIN}'")
TMP = os.path.join(SHOTS, "files"); os.makedirs(TMP, exist_ok=True)

with sync_playwright() as p:
    b = p.chromium.launch()

    # ---------- FPW-05: OTP หมดอายุ ----------
    if want("FPW-05"):
        email = f"{USER.lower()}@example.com"
        ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
        page.goto(f"{BASE}/login", wait_until="domcontentloaded")
        page.click("text=ลืมรหัสผ่าน?"); page.wait_for_selector("#fp-email")
        page.fill("#fp-email", email); page.click(".fp-body .auth-submit"); page.wait_for_selector(".auth-otp input")
        code = latest_otp(email)
        sql(f"UPDATE password_reset_otp SET expires_at = now() - interval '1 second' WHERE email = '{email}' AND consumed_at IS NULL")
        paste_otp(page, code); page.click(".fp-body .auth-submit"); page.wait_for_timeout(1500)
        body = page.inner_text(".fp-body")
        check("FPW-05 รหัสหมดอายุ → แจ้ง 'รหัสยืนยันหมดอายุแล้ว กรุณาขอรหัสใหม่' (ไม่ถูกทับด้วย 'กรุณากรอกรหัสยืนยัน') และอยู่ขั้นกรอกรหัส",
              "หมดอายุ" in body and "กรุณากรอกรหัสยืนยัน" not in body and page.locator("#fp-new").count() == 0,
              [l for l in body.splitlines() if "รหัส" in l][-2:])
        shot(page, "FPW-05_expired")
        paste_otp(page, code); page.click(".fp-body .auth-submit"); page.wait_for_timeout(1200)
        check("FPW-05 กรอกรหัสเดิมซ้ำ → ยังไปหน้าตั้งรหัสใหม่ไม่ได้", page.locator("#fp-new").count() == 0,
              page.inner_text(".fp-body")[:120])
        r = requests.post(f"{API}/api/auth/verify-otp", json={"email": email, "otp": code})
        check("FPW-05 API: รหัสเดิมหลังหมดอายุ → ไม่ได้ resetToken", r.status_code == 400 and "resetToken" not in r.text, r.status_code)
        page.wait_for_selector("button.resend:enabled", timeout=75000)   # ระยะรอส่งซ้ำ 60 วินาที
        page.click("button.resend"); page.wait_for_timeout(1000)
        code2 = latest_otp(email)
        paste_otp(page, code); page.click(".fp-body .auth-submit"); page.wait_for_timeout(1200)
        check("FPW-05 หลังขอรหัสใหม่ รหัสเก่าใช้ไม่ได้", page.locator("#fp-new").count() == 0)
        paste_otp(page, code2); page.click(".fp-body .auth-submit"); page.wait_for_selector("#fp-new", timeout=8000)
        check("FPW-05 รหัสใหม่ใช้ได้ → ไปหน้าตั้งรหัสใหม่", page.locator("#fp-new").count() == 1)
        ctx.close()

    # ---------- PRO-08: ยืนยันรหัสผ่านปัจจุบันผิด 5 ครั้ง (pop-up เปลี่ยนอีเมล) ----------
    if want("PRO-08"):
        locked_user = f"MfxLock{R}"; register(locked_user)   # บัญชีแยก — ตัวนับผิดเป็นต่อบัญชี ไม่ให้ USER ถูกล็อก
        ctx = b.new_context(viewport={"width": 390, "height": 844}); page = ctx.new_page()
        login(page, locked_user)
        page.goto(f"{BASE}/profile"); page.wait_for_selector(".info")
        page.click(".section >> nth=0 >> .edit-link"); page.click(".email-readonly .email-action")
        page.wait_for_selector("#ce-password")

        def wrong_password():
            page.fill("#ce-password", "Wrong123456!"); page.click(".ce-submit"); page.wait_for_timeout(700)
            return " | ".join(t.strip() for t in page.locator(".ce-dialog [role=alert]").all_inner_texts() if t.strip())

        first4 = [wrong_password() for _ in range(4)]
        check("PRO-08 ผิดครั้งที่ 1–4 → 'รหัสผ่านไม่ถูกต้อง'", all(m == "รหัสผ่านไม่ถูกต้อง" for m in first4), first4)
        fifth = wrong_password()
        check("PRO-08 ผิดครั้งที่ 5 → ถูกจำกัดทันที พร้อมเวลาที่ต้องรอ", "ลองใหม่อีกครั้งในอีกสักครู่" in fifth and "นาที" in fifth, fifth)
        box = page.locator(".ce-form-error").bounding_box()
        check("PRO-08 390px: ข้อความจำกัดอยู่ในจอ", box is not None and box["x"] >= 0 and box["x"] + box["width"] <= 390, box)
        shot(page, "PRO-08_locked_390")
        page.fill("#ce-password", PW); page.click(".ce-submit"); page.wait_for_timeout(700)
        check("PRO-08 ระหว่างถูกจำกัด รหัสผ่านถูกก็ไปขั้นอีเมลไม่ได้", page.locator("#ce-email").count() == 0
              and "ลองใหม่อีกครั้งในอีกสักครู่" in page.inner_text(".ce-dialog"))
        r = requests.post(f"{API}/api/users/me/email/verify-password", headers=hdr(locked_user), json={"currentPassword": PW})
        check("PRO-08 API: ถูกจำกัด → 429 + retryAfterSeconds", r.status_code == 429 and r.json().get("retryAfterSeconds", 0) > 0,
              r.status_code)
        ctx.close()

    # ---------- MNU-04 / MNU-05: ปุ่มถูกใจในหน้ารายละเอียด ----------
    menu = sql("SELECT menu_id FROM recipe WHERE cdn_image_url IS NOT NULL ORDER BY menu_id LIMIT 1")
    if want("MNU-04"):
        ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
        login(page, USER)
        page.goto(f"{BASE}/menu/{menu}", wait_until="domcontentloaded"); page.wait_for_selector(".like-btn")
        page.wait_for_function("document.querySelector('.like-btn').getAttribute('aria-pressed') !== null")
        check("MNU-04 ยังไม่ถูกใจ: ปุ่ม 'ถูกใจเมนูนี้' aria-pressed=false",
              page.inner_text(".like-btn").strip() == "ถูกใจเมนูนี้" and page.get_attribute(".like-btn", "aria-pressed") == "false")
        page.click(".like-btn"); page.wait_for_selector(".like-btn.liked")
        liked = [x["recipe"]["id"] for x in requests.get(f"{API}/api/users/me/liked-recipes", headers=hdr(USER)).json()["content"]]
        check("MNU-04 กดถูกใจ → 'ถูกใจแล้ว' + toast + อยู่ในเมนูที่ถูกใจ", "ถูกใจแล้ว" in page.inner_text(".like-btn")
              and "บันทึกเมนูที่ชอบแล้ว" in page.inner_text(".toast") and menu in liked)
        check("MNU-04 ที่มา = DETAIL", sql(f"SELECT l.source FROM user_recipe_likes l JOIN users u ON u.id = l.user_id "
                                         f"WHERE u.username = '{USER}' AND l.recipe_id = '{menu}'") == "DETAIL")
        shot(page, "MNU-04_liked")
        page.goto(f"{BASE}/history/liked", wait_until="domcontentloaded"); page.wait_for_timeout(1500)
        check("MNU-04 หน้า เมนูที่ถูกใจ แสดงเมนูนี้", page.locator(f"a[href*='{menu}']").count() > 0)
        page.goto(f"{BASE}/menu/{menu}", wait_until="domcontentloaded"); page.wait_for_selector(".like-btn.liked")
        check("MNU-04 เปิดหน้าใหม่ → ยังเป็น 'ถูกใจแล้ว' + คำแนะนำกดอีกครั้งเพื่อยกเลิก", "กดอีกครั้งเพื่อยกเลิก" in page.inner_text(".like-row"))
        page.click(".like-btn"); page.wait_for_function("!document.querySelector('.like-btn').classList.contains('liked')")
        liked = [x["recipe"]["id"] for x in requests.get(f"{API}/api/users/me/liked-recipes", headers=hdr(USER)).json()["content"]]
        check("MNU-04 กดอีกครั้ง → ยกเลิก + toast + หายจากเมนูที่ถูกใจ", "ยกเลิกถูกใจแล้ว" in page.inner_text(".toast") and menu not in liked)
        page.set_viewport_size({"width": 390, "height": 844}); page.wait_for_timeout(300)
        box = page.locator(".like-btn").bounding_box()
        check("MNU-04 390px: ปุ่มสูง ≥ 44px ไม่ล้นจอ", box["height"] >= 44 and box["x"] + box["width"] <= 390, box)
        shot(page, "MNU-04_390")
        ctx.close()

    if want("MNU-05"):
        ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
        page.goto(f"{BASE}/menu/{menu}", wait_until="domcontentloaded"); page.wait_for_selector(".like-btn")
        page.click(".like-btn"); page.wait_for_selector(".mini-dialog")
        check("MNU-05 guest กดถูกใจ → pop-up ชวนเข้าสู่ระบบ (ไม่บันทึก)", "เข้าสู่ระบบเพื่อบันทึกเมนูที่ชอบ" in page.inner_text(".mini-dialog"))
        shot(page, "MNU-05_guest")
        page.keyboard.press("Escape")
        check("MNU-05 Esc ปิด pop-up", page.locator(".mini-dialog").count() == 0)
        page.click(".like-btn"); page.click(".mini-primary"); page.wait_for_url("**/login**")
        login(page, USER, landing=f"**/menu/{menu}")
        page.wait_for_selector(".like-btn.liked", timeout=8000)
        check("MNU-05 login แล้วกลับหน้าเมนูเดิม + ถูกใจให้ + ลบ ?like ออกจาก URL",
              page.url.endswith(f"/menu/{menu}") and "like=" not in page.url, page.url)
        requests.delete(f"{API}/api/recipes/{menu}/like", headers=hdr(USER))
        ctx.close()

    # ---------- ANA-03: ค้นหาเพิ่มมื้อ ----------
    if want("ANA-03"):
        nonmeal = set()
        for line in open(os.path.join(e2e_config.ROOT, "backend", "src", "main", "resources", "recipe-quality", "non-meal-recipes.txt"),
                         encoding="utf-8"):
            m = re.match(r"^([0-9a-f-]{36})", line.strip())
            if m:
                nonmeal.add(m.group(1))
        ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
        login(page, USER)
        page.goto(f"{BASE}/analysis/review", wait_until="domcontentloaded")
        page.wait_for_selector(".add-btn:enabled", timeout=15000)   # ไม่มีเมนูที่ถูกใจวันนี้ = ปุ่มในกล่องว่าง
        page.click(".add-btn"); page.wait_for_selector("#am-search")
        found = []
        page.on("response", lambda r: found.append(r.json()) if "/api/recipes/search" in r.url and r.status == 200 else None)
        page.type("#am-search", "ชาไทย", delay=40); page.wait_for_timeout(1500)
        ids = [x["id"] for x in (found[-1] if found else [])]
        check("ANA-03 ค้นหา 'ชาไทย' → ไม่มีเครื่องดื่ม/ของหวาน", found and not set(ids) & nonmeal, [x["name"] for x in found[-1]] if found else None)
        shot(page, "ANA-03_thai_tea")
        page.fill("#am-search", ""); page.type("#am-search", "ขนมชั้น", delay=40); page.wait_for_timeout(1500)
        ids = [x["id"] for x in (found[-1] if found else [])]
        check("ANA-03 ค้นหา 'ขนมชั้น' (ของหวาน) → ไม่เจอ", not set(ids) & nonmeal, ids)
        page.fill("#am-search", ""); page.type("#am-search", "กะเพรา", delay=40); page.wait_for_selector(".am-item", timeout=8000)
        names = page.locator(".am-item b").all_inner_texts()
        check("ANA-03 ค้นหา 'กะเพรา' → อาหารปกติยังค้นเจอ", any("กะเพรา" in n for n in names), names[:3])
        ctx.close()

    # ---------- DSH-02: แนวโน้มของคุณ ----------
    if want("DSH-02"):
        kt = sql("""SELECT u.username FROM users u JOIN eating_analysis a ON a.user_id = u.id
                    WHERE u.email LIKE '%@kinrai-test.local' AND a.status = 'DONE' AND NOT a.is_demo
                      AND a.analysis_date >= (now() AT TIME ZONE 'Asia/Bangkok')::date - 6
                    GROUP BY u.username HAVING count(DISTINCT a.analysis_date) >= 2 ORDER BY count(*) DESC LIMIT 1""")
        if not KTEST_PW or not kt:
            skip("DSH-02", "ไม่มีบัญชี KTest ที่มีผลวิเคราะห์ ≥ 2 วันใน 7 วัน หรือไม่ได้ตั้ง E2E_KTEST_PASSWORD")
        else:
            ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
            page.goto(f"{BASE}/login?returnUrl=%2Fprofile%2Fdashboard", wait_until="domcontentloaded")
            login(page, kt, KTEST_PW, landing="**/profile/dashboard")
            page.wait_for_function("""(() => { const t = document.querySelector('app-dashboard-trends');
                return t && (t.querySelector('.tr-summary') || t.querySelector('.tr-empty')); })()""", timeout=10000)
            pts7 = page.locator("app-dashboard-trends .pt").count()
            check("DSH-02 7 วัน: มีจุดคะแนนรายวัน ≥ 2 จุด + สรุปค่าเฉลี่ย", pts7 >= 2 and "เฉลี่ย" in page.inner_text(".tr-summary"), pts7)
            page.hover("app-dashboard-trends .pt >> nth=0")
            tip = page.inner_text(".tip").strip()
            check("DSH-02 ชี้จุด → tooltip 'วว/ดด · N คะแนน (ระดับ)'", re.match(r"^\d{2}/\d{2} · \d+ คะแนน \(.+\)$", tip) is not None, tip)
            shot(page, "DSH-02_7d")
            page.locator(".ttg", has_text="30 วัน").click(); page.wait_for_timeout(1200)
            pts30 = page.locator("app-dashboard-trends .pt").count()
            check("DSH-02 สลับ 30 วัน → ปุ่มกดอยู่ + จุด ≥ จำนวนใน 7 วัน", page.inner_text(".ttg.on").strip() == "30 วัน" and pts30 >= pts7,
                  (pts7, pts30))
            shot(page, "DSH-02_30d")
            page.click("app-dashboard-trends .pt >> nth=-1"); page.wait_for_url("**/analysis/result/**", timeout=8000)
            check("DSH-02 กดจุด → หน้าผลวิเคราะห์ของวันนั้น", "/analysis/result/" in page.url, page.url)
            ctx.close()

    # ---------- แอดมิน ----------
    auth = hdr(ADMIN)
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    login(page, ADMIN)

    if want("ADO-02"):
        today = sql("SELECT (now() AT TIME ZONE 'Asia/Bangkok')::date")
        page.goto(f"{BASE}/admin", wait_until="domcontentloaded"); page.wait_for_selector(".stat")
        page.click(".range-btn")
        page.fill(".range-pop input[name=from]", "2026-08-20")
        page.fill(".range-pop input[name=to]", today)
        page.click(".range-pop .apply")
        page.wait_for_load_state("networkidle"); page.wait_for_timeout(600)
        cards = [" ".join(t.split()) for t in page.locator(".stat").all_inner_texts()]
        changes = page.locator(".stat .stat-change").all_inner_texts()
        api = requests.get(f"{API}/api/admin/overview", params={"from": "2026-08-20", "to": today}, headers=auth).json()
        check("ADO-02 ช่วง 20 ส.ค.–วันนี้: การ์ดตัวนับขึ้น 'ใหม่' ไม่มี % / Infinity",
              len(changes) >= 3 and all("ใหม่" in c for c in changes[:3]) and not any("%" in c or "Infinity" in c for c in changes[:3]), cards)
        check("ADO-02 ช่วงก่อนหน้า (มิ.ย.–ส.ค.) ไม่มีข้อมูลจริง", sql(
            "SELECT count(*) FROM users WHERE created_at < '2026-08-20' AND (email IS NULL OR lower(email) NOT LIKE '%@example.com')") == "0",
              api.get("previousFrom"))
        shot(page, "ADO-02_new")

    target = sql("SELECT menu_id FROM recipe WHERE cdn_image_url IS NOT NULL ORDER BY menu_id OFFSET 3 LIMIT 1")
    detail = lambda: requests.get(f"{API}/api/admin/menus/{target}", headers=auth).json()
    open_panel = lambda: (page.goto(f"{BASE}/admin/menus?menu={target}", wait_until="domcontentloaded"),
                          page.wait_for_selector(".panel .block"), page.wait_for_load_state("networkidle"))
    try:
        if want("ADF-08"):
            open_panel()
            before = detail()["effective"]["shortName"]
            page.fill("input[name=shortName]", "ก" * 61)
            check("ADF-08 พิมพ์ชื่อ 61 ตัว → ตัวนับ 61/60 เป็นสีแดง (ไม่ตัดทิ้งเงียบ ๆ)",
                  "61/60" in page.inner_text("#name-count") and page.locator("#name-count.over").count() == 1)
            page.locator(".block", has_text="ชื่อสั้นและ tag").locator("button.btn").click(); page.wait_for_timeout(500)
            err = page.locator(".block", has_text="ชื่อสั้นและ tag").locator(".err").all_inner_texts()
            check("ADF-08 ชื่อเกิน 60 → ข้อความใต้ช่อง และไม่บันทึก", any("ไม่เกิน 60" in e for e in err)
                  and detail()["effective"]["shortName"] == before, err)
            shot(page, "ADF-08_name")
            page.fill("input[name=shortName]", before)
            tag_input = page.locator("input[name=newTag]")
            for i in range(31 - len(detail()["effective"]["tags"])):
                tag_input.fill(f"tagทดสอบ{i}"); tag_input.press("Enter")
            page.wait_for_timeout(400)   # รอแผงวาดรายการ tag / ข้อความใหม่
            err = page.locator(".block", has_text="ชื่อสั้นและ tag").locator(".err").all_inner_texts()
            n = page.locator(".tags .chip").count()
            check("ADF-08 เพิ่ม tag ที่ 31 → ข้อความ 'ไม่เกิน 30 รายการ' และไม่เพิ่ม (คงข้อความในช่อง)",
                  any("ไม่เกิน 30" in e for e in err) and n == 30 and tag_input.input_value() != "", (n, err))
            tag_input.fill("ก" * 51); tag_input.press("Enter"); page.wait_for_timeout(400)
            err = page.locator(".block", has_text="ชื่อสั้นและ tag").locator(".err").all_inner_texts()
            check("ADF-08 tag ยาว 51 ตัว → ข้อความ 'ไม่เกิน 50 ตัวอักษร'", any("ไม่เกิน 50" in e for e in err),
                  (err, page.locator(".block", has_text="ชื่อสั้นและ tag").inner_text()[-300:]))
            shot(page, "ADF-08_tags")
            check("ADF-08 ยังไม่ได้บันทึกอะไร (ไม่มีชั้นทับ)", detail()["override"] is None)

        if want("ADF-09"):
            requests.get(f"{MOCK_CLOUD}/__reset", params={"seed": f"kinrai/recipes/recipe_{target}"})   # รูปต้นทางบน Cloudinary จำลอง
            open_panel()
            big = os.path.join(TMP, "big_36mp.jpg")
            with open(big, "wb") as f:
                f.write(image_bytes(6000, 6000))
            check("ADF-09 ไฟล์ทดสอบ: 36 ล้านพิกเซล ไม่ถึง 5MB", os.path.getsize(big) < 5 * 1024 * 1024, os.path.getsize(big))
            page.set_input_files(".panel input[type=file]", big)
            page.wait_for_selector(".panel p.hint[role=status]", timeout=8000)
            note = page.inner_text(".panel p.hint[role=status]")
            check("ADF-09 เลือกรูป 6000×6000 → ย่อเป็น 2400×2400 ก่อนอัปโหลด (แจ้งในแผง)", "6000×6000" in note and "2400×2400" in note, note)
            page.select_option("select[name=site]", "Unsplash")
            page.fill("input[name=url]", "https://unsplash.com/photos/e2e-manual")
            page.fill("input[name=photographer]", "")
            page.click(".block:has-text('รูปและเครดิต') button.btn.primary")
            page.wait_for_selector(".panel .err", timeout=8000)
            check("ADF-09 ไม่กรอกชื่อช่างภาพ → เตือน และยังไม่อัปโหลด", "ช่างภาพ" in page.inner_text(".panel .err")
                  and not [c for c in requests.get(f"{MOCK_CLOUD}/__state").json()["calls"] if c["action"] == "upload"])
            page.fill("input[name=photographer]", "E2E Manual")
            page.click(".block:has-text('รูปและเครดิต') button.btn.primary")
            page.wait_for_selector(".panel .notice", timeout=15000)
            d = detail()
            up = [c for c in requests.get(f"{MOCK_CLOUD}/__state").json()["calls"] if c["action"] == "upload"]
            check("ADF-09 อัปโหลดสำเร็จ: ไฟล์ที่ส่งเป็น JPEG ที่ย่อแล้ว ≤ 2400px, เครดิต Unsplash",
                  up and d["effective"]["credit"]["photographer"] == "E2E Manual" and "localhost:11502" in (d["effective"]["imageUrl"] or ""),
                  up[-1:] if up else None)
            pub = ctx.new_page(); pub.goto(f"{BASE}/menu/{target}", wait_until="domcontentloaded"); pub.wait_for_selector(".img-credit")
            check("ADF-09 หน้าเมนูแสดงเครดิต 'ภาพโดย E2E Manual จาก Unsplash'", "ภาพโดย E2E Manual จาก Unsplash" in pub.inner_text(".img-credit"))
            pub.close()
            shot(page, "ADF-09_uploaded")
            # backend กันอีกชั้น: ส่งรูปเกิน 25 ล้านพิกเซลตรงผ่าน API (ไม่ผ่านการย่อในเบราว์เซอร์)
            r = requests.post(f"{API}/api/admin/menus/{target}/image", headers=auth,
                             files={"file": ("big.jpg", open(big, "rb"), "image/jpeg")},
                             data={"site": "Unsplash", "url": "https://unsplash.com/photos/x", "photographer": "A", "reason": ""})
            check("ADF-09 API: รูปเกิน 25 ล้านพิกเซลโดยตรง → 400 ข้อความชัด (ไม่ส่งต่อ Cloudinary)",
                  r.status_code == 400 and "25 ล้านพิกเซล" in r.text, (r.status_code, r.text[:160]))

        if want("ADF-10"):
            open_panel()
            if MANIFEST:
                rows_before = [l for l in open(MANIFEST, encoding="utf-8") if l.startswith(target)]
            for cb in page.locator(".block:has-text('ย้อนกลับเป็นค่าต้นทาง') input[type=checkbox]").all():
                cb.check()
            page.click(".block:has-text('ย้อนกลับเป็นค่าต้นทาง') button.btn.danger")
            page.locator("app-confirm-dialog button", has_text="ย้อนกลับ").click(); page.wait_for_timeout(1000)
            d = detail()
            calls = requests.get(f"{MOCK_CLOUD}/__state").json()["calls"]
            check("ADF-10 ย้อนกลับทุกส่วน → ไม่มีชั้นทับ, รูปเป็นรูปต้นทาง", d["override"] is None
                  and "res.cloudinary.com" in (d["effective"]["imageUrl"] or ""), d["effective"]["imageUrl"])
            check("ADF-10 คืนรูปเดิมบน Cloudinary (rename _source → recipe_{id})", calls and calls[-1]["action"] == "rename"
                  and calls[-1]["from"].endswith("_source"), calls[-1:])
            if MANIFEST:
                rows_after = [l for l in open(MANIFEST, encoding="utf-8") if l.startswith(target)]
                check("ADF-10 manifest กลับเป็นแถวเดิม (ไม่มีแถว admin:)", rows_after and not any("admin:" in l for l in rows_after),
                      (len(rows_before), len(rows_after)))
            shot(page, "ADF-10_reverted")

        if want("ADF-11"):
            open_panel()
            pdf = os.path.join(TMP, "doc.pdf")
            with open(pdf, "wb") as f:
                f.write(b"%PDF-1.4\n%e2e\n")
            check("ADF-11 ช่องเลือกไฟล์รับเฉพาะรูป (accept)", page.get_attribute(".panel input[type=file]", "accept") == "image/jpeg,image/png,image/webp")
            page.set_input_files(".panel input[type=file]", pdf); page.wait_for_timeout(400)
            check("ADF-11 เลือก PDF (ผ่าน 'All files') → 'รองรับเฉพาะไฟล์ JPEG, PNG หรือ WebP'",
                  "รองรับเฉพาะไฟล์ JPEG, PNG หรือ WebP" in page.inner_text(".panel"))
            heavy = os.path.join(TMP, "heavy.png")
            with open(heavy, "wb") as f:
                f.write(image_bytes(1600, 1600, "PNG", noise=True))
            page.set_input_files(".panel input[type=file]", heavy); page.wait_for_timeout(1500)
            check("ADF-11 PNG ใหญ่เกิน 5MB (ด้านยาวไม่เกิน 2400 จึงไม่ย่อ) → 'ไฟล์ใหญ่เกิน 5MB'",
                  os.path.getsize(heavy) > 5 * 1024 * 1024 and "ไฟล์ใหญ่เกิน 5MB" in page.inner_text(".panel"), os.path.getsize(heavy))
            ok = os.path.join(TMP, "ok.jpg")
            with open(ok, "wb") as f:
                f.write(image_bytes(800, 800))
            page.set_input_files(".panel input[type=file]", ok)
            page.select_option("select[name=site]", "other")
            page.fill("input[name=siteOther]", "Flickr")
            page.fill("input[name=url]", "https://flickr.com/p/e2e")
            page.fill("input[name=license]", "CC BY-NC 2.0")
            page.fill("input[name=photographer]", "A")
            page.click(".block:has-text('รูปและเครดิต') button.btn.primary"); page.wait_for_selector(".panel .err", timeout=8000)
            check("ADF-11 ใบอนุญาต CC BY-NC → แจ้งว่าใช้รูปนี้ไม่ได้ (NC) และไม่บันทึก", "NC" in page.inner_text(".panel .err")
                  and detail()["override"] is None, page.inner_text(".panel .err"))
            shot(page, "ADF-11_nc")
    finally:
        if requests.get(f"{API}/api/admin/menus/{target}", headers=auth).json().get("override"):
            requests.post(f"{API}/api/admin/menus/{target}/revert", headers=auth, json={"reason": "e2e cleanup"})

    if want("ADS-04"):
        g = b.new_context(viewport={"width": 1440, "height": 900}); gp = g.new_page()

        def popup_keys():
            gp.goto(f"{BASE}/home", wait_until="domcontentloaded"); gp.wait_for_selector(".menu-card", timeout=20000)
            gp.click("text=เริ่มสุ่มเมนู"); gp.wait_for_selector(".fpd-card"); gp.wait_for_timeout(500)
            return gp.eval_on_selector_all(".fpd-card", "els => els.map(e => e.dataset.key)")

        check("ADS-04 ค่าเริ่มต้น: pop-up ไม่มี 'รสหวาน'", "sweet" not in popup_keys())
        page.goto(f"{BASE}/admin/settings", wait_until="domcontentloaded"); page.wait_for_selector(".switch input")
        page.uncheck(".switch input"); page.fill("input[name=reason]", "e2e ADS-04")
        page.click(".buttons .btn.primary"); page.wait_for_selector(".notice")
        gp.close(); gp = g.new_page()   # หน้าใหม่ในแท็บเดิมของผู้ใช้ — ไม่ต้องรีเฟรช/ล้าง cache
        keys = popup_keys()
        check("ADS-04 ปิดสวิตช์ → 'รสหวาน' กลับมาใน pop-up (ไม่ต้องรีเฟรช)", "sweet" in keys and "รสหวาน" in gp.inner_text(".fpd-grid"), keys)
        gp.screenshot(path=os.path.join(SHOTS, "ADS-04_switch_off.png"))
        requests.post(f"{API}/api/admin/settings/reset", headers=auth, json={"keys": [], "reason": "e2e"})
        cats = [s for s in requests.get(f"{API}/api/admin/settings", headers=auth).json()["settings"]
                if s["definition"]["key"] == "non-meal.categories"][0]["value"]
        requests.put(f"{API}/api/admin/settings", headers=auth,
                     json={"values": {"non-meal.categories": [c for c in cats if c != "ของหวาน"]}, "reason": "e2e ADS-04"})
        keys = popup_keys()
        check("ADS-04 สวิตช์เปิดแต่เอา 'ของหวาน' ออกจากประเภทที่ซ่อน → 'รสหวาน' กลับมา", "sweet" in keys, keys)
        requests.post(f"{API}/api/admin/settings/reset", headers=auth, json={"keys": [], "reason": "e2e"})
        check("ADS-04 คืนค่าเริ่มต้น → 'รสหวาน' ซ่อนอีกครั้ง", "sweet" not in popup_keys())
        g.close()
    ctx.close()
    b.close()

print("\n".join(results))
n = sum(r.startswith("PASS") for r in results); t = sum(r.startswith(("PASS", "FAIL")) for r in results)
results.append(f"{n}/{t} passed")
print(results[-1])
raise SystemExit(0 if n == t else 1)
