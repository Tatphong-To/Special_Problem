"""Playwright: dropdown เมนูผู้ใช้ใน navbar (4300 → 8082). ไม่พิมพ์รหัสผ่าน/token."""
import e2e_config
import os, random, subprocess
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401 — รูป aroifin ช้า

BASE = e2e_config.BASE
API = e2e_config.API
S = e2e_config.OUT
SHOTS = os.path.join(S, "shots_usermenu"); os.makedirs(SHOTS, exist_ok=True)
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชี/ข้อมูลของรอบนี้ตอนจบ แม้ล้มกลางทาง
PW = e2e_config.PW
results = []
import atexit
atexit.register(lambda: print(chr(10).join(results)) if results and not results[-1].startswith("DONE") else None)


def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


def sql(q):
    out = subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec",
                          "-tA", "-v", "ON_ERROR_STOP=1"], input=q, capture_output=True, text=True, encoding="utf-8")
    if out.returncode:
        raise RuntimeError(out.stderr)
    return out.stdout.strip()


def login(page, user):
    page.goto(f"{BASE}/login", wait_until="domcontentloaded"); page.wait_for_selector("#login-username")
    page.fill("#login-username", user); page.fill("#login-password", PW); page.click(".auth-submit")
    page.wait_for_url("**/home"); page.wait_for_selector(".profile-btn")


def is_open(page):
    page.wait_for_timeout(150)
    return page.locator("#user-menu").count() == 1


U = f"Menu{R}"
r = requests.post(f"{API}/api/auth/register", json={"username": U, "email": f"{U.lower()}@example.com",
                                                    "password": PW, "confirmPassword": PW})
assert r.status_code == 201, r.text

with sync_playwright() as p:
    b = p.chromium.launch()
    page = b.new_context(viewport={"width": 1440, "height": 900}).new_page()
    login(page, U)
    btn = page.locator(".profile-btn")

    # ---- a11y attributes ----
    check("button aria-haspopup=menu, aria-expanded=false", btn.get_attribute("aria-haspopup") == "menu"
          and btn.get_attribute("aria-expanded") == "false")
    btn.click()
    check("click → dropdown opens, aria-expanded=true", is_open(page) and btn.get_attribute("aria-expanded") == "true")
    check("role=menu + 2 role=menuitem (โปรไฟล์ผู้ใช้ / ออกจากระบบ)",
          page.get_attribute("#user-menu", "role") == "menu"
          and page.locator("#user-menu [role=menuitem]").all_inner_texts() == ["โปรไฟล์ผู้ใช้", "ออกจากระบบ"],
          page.locator("#user-menu [role=menuitem]").all_inner_texts())
    box, menu = btn.bounding_box(), page.locator("#user-menu").bounding_box()
    check("dropdown below button, right-aligned", menu["y"] > box["y"] + box["height"]
          and abs((menu["x"] + menu["width"]) - (box["x"] + box["width"])) < 2)
    page.screenshot(path=os.path.join(SHOTS, "menu_open_1440.png"))

    # ---- close: button again / outside / Esc ----
    btn.click()
    check("click button again → closes", not is_open(page))
    btn.click(); page.mouse.click(700, 500)
    check("click outside → closes", not is_open(page))
    btn.click(); page.keyboard.press("Escape")
    check("Esc → closes + focus back on button", not is_open(page)
          and page.evaluate("document.activeElement?.id") == "user-menu-button")

    # ---- keyboard ----
    btn.focus(); page.keyboard.press("Enter"); page.wait_for_timeout(200)
    check("Enter → opens, focus on first item", is_open(page)
          and page.evaluate("document.activeElement?.textContent.trim()") == "โปรไฟล์ผู้ใช้")
    page.keyboard.press("ArrowDown")
    check("ArrowDown → ออกจากระบบ", page.evaluate("document.activeElement?.textContent.trim()") == "ออกจากระบบ")
    page.keyboard.press("ArrowDown")
    check("ArrowDown wraps → โปรไฟล์ผู้ใช้", page.evaluate("document.activeElement?.textContent.trim()") == "โปรไฟล์ผู้ใช้")
    page.keyboard.press("ArrowUp")
    check("ArrowUp wraps → ออกจากระบบ", page.evaluate("document.activeElement?.textContent.trim()") == "ออกจากระบบ")
    page.keyboard.press("Escape")
    btn.focus(); page.keyboard.press("ArrowDown"); page.wait_for_timeout(200)
    check("ArrowDown on button → opens at first item", page.evaluate("document.activeElement?.textContent.trim()") == "โปรไฟล์ผู้ใช้")
    page.keyboard.press("Enter")
    page.wait_for_url("**/profile")
    check("keyboard select 'โปรไฟล์ผู้ใช้' → /profile, menu closed", page.url.endswith("/profile") and not is_open(page))

    # ---- mouse select profile from another page ----
    page.goto(f"{BASE}/home", wait_until="domcontentloaded"); page.wait_for_selector(".profile-btn")
    page.click(".profile-btn"); page.click("#user-menu >> text=โปรไฟล์ผู้ใช้"); page.wait_for_url("**/profile")
    check("click 'โปรไฟล์ผู้ใช้' → /profile", page.url.endswith("/profile"))

    # ---- closes on navigation ----
    page.click(".profile-btn"); page.evaluate("history.back()"); page.wait_for_url("**/home")
    check("route change → menu closes", not is_open(page))

    # ---- avatar in button updates immediately ----
    page.goto(f"{BASE}/profile", wait_until="domcontentloaded"); page.wait_for_selector(".info")
    page.evaluate("""(() => {
        const svc = ng.getComponent(document.querySelector('app-navbar')).authService;
        svc.updateUser({ avatarUrl: 'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==' });
    })()""")
    page.wait_for_timeout(200)
    check("avatar in button updates immediately (currentUser)", (page.get_attribute(".profile-btn img", "src") or "").startswith("data:image/png"))

    # ---- logout via dropdown with unsaved edit → asked to discard first ----
    page.click(".section >> nth=0 >> .edit-link"); page.wait_for_selector("#pf-age"); page.fill("#pf-age", "33")
    page.click(".profile-btn"); page.wait_for_selector("#user-menu"); page.keyboard.press("Escape")
    check("Esc while editing + menu open → only closes menu (no discard dialog)", not is_open(page)
          and page.locator(".cd-dialog").count() == 0 and page.locator("#pf-age").count() == 1)
    page.click(".profile-btn"); page.click("#user-menu >> text=ออกจากระบบ")
    page.wait_for_selector(".cd-dialog")
    check("logout with unsaved edit → discard confirm first", "ทิ้งการแก้ไข" in page.inner_text(".cd-dialog"))
    page.click(".cd-cancel"); page.wait_for_timeout(200)
    check("cancel discard → still logged in + editing", page.locator(".profile-btn").count() == 1
          and page.input_value("#pf-age") == "33")
    page.click(".profile-btn"); page.click("#user-menu >> text=ออกจากระบบ"); page.wait_for_selector(".cd-dialog")
    page.click(".cd-confirm"); page.wait_for_selector(".cd-dialog:has-text('ต้องการออกจากระบบใช่ไหม')")
    check("→ then logout confirm pop-up", True)
    page.click(".cd-cancel"); page.wait_for_timeout(200)
    check("cancel logout → still logged in, focus back on button", page.locator(".profile-btn").count() == 1
          and page.evaluate("document.activeElement?.id") == "user-menu-button")

    # ---- logout from another page ----
    page.goto(f"{BASE}/home", wait_until="domcontentloaded"); page.wait_for_selector(".profile-btn")
    page.click(".profile-btn"); page.click("#user-menu >> text=ออกจากระบบ")
    page.wait_for_selector(".cd-dialog:has-text('ต้องการออกจากระบบใช่ไหม')")
    rt_before = sql(f"select count(*) from refresh_tokens t join users u on u.id=t.user_id where u.username='{U}' and not revoked")
    page.click(".cd-confirm"); page.wait_for_selector(".login-btn")
    page.wait_for_timeout(500)
    rt_after = sql(f"select count(*) from refresh_tokens t join users u on u.id=t.user_id where u.username='{U}' and not revoked")
    check("confirm → logged out, button becomes 'เข้าสู่ระบบ', on /home", page.url.endswith("/home")
          and page.inner_text(".login-btn") == "เข้าสู่ระบบ"
          and page.evaluate("!localStorage.getItem('kinrai_jwt_token') && !sessionStorage.getItem('kinrai_jwt_token')"))
    check("refresh token of this session revoked", int(rt_after) == int(rt_before) - 1, f"{rt_before}->{rt_after}")

    # ---- sidebar logout uses same flow ----
    login(page, U); page.goto(f"{BASE}/profile", wait_until="domcontentloaded"); page.wait_for_selector(".info")
    page.click(".menu-item:has-text('ออกจากระบบ')"); page.wait_for_selector(".cd-dialog:has-text('ต้องการออกจากระบบใช่ไหม')")
    check("sidebar logout → same confirm pop-up (single instance)", page.locator(".cd-dialog").count() == 1)
    page.click(".cd-confirm"); page.wait_for_url("**/home"); page.wait_for_selector(".login-btn")
    check("sidebar logout → home + 'เข้าสู่ระบบ'", page.locator(".login-btn").count() == 1)

    # ---- mobile ----
    login(page, U)
    page.set_viewport_size({"width": 390, "height": 844}); page.wait_for_timeout(200)
    page.click(".profile-btn"); page.wait_for_timeout(250)
    mb = page.locator("#user-menu").bounding_box()
    check("390px: dropdown fully on screen", mb["x"] >= 0 and mb["x"] + mb["width"] <= 390, mb)
    check("390px: no horizontal scroll", page.evaluate("document.documentElement.scrollWidth") <= 390)
    page.screenshot(path=os.path.join(SHOTS, "menu_open_390.png"))
    page.set_viewport_size({"width": 1440, "height": 900})
    b.close()

sql(f"delete from users where username='{U}'")
print("\n".join(results)); print(f"\n{sum(r.startswith('PASS') for r in results)}/{len(results)} passed")
