"""Playwright: หน้าประวัติการใช้งาน /history + /history/liked (4300 → 8082). ไม่พิมพ์รหัสผ่าน/token."""
import e2e_config
import json, os, random, subprocess
from datetime import datetime, timedelta, timezone
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401

BASE = e2e_config.BASE
API = e2e_config.API
S = e2e_config.OUT
SHOTS = os.path.join(S, "shots_history"); os.makedirs(SHOTS, exist_ok=True)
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


def register(u):
    r = requests.post(f"{API}/api/auth/register", json={"username": u, "email": f"{u.lower()}@example.com",
                                                        "password": PW, "confirmPassword": PW})
    assert r.status_code == 201, r.text
    return r.json()["accessToken"]


def login(page, u):
    page.wait_for_selector("#login-username")
    page.fill("#login-username", u); page.fill("#login-password", PW); page.click(".auth-submit")


def no_hscroll(page, w):
    return page.evaluate("document.documentElement.scrollWidth") <= w


def stat(page, key):
    return " ".join(page.inner_text(f".stat[data-stat={key}]").split())


L, E = f"HistL{R}", f"HistE{R}"
tok_l = register(L); register(E)
uid_l = sql(f"select id from users where username='{L}'")

# 23 likes (ล่าสุด = ตัวสุดท้าย) → หน้าแรก 20 + หน้าสอง 3
ids = sql("select menu_id from recipe order by menu_name limit 23").split("\n")
for rid in ids:
    assert requests.post(f"{API}/api/recipes/{rid}/like", headers={"Authorization": f"Bearer {tok_l}"}).status_code == 204
api_liked = requests.get(f"{API}/api/users/me/liked-recipes?page=0&size=5", headers={"Authorization": f"Bearer {tok_l}"}).json()
top5 = [c["recipe"]["id"] for c in api_liked["content"]]
top5_names = [c["displayName"] for c in api_liked["content"]]

# ผลวิเคราะห์ที่เสร็จแล้ว (หน้าประวัติอ่านจาก eating_analysis): 3 วันก่อน 1 มื้อ/50, 20 วันก่อน 6 มื้อ/70, 100 วันก่อน 4 มื้อ/90; วันนี้ไม่มี
today = (datetime.now(timezone.utc) + timedelta(hours=7)).date()
for days, n, score in [(3, 1, 50), (20, 6, 70), (100, 4, 90)]:
    d = today - timedelta(days=days)
    lvl = "EXCELLENT" if score >= 80 else "GOOD" if score >= 60 else "FAIR"
    aid = sql(f"""insert into eating_analysis (user_id, analysis_date, status, step, weight_kg, height_cm, age, gender, bmi, bmi_category,
              food_groups, score_beneficial, score_limit, score_sweet_fat_salt, score_pattern, total_score, level, advice, advice_source,
              answers, created_at, finished_at) values ('{uid_l}', '{d}', 'DONE', 3, 55, 160, 25, 'female', 21.5, 'ปกติ',
              '{{"present":["protein","carb"],"missing":["mineral","vitamin","fat"]}}'::jsonb, 0, 0, 0, 0, {score}, '{lvl}', 'x', 'template',
              '{{}}'::jsonb, '{d} 12:00+07', '{d} 12:00+07') returning id""").splitlines()[0]
    for i in range(n):
        sql(f"insert into eating_analysis_meal (analysis_id, menu_name, meal_slot, liked_at, food_groups, position) values ('{aid}', 'x', 'lunch', now(), '[]', {i + 1})")
# 7d: 1 มื้อ / 50 · today: - · 30d: (1+6)/2 = 3.5 / 60 · all: 11/3 = 3.7 / 70

MOCK = {"content": [
    {"id": "a1", "recordedDate": "2026-09-24", "itemCount": 3, "score": 72, "maxScore": 100, "note": None,
     "foodGroups": [{"key": k, "label": l, "present": p} for k, l, p in
                    [("protein", "โปรตีน", True), ("carb", "คาร์โบไฮเดรต", True), ("mineral", "แร่ธาตุ", True),
                     ("vitamin", "วิตามิน", True), ("fat", "ไขมัน", False)]],
     "status": {"code": "NORMAL", "label": "ปกติ", "tone": "good"}},
    {"id": "a2", "recordedDate": "2026-09-23", "itemCount": None, "score": None, "maxScore": 100, "note": None,
     "foodGroups": [], "status": {"code": "LOW", "label": "ควรปรับ", "tone": "warn"}}],
    "page": 0, "size": 10, "totalElements": 12, "totalPages": 2, "hasNext": True}

with sync_playwright() as p:
    b = p.chromium.launch()

    # ================= ไม่ login =================
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    history_calls = []
    page.on("request", lambda r: history_calls.append(r.url) if ("/api/users/me/history" in r.url or "/api/users/me/liked-recipes" in r.url) else None)
    page.goto(f"{BASE}/history", wait_until="domcontentloaded"); page.wait_for_selector("#guest-title")
    page.wait_for_timeout(800)
    check("guest /history: no login redirect, shows guest page", page.url.endswith("/history")
          and page.inner_text("#guest-title") == "ไม่มีประวัติการใช้งานค่ะ"
          and "กรุณาสมัครสมาชิก เพื่อรับบริการวิเคราะห์ข้อมูลโภชนาการของเรา" in page.inner_text(".guest"))
    check("guest: breadcrumb 'ประวัติการใช้งาน'", page.inner_text(".breadcrumb").strip() == "ประวัติการใช้งาน")
    check("guest: no history/liked API calls", history_calls == [], history_calls)
    check("guest: navbar 'ประวัติ' active (only one)", page.locator(".nav-link.active").all_inner_texts() == ["ประวัติ"],
          page.locator(".nav-link.active").all_inner_texts())
    check("guest: brain art (real images/history/brain.png or placeholder with the path)",
          page.locator(".guest img.guest-art[src='images/history/brain.png']").count() == 1
          or "images/history/brain.png" in page.inner_text(".guest"))
    st = page.evaluate("""() => { const t = getComputedStyle(document.querySelector('#guest-title'));
         const btn = getComputedStyle(document.querySelector('.guest-login'));
         return [t.color, btn.backgroundColor, document.querySelectorAll('app-guest-empty-state').length,
                 document.querySelectorAll('.breadcrumb').length]; }""")
    check("guest: shared guest-empty-state, single breadcrumb, navy title/button as before",
          st == ["rgb(31, 45, 77)", "rgb(31, 45, 77)", 1, 1], st)
    check("guest: register link 'ยังไม่มีบัญชี? สมัครสมาชิก' → /register?returnUrl=/history",
          " ".join(page.inner_text(".guest-register").split()) == "ยังไม่มีบัญชี? สมัครสมาชิก"
          and page.get_attribute(".guest-register a", "href") == "/register?returnUrl=%2Fhistory")
    page.screenshot(path=os.path.join(SHOTS, "guest_1440.png"), full_page=True)
    page.set_viewport_size({"width": 390, "height": 844}); page.wait_for_timeout(300)
    check("guest 390: no horizontal scroll", no_hscroll(page, 390))
    page.screenshot(path=os.path.join(SHOTS, "guest_390.png"), full_page=True)
    page.set_viewport_size({"width": 1440, "height": 900})
    page.goto(f"{BASE}/history/liked", wait_until="domcontentloaded"); page.wait_for_function("location.pathname === '/login'")
    check("guest /history/liked → login with returnUrl", "returnUrl=%2Fhistory%2Fliked" in page.url, page.url)
    page.goto(f"{BASE}/history", wait_until="domcontentloaded"); page.wait_for_selector(".guest-login")
    page.click(".guest-login"); page.wait_for_function("location.pathname === '/login'")
    check("'เข้าสู่ระบบ' → /login?returnUrl=/history", "returnUrl=%2Fhistory" in page.url, page.url)
    login(page, L)
    page.wait_for_function("location.pathname === '/history'", timeout=8000); page.wait_for_selector("#hero-title")
    check("login → back to /history with data view", page.url.endswith("/history"))

    # ================= login + มีข้อมูล =================
    page.wait_for_selector(".liked-strip app-liked-card")
    hrefs = page.eval_on_selector_all(".liked-strip .lc-detail", "els => els.map(e => e.getAttribute('href'))")
    check("liked: 5 latest in order", hrefs == [f"/menu/{i}" for i in top5], hrefs)
    names = [n.strip() for n in page.locator(".liked-strip .lc-name").all_inner_texts()]
    check("liked: short names (displayName)", names == top5_names, names)
    check("liked: calories hidden (no data)", page.locator(".lc-cal").count() == 0)
    check("'ดูทั้งหมด' shown", page.locator(".see-all").count() == 1)
    check("hero title + subtitle", page.inner_text("#hero-title") == "ประวัติการใช้งานของคุณ"
          and "เราบันทึกประวัติพฤติกรรมของคุณไว้" in page.inner_text(".hero-sub"))
    page.wait_for_function("document.querySelector('.stat[data-stat=meals]').innerText.includes('1')")
    page.wait_for_selector(".a-table tbody tr")
    check("default 7d: range '7 วัน ล่าสุด', meals 1, score 50 /100 (from eating_analysis)",
          stat(page, "range") == "7 วัน ล่าสุด" and stat(page, "meals") == "1 มื้อ/วัน (เฉลี่ย)"
          and stat(page, "score") == "คะแนนพฤติกรรม 50 /100", [stat(page, k) for k in ("range", "meals", "score")])
    check("select default = 7 วันล่าสุด", page.eval_on_selector("#history-range", "e => e.value") == "7d")
    row = [c.strip() for c in page.locator(".a-table tbody tr").nth(0).locator("td").all_inner_texts()]
    check("7d table: real analysis row (date, 1 รายการ, 50, พอใช้)", page.locator(".a-table tbody tr").count() == 1
          and row[0] == (today - timedelta(days=3)).strftime("%d/%m/%Y") and row[1] == "1 รายการ" and row[3] == "50" and row[4] == "พอใช้", row)
    check("navbar 'ประวัติ' active", page.locator(".nav-link.active").all_inner_texts() == ["ประวัติ"])
    page.screenshot(path=os.path.join(SHOTS, "data_1440.png"), full_page=True)

    for rng, meals, rlabel in [("today", "- มื้อเฉลี่ยต่อวัน: ยังไม่มีข้อมูล", "วันนี้"), ("30d", "3.5 มื้อ/วัน (เฉลี่ย)", "30 วัน ล่าสุด"),
                               ("all", "3.7 มื้อ/วัน (เฉลี่ย)", "ทั้งหมด")]:
        with page.expect_response(lambda r: f"history/summary?range={rng}" in r.url):
            page.select_option("#history-range", rng)
        page.wait_for_timeout(250)
        check(f"range {rng}: stats change ({rlabel} / {meals})", stat(page, "range") == rlabel and stat(page, "meals") == meals,
              [stat(page, "range"), stat(page, "meals")])
        if rng == "today":
            page.wait_for_selector(".empty-analyses")
            check("today: no analyses → empty state + 'ไปวิเคราะห์' → /analysis, score '-'",
                  "ยังไม่มีประวัติการวิเคราะห์ในช่วงนี้" in page.inner_text(".analyses")
                  and page.get_attribute(".empty-analyses .empty-btn", "href") == "/analysis"
                  and stat(page, "score").startswith("คะแนนพฤติกรรม -"))

    # ตาราง: render สถานะ/หมู่หลายแบบ (mock API เฉพาะในเทสต์)
    seen_ranges = []
    def mock(route):
        seen_ranges.append(route.request.url)
        route.fulfill(status=200, content_type="application/json", body=json.dumps(MOCK))
    page.route("**/api/users/me/history/analyses**", mock)
    page.select_option("#history-range", "7d"); page.wait_for_selector(".a-table tbody tr")
    rows = page.locator(".a-table tbody tr")
    first = [c.strip() for c in rows.nth(0).locator("td").all_inner_texts()]
    check("table (mocked): changing range refetches analyses with range=7d", any("range=7d" in u for u in seen_ranges), seen_ranges)
    check("table: date dd/mm/yyyy, '3 รายการ', score, status 'ปกติ'",
          first[0] == "24/09/2026" and first[1] == "3 รายการ" and first[3] == "72" and first[4] == "ปกติ", first)
    dots = rows.nth(0).locator(".dot")
    check("table: 5 food-group dots (4 filled, 1 gray) + aria-label มี/ขาด",
          dots.count() == 5 and rows.nth(0).locator(".dot.on").count() == 4
          and "ขาด: ไขมัน" in rows.nth(0).locator(".groups").get_attribute("aria-label"))
    check("table: status pill tone class (good/warn)", "tone-good" in rows.nth(0).locator("td").nth(4).inner_html()
          and "tone-warn" in rows.nth(1).locator("td").nth(4).inner_html())
    second = [c.strip() for c in rows.nth(1).locator("td").all_inner_texts()]
    check("table: missing values → '-'", second[1] == "-" and second[2] == "-" and second[3] == "-", second)
    check("table: pager shown (หน้า 1 / 2)", "หน้า 1 / 2" in page.inner_text(".pager"))
    hdr = page.eval_on_selector(".a-table th", "e => getComputedStyle(e).backgroundColor")
    check("table header pink", hdr == "rgb(249, 230, 236)", hdr)
    page.screenshot(path=os.path.join(SHOTS, "data_table_mock_1440.png"), full_page=True)
    page.set_viewport_size({"width": 390, "height": 844}); page.wait_for_timeout(400)
    check("390 (mocked table): rows become cards (thead hidden), no horizontal scroll",
          page.eval_on_selector(".a-table thead", "e => getComputedStyle(e).display") == "none"
          and page.eval_on_selector(".a-table tbody tr", "e => getComputedStyle(e).display") == "block" and no_hscroll(page, 390))
    page.screenshot(path=os.path.join(SHOTS, "data_table_mock_390.png"), full_page=True)
    page.unroute("**/api/users/me/history/analyses**")
    page.select_option("#history-range", "7d"); page.select_option("#history-range", "today")
    page.wait_for_selector(".empty-analyses"); page.wait_for_timeout(300)
    strip = page.evaluate("(() => { const s = document.querySelector('.liked-strip'); return {sw: s.scrollWidth, cw: s.clientWidth, ox: getComputedStyle(s).overflowX}; })()")
    check("390: page no horizontal scroll; liked strip scrolls itself", no_hscroll(page, 390)
          and strip["sw"] > strip["cw"] and strip["ox"] == "auto", strip)
    page.screenshot(path=os.path.join(SHOTS, "data_390.png"), full_page=True)
    page.set_viewport_size({"width": 800, "height": 900}); page.wait_for_timeout(300)
    tops = page.eval_on_selector_all(".liked-strip > li", "els => els.map(e => Math.round(e.getBoundingClientRect().top))")
    check("tablet 800: 3 cards per row", tops[0] == tops[1] == tops[2] and tops[3] > tops[0], tops)
    page.set_viewport_size({"width": 1440, "height": 900}); page.wait_for_timeout(300)
    tops = page.eval_on_selector_all(".liked-strip > li", "els => els.map(e => Math.round(e.getBoundingClientRect().top))")
    check("desktop: 5 cards in one row", len(set(tops)) == 1 and len(tops) == 5, tops)
    fit = page.eval_on_selector_all(".liked-strip > li", "els => els.map(li => { const a = li.getBoundingClientRect(), d = li.querySelector('.lc-detail').getBoundingClientRect(); return d.left >= a.left - 0.5 && d.right <= a.right + 0.5; })")
    check("desktop: 'รายละเอียด' button fits inside its card", all(fit), fit)

    # รายละเอียด → หน้าเมนู
    page.click(".liked-strip li >> nth=1 >> .lc-detail"); page.wait_for_url(f"**/menu/{top5[1]}")
    check("'รายละเอียด' → /menu/:id of that recipe", page.url.endswith(f"/menu/{top5[1]}"))
    page.go_back(); page.wait_for_selector(".liked-strip app-liked-card")

    # ---------- ดูทั้งหมด ----------
    page.click(".see-all"); page.wait_for_url("**/history/liked"); page.wait_for_selector(".la-grid app-liked-card")
    check("ดูทั้งหมด: 20 cards on page 1, total 23, pager 1/2",
          page.locator(".la-grid app-liked-card").count() == 20 and "ทั้งหมด 23 เมนู" in page.inner_text(".la-count")
          and "หน้า 1 / 2" in page.inner_text(".la-pager"))
    check("ดูทั้งหมด: navbar 'ประวัติ' still active", page.locator(".nav-link.active").all_inner_texts() == ["ประวัติ"])
    page.screenshot(path=os.path.join(SHOTS, "liked_all_1440.png"), full_page=True)
    page.click(".la-pager button:has-text('ถัดไป')"); page.wait_for_function("document.querySelector('.la-pager span').innerText.includes('หน้า 2')")
    p2 = page.eval_on_selector_all(".la-grid .lc-detail", "els => els.map(e => e.getAttribute('href').split('/').pop())")
    check("page 2: remaining 3 (oldest likes)", sorted(p2) == sorted(ids[:3]), p2)
    target = p2[0]
    page.click(".la-grid li >> nth=0 >> .lc-unlike"); page.wait_for_selector(".cd-dialog")
    check("unlike asks confirmation", "ยกเลิกถูกใจเมนูนี้ใช่ไหม" in page.inner_text(".cd-dialog"))
    page.click(".cd-cancel"); page.wait_for_timeout(200)
    check("cancel keeps it", page.locator(".la-grid app-liked-card").count() == 3
          and sql(f"select count(*) from user_recipe_likes where user_id='{uid_l}' and recipe_id='{target}'") == "1")
    page.click(".la-grid li >> nth=0 >> .lc-unlike"); page.wait_for_selector(".cd-dialog")
    with page.expect_response(lambda r: r.request.method == "DELETE" and f"/api/recipes/{target}/like" in r.url):
        page.click(".cd-confirm")
    page.wait_for_function("document.querySelectorAll('.la-grid app-liked-card').length === 2")
    check("confirm → removed from list + DB, total 22", "ทั้งหมด 22 เมนู" in page.inner_text(".la-count")
          and target not in page.inner_html(".la-grid")
          and sql(f"select count(*) from user_recipe_likes where user_id='{uid_l}' and recipe_id='{target}'") == "0"
          and "ยกเลิกถูกใจ" in page.inner_text(".la-status"))
    page.set_viewport_size({"width": 390, "height": 844}); page.wait_for_timeout(300)
    page.click(".la-pager button:has-text('ก่อนหน้า')"); page.wait_for_function("document.querySelector('.la-pager span').innerText.includes('หน้า 1')")
    check("ดูทั้งหมด 390: no horizontal scroll", no_hscroll(page, 390))
    page.screenshot(path=os.path.join(SHOTS, "liked_all_390.png"), full_page=True)
    page.set_viewport_size({"width": 1440, "height": 900})

    # ---------- sidebar / redirect ----------
    page.goto(f"{BASE}/profile/history", wait_until="domcontentloaded"); page.wait_for_selector("#hero-title")
    check("/profile/history → redirect /history", page.url.endswith("/history") and "/profile" not in page.url, page.url)
    page.goto(f"{BASE}/profile", wait_until="domcontentloaded"); page.wait_for_selector(".menu-item")
    page.click(".menu-item:has-text('ประวัติ')"); page.wait_for_url("**/history"); page.wait_for_selector("#hero-title")
    check("sidebar 'ประวัติ' → /history", page.url.endswith("/history"))
    ctx.close()

    # ================= login ไม่มีข้อมูล =================
    for w, h in [(1440, 900), (390, 844)]:
        ctx = b.new_context(viewport={"width": w, "height": h}); page = ctx.new_page()
        page.goto(f"{BASE}/login?returnUrl=%2Fhistory", wait_until="domcontentloaded"); login(page, E)
        page.wait_for_function("location.pathname === '/history'", timeout=8000); page.wait_for_selector(".liked .empty")
        page.wait_for_selector(".empty-analyses")
        if w == 1440:
            check("empty user: 'ยังไม่มีเมนูที่คุณถูกใจ' + 'ไปสุ่มเมนู' → /recommend/random, no 'ดูทั้งหมด'",
                  "ยังไม่มีเมนูที่คุณถูกใจ" in page.inner_text(".liked")
                  and page.get_attribute(".liked .empty-btn", "href") == "/recommend/random" and page.locator(".see-all").count() == 0)
            check("empty user: stats meals '-' + ยังไม่มีข้อมูล, score '-'",
                  stat(page, "meals").startswith("-") and "ยังไม่มีข้อมูล" in stat(page, "meals")
                  and stat(page, "score").startswith("คะแนนพฤติกรรม -"), [stat(page, "meals"), stat(page, "score")])
            check("empty user: analyses empty state", "ยังไม่มีประวัติการวิเคราะห์ในช่วงนี้" in page.inner_text(".analyses"))
            art = page.evaluate("""[...document.querySelectorAll('.hero img')].filter(i => i.complete && i.naturalWidth > 0)
                .map(i => i.getAttribute('src'))""")
            check("hero art: hotpot + veggies images load (no placeholder)",
                  "images/history/hotpot.png" in art and "images/history/veggies.png" in art and page.locator(".hero .art-ph").count() == 0, art)
            page.click(".liked .empty-btn"); page.wait_for_url("**/recommend/random")
            check("'ไปสุ่มเมนู' → /recommend/random", page.url.endswith("/recommend/random"))
            page.go_back(); page.wait_for_selector(".liked .empty")
        else:
            check("empty user 390: no horizontal scroll", no_hscroll(page, 390))
        page.screenshot(path=os.path.join(SHOTS, f"empty_{w}.png"), full_page=True)
        ctx.close()
    b.close()

sql(f"delete from users where username in ('{L}', '{E}')")
print("\n".join(results)); print(f"\n{sum(r.startswith('PASS') for r in results)}/{len(results)} passed")
