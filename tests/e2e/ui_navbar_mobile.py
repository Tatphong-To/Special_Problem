"""Playwright: navbar ตามขนาดจอ — เมนู ☰ (≤ 767px), แท็บบรรทัดเดียว (768/1024/1440) และหน้าไม่พบ (route **). ไม่พิมพ์รหัสผ่าน/token."""
import e2e_config
import os, random
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401 — ดัก aroifin.com
from login_helper import fill_login

BASE, API, PW = e2e_config.BASE, e2e_config.API, e2e_config.PW
SHOTS = os.path.join(e2e_config.OUT, "shots_navbar_mobile"); os.makedirs(SHOTS, exist_ok=True)
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชีของรอบนี้ตอนจบ แม้ล้มกลางทาง
results = []
import atexit
atexit.register(lambda: print(chr(10).join(results)) if results and not results[-1].startswith("DONE") else None)


def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


def visible(page, sel):
    page.wait_for_timeout(150)   # eventCoalescing: DOM อัปเดตเฟรมถัดไป
    return page.locator(sel).first.is_visible()


def link_rows(page):
    """ความสูงแต่ละแท็บ + บรรทัดเดียวไหม (สูงไม่เกิน 1.6 เท่าของ line-height)"""
    return page.evaluate("""[...document.querySelectorAll('.nav-link')].map(a => {
        const r = a.getBoundingClientRect(), lh = parseFloat(getComputedStyle(a).lineHeight) || 24;
        return {h: r.height, one: a.scrollHeight <= lh * 1.6 + 12}; })""")


U = f"Nav{R}"
r = requests.post(f"{API}/api/auth/register", json={"username": U, "email": f"{U.lower()}@example.com",
                                                    "password": PW, "confirmPassword": PW})
assert r.status_code == 201, r.text

with sync_playwright() as p:
    b = p.chromium.launch()

    # ---------- 360 guest: ☰ ----------
    page = b.new_context(viewport={"width": 360, "height": 740}).new_page()
    page.goto(f"{BASE}/home", wait_until="domcontentloaded"); page.wait_for_selector(".menu-toggle")
    tg = page.locator(".menu-toggle")
    check("360: ปุ่ม ☰ แสดง, แท็บซ่อน", tg.is_visible() and not visible(page, ".nav-links"))
    box = tg.bounding_box()
    check("360: ปุ่ม ☰ ≥ 44×44", box["width"] >= 44 and box["height"] >= 44, box)
    check("360: aria-expanded=false, aria-controls=main-menu",
          tg.get_attribute("aria-expanded") == "false" and tg.get_attribute("aria-controls") == "main-menu")
    tg.click()
    check("360: กด ☰ → แผงเปิด, aria-expanded=true", visible(page, ".nav-links") and tg.get_attribute("aria-expanded") == "true")
    rows = link_rows(page)
    check("360: แผงมี 4 แท็บ แต่ละแถวสูง ≥ 44px", len(rows) == 4 and all(x["h"] >= 44 for x in rows), rows)
    wide = page.evaluate("document.documentElement.scrollWidth <= innerWidth")
    check("360: เปิดแผงแล้วไม่มี scroll แนวนอน", wide)
    page.screenshot(path=os.path.join(SHOTS, "360_open.png"))
    page.click(".nav-links a:has-text('วิเคราะห์')")
    page.wait_for_url("**/analysis")
    check("360: เลือกแท็บ → ไปหน้านั้น + แผงปิด", not visible(page, ".nav-links"))
    tg.click(); page.click(".nav-links a:has-text('วิเคราะห์')")
    check("360: เลือกแท็บของหน้าปัจจุบัน → แผงปิด", not visible(page, ".nav-links"))
    tg.click(); visible(page, ".nav-links"); page.keyboard.press("Escape")
    focused = page.evaluate("document.activeElement?.classList.contains('menu-toggle')")
    check("360: Esc → แผงปิด + focus กลับปุ่ม ☰", not visible(page, ".nav-links") and focused)
    tg.click(); visible(page, ".nav-links"); page.mouse.click(180, 650)
    check("360: คลิกนอกแผง → ปิด", not visible(page, ".nav-links"))
    tg.click(); tg.click()
    check("360: กด ☰ ซ้ำ → ปิด", not visible(page, ".nav-links"))
    page.context.close()

    # ---------- 360 login: ปุ่มผู้ใช้เหลือรูป, dropdown กับ ☰ ไม่เปิดพร้อมกัน ----------
    page = b.new_context(viewport={"width": 360, "height": 740}).new_page()
    page.goto(f"{BASE}/login", wait_until="domcontentloaded"); fill_login(page, U, PW)
    page.wait_for_url("**/home"); page.wait_for_selector(".profile-btn")
    check("360 login: ชื่อผู้ใช้แสดง (ย่อด้วย …), ปุ่มไม่ล้นจอ", visible(page, ".profile-name")
          and page.locator(".profile-btn").bounding_box()["x"] + page.locator(".profile-btn").bounding_box()["width"] <= 360)
    check("360 login: ปุ่มผู้ใช้มี aria-label ชื่อผู้ใช้", U in (page.get_attribute(".profile-btn", "aria-label") or ""))
    page.click(".menu-toggle"); visible(page, ".nav-links")
    page.click(".profile-btn")
    check("360 login: เปิดเมนูผู้ใช้ → แผง ☰ ปิด", visible(page, "#user-menu") and not visible(page, ".nav-links"))
    page.click(".menu-toggle")
    check("360 login: เปิด ☰ → เมนูผู้ใช้ปิด", visible(page, ".nav-links") and page.locator("#user-menu").count() == 0)
    page.screenshot(path=os.path.join(SHOTS, "360_login_open.png"))
    page.context.close()

    # ---------- 390: ชื่อผู้ใช้ยังแสดง ----------
    page = b.new_context(viewport={"width": 390, "height": 844}).new_page()
    page.goto(f"{BASE}/login", wait_until="domcontentloaded"); fill_login(page, U, PW)
    page.wait_for_url("**/home"); page.wait_for_selector(".profile-btn")
    check("390 login: ☰ แสดง, ชื่อผู้ใช้ยังแสดง (ย่อด้วย …)", visible(page, ".menu-toggle") and visible(page, ".profile-name"))
    page.context.close()

    # ---------- 768 / 1024 / 1440: แท็บแนวนอนบรรทัดเดียว ไม่มี ☰ ----------
    for w, h in [(768, 1024), (1024, 768), (1440, 900)]:
        for who in ("guest", "user"):
            page = b.new_context(viewport={"width": w, "height": h}).new_page()
            if who == "user":
                page.goto(f"{BASE}/login", wait_until="domcontentloaded"); fill_login(page, U, PW)
                page.wait_for_url("**/home"); page.wait_for_selector(".profile-btn")
            else:
                page.goto(f"{BASE}/home", wait_until="domcontentloaded"); page.wait_for_selector(".login-btn")
            rows = link_rows(page)
            check(f"{w} {who}: ไม่มี ☰, แท็บแสดง 4 อัน", not visible(page, ".menu-toggle") and visible(page, ".nav-links") and len(rows) == 4)
            check(f"{w} {who}: แท็บทุกอันบรรทัดเดียว", all(x["one"] for x in rows), rows)
            btn = ".profile-btn" if who == "user" else ".login-btn"
            bh = page.locator(btn).bounding_box()["height"]
            check(f"{w} {who}: ปุ่มขวาบรรทัดเดียว (สูง < 60)", bh < 60, bh)
            gap = page.evaluate(f"""(() => {{ const l = [...document.querySelectorAll('.nav-link')].at(-1).getBoundingClientRect();
                const b = document.querySelector('{btn}').getBoundingClientRect(); return b.left - l.right; }})()""")
            check(f"{w} {who}: ปุ่มขวาไม่ชิดแท็บสุดท้าย (≥ 16px)", gap >= 16, round(gap))
            page.screenshot(path=os.path.join(SHOTS, f"{w}_{who}.png"), clip={"x": 0, "y": 0, "width": w, "height": 110})
            page.context.close()

    # ---------- หน้าไม่พบ ----------
    for w, h in [(360, 740), (1440, 900)]:
        page = b.new_context(viewport={"width": w, "height": h}).new_page()
        page.goto(f"{BASE}/no-such-page/abc", wait_until="domcontentloaded"); page.wait_for_selector(".nf")
        check(f"404 {w}: มี navbar + หัวข้อ + ปุ่มกลับหน้าหลัก",
              visible(page, "app-navbar .navbar") and "ไม่พบหน้า" in page.inner_text("h1") and visible(page, ".nf-home"))
        hb = page.locator(".nf-home").bounding_box()
        check(f"404 {w}: ปุ่มกลับหน้าหลัก ≥ 44px สูง", hb["height"] >= 44, hb["height"])
        check(f"404 {w}: URL คงเดิม (ไม่ redirect)", page.url.endswith("/no-such-page/abc"))
        page.screenshot(path=os.path.join(SHOTS, f"404_{w}.png"))
        page.click(".nf-home"); page.wait_for_url("**/home")
        check(f"404 {w}: กดกลับหน้าหลัก → /home", page.url.endswith("/home"))
        page.context.close()
    b.close()

fails = [x for x in results if x.startswith("FAIL")]
results.append(f"DONE  {len(results) - len(fails)}/{len(results)} passed")
print(chr(10).join(results))
