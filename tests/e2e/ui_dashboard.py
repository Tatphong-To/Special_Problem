"""Playwright: เมนู Dashboard ในหน้าโปรไฟล์ (4300 → 8082). ไม่พิมพ์รหัสผ่าน/token."""
import e2e_config
import os, random, subprocess
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401

BASE = e2e_config.BASE
API = e2e_config.API
S = e2e_config.OUT
SHOTS = os.path.join(S, "shots_dashboard"); os.makedirs(SHOTS, exist_ok=True)
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชี/ข้อมูลของรอบนี้ตอนจบ แม้ล้มกลางทาง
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


U = f"Dash{R}"
r = requests.post(f"{API}/api/auth/register", json={"username": U, "email": f"{U.lower()}@example.com",
                                                    "password": PW, "confirmPassword": PW})
assert r.status_code == 201, r.text

with sync_playwright() as p:
    b = p.chromium.launch()
    page = b.new_context(viewport={"width": 1440, "height": 900}).new_page()

    # ---- guard + returnUrl ----
    page.goto(f"{BASE}/profile/dashboard", wait_until="domcontentloaded")
    page.wait_for_function("location.pathname === '/login'")
    check("not logged in → /login with returnUrl=/profile/dashboard", "returnUrl=%2Fprofile%2Fdashboard" in page.url, page.url)
    page.fill("#login-username", U); page.fill("#login-password", PW); page.click(".auth-submit")
    page.wait_for_function("location.pathname === '/profile/dashboard'", timeout=8000)
    page.wait_for_selector(".page-empty")
    check("login → back to /profile/dashboard", page.url.endswith("/profile/dashboard"))

    # ---- menu order + active ----
    labels = [t.strip() for t in page.locator(".menu .menu-item").all_inner_texts()]
    check("menu order: บัญชีของฉัน → Dashboard → ประวัติ; ออกจากระบบ = ปุ่มเล็กแยกที่แถบชื่อ (ไม่ใช่แท็บ)",
          labels == ["บัญชีของฉัน", "Dashboard", "ประวัติ"] and page.locator(".who .logout-btn").count() == 1
          and page.locator(".menu .logout-btn").count() == 0, labels)
    active = page.locator(".menu-item.active")
    check("Dashboard active (one item, aria-current=page, bold)", active.count() == 1 and active.inner_text().strip() == "Dashboard"
          and active.get_attribute("aria-current") == "page"
          and page.evaluate("getComputedStyle(document.querySelector('.menu-item.active')).fontWeight") == "700")
    icon_bg = page.evaluate("getComputedStyle(document.querySelector('.menu-item.active .menu-icon')).backgroundColor")
    check("active icon circle navy", icon_bg == "rgb(31, 45, 77)", icon_bg)
    check("dashboard page (no analysis yet): title + empty state", page.inner_text("#db-title") == "สรุปผลโภชนาการของคุณ"
          and "ยังไม่มีข้อมูลโภชนาการ" in page.inner_text(".content"))
    page.screenshot(path=os.path.join(SHOTS, "dashboard_1440.png"))

    # ---- click from account page ----
    page.click(".menu-item:has-text('บัญชีของฉัน')"); page.wait_for_selector(".info")
    page.click(".menu-item:has-text('Dashboard')"); page.wait_for_url("**/profile/dashboard")
    check("click Dashboard → /profile/dashboard", page.url.endswith("/profile/dashboard")
          and page.locator(".menu-item.active").inner_text().strip() == "Dashboard")

    # ---- unsaved edits → confirm ----
    page.click(".menu-item:has-text('บัญชีของฉัน')"); page.wait_for_selector(".info")
    page.click(".section >> nth=0 >> .edit-link"); page.wait_for_selector("#pf-age"); page.fill("#pf-age", "44")
    page.click(".menu-item:has-text('Dashboard')"); page.wait_for_selector(".cd-dialog")
    check("dirty edit + Dashboard → discard confirm, still on /profile", "ทิ้งการแก้ไข" in page.inner_text(".cd-dialog")
          and page.url.endswith("/profile"))
    page.click(".cd-cancel"); page.wait_for_timeout(200)
    check("'แก้ไขต่อ' keeps editing", page.input_value("#pf-age") == "44" and page.url.endswith("/profile"))
    page.click(".menu-item:has-text('Dashboard')"); page.wait_for_selector(".cd-dialog"); page.click(".cd-confirm")
    page.wait_for_url("**/profile/dashboard")
    check("'ทิ้งการแก้ไข' → goes to Dashboard, nothing saved", sql(f"select coalesce(age::text,'NULL') from users where username='{U}'") == "NULL")

    # ---- mobile ----
    page.set_viewport_size({"width": 390, "height": 844}); page.wait_for_timeout(400)
    check("390px: page has no horizontal scroll", page.evaluate("document.documentElement.scrollWidth") <= 390,
          page.evaluate("document.documentElement.scrollWidth"))
    nav = page.evaluate("""(() => { const n = document.querySelector('.menu'); const a = n.querySelector('.menu-item.active');
        const nr = n.getBoundingClientRect(), ar = a.getBoundingClientRect(), items = [...n.children];
        const peek = items.some(c => { const r = c.getBoundingClientRect(); return r.left < innerWidth && r.right > innerWidth; });
        return { overflow: n.scrollWidth > n.clientWidth, inView: ar.left >= nr.left - 1 && ar.right <= nr.right + 1,
                 rows: new Set(items.map(c => Math.round(c.getBoundingClientRect().top))).size, peek,
                 scrollbar: n.offsetHeight - n.clientHeight, minH: Math.min(...items.map(c => c.getBoundingClientRect().height)) }; })()""")
    check("390px: tabs in one row, swipe horizontally (next tab peeks at the edge), no scrollbar, active tab visible, ≥ 44px",
          nav["inView"] and nav["rows"] == 1 and nav["overflow"] and nav["peek"] and nav["scrollbar"] == 0 and nav["minH"] >= 44, nav)
    page.screenshot(path=os.path.join(SHOTS, "dashboard_390.png"), full_page=True)
    page.set_viewport_size({"width": 320, "height": 700}); page.wait_for_timeout(300)
    page.click(".menu-item:has-text('บัญชีของฉัน')"); page.wait_for_url("**/profile"); page.wait_for_timeout(300)
    page.click(".menu-item:has-text('Dashboard')"); page.wait_for_url("**/profile/dashboard"); page.wait_for_timeout(600)
    nav = page.evaluate("""(() => { const n = document.querySelector('.menu'); const a = n.querySelector('.menu-item.active');
        const nr = n.getBoundingClientRect(), ar = a.getBoundingClientRect();
        return { overflow: n.scrollWidth > n.clientWidth, inView: ar.left >= nr.left - 1 && ar.right <= nr.right + 1 }; })()""")
    check("320px: page no horizontal scroll; tab bar scrolls itself; active tab kept in view",
          page.evaluate("document.documentElement.scrollWidth") <= 320 and nav["inView"], nav)
    page.screenshot(path=os.path.join(SHOTS, "dashboard_320.png"), full_page=True)
    b.close()

sql(f"delete from users where username='{U}'")
print("\n".join(results)); print(f"\n{sum(r.startswith('PASS') for r in results)}/{len(results)} passed")
