"""Playwright: ส่วน "แนวโน้มของคุณ" ในหน้า Dashboard (/profile/dashboard) — 4300 → 8082. ไม่พิมพ์รหัสผ่าน/token."""
import e2e_config
import json, os, random, subprocess
from datetime import datetime, timedelta, timezone
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401

BASE = e2e_config.BASE
API = e2e_config.API
S = e2e_config.OUT
SHOTS = os.path.join(S, "shots_trends"); os.makedirs(SHOTS, exist_ok=True)
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)
PW = e2e_config.PW
TH = timezone(timedelta(hours=7))
TODAY = datetime.now(TH).date()
ALL = ["protein", "carb", "mineral", "vitamin", "fat"]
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


def analysis(uid, day, total, present, minute=0, level="GOOD"):
    fg = json.dumps({"present": present, "missing": [g for g in ALL if g not in present]})
    return sql(f"""insert into eating_analysis (user_id, analysis_date, status, step, weight_kg, height_cm, age, gender, bmi,
        bmi_category, food_groups, score_beneficial, score_limit, score_sweet_fat_salt, score_pattern, total_score, level, advice,
        advice_source, answers, created_at, finished_at) values ('{uid}', '{day}', 'DONE', 3, 55, 160, 25, 'female', 21.5, 'ปกติ',
        '{fg}'::jsonb, 10, 10, 10, 10, {total}, '{level}', 'คำแนะนำทดสอบ', 'template', '{{}}'::jsonb,
        '{day} 12:{minute:02d}:00+07', '{day} 12:{minute:02d}:05+07') returning id""").split("\n")[0]


def login(page, u):
    page.wait_for_selector("#login-username:enabled", state="visible")
    page.wait_for_selector("#login-password:enabled", state="visible")
    for _ in range(3):
        page.fill("#login-username", u); page.fill("#login-password", PW)
        if page.input_value("#login-username") == u and page.input_value("#login-password"):
            break
        page.wait_for_timeout(200)
    page.click(".auth-submit")


def open_dashboard(page, u):
    page.goto(f"{BASE}/login?returnUrl=%2Fprofile%2Fdashboard", wait_until="domcontentloaded"); login(page, u)
    page.wait_for_function("location.pathname === '/profile/dashboard'", timeout=8000)
    page.wait_for_selector("app-dashboard-trends .trends")


def wait_trend_ready(page):
    page.wait_for_function("""(() => { const t = document.querySelector('app-dashboard-trends');
        return t && (t.querySelector('.tr-summary') || t.querySelector('.tr-empty')); })()""", timeout=8000)


def norm(s):
    return " ".join(s.split())


def dm(d):
    return d.strftime("%d/%m")


# ---------- ข้อมูล ----------
U, E, F = f"TrndU{R}", f"TrndE{R}", f"TrndF{R}"
uid = register(U); eid = register(E); fid = register(F)
sql(f"""update users set allergies = '{{"keys":["shrimp"],"custom":[]}}'::jsonb where id='{uid}'""")
analysis(uid, TODAY, 50, ["protein", "carb"], 0, "FAIR")
latest = analysis(uid, TODAY, 72, ["protein", "carb"], 30)                         # ขาด mineral vitamin fat
d2 = analysis(uid, TODAY - timedelta(days=2), 61, ["protein", "carb", "vitamin"])  # ขาด mineral fat
analysis(uid, TODAY - timedelta(days=3), 80, ["protein", "carb", "vitamin", "fat"], level="EXCELLENT")  # ขาด mineral
analysis(uid, TODAY - timedelta(days=8), 90, ALL, level="EXCELLENT")             # ช่วงก่อนหน้า (7 วัน)
analysis(uid, TODAY - timedelta(days=10), 70, ALL)
analysis(uid, TODAY - timedelta(days=20), 40, ["protein"], level="FAIR")
analysis(eid, TODAY, 66, ALL)                                                       # 1 วัน → empty state
analysis(fid, TODAY, 85, ALL, level="EXCELLENT"); analysis(fid, TODAY - timedelta(days=1), 82, ALL, level="EXCELLENT")

with sync_playwright() as p:
    b = p.chromium.launch()
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    open_dashboard(page, U); wait_trend_ready(page)

    order = page.evaluate("""(() => { const all = [...document.querySelectorAll('.cards, app-dashboard-trends, .nutrients')];
        return all.map(e => e.className || e.tagName.toLowerCase()); })()""")
    check("position: under the 3 summary cards, before 'สัดส่วนหมู่อาหาร'",
          len(order) == 3 and "cards" in order[0] and order[1] == "app-dashboard-trends" and "nutrients" in order[2], order)
    check("own toggle 7 วัน / 30 วัน, default 7 วัน (top toggle still 1 วัน)",
          page.inner_text(".ttg.on").strip() == "7 วัน" and page.get_attribute(".ttg.on", "aria-pressed") == "true"
          and page.inner_text(".banner .tg.on").strip() == "1 วัน")
    summ = norm(page.inner_text(".tr-summary"))
    check("summary: average 71 · ลดลง 9 คะแนนจากช่วงก่อนหน้า", summ == "เฉลี่ย 71 คะแนน · ลดลง 9 คะแนนจากช่วงก่อนหน้า", summ)

    labels = page.eval_on_selector_all(".pt", "els => els.map(e => e.getAttribute('aria-label'))")
    exp = [f"{dm(TODAY - timedelta(days=3))} · 80 คะแนน (ทำได้ดีมาก) ดูผลวิเคราะห์",
           f"{dm(TODAY - timedelta(days=2))} · 61 คะแนน (ดี) ดูผลวิเคราะห์",
           f"{dm(TODAY)} · 72 คะแนน (ดี) ดูผลวิเคราะห์"]
    check("points = latest analysis per day (72 not 50), 3 dots only", labels == exp, labels)
    d = page.get_attribute("app-dashboard-trends path.line", "d")
    check("gap day breaks the line (no 0, no line through)", d.count("M") == 2 and d.count("L") == 1, d)
    ys = page.eval_on_selector_all(".pt-dot", "els => els.map(e => +e.getAttribute('cy'))")
    check("higher score is drawn higher", ys[0] < ys[2] < ys[1], ys)
    xl = page.eval_on_selector_all("app-dashboard-trends .xlab", "els => els.map(e => e.textContent.trim())")
    check("x axis: 7 dates dd/mm (Thai time)", len(xl) == 7 and xl[-1] == dm(TODAY) and xl[0] == dm(TODAY - timedelta(days=6)), xl)
    yl = page.eval_on_selector_all("app-dashboard-trends .ylab", "els => els.map(e => e.textContent.trim())")
    check("y axis 0–100", yl[0] == "0" and yl[-1] == "100", yl)
    bands = page.eval_on_selector_all("app-dashboard-trends rect.band", "els => els.map(e => e.getAttribute('class'))")
    check("background bands good / fair / low", bands == ["band band-good", "band band-fair", "band band-low"], bands)
    page.hover(".pt >> nth=2")
    tip = page.inner_text(".tip").strip()
    check("hover → tooltip 'dd/mm · 72 คะแนน (ดี)'", tip == f"{dm(TODAY)} · 72 คะแนน (ดี)", tip)
    check("sr summary + hidden table (7 rows, gap day says ไม่ได้วิเคราะห์)",
          "เฉลี่ย 71 คะแนน" in page.inner_text("app-dashboard-trends p.sr-only")
          and page.locator("app-dashboard-trends table.sr-only tbody tr").count() == 7
          and "ไม่ได้วิเคราะห์" in page.inner_text("app-dashboard-trends table.sr-only"))

    mg = norm(page.inner_text(".mg-main"))
    check("most missed: 'เกลือแร่ (ผัก) ขาด 3 จาก 3 วันที่บันทึก'", mg == "เกลือแร่ (ผัก) ขาด 3 จาก 3 วันที่บันทึก", mg)
    bars = [norm(t) for t in page.locator(".mg-bars li").all_inner_texts()]
    check("bars for all 5 groups with counts", len(bars) == 5 and bars[2].endswith("ขาด 3/3 วัน") and bars[0].endswith("ขาด 0/3 วัน")
          and bars[3].endswith("ขาด 1/3 วัน") and bars[4].endswith("ขาด 2/3 วัน"), bars)
    rec_ids = page.eval_on_selector_all(".rec", "els => els.map(e => e.getAttribute('href').split('/').pop())")
    ids_sql = "','".join(rec_ids)
    has_group = sql(f"""select count(distinct ri.menu_id) from recipe_ingredient ri join ingredient_food_group g on g.ingredient_id = ri.ingredient_id
                       where ri.menu_id in ('{ids_sql}') and g.food_group = 'mineral'""")
    allergen = sql(f"""select count(*) from recipe_ingredient ri join ingredient_master m on m.id = ri.ingredient_id
                      where ri.menu_id in ('{ids_sql}') and (m.name like '%กุ้ง%' or m.name like '%กะปิ%' or m.name like '%น้ำพริกเผา%')""")
    check("4 recommended menus: have เกลือแร่, no shrimp allergen, menu-image component, link to /menu/:id",
          len(rec_ids) == 4 and has_group == "4" and allergen == "0" and page.locator(".rec app-menu-image").count() == 4,
          (has_group, allergen))
    shot_box = page.locator("app-dashboard-trends")
    shot_box.screenshot(path=os.path.join(SHOTS, "trends_7d_1440.png"))

    page.click(".pt >> nth=2"); page.wait_for_url(f"**/analysis/result/{latest}", timeout=8000)
    check("click a dot → result page of that day", page.url.endswith(f"/analysis/result/{latest}"))
    page.go_back(); wait_trend_ready(page)
    page.focus(".pt >> nth=1"); page.keyboard.press("Enter"); page.wait_for_url(f"**/analysis/result/{d2}", timeout=8000)
    check("keyboard: focus dot + Enter → result page", page.url.endswith(f"/analysis/result/{d2}"))
    page.go_back(); wait_trend_ready(page)

    page.click(".ttg:has-text('30 วัน')")
    page.wait_for_function("document.querySelectorAll('.pt').length === 6", timeout=8000)
    summ30 = norm(page.inner_text(".tr-summary"))
    check("switch 30 วัน → data changes (6 days, avg 69, no previous period → no comparison)", summ30 == "เฉลี่ย 69 คะแนน", summ30)
    check("30 วัน: hidden table 30 rows, top toggle unchanged",
          page.locator("app-dashboard-trends table.sr-only tbody tr").count() == 30 and page.inner_text(".banner .tg.on").strip() == "1 วัน")
    mg30 = norm(page.inner_text(".mg-main"))
    check("30 วัน: most missed counted over 6 days", mg30 == "เกลือแร่ (ผัก) ขาด 4 จาก 6 วันที่บันทึก", mg30)
    shot_box.screenshot(path=os.path.join(SHOTS, "trends_30d_1440.png"))
    ctx.close()

    # ---------- empty state (1 วัน) ----------
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    open_dashboard(page, E); wait_trend_ready(page)
    check("< 2 days → 'วิเคราะห์อย่างน้อย 2 วันเพื่อดูแนวโน้ม' + 'ไปวิเคราะห์'",
          "วิเคราะห์อย่างน้อย 2 วันเพื่อดูแนวโน้ม" in page.inner_text(".tr-empty")
          and page.get_attribute(".tr-empty .btn-maroon", "href") == "/analysis/review" and page.locator(".pt").count() == 0)
    page.locator("app-dashboard-trends").screenshot(path=os.path.join(SHOTS, "trends_empty_1440.png"))
    ctx.close()

    # ---------- ครบทุกหมู่ ----------
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    open_dashboard(page, F); wait_trend_ready(page)
    check("no missing group → 'เยี่ยมมาก! คุณกินครบทุกหมู่ในช่วงนี้', no recommendations",
          page.inner_text(".mg-all").strip() == "เยี่ยมมาก! คุณกินครบทุกหมู่ในช่วงนี้" and page.locator(".rec").count() == 0)
    ctx.close()

    # ---------- 390px ----------
    for user, name in [(U, "trends_7d_390.png"), (E, "trends_empty_390.png")]:
        ctx = b.new_context(viewport={"width": 390, "height": 844}, is_mobile=True, has_touch=True); page = ctx.new_page()
        open_dashboard(page, user); wait_trend_ready(page); page.wait_for_timeout(300)
        ok = page.evaluate("document.documentElement.scrollWidth") <= 390
        box = page.locator("app-dashboard-trends").bounding_box()
        check(f"390 {name}: no horizontal scroll, section fits", ok and box["x"] >= 0 and box["x"] + box["width"] <= 390, box)
        if user == U:
            sw = page.eval_on_selector(".plot svg", "e => +e.getAttribute('width')")
            check("390: chart width follows container (labels not shrunk)", 260 <= sw <= 360, sw)
        page.locator("app-dashboard-trends").screenshot(path=os.path.join(SHOTS, name))
        ctx.close()
    b.close()

sql(f"delete from users where username in ('{U}', '{E}', '{F}')")
print("\n".join(results)); print(f"\n{sum(r.startswith('PASS') for r in results)}/{len(results)} passed")
