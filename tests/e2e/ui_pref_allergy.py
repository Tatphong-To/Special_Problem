"""Playwright: pop-up ความชอบ 2 ขั้น (ความชอบ → อาหารที่แพ้) — guest (หน่วยความจำ) / login (users.allergies). 4300 → 8082.
ไม่พิมพ์รหัสผ่าน/token."""
import e2e_config
import quota_reset; quota_reset.reset_ai_chat()  # โควตาแชต guest/IP ของวันนี้ (เพดาน IP 30/วัน)
import json, os, random, subprocess
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401

BASE = e2e_config.BASE
API = e2e_config.API
S = e2e_config.OUT
SHOTS = os.path.join(S, "shots_pref_allergy"); os.makedirs(SHOTS, exist_ok=True)
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)
import settings_guard; settings_guard.use_defaults(R)   # คาดค่าตั้งเริ่มต้น — คืนค่าเดิมตอนจบ
PW = e2e_config.PW
results = []
ALLERGEN_SQL = "(m.name like '%กุ้ง%' or m.name like '%กะปิ%' or m.name like '%น้ำพริกเผา%' or m.name like '%ผักชี%')"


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


def login(page, u):
    page.wait_for_selector("#login-username:enabled", state="visible")
    page.wait_for_selector("#login-password:enabled", state="visible")
    for _ in range(3):
        page.fill("#login-username", u); page.fill("#login-password", PW)
        if page.input_value("#login-username") == u and page.input_value("#login-password"):
            break
        page.wait_for_timeout(200)
    page.click(".auth-submit")


def pressed(page, sel):
    return page.eval_on_selector_all(f"{sel}[aria-pressed='true']", "els => els.map(e => e.dataset.key || e.textContent.trim())")


def tags(page):
    return [t.replace("✕", "").strip() for t in page.locator("app-allergy-picker .tag").all_inner_texts()]


def add_custom(page, text):
    page.fill("#fpa-add", text); page.press("#fpa-add", "Enter"); page.wait_for_timeout(120)


def to_step2(page):
    page.click(".fpd-submit"); page.wait_for_selector(".fpa-actions"); page.wait_for_timeout(150)


def has_allergen(recipe_id):
    return sql(f"""select count(*) from recipe_ingredient ri join ingredient_master m on m.id = ri.ingredient_id
                   where ri.menu_id = '{recipe_id}' and {ALLERGEN_SQL}""") != "0" \
        or any(w in sql(f"select menu_name from recipe where menu_id = '{recipe_id}'") for w in ["กุ้ง", "ผักชี"])


U, V = f"PrfU{R}", f"PrfV{R}"
tok_u, uid = register(U)
tok_v, vid = register(V)
sql(f"""update users set allergies = '{{"keys":["egg"],"custom":[]}}'::jsonb, age = 30, gender = 'female', weight_kg = 60,
        height_cm = 165 where id='{uid}'""")

with sync_playwright() as p:
    b = p.chromium.launch()

    # ================= guest =================
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    spin_bodies, chat_bodies, banner_reqs = [], [], []
    page.on("request", lambda r: spin_bodies.append(r.post_data) if r.url.endswith("/api/recommend/random/spin") else
            chat_bodies.append(r.post_data) if r.url.endswith("/api/recommend/ai/chat") else
            banner_reqs.append((r.method, r.url, r.post_data)) if "/api/recommend/random/banner" in r.url else None)
    page.goto(f"{BASE}/home", wait_until="domcontentloaded")
    page.click("text=เริ่มสุ่มเมนู"); page.wait_for_selector(".fpd-dialog")
    check("step indicator 1/2 (dots + sr text)", page.inner_text(".fpd-step-no").strip() == "1/2"
          and page.locator(".fpd-dot").count() == 2 and "ขั้นที่ 1 จาก 2" in page.inner_text(".fpd-steps"))
    page.click(".fpd-card[data-key='noodle']"); page.click(".fpd-card[data-key='soup_curry']")
    check("step 1 button says 'ไปกันต่อ'", page.inner_text(".fpd-submit").strip() == "ไปกันต่อ")
    to_step2(page)
    check("'ไปกันต่อ' → step 2 (not random page)", page.url.endswith("/home") and page.inner_text(".fpd-title").strip() == "มีอาหารที่แพ้ไหม?"
          and page.inner_text(".fpd-lead").strip() == "เราจะไม่แนะนำเมนูที่มีอาหารเหล่านี้ให้คุณ" and page.inner_text(".fpd-step-no").strip() == "2/2")
    check("focus moves to step 2 title", page.evaluate("document.activeElement?.id") == "fpd-title")
    page.wait_for_selector("app-allergy-picker .choice[data-key]")
    chips = page.eval_on_selector_all("app-allergy-picker .choice[data-key]", "els => els.map(e => e.dataset.key)")
    check("10 standard options from /api/allergens + emoji, plus 'ไม่มีอาหารที่แพ้'", len(chips) == 10
          and page.locator("app-allergy-picker .choice[data-key] .emoji").count() == 10 and page.locator("app-allergy-picker .choice.none").inner_text().strip().endswith("ไม่มีอาหารที่แพ้"), chips)
    check("warning note same as profile", page.inner_text("app-allergy-picker .note").strip()
          == "ระบบกรองจากข้อมูลวัตถุดิบในสูตร อาจไม่ครบทุกส่วนผสม กรุณาตรวจสอบรายการวัตถุดิบก่อนรับประทาน")
    check("'เริ่มสุ่มเมนู' enabled without choosing anything", page.is_enabled(".fpa-actions .fpd-submit")
          and page.inner_text(".fpa-actions .fpd-submit").strip() == "เริ่มสุ่มเมนู")
    page.click("app-allergy-picker .choice[data-key='shrimp']"); add_custom(page, "ผักชี")
    page.click(".fpa-back"); page.wait_for_selector(".fpd-grid")
    check("'ย้อนกลับ' → step 1 with preferences kept", pressed(page, ".fpd-card") == ["soup_curry", "noodle"] or
          sorted(pressed(page, ".fpd-card")) == ["noodle", "soup_curry"], pressed(page, ".fpd-card"))
    to_step2(page)
    check("forward again keeps step-2 choices", pressed(page, "app-allergy-picker .choice[data-key]") == ["shrimp"] and tags(page) == ["ผักชี"])
    # ไม่มีอาหารที่แพ้: ล้างทั้งหมด; เลือกอื่น → หลุด
    page.click("app-allergy-picker .choice.none"); page.wait_for_timeout(150)
    check("'ไม่มีอาหารที่แพ้' clears everything", pressed(page, "app-allergy-picker .choice[data-key]") == [] and tags(page) == []
          and page.get_attribute("app-allergy-picker .choice.none", "aria-pressed") == "true")
    page.click("app-allergy-picker .choice[data-key='shrimp']"); page.wait_for_timeout(150)
    check("choosing a food releases 'ไม่มีอาหารที่แพ้'", page.get_attribute("app-allergy-picker .choice.none", "aria-pressed") == "false")
    add_custom(page, "ก" * 31)
    check("custom > 30 chars → error, not added", "ไม่เกิน 30 ตัวอักษร" in page.inner_text("app-allergy-picker .field-error") and tags(page) == [])
    add_custom(page, "ผักชี")
    check("Enter adds tag and clears the input", tags(page) == ["ผักชี"] and page.input_value("#fpa-add") == "")
    for i in range(9): add_custom(page, f"ของ{i}")
    add_custom(page, "เกินสิบ")
    check("max 10 custom items", len(tags(page)) == 10 and "ไม่เกิน 10 รายการ" in page.inner_text("app-allergy-picker .field-error"))
    for i in range(9): page.click(f"app-allergy-picker .tag-x[aria-label='ลบ ของ{i}']"); page.wait_for_timeout(60)
    page.wait_for_timeout(150)
    check("✕ removes tags", tags(page) == ["ผักชี"])
    for _ in range(14): page.keyboard.press("Tab")
    check("focus trap in step 2", page.evaluate("!!document.activeElement.closest('.fpd-dialog')"))
    page.locator(".fpd-dialog").screenshot(path=os.path.join(SHOTS, "step2_1440.png"))
    page.click(".fpa-actions .fpd-submit"); page.wait_for_url("**/recommend/random", timeout=8000)
    page.wait_for_selector(".spin-btn:enabled")
    with page.expect_response(lambda r: r.url.endswith("/api/recommend/random/spin")) as resp:
        page.click(".spin-btn")
    page.wait_for_selector(".result-title", timeout=15000)
    body = json.loads(spin_bodies[-1] or "{}")
    bm, bu, bb = banner_reqs[-1] if banner_reqs else (None, "", None)
    check("guest banner = POST with allergies in body, nothing in URL", bm == "POST" and "?" not in bu
          and json.loads(bb or "{}").get("allergies") == {"keys": ["shrimp"], "custom": ["ผักชี"]}, (bm, bu))
    check("guest spin body carries preferences + allergies", body.get("allergies") == {"keys": ["shrimp"], "custom": ["ผักชี"]}
          and body.get("preferences") == ["soup_curry", "noodle"], body)
    rid = resp.value.json()["recipe"]["id"]
    check("guest spin result has no กุ้ง/กะปิ/ผักชี", not has_allergen(rid), rid)
    # แชต AI ใน session เดียวกัน (นำทางในแอป ไม่รีโหลด)
    page.click(".nav-link:has-text('แนะนำ')"); page.wait_for_url("**/recommend/ai", timeout=8000)
    page.wait_for_selector("textarea, input[type=text]")
    box = page.locator("textarea").first if page.locator("textarea").count() else page.locator("input[type=text]").first
    page.wait_for_timeout(500)
    with page.expect_request(lambda r: r.url.endswith("/api/recommend/ai/chat"), timeout=10000):
        box.fill("ต้มยำกุ้ง"); box.press("Enter")
    page.wait_for_timeout(300)
    cb = json.loads(chat_bodies[-1]) if chat_bodies else {}
    check("guest AI chat body carries allergies (same session)", cb.get("allergies") == {"keys": ["shrimp"], "custom": ["ผักชี"]}, cb)
    store = page.evaluate("JSON.stringify({l: {...localStorage}, s: {...sessionStorage}, c: document.cookie})")
    cookies = json.dumps(ctx.cookies(), ensure_ascii=False)
    check("guest: nothing in localStorage/sessionStorage/cookies", all(w not in store + cookies for w in ["shrimp", "ผักชี", "allerg"]),
          store[:120])
    page.goto(f"{BASE}/recommend/random", wait_until="domcontentloaded"); page.wait_for_selector(".fpd-dialog")
    page.click(".fpd-card[data-key='noodle']"); to_step2(page); page.wait_for_selector("app-allergy-picker .choice[data-key]")
    check("guest: reload → values gone (pop-up again, step 2 empty)", pressed(page, "app-allergy-picker .choice[data-key]") == [] and tags(page) == [])
    ctx.close()

    # ================= login =================
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    page.goto(f"{BASE}/login?returnUrl=%2Fhome", wait_until="domcontentloaded"); login(page, U)
    page.wait_for_function("location.pathname === '/home'", timeout=8000)
    page.click("text=เริ่มสุ่มเมนู"); page.wait_for_selector(".fpd-dialog")
    page.click(".fpd-card[data-key='spicy']"); to_step2(page); page.wait_for_selector("app-allergy-picker .choice[data-key]")
    check("login: step 2 pre-ticked from profile (egg)", pressed(page, "app-allergy-picker .choice[data-key]") == ["egg"])
    page.keyboard.press("Escape"); page.wait_for_timeout(300)
    check("close mid-way (step 2) saves nothing", sql(f"select coalesce(food_preferences::text,'null') || '|' || allergies::text from users where id='{uid}'")
          == 'null|{"keys": ["egg"], "custom": []}')
    page.click("text=เริ่มสุ่มเมนู"); page.wait_for_selector(".fpd-dialog")
    page.click(".fpd-card[data-key='spicy']"); page.click(".fpd-card[data-key='noodle']"); to_step2(page)
    page.wait_for_selector("app-allergy-picker .choice[data-key='egg'][aria-pressed='true']")
    page.click("app-allergy-picker .choice[data-key='egg']"); page.click("app-allergy-picker .choice[data-key='shrimp']"); add_custom(page, "ผักชี")
    page.click(".fpa-actions .fpd-submit"); page.wait_for_url("**/recommend/random", timeout=8000)
    saved = sql(f"select food_preferences::text || '|' || allergies::text from users where id='{uid}'")
    check("login: saved allergies to profile together with preferences", saved == '["spicy", "noodle"]|{"keys": ["shrimp"], "custom": ["ผักชี"]}', saved)
    other = sql(f"select username || '|' || age || '|' || gender || '|' || weight_kg || '|' || height_cm from users where id='{uid}'")
    check("login: other profile fields unchanged by the save", other == f"{U}|30|female|60.00|165.00", other)
    page.wait_for_selector(".adjust-link"); page.click(".adjust-link"); page.wait_for_selector(".fpd-dialog")
    check("'ปรับความชอบ' opens step 1 with saved preferences", sorted(pressed(page, ".fpd-card")) == ["noodle", "spicy"])
    to_step2(page); page.wait_for_selector("app-allergy-picker .choice[data-key]")
    check("'ปรับความชอบ' step 2 has saved allergies", pressed(page, "app-allergy-picker .choice[data-key]") == ["shrimp"] and tags(page) == ["ผักชี"])
    page.click("app-allergy-picker .choice[data-key='milk']"); page.click(".fpd-close"); page.wait_for_timeout(300)
    check("'ปรับความชอบ' closed mid-way → profile unchanged",
          sql(f"select allergies::text from users where id='{uid}'") == '{"keys": ["shrimp"], "custom": ["ผักชี"]}')
    page.goto(f"{BASE}/profile", wait_until="domcontentloaded"); page.wait_for_selector(".allergy-row")
    page.wait_for_function("document.querySelectorAll('.allergy-row .tag').length > 0", timeout=8000)
    prof = [t.strip() for t in page.locator(".allergy-row .tag").all_inner_texts()]
    check("profile page shows the same allergies", prof == ["กุ้ง", "ผักชี"], prof)
    page.goto(f"{BASE}/recommend/random", wait_until="domcontentloaded")
    page.wait_for_selector(".spin-btn:enabled"); page.click(".spin-btn"); page.wait_for_selector(".result-title", timeout=15000)
    rid = sql(f"select recipe_id from random_spin_history where user_id='{uid}' order by created_at desc limit 1")
    check("login spin result has no กุ้ง/กะปิ/ผักชี", not has_allergen(rid), rid)
    ctx.close()

    # บัญชีที่ 2: ครั้งแรก → เลือกกุ้งแล้วกด "ไม่มีอาหารที่แพ้" → บันทึกว่าง
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    page.goto(f"{BASE}/login?returnUrl=%2Fhome", wait_until="domcontentloaded"); login(page, V)
    page.wait_for_function("location.pathname === '/home'", timeout=8000)
    page.click("text=เริ่มสุ่มเมนู"); page.wait_for_selector(".fpd-dialog")
    page.click(".fpd-card[data-key='clean']"); to_step2(page); page.wait_for_selector("app-allergy-picker .choice[data-key]")
    page.click("app-allergy-picker .choice[data-key='shrimp']"); add_custom(page, "ผักชี"); page.click("app-allergy-picker .choice.none")
    page.click(".fpa-actions .fpd-submit"); page.wait_for_url("**/recommend/random", timeout=8000)
    saved_v = sql(f"select food_preferences::text || '|' || allergies::text from users where id='{vid}'")
    check("'ไม่มีอาหารที่แพ้' + start → saved empty allergies + preferences", saved_v == '["clean"]|{"keys": [], "custom": []}', saved_v)
    ctx.close()

    # login ส่งอาหารที่แพ้ปลอมใน body → ใช้ DB (DB ว่าง → สุ่มได้แม้ body "แพ้ทุกอย่าง")
    r = requests.post(f"{API}/api/recommend/random/spin", headers={"Authorization": f"Bearer {tok_v}"},
                      json={"allergies": {"keys": [], "custom": ["า", "ั", "ิ", "่", "้", "ไ", "เ", "อ"]}})
    check("login + fake allergies in body → backend uses DB (200)", r.status_code == 200, r.status_code)

    # ================= 390 =================
    ctx = b.new_context(viewport={"width": 390, "height": 844}, is_mobile=True, has_touch=True); page = ctx.new_page()
    page.goto(f"{BASE}/home", wait_until="domcontentloaded")
    page.click("text=เริ่มสุ่มเมนู"); page.wait_for_selector(".fpd-dialog")
    page.click(".fpd-card[data-key='noodle']"); to_step2(page); page.wait_for_selector("app-allergy-picker .choice[data-key]")
    page.click("app-allergy-picker .choice[data-key='shrimp']"); add_custom(page, "ผักชี")
    check("390: fill + Enter at once → input cleared", page.input_value("#fpa-add") == "", page.input_value("#fpa-add"))
    ok = page.evaluate("document.documentElement.scrollWidth") <= 390
    box = page.locator(".fpd-dialog").bounding_box()
    check("390 step 2: no horizontal scroll, dialog fits", ok and box["x"] >= 0 and box["x"] + box["width"] <= 390, box)
    page.screenshot(path=os.path.join(SHOTS, "step2_390.png"), full_page=False)
    page.locator(".fpd-dialog").screenshot(path=os.path.join(SHOTS, "step2_390_full.png"))
    ctx.close()
    b.close()

sql(f"delete from users where username in ('{U}', '{V}')")
print("\n".join(results)); print(f"\n{sum(r.startswith('PASS') for r in results)}/{len(results)} passed")
