"""ปุ่ม X ของหน้า Login/Register"""
import e2e_config
import os
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401  — ห้ามยิง aroifin.com (AGENTS.md)

BASE = e2e_config.BASE
S = e2e_config.shots("shots_close")
os.makedirs(S, exist_ok=True)
results = []


def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


def spa_go(page, path):
    """navigate ภายในแอป (เหมือนคลิกลิงก์) — ไม่ reload หน้า"""
    page.evaluate(f"history.pushState({{}}, '', '{path}'); dispatchEvent(new PopStateEvent('popstate', {{state: {{}}}}))")
    page.wait_for_timeout(400)


def path(page):
    return page.evaluate("location.pathname")


def close_box(page):
    return page.locator(".page-close").bounding_box()


with sync_playwright() as p:
    b = p.chromium.launch()
    page = b.new_context(viewport={"width": 1440, "height": 900}).new_page()

    # home → login (ปุ่ม "เข้าสู่ระบบ" บน navbar) → X → home
    page.goto(f"{BASE}/home"); page.wait_for_selector(".navbar")
    page.click(".navbar .login-btn"); page.wait_for_selector(".auth-form")
    bx = close_box(page)
    check("1440: X ~44px, ~24px from top/right, fully on screen",
          43 <= bx["width"] <= 45 and 22 <= bx["y"] <= 26 and 22 <= 1440 - (bx["x"] + bx["width"]) <= 26, bx)
    check("1440: X sits on the red side", bx["x"] > 720)
    check("X is <button aria-label='ปิด'>", page.evaluate("document.querySelector('.page-close').tagName") == "BUTTON"
          and page.get_attribute(".page-close", "aria-label") == "ปิด"
          and page.evaluate("getComputedStyle(document.querySelector('.page-close')).cursor") == "pointer")
    page.fill("#login-username", "somebody")  # มีข้อมูลค้าง → ไม่ถาม ออกเลย
    page.screenshot(path=f"{S}/login_1440.png")
    page.click(".page-close"); page.wait_for_timeout(300)
    check("home → login → X → home (no confirm with typed data)", path(page) == "/home", path(page))

    # หน้าอื่น → login → X → หน้านั้น
    page.goto(f"{BASE}/recommend/ai"); page.wait_for_timeout(500)
    spa_go(page, "/login"); page.wait_for_selector(".auth-form")
    page.click(".page-close"); page.wait_for_timeout(300)
    check("recommend/ai → login → X → recommend/ai", path(page) == "/recommend/ai", path(page))
    # หน้าที่ต้อง login (/profile/dashboard) → guard ส่งไป login → X กลับหน้าก่อนหน้า (ไม่วนกลับหน้าที่ต้อง login)
    spa_go(page, "/profile/dashboard"); page.wait_for_selector(".auth-form")
    check("guest /profile/dashboard → login with returnUrl", "returnUrl=%2Fprofile%2Fdashboard" in page.url, page.url)
    page.click(".page-close"); page.wait_for_timeout(300)
    check("→ X → back to recommend/ai", path(page) == "/recommend/ai", path(page))

    # สลับ Login ↔ Register หลายรอบ → X คลิกเดียวออก
    page.goto(f"{BASE}/analysis"); page.wait_for_timeout(500)
    spa_go(page, "/login"); page.wait_for_selector(".auth-form")
    for _ in range(3):
        page.click("text=ลงทะเบียน"); page.wait_for_selector("#reg-email")
        page.click(".auth-footer >> text=เข้าสู่ระบบ"); page.wait_for_selector("#login-username")
    page.click("text=ลงทะเบียน"); page.wait_for_selector("#reg-email")
    page.click(".page-close"); page.wait_for_timeout(300)
    check("analysis → login ↔ register ×3 → X once → analysis", path(page) == "/analysis", path(page))
    page.go_back(); page.wait_for_timeout(400)
    check("browser Back after X does not land on the auth page we closed", path(page) != "/register", path(page))

    # เปิดลิงก์ตรง / แท็บใหม่ → home
    fresh = b.new_context(viewport={"width": 1440, "height": 900}).new_page()
    fresh.goto(f"{BASE}/register"); fresh.wait_for_selector(".auth-form")
    fresh.click(".page-close"); fresh.wait_for_timeout(300)
    check("direct /register → X → home", path(fresh) == "/home", path(fresh))
    fresh.goto(f"{BASE}/login"); fresh.wait_for_selector(".auth-form")   # full reload = ไม่มีหน้าก่อนในแอป
    fresh.click(".page-close"); fresh.wait_for_timeout(300)
    check("reload/direct /login → X → home", path(fresh) == "/home", path(fresh))

    # keyboard: Tab ถึง และ Enter ทำงาน
    fresh.goto(f"{BASE}/login"); fresh.wait_for_selector(".auth-form")
    reached = False
    for _ in range(15):
        fresh.keyboard.press("Tab")
        if fresh.evaluate("document.activeElement.classList.contains('page-close')"):
            reached = True; break
    outline = fresh.evaluate("getComputedStyle(document.activeElement).outlineStyle")
    fresh.screenshot(path=f"{S}/focus_1440.png", clip={"x": 1300, "y": 0, "width": 140, "height": 100})
    fresh.keyboard.press("Enter"); fresh.wait_for_timeout(300)
    check("Tab reaches X, visible focus ring, Enter closes", reached and outline != "none" and path(fresh) == "/home", outline)

    # pop-up ลืมรหัสผ่าน: X ของ pop-up ปิดแค่ pop-up; X ของหน้าถูก backdrop บัง
    fresh.goto(f"{BASE}/login"); fresh.wait_for_selector(".auth-form")
    fresh.click("text=ลืมรหัสผ่าน?"); fresh.wait_for_selector(".fp-dialog")
    c = close_box(fresh)
    top = fresh.evaluate(f"document.elementFromPoint({c['x'] + c['width'] / 2}, {c['y'] + c['height'] / 2}).className")
    check("while pop-up open, page X is covered by backdrop", "fp-backdrop" in top, top)
    fresh.screenshot(path=f"{S}/popup_1440.png")
    fresh.click(".fp-close"); fresh.wait_for_timeout(300)
    check("pop-up X closes only the pop-up", fresh.locator(".fp-dialog").count() == 0 and path(fresh) == "/login")

    # mobile 390: X มุมขวาบน ไม่ทับหัวข้อ/ช่องกรอก (ทั้งตอนบนสุดและตอนเลื่อน)
    m = b.new_context(viewport={"width": 390, "height": 700}).new_page()
    for route, first_input in (("/login", "#login-username"), ("/register", "#reg-username")):
        m.goto(f"{BASE}{route}"); m.wait_for_selector(".auth-form")
        bx = close_box(m); title = m.locator(".auth-title").bounding_box()
        check(f"390 {route}: X inside screen, top-right", bx["x"] + bx["width"] <= 390 - 12 and bx["y"] >= 10 and bx["x"] > 300, bx)
        check(f"390 {route}: X above title (no overlap)", bx["y"] + bx["height"] <= title["y"], f"x-bottom={bx['y'] + bx['height']:.0f} title-top={title['y']:.0f}")
        m.click(".auth-submit"); m.wait_for_timeout(200)          # error ดันฟอร์มยาว
        m.mouse.wheel(0, 250); m.wait_for_timeout(200)
        bx2 = close_box(m)
        hit = m.evaluate(f"document.elementFromPoint({bx2['x'] + 22}, {bx2['y'] + 22}).closest('.page-close') !== null")
        inp = m.locator(first_input).bounding_box()
        check(f"390 {route}: after scroll X stays put and is on top (inputs pass under the bar)",
              abs(bx2["y"] - bx["y"]) < 1 and hit and m.evaluate("document.documentElement.scrollWidth") <= 390)
        m.evaluate("scrollTo(0,0)")
        m.screenshot(path=f"{S}/{route.strip('/')}_390.png")

    print("\n".join(results)); print(f"\n{sum(r.startswith('PASS') for r in results)}/{len(results)} passed")
    b.close()
