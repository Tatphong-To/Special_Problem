"""Playwright: หน้าโปรไฟล์ "บัญชีของฉัน" (4300 → backend 8082). ไม่พิมพ์รหัสผ่าน/token."""
import e2e_config
import json, os, random, subprocess
import requests
from playwright.sync_api import sync_playwright

BASE = e2e_config.BASE
API = e2e_config.API
S = e2e_config.OUT
SHOTS = os.path.join(S, "shots_profile"); os.makedirs(SHOTS, exist_ok=True)
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชี/ข้อมูลของรอบนี้ตอนจบ แม้ล้มกลางทาง
import stub_images  # noqa: F401  — ห้ามยิง aroifin.com (AGENTS.md)
PW = e2e_config.PW
NEW_PW = e2e_config.NEW_PW
results = []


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


def ui_login(page, user, pw=PW):
    page.wait_for_selector("#login-username")
    page.fill("#login-username", user); page.fill("#login-password", pw); page.click(".auth-submit")


def save_btn(page):
    """ปุ่ม "บันทึก" ท้ายฟอร์ม (โหมดแก้ไข) — กดไม่ได้จนกว่าจะแก้ / มี error"""
    page.wait_for_timeout(120)
    return page.locator(".section >> nth=0 >> .form-save")


def shot(page, name):
    w = page.viewport_size
    page.set_viewport_size({"width": 1440, "height": 900}); page.wait_for_timeout(250)
    page.screenshot(path=os.path.join(SHOTS, f"{name}_1440.png"))
    page.set_viewport_size({"width": 390, "height": 844}); page.wait_for_timeout(250)
    page.screenshot(path=os.path.join(SHOTS, f"{name}_390.png"), full_page=True)
    check(f"{name}: no horizontal scroll at 390", page.evaluate("document.documentElement.scrollWidth") <= 390,
          page.evaluate("document.documentElement.scrollWidth"))
    page.set_viewport_size(w); page.wait_for_timeout(150)


U = f"Prof{R}"; register(U)
N = f"Noem{R}"; register(N, email=False)
OTHER = f"Othr{R}"; register(OTHER)

with sync_playwright() as p:
    b = p.chromium.launch()
    ctx = b.new_context(viewport={"width": 1440, "height": 900})
    page = ctx.new_page()

    # ---------- guard + returnUrl ----------
    page.goto(f"{BASE}/profile")
    page.wait_for_function("location.pathname === '/login'")
    check("not logged in → /login with returnUrl", "returnUrl=%2Fprofile" in page.url, page.url)
    ui_login(page, U)
    page.wait_for_function("location.pathname === '/profile'", timeout=8000)
    page.wait_for_selector(".info")
    check("login → back to /profile", page.url.endswith("/profile"))

    # ---------- view ----------
    info = page.inner_text(".section >> nth=0")
    check("view: username + email shown", U in info and f"{U.lower()}@example.com" in info)
    check("view: empty values shown as '-' (muted)", page.locator(".info dd.muted").count() == 4,
          page.locator(".info dd.muted").count())
    check("view: password masked, no real value", "••••••••" in page.inner_text(".section >> nth=1"))
    check("navbar: username pill + initial avatar (opens user menu)",
          page.inner_text(".profile-btn .profile-name") == U and page.get_attribute(".profile-btn", "aria-haspopup") == "menu"
          and page.locator(".profile-btn .ua-initial").inner_text().upper() == U[0].upper())
    check("sidebar: 'สวัสดี username' + active 'บัญชีของฉัน'", f"สวัสดี {U}" in page.inner_text(".hello")
          and "บัญชีของฉัน" in page.inner_text(".menu-item.active"))
    check("navbar 'ประวัติ' → /history", page.get_attribute("a.nav-link:has-text('ประวัติ')", "href") == "/history")

    # ---------- edit-mode button states ----------
    page.click(".section >> nth=0 >> .edit-link")
    page.wait_for_selector("#pf-username")
    check("enter edit → footer 'ยกเลิก' + 'บันทึก' (disabled until changed)", save_btn(page).is_disabled()
          and save_btn(page).inner_text().strip() == "บันทึก" and page.locator(".form-actions .form-cancel").inner_text().strip() == "ยกเลิก")
    check("username counter n/20", page.inner_text(".counter") == f"{len(U)}/20", page.inner_text(".counter"))
    page.fill("#pf-username", U + "x")
    check("typing → 'บันทึก' enabled", save_btn(page).is_enabled())
    page.fill("#pf-username", U + " ")
    check("revert (trailing space) → 'บันทึก' disabled again", save_btn(page).is_disabled())
    page.fill("#pf-username", U)
    page.fill("#pf-age", "200")
    check("error → save visible but disabled + error under field",
          save_btn(page).is_visible() and save_btn(page).is_disabled()
          and "1-120" in page.inner_text(".field:has(#pf-age) .field-error"))
    page.fill("#pf-age", "")
    page.keyboard.press("Escape")
    page.wait_for_timeout(200)
    check("Esc with no change → exits edit", page.locator("#pf-username").count() == 0)
    page.click(".section >> nth=0 >> .edit-link"); page.wait_for_selector("#pf-age")
    page.fill("#pf-age", "20")
    page.keyboard.press("Escape"); page.wait_for_selector(".cd-dialog")
    check("Esc with change → discard confirm", "ทิ้งการแก้ไข" in page.inner_text(".cd-dialog"))
    page.click(".cd-cancel"); page.wait_for_timeout(150)
    check("'แก้ไขต่อ' keeps edit + value", page.input_value("#pf-age") == "20")
    page.click(".form-actions .form-cancel"); page.wait_for_selector(".cd-dialog")
    check("footer 'ยกเลิก' with change → same discard confirm", "ทิ้งการแก้ไข" in page.inner_text(".cd-dialog"))
    page.click(".cd-cancel"); page.wait_for_timeout(150)
    page.set_viewport_size({"width": 390, "height": 844}); page.wait_for_timeout(250)
    page.evaluate("document.querySelector('.field:has(#pf-weight)').scrollIntoView({block: 'center'})"); page.wait_for_timeout(250)
    fa = page.evaluate("(() => { const r = document.querySelector('.form-actions').getBoundingClientRect(); return [r.top, r.bottom, innerHeight]; })()")
    check("390 edit mode: 'ยกเลิก' / 'บันทึก' stuck to the bottom of the screen while scrolling the form",
          fa[1] <= fa[2] + 1 and fa[2] - fa[1] <= 2 and page.locator(".form-save").is_enabled(), fa)
    page.set_viewport_size({"width": 1440, "height": 900}); page.wait_for_timeout(200)
    shot(page, "02_edit_save_state")

    # ---------- leave page while dirty ----------
    page.click("a.nav-link:has-text('หน้าหลัก')"); page.wait_for_selector(".cd-dialog")
    check("navigate away while dirty → asked", page.url.endswith("/profile"))
    page.click(".cd-cancel"); page.wait_for_timeout(200)
    check("cancel → still on /profile with edit", page.url.endswith("/profile") and page.input_value("#pf-age") == "20")

    # ---------- save profile ----------
    NEWU = f"Prof{R}b"
    page.fill("#pf-username", NEWU)
    page.click(".gender-opt[data-value=female]")
    page.fill("#pf-weight", "60.5"); page.fill("#pf-height", "165")
    page.click(".section >> nth=0 >> .form-save")
    page.wait_for_selector(".toast")
    check("save → toast 'บันทึกข้อมูลแล้ว'", "บันทึกข้อมูลแล้ว" in page.inner_text(".toast"))
    info = page.inner_text(".section >> nth=0")
    check("view updated with units (กก./ซม.)", NEWU in info and "60.5" in info and "กก." in info and "165" in info
          and "ซม." in info and "ผู้หญิง" in info and "20" in info)
    check("navbar + sidebar name updated immediately", page.inner_text(".profile-btn .profile-name") == NEWU
          and f"สวัสดี {NEWU}" in page.inner_text(".hello"))
    check("DB updated", sql(f"select age||'|'||gender||'|'||weight_kg||'|'||height_cm from users where username='{NEWU}'")
          == "20|female|60.50|165.00")
    shot(page, "01_view")

    # ---------- duplicate username 409 ----------
    page.click(".section >> nth=0 >> .edit-link"); page.wait_for_selector("#pf-username")
    page.fill("#pf-username", OTHER.upper()); page.click(".section >> nth=0 >> .form-save")
    page.wait_for_selector(".field:has(#pf-username) .field-error")
    check("username taken (other case) → 409 at field", "ถูกใช้แล้ว" in page.inner_text(".field:has(#pf-username) .field-error"))
    page.fill("#pf-username", NEWU)
    shot(page, "03_edit_cancel_state")

    # ---------- other field without email → no pop-up ----------
    page.fill("#pf-age", "21"); page.click(".section >> nth=0 >> .form-save")
    page.wait_for_selector(".info")
    check("save personal data → no email pop-up", page.locator(".ce-dialog").count() == 0
          and sql(f"select age from users where username='{NEWU}'") == "21")

    # ---------- email change (pop-up 2 ชั้น — รายละเอียดอยู่ใน ui_email_change.py) ----------
    page.click(".section >> nth=0 >> .edit-link"); page.wait_for_selector(".email-readonly")
    check("edit mode: email read-only + small 'เปลี่ยน' button in the box (aria-label 'เปลี่ยนอีเมล', no input)",
          page.locator("#pf-email").count() == 0 and page.inner_text(".email-readonly .email-action").strip() == "เปลี่ยน"
          and page.get_attribute(".email-readonly .email-action", "aria-label") == "เปลี่ยนอีเมล")
    NEW_EMAIL = f"new.{R}@example.com"
    page.fill("#pf-age", "22")
    page.click(".email-readonly .email-action"); page.wait_for_selector("#ce-password")
    shot(page, "04_email_password_popup")
    page.fill("#ce-password", PW); page.click(".ce-submit"); page.wait_for_selector("#ce-email")
    page.fill("#ce-email", NEW_EMAIL); page.click(".ce-submit"); page.wait_for_selector(".auth-otp")
    otp = None
    for _ in range(40):
        msgs = requests.get(e2e_config.MAIL + "/api/v1/search", params={"query": f'to:"{NEW_EMAIL}"'}).json().get("messages", [])
        if msgs:
            text = requests.get(f"{e2e_config.MAIL}/api/v1/message/{max(msgs, key=lambda m: m['Created'])['ID']}").json()["Text"]
            otp = __import__("re").search(r"(?<![0-9])([0-9]{6})(?![0-9])", text).group(1)
            break
        page.wait_for_timeout(250)
    page.locator(".auth-otp input").first.click(); page.keyboard.type(otp)
    page.click(".ce-submit"); page.wait_for_selector(".ce-done-art"); page.click(".ce-submit")
    page.wait_for_selector(".ce-dialog", state="detached")
    check("email changed via OTP; pending edit (age 22) untouched until saved",
          sql(f"select email||'|'||age from users where username='{NEWU}'") == f"{NEW_EMAIL}|21"
          and page.input_value("#pf-age") == "22" and page.inner_text(".email-value").strip() == NEW_EMAIL)
    page.click(".section >> nth=0 >> .form-save"); page.wait_for_selector(".toast")
    page.wait_for_timeout(300)
    check("then save personal data separately", sql(f"select age from users where username='{NEWU}'") == "22")

    # ---------- password (pop-up OTP ทางอีเมล — รายละเอียดอยู่ใน ui_password_otp.py) ----------
    page.click("#pw-edit-btn"); page.wait_for_selector(".cp-dialog")
    check("password 'แก้ไข' → OTP pop-up with account email (readonly)", page.input_value("#cp-email") == NEW_EMAIL
          and page.get_attribute("#cp-email", "readonly") is not None)
    page.click(".cp-submit"); page.wait_for_selector("text=กรอกรหัสยืนยัน")
    otp = None
    for _ in range(40):
        msgs = requests.get(e2e_config.MAIL + "/api/v1/search", params={"query": f'to:"{NEW_EMAIL}"'}).json().get("messages", [])
        if msgs:
            text = requests.get(f"{e2e_config.MAIL}/api/v1/message/{max(msgs, key=lambda m: m['Created'])['ID']}").json()["Text"]
            otp = __import__("re").search(r"(?<![0-9])([0-9]{6})(?![0-9])", text).group(1)
            break
        page.wait_for_timeout(250)
    page.locator(".auth-otp input").first.click(); page.keyboard.type(otp)
    page.click(".cp-submit"); page.wait_for_selector("#cp-new")
    page.fill("#cp-new", NEW_PW); page.fill("#cp-confirm", NEW_PW)
    shot(page, "05_password_dialog")
    page.click(".cp-submit"); page.wait_for_selector(".toast:has-text('อุปกรณ์อื่น')")
    check("password changed toast", "อุปกรณ์อื่นจะต้องเข้าสู่ระบบใหม่" in page.inner_text(".toast")
          and page.locator(".cp-dialog").count() == 0)

    # ---------- avatar (mocked upload) ----------
    png = os.path.join(S, "avatar_test.png")
    with open(png, "wb") as f:
        f.write(bytes.fromhex("89504E470D0A1A0A0000000D49484452000000010000000108060000001F15C4890000000D49444154789C6360F8CFC0F01F0005000201E7D5D6CB0000000049454E44AE426082"))
    txt = os.path.join(S, "not_image.txt"); open(txt, "w").write("hello")
    page.set_input_files(".file-input", txt)
    page.wait_for_selector(".avatar-error")
    check("wrong file type → error before upload", "JPEG, PNG หรือ WebP" in page.inner_text(".avatar-error"))
    me = requests.get(f"{API}/api/users/me", headers={"Authorization": "Bearer " + page.evaluate(
        "localStorage.getItem('kinrai_jwt_token') || sessionStorage.getItem('kinrai_jwt_token')")}).json()
    mock_url = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="
    me["avatarUrl"] = mock_url
    page.route("**/api/users/me/avatar", lambda r: r.fulfill(status=200, content_type="application/json", body=json.dumps(me))
               if r.request.method == "POST" else r.continue_())
    page.set_input_files(".file-input", png)
    page.wait_for_selector(".tool-save")
    check("preview + 'บันทึกรูป' / 'ยกเลิก' before upload", page.locator(".tool-cancel").count() == 1
          and page.get_attribute(".avatar-lg img", "src").startswith("blob:"))
    page.click(".tool-save"); page.wait_for_function("!document.querySelector('.tool-save')")
    page.wait_for_timeout(200)
    check("upload → sidebar + navbar avatar updated", page.get_attribute(".avatar-lg img", "src") == mock_url
          and page.get_attribute(".profile-btn img", "src") == mock_url)
    page.unroute("**/api/users/me/avatar")
    # ไม่ยิง Cloudinary จริง (backend/.env อาจตั้งค่าแล้ว) — จำลอง 503 แบบที่ backend ตอบ
    page.route("**/api/users/me/avatar", lambda r: r.fulfill(status=503, content_type="application/json", body=json.dumps(
        {"error": "AVATAR_UPLOAD_FAILED", "message": "อัปโหลดรูปไม่สำเร็จ กรุณาลองใหม่"})))
    page.set_input_files(".file-input", png); page.wait_for_selector(".tool-save"); page.click(".tool-save")
    page.wait_for_selector(".avatar-error")
    page.unroute("**/api/users/me/avatar")
    check("upload 503 → message 'อัปโหลดรูปไม่สำเร็จ กรุณาลองใหม่'", "อัปโหลดรูปไม่สำเร็จ กรุณาลองใหม่" in page.inner_text(".avatar-error"))
    page.click(".tool-cancel")

    # ---------- history tab ----------
    page.click(".menu-item:has-text('ประวัติ')"); page.wait_for_url("**/history")
    page.wait_for_selector("#hero-title")
    check("sidebar 'ประวัติ' → /history (หน้าประวัติการใช้งาน)", page.url.endswith("/history")
          and "ประวัติการใช้งานของคุณ" in page.inner_text("#hero-title"))
    page.go_back(); page.wait_for_url("**/profile"); page.wait_for_selector(".menu-item")

    # ---------- logout ----------
    page.click(".logout-btn"); page.wait_for_selector(".cd-dialog")
    check("logout confirm text", "ต้องการออกจากระบบใช่ไหม" in page.inner_text(".cd-dialog"))
    page.click(".cd-confirm"); page.wait_for_url("**/home")
    check("logout → home + login button + tokens cleared", page.locator(".login-btn").count() == 1
          and page.evaluate("!localStorage.getItem('kinrai_jwt_token') && !sessionStorage.getItem('kinrai_jwt_token')"))
    page.goto(f"{BASE}/profile"); page.wait_for_function("location.pathname === '/login'")
    check("after logout /profile → login", "/login" in page.url)
    ui_login(page, NEWU, PW); page.wait_for_timeout(800)
    check("old password rejected", page.url.split("?")[0].endswith("/login"))
    page.fill("#login-password", NEW_PW); page.click(".auth-submit")
    page.wait_for_function("location.pathname === '/profile'", timeout=8000)
    check("login with new password → back to /profile", page.url.endswith("/profile"))

    # ---------- account without email ----------
    page.wait_for_selector(".logout-btn")
    page.click(".logout-btn"); page.click(".cd-confirm"); page.wait_for_url("**/home")
    page.goto(f"{BASE}/login?returnUrl=%2Fprofile"); ui_login(page, N)
    page.wait_for_selector(".info")
    check("no-email account → 'ยังไม่ได้เพิ่มอีเมล' + hint", "ยังไม่ได้เพิ่มอีเมล" in page.inner_text(".info")
          and "เพิ่มอีเมลเพื่อใช้กู้รหัสผ่าน" in page.inner_text(".info"))
    b.close()

for u in (NEWU, N, OTHER):
    sql(f"delete from users where username='{u}'")
print("\n".join(results)); print(f"\n{sum(r.startswith('PASS') for r in results)}/{len(results)} passed")
