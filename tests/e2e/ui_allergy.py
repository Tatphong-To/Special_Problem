"""Playwright + API: อาหารที่แพ้ (โปรไฟล์ + กรองเมนู). ต้องเปิด 8082 + 4300 (+ mock LLM 11501).
บัญชีทดสอบลบตอนจบ (test_cleanup.track). ไม่ยิง aroifin.com (stub_images). --c = ตรวจการกรอง/แถบเตือน (ส่วน C) ด้วย"""
import e2e_config
import os, random, subprocess, sys
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401  — ห้ามยิง aroifin.com (AGENTS.md)
import test_cleanup
from login_helper import fill_login

BASE = e2e_config.BASE
API = e2e_config.API + "/api"
S = e2e_config.OUT
SHOTS = os.path.join(S, "shots_allergy"); os.makedirs(SHOTS, exist_ok=True)
PW = e2e_config.PW
R = random.randint(1000, 9999)
test_cleanup.track(R)
CHECK_C = "--c" in sys.argv
results = []


def settle(page_ms=250):
    """Angular ตั้ง eventCoalescing → re-render ในเฟรมถัดไป ต้องรอก่อนอ่าน DOM"""
    page.wait_for_timeout(page_ms)


def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


def sql(q):
    out = subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec", "-tA"],
                         input=q, capture_output=True, text=True, encoding="utf-8")
    return [l for l in out.stdout.splitlines() if l]


def register(u):
    r = requests.post(f"{API}/auth/register", json={"username": u, "email": f"{u.lower()}@example.com",
                                                     "password": PW, "confirmPassword": PW})
    assert r.status_code == 201, r.text
    t = requests.post(f"{API}/auth/login", json={"username": u, "password": PW}).json()
    return {"Authorization": f"Bearer {t['accessToken']}"}


def patch_allergies(h, u, keys, custom):
    return requests.patch(f"{API}/users/me", headers=h, json={"username": u, "age": None, "gender": None, "weightKg": None,
                                                               "heightCm": None, "allergies": {"keys": keys, "custom": custom}})


U = f"Allergy{R}"
H = register(U)

# ---------- API validation ----------
r = patch_allergies(H, U, ["lobster"], [])
check("API: key ผิด → 400 fieldErrors.allergies", r.status_code == 400 and "allergies" in r.json().get("fieldErrors", {}), r.status_code)
r = patch_allergies(H, U, [], [f"x{i}" for i in range(11)])
check("API: เพิ่มเองเกิน 10 รายการ → 400", r.status_code == 400 and "10" in r.json()["fieldErrors"]["allergies"])
r = patch_allergies(H, U, [], ["ก" * 31])
check("API: รายการยาวเกิน 30 → 400", r.status_code == 400 and "30" in r.json()["fieldErrors"]["allergies"])

with sync_playwright() as p:
    b = p.chromium.launch()
    ctx = b.new_context(viewport={"width": 1440, "height": 900})
    page = ctx.new_page()
    page.goto(f"{BASE}/login")
    fill_login(page, U, PW)
    page.wait_for_function("!location.pathname.startsWith('/login')", timeout=15000)

    # ---------- B: โปรไฟล์ ----------
    page.goto(f"{BASE}/profile"); page.wait_for_selector(".allergy-row", timeout=15000)
    check("ดู: แถวอาหารที่แพ้ว่าง → 'ไม่มี'", page.locator(".allergy-row app-allergy-field").inner_text().strip() == "ไม่มี")
    page.click(".edit-link"); page.wait_for_selector("app-allergy-field .choice")
    choices = page.locator("app-allergy-field .choice")
    check("แก้: ป้ายตัวเลือกมาตรฐาน 10 ตัว", choices.count() == 10, choices.count())
    page.locator("app-allergy-field .choice", has_text="กุ้ง").click(); settle()
    check("กดป้าย → เลือก (aria-pressed)", page.locator("app-allergy-field .choice", has_text="กุ้ง").get_attribute("aria-pressed") == "true")
    check("แก้แล้ว → ปุ่ม 'บันทึกการเปลี่ยนแปลง'", "บันทึกการเปลี่ยนแปลง" in page.inner_text(".state-btn"))
    inp = page.locator("#pf-allergy-add")
    inp.fill("ผักชี"); inp.press("Enter")
    inp.fill("ต้นหอม"); inp.press("Enter"); settle()
    tags = page.locator("app-allergy-field .tags.custom .tag")
    check("Enter เพิ่มเป็นป้าย (ไม่ส่งฟอร์ม)", tags.count() == 2 and page.locator(".state-btn").count() == 1, tags.count())
    check("Enter เร็ว ๆ → ช่องพิมพ์ว่าง (บั๊กเดิม: ข้อความค้าง)", inp.input_value() == "", inp.input_value())
    page.locator("app-allergy-field .tag-x").nth(1).click(); settle()
    check("ปุ่ม ✕ ลบป้าย", tags.count() == 1 and "ผักชี" in tags.first.inner_text())
    inp.fill("ก" * 31); inp.press("Enter"); settle()
    check("ยาวเกิน 30 → ข้อความเตือนในช่อง", "30" in page.inner_text("#pf-allergy-error"))
    inp.fill(""); settle()
    check("ข้อความเล็กใต้ช่อง", "อาจไม่ครบทุกส่วนผสม" in page.inner_text("#pf-allergy-note"))
    page.locator(".section").first.screenshot(path=os.path.join(SHOTS, "profile_edit_1440.png"))
    page.click(".state-btn"); page.wait_for_selector(".edit-link", timeout=10000); settle()
    view = page.locator(".allergy-row .tag").all_inner_texts()
    check("บันทึก → โหมดดูแสดงป้าย กุ้ง, ผักชี", view == ["กุ้ง", "ผักชี"], view)
    stored = sql(f"select allergies::text from users where username = '{U}'")
    check("เก็บใน DB เป็น {keys, custom}", stored and '"keys": ["shrimp"]' in stored[0] and "ผักชี" in stored[0], stored)
    def enter_edit():
        for _ in range(3):
            page.wait_for_selector(".edit-link", timeout=10000); page.wait_for_timeout(300)
            page.click(".edit-link")
            try:
                page.wait_for_selector("app-allergy-field .choice", timeout=3000); return
            except Exception:
                pass
        raise RuntimeError("เข้าโหมดแก้ไขไม่ได้")

    def save():
        page.click(".state-btn"); page.wait_for_selector(".edit-link", timeout=10000); page.wait_for_timeout(300)

    milk = page.locator("app-allergy-field .choice", has_text="นม")
    enter_edit(); milk.click(); save()
    enter_edit()
    milk.click(); settle(); milk.click(); settle()
    check("กดเลือกแล้วยกเลิกกลับเหมือนเดิม → ปุ่มเป็น 'ยกเลิก'", page.inner_text(".state-btn").strip() == "ยกเลิก", page.inner_text(".state-btn"))
    milk.click(); save()
    check("เอา นม ออกแล้วบันทึก → เหลือ กุ้ง, ผักชี", page.locator(".allergy-row .tag").all_inner_texts() == ["กุ้ง", "ผักชี"])
    page.goto(f"{BASE}/profile"); page.wait_for_selector(".allergy-row")
    page.locator(".allergy-row").screenshot(path=os.path.join(SHOTS, "profile_view_row_1440.png"))

    if CHECK_C:
        import ui_allergy_c
        ui_allergy_c.run(b, ctx, page, H, U, check, sql, SHOTS)
    b.close()

print("\n".join(results))
n = sum(r.startswith("PASS") for r in results); t = sum(r.startswith(("PASS", "FAIL")) for r in results)
print(f"{n}/{t} passed  user={U}")
raise SystemExit(0 if n == t else 1)
