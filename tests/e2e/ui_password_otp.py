"""Playwright: เปลี่ยนรหัสผ่านด้วย OTP ทางอีเมลในหน้าโปรไฟล์ (4300 → 8082, SMTP = Mailpit). ไม่พิมพ์รหัสผ่าน/OTP/token."""
import e2e_config
import json, os, random, re, subprocess, time
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401

BASE = e2e_config.BASE
API = e2e_config.API
MAIL = e2e_config.MAIL + "/api/v1"
S = e2e_config.OUT
SHOTS = os.path.join(S, "shots_pwotp"); os.makedirs(SHOTS, exist_ok=True)
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชี/ข้อมูลของรอบนี้ตอนจบ แม้ล้มกลางทาง
PW = e2e_config.PW
NEW_PW = e2e_config.NEW_PW
results = []
SEEN = set()


def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


def sql(q):
    out = subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec",
                          "-tA", "-v", "ON_ERROR_STOP=1"], input=q, capture_output=True, text=True, encoding="utf-8")
    if out.returncode:
        raise RuntimeError(out.stderr)
    return out.stdout.strip()


def register(u, email=True):
    r = requests.post(f"{API}/api/auth/register", json={"username": u, "email": f"{u.lower()}@example.com",
                                                        "password": PW, "confirmPassword": PW})
    assert r.status_code == 201, r.text
    if not email:
        sql(f"update users set email = null where username = '{u}'")


def latest_mail(email):
    for _ in range(40):
        msgs = requests.get(f"{MAIL}/search", params={"query": f'to:"{email}"'}, timeout=10).json().get("messages", [])
        new = [m for m in msgs if m["ID"] not in SEEN]
        if new:
            m = max(new, key=lambda m: m["Created"])
            SEEN.update(x["ID"] for x in msgs)
            msg = requests.get(f"{MAIL}/message/{m['ID']}", timeout=10).json()
            return msg["Subject"], re.search(r"(?<![0-9])([0-9]{6})(?![0-9])", msg["Text"]).group(1)
        time.sleep(0.25)
    return None, None


def login(page, user, pw=PW):
    page.goto(f"{BASE}/login?returnUrl=%2Fprofile", wait_until="domcontentloaded")
    page.wait_for_selector("#login-username")
    page.fill("#login-username", user); page.fill("#login-password", pw); page.click(".auth-submit")


def logout(page):
    page.click(".profile-btn"); page.click("#user-menu >> text=ออกจากระบบ")
    page.wait_for_selector(".cd-dialog"); page.click(".cd-confirm"); page.wait_for_selector(".login-btn")


def title(page):
    return page.inner_text(".cp-title").strip()


def shot(page, name):
    w = page.viewport_size
    page.set_viewport_size({"width": 1440, "height": 900}); page.wait_for_timeout(250)
    page.screenshot(path=os.path.join(SHOTS, f"{name}_1440.png"))
    page.set_viewport_size({"width": 390, "height": 844}); page.wait_for_timeout(250)
    page.screenshot(path=os.path.join(SHOTS, f"{name}_390.png"))
    box = page.locator(".cp-dialog").bounding_box()
    check(f"{name}: 390px no horizontal scroll, dialog with 16px margin, height fits content (not full screen)",
          page.evaluate("document.documentElement.scrollWidth") <= 390 and box["x"] == 16 and box["width"] == 358
          and box["height"] < 844 - 32, box)
    page.set_viewport_size(w); page.wait_for_timeout(150)


U = f"Potp{R}"; register(U)
V = f"Potq{R}"; register(V)
N = f"Potn{R}"; register(N, email=False)
U_EMAIL = f"{U.lower()}@example.com"
ttl_min = 5  # app.password-reset.otp-ttl = 300 (application.yml)

with sync_playwright() as p:
    b = p.chromium.launch()
    page = b.new_context(viewport={"width": 1440, "height": 900}).new_page()

    # ================= full flow =================
    login(page, U); page.wait_for_selector(".info")
    page.click("#pw-edit-btn"); page.wait_for_selector(".cp-dialog")
    check("step 1: dialog role=dialog aria-modal + title", page.get_attribute(".cp-dialog", "role") == "dialog"
          and page.get_attribute(".cp-dialog", "aria-modal") == "true" and title(page) == "เปลี่ยนรหัสผ่าน")
    check("step 1: account email shown readonly", page.input_value("#cp-email") == U_EMAIL
          and page.get_attribute("#cp-email", "readonly") is not None)
    check("step 1: body scroll locked", page.evaluate("document.body.style.overflow") == "hidden")
    shot(page, "1_send")
    page.click(".cp-submit"); page.wait_for_selector("text=กรอกรหัสยืนยัน")
    desc = page.inner_text(".cp-desc")
    check("step 2: shows account email + minutes from config", U_EMAIL in desc and f"ภายใน {ttl_min} นาที" in desc, desc)
    check("step 2: resend disabled with countdown", page.locator(".cp-footer .cp-link").is_disabled()
          and "วินาที" in page.inner_text(".cp-countdown"))
    subject, otp = latest_mail(U_EMAIL)
    check("Mailpit: OTP mail to account email with change-password subject", subject == "รหัสยืนยันสำหรับเปลี่ยนรหัสผ่าน KinRai" and otp)
    shot(page, "2_otp")
    # รหัสผิดก่อน
    wrong = "000000" if otp != "000000" else "111111"
    page.locator(".auth-otp input").first.click(); page.keyboard.type(wrong)
    page.click(".cp-submit"); page.wait_for_selector(".cp-error")
    check("wrong OTP → same message as Forgot Password", "รหัสยืนยันไม่ถูกต้อง (ใส่ได้อีก 4 ครั้ง)" in page.inner_text(".cp-error"),
          page.inner_text(".cp-error"))
    page.locator(".auth-otp input").first.click()
    for _ in range(6): page.keyboard.press("Backspace")
    page.locator(".auth-otp input").first.click(); page.keyboard.type(otp)
    check("OTP boxes auto-advance (6 digits filled)", page.eval_on_selector_all(".auth-otp input", "els => els.map(e => e.value).join('')") == otp)
    page.click(".cp-submit"); page.wait_for_selector("#cp-new")
    check("step 3: title", title(page) == "สร้างรหัสผ่านใหม่")
    shot(page, "3_reset")
    page.fill("#cp-new", NEW_PW); page.fill("#cp-confirm", e2e_config.other_password(NEW_PW)); page.click(".cp-submit")
    page.wait_for_selector("#cp-confirm-error")
    check("step 3: mismatch → error under confirm", "ไม่ตรงกัน" in page.inner_text("#cp-confirm-error"))
    page.fill("#cp-new", PW); page.fill("#cp-confirm", PW); page.click(".cp-submit")
    page.wait_for_selector("#cp-new-error")
    check("step 3: same as old → error under new password", "ไม่ซ้ำกับรหัสผ่านเดิม" in page.inner_text("#cp-new-error"))
    page.click("#cp-new + .cp-eye"); page.wait_for_timeout(150)
    check("eye toggle shows text", page.get_attribute("#cp-new", "type") == "text")
    page.fill("#cp-new", NEW_PW); page.fill("#cp-confirm", NEW_PW); page.click(".cp-submit")
    page.wait_for_selector(".toast:has-text('อุปกรณ์อื่น')")
    page.wait_for_timeout(200)
    check("success → dialog closed + toast + focus back on 'แก้ไข'", page.locator(".cp-dialog").count() == 0
          and page.evaluate("document.activeElement?.id") == "pw-edit-btn"
          and page.evaluate("document.body.style.overflow") != "hidden",
          (page.locator(".cp-dialog").count(), page.evaluate("document.activeElement?.id || document.activeElement?.tagName"),
           page.evaluate("document.body.style.overflow")))
    check("current session still works", page.locator(".profile-btn").count() == 1)
    logout(page)
    login(page, U, PW); page.wait_for_timeout(800)
    check("old password rejected", "/login" in page.url)
    page.fill("#login-password", NEW_PW); page.click(".auth-submit")
    page.wait_for_function("location.pathname === '/profile'", timeout=8000)
    check("login with new password → /profile", page.url.endswith("/profile"))
    logout(page)

    # ================= close midway / reopen / 429 / 503 =================
    login(page, V); page.wait_for_selector(".info")
    page.click("#pw-edit-btn"); page.wait_for_selector(".cp-dialog")
    page.click(".cp-cancel"); page.wait_for_timeout(150)
    check("step 1 'ยกเลิก' closes without asking", page.locator(".cp-dialog").count() == 0)
    page.click("#pw-edit-btn"); page.wait_for_selector(".cp-dialog")
    page.mouse.click(5, 450); page.wait_for_timeout(150)
    check("step 1 backdrop click closes", page.locator(".cp-dialog").count() == 0)
    # 503
    page.route("**/api/users/me/password/otp", lambda r: r.fulfill(status=503, content_type="application/json",
               body=json.dumps({"error": "MAIL_DELIVERY_FAILED", "message": "ส่งอีเมลไม่สำเร็จ กรุณาลองใหม่ภายหลัง"})))
    page.click("#pw-edit-btn"); page.wait_for_selector(".cp-dialog"); page.click(".cp-submit")
    page.wait_for_selector(".cp-form-error")
    check("503 → message at step 1, stays step 1", page.inner_text(".cp-form-error") == "ส่งอีเมลไม่สำเร็จ กรุณาลองใหม่ภายหลัง"
          and title(page) == "เปลี่ยนรหัสผ่าน")
    page.unroute("**/api/users/me/password/otp")
    page.click(".cp-submit"); page.wait_for_selector("text=กรอกรหัสยืนยัน")
    page.keyboard.press("Escape"); page.wait_for_selector(".cp-confirm")
    check("step 2 Esc → asks to confirm closing", "ปิดหน้าต่างนี้?" in page.inner_text(".cp-confirm"))
    page.click(".cp-confirm-stay"); page.wait_for_timeout(150)
    check("'ทำต่อ' → still step 2", page.locator(".cp-confirm").count() == 0 and title(page) == "กรอกรหัสยืนยัน")
    page.click(".cp-close"); page.wait_for_selector(".cp-confirm"); page.click(".cp-confirm-leave"); page.wait_for_timeout(150)
    check("X → confirm → closed", page.locator(".cp-dialog").count() == 0)
    page.click("#pw-edit-btn"); page.wait_for_selector(".cp-dialog")
    check("reopen → starts at step 1", title(page) == "เปลี่ยนรหัสผ่าน")
    page.click(".cp-submit"); page.wait_for_selector(".cp-form-error")
    err = page.inner_text(".cp-form-error")
    check("429 cooldown → error with wait time at step 1", "กรุณารอ" in err and "วินาที" in err and title(page) == "เปลี่ยนรหัสผ่าน", err)
    check("send button shows countdown while waiting", "อีก" in page.inner_text(".cp-submit") and page.locator(".cp-submit").is_disabled())
    page.click(".cp-cancel")

    # dirty personal edit → asked to discard first
    page.click(".section >> nth=0 >> .edit-link"); page.wait_for_selector("#pf-age"); page.fill("#pf-age", "40")
    page.click("#pw-edit-btn"); page.wait_for_selector(".cd-dialog")
    check("dirty personal edit → discard confirm before opening", "ทิ้งการแก้ไข" in page.inner_text(".cd-dialog")
          and page.locator(".cp-dialog").count() == 0)
    page.click(".cd-confirm"); page.wait_for_selector(".cp-dialog")
    check("discard → personal edit closed, dialog opened", page.locator("#pf-age").count() == 0)
    page.click(".cp-cancel")

    # resend countdown (real) — wait cooldown out via DB shift, then resend
    sql(f"update password_reset_otp set created_at = created_at - interval '2 minutes' where email = '{V.lower()}@example.com'")
    page.click("#pw-edit-btn"); page.wait_for_selector(".cp-dialog"); page.click(".cp-submit")
    page.wait_for_selector("text=กรอกรหัสยืนยัน")
    check("resend link locked by countdown after sending", page.locator(".cp-footer .cp-link").is_disabled())
    page.click(".cp-close"); page.click(".cp-confirm-leave")
    logout(page)

    # ================= account without email =================
    login(page, N); page.wait_for_selector(".info")
    page.click("#pw-edit-btn"); page.wait_for_selector(".needs-email")
    check("no email → message, no dialog", "กรุณาเพิ่มอีเมลในข้อมูลส่วนตัวก่อนเปลี่ยนรหัสผ่าน" in page.inner_text(".needs-email")
          and page.locator(".cp-dialog").count() == 0)
    page.click(".needs-email-btn"); page.wait_for_selector("#ce-password"); page.wait_for_timeout(150)
    check("'เพิ่มอีเมล' → opens add-email pop-up (step 0: confirm password)",
          page.locator(".ce-dialog").count() == 1 and page.evaluate("document.activeElement?.id") == "ce-password")
    b.close()

for u in (U, V, N):
    sql(f"delete from password_reset_otp where email = '{u.lower()}@example.com'")
    sql(f"delete from users where username = '{u}'")
print("\n".join(results)); print(f"\n{sum(r.startswith('PASS') for r in results)}/{len(results)} passed")
