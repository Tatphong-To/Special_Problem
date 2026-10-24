"""Playwright: preference pop-up + random mode page + quota display."""
import e2e_config
import quota_reset; quota_reset.reset()  # แยกโควตา guest/IP ของแต่ละชุดเทสต์
import json, os, random, subprocess, time
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401 — รูป aroifin ช้า

BASE = e2e_config.BASE
API = e2e_config.API
S = e2e_config.OUT
SHOTS = os.path.join(S, "shots_random"); os.makedirs(SHOTS, exist_ok=True)
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชี/ข้อมูลของรอบนี้ตอนจบ แม้ล้มกลางทาง
import settings_guard; settings_guard.use_defaults(R)   # คาดค่าตั้งเริ่มต้น — คืนค่าเดิมตอนจบ
PW = e2e_config.PW
results = []


def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


def sql(q):
    out = subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec",
                          "-tA", "-v", "ON_ERROR_STOP=1"], input=q, capture_output=True, text=True, encoding="utf-8")
    if out.returncode:
        raise RuntimeError(out.stderr)
    return out.stdout.strip()


def register(u):
    r = requests.post(f"{API}/api/auth/register", json={"username": u, "email": f"{u.lower()}@example.com",
                                                        "password": PW, "confirmPassword": PW})
    assert r.status_code == 201, r.text


def both(page, name):
    w = page.viewport_size
    page.set_viewport_size({"width": 1440, "height": 900}); page.wait_for_timeout(250)
    page.screenshot(path=os.path.join(SHOTS, f"{name}_1440.png"))
    page.set_viewport_size({"width": 390, "height": 844}); page.wait_for_timeout(250)
    page.screenshot(path=os.path.join(SHOTS, f"{name}_390.png"), full_page=True)
    check(f"{name}: no horizontal scroll at 390", page.evaluate("document.documentElement.scrollWidth") <= 390)
    page.set_viewport_size(w); page.wait_for_timeout(150)


def pressed(page):
    return page.eval_on_selector_all(".fpd-card[aria-pressed='true']", "els => els.map(e => e.dataset.key)")


def quota_text(page):
    page.wait_for_selector(".quota p", timeout=8000)
    return page.inner_text(".quota")


def ui_login(page, user):
    page.fill("#login-username", user); page.fill("#login-password", PW); page.click(".auth-submit")


def prefs_in_db(user):
    return sql(f"select coalesce(food_preferences::text,'NULL') from users where username='{user}'")


U = f"Ui{R}"; register(U)       # ผู้ใช้ที่ guest จะ login เข้ามา
V = f"First{R}"; register(V)    # ผู้ใช้ login ครั้งแรกจาก home

with sync_playwright() as p:
    b = p.chromium.launch()
    ctx = stub_images.fake_cdn_banner(b.new_context(viewport={"width": 1440, "height": 900}))   # V18: ยังไม่มีรูปของเรา → เติมรูปแบนเนอร์ปลอม
    page = ctx.new_page()
    spins = []
    page.on("request", lambda r: spins.append(r.url) if r.url.endswith("/random/spin") else None)

    # ================= guest: pop-up =================
    page.goto(f"{BASE}/home"); page.wait_for_selector(".navbar")
    page.click("text=เริ่มสุ่มเมนู"); page.wait_for_selector(".fpd-dialog")
    check("pop-up role=dialog aria-modal", page.get_attribute(".fpd-dialog", "role") == "dialog"
          and page.get_attribute(".fpd-dialog", "aria-modal") == "true")
    # ตัวเลือกที่ backend ซ่อน (app.non-meal.hidden-preferences — "รสหวาน") ไม่แสดง
    hidden_opts = requests.get(f"{API}/api/food-preferences/options").json()["hidden"]
    check(f"{9 - len(hidden_opts)} option cards are <button aria-pressed> (hidden {hidden_opts})",
          page.locator("button.fpd-card[aria-pressed]").count() == 9 - len(hidden_opts)
          and all(page.locator(f".fpd-card[data-key='{k}']").count() == 0 for k in hidden_opts))
    check("guest: nothing pre-selected; 'ไปกันต่อ' disabled", pressed(page) == [] and page.locator(".fpd-submit").is_disabled())
    both(page, "01_popup_empty")
    page.click(".fpd-card[data-key='spicy']"); page.click(".fpd-card[data-key='noodle']"); page.click(".fpd-card[data-key='clean']")
    page.click(".fpd-card[data-key='spicy']")  # ยกเลิก
    page.wait_for_timeout(200)  # eventCoalescing: DOM อัปเดตเฟรมถัดไป
    check("multi-select + toggle off", pressed(page) == ["clean", "noodle"] and not page.locator(".fpd-submit").is_disabled(),
          pressed(page))
    both(page, "02_popup_selected")
    page.set_viewport_size({"width": 1440, "height": 900})
    cols = page.evaluate("getComputedStyle(document.querySelector('.fpd-grid')).gridTemplateColumns.split(' ').length")
    page.set_viewport_size({"width": 800, "height": 900}); page.wait_for_timeout(100)
    cols_t = page.evaluate("getComputedStyle(document.querySelector('.fpd-grid')).gridTemplateColumns.split(' ').length")
    page.set_viewport_size({"width": 390, "height": 844}); page.wait_for_timeout(100)
    cols_m = page.evaluate("getComputedStyle(document.querySelector('.fpd-grid')).gridTemplateColumns.split(' ').length")
    page.set_viewport_size({"width": 1440, "height": 900})
    check("grid columns desktop/tablet/mobile = 4/3/3", (cols, cols_t, cols_m) == (4, 3, 3), (cols, cols_t, cols_m))
    ov = page.evaluate("(() => { const cs = getComputedStyle(document.querySelector('.fpd-backdrop')); return [cs.backgroundColor, cs.backdropFilter]; })()")
    check("pop-up backdrop transparent, no blur (--overlay-bg / --overlay-blur) — page behind stays visible", ov == ["rgba(0, 0, 0, 0)", "none"], ov)
    stayed = True
    for _ in range(14):
        page.keyboard.press("Tab")
        stayed &= page.evaluate("!!document.activeElement.closest('.fpd-dialog')")
    check("focus trap inside pop-up", stayed)
    page.keyboard.press("Escape"); page.wait_for_timeout(200)
    check("Esc closes, stays on /home", page.locator(".fpd-dialog").count() == 0 and page.url.endswith("/home"))
    page.click("text=เริ่มสุ่มเมนู"); page.wait_for_selector(".fpd-dialog")
    check("guest reopen → nothing pre-selected", pressed(page) == [])
    page.click(".fpd-close"); page.wait_for_timeout(200)
    check("X closes, stays on /home", page.locator(".fpd-dialog").count() == 0 and page.url.endswith("/home"))
    page.click("text=เริ่มสุ่มเมนู"); page.wait_for_selector(".fpd-dialog"); page.mouse.click(5, 5); page.wait_for_timeout(200)
    check("backdrop closes, stays on /home", page.locator(".fpd-dialog").count() == 0 and page.url.endswith("/home"))

    # ---- guest → random page ----
    page.click("text=เริ่มสุ่มเมนู"); page.click(".fpd-card[data-key='noodle']"); page.click(".fpd-submit"); page.click(".fpa-actions .fpd-submit")
    page.wait_for_url("**/recommend/random")
    page.wait_for_selector("a.nav-link.active:has-text('แนะนำ')", timeout=3000)  # routerLinkActive อัปเดตเฟรมถัดไป
    check("navbar 'แนะนำ' active", "active" in (page.get_attribute("a.nav-link:has-text('แนะนำ')", "class") or ""))
    check("breadcrumb", page.inner_text(".breadcrumb").replace("\n", " ").strip() == "แนะนำ / โหมดการสุ่มอาหาร")
    check("guest: 'คุณมีโอกาสอีก 1 ครั้ง' from backend", "คุณมีโอกาสอีก 1 ครั้ง" in quota_text(page), quota_text(page))
    check("guest: no 'ปรับความชอบ' link", page.locator(".adjust-link").count() == 0)
    store = page.evaluate("JSON.stringify([Object.assign({}, localStorage), Object.assign({}, sessionStorage), document.cookie])")
    cookies = ctx.cookies()
    check("guest: no preference in localStorage/sessionStorage/cookie",
          all(k not in store for k in ["noodle", "clean", "pref"]) and [c["name"] for c in cookies] == ["kr_anon"]
          and cookies[0]["httpOnly"] and "noodle" not in cookies[0]["value"], [c["name"] for c in cookies])

    # ---- banner rotation ----
    page.wait_for_selector(".dish-img.active", timeout=10000)
    first = page.get_attribute(".dish-img.active", "src")
    page.wait_for_timeout(3600)
    second = page.get_attribute(".dish-img.active", "src")
    check("banner auto-advances after ~3s", first != second)
    page.hover(".showcase"); page.wait_for_timeout(200)
    held = page.get_attribute(".dish-img.active", "src"); page.wait_for_timeout(4200)
    check("banner pauses on hover", page.get_attribute(".dish-img.active", "src") == held)
    page.mouse.move(5, 5)
    both(page, "03_random_guest_left")

    # ---- spin (held request) → result view ----
    pending = []
    page.route("**/api/recommend/random/spin", lambda r: pending.append(r))
    spins.clear()
    page.click(".spin-btn")
    while not pending: page.wait_for_timeout(50)
    page.wait_for_selector(".spin-btn:disabled .spinner", timeout=2000)
    page.click(".spin-btn", force=True); page.wait_for_timeout(200)
    check("spinning: button disabled + 'กำลังสุ่ม' + single request", len(spins) == 1 and "กำลังสุ่ม" in page.inner_text(".spin-btn"))
    pending[0].continue_(); page.unroute("**/api/recommend/random/spin")
    page.wait_for_selector(".result-card", timeout=15000)
    check("guest spin → result card + 'เหลือ 0 ครั้ง'", page.inner_text(".result-title").strip() != ""
          and "คุณมีโอกาสอีก 0 ครั้ง" in quota_text(page), quota_text(page))
    page.click(".respin-btn"); page.wait_for_selector(".quota-out")
    check("guest 'สุ่มใหม่' at 0 → 429 message + login invite", "วันนี้ใช้โควตาสุ่มครบแล้ว กลับมาใหม่พรุ่งนี้นะ" in quota_text(page)
          and "เพื่อรับสิทธิ์สุ่ม 5 ครั้งต่อวัน" in quota_text(page), quota_text(page))
    both(page, "04_random_guest_out")
    shown = page.inner_text(".result-title")
    page.reload(); page.wait_for_selector(".fpd-dialog")
    check("guest reload → preference lost → pop-up again (nothing selected)", pressed(page) == [])
    page.click(".fpd-card[data-key='salty']"); page.click(".fpd-submit"); page.click(".fpa-actions .fpd-submit")
    page.wait_for_selector(".result-card")
    check("guest reload → today's result restored + quota NOT reset (0)", page.inner_text(".result-title") == shown
          and "คุณมีโอกาสอีก 0 ครั้ง" in quota_text(page), quota_text(page))
    page.click(".respin-btn"); page.wait_for_selector(".quota-login a")
    page.click(".quota-login a"); page.wait_for_function("location.pathname === '/login'")
    check("login link carries returnUrl", "returnUrl=%2Frecommend%2Frandom" in page.url, page.url)
    page.wait_for_selector("#login-username")
    ui_login(page, U); page.wait_for_function("location.pathname === '/recommend/random'", timeout=8000)
    page.wait_for_selector(".fpd-dialog")
    check("login → back to random page; no prefs yet → pop-up", page.url.endswith("/recommend/random"))
    page.click(".fpd-card[data-key='fried']"); page.click(".fpd-card[data-key='sour']"); page.click(".fpd-submit"); page.click(".fpa-actions .fpd-submit")
    check("account quota 5 after guest used theirs (pre-spin view)", "คุณมีโอกาสอีก 5 ครั้ง" in quota_text(page)
          and page.locator(".result-card").count() == 0, quota_text(page))
    check("prefs saved to DB", prefs_in_db(U) == '["sour", "fried"]', prefs_in_db(U))

    # ================= logged in =================
    # "ปรับความชอบ" อยู่บนการ์ดก่อนสุ่มเท่านั้น
    page.click(".adjust-link"); page.wait_for_selector(".fpd-dialog")
    check("'ปรับความชอบ' opens with saved values pre-selected", sorted(pressed(page)) == ["fried", "sour"], pressed(page))
    page.click(".fpd-card[data-key='sour']"); page.click(".fpd-card[data-key='soup_curry']"); page.click(".fpd-submit"); page.click(".fpa-actions .fpd-submit")
    page.wait_for_timeout(500)
    check("'ปรับความชอบ' saves to DB, stays on page", prefs_in_db(U) == '["fried", "soup_curry"]'
          and page.locator(".fpd-dialog").count() == 0 and page.url.endswith("/recommend/random"), prefs_in_db(U))
    page.click(".adjust-link"); page.wait_for_selector(".fpd-dialog"); page.keyboard.press("Escape"); page.wait_for_timeout(200)
    check("closing 'ปรับความชอบ' keeps you on the page", page.url.endswith("/recommend/random"))
    both(page, "05_random_login_left")
    page.click(".spin-btn"); page.wait_for_selector(".result-card", timeout=15000)
    check("login spin → result card, N = 4", "คุณมีโอกาสอีก 4 ครั้ง" in quota_text(page), quota_text(page))
    first_pick = page.inner_text(".result-title")
    page.reload(); page.wait_for_selector(".result-card")
    check("reload after spin → same result, N stays 4, no pop-up", page.inner_text(".result-title") == first_pick
          and "คุณมีโอกาสอีก 4 ครั้ง" in quota_text(page) and page.locator(".fpd-dialog").count() == 0)
    page.goto(f"{BASE}/home"); page.wait_for_selector(".navbar"); page.click("text=เริ่มสุ่มเมนู")
    page.wait_for_url("**/recommend/random", timeout=5000)
    check("has prefs → 'เริ่มสุ่มเมนู' goes straight to random page", page.locator(".fpd-dialog").count() == 0)
    page.goto(f"{BASE}/profile"); page.click(".logout-btn"); page.click(".cd-confirm"); page.wait_for_url("**/home"); page.wait_for_timeout(300)
    page.goto(f"{BASE}/login"); ui_login(page, U); page.wait_for_url("**/home")
    page.goto(f"{BASE}/recommend/random"); page.wait_for_selector(".result-card")
    check("logout → login again → N still 4", "คุณมีโอกาสอีก 4 ครั้ง" in quota_text(page), quota_text(page))
    for n in (3, 2, 1, 0):
        page.click(".respin-btn")
        page.wait_for_selector(f".quota-left:has-text('{n}')", timeout=15000)
    page.click(".respin-btn"); page.wait_for_selector(".quota-out")
    check("login exhausted: 'สุ่มใหม่' → 429 message, no login invite", "วันนี้ใช้โควตาสุ่มครบแล้ว" in quota_text(page)
          and page.locator(".quota-login").count() == 0)
    check("5 spins today → 5 history rows for this user",
          sql(f"select count(*) from random_spin_history h join users u on u.id=h.user_id where u.username='{U}'") == "5")
    both(page, "06_random_login_out")

    # stale page → 429
    page.route("**/api/recommend/random/quota", lambda r: r.fulfill(status=200, content_type="application/json",
               body=json.dumps({"remaining": 2, "limit": 5, "resetsAt": "2026-10-03T00:00:00+07:00"})))
    page.reload(); page.wait_for_selector(".quota-left:has-text('2')")
    page.unroute("**/api/recommend/random/quota")
    page.click(".respin-btn"); page.wait_for_selector(".quota-out")
    check("stale N on screen + backend 429 → same 'used up' message", "วันนี้ใช้โควตาสุ่มครบแล้ว" in quota_text(page))
    b.close()

    # ================= first login from home =================
    b = p.chromium.launch()
    page = b.new_context(viewport={"width": 1440, "height": 900}).new_page()
    page.goto(f"{BASE}/login"); ui_login(page, V); page.wait_for_url("**/home")
    page.click("text=เริ่มสุ่มเมนู"); page.wait_for_selector(".fpd-dialog")
    check("first login: 'เริ่มสุ่มเมนู' → pop-up", pressed(page) == [])
    page.keyboard.press("Escape"); page.wait_for_timeout(200)
    check("close without choosing → not saved, still home", prefs_in_db(V) == "NULL" and page.url.endswith("/home"))
    page.click("text=เริ่มสุ่มเมนู"); page.click(".fpd-card[data-key='clean']"); page.click(".fpd-submit"); page.click(".fpa-actions .fpd-submit")
    page.wait_for_url("**/recommend/random")
    check("continue → saved to DB → random page", prefs_in_db(V) == '["clean"]')
    page.goto(f"{BASE}/home"); page.click("text=เริ่มสุ่มเมนู"); page.wait_for_url("**/recommend/random", timeout=5000)
    check("next time → straight to random page", page.locator(".fpd-dialog").count() == 0)
    # direct URL without prefs (new user) → pop-up; dismiss → home
    page.goto(f"{BASE}/profile"); page.click(".logout-btn"); page.click(".cd-confirm"); page.wait_for_url("**/home")
    W = f"Direct{R}"; register(W)
    page.goto(f"{BASE}/login"); ui_login(page, W); page.wait_for_url("**/home")
    page.goto(f"{BASE}/recommend/random"); page.wait_for_selector(".fpd-dialog")
    page.click(".fpd-close"); page.wait_for_url("**/home", timeout=5000)
    check("direct URL w/o prefs → pop-up; close → home", page.url.endswith("/home"))
    b.close()

print("\n".join(results)); print(f"\n{sum(r.startswith('PASS') for r in results)}/{len(results)} passed")
