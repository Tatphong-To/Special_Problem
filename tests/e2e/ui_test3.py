"""Browser tests (round 3): full-page Login/Register, Register email, Forgot pop-up. Never prints secrets."""
import e2e_config
import json, os, random, re, shutil, subprocess, time
import requests
from playwright.sync_api import sync_playwright

BASE = e2e_config.BASE
MAIL = e2e_config.MAIL + "/api/v1"
S = e2e_config.OUT
PW = e2e_config.PW
SHOTS = os.path.join(S, "shots3"); os.makedirs(SHOTS, exist_ok=True)
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชี/ข้อมูลของรอบนี้ตอนจบ แม้ล้มกลางทาง
import stub_images  # noqa: F401  — ห้ามยิง aroifin.com (AGENTS.md)
results = []


def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


def sql(q):
    out = subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec",
                          "-tA", "-v", "ON_ERROR_STOP=1"], input=q, capture_output=True, text=True, encoding="utf-8")
    if out.returncode:
        raise RuntimeError(out.stderr)
    return out.stdout.strip()


SEEN = set()


def latest_otp(email):
    for _ in range(40):
        msgs = requests.get(f"{MAIL}/search", params={"query": f'to:"{email}"'}, timeout=10).json().get("messages", [])
        new = [m for m in msgs if m["ID"] not in SEEN]
        if new:
            m = max(new, key=lambda m: m["Created"])
            SEEN.update(x["ID"] for x in msgs)
            text = requests.get(f"{MAIL}/message/{m['ID']}", timeout=10).json()["Text"]
            return re.search(r"(?<![0-9])([0-9]{6})(?![0-9])", text).group(1)
        time.sleep(0.25)
    return None


def shot(page, name, full=False):
    page.wait_for_timeout(150)
    page.screenshot(path=os.path.join(SHOTS, f"{name}.png"), full_page=full)


def both_widths(page, name):
    """capture ที่ 1440 และ 390 แล้วคืนขนาดเดิม"""
    page.set_viewport_size({"width": 1440, "height": 900}); shot(page, f"{name}_1440")
    page.set_viewport_size({"width": 390, "height": 844}); shot(page, f"{name}_390")
    page.set_viewport_size({"width": 1440, "height": 900})


def paste_otp(page, code):
    page.evaluate(f"""() => {{ const dt = new DataTransfer(); dt.setData('text', '{code}');
        document.querySelector('.auth-otp').dispatchEvent(new ClipboardEvent('paste', {{clipboardData: dt, bubbles: true}})); }}""")


def active_in_dialog(page):
    return page.evaluate("!!document.activeElement && !!document.activeElement.closest('.fp-dialog')")


def errs(page):
    return [e.inner_text() for e in page.locator(".auth-error").all()]


h_valid = e2e_config.bcrypt_hash(PW)
U1, E1 = f"popup{R}", f"popup{R}@example.com"          # Flow A (fixture)
sql(f"INSERT INTO users(username,email,password_hash) VALUES ('{U1}','{E1}','{h_valid}');")
for e in (E1,):
    for m in requests.get(f"{MAIL}/search", params={"query": f'to:"{e}"'}).json().get("messages", []):
        SEEN.add(m["ID"])

with sync_playwright() as p:
    b = p.chromium.launch()
    ctx = b.new_context(viewport={"width": 1440, "height": 900})
    page = ctx.new_page()
    api = []
    page.on("request", lambda r: api.append(r.url) if "/api/auth/" in r.url else None)

    # ================= A. full-page layout =================
    page.goto(f"{BASE}/login"); page.wait_for_selector(".auth-form")
    check("login: full page (no modal backdrop / X)", page.locator(".backdrop, .close-btn, .modal").count() == 0)
    box = page.locator(".auth-page").bounding_box()
    check("login: layout fills viewport", box["width"] >= 1439 and box["height"] >= 899, box)
    fi = page.locator(".form-inner").bounding_box()
    check("login: form ≤ 440px wide", fi["width"] <= 440, fi["width"])
    check("login: photo visible at 1440", page.locator(".photo-panel").is_visible())
    both_widths(page, "01_login")
    page.set_viewport_size({"width": 899, "height": 900})
    check("< 900px: photo hidden", not page.locator(".photo-panel").is_visible())
    page.set_viewport_size({"width": 1440, "height": 900})
    page.click(".brand"); page.wait_for_url("**/home")
    check("KinRai logo → /home", page.url.endswith("/home"))
    page.goto(f"{BASE}/signup"); page.wait_for_selector("#reg-email")
    check("/signup redirects to /register", page.url.endswith("/register"), page.url)

    # ================= A2. ปุ่มตาในช่องรหัสผ่าน + ระยะขอบมือถือ (360px) =================
    m = b.new_context(viewport={"width": 360, "height": 740}).new_page()
    for path, ids in (("login", ["#login-password"]), ("register", ["#reg-password", "#reg-confirm"])):
        m.goto(f"{BASE}/{path}"); m.wait_for_selector(ids[-1])
        lx = m.locator(".auth-field > label").first.bounding_box()["x"]
        check(f"{path} 360px: ป้ายช่องห่างขอบจอ ≥ 24px, ไม่มี scroll แนวนอน",
              lx >= 24 and m.evaluate("document.documentElement.scrollWidth") <= 360, lx)
        for i in ids:
            t = m.locator(f"{i} ~ .pw-toggle"); bb = t.bounding_box()
            check(f"{path} {i}: ปุ่มตา ≥ 44×44, aria-label 'แสดงรหัสผ่าน', autocomplete คงเดิม",
                  bb["width"] >= 44 and bb["height"] >= 44 and t.get_attribute("aria-label") == "แสดงรหัสผ่าน"
                  and m.get_attribute(i, "autocomplete") in ("current-password", "new-password"), bb)
        first = m.locator(f"{ids[0]} ~ .pw-toggle"); first.click(); m.wait_for_timeout(300)
        types = [m.get_attribute(i, "type") for i in ids]
        check(f"{path}: กดตาช่องแรก → แสดงเฉพาะช่องนั้น + aria-label 'ซ่อนรหัสผ่าน'",
              types[0] == "text" and all(x == "password" for x in types[1:]) and first.get_attribute("aria-label") == "ซ่อนรหัสผ่าน", types)
        first.click(); m.wait_for_timeout(300)
        check(f"{path}: กดอีกครั้ง → ซ่อนกลับ", m.get_attribute(ids[0], "type") == "password")
    m.close()

    # ================= B. Register email =================
    labels = page.locator(".auth-field > label").all_inner_texts()
    check("register field order", labels == ["Username", "Email", "Password", "Confirm Password"], labels)
    check("email input type/autocomplete", page.get_attribute("#reg-email", "type") == "email"
          and page.get_attribute("#reg-email", "autocomplete") == "email")
    both_widths(page, "02_register")
    api.clear(); page.click(".auth-submit"); page.wait_for_selector("#reg-email-error")
    check("register blank → 4 errors incl. email, no request", len(errs(page)) == 4 and "กรุณากรอกอีเมล" in errs(page)
          and not api, errs(page))
    both_widths(page, "03_register_errors")
    m = b.new_context(viewport={"width": 390, "height": 664}).new_page()
    m.goto(f"{BASE}/register"); m.wait_for_selector(".auth-form"); m.click(".auth-submit"); m.wait_for_selector("#reg-email-error")
    m.locator(".auth-footer .auth-link").scroll_into_view_if_needed()
    check("390px: errors push form, page scrolls to bottom link, no h-scroll",
          m.evaluate("document.documentElement.scrollHeight > innerHeight && scrollY > 0")
          and m.locator(".auth-footer .auth-link").is_visible() and m.evaluate("document.documentElement.scrollWidth") <= 390)
    m.close()
    page.fill("#reg-username", f"Reg{R}"); page.fill("#reg-email", "reg@example"); page.fill("#reg-password", PW)
    page.fill("#reg-confirm", PW)
    check("bad email format → error under email", page.inner_text("#reg-email-error") == "รูปแบบอีเมลไม่ถูกต้อง")
    page.fill("#reg-email", E1.upper()); page.click(".auth-submit"); page.wait_for_selector("#reg-email-error")
    check("duplicate email (different case) → 409 under email", page.inner_text("#reg-email-error") == "อีเมลนี้ถูกใช้แล้ว")
    U2, E2 = f"Flow{R}", f"flow{R}@example.com"
    page.fill("#reg-username", U2); page.fill("#reg-email", f"  {E2.upper()} "); page.click(".auth-submit")
    page.wait_for_url("**/home", timeout=8000)
    check("register with email succeeds → home logged in", page.locator(".profile-btn").count() == 1)
    check("DB email lower-cased", sql(f"select email from users where username='{U2}'") == E2)
    page.goto(f"{BASE}/profile"); page.click(".logout-btn"); page.click(".cd-confirm"); page.wait_for_url("**/home"); page.wait_for_timeout(300)
    check("logout clears session", page.evaluate("!sessionStorage.getItem('kinrai_jwt_token') && !localStorage.getItem('kinrai_jwt_token')"))

    # ================= C. pop-up open/close/focus =================
    page.goto(f"{BASE}/login"); page.wait_for_selector(".auth-form")
    page.click("text=ลืมรหัสผ่าน?"); page.wait_for_selector(".fp-dialog")
    check("pop-up opens on top of Login (URL unchanged)", page.url.endswith("/login") and page.locator(".auth-form").count() >= 1)
    check("role=dialog + aria-modal", page.get_attribute(".fp-dialog", "role") == "dialog"
          and page.get_attribute(".fp-dialog", "aria-modal") == "true")
    page.wait_for_timeout(100)
    check("focus moved into pop-up (#fp-email)", page.evaluate("document.activeElement.id") == "fp-email")
    check("background scroll locked", page.evaluate("document.body.style.overflow") == "hidden")
    stayed = True
    for _ in range(12):
        page.keyboard.press("Tab"); stayed &= active_in_dialog(page)
    for _ in range(6):
        page.keyboard.press("Shift+Tab"); stayed &= active_in_dialog(page)
    check("focus trap: Tab / Shift+Tab stay inside pop-up", stayed)
    both_widths(page, "04_popup_step1")
    page.keyboard.press("Escape"); page.wait_for_timeout(200)
    check("Esc closes (step 1) + focus back on 'ลืมรหัสผ่าน?'", page.locator(".fp-dialog").count() == 0
          and page.evaluate("document.activeElement.textContent.trim()") == "ลืมรหัสผ่าน?"
          and page.evaluate("document.body.style.overflow") != "hidden")
    page.click("text=ลืมรหัสผ่าน?"); page.wait_for_selector(".fp-dialog"); page.click(".fp-close"); page.wait_for_timeout(200)
    check("X closes (step 1)", page.locator(".fp-dialog").count() == 0)
    page.click("text=ลืมรหัสผ่าน?"); page.wait_for_selector(".fp-dialog"); page.mouse.click(10, 10); page.wait_for_timeout(200)
    check("backdrop click closes (step 1)", page.locator(".fp-dialog").count() == 0)

    # ---- step 1 errors (D) ----
    page.click("text=ลืมรหัสผ่าน?"); page.wait_for_selector("#fp-email")
    page.click(".fp-body .auth-submit"); page.wait_for_selector("#fp-email-error")
    check("blank email → error, no step change", page.inner_text("#fp-email-error") == "กรุณากรอกอีเมล")
    page.fill("#fp-email", f"nobody{R}@example.com"); page.click(".fp-body .auth-submit")
    page.wait_for_selector("#fp-email-error:has-text('ไม่พบอีเมล')")
    check("404 → error under email, stays step 1", page.inner_text("#fp-email-error") == "ไม่พบอีเมลนี้ในระบบ กรุณาตรวจสอบอีกครั้ง"
          and page.locator("#fp-email").count() == 1)
    both_widths(page, "05_popup_step1_404")

    def fake(status, body):
        page.route("**/api/auth/forgot-password", lambda r: r.fulfill(status=status, content_type="application/json",
                                                                       body=json.dumps(body)))
    fake(503, {"error": "MAIL_DELIVERY_FAILED", "message": "ส่งอีเมลไม่สำเร็จ กรุณาลองใหม่ภายหลัง"})
    page.fill("#fp-email", E1); page.click(".fp-body .auth-submit"); page.wait_for_selector(".fp-body .auth-form-error")
    check("503 → mail failure message, stays step 1", page.inner_text(".fp-body .auth-form-error") == "ส่งอีเมลไม่สำเร็จ กรุณาลองใหม่ภายหลัง"
          and page.locator("#fp-email").count() == 1)
    page.unroute("**/api/auth/forgot-password")
    fake(429, {"error": "IP_RATE_LIMITED", "message": "x", "retryAfterSeconds": 300})
    page.click(".fp-body .auth-submit"); page.wait_for_timeout(300)
    check("429 IP limit → 'ลองใหม่อีกครั้งในอีกสักครู่'", page.inner_text(".fp-body .auth-form-error") == "ลองใหม่อีกครั้งในอีกสักครู่")
    page.unroute("**/api/auth/forgot-password")
    held = []
    page.route("**/api/auth/forgot-password", lambda r: held.append(r))
    page.click(".fp-body .auth-submit")
    while not held: page.wait_for_timeout(50)
    page.wait_for_selector(".fp-body .auth-submit:disabled .auth-spinner", timeout=2000)
    page.click(".fp-body .auth-submit", force=True); page.wait_for_timeout(200)
    check("sending: button disabled + 'กำลังส่งรหัส...' + no double request", len(held) == 1
          and "กำลังส่งรหัส" in page.inner_text(".fp-body .auth-submit"))
    held[0].continue_(); page.unroute("**/api/auth/forgot-password")

    # ---- step 2: indicator, back, confirm-close ----
    page.wait_for_selector(".auth-otp input")
    check("200 → step 2, indicator at 2", page.locator(".fp-steps li.current").inner_text() == "2"
          and page.locator(".fp-steps li.done").count() == 1)
    both_widths(page, "06_popup_step2")
    page.click(".fp-back"); page.wait_for_selector("#fp-email")
    check("back from step 2 → step 1 (email kept)", page.input_value("#fp-email") == E1)
    page.route("**/api/auth/forgot-password", lambda r: r.fulfill(status=200, content_type="application/json",
               body=json.dumps({"message": "ok", "cooldownSeconds": 60, "expiresInSeconds": 300})))
    page.click(".fp-body .auth-submit"); page.wait_for_selector(".auth-otp input")   # กลับขั้น 2 (ไม่ยิง backend จริง: cooldown)
    page.unroute("**/api/auth/forgot-password")
    page.keyboard.press("Escape"); page.wait_for_selector(".fp-confirm")
    check("Esc on step 2 → asks confirmation", page.locator(".fp-dialog").count() == 1
          and page.evaluate("document.activeElement.textContent.trim()") == "ทำต่อ")
    shot(page, "07_popup_confirm_close_1440")
    page.click(".fp-confirm-stay"); page.wait_for_timeout(200)
    check("'ทำต่อ' keeps step 2", page.locator(".fp-confirm").count() == 0 and page.locator(".auth-otp").count() == 1)
    page.mouse.click(10, 10); page.wait_for_selector(".fp-confirm")
    check("backdrop on step 2 → asks confirmation", page.locator(".fp-confirm").count() == 1)
    page.keyboard.press("Escape"); page.wait_for_timeout(150)
    page.click(".fp-close"); page.wait_for_selector(".fp-confirm"); page.click(".fp-confirm-leave"); page.wait_for_timeout(200)
    check("X → confirm → 'ปิดหน้าต่าง' closes + focus returns", page.locator(".fp-dialog").count() == 0
          and page.evaluate("document.activeElement.textContent.trim()") == "ลืมรหัสผ่าน?")
    page.click("text=ลืมรหัสผ่าน?"); page.wait_for_selector(".fp-dialog")
    check("reopen starts at step 1 (empty)", page.locator("#fp-email").count() == 1 and page.input_value("#fp-email") == ""
          and page.locator(".fp-steps li.current").inner_text() == "1")
    page.keyboard.press("Escape")

    # ---- old URL ----
    page.goto(f"{BASE}/forgot-password"); page.wait_for_selector(".fp-dialog")
    page.wait_for_timeout(300)
    check("/forgot-password → /login + pop-up open (query cleaned)", page.url.endswith("/login") and "forgot" not in page.url, page.url)
    page.keyboard.press("Escape")

    # ================= Full flow (Mailpit) =================
    page.goto(f"{BASE}/login"); page.wait_for_selector(".auth-form")
    page.click("text=ลืมรหัสผ่าน?"); page.fill("#fp-email", E2.upper()); page.click(".fp-body .auth-submit")
    page.wait_for_selector(".auth-otp input")
    otp1 = latest_otp(E2)
    check("flow: OTP received in Mailpit", otp1 is not None)
    boxes = page.locator(".auth-otp input"); boxes.nth(0).focus(); page.keyboard.type("a1"); page.keyboard.type("2")
    check("otp boxes: letters ignored, auto-advance", [boxes.nth(i).input_value() for i in range(2)] == ["1", "2"]
          and page.evaluate("[...document.querySelectorAll('.auth-otp input')].indexOf(document.activeElement)") == 2)
    page.keyboard.press("Backspace")
    check("otp boxes: backspace moves back", page.evaluate("[...document.querySelectorAll('.auth-otp input')].indexOf(document.activeElement)") == 1)
    paste_otp(page, otp1); page.click(".fp-body .auth-submit"); page.wait_for_selector("#fp-new")
    check("flow: step 3, indicator at 3", page.locator(".fp-steps li.current").inner_text() == "3")
    page.fill("#fp-new", "Qq2468@10"); page.click("#fp-new + .auth-icon-btn"); page.wait_for_timeout(150)
    check("eye toggle shows password", page.get_attribute("#fp-new", "type") == "text")
    both_widths(page, "08_popup_step3")
    # back from step 3 → step 2 (code consumed) → resend new code (bypass 60s cooldown for test speed)
    page.click(".fp-back"); page.wait_for_selector(".auth-otp input")
    check("back from step 3 → step 2 with 'request new code' hint", "ส่งรหัสอีกครั้ง" in page.inner_text(".auth-success"))
    sql(f"update password_reset_otp set created_at = created_at - interval '61 seconds' where email='{E2}'")
    page.click(".resend"); page.wait_for_selector(".auth-success:has-text('ส่งรหัสยืนยันใหม่แล้ว')")
    otp2 = latest_otp(E2)
    paste_otp(page, otp2); page.click(".fp-body .auth-submit"); page.wait_for_selector("#fp-new")
    page.fill("#fp-new", PW); page.fill("#fp-confirm", PW); page.click(".fp-body .auth-submit")
    page.wait_for_selector("#fp-new-error")
    check("same as old password → error", "ไม่ซ้ำ" in page.inner_text("#fp-new-error"))
    page.fill("#fp-new", "Qq2468@10"); page.fill("#fp-confirm", "Qq2468@10"); page.click(".fp-body .auth-submit")
    page.wait_for_selector(".auth-success"); page.wait_for_timeout(200)
    check("flow: pop-up closes + success message on Login", page.locator(".fp-dialog").count() == 0
          and page.inner_text(".auth-form .auth-success") == "เปลี่ยนรหัสผ่านสำเร็จ กรุณาเข้าสู่ระบบด้วยรหัสใหม่")
    both_widths(page, "09_login_success")
    page.fill("#login-username", U2); page.fill("#login-password", "Qq2468@10"); page.click(".auth-submit")
    page.wait_for_url("**/home", timeout=8000)
    check("flow: login with the new password", page.locator(".profile-btn").count() == 1)
    b.close()

    # ================= Remember me (unchanged behaviour) =================
    for remember in (True, False):
        prof = os.path.join(S, f"profile3_{remember}"); shutil.rmtree(prof, ignore_errors=True)
        c2 = p.chromium.launch_persistent_context(prof, viewport={"width": 1280, "height": 800})
        pg = c2.new_page(); pg.goto(f"{BASE}/login"); pg.wait_for_selector(".auth-form")
        pg.fill("#login-username", U2); pg.fill("#login-password", "Qq2468@10")
        if remember: pg.check(".auth-remember input")
        pg.click(".auth-submit"); pg.wait_for_url("**/home"); c2.close()
        c2 = p.chromium.launch_persistent_context(prof, viewport={"width": 1280, "height": 800})
        pg = c2.new_page(); pg.goto(f"{BASE}/home"); pg.wait_for_selector(".navbar")
        check(f"remember={remember}: reopen browser → logged in = {remember}", (pg.locator(".profile-btn").count() == 1) == remember)
        c2.close(); shutil.rmtree(prof, ignore_errors=True)

print("\n".join(results))
print(f"\n{sum(x.startswith('PASS') for x in results)}/{len(results)} passed")
