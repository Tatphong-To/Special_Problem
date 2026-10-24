"""Playwright + API: BMI ในหน้าโปรไฟล์ (โหมดดู / แก้ไขขณะพิมพ์) และการ์ด BMI ใน Dashboard — สูตร/เกณฑ์เดียวกับผลวิเคราะห์
(backend AnalysisRules + analysis-rules.yml). ค่าที่คำนวณขณะพิมพ์ต้องตรงกับ backend ทุกค่าที่ขอบเกณฑ์. ไม่พิมพ์รหัสผ่าน/token."""
import e2e_config
import json, os, random, subprocess
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401
from login_helper import fill_login

BASE = e2e_config.BASE
API = e2e_config.API
SHOTS = e2e_config.shots("shots_bmi")
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)
PW = e2e_config.PW
results = []

# ส่วนสูง 200 ซม. (m² = 4): น้ำหนัก → BMI ที่ขอบเกณฑ์ (ปัด HALF_UP ก่อนจัดระดับ)
CASES = [("73.7", "18.4", "น้ำหนักน้อย", "warn"), ("73.8", "18.5", "ปกติ", "good"), ("74", "18.5", "ปกติ", "good"),
         ("91.7", "22.9", "ปกติ", "good"), ("92", "23.0", "น้ำหนักเกิน", "warn"), ("99.7", "24.9", "น้ำหนักเกิน", "warn"),
         ("100", "25.0", "อ้วนระดับ 1", "bad"), ("119.7", "29.9", "อ้วนระดับ 1", "bad"), ("120", "30.0", "อ้วนระดับ 2", "bad")]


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
    return r.json()["accessToken"], sql(f"select id from users where username='{u}'")


def H(tok):
    return {"Authorization": f"Bearer {tok}"}


def done_analysis(uid):
    """ผลวิเคราะห์ 1 รายการ — Dashboard แสดงการ์ดเมื่อเคยวิเคราะห์อย่างน้อย 1 ครั้ง"""
    fg = json.dumps({"present": ["protein"], "missing": ["carb", "mineral", "vitamin", "fat"]})
    sql(f"""insert into eating_analysis (user_id, analysis_date, status, step, weight_kg, height_cm, age, gender, food_groups,
            total_score, level, advice, advice_source, created_at, finished_at)
            values ('{uid}', (now() at time zone 'Asia/Bangkok')::date, 'DONE', 3, 60, 165, 30, 'female', '{fg}'::jsonb,
                    60, 'GOOD', 'x', 'template', now(), now())""")


def login(page, u, path):
    page.goto(f"{BASE}/login?returnUrl={path.replace('/', '%2F')}", wait_until="domcontentloaded")
    fill_login(page, u, PW)
    page.wait_for_function(f"location.pathname === '{path}'", timeout=8000)


def badge(page, scope):
    """(ค่า, ป้าย, tone) จาก app-bmi-badge ใน scope"""
    b = page.locator(f"{scope} app-bmi-badge")
    value = b.locator(".bmi-value").inner_text().strip()
    pill = b.locator(".bmi-pill")
    if not pill.count():
        return value, None, None
    tone = (pill.get_attribute("class") or "").replace("bmi-pill", "").replace("tone-", "").strip()
    return value, pill.inner_text().strip(), tone


U, E = f"BmiU{R}", f"BmiE{R}"
tok_u, uid = register(U)
tok_e, eid = register(E)
done_analysis(uid); done_analysis(eid)

me = requests.get(f"{API}/api/users/me", headers=H(tok_u)).json()
check("GET /me: bmi null without weight/height, bmiScale appended (5 levels)", me["bmi"] is None and len(me["bmiScale"]) == 5
      and "allergies" in me)

with sync_playwright() as p:
    b = p.chromium.launch()
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    login(page, U, "/profile"); page.wait_for_selector(".bmi-row")
    check("profile view: BMI row under height, above allergies",
          page.evaluate("""(() => { const rows = [...document.querySelectorAll('dl .row dt')].map(d => d.textContent.trim());
                             const i = rows.indexOf('BMI'); return rows[i - 1] === 'ส่วนสูง' && rows[i + 1] === 'อาหารที่แพ้'; })()"""))
    check("no weight/height → '-' + 'กรอกน้ำหนักและส่วนสูงเพื่อดูค่า BMI'", badge(page, ".bmi-row") == ("-", None, None)
          and page.inner_text(".bmi-row .bmi-note").strip() == "กรอกน้ำหนักและส่วนสูงเพื่อดูค่า BMI")

    # โหมดแก้ไข: อัปเดตขณะพิมพ์ ตรงกับ backend ทุกค่าที่ขอบเกณฑ์
    page.click(".edit-link"); page.wait_for_selector("#pf-weight")
    page.fill("#pf-height", "200")
    page.fill("#pf-weight", "60"); page.wait_for_timeout(150)
    live_once = badge(page, ".bmi-field")
    check("edit: updates while typing (before saving)", live_once == ("15.0", "น้ำหนักน้อย", "warn")
          and sql(f"select coalesce(weight_kg::text, 'null') from users where id='{uid}'") == "null", live_once)
    mism = []
    for w, exp_v, exp_c, exp_t in CASES:
        page.fill("#pf-weight", w); page.wait_for_timeout(120)
        live = badge(page, ".bmi-field")
        api = requests.patch(f"{API}/api/users/me", headers=H(tok_e), json={"weightKg": float(w), "heightCm": 200}).json()["bmi"]
        backend = (f"{float(api['value']):.1f}", api["category"], api["tone"])
        if live != (exp_v, exp_c, exp_t) or live != backend:
            mism.append((w, live, backend))
    check("edit: boundary values 18.5 / 23 / 25 / 30 (and just below) — live = expected = backend", mism == [], mism)
    page.fill("#pf-height", ""); page.wait_for_timeout(120)
    check("edit: clear height → '-' + hint", badge(page, ".bmi-field") == ("-", None, None)
          and "กรอกน้ำหนักและส่วนสูง" in page.inner_text(".bmi-field .bmi-note"))
    page.fill("#pf-height", "200"); page.fill("#pf-weight", "abc"); page.wait_for_timeout(120)
    check("edit: invalid weight → '-'", badge(page, ".bmi-field")[0] == "-")
    page.fill("#pf-weight", "74"); page.wait_for_timeout(120)
    page.locator(".section").first.screenshot(path=os.path.join(SHOTS, "profile_edit_bmi_1440.png"))
    page.click(".form-save"); page.wait_for_selector(".edit-link", timeout=10000); page.wait_for_selector(".bmi-row")
    check("saved → view shows 18.5 ปกติ (green) + 'เกณฑ์สำหรับคนเอเชีย'", badge(page, ".bmi-row") == ("18.5", "ปกติ", "good")
          and page.inner_text(".bmi-row .bmi-note").strip() == "เกณฑ์สำหรับคนเอเชีย")
    page.locator(".section").first.screenshot(path=os.path.join(SHOTS, "profile_view_bmi_1440.png"))

    # Dashboard: การ์ด BMI ข้างการ์ดสรุปเดิม
    page.goto(f"{BASE}/profile/dashboard", wait_until="domcontentloaded"); page.wait_for_selector(".cards .c-bmi")
    cards = page.eval_on_selector_all(".cards > .card", "els => els.map(e => e.className)")
    tops = page.eval_on_selector_all(".cards > .card", "els => els.map(e => Math.round(e.getBoundingClientRect().top))")
    check("dashboard: BMI card is the 4th card, same row (1440)", len(cards) == 4 and "c-bmi" in cards[3] and len(set(tops)) == 1, cards)
    check("dashboard: BMI card shows profile value + level", badge(page, ".c-bmi") == ("18.5", "ปกติ", "good"))
    page.locator(".cards").screenshot(path=os.path.join(SHOTS, "dashboard_bmi_1440.png"))
    ctx.close()

    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    login(page, E, "/profile/dashboard"); page.wait_for_selector(".cards .c-bmi")
    requests.patch(f"{API}/api/users/me", headers=H(tok_e), json={"weightKg": None})
    page.reload(); page.wait_for_selector(".cards .c-bmi")
    check("dashboard: no weight → '-' + 'กรอกข้อมูล' link to /profile",
          page.inner_text(".c-bmi .big").strip() == "-" and page.get_attribute(".c-bmi .bmi-fill", "href") == "/profile"
          and "กรอกข้อมูล" in page.inner_text(".c-bmi .bmi-fill"))
    page.click(".c-bmi .bmi-fill"); page.wait_for_url("**/profile", timeout=8000)
    check("'กรอกข้อมูล' → profile page", page.url.endswith("/profile"))
    ctx.close()

    ctx = b.new_context(viewport={"width": 390, "height": 844}); page = ctx.new_page()
    login(page, U, "/profile/dashboard"); page.wait_for_selector(".cards .c-bmi")
    check("390 dashboard: cards stacked, no horizontal scroll",
          page.evaluate("document.documentElement.scrollWidth") <= 390 and badge(page, ".c-bmi")[0] == "18.5")
    page.locator(".c-bmi").screenshot(path=os.path.join(SHOTS, "dashboard_bmi_390.png"))
    ctx.close()
    b.close()

sql(f"delete from users where username in ('{U}', '{E}')")
print("\n".join(results)); print(f"\n{sum(r.startswith('PASS') for r in results)}/{len(results)} passed")
