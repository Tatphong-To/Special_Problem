"""Playwright: เปลี่ยน / เพิ่มอีเมลในหน้าโปรไฟล์ (4300 → 8082, SMTP = Mailpit). ไม่พิมพ์รหัสผ่าน/OTP/ticket."""
import e2e_config
import json, os, random, re, subprocess, time
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401

BASE = e2e_config.BASE
API = e2e_config.API
MAIL = e2e_config.MAIL + "/api/v1"
S = e2e_config.OUT
SHOTS = os.path.join(S, "shots_email"); os.makedirs(SHOTS, exist_ok=True)
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชี/ข้อมูลของรอบนี้ตอนจบ แม้ล้มกลางทาง
PW = e2e_config.PW
NEW_PW = e2e_config.NEW_PW
results = []
import atexit
atexit.register(lambda: print(chr(10).join(results)) if results and not results[-1].startswith("DONE") else None)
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


def mails_to(email):
    return requests.get(f"{MAIL}/search", params={"query": f'to:"{email}"'}, timeout=10).json().get("messages", [])


def latest_mail(email):
    for _ in range(40):
        new = [m for m in mails_to(email) if m["ID"] not in SEEN]
        if new:
            m = max(new, key=lambda m: m["Created"])
            SEEN.update(x["ID"] for x in new)
            msg = requests.get(f"{MAIL}/message/{m['ID']}", timeout=10).json()
            m6 = re.search(r"(?<![0-9])([0-9]{6})(?![0-9])", msg["Text"])
            return msg["Subject"], (m6.group(1) if m6 else None)
        time.sleep(0.25)
    return None, None


def login(page, user, pw=PW):
    page.goto(f"{BASE}/login?returnUrl=%2Fprofile", wait_until="domcontentloaded")
    page.wait_for_selector("#login-username")
    page.fill("#login-username", user); page.fill("#login-password", pw); page.click(".auth-submit")
    page.wait_for_selector(".info")


def logout(page):
    page.click(".profile-btn"); page.click("#user-menu >> text=ออกจากระบบ")
    page.wait_for_selector(".cd-dialog"); page.click(".cd-confirm"); page.wait_for_selector(".login-btn")


def steps(page):
    """สถานะแถบขั้นตอน เช่น ['done','current','todo']"""
    return page.eval_on_selector_all(".ce-steps li", "els => els.map(e => e.classList.contains('done') ? 'done' : e.classList.contains('current') ? 'current' : 'todo')")


def type_otp(page, otp):
    page.locator(".auth-otp input").first.click()
    for _ in range(6): page.keyboard.press("Backspace")
    page.locator(".auth-otp input").first.click(); page.keyboard.type(otp)


def shot(page, name, sel=".ce-dialog"):
    w = page.viewport_size
    page.set_viewport_size({"width": 1440, "height": 900}); page.wait_for_timeout(250)
    page.screenshot(path=os.path.join(SHOTS, f"{name}_1440.png"))
    page.set_viewport_size({"width": 390, "height": 844}); page.wait_for_timeout(250)
    page.screenshot(path=os.path.join(SHOTS, f"{name}_390.png"))
    box = page.locator(sel).bounding_box()
    check(f"{name}: 390px no horizontal scroll, dialog with 16px margin, height fits content (not full screen)",
          page.evaluate("document.documentElement.scrollWidth") <= 390 and box["x"] == 16 and box["width"] == 358
          and box["height"] < 844 - 32, box)
    page.set_viewport_size(w); page.wait_for_timeout(150)


def shift_otp(email):
    sql(f"update password_reset_otp set created_at = created_at - interval '2 minutes' where email = '{email}'")


U = f"Emcu{R}"; register(U)
V = f"Emcv{R}"; register(V)
N = f"Emcn{R}"; register(N, email=False)
U_OLD = f"{U.lower()}@example.com"
U_NEW = f"new.{R}.u@example.org"
V_NEW = f"new.{R}.v@example.org"
N_NEW = f"add.{R}.n@example.org"
CLEAN_EMAILS = [U_OLD, U_NEW, V_NEW, N_NEW, f"{V.lower()}@example.com", f"other.{R}@example.org"]

with sync_playwright() as p:
    b = p.chromium.launch()
    page = b.new_context(viewport={"width": 1440, "height": 900}).new_page()

    # ================= A) full flow + dirty edit preserved =================
    login(page, U)
    page.click(".section >> nth=0 >> .edit-link"); page.wait_for_selector("#pf-age")
    check("edit mode: email is read-only text + 'เปลี่ยนอีเมล' button (no input)",
          page.locator("#pf-email").count() == 0 and page.inner_text(".email-value").strip() == U_OLD
          and page.get_attribute(".email-readonly .email-action", "aria-label") == "เปลี่ยนอีเมล")
    page.fill("#pf-age", "33")
    page.click(".email-readonly .email-action"); page.wait_for_selector(".ce-dialog")
    check("step 0: dialog a11y + heading + no stepper", page.get_attribute(".ce-dialog", "role") == "dialog"
          and page.get_attribute(".ce-dialog", "aria-modal") == "true"
          and "กรุณายืนยันตัวตนด้วยรหัสผ่านปัจจุบัน" in page.inner_text(".ce-heading")
          and page.locator(".ce-steps").count() == 0 and page.evaluate("document.body.style.overflow") == "hidden")
    shot(page, "e0_password")
    page.fill("#ce-password", "Wr0ng!pass"); page.click(".ce-submit"); page.wait_for_selector(".ce-error")
    check("wrong password → error under field", page.inner_text(".ce-error") == "รหัสผ่านไม่ถูกต้อง")
    page.fill("#ce-password", PW); page.click(".ce-submit"); page.wait_for_selector("#ce-email")
    check("step 1: title/desc + stepper [current,todo,todo]", page.inner_text(".ce-title") == "อีเมลของคุณ"
          and "กรอกอีเมลใหม่ในการแทนอีเมลปัจจุบัน" in page.inner_text(".ce-desc")
          and steps(page) == ["current", "todo", "todo"]
          and page.get_attribute("#ce-email", "type") == "email" and page.get_attribute("#ce-email", "autocomplete") == "email")
    shot(page, "e1_email")
    page.fill("#ce-email", U_OLD.upper()); page.click(".ce-submit"); page.wait_for_selector(".ce-error")
    check("same as current email → error under field", page.inner_text(".ce-error") == "อีเมลนี้เป็นอีเมลปัจจุบันของคุณอยู่แล้ว")
    page.fill("#ce-email", f"{V.lower()}@example.com"); page.click(".ce-submit")
    page.wait_for_selector(".ce-error:has-text('ถูกใช้แล้ว')")
    check("email of another account → 'อีเมลนี้ถูกใช้แล้ว' under field", page.inner_text(".ce-error") == "อีเมลนี้ถูกใช้แล้ว")
    page.fill("#ce-email", "bad@"); page.click(".ce-submit"); page.wait_for_selector(".ce-error")
    check("invalid format → error under field", page.inner_text(".ce-error") == "รูปแบบอีเมลไม่ถูกต้อง")
    page.route("**/api/users/me/email/otp", lambda r: r.fulfill(status=503, content_type="application/json",
               body=json.dumps({"error": "MAIL_DELIVERY_FAILED", "message": "ส่งอีเมลไม่สำเร็จ กรุณาลองใหม่ภายหลัง"})))
    page.fill("#ce-email", U_NEW); page.click(".ce-submit"); page.wait_for_selector(".ce-form-error")
    check("503 → message, stays at step 1", page.inner_text(".ce-form-error") == "ส่งอีเมลไม่สำเร็จ กรุณาลองใหม่ภายหลัง"
          and page.locator("#ce-email").count() == 1)
    page.unroute("**/api/users/me/email/otp")
    old_before = len(mails_to(U_OLD))
    page.click(".ce-submit"); page.wait_for_selector(".auth-otp")
    desc = page.inner_text(".ce-desc")
    check("step 2: stepper [done,current,todo] + bold new email + minutes from config + back link",
          steps(page) == ["done", "current", "todo"] and page.inner_text(".ce-desc strong") == U_NEW
          and "ภายใน 5 นาที" in desc and page.locator(".ce-back").count() == 1, (steps(page), desc))
    subj, otp = latest_mail(U_NEW)
    check("OTP mail goes to the NEW email (subject) and not the old one",
          subj == "รหัสยืนยันสำหรับเปลี่ยนอีเมล KinRai" and otp and len(mails_to(U_OLD)) == old_before)
    check("resend link has countdown", page.locator(".ce-footer .ce-link").is_disabled()
          and "วินาที" in page.inner_text(".ce-countdown"))
    shot(page, "e2_otp")
    wrong = "000000" if otp != "000000" else "111111"
    type_otp(page, wrong); page.click(".ce-submit"); page.wait_for_selector(".ce-error")
    check("wrong OTP → Forgot-Password message", "รหัสยืนยันไม่ถูกต้อง (ใส่ได้อีก 4 ครั้ง)" in page.inner_text(".ce-error"))
    page.click(".ce-back"); page.wait_for_selector("#ce-email")
    check("'ย้อนกลับ' → step 1 with typed email kept", page.input_value("#ce-email") == U_NEW and steps(page)[0] == "current")
    check("back at step 1 during cooldown → send button locked with countdown",
          page.locator(".ce-submit").is_disabled() and "อีก" in page.inner_text(".ce-submit"))
    # บังคับ countdown ฝั่งหน้าให้หมด → backend ยังติด cooldown → 429 พร้อมเวลาที่ต้องรอ
    page.evaluate("ng.getComponent(document.querySelector('app-change-email-dialog')).cooldown = 0")
    page.wait_for_timeout(150)
    page.click(".ce-submit"); page.wait_for_selector(".ce-form-error")
    err = page.inner_text(".ce-form-error")
    check("429 cooldown → wait time shown at step 1", "กรุณารอ" in err and "วินาที" in err, err)
    shift_otp(U_NEW)
    page.wait_for_timeout(1100)
    page.evaluate("ng.getComponent(document.querySelector('app-change-email-dialog')).cooldown = 0")
    page.wait_for_timeout(100)
    page.click(".ce-submit"); page.wait_for_selector(".auth-otp")
    subj, otp2 = latest_mail(U_NEW)
    if otp2 != otp:
        type_otp(page, otp); page.click(".ce-submit"); page.wait_for_selector(".ce-error")
        check("re-sent → old OTP no longer valid", "ไม่ถูกต้อง" in page.inner_text(".ce-error"))
    page.keyboard.press("Escape"); page.wait_for_selector(".ce-confirm")
    check("step 2 Esc → confirm before closing", "ปิดหน้าต่างนี้?" in page.inner_text(".ce-confirm"))
    page.click(".ce-confirm-stay"); page.wait_for_timeout(150)
    type_otp(page, otp2); page.click(".ce-submit"); page.wait_for_selector(".ce-done-art")
    check("step 3: stepper [done,done,current] + text + no back link", steps(page) == ["done", "done", "current"]
          and page.inner_text(".ce-title") == "เรียบร้อย!!" and "ทำการเปลี่ยนอีเมลของคุณเรียบร้อยแล้ว" in page.inner_text(".ce-desc")
          and page.locator(".ce-back").count() == 0)
    shot(page, "e3_done")
    check("DB email changed", sql(f"select email from users where username = '{U}'") == U_NEW)
    page.click(".ce-submit"); page.wait_for_timeout(250)
    check("'เรียบร้อย' closes; page shows new email; dirty age still there; focus back on button",
          page.locator(".ce-dialog").count() == 0 and page.inner_text(".email-value").strip() == U_NEW
          and page.input_value("#pf-age") == "33" and "email-action" in (page.evaluate("document.activeElement?.className") or ""))
    subj, _ = latest_mail(U_OLD)
    check("old email gets 'อีเมลของบัญชี KinRai ถูกเปลี่ยน'", subj == "อีเมลของบัญชี KinRai ถูกเปลี่ยน")
    page.click(".email-readonly .email-action"); page.wait_for_selector(".ce-dialog")
    check("reopen → starts at step 0", page.locator("#ce-password").count() == 1)
    page.click(".ce-close"); page.wait_for_timeout(150)
    check("step 0 X closes immediately", page.locator(".ce-dialog").count() == 0)
    page.click(".section >> nth=0 >> .form-save"); page.wait_for_selector(".toast")  # บันทึกข้อมูลที่แก้ค้าง
    check("pending edit still saves separately (PATCH)", sql(f"select age from users where username = '{U}'") == "33")
    logout(page)

    # ================= B) "ลืมรหัสผ่าน?" (ธีมฟ้า) =================
    login(page, V)
    page.click(".section >> nth=0 >> .edit-link"); page.wait_for_selector(".email-readonly")
    page.click(".email-readonly .email-action"); page.wait_for_selector("#ce-password")
    page.click(".ce-forgot"); page.wait_for_selector(".fp-dialog")
    check("forgot: same pop-up (no stacking), light-blue theme, email readonly",
          page.locator("[role=dialog]").count() == 1 and page.locator(".fp-backdrop.theme-light-blue").count() == 1
          and page.input_value("#fp-email") == f"{V.lower()}@example.com" and page.get_attribute("#fp-email", "readonly") is not None)
    shot(page, "f1_forgot_email", ".fp-dialog")
    page.click(".fp-back-link"); page.wait_for_selector("#ce-password")
    check("'← กลับไปยืนยันรหัสผ่าน' → step 0", page.locator(".fp-dialog").count() == 0)
    page.click(".ce-forgot"); page.wait_for_selector(".fp-dialog"); page.click(".fp-body .auth-submit")
    page.wait_for_selector(".fp-body .auth-otp")
    subj, otp = latest_mail(f"{V.lower()}@example.com")
    check("forgot OTP via profile API (change-password mail)", subj == "รหัสยืนยันสำหรับเปลี่ยนรหัสผ่าน KinRai")
    shot(page, "f2_forgot_otp", ".fp-dialog")
    page.keyboard.press("Escape"); page.wait_for_selector(".fp-confirm")
    check("forgot OTP step: Esc asks before closing", page.locator(".fp-confirm").count() == 1)
    page.click(".fp-confirm-stay"); page.wait_for_timeout(150)
    type_otp(page, otp); page.click(".fp-body .auth-submit"); page.wait_for_selector("#fp-new")
    page.fill("#fp-new", NEW_PW); page.fill("#fp-confirm", NEW_PW)
    shot(page, "f3_forgot_reset", ".fp-dialog")
    page.click(".fp-body .auth-submit"); page.wait_for_selector("#ce-password")
    check("reset → back to step 0 with green notice, empty field",
          page.inner_text(".ce-notice") == "ตั้งรหัสผ่านใหม่แล้ว กรุณายืนยันด้วยรหัสผ่านใหม่" and page.input_value("#ce-password") == "")
    check("still logged in after reset", page.locator(".profile-btn").count() == 1)
    page.fill("#ce-password", NEW_PW); page.click(".ce-submit"); page.wait_for_selector("#ce-email")
    page.fill("#ce-email", V_NEW); page.click(".ce-submit"); page.wait_for_selector(".auth-otp")
    _, otp = latest_mail(V_NEW)
    type_otp(page, otp); page.click(".ce-submit"); page.wait_for_selector(".ce-done-art")
    check("continue email change with new password → done", sql(f"select email from users where username = '{V}'") == V_NEW)
    page.click(".ce-submit")
    page.reload(); page.wait_for_selector(".info")
    check("session still valid after reload (current session not revoked)", page.url.endswith("/profile"))
    logout(page)

    # ================= C) no-email account =================
    login(page, N)
    check("view mode: 'เพิ่มอีเมล' button next to 'ยังไม่ได้เพิ่มอีเมล'",
          page.inner_text(".email-cell .email-action").strip() == "เพิ่มอีเมล" and "ยังไม่ได้เพิ่มอีเมล" in page.inner_text(".email-cell"))
    page.click(".email-cell .email-action"); page.wait_for_selector("#ce-password")
    page.click(".ce-forgot"); page.wait_for_selector(".ce-form-error")
    check("no email + 'ลืมรหัสผ่าน?' → message instead of flow", page.inner_text(".ce-form-error") == "บัญชีนี้ยังไม่มีอีเมล จึงกู้รหัสผ่านทางอีเมลไม่ได้"
          and page.locator(".fp-dialog").count() == 0)
    page.fill("#ce-password", PW); page.click(".ce-submit"); page.wait_for_selector("#ce-email")
    check("step 1 text for adding", "กรอกอีเมลของท่าน ระบบจะส่งรหัสยืนยัน 6 หลัก ไปยังอีเมลนี้" in page.inner_text(".ce-desc"))
    page.fill("#ce-email", N_NEW); page.click(".ce-submit"); page.wait_for_selector(".auth-otp")
    _, otp = latest_mail(N_NEW)
    page.click(".ce-close"); page.wait_for_selector(".ce-confirm"); page.click(".ce-confirm-leave"); page.wait_for_timeout(150)
    check("X at step 2 → confirm → closed", page.locator(".ce-dialog").count() == 0)
    page.click(".email-cell .email-action"); page.wait_for_selector("#ce-password")
    check("reopen starts at step 0", page.locator("#ce-email").count() == 0)
    page.fill("#ce-password", PW); page.click(".ce-submit"); page.wait_for_selector("#ce-email")
    shift_otp(N_NEW)
    page.fill("#ce-email", N_NEW); page.click(".ce-submit"); page.wait_for_selector(".auth-otp")
    _, otp = latest_mail(N_NEW)
    type_otp(page, otp); page.click(".ce-submit"); page.wait_for_selector(".ce-done-art")
    check("done text for adding", "เพิ่มอีเมลของคุณเรียบร้อยแล้ว" in page.inner_text(".ce-desc"))
    page.click(".ce-submit"); page.wait_for_timeout(200)
    check("email shown on page after adding", N_NEW in page.inner_text(".info"))
    logout(page)

    # ================= D) Login page forgot pop-up still dark =================
    page.goto(f"{BASE}/login", wait_until="domcontentloaded"); page.wait_for_selector("#login-username")
    page.click("text=ลืมรหัสผ่าน?"); page.wait_for_selector(".fp-dialog")
    bg = page.evaluate("getComputedStyle(document.querySelector('.fp-dialog')).backgroundColor")
    btn = page.evaluate("getComputedStyle(document.querySelector('.fp-body .auth-submit')).backgroundColor")
    check("Login forgot pop-up: same cream card as profile (--dialog-bg), red primary button, email editable",
          page.locator(".fp-backdrop.theme-light-blue").count() == 0 and bg == "rgb(255, 253, 247)" and btn == "rgb(110, 30, 30)"
          and page.get_attribute("#fp-email", "readonly") is None, (bg, btn))
    b.close()

for e in CLEAN_EMAILS:
    sql(f"delete from password_reset_otp where email = '{e}'")
for u in (U, V, N):
    sql(f"delete from users where username = '{u}'")
print("\n".join(results)); print(f"\n{sum(r.startswith('PASS') for r in results)}/{len(results)} passed")
