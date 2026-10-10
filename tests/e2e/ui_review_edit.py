"""Playwright: แก้รายการมื้อในหน้าตรวจสอบเมนู (/analysis/review) — 4300 → 8082, LLM = mock_ollama 11501.
ลบ/เลิกทำ, เปลี่ยนมื้อ, เพิ่มจาก pop-up ค้นหา, empty state, วิเคราะห์หลังแก้, ภาพ 1440/390. ไม่พิมพ์รหัสผ่าน/token."""
import e2e_config
import os, random, subprocess, time
from datetime import datetime, timedelta, timezone
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401

BASE = e2e_config.BASE
API = e2e_config.API
MOCK = e2e_config.MOCK
S = e2e_config.OUT
SHOTS = os.path.join(S, "shots_review_edit"); os.makedirs(SHOTS, exist_ok=True)
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชี/ข้อมูลของรอบนี้ตอนจบ แม้ล้มกลางทาง
PW = e2e_config.PW
results = []
TH = timezone(timedelta(hours=7))
TODAY = datetime.now(TH).date()
ANSWERS = {"snack": "once", "sweet_drink": "1", "extra_seasoning": "some", "breakfast": "yes", "on_time": "yes", "grazing": "some"}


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


def H(tok):
    return {"Authorization": f"Bearer {tok}"}


def login(page, u):
    # รอช่องพร้อมก่อนกรอก + ตรวจค่าก่อนกด (กัน flaky แบบ ui_spin2: กดตอนช่องยังว่าง)
    page.wait_for_selector("#login-username:enabled", state="visible")
    page.wait_for_selector("#login-password:enabled", state="visible")
    for _ in range(3):
        page.fill("#login-username", u); page.fill("#login-password", PW)
        if page.input_value("#login-username") == u and page.input_value("#login-password"):
            break
        page.wait_for_timeout(200)
    page.click(".auth-submit")


def no_hscroll(page, w):
    return page.evaluate("document.documentElement.scrollWidth") <= w


def shot(page, name, full=True):
    page.screenshot(path=os.path.join(SHOTS, name), full_page=full)


def api_review(tok):
    return requests.get(f"{API}/api/analyses/review", headers=H(tok)).json()


def ui_marks(page):
    return {e["key"]: e["on"] for e in page.eval_on_selector_all(
        ".overview .mark", "els => els.map((e, i) => ({key: i, on: e.classList.contains('on')}))")}


def marks_match_api(page, tok):
    rv = api_review(tok)
    exp = {i: g["present"] for i, g in enumerate(rv["overview"]["groups"])}
    return ui_marks(page) == exp, rv


def rows(page):
    return page.locator(".meal-list li.row")


def wait_rows(page, n):
    page.wait_for_function(f"document.querySelectorAll('.meal-list li.row').length === {n}", timeout=8000)


def wait_pill(page, n):
    page.wait_for_function(f"document.querySelector('.count-pill')?.textContent.trim() === '{n} รายการ'", timeout=8000)


def wait_idle(page, tok):
    """รอให้คำขอแก้รายการจบ: overview บนจอ = API"""
    for _ in range(40):
        ok, _rv = marks_match_api(page, tok)
        if ok and page.is_enabled(".actions .btn-primary") == bool(_rv["count"]):
            return True
        page.wait_for_timeout(150)
    return False


U, E = f"RvwU{R}", f"RvwE{R}"
tok_u = register(U); tok_e = register(E)
uid_u = sql(f"select id from users where username='{U}'")
sql(f"update users set weight_kg=60, height_cm=165, age=30, gender='female' where id='{uid_u}'")
# เมนูถูกใจ 3 เมนู: เมนูแรกมีหมู่อาหารที่สองเมนูหลังไม่มี → ลบแล้วภาพรวมเปลี่ยนแน่
cands = sql("""select r.menu_id || '|' || string_agg(distinct g.food_group, ',' order by g.food_group) from recipe r
               join recipe_ingredient ri on ri.menu_id = r.menu_id join ingredient_food_group g on g.ingredient_id = ri.ingredient_id
               where r.image_url like 'http%' group by r.menu_id, r.menu_name order by r.menu_name limit 200""").split("\n")
groups = {c.split("|")[0]: set(c.split("|")[1].split(",")) for c in cands}
ids = list(groups)
pair = next((a, b2) for a in ids for b2 in ids if a != b2 and len(groups[a] | groups[b2]) <= 3)
rest = set().union(*(groups[x] for x in pair))
first = next(x for x in ids if x not in pair and groups[x] - rest)
menus = [first, *pair]
for m, hh in zip(menus, ["08:10", "12:30", "18:45"]):
    assert requests.post(f"{API}/api/recipes/{m}/like", headers=H(tok_u)).status_code == 204
    sql(f"update user_recipe_likes set created_at = '{TODAY} {hh}:00+07' where user_id='{uid_u}' and recipe_id='{m}'")
requests.get(f"{MOCK}/__mode?delay=0.3&fail=0")

# เมนูที่จะเพิ่มเอง: ชื่อสั้นค้นเจอและไม่อยู่ในรายการ
add_query = "ข้าวผัด"
search = requests.get(f"{API}/api/recipes/search", params={"q": add_query}, headers=H(tok_u)).json()
add_target = next(r for r in search if r["id"] not in menus)

with sync_playwright() as p:
    b = p.chromium.launch()
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    page.goto(f"{BASE}/login?returnUrl=%2Fanalysis%2Freview", wait_until="domcontentloaded"); login(page, U)
    page.wait_for_function("location.pathname === '/analysis/review'", timeout=8000)
    wait_rows(page, 3)
    check("3 liked menus listed, none with 'เพิ่มเอง' badge", page.locator(".badge-manual").count() == 0)
    check("each row: meal dropdown (4 options) + ✕ 'ไม่ได้กิน'",
          page.locator(".slot-select select").count() == 3 and page.locator(".rm-btn").count() == 3
          and page.eval_on_selector(".slot-select select", "e => [...e.options].map(o => o.text.trim()).join(',')")
          == "มื้อเช้า,มื้อกลางวัน,มื้อเย็น,มื้อดึก")
    check("'+ เพิ่มเมนูที่กิน' above the list", page.locator(".list-tools .add-btn").inner_text().strip() == "+ เพิ่มเมนูที่กิน")
    before = ui_marks(page)

    # ================= ลบ → หาย + toast + เลิกทำ =================
    page.click(".meal-list li.row >> nth=0 >> .rm-btn")
    wait_rows(page, 2)
    wait_pill(page, 2)
    toast = " ".join(page.inner_text(".toast").split())
    check("remove: row gone at once + toast 'ลบแล้ว · เลิกทำ'", toast.startswith("ลบแล้ว") and "· เลิกทำ" in toast, toast)
    check("remove: focus stays on page (next ✕)", page.evaluate("document.activeElement?.classList.contains('rm-btn')"))
    check("toast region role=status", page.get_attribute(".toast-region", "role") == "status")
    check("remove: overview updated = API (food groups of edited list)", wait_idle(page, tok_u) and ui_marks(page) != before,
          (before, ui_marks(page)))
    shot(page, "review_removed_toast_1440.png", full=False)
    page.click(".undo-btn")
    wait_rows(page, 3); wait_pill(page, 3)
    check("undo within 5s → row back, toast gone", page.locator(".toast").count() == 0
          and wait_idle(page, tok_u) and ui_marks(page) == before)
    page.click(".meal-list li.row >> nth=0 >> .rm-btn"); wait_rows(page, 2)
    page.wait_for_timeout(5300)
    check("toast disappears after 5s", page.locator(".toast").count() == 0)
    page.reload(); wait_rows(page, 2)
    check("removal persisted after reload", api_review(tok_u)["count"] == 2)
    liked = sql(f"select count(*) from user_recipe_likes where user_id='{uid_u}'")
    check("removed menu is still liked (likes = 3)", liked == "3", liked)

    # ================= เปลี่ยนมื้อ → รีเฟรชยังอยู่ =================
    page.goto(f"{BASE}/analysis/review", wait_until="domcontentloaded"); wait_rows(page, 2)
    first_row_menu = page.get_attribute(".meal-list li.row >> nth=0 >> a.meal", "href").split("/")[-1]
    page.select_option(".meal-list li.row >> nth=0 >> select", "late")
    page.wait_for_function(f"document.querySelector('.meal-list li.row:last-child a.meal').getAttribute('href').endsWith('{first_row_menu}')",
                           timeout=8000)
    page.reload(); wait_rows(page, 2)
    last_sel = page.eval_on_selector(".meal-list li.row:last-child select", "e => e.value")
    last_href = page.get_attribute(".meal-list li.row:last-child a.meal", "href")
    check("change meal → saved; after reload still 'มื้อดึก' and sorted last", last_sel == "late" and last_href.endswith(first_row_menu),
          (last_sel, last_href))

    # ================= เพิ่มจาก pop-up ค้นหา =================
    page.click(".list-tools .add-btn"); page.wait_for_selector("[role=dialog]")
    dlg = page.locator("[role=dialog]")
    check("pop-up: role=dialog aria-modal, labelled, focus in search box",
          dlg.get_attribute("aria-modal") == "true" and dlg.get_attribute("aria-labelledby") == "am-title"
          and page.evaluate("document.activeElement?.id") == "am-search")
    check("pop-up: default meal = current time slot", page.input_value("#am-slot") == api_review(tok_u)["currentSlot"])
    page.fill("#am-search", "ก"); page.wait_for_timeout(500)
    check("1 char → 'พิมพ์อย่างน้อย 2 ตัวอักษร', no request results",
          "พิมพ์อย่างน้อย 2 ตัวอักษร" in page.inner_text("#am-status") and page.locator(".am-item").count() == 0)
    calls = []
    page.on("request", lambda r: calls.append(r.url) if "/api/recipes/search" in r.url else None)
    page.fill("#am-search", "zzqxw")
    page.wait_for_function("document.querySelector('#am-status').textContent.includes('ไม่พบเมนูนี้ในระบบ')", timeout=5000)
    check("not found → 'ไม่พบเมนูนี้ในระบบ'", page.locator(".am-item").count() == 0)
    calls.clear()
    page.type("#am-search", "", delay=0); page.fill("#am-search", "")
    page.type("#am-search", add_query, delay=40)
    page.wait_for_selector(".am-item", timeout=5000); page.wait_for_timeout(400)
    check("debounce: typing a word → 1 search request", len(calls) == 1, calls)
    n = page.locator(".am-item").count()
    check("results ≤ 20 with menu image component + short name", 0 < n <= 20 and page.locator(".am-item app-menu-image").count() == n
          and page.locator(".am-item b").first.inner_text().strip() == search[0]["name"], n)
    shot(page, "popup_search_1440.png", full=False)
    # focus trap
    for _ in range(12): page.keyboard.press("Tab")
    check("focus trap: Tab stays inside dialog", page.evaluate("document.querySelector('[role=dialog]').contains(document.activeElement)"))
    page.keyboard.press("Escape"); page.wait_for_timeout(200)
    check("Esc closes pop-up + focus back to add button", page.locator("[role=dialog]").count() == 0
          and page.evaluate("document.activeElement?.classList.contains('add-btn')"))
    page.click(".list-tools .add-btn"); page.wait_for_selector("[role=dialog]")
    page.click(".am-close"); page.wait_for_timeout(200)
    check("X closes pop-up", page.locator("[role=dialog]").count() == 0)
    page.click(".list-tools .add-btn"); page.wait_for_selector("[role=dialog]")
    check("'เพิ่ม' disabled until a menu is chosen", not page.is_enabled(".am-btns .btn-primary"))
    page.fill("#am-search", add_query); page.wait_for_selector(".am-item", timeout=5000)
    idx = next(i for i, r in enumerate(search) if r["id"] == add_target["id"])
    page.locator(".am-item").nth(idx).click()
    page.select_option("#am-slot", "breakfast")
    page.click(".am-btns .btn-primary")
    page.wait_for_selector("[role=dialog]", state="detached", timeout=8000)
    wait_rows(page, 3); wait_pill(page, 3)
    manual_rows = page.locator(".meal-list li.row:has(.badge-manual)")
    check("added menu in list with 'เพิ่มเอง' badge, meal = มื้อเช้า (sorted first)", manual_rows.count() == 1
          and manual_rows.locator("a.meal").get_attribute("href") == f"/menu/{add_target['id']}"
          and page.eval_on_selector(".meal-list li.row:first-child select", "e => e.value") == "breakfast"
          and page.locator(".meal-list li.row:first-child .badge-manual").inner_text().strip() == "เพิ่มเอง")
    check("add: overview = API", wait_idle(page, tok_u))
    check("liked rows have no badge", page.locator(".meal-list li.row:not(:has(.badge-manual))").count() == 2)
    shot(page, "review_with_manual_1440.png")

    # แพ้กุ้ง → ผลค้นหาไม่มีเมนูที่มีกุ้ง
    sql(f"""update users set allergies = '{{"keys":["shrimp"],"custom":[]}}'::jsonb where id='{uid_u}'""")
    page.click(".list-tools .add-btn"); page.wait_for_selector("[role=dialog]")
    page.fill("#am-search", "กุ้ง")
    page.wait_for_function("!document.querySelector('#am-status').textContent.includes('กำลังค้นหา') && "
                           "!document.querySelector('#am-status').textContent.includes('พิมพ์อย่างน้อย')", timeout=5000)
    names = page.locator(".am-item b").all_inner_texts()
    check("allergic to shrimp: search 'กุ้ง' shows no shrimp menus", all("กุ้ง" not in t for t in names), names[:5])
    page.keyboard.press("Escape")
    sql(f"update users set allergies = null where id='{uid_u}'")

    # ================= วิเคราะห์หลังแก้ =================
    edited = api_review(tok_u)
    exp_present = set().union(*(set(i["foodGroups"]) for i in edited["items"]))
    page.click(".actions .btn-primary"); page.wait_for_selector("[role=dialog]")
    page.wait_for_function("document.querySelector('#ad-weight').value === '60'")
    page.click(".ad-primary"); page.wait_for_selector(".questions")
    for k, v in ANSWERS.items():
        page.evaluate("([k, v]) => [...document.querySelectorAll(`input[name='q-${k}']`)].find(i => i.value === v).closest('label').click()", [k, v])
    page.click(".ad-primary"); page.wait_for_url("**/analysis/processing/**")
    aid = page.url.rsplit("/", 1)[1]
    page.wait_for_url(f"**/analysis/result/{aid}", timeout=20000); page.wait_for_selector(".advice-box")
    res = requests.get(f"{API}/api/analyses/{aid}", headers=H(tok_u)).json()
    got = [(m["recipeId"], m["mealLabel"]) for m in res["meals"]]
    exp = [(i["recipeId"], i["mealLabel"]) for i in edited["items"]]
    check("analysis snapshot = edited list (removed gone, added in, meals changed)", got == exp, (got, exp))
    present = {g["key"] for g in res["foodGroups"] if g["present"]}
    check("result food groups = union of edited list", present == exp_present, (present, exp_present))
    labels = {g["key"]: g["label"] for g in res["foodGroups"]}
    exp_missing = [labels[k] for k in labels if k not in exp_present]
    shown_missing = [t.strip() for t in page.locator(".pair-left .chip").all_inner_texts()]
    check("result page shows missing groups of edited list", (not exp_missing and "กินครบ 5 หมู่" in page.inner_text(".pair-left"))
          or shown_missing == exp_missing, (shown_missing, exp_missing))
    shot(page, "result_after_edit_1440.png")
    page.goto(f"{BASE}/history", wait_until="domcontentloaded"); page.wait_for_selector(".a-table tbody tr")
    row = [c.strip() for c in page.locator(".a-table tbody tr").nth(0).locator("td").all_inner_texts()]
    check("history row: 3 รายการ (from snapshot)", row[1] == "3 รายการ", row)
    ctx.close()

    # ================= empty state → เพิ่มเมนูได้ =================
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    page.goto(f"{BASE}/login?returnUrl=%2Fanalysis%2Freview", wait_until="domcontentloaded"); login(page, E)
    page.wait_for_function("document.querySelector('.meals .empty')?.textContent.includes('ยังไม่มีเมนูที่บันทึกในวันนี้')", timeout=8000)
    check("empty state: '+ เพิ่มเมนูที่กิน' + 'ไปสุ่มเมนู', analyse disabled",
          page.locator(".meals .empty .add-btn").inner_text().strip() == "+ เพิ่มเมนูที่กิน"
          and page.get_attribute(".meals a.empty-btn", "href") == "/recommend/random"
          and not page.is_enabled(".actions .btn-primary"))
    page.click(".meals .empty .add-btn"); page.wait_for_selector("[role=dialog]")
    page.fill("#am-search", add_query); page.wait_for_selector(".am-item", timeout=5000)
    page.locator(".am-item").first.click(); page.click(".am-btns .btn-primary")
    wait_rows(page, 1)
    check("empty state: added menu → 1 row with badge, analyse enabled",
          page.locator(".badge-manual").count() == 1 and page.is_enabled(".actions .btn-primary"))
    ctx.close()

    # ================= 390px =================
    ctx = b.new_context(viewport={"width": 390, "height": 844}, is_mobile=True, has_touch=True); page = ctx.new_page()
    page.goto(f"{BASE}/login?returnUrl=%2Fanalysis%2Freview", wait_until="domcontentloaded"); login(page, U)
    page.wait_for_function("location.pathname === '/analysis/review'", timeout=8000); wait_rows(page, 3)
    check("390 review: no horizontal scroll", no_hscroll(page, 390))
    rb = page.locator(".meal-list li.row").first.bounding_box()
    check("390 review: row fits width", rb["x"] >= 0 and rb["x"] + rb["width"] <= 390, rb)
    shot(page, "review_with_manual_390.png")
    page.click(".list-tools .add-btn"); page.wait_for_selector("[role=dialog]")
    page.fill("#am-search", add_query); page.wait_for_selector(".am-item", timeout=5000); page.wait_for_timeout(300)
    box = page.locator(".am-dialog").bounding_box()
    check("390 pop-up: near full screen", box["width"] >= 370 and box["height"] >= 844 * 0.9, box)
    check("390 pop-up: no horizontal scroll", no_hscroll(page, 390))
    shot(page, "popup_search_390.png", full=False)
    page.keyboard.press("Escape")
    ctx.close()
    b.close()

print("\n".join(results)); print(f"\n{sum(r.startswith('PASS') for r in results)}/{len(results)} passed")
