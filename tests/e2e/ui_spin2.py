"""Playwright round 2: spin animation, result view, like → detail, guest like flow, detail page."""
import e2e_config
import quota_reset; quota_reset.reset()  # แยกโควตา guest/IP ของแต่ละชุดเทสต์
import json, os, random, subprocess, time
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401 — รูป aroifin ช้า

BASE = e2e_config.BASE
API = e2e_config.API
S = e2e_config.OUT
SHOTS = os.path.join(S, "shots_spin2"); os.makedirs(SHOTS, exist_ok=True)
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชี/ข้อมูลของรอบนี้ตอนจบ แม้ล้มกลางทาง
PW = e2e_config.PW
FULL = "fdf695c2-90ba-432f-a5fb-d8c06c20c096"
SPARSE = "eb452e02-d25b-4fa7-b5e4-484488109854"  # 5 สูตรพิซซ่า — เมนูเดียวที่ไม่มีวัตถุดิบ/วิธีทำ (หลังแก้ข้อมูล 2026-10-03)
MIXED = "03ba4f02-dc92-48db-961a-c4b264a46cd0"
results = []
# frontend/src/environments/environment.ts: loadExternalMenuImages=false → รูปเมนูจาก aroifin.com ไม่โหลด (ภาพสำรองของ app-menu-image)
EXTERNAL_IMAGES = "loadExternalMenuImages: true" in open(os.path.join(e2e_config.ROOT, "frontend", "src", "environments", "environment.ts"), encoding="utf-8").read()


def menu_image_ok(loc, url, alt):
    """app-menu-image: รูปของเรา (Cloudinary) หรือเปิดรูปภายนอก → <img src=url>;
    ไม่มีรูป (null) / รูป aroifin ตอนปิดสวิตช์ → ภาพสำรอง role=img ที่ aria-label มีชื่อเมนู และไม่มี <img>"""
    if url and (EXTERNAL_IMAGES or not stub_images.AROIFIN.match(url)):
        return loc.locator("img").count() == 1 and loc.locator("img").get_attribute("src") == url
    fb = loc.locator(".fallback[role=img]")
    return fb.count() == 1 and loc.locator("img").count() == 0 and alt in (fb.get_attribute("aria-label") or "")



def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


def sql(q):
    out = subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec",
                          "-tA", "-v", "ON_ERROR_STOP=1"], input=q, capture_output=True, text=True, encoding="utf-8")
    if out.returncode:
        raise RuntimeError(out.stderr)
    return out.stdout.strip()


def make_user(u, prefs):
    tok = requests.post(f"{API}/api/auth/register", json={"username": u, "email": f"{u.lower()}@example.com",
                                                         "password": PW, "confirmPassword": PW}).json()["accessToken"]
    requests.put(f"{API}/api/users/me/food-preferences", headers={"Authorization": f"Bearer {tok}"},
                 json={"preferences": prefs})


def login(page, u):
    from login_helper import fill_login
    page.goto(f"{BASE}/login", wait_until="domcontentloaded"); fill_login(page, u, PW)
    page.wait_for_function("location.pathname === '/home'")


def both(page, name, full=True):
    w = page.viewport_size
    page.set_viewport_size({"width": 1440, "height": 900}); page.wait_for_timeout(300)
    page.screenshot(path=os.path.join(SHOTS, f"{name}_1440.png"), full_page=full)
    page.set_viewport_size({"width": 390, "height": 844}); page.wait_for_timeout(300)
    page.screenshot(path=os.path.join(SHOTS, f"{name}_390.png"), full_page=full)
    check(f"{name}: no horizontal scroll at 390", page.evaluate("document.documentElement.scrollWidth") <= 390)
    page.set_viewport_size(w); page.wait_for_timeout(150)


def spin_and_watch(page, button):
    """คลิกปุ่มสุ่ม เก็บ src ของ roll-img ระหว่างหมุน แล้วรอผล — คืน (response json, จำนวนรูปที่เห็นระหว่างหมุน, ms)"""
    srcs = set()
    t0 = time.time()
    with page.expect_response("**/api/recommend/random/spin") as resp_info:
        page.click(button)
    while page.locator(".roll-img").count() or time.time() - t0 < 0.3:
        if page.locator(".roll-img").count():
            try:
                srcs.add(page.get_attribute(".roll-img", "src", timeout=200))
            except Exception:
                pass
        page.wait_for_timeout(40)
        if time.time() - t0 > 8:
            break
    return resp_info.value.json() if resp_info.value.ok else resp_info.value, len(srcs), (time.time() - t0) * 1000


U = f"Ui2{R}"; make_user(U, ["noodle", "stir_fry"])
G = f"Gst{R}"; make_user(G, ["clean"])

with sync_playwright() as p:
    b = p.chromium.launch()
    ctx = stub_images.fake_cdn_banner(b.new_context(viewport={"width": 1440, "height": 900}))   # V18: ยังไม่มีรูปของเรา → เติมรูปแบนเนอร์ปลอม
    page = ctx.new_page()

    # ================= login: spin animation =================
    login(page, U)
    page.goto(f"{BASE}/recommend/random", wait_until="domcontentloaded"); page.wait_for_selector(".spin-btn:not([disabled])")
    page.wait_for_selector(".dish-img.active")
    page.wait_for_function("document.querySelectorAll('.dish .dish-img').length >= 5", timeout=15000)
    res, seen, ms = spin_and_watch(page, ".spin-btn")
    page.wait_for_selector(".result-title")
    check("กดเลย → images roll fast (many frames) for ≥1.5s", seen >= 6 and ms >= 1500, f"{seen} frames, {ms:.0f}ms")
    check("stops on the real recipe image (or fallback when external images are off) + name from response",
          menu_image_ok(page.locator(".result-img"), res["recipe"]["imageUrl"], res["recipe"]["title"])
          and page.inner_text(".result-title") == res["recipe"]["name"])
    page.wait_for_selector(".bubble")
    check("speech bubble 'เมนูแนะนำสำหรับคุณ' shown", "เมนูแนะนำ" in page.inner_text(".bubble"))
    check("aria-live announcement", page.inner_text(".sr-only[aria-live]") == f"เมนูแนะนำสำหรับคุณ: {res['recipe']['name']}")
    check("N updated from response (4)", "คุณมีโอกาสอีก 4 ครั้ง" in page.inner_text(".result-card .quota"))
    both(page, "01_result")

    page.reload(); page.wait_for_selector(".result-title")
    check("reload → same recipe, no animation, N unchanged", page.inner_text(".result-title") == res["recipe"]["name"]
          and page.locator(".roll-img").count() == 0 and "อีก 4 ครั้ง" in page.inner_text(".result-card .quota"))

    # rapid clicks on สุ่มใหม่ → 1 request
    reqs = []
    page.on("request", lambda r: reqs.append(1) if r.url.endswith("/random/spin") else None)
    res2, _, _ = spin_and_watch(page, ".respin-btn")
    for _ in range(4):
        page.click(".respin-btn", force=True, timeout=500, no_wait_after=True) if False else None
    page.wait_for_selector(".result-title")
    check("สุ่มใหม่ → new recipe", page.inner_text(".result-title") == res2["recipe"]["name"]
          and res2["recipe"]["id"] != res["recipe"]["id"])
    held = []
    page.route("**/api/recommend/random/spin", lambda r: held.append(r))
    reqs.clear()
    page.click(".respin-btn")
    while not held: page.wait_for_timeout(30)
    for _ in range(5):
        page.click(".respin-btn", force=True); page.click(".like-btn", force=True)
    page.wait_for_timeout(200)
    check("rapid clicks while waiting → 1 spin request, buttons disabled", len(reqs) == 1
          and page.locator(".respin-btn").is_disabled() and page.locator(".like-btn").is_disabled())
    held[0].continue_(); page.unroute("**/api/recommend/random/spin")
    page.wait_for_selector(".like-btn:not([disabled])", timeout=10000)
    current = page.inner_text(".result-title")
    recipe_id = sql(f"select recipe_id from random_spin_history where user_id=(select id from users where username='{U}') order by created_at desc limit 1")

    # like error → stay
    page.route("**/api/recipes/*/like", lambda r: r.fulfill(status=500, body="{}", content_type="application/json"))
    page.click(".like-btn"); page.wait_for_selector(".result-card .quota-error")
    check("like error → stays on page with message", page.url.endswith("/recommend/random")
          and "ไม่สำเร็จ" in page.inner_text(".result-card .quota-error"))
    page.unroute("**/api/recipes/*/like")

    # like ok → detail + toast
    held = []
    page.route("**/api/recipes/*/like", lambda r: held.append(r))
    page.click(".like-btn")
    while not held: page.wait_for_timeout(30)
    page.wait_for_timeout(100)
    check("like pending → 'กำลังบันทึก...' + disabled", "กำลังบันทึก" in page.inner_text(".like-btn")
          and page.locator(".like-btn").is_disabled())
    held[0].continue_(); page.unroute("**/api/recipes/*/like")
    page.wait_for_function(f"location.pathname === '/menu/{recipe_id}'", timeout=8000)
    page.wait_for_selector(".toast")
    check("like → detail page of that recipe + toast", page.inner_text(".toast").strip() == "บันทึกเมนูที่ชอบแล้ว")
    check("navbar 'แนะนำ' highlighted on detail", "active-section" in page.get_attribute("a.nav-link:has-text('แนะนำ')", "class"))
    page.wait_for_timeout(3300)
    check("toast disappears after ~3s", page.locator(".toast").count() == 0)
    page.go_back(); page.wait_for_selector(".result-title")
    check("Back → same recipe with 'ถูกใจแล้ว · ดูรายละเอียด'", page.inner_text(".result-title") == current
          and "ถูกใจแล้ว · ดูรายละเอียด" in page.inner_text(".like-btn"))
    both(page, "02_result_liked")
    page.click(".like-btn"); page.wait_for_function(f"location.pathname === '/menu/{recipe_id}'")
    page.wait_for_timeout(300)
    check("liked button → detail without toast", page.locator(".toast").count() == 0)
    page.go_back(); page.wait_for_selector(".result-title")

    # exhaust then 429
    while "อีก 0 ครั้ง" not in page.inner_text(".result-card .quota"):
        spin_and_watch(page, ".respin-btn"); page.wait_for_selector(".like-btn:not([disabled])", timeout=10000)
    name_before = page.inner_text(".result-title")
    _, seen, _ = spin_and_watch(page, ".respin-btn")
    page.wait_for_selector(".result-card .quota-out")
    check("N=0 → สุ่มใหม่ still clickable, 429 → message, no roll, same menu",
          seen == 0 and page.inner_text(".result-title") == name_before
          and "วันนี้ใช้โควตาสุ่มครบแล้ว กลับมาใหม่พรุ่งนี้นะ" in page.inner_text(".result-card .quota"))
    both(page, "03_result_out")
    b.close()

    # ================= reduced motion =================
    b = p.chromium.launch()
    rm = b.new_context(viewport={"width": 1440, "height": 900}, reduced_motion="reduce").new_page()
    V = f"Rm{R}"; make_user(V, ["clean"])
    login(rm, V); rm.goto(f"{BASE}/recommend/random", wait_until="domcontentloaded"); rm.wait_for_selector(".spin-btn:not([disabled])")
    _, seen, _ = spin_and_watch(rm, ".spin-btn")
    rm.wait_for_selector(".result-title")
    check("reduced motion → no rolling, result shown", seen == 0)
    b.close()

    # ================= guest =================
    sql("delete from random_spin_usage where subject_type in ('IP','GUEST') and updated_at > now() - interval '2 hours'")
    b = p.chromium.launch()
    gp = b.new_context(viewport={"width": 1440, "height": 900}).new_page()
    gp.goto(f"{BASE}/home", wait_until="domcontentloaded"); gp.click("text=เริ่มสุ่มเมนู"); gp.click(".fpd-card[data-key='noodle']"); gp.click(".fpd-submit"); gp.click(".fpa-actions .fpd-submit")
    gp.wait_for_selector(".spin-btn:not([disabled])")
    gres, _, _ = spin_and_watch(gp, ".spin-btn"); gp.wait_for_selector(".result-title")
    check("guest spin → result", gp.inner_text(".result-title") == gres["recipe"]["name"])
    gp.reload(); gp.wait_for_selector(".fpd-dialog")      # guest prefs in memory only → pop-up again
    gp.click(".fpd-card[data-key='noodle']"); gp.click(".fpd-submit"); gp.click(".fpa-actions .fpd-submit"); gp.wait_for_selector(".result-title")
    check("guest reload → same result, N unchanged (0)", gp.inner_text(".result-title") == gres["recipe"]["name"]
          and "อีก 0 ครั้ง" in gp.inner_text(".result-card .quota"))
    gp.click(".like-btn"); gp.wait_for_selector(".mini-dialog")
    check("guest like → small login prompt", gp.inner_text(".mini-title") == "เข้าสู่ระบบเพื่อบันทึกเมนูที่ชอบ")
    both(gp, "04_guest_like_prompt", full=False)
    gp.click(".mini-secondary"); gp.wait_for_timeout(200)
    check("'ไว้ทีหลัง' closes prompt", gp.locator(".mini-dialog").count() == 0)
    gp.click(".like-btn"); gp.click(".mini-primary")
    gp.wait_for_function("location.pathname === '/login'")
    check("login URL carries like=<recipeId>", gres["recipe"]["id"] in gp.url, gp.url)
    from login_helper import fill_login; fill_login(gp, G, PW)   # รอฟอร์มพร้อมก่อนเติม (เดิมเติมเร็วเกิน → ช่องว่าง)
    try:
        gp.wait_for_function(f"location.pathname === '/menu/{gres['recipe']['id']}'", timeout=10000)
    except Exception:
        gp.screenshot(path=os.path.join(S, "dbg_spin2_timeout.png"), full_page=True)
        print("DEBUG timeout url:", gp.url, "| body:", gp.inner_text("body")[:300].replace("\n", " | "))
        raise
    gp.wait_for_selector(".toast")
    row = sql(f"select coalesce(source,'-') || '|' || coalesce(spin_history_id::text,'-') from user_recipe_likes l join users u on u.id=l.user_id where u.username='{G}' and l.recipe_id='{gres['recipe']['id']}'")
    q = sql(f"select coalesce(sum(count),0) from random_spin_usage where subject_type='USER' and subject_key=(select id::text from users where username='{G}')")
    check("guest → login → auto-liked (RANDOM, spin null) → detail + toast, no quota used", row == "RANDOM|-" and q == "0", (row, q))
    gp.go_back(); gp.wait_for_timeout(800)
    check("Back from detail → random page without ?like (no double like)", "like=" not in gp.url, gp.url)
    b.close()

    # ================= detail page =================
    b = p.chromium.launch()
    d = b.new_context(viewport={"width": 1440, "height": 900}).new_page()
    d.goto(f"{BASE}/menu/{FULL}", wait_until="domcontentloaded"); d.wait_for_selector(".name")
    # ส่วนประกอบ: กดวัตถุดิบ = เปิดกล่องเปรียบเทียบสินค้า (ไม่เปิดลิงก์ทันที) → ปุ่ม "สนใจซื้อ" เปิดแท็บใหม่
    hero_url = requests.get(f"{API}/api/recipes/{FULL}").json()
    check("full: hero image (or fallback), chips, name, description",
          menu_image_ok(d.locator(".hero-img app-menu-image"), hero_url["imageUrl"], hero_url.get("displayName") or hero_url["menuName"])
          and d.locator(".desc").count() == 1)
    shop_btns = d.locator("button.ing, button.ing-chip")
    tabs = []
    d.context.on("page", lambda pg: tabs.append(pg))
    shop_btns.first.click(); d.wait_for_selector("app-ingredient-shop .shop")
    buys = d.locator("app-ingredient-shop a.buy")
    check("full: ingredient click opens compare box (no new tab); buy links open new tab safely",
          shop_btns.count() >= 6 and not tabs and d.locator("a.ing-link, a.ing-chip-link").count() == 0 and buys.count() >= 1
          and all(buys.nth(i).get_attribute("target") == "_blank" and buys.nth(i).get_attribute("rel") == "noopener noreferrer"
                  and buys.nth(i).get_attribute("href").startswith("https://") for i in range(buys.count()))
          and "เปิดในแท็บใหม่" in buys.first.get_attribute("aria-label"))
    d.keyboard.press("Escape")
    check("no nutrition row (no data) and no toast when opened directly", d.locator(".nutrition").count() == 0
          and d.locator(".toast").count() == 0)
    check("steps: number + text only (no invented headings)", d.locator(".step").count() > 0 and d.locator(".step-heading").count() == 0)
    d.wait_for_timeout(2500)
    broken = d.evaluate("[...document.querySelectorAll('.ing-img')].filter(i => i.complete && i.naturalWidth === 0).length")
    check("no broken/empty ingredient image circles left on page", broken == 0, broken)
    both(d, "05_detail_full")
    d.goto(f"{BASE}/menu/{MIXED}", wait_until="domcontentloaded"); d.wait_for_selector(".ing-box")
    plain = d.locator(".ing-chips span.ing-chip")
    check("ingredient without link → plain text chip (not a link), no empty circle",
          plain.count() >= 2 and plain.first.locator("img").count() == 0)
    tops = d.eval_on_selector_all(".ingredients li", "els => { const r = {}; els.forEach(e => { const t = Math.round(e.getBoundingClientRect().top); (r[t] = r[t] || new Set()).add(Math.round(e.querySelector('img').getBoundingClientRect().top)); }); return Object.values(r).map(s => s.size); }")
    check("ingredient cards top-aligned per row", tops and all(n == 1 for n in tops), tops)
    both(d, "06_detail_mixed")
    d.goto(f"{BASE}/menu/{SPARSE}", wait_until="domcontentloaded"); d.wait_for_selector(".name")
    check("sparse: no 'ส่วนประกอบ' / 'วิธีทำ' sections", d.locator("#ing-title").count() == 0 and d.locator("#step-title").count() == 0)
    both(d, "07_detail_sparse")
    # unsafe link injection → rendered as plain text
    d.route("https://example.com/**", lambda r: r.fulfill(status=404, body="x"))
    d.route(f"**/api/recipes/{FULL}", lambda r: r.fulfill(status=200, content_type="application/json", body=json.dumps({
        "id": FULL, "menuName": "x", "displayName": "ทดสอบ", "description": None, "imageUrl": None, "calories": None,
        "highlights": [], "nutrition": None, "steps": [],
        "ingredients": [{"ingredientId": "1", "name": "อันตราย", "quantityText": None, "imageUrl": None, "linkUrl": "javascript:alert(1)"},
                        {"ingredientId": "2", "name": "ปกติ", "quantityText": "1 ถ้วย", "imageUrl": None, "linkUrl": "https://example.com/a",
                         "products": [{"store": "BIGC", "name": "x", "size": None, "unit": None, "price": 1, "imageUrl": "https://example.com/i.png",
                                       "url": "javascript:alert(1)", "collectedAt": None},
                                      {"store": "LOTUS", "name": "y", "size": None, "unit": None, "price": 2, "imageUrl": "https://example.com/j.png",
                                       "url": "https://example.com/a", "collectedAt": None}]}]})))
    d.goto(f"{BASE}/menu/{FULL}", wait_until="domcontentloaded"); d.wait_for_selector(".ing-box")
    d.wait_for_timeout(800)
    d.locator("button.ing, button.ing-chip").first.click(); d.wait_for_selector("app-ingredient-shop .shop")
    check("javascript: link → no buy button; https → buy button; no-product ingredient = plain text",
          d.locator("app-ingredient-shop a.buy").count() == 1 and d.locator("app-ingredient-shop .offer").count() == 2
          and d.locator(".ing-chips span.ing-chip").count() == 1
          and d.locator("a[href^='javascript']").count() == 0 and d.locator(".hero").count() == 1
          and d.locator(".hero-img app-menu-image .fallback").count() == 1   # ไม่มีรูปของเรา → ภาพสำรอง (V18)
          and d.locator(".hero-chips").count() == 0 and d.locator(".desc").count() == 0)
    d.unroute(f"**/api/recipes/{FULL}")
    d.goto(f"{BASE}/menu/00000000-0000-0000-0000-000000000000", wait_until="domcontentloaded"); d.wait_for_selector(".not-found")
    check("unknown id → 'ไม่พบเมนูนี้' + back home", d.inner_text(".not-found h1") == "ไม่พบเมนูนี้"
          and d.get_attribute(".home-btn", "href") == "/home")
    d.goto(f"{BASE}/home", wait_until="domcontentloaded"); d.wait_for_selector(".menu-card, .menu-grid > *", timeout=10000)
    d.locator(".menu-grid > *").first.click()
    d.wait_for_function("location.pathname.startsWith('/menu/')", timeout=5000)
    d.wait_for_selector(".name")
    check("home menu card → detail page works", d.locator(".name").count() == 1, d.url)
    b.close()

print("\n".join(results)); print(f"\n{sum(r.startswith('PASS') for r in results)}/{len(results)} passed")
