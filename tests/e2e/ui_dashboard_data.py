"""Playwright: หน้า Dashboard จริง (/profile/dashboard) — 1 วัน / 7 วัน, empty state, ลิงก์ (4300 → 8082). ไม่พิมพ์รหัสผ่าน/token."""
import e2e_config
import json, os, random, subprocess, uuid
from datetime import datetime, timedelta, timezone
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401

BASE = e2e_config.BASE
API = e2e_config.API
S = e2e_config.OUT
SHOTS = os.path.join(S, "shots_dashboard_data"); os.makedirs(SHOTS, exist_ok=True)
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชี/ข้อมูลของรอบนี้ตอนจบ แม้ล้มกลางทาง
PW = e2e_config.PW
TODAY = datetime.now(timezone(timedelta(hours=7))).date()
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
    return sql(f"select id from users where username='{u}'")


def analysis(uid, day, minute, total, level, present, meals, advice):
    aid = str(uuid.uuid4())
    fg = json.dumps({"present": present, "missing": []})
    sql(f"""insert into eating_analysis (id, user_id, analysis_date, status, step, weight_kg, height_cm, age, gender, bmi, bmi_category,
            food_groups, score_beneficial, score_limit, score_sweet_fat_salt, score_pattern, total_score, level, advice, advice_source,
            answers, created_at, finished_at) values ('{aid}', '{uid}', '{day}', 'DONE', 3, 55, 160, 25, 'female', 21.5, 'ปกติ',
            '{fg}'::jsonb, 10, 20, 20, 22, {total}, '{level}', '{advice}', 'llm', '{{}}'::jsonb,
            '{day} 12:{minute:02d}+07', '{day} 12:{minute:02d}+07')""")
    for i, g in enumerate(meals):
        sql(f"""insert into eating_analysis_meal (analysis_id, menu_name, meal_slot, liked_at, food_groups, position)
                values ('{aid}', 'เมนูทดสอบ', 'lunch', now(), '{json.dumps(g)}'::jsonb, {i + 1})""")
    return aid


def login(page, u):
    page.wait_for_selector("#login-username")
    page.fill("#login-username", u); page.fill("#login-password", PW); page.click(".auth-submit")


def no_hscroll(page, w):
    return page.evaluate("document.documentElement.scrollWidth") <= w


def norm(t):
    return " ".join(t.split())


def nutrient(page, key):
    return {"pct": page.inner_text(f".nt-{key} .pct").strip(), "detail": page.inner_text(f".nt-{key} .detail").strip(),
            "pill": page.inner_text(f".nt-{key} .pill").strip()}


D, E = f"DshD{R}", f"DshE{R}"
uid_d = register(D); register(E)
analysis(uid_d, TODAY, 0, 50, "FAIR", ["protein", "carb"], [["protein", "carb"], ["protein"]], "คำแนะนำเก่าของวันนี้ ไม่ควรแสดง")
latest = analysis(uid_d, TODAY, 30, 72, "GOOD", ["protein", "carb", "mineral"],
                  [["protein", "carb"], ["protein", "mineral"], ["carb"]], "วันนี้ควรเพิ่มผลไม้และไขมันดีในมื้อถัดไป")
analysis(uid_d, TODAY - timedelta(days=3), 0, 60, "GOOD", ["protein", "carb", "mineral", "vitamin", "fat"],
         [["protein", "carb", "fat"], ["mineral", "vitamin"]], "คำแนะนำของสามวันก่อน")

with sync_playwright() as p:
    b = p.chromium.launch()
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    page.goto(f"{BASE}/profile/dashboard", wait_until="domcontentloaded"); page.wait_for_function("location.pathname === '/login'")
    check("guest → login with returnUrl", "returnUrl=%2Fprofile%2Fdashboard" in page.url, page.url)
    login(page, D)
    page.wait_for_function("location.pathname === '/profile/dashboard'", timeout=8000); page.wait_for_selector(".cards")

    # ---------- 1 วัน ----------
    check("sidebar 'Dashboard' active", page.locator(".menu-item.active").inner_text().strip() == "Dashboard")
    check("banner title/subtitle + toggle default '1 วัน'", page.inner_text("#db-title") == "สรุปผลโภชนาการของคุณ"
          and "ราย วัน / สัปดาห์" in page.inner_text(".banner") and page.get_attribute(".tg.on", "aria-pressed") == "true"
          and page.inner_text(".tg.on").strip() == "1 วัน")
    check("no duplicate range dropdown in nutrient card", page.locator(".nutrients select").count() == 0)
    check("1d score card: 72 /100, 'ดี', bar 72%", norm(page.inner_text(".c-score .big")) == "72 / 100"
          and page.inner_text(".c-score .pill").strip() == "ดี"
          and page.eval_on_selector(".c-score .bar span", "e => e.style.width") == "72%")
    check("1d groups card: 3/5, 'พอใช้', 3 filled dots with tooltips", norm(page.inner_text(".c-groups .big")) == "3/5"
          and page.inner_text(".c-groups .pill").strip() == "พอใช้" and page.locator(".dot.on").count() == 3
          and page.locator(".dot").count() == 5 and page.get_attribute(".dot >> nth=0", "title") == "เนื้อสัตว์ (มี)")
    check("1d meals card: 3 รายการ", norm(page.inner_text(".c-meals .big")) == "3 รายการ")
    check("1d nutrient title 'ในวันนี้' + share note (no grams)", "สัดส่วนหมู่อาหารที่ได้รับในวันนี้" in page.inner_text("#nt-title")
          and "ยังไม่ใช่ปริมาณสารอาหารจริง" in page.inner_text(".nutrients") and "กรัม" not in page.inner_text(".nutrients"))
    pr = nutrient(page, "protein"); mi = nutrient(page, "mineral"); vi = nutrient(page, "vitamin")
    check("1d protein 67% 'มีโปรตีนใน 2 จาก 3 มื้อ' เพียงพอ", pr == {"pct": "67%", "detail": "มีโปรตีนใน 2 จาก 3 มื้อ", "pill": "เพียงพอ"}, pr)
    check("1d mineral 33% ควรเพิ่ม, vitamin 0%", mi["pct"] == "33%" and mi["pill"] == "ควรเพิ่ม" and vi["pct"] == "0%", (mi, vi))
    labels = [t.strip() for t in page.locator(".nt h3").all_inner_texts()]
    check("5 nutrient cards in mockup order", labels == ["โปรตีน", "คาร์โบไฮเดรต", "วิตามิน", "แร่ธาตุ", "ไขมัน"], labels)
    check("advice card: title 'คำแนะนำสำหรับคุณ' + latest advice of today", page.inner_text("#adv-title") == "คำแนะนำสำหรับคุณ"
          and "วันนี้ควรเพิ่มผลไม้และไขมันดี" in page.inner_text(".advice") and "คำแนะนำเก่า" not in page.inner_text(".advice"))
    check("'ดูผลวิเคราะห์' → latest result", page.get_attribute(".advice .btn-maroon", "href") == f"/analysis/result/{latest}")
    check("1d 'รายละเอียด' → /analysis/review", page.get_attribute(".detail-btn", "href") == "/analysis/review")
    page.screenshot(path=os.path.join(SHOTS, "dashboard_1d_1440.png"), full_page=True)

    # ---------- 7 วัน ----------
    with page.expect_response(lambda r: "dashboard?range=7d" in r.url):
        page.click(".tg:has-text('7 วัน')")
    page.wait_for_function("document.querySelector('#nt-title').innerText.includes('7 วัน')")
    check("toggle 7d → URL ?range=7d", page.url.endswith("/profile/dashboard?range=7d"), page.url)
    check("7d score 66 (avg), groups 4/5, meals 5", norm(page.inner_text(".c-score .big")) == "66 / 100"
          and norm(page.inner_text(".c-groups .big")) == "4/5" and page.locator(".dot.on").count() == 4
          and norm(page.inner_text(".c-meals .big")) == "5 รายการ")
    check("7d dot tooltip shows days", "จาก 2 วัน" in (page.get_attribute(".dot >> nth=0", "title") or ""))
    check("7d nutrient title + protein 60% (3/5)", "ใน 7 วันที่ผ่านมา" in page.inner_text("#nt-title")
          and nutrient(page, "protein")["pct"] == "60%" and nutrient(page, "fat")["detail"] == "มีไขมันใน 1 จาก 5 มื้อ")
    check("7d 'รายละเอียด' → /history?range=7d", page.get_attribute(".detail-btn", "href") == "/history?range=7d")
    page.screenshot(path=os.path.join(SHOTS, "dashboard_7d_1440.png"), full_page=True)
    page.reload(); page.wait_for_selector(".cards")
    page.wait_for_function("document.querySelector('#nt-title').innerText.includes('7 วัน')")
    check("reload keeps 7d", page.inner_text(".tg.on").strip() == "7 วัน" and norm(page.inner_text(".c-score .big")) == "66 / 100")
    api = requests.get(f"{API}/api/users/me/history/summary?range=7d",
                       headers={"Authorization": "Bearer " + requests.post(f"{API}/api/auth/login", json={"username": D, "password": PW}).json()["accessToken"]}).json()
    check("7d score = history summary avgScore", api["avgScore"] == 66.0, api["avgScore"])
    page.click(".detail-btn"); page.wait_for_url("**/history?range=7d"); page.wait_for_selector("#history-range")
    check("history opens with range 7d", page.eval_on_selector("#history-range", "e => e.value") == "7d")
    page.go_back(); page.wait_for_selector(".cards")
    page.click(".tg:has-text('1 วัน')"); page.wait_for_function("location.search === ''")
    check("toggle back 1d → no range param", page.url.endswith("/profile/dashboard"))

    # ---------- ปุ่ม ----------
    page.wait_for_selector(".advice .btn-maroon")
    page.click(".advice .btn-maroon"); page.wait_for_url(f"**/analysis/result/{latest}")
    check("'ดูผลวิเคราะห์' navigates to result", page.url.endswith(f"/analysis/result/{latest}"))
    page.wait_for_selector(".end-actions .btn-primary"); page.click(".end-actions .btn-primary")
    page.wait_for_url("**/profile/dashboard"); page.wait_for_selector(".cards")
    check("result page 'Dashboard' button → /profile/dashboard", page.url.endswith("/profile/dashboard"))
    page.click(".detail-btn"); page.wait_for_url("**/analysis/review")
    check("1d 'รายละเอียด' navigates to /analysis/review", page.url.endswith("/analysis/review"))

    # ---------- มือถือ ----------
    page.set_viewport_size({"width": 390, "height": 844})
    for rng, name in [("", "dashboard_1d_390.png"), ("?range=7d", "dashboard_7d_390.png")]:
        page.goto(f"{BASE}/profile/dashboard{rng}", wait_until="domcontentloaded"); page.wait_for_selector(".nt"); page.wait_for_timeout(400)
        cols = page.evaluate("getComputedStyle(document.querySelector('.nt-grid')).gridTemplateColumns.split(' ').length")
        check(f"390 {rng or '1d'}: no horizontal scroll, nutrients 1 column", no_hscroll(page, 390) and cols == 1, cols)
        page.screenshot(path=os.path.join(SHOTS, name), full_page=True)
    ctx.close()

    # ---------- ยังไม่เคยวิเคราะห์ ----------
    for w, h in [(1440, 900), (390, 844)]:
        ctx = b.new_context(viewport={"width": w, "height": h}); page = ctx.new_page()
        page.goto(f"{BASE}/login?returnUrl=%2Fprofile%2Fdashboard", wait_until="domcontentloaded"); login(page, E)
        page.wait_for_selector(".page-empty", timeout=8000)
        if w == 1440:
            check("never analysed: banner + 'ยังไม่มีข้อมูลโภชนาการ' + 'เริ่มวิเคราะห์' → /analysis, no cards",
                  page.locator(".banner").count() == 1 and "ยังไม่มีข้อมูลโภชนาการ" in page.inner_text(".page-empty")
                  and page.get_attribute(".page-empty .btn-maroon", "href") == "/analysis" and page.locator(".cards").count() == 0)
            page.click(".page-empty .btn-maroon"); page.wait_for_url("**/analysis")
            check("'เริ่มวิเคราะห์' navigates to /analysis", page.url.endswith("/analysis"))
            page.go_back(); page.wait_for_selector(".page-empty")
        else:
            check("empty 390: no horizontal scroll", no_hscroll(page, 390))
        page.screenshot(path=os.path.join(SHOTS, f"dashboard_empty_{w}.png"), full_page=True)
        ctx.close()
    b.close()

sql(f"delete from users where username in ('{D}', '{E}')")
print("\n".join(results)); print(f"\n{sum(r.startswith('PASS') for r in results)}/{len(results)} passed")
