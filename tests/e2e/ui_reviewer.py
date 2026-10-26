"""Playwright + API: บัญชีผู้ประเมินระบบ (role REVIEWER, V22) — 4310 → 8082.

  - เห็นหน้าแอดมินทุกหน้า + ป้าย "บัญชีดูอย่างเดียว" + ลิงก์ "จัดการระบบ" ใน navbar
  - ช่อง/ปุ่มแก้ไขทุกอย่างกดไม่ได้ (เมนู, ผู้ใช้, ตั้งค่า) — ตัวกรอง/ค้นหา/เปิดดูยังใช้ได้; อีเมลปิดบางส่วนเหมือนแอดมิน
  - API แก้ไขทุกตัวตอบ 403 และไม่มีอะไรเปลี่ยน (audit log / app_setting / ผู้ใช้)
  - แอดมินเปลี่ยน role ผู้ใช้เป็น REVIEWER จากหน้าผู้ใช้ได้
ภาพหน้าจอ: tests/e2e/shots/reviewer/
"""
import e2e_config
import os, random, subprocess
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401 — ดักคำขอไป aroifin.com (AGENTS.md §4.9)
from login_helper import fill_login

BASE, API, PW = e2e_config.BASE, e2e_config.API, e2e_config.PW
SHOTS = os.path.join(e2e_config.OUT, "reviewer"); os.makedirs(SHOTS, exist_ok=True)
R = random.randint(10000, 99999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชี/ข้อมูลของรอบนี้ตอนจบ แม้ล้มกลางทาง
results = []


def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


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


def token(name):
    r = requests.post(f"{API}/api/auth/login", json={"username": name, "password": PW, "rememberMe": False})
    assert r.status_code == 200, r.text
    return {"Authorization": f"Bearer {r.json()['accessToken']}"}


def login(page, name):
    page.goto(f"{BASE}/login", wait_until="domcontentloaded")
    fill_login(page, name, PW)
    page.wait_for_url("**/home")
    page.wait_for_selector(".profile-btn")


def enabled_controls(page, scope):
    return page.locator(f"{scope} :is(input, select, textarea, button):enabled").count()


REV, ADMIN, PLAIN = f"RevUser{R}", f"RevBoss{R}", f"RevPlain{R}"
for n in (REV, ADMIN, PLAIN):
    register(n)
sql(f"UPDATE users SET role = 'REVIEWER' WHERE username = '{REV}'; UPDATE users SET role = 'ADMIN' WHERE username = '{ADMIN}'")
MENU = sql("SELECT menu_id FROM recipe ORDER BY menu_id LIMIT 1")
PLAIN_ID = sql(f"SELECT id FROM users WHERE username = '{PLAIN}'")
AUDIT = lambda: sql("SELECT count(*) FROM admin_audit_log")   # noqa: E731
SETTINGS = lambda: sql("SELECT coalesce(string_agg(key || '=' || value::text, ',' ORDER BY key), '') FROM app_setting")   # noqa: E731
audit0, settings0 = AUDIT(), SETTINGS()

# ---------- API: ทุกคำขอแก้ไขตอบ 403 ----------
rh = token(REV)
writes = [("PUT", f"/api/admin/settings", {"values": {"random.guest-daily-quota": 3}, "reason": "x"}),
          ("POST", "/api/admin/settings/reset", {"keys": [], "reason": "x"}),
          ("PUT", f"/api/admin/users/{PLAIN_ID}/status", {"action": "suspend", "reason": "x"}),
          ("PUT", f"/api/admin/users/{PLAIN_ID}/role", {"role": "ADMIN", "reason": "x"}),
          ("PUT", f"/api/admin/menus/{MENU}/visibility", {"action": "hide", "reason": "x"}),
          ("PUT", f"/api/admin/menus/{MENU}/display", {"shortName": "x", "tags": [], "reason": "x"}),
          ("POST", f"/api/admin/menus/{MENU}/image", None),
          ("POST", f"/api/admin/menus/{MENU}/revert", {"parts": ["display"], "reason": "x"})]
codes = [requests.request(m, API + p, headers=rh, json=b).status_code for m, p, b in writes]
check("API: คำขอแก้ไข 8 แบบ (ตั้งค่า / ผู้ใช้ / เมนู / รูป / ย้อนกลับ) ตอบ 403 ทุกตัว", codes == [403] * len(writes), codes)
reads = ["/api/admin/me", "/api/admin/overview", "/api/admin/analysis", "/api/admin/audit", "/api/admin/menus",
         f"/api/admin/menus/{MENU}", "/api/admin/users", "/api/admin/settings", "/api/admin/notifications", "/api/admin/data-status"]
rcodes = [requests.get(API + p, headers=rh).status_code for p in reads]
check("API: อ่านข้อมูลแอดมินได้ทุกตัว (200)", rcodes == [200] * len(reads), rcodes)
check("API: /api/admin/me role = REVIEWER", requests.get(f"{API}/api/admin/me", headers=rh).json().get("role") == "REVIEWER")
check("API: ผู้ใช้ทั่วไปยังเข้าไม่ได้ (403)", requests.get(f"{API}/api/admin/overview", headers=token(PLAIN)).status_code == 403)

with sync_playwright() as p:
    b = p.chromium.launch()
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    login(page, REV)
    page.click(".profile-btn"); page.wait_for_selector("#user-menu")
    check("navbar: ผู้ประเมินเห็น 'จัดการระบบ'", "จัดการระบบ" in page.inner_text("#user-menu"))
    page.keyboard.press("Escape")

    # ---------- ทุกหน้า: เปิดได้ + ป้ายดูอย่างเดียว ----------
    for path, wait in (("/admin", ".stat"), ("/admin/menus", ".menus tbody tr"), ("/admin/users", "tbody tr"),
                       ("/admin/analysis", ".card"), ("/admin/audit", ".card"), ("/admin/settings", ".card")):
        page.goto(f"{BASE}{path}", wait_until="domcontentloaded")
        ok = True
        try:
            page.wait_for_selector(wait, timeout=10000)
        except Exception:
            ok = False
        badge = page.locator(".ro-badge")
        check(f"{path}: เปิดได้ + ป้าย 'บัญชีดูอย่างเดียว' + ไม่ถูกส่งกลับหน้าหลัก",
              ok and path in page.url and badge.count() == 1 and badge.inner_text().strip() == "บัญชีดูอย่างเดียว", page.url)
        page.screenshot(path=os.path.join(SHOTS, f"{path.strip('/').replace('/', '_')}_1440.png"))
    check("หัวหน้า: บทบาท 'ผู้ประเมินระบบ'", "ผู้ประเมินระบบ" in page.inner_text(".admin-name"))

    # ---------- เมนู: แผงรายละเอียดเปิดดูได้ แก้ไม่ได้ ----------
    page.goto(f"{BASE}/admin/menus", wait_until="domcontentloaded"); page.wait_for_selector(".menus tbody tr")
    page.locator(".menus tbody tr").first.locator(".name-btn").click(); page.wait_for_selector(".panel .block")
    check("เมนู: แผงรายละเอียดเปิดได้ (ประวัติ + ลิงก์หน้าเมนู)",
          page.locator(".panel #h-history").count() == 1 and page.locator(".panel a", has_text="เปิดหน้าเมนู").count() == 1)
    check("เมนู: ซ่อน/ชื่อ/tag/รูป/ย้อนกลับ — ช่องและปุ่มกดไม่ได้ทั้งหมด",
          page.eval_on_selector(".panel fieldset.ro-lock", "f => f.disabled")   # display:contents → ตรวจ property ตรง ๆ
          and page.locator(".panel fieldset.ro-lock :is(input, textarea, button)").count() > 0
          and enabled_controls(page, ".panel fieldset.ro-lock") == 0,
          enabled_controls(page, ".panel fieldset.ro-lock"))
    check("เมนู: ปุ่มปิดแผงยังใช้ได้", page.locator(".panel .close").is_enabled())
    page.screenshot(path=os.path.join(SHOTS, "menu_detail_1440.png"))
    page.locator(".panel .close").click()

    # ---------- ผู้ใช้: ระงับ / เปลี่ยน role กดไม่ได้, อีเมลปิดบางส่วน ----------
    page.goto(f"{BASE}/admin/users", wait_until="domcontentloaded"); page.wait_for_selector("tbody tr")
    check("ผู้ใช้: ปุ่มระงับ / เปิดบัญชี / เปลี่ยน role กดไม่ได้ทุกแถว", enabled_controls(page, ".c-actions") == 0
          and page.locator(".c-actions button").count() > 0, enabled_controls(page, ".c-actions"))
    emails = [e.strip() for e in page.locator("tbody .email").all_inner_texts()]
    check("ผู้ใช้: อีเมลปิดบางส่วนทุกแถว (เหมือนแอดมิน)", emails and all("***" in e or e == "ไม่มีอีเมล" for e in emails), emails[:3])
    check("ผู้ใช้: ค้นหา / ตัวกรองยังใช้ได้ (มีตัวเลือก REVIEWER)", page.locator("input[name=q]").is_enabled()
          and page.locator("select[name=role] option[value=REVIEWER]").count() == 1)
    check("ผู้ใช้: ไม่แสดงข้อมูลสุขภาพ", not any(w in page.inner_text("table") for w in ("น้ำหนัก", "ส่วนสูง", "BMI", "แพ้")))

    # ---------- ตั้งค่า: แก้ไม่ได้ แต่อ่านกฎได้ ----------
    page.goto(f"{BASE}/admin/settings", wait_until="domcontentloaded"); page.wait_for_selector(".card")
    check("ตั้งค่า: ช่องค่าตั้ง + ปุ่มบันทึก/คืนค่ากดไม่ได้", enabled_controls(page, "fieldset.ro-lock") == 0
          and page.locator("fieldset.ro-lock input").count() > 0, enabled_controls(page, "fieldset.ro-lock"))
    page.locator("details.file summary").first.click()
    check("ตั้งค่า: เปิดอ่านกฎของระบบได้", page.locator("details.file[open] pre").count() == 1)

    # ---------- มือถือ 390 ----------
    m = b.new_context(viewport={"width": 390, "height": 844}).new_page()   # session อยู่ใน sessionStorage → login ใหม่
    login(m, REV)
    m.goto(f"{BASE}/admin/users", wait_until="domcontentloaded"); m.wait_for_selector("tbody tr")
    check("390px: ป้ายดูอย่างเดียวอยู่ในจอ ไม่มี scroll แนวนอน", m.locator(".ro-badge").is_visible()
          and m.evaluate("document.documentElement.scrollWidth <= innerWidth + 1"))
    m.screenshot(path=os.path.join(SHOTS, "users_390.png"), full_page=True)
    m.close(); ctx.close()

    # ---------- แอดมิน (เทียบ) + ตั้ง REVIEWER จากหน้าผู้ใช้ ----------
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    login(page, ADMIN)
    page.goto(f"{BASE}/admin/users?q={PLAIN}", wait_until="domcontentloaded")
    page.fill("input[name=q]", PLAIN); page.wait_for_selector(f"tbody tr:has-text('{PLAIN}')")
    check("แอดมิน: ไม่มีป้ายดูอย่างเดียว + ปุ่มจัดการกดได้", page.locator(".ro-badge").count() == 0
          and enabled_controls(page, ".c-actions") > 0)
    row = page.locator(f"tbody tr:has-text('{PLAIN}')")
    row.locator("button", has_text="เปลี่ยน role").click(); page.wait_for_selector(".modal")
    check("แอดมิน: dialog เปลี่ยน role มี REVIEWER (ค่าเริ่มต้นของ USER)",
          page.locator(".modal select[name=newRole]").input_value() == "REVIEWER")
    page.fill(".modal textarea", "ผู้ประเมินระบบ (e2e)"); page.click(".modal .btn.primary")
    page.wait_for_selector(f"tbody tr:has-text('{PLAIN}') .badge[data-tone=reviewer]")
    check("แอดมิน: ตั้ง REVIEWER สำเร็จ (badge REVIEWER)", sql(f"SELECT role FROM users WHERE id = '{PLAIN_ID}'") == "REVIEWER")
    check("ผู้ใช้ที่ถูกตั้งเป็น REVIEWER อ่านหน้าแอดมินได้ทันที แก้ไม่ได้",
          requests.get(f"{API}/api/admin/overview", headers=token(PLAIN)).status_code == 200
          and requests.put(f"{API}/api/admin/settings", headers=token(PLAIN), json={"values": {}, "reason": "x"}).status_code == 403)
    ctx.close()
    b.close()

audit_after = int(AUDIT())
check("ผู้ประเมินไม่ได้ทำให้เกิดการแก้ไขใด ๆ (audit log เพิ่มเฉพาะที่แอดมินตั้ง role 1 รายการ, app_setting เดิม)",
      audit_after == int(audit0) + 1 and SETTINGS() == settings0, (audit0, audit_after))
check("ผู้ใช้ที่ผู้ประเมินพยายามระงับ ยังใช้งานได้", sql(f"SELECT suspended_at IS NULL FROM users WHERE id = '{PLAIN_ID}'") == "t")

print("\n".join(results))
n = sum(r.startswith("PASS") for r in results); t = len(results)
print(f"{n}/{t} passed")
raise SystemExit(0 if n == t else 1)
