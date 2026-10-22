"""Playwright + API: ซ่อนเมนูที่ไม่ใช่มื้ออาหาร (ของหวาน เครื่องดื่ม ค็อกเทล ขนมขบเคี้ยว) จากการแนะนำ — 4300 → 8082, LLM = mock_ollama 11501.
หน้าแรก / pop-up ความชอบ / โหมดสุ่ม + แบนเนอร์ / แชต AI / ค้นหาเพิ่มมื้อ / หน้ารายละเอียดเมนูที่ซ่อน. ไม่พิมพ์รหัสผ่าน/token."""
import e2e_config
import quota_reset; quota_reset.reset(); quota_reset.reset_ai_chat()
import os, random, subprocess
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401
import login_helper

BASE = e2e_config.BASE
API = e2e_config.API
SHOTS = os.path.join(e2e_config.OUT, "shots_non_meal"); os.makedirs(SHOTS, exist_ok=True)
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)
import settings_guard; settings_guard.use_defaults(R)   # คาดค่าเริ่มต้น (ซ่อนทุกประเภท + ซ่อน "รสหวาน")
PW = e2e_config.PW
REFUSE = "ระบบแนะนำเฉพาะเมนูอาหาร ลองบอกว่าอยากกินอาหารแบบไหนดูนะ"
RES = os.path.join(e2e_config.ROOT, "backend", "src", "main", "resources", "recipe-quality")
results = []


def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


def ids(path):
    with open(path, encoding="utf-8") as f:
        return {line.split("#", 1)[0].strip().lower() for line in f if line.split("#", 1)[0].strip()}


NON_MEAL = ids(os.path.join(RES, "non-meal-recipes.txt"))
HIDDEN = NON_MEAL | ids(os.path.join(RES, "suspect-recipes.txt"))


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


def ask(page, text):
    n = page.locator(".row.bot").count()
    page.fill("#ai-input", text); page.press("#ai-input", "Enter")
    page.wait_for_function(f"document.querySelectorAll('.row.bot:not([aria-busy])').length > {n}", timeout=20000)
    last = page.locator(".row.bot").nth(-1)
    return last.inner_text(), last.locator(".menu").count()


U, V = f"NmlU{R}", f"NmlV{R}"
tok = register(U)
tok_v = register(V)   # UI: ยังไม่ได้สุ่มวันนี้ → หน้าโหมดสุ่มมีปุ่ม "ปรับความชอบ"
requests.put(f"{API}/api/users/me/food-preferences", json={"preferences": ["sweet", "noodle"]}, headers=H(tok_v))
# หน้าตรวจสอบเมนูต้องมีข้อมูลร่างกาย + มื้อของวันนี้ (ถูกใจ 1 เมนูปกติ)
sql(f"update users set weight_kg=60, height_cm=165, age=30, gender='female' where username='{V}'")
meal = sql("select menu_id from recipe where menu_name like '%กะเพรา%' and image_url like 'http%' order by menu_name limit 1")
requests.post(f"{API}/api/recipes/{meal}/like", headers=H(tok_v))
check("non-meal list loaded", len(NON_MEAL) > 150, len(NON_MEAL))
check("GET /api/food-preferences/options → hidden [sweet]",
      requests.get(f"{API}/api/food-preferences/options").json() == {"hidden": ["sweet"]})

# ---------------- API: สุ่ม / แบนเนอร์ / หน้าแรก / ค้นหา ----------------
requests.put(f"{API}/api/users/me/food-preferences", json={"preferences": ["sweet", "fried"]}, headers=H(tok))
spun = []
for _ in range(5):   # โควตาผู้ใช้ 5 ครั้ง/วัน (50 ครั้งอยู่ใน NonMealRecommendationTest ของ backend)
    r = requests.post(f"{API}/api/recommend/random/spin", json={}, headers=H(tok))
    if r.status_code == 200:
        spun.append(r.json()["recipe"]["id"].lower())
check("5 spins (saved prefs sweet + fried) → no hidden menu", len(spun) == 5 and not set(spun) & HIDDEN, spun)
banner = [b["id"].lower() for _ in range(5)
          for b in requests.post(f"{API}/api/recommend/random/banner", json={}, headers=H(tok)).json()]
check("banner ×5 → no hidden menu", banner and not set(banner) & HIDDEN, len(banner))
home_ids = []
for tag in ("อาหารตามสั่ง", "เมนูกับข้าว", "เมนูผัด"):
    home_ids += [x["id"].lower() for x in requests.get(f"{API}/api/recipes", params={"tags": tag, "size": 100, "sort": "newest"}).json()["content"]]
check("home card API (3 categories, 100 each) → no hidden menu", home_ids and not set(home_ids) & HIDDEN, len(home_ids))
found = requests.get(f"{API}/api/recipes/search", params={"q": "ชาไทย"}, headers=H(tok)).json()
check("search 'ชาไทย' (add meal) → no non-meal menu (เจ้าของตัดสิน 2026-10-22)", not any(x["id"].lower() in NON_MEAL for x in found),
      [x["name"] for x in found])
saved = requests.put(f"{API}/api/users/me/food-preferences", json={"preferences": ["noodle"]}, headers=H(tok)).json()
check("PUT without sweet → saved sweet kept", set(saved["preferences"]) == {"noodle", "sweet"}, saved)

with sync_playwright() as p:
    b = p.chromium.launch()

    # ---------------- guest: หน้าแรก + pop-up ----------------
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    seen = []
    page.on("response", lambda r: seen.append(r) if "/api/recipes?" in r.url else None)
    page.goto(f"{BASE}/home", wait_until="domcontentloaded")
    page.wait_for_selector(".menu-card", timeout=20000); page.wait_for_load_state("networkidle")
    cards = [x["id"].lower() for r in seen for x in r.json().get("content", [])]
    check("home page cards → no hidden menu", cards and not set(cards) & HIDDEN, len(cards))
    page.click("text=เริ่มสุ่มเมนู"); page.wait_for_selector(".fpd-card")
    keys = page.eval_on_selector_all(".fpd-card", "els => els.map(e => e.dataset.key)")
    check("guest pop-up: 8 options, no 'รสหวาน'", len(keys) == 8 and "sweet" not in keys
          and "รสหวาน" not in page.inner_text(".fpd-grid"), keys)
    page.screenshot(path=os.path.join(SHOTS, "popup_guest_1440.png"))
    ctx.close()

    # ---------------- login ----------------
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    page.goto(f"{BASE}/login?returnUrl=%2Frecommend%2Frandom", wait_until="domcontentloaded")
    login_helper.fill_login(page, V, PW)
    page.wait_for_function("location.pathname === '/recommend/random'", timeout=10000)
    page.wait_for_selector(".adjust-link", timeout=15000); page.wait_for_load_state("networkidle"); page.wait_for_timeout(300)
    page.click(".adjust-link"); page.wait_for_selector(".fpd-card")
    keys = page.eval_on_selector_all(".fpd-card", "els => els.map(e => e.dataset.key)")
    on = page.eval_on_selector_all(".fpd-card[aria-pressed='true']", "els => els.map(e => e.dataset.key)")
    check("login 'ปรับความชอบ': no sweet card, saved noodle still selected", "sweet" not in keys and on == ["noodle"], (keys, on))
    page.screenshot(path=os.path.join(SHOTS, "popup_login_1440.png"))
    page.click(".fpd-submit"); page.click(".fpa-actions .fpd-submit"); page.wait_for_timeout(800)
    prefs = requests.get(f"{API}/api/users/me/food-preferences", headers=H(tok_v)).json()["preferences"]
    check("save from pop-up → sweet still stored (no effect)", set(prefs) == {"noodle", "sweet"}, prefs)

    # แชต AI
    page.goto(f"{BASE}/recommend/ai", wait_until="domcontentloaded"); page.wait_for_selector("#ai-input")
    for msg in ("ขอของหวาน", "ขอเครื่องดื่มหน่อย", "อยากได้ค็อกเทล"):
        text, menus = ask(page, msg)
        check(f"AI chat '{msg}' → polite reply, no menu", REFUSE in text and menus == 0, (text[:60], menus))
    page.screenshot(path=os.path.join(SHOTS, "ai_refuse_1440.png"))
    text, menus = ask(page, "ขอ 3 เมนูของทอด")
    chat_ids = page.eval_on_selector_all(".row.bot >> nth=-1 >> a[href^='/menu/']",
                                         "els => els.map(e => e.getAttribute('href').split('?')[0].split('/').pop().toLowerCase())")
    check("AI chat normal request → menus, none hidden", menus > 0 and not set(chat_ids) & HIDDEN, (menus, chat_ids))

    # ค้นหาเพิ่มมื้อ (หน้าตรวจสอบเมนู)
    page.goto(f"{BASE}/analysis/review", wait_until="domcontentloaded")
    page.wait_for_selector(".list-tools .add-btn", timeout=15000)
    page.click(".list-tools .add-btn"); page.wait_for_selector("#am-search")
    # เจ้าของตัดสิน 2026-10-22 (manual ANA-03): ค้นหาเพิ่มมื้อไม่เจอเมนูที่ไม่ใช่มื้ออาหาร — อาหารปกติยังค้นเจอ
    found = []
    page.on("response", lambda r: found.append(r.json()) if "/api/recipes/search" in r.url and r.status == 200 else None)
    page.type("#am-search", "ชาไทย", delay=40); page.wait_for_timeout(1500)
    ids = [x["id"].lower() for x in (found[-1] if found else [])]
    check("add-meal search 'ชาไทย' → no non-meal menu", found and not set(ids) & HIDDEN, ids)
    page.screenshot(path=os.path.join(SHOTS, "add_meal_search_1440.png"))
    page.fill("#am-search", ""); page.type("#am-search", "กะเพรา", delay=40); page.wait_for_selector(".am-item", timeout=8000)
    check("add-meal search 'กะเพรา' → food menus still found", page.locator(".am-item").count() > 0)
    page.keyboard.press("Escape")

    # หน้ารายละเอียดของเมนูที่ซ่อน (เปิดจากประวัติ/ลิงก์เดิม)
    hid = sql("select menu_id from recipe where menu_name like '%ขนมชั้น%' limit 1")
    page.goto(f"{BASE}/menu/{hid}", wait_until="domcontentloaded"); page.wait_for_selector(".ing-box", timeout=20000)
    check("hidden menu detail page opens", hid.lower() in NON_MEAL and "ขนมชั้น" in page.inner_text("body"), hid)
    ctx.close()
    b.close()

print("\n".join(results))
print(f"\n{sum(r.startswith('PASS') for r in results)}/{len(results)} passed")
