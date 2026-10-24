"""Playwright: แนะนำเมนูด้วย AI (/recommend/ai) — 4300 → 8082, LLM = mock_ollama 11501. ไม่พิมพ์รหัสผ่าน/token."""
import e2e_config
import quota_reset; quota_reset.reset_ai_chat()  # โควตาแชต guest/IP ของวันนี้ (เพดาน IP 30/วัน)
import os, random, subprocess, time
from datetime import datetime, timedelta, timezone
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401

BASE = e2e_config.BASE
API = e2e_config.API
MOCK = e2e_config.MOCK
S = e2e_config.OUT
SHOTS = os.path.join(S, "shots_ai_chat"); os.makedirs(SHOTS, exist_ok=True)
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชี/ข้อมูลของรอบนี้ตอนจบ แม้ล้มกลางทาง
import settings_guard; settings_guard.use_defaults(R)   # คาดค่าตั้งเริ่มต้น — คืนค่าเดิมตอนจบ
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


def login(page, u):
    from login_helper import fill_login
    fill_login(page, u, PW)   # รอฟอร์มพร้อมและตรวจค่าก่อนกด (กันกดตอนช่องว่าง)


def no_hscroll(page, w):
    return page.evaluate("document.documentElement.scrollWidth") <= w


def last_ids(page):
    return page.eval_on_selector_all(".row.bot >> nth=-1 >> .menu-name", "els => els.map(e => e.getAttribute('href').split('/').pop())")


def ask(page, text, wait=True):
    n = page.locator(".row.bot:not([aria-busy])").count()
    page.fill("#ai-input", text); page.press("#ai-input", "Enter")
    if wait:
        page.wait_for_function(f"document.querySelectorAll('.row.bot:not([aria-busy])').length > {n}", timeout=20000)


def clear_saved_chat(page):
    page.evaluate("Object.keys(sessionStorage).filter(k => k.startsWith('kinrai_ai_chat:')).forEach(k => sessionStorage.removeItem(k))")


def shot(page, name):
    page.screenshot(path=os.path.join(SHOTS, name), full_page=True)


U = f"AiU{R}"
uid = register(U)
requests.get(f"{MOCK}/__mode?delay=0.3&fail=0")

with sync_playwright() as p:
    b = p.chromium.launch()

    # ================= guest: ทางเข้า + สถานะเริ่มต้น =================
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    page.goto(f"{BASE}/home", wait_until="domcontentloaded"); page.wait_for_selector("text=เริ่มการแนะนำ")
    page.click("button:has-text('เริ่มการแนะนำ')"); page.wait_for_url("**/recommend/ai")
    check("home 'เริ่มการแนะนำ' → /recommend/ai", page.url.endswith("/recommend/ai"))
    page.wait_for_selector("#ai-title")
    check("navbar 'แนะนำ' active + breadcrumb", page.locator(".nav-link.active").all_inner_texts() == ["แนะนำ"]
          and "แนะนำ / โหมดการสอบถามและคำแนะนำ AI" in " ".join(page.inner_text(".breadcrumb").split()))
    check("intro: title, subtitle, 4 chips", page.inner_text("#ai-title") == "มื้อนี้ได้เมนูอะไรกินคะ??"
          and "ถ้าไม่บอกจำนวน เดี๋ยวเลือกให้ 1 เมนูครับ" in page.inner_text(".intro")
          and page.locator(".chip").all_inner_texts() == ["เมนูอาหารเย็น", "ของทอด", "อาหารเผ็ด", "ขอ 3 เมนูคลีน"])
    check("placeholder without budget/weekly-plan examples",
          "งบ" not in page.get_attribute("#ai-input", "placeholder") and "สัปดาห์" not in page.get_attribute("#ai-input", "placeholder"))
    check("empty message cannot be sent", page.is_disabled(".send"))
    shot(page, "1_initial_1440.png")
    for path in ["/ask-ai", "/recommend"]:
        page.goto(f"{BASE}{path}", wait_until="domcontentloaded"); page.wait_for_url("**/recommend/ai")
        check(f"{path} redirects to /recommend/ai", page.url.endswith("/recommend/ai"))

    # typed + Shift+Enter
    page.wait_for_selector("#ai-input")
    page.fill("#ai-input", "อยากกินอาหารคลีน")
    page.press("#ai-input", "Shift+Enter"); page.type("#ai-input", "ไม่เผ็ด")
    check("Shift+Enter = new line, not sent", "\n" in page.input_value("#ai-input") and page.locator(".row.user").count() == 0)
    shot(page, "2_typed_1440.png")

    # loading → answer
    requests.get(f"{MOCK}/__mode?delay=2.5")
    page.press("#ai-input", "Enter")
    page.wait_for_selector(".row.bot[aria-busy] .loading")
    check("user bubble + loading dots", page.locator(".row.user .user-bubble").count() == 1 and page.locator(".loading span").count() == 7)
    page.fill("#ai-input", "ส่งซ้ำ"); page.press("#ai-input", "Enter")
    check("cannot send while waiting", page.locator(".row.user").count() == 1 and page.is_disabled(".send"))
    shot(page, "3_loading_1440.png")
    page.wait_for_selector(".row.bot:not([aria-busy]) .menu", timeout=20000)
    requests.get(f"{MOCK}/__mode?delay=0.3")
    check("answer: 1 menu card with 'ขอเมนูอื่น' + 'ถูกใจเมนูนี้'", page.locator(".menu").count() == 1
          and page.locator(".menu .btn-outline").inner_text().strip() == "ขอเมนูอื่น"
          and "ถูกใจเมนูนี้" in page.locator(".menu .btn-like").inner_text())
    check("menu name/image link to /menu/:id in the same tab", page.get_attribute(".menu-name", "target") is None
          and page.get_attribute(".menu-name", "href").startswith("/menu/") and page.get_attribute(".menu-img", "target") is None)
    check("AI reply announced via aria-live", len(page.inner_text("[aria-live=polite].sr-only")) > 0)
    shot(page, "4_answer_1440.png")
    page.fill("#ai-input", ""); page.click(".menu .btn-like"); page.wait_for_selector(".mini-dialog")
    check("guest like → login pop-up", "เข้าสู่ระบบเพื่อบันทึกเมนูที่ชอบ" in page.inner_text(".mini-dialog"))
    page.keyboard.press("Escape")
    page.set_viewport_size({"width": 390, "height": 844}); page.wait_for_timeout(300)
    check("390 answer: no horizontal scroll", no_hscroll(page, 390))
    shot(page, "4_answer_390.png")
    check("guest: chat not stored anywhere", page.evaluate("Object.keys(sessionStorage).filter(k => k.startsWith('kinrai_ai_chat:'))") == []
          and not any(k.startswith("kinrai_ai_chat") for k in page.evaluate("Object.keys(localStorage)")))
    page.reload(); page.wait_for_selector("#ai-title")
    check("guest: refresh → chat empty", page.locator(".row").count() == 0)
    ctx.close()

    # ================= 390: สถานะเริ่มต้น / พิมพ์ / โหลด =================
    ctx = b.new_context(viewport={"width": 390, "height": 844}); page = ctx.new_page()
    page.goto(f"{BASE}/recommend/ai", wait_until="domcontentloaded"); page.wait_for_selector("#ai-title")
    check("390 initial: no horizontal scroll", no_hscroll(page, 390))
    shot(page, "1_initial_390.png")
    page.fill("#ai-input", "อยากกินอาหารคลีน ไม่เผ็ด"); shot(page, "2_typed_390.png")
    requests.get(f"{MOCK}/__mode?delay=2.5")
    page.press("#ai-input", "Enter"); page.wait_for_selector(".loading"); shot(page, "3_loading_390.png")
    page.wait_for_selector(".row.bot:not([aria-busy]) .menu", timeout=20000)
    requests.get(f"{MOCK}/__mode?delay=0.3")

    # ขอ "เมนูแกง" → ได้เมนูแกง (เดิมได้ต้มเล้ง / ต้มกระดูกหมู — "แกง" เป็นความชอบเดียวกับ "ต้ม" และต้มบางเมนูติด tag เมนูแกง)
    ask(page, "ขอเมนูแกง แซ่บๆ เผ็ดสุดๆ")
    curry = page.eval_on_selector_all(".row.bot >> nth=-1 >> .menu-name", "els => els.map(e => e.textContent.trim())")
    check("'ขอเมนูแกง แซ่บๆ เผ็ดสุดๆ' → curry menus only (no ต้ม)", len(curry) >= 1
          and all(any(w in n.replace("พริกแกง", "") for w in ("แกง", "พะแนง", "มัสมั่น", "ฉู่ฉี่")) and not n.startswith("ต้ม") for n in curry), curry)
    ask(page, "ขอ 3 เมนูมื้อเย็น")   # แชตยาวกว่าจอ
    page.wait_for_timeout(500)
    # ส่งแล้วเลื่อนไปข้อความล่าสุด + ช่องพิมพ์ติดขอบล่างของจอเสมอ + ข้อความสุดท้ายไม่ถูกบัง
    box = lambda: page.evaluate("""() => { const c = document.querySelector('.composer').getBoundingClientRect(),
        last = [...document.querySelectorAll('.thread .row')].pop().getBoundingClientRect();
        return {top: Math.round(c.top), bottom: Math.round(c.bottom), vh: innerHeight, lastBottom: Math.round(last.bottom),
                scrollable: document.documentElement.scrollHeight > innerHeight + 50, atEnd: Math.round(innerHeight + scrollY) >= document.documentElement.scrollHeight - 2}; }""")
    end = box()
    check("390 after send: scrolled to the newest reply, composer on screen, last message above composer",
          end["scrollable"] and end["atEnd"] and end["bottom"] <= end["vh"] and end["lastBottom"] <= end["top"] + 1, end)
    shot(page, "4b_long_chat_390.png")
    page.evaluate("window.scrollTo(0, 0)"); page.wait_for_timeout(250)
    top = box()
    check("390 long chat scrolled to top: composer still stuck to the bottom of the screen",
          top["top"] >= 0 and top["bottom"] <= top["vh"] and top["vh"] - top["bottom"] <= 40, top)
    page.screenshot(path=os.path.join(SHOTS, "4c_long_chat_top_390.png"))
    page.evaluate("window.scrollTo(0, document.documentElement.scrollHeight)")
    ctx.close()

    # ================= login: หลายเมนู / ไม่ซ้ำ / ถามต่อ / ถูกใจ =================
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    page.goto(f"{BASE}/login?returnUrl=%2Frecommend%2Fai", wait_until="domcontentloaded"); login(page, U)
    page.wait_for_function("location.pathname === '/recommend/ai'", timeout=8000); page.wait_for_selector(".chip")
    n0 = page.locator(".row.bot:not([aria-busy])").count()
    page.click(".chip:has-text('ขอ 3 เมนูคลีน')")
    page.wait_for_function(f"document.querySelectorAll('.row.bot:not([aria-busy])').length > {n0}", timeout=20000)
    tops = page.eval_on_selector_all(".row.bot >> nth=-1 >> .menu", "els => els.map(e => Math.round(e.getBoundingClientRect().top))")
    check("chip 'ขอ 3 เมนูคลีน' → 3 cards in one grid row + one 'ขอเมนูอื่น'", len(tops) == 3 and len(set(tops)) == 1
          and page.locator(".row.bot >> nth=-1 >> .more-all").count() == 1 and page.locator(".row.bot >> nth=-1 >> .menu .btn-outline").count() == 0)
    first3 = last_ids(page)
    check("no duplicate in one answer", len(set(first3)) == 3)
    shot(page, "5_multi_1440.png")
    # ถูกใจ 2 เมนูในข้อความเดียว
    page.click(".row.bot >> nth=-1 >> .menu >> nth=0 >> .btn-like")
    page.wait_for_selector(".row.bot >> nth=-1 >> .menu >> nth=0 >> .btn-liked")
    page.click(".row.bot >> nth=-1 >> .menu >> nth=1 >> .btn-like")
    page.wait_for_selector(".row.bot >> nth=-1 >> .menu >> nth=1 >> .btn-liked")
    liked_src = sql(f"select string_agg(source, ',') from user_recipe_likes where user_id='{uid}'")
    check("like 2 menus in one answer → 'ถูกใจแล้ว · ดูรายละเอียด', source AI, stays on page",
          page.url.endswith("/recommend/ai") and page.inner_text(".row.bot >> nth=-1 >> .menu >> nth=0 >> .btn-liked").strip() == "ถูกใจแล้ว · ดูรายละเอียด"
          and liked_src == "AI,AI", liked_src)
    # ---- ดูรายละเอียดในแท็บเดิม (login ไม่ติ๊ก "จำฉัน" = session ใน sessionStorage แยกตามแท็บ) → ย้อนกลับ แชตครบ ----
    check("login without 'จำฉัน' → session in sessionStorage only",
          page.evaluate("!!sessionStorage.getItem('kinrai_jwt_token') && !localStorage.getItem('kinrai_jwt_token')"))
    check("menu links in chat open in the same tab (no target=_blank)",
          page.locator(".row.bot a[target]").count() == 0
          and page.get_attribute(".row.bot >> nth=-1 >> .menu >> nth=0 >> .btn-liked", "href").startswith("/menu/"))
    texts_before = page.locator(".row").all_inner_texts()
    page.set_viewport_size({"width": 1440, "height": 360})   # จอเตี้ย → หน้าเลื่อนได้จริง
    page.wait_for_timeout(200)
    # ปุ่มที่จะกดอยู่กลางจอ — ช่องพิมพ์ติดขอบล่าง ถ้าปุ่มอยู่ใต้ช่องพิมพ์ Playwright จะเลื่อนหน้าเองก่อนกด (ตำแหน่งที่บันทึกจะเปลี่ยน)
    page.evaluate("""window.__noReload = 1; document.querySelectorAll('.row.bot')[document.querySelectorAll('.row.bot').length - 1]
        .querySelector('.menu .btn-liked').scrollIntoView({block: 'center'})""")
    page.wait_for_timeout(250)
    y_before = page.evaluate("window.scrollY")
    tabs_before = len(ctx.pages)
    liked_id = first3[0]
    page.click(".row.bot >> nth=-1 >> .menu >> nth=0 >> .btn-liked")
    page.wait_for_url(f"**/menu/{liked_id}", timeout=8000); page.wait_for_selector(".name")
    check("'ถูกใจแล้ว · ดูรายละเอียด' → /menu/:id in the same tab", len(ctx.pages) == tabs_before)
    nav = page.inner_text("app-navbar")
    check("detail page: still logged in", page.locator(".profile-btn").count() == 1 and page.locator(".login-btn").count() == 0, nav[:60])
    page.evaluate("window.scrollTo(0, 0)"); page.wait_for_timeout(150)   # ตำแหน่งที่ได้ตอนกลับต้องมาจากการคืนค่า ไม่ใช่ค้างจากหน้านี้
    page.go_back(); page.wait_for_url("**/recommend/ai", timeout=8000)
    page.wait_for_function(f"document.querySelectorAll('.row').length === {len(texts_before)}", timeout=8000)
    page.wait_for_timeout(300)
    check("back → whole chat restored (same messages, no reload)", page.locator(".row").all_inner_texts() == texts_before
          and page.evaluate("window.__noReload === 1"))
    check("back → liked buttons still 'ถูกใจแล้ว · ดูรายละเอียด'",
          [t.strip() for t in page.locator(".row.bot >> nth=-1 >> .btn-liked").all_inner_texts()] == ["ถูกใจแล้ว · ดูรายละเอียด"] * 2)
    y_after = page.evaluate("window.scrollY")
    check("back → scroll position restored (mid-page, not top/bottom)", y_before > 80 and abs(y_after - y_before) <= 40,
          (y_before, y_after, page.evaluate("document.documentElement.scrollHeight - innerHeight")))
    page.set_viewport_size({"width": 1440, "height": 900})
    page.click(".row.bot >> nth=-1 >> .menu-name"); page.wait_for_url("**/menu/**"); page.go_back(); page.wait_for_url("**/recommend/ai")
    page.wait_for_function(f"document.querySelectorAll('.row').length === {len(texts_before)}", timeout=8000)
    page.click(".row.bot >> nth=-1 >> .more-all")
    page.wait_for_function(f"document.querySelectorAll('.row.bot:not([aria-busy])').length > {n0 + 1}", timeout=20000)
    more3 = last_ids(page)
    check("'ขอเมนูอื่น' after coming back (conditionsToken kept) → new set of 3, different menus",
          len(more3) == 3 and not set(more3) & set(first3))

    # ถามคำเดิม 3 ครั้ง → ไม่ซ้ำ, รีเฟรชแล้วยังไม่ซ้ำ
    got = []
    for _ in range(3):
        ask(page, "อาหารเผ็ด"); got += last_ids(page)
    texts_before = page.locator(".row").all_inner_texts()
    liked_before = page.locator(".btn-liked").count()
    check("login: chat saved in sessionStorage under user id only (nothing in localStorage)",
          page.evaluate("Object.keys(sessionStorage).filter(k => k.startsWith('kinrai_ai_chat:'))") == [f"kinrai_ai_chat:{uid}"]
          and not any(k.startswith("kinrai_ai_chat") for k in page.evaluate("Object.keys(localStorage)")))
    page.reload(); page.wait_for_selector(".row", timeout=8000); page.wait_for_timeout(300)
    check("login: refresh → chat still there (messages, liked buttons)",
          page.locator(".row").all_inner_texts() == texts_before and page.locator(".btn-liked").count() == liked_before == 2,
          (len(texts_before), liked_before))
    check("login: refresh → 'ขอเมนูอื่น' still usable (token kept)", page.is_enabled(".row.bot >> nth=-1 >> button:has-text('ขอเมนูอื่น')"))
    # token หมดอายุ (แก้ exp ในข้อมูลที่เก็บ) → ปุ่ม "ขอเมนูอื่น" ของข้อความนั้นกดไม่ได้
    page.evaluate(r"""() => {
        const key = Object.keys(sessionStorage).find(k => k.startsWith('kinrai_ai_chat:'));
        const data = JSON.parse(sessionStorage.getItem(key));
        const m = data.messages.filter(x => x.token).pop();
        const [body, sig] = [m.token.slice(0, m.token.lastIndexOf('.')), m.token.slice(m.token.lastIndexOf('.') + 1)];
        const p = JSON.parse(atob(body.replace(/-/g, '+').replace(/_/g, '/')));
        p.exp = Math.floor(Date.now() / 1000) - 60;
        m.token = btoa(JSON.stringify(p)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '') + '.' + sig;
        sessionStorage.setItem(key, JSON.stringify(data));
    }""")
    page.reload(); page.wait_for_selector(".row", timeout=8000); page.wait_for_timeout(300)
    check("expired conditionsToken → that message's 'ขอเมนูอื่น' disabled (with hint)",
          not page.is_enabled(".row.bot >> nth=-1 >> button:has-text('ขอเมนูอื่น')")
          and "หมดอายุ" in (page.get_attribute(".row.bot >> nth=-1 >> button:has-text('ขอเมนูอื่น')", "title") or ""))
    ask(page, "อาหารเผ็ด"); got += last_ids(page)
    check("same question 4 times (incl. after refresh) → all different", len(set(got)) == 4, got)
    check("new answer after expired one → its 'ขอเมนูอื่น' enabled", page.is_enabled(".row.bot >> nth=-1 >> button:has-text('ขอเมนูอื่น')"))

    # ปิดแท็บ เปิดแท็บใหม่ (login แบบ "จำฉัน" → แท็บใหม่ยัง login) → แชตว่าง (sessionStorage แยกตามแท็บ)
    rp = ctx.new_page()
    rp.goto(f"{BASE}/login?returnUrl=%2Frecommend%2Fai", wait_until="domcontentloaded")
    rp.wait_for_selector("#login-username:visible:enabled")
    rp.check("input[name=remember]")
    login(rp, U); rp.wait_for_function("location.pathname === '/recommend/ai'", timeout=8000); rp.wait_for_selector("#ai-title")
    ask(rp, "ของทอด")
    check("remember-me tab: chat saved", len(rp.evaluate("Object.keys(sessionStorage).filter(k => k.startsWith('kinrai_ai_chat:'))")) == 1)
    rp.close()
    np = ctx.new_page()
    np.goto(f"{BASE}/recommend/ai", wait_until="domcontentloaded"); np.wait_for_selector("#ai-title")
    check("close tab, open new tab → logged in but chat empty", np.locator(".profile-btn").count() == 1
          and np.locator(".row").count() == 0 and np.evaluate("Object.keys(sessionStorage).filter(k => k.startsWith('kinrai_ai_chat:'))") == [])
    np.close()

    # ถามต่อ "ไม่เอาหมูนะ"
    ask(page, "ไม่เอาหมูนะ")
    ids = last_ids(page)
    pork = sql(f"""select count(*) from recipe_ingredient ri join ingredient_master m on m.id = ri.ingredient_id
                   join ingredient_food_group g on g.ingredient_id = m.id
                   where ri.menu_id = '{ids[0]}' and m.name like '%หมู%'""") if ids else "?"
    name = page.inner_text(".row.bot >> nth=-1 >> .menu-name") if ids else ""
    check("follow-up 'ไม่เอาหมูนะ' → new menu without pork", len(ids) == 1 and pork == "0" and "หมู" not in name, (pork, name))

    # หน้าตรวจสอบของวิเคราะห์เห็นเมนูที่ถูกใจ
    page.goto(f"{BASE}/analysis/review", wait_until="domcontentloaded"); page.wait_for_selector(".meal-list .meal")
    check("liked AI menus appear in analysis review", page.locator(".meal-list .meal").count() == 2)

    # ================= หลายมื้อ: การ์ดแยกตามมื้อ =================
    clear_saved_chat(page)   # login: แชตที่บันทึกไว้จะกลับมาเมื่อโหลดหน้า — ส่วนนี้ต้องเริ่มแชตใหม่
    page.goto(f"{BASE}/recommend/ai", wait_until="domcontentloaded"); page.wait_for_selector(".chip")
    LAST = ".row.bot >> nth=-1"
    usage = lambda: sql(f"select coalesce(sum(count), 0) from ai_chat_usage where subject_type = 'USER' and subject_key = '{uid}'")
    q0 = usage()
    ask(page, "ขอเมนุ เช้า กลาง วันเย็น ไม่เอาของหวาน")
    labels = page.locator(f"{LAST} >> .meal-label").all_inner_texts()
    check("multi-meal message → sections มื้อเช้า / มื้อกลางวัน / มื้อเย็น in order", labels == ["มื้อเช้า", "มื้อกลางวัน", "มื้อเย็น"], labels)
    per = page.eval_on_selector_all(f"{LAST} >> .meal-group", "gs => gs.map(g => g.querySelectorAll('.menu').length)")
    check("1 card per meal, each with its own 'ขอเมนูอื่น' + 'ถูกใจเมนูนี้' (no shared button)",
          per == [1, 1, 1] and page.locator(f"{LAST} >> .meal-more").count() == 3
          and page.locator(f"{LAST} >> .btn-like").count() == 3 and page.locator(f"{LAST} >> .more-all").count() == 0, per)
    ids0 = last_ids(page)
    # นิยามของหวานแบบขั้น 5.1 (ตรงกับ AiRecommendControllerTest, bf715ca): tag ของหวาน หรือ "ชื่อเมนูสั้น" (displayName)
    # มีคำใน preference-name-words.sweet ยกเว้น preference-name-exceptions — เดิมดู menu_name ทั้งบทความ → ล้มสุ่ม
    # (ต้มจืด "หวานเค็มกำลังดี", ไก่หวาน, ขนมจีนซาวน้ำ ถูกนับเป็นของหวาน)
    def is_sweet(mid):
        tagged = sql(f"""select count(*) from recipe where menu_id='{mid}'
                         and tags ?| array['เมนูของหวาน','ขนมไทย','เมนูเบเกอรี่','ของหวานไทยโบราณ','เมนูเค้ก','รสหวาน']""") != "0"
        short = requests.get(f"{BASE}/api/recipes/{mid}", timeout=10).json().get("displayName") or ""
        for e in ("ขนมจีน", "ขนมจีบ", "ขนมเบื้องญวน", "ขนมผักกาด"):
            short = short.replace(e, " ")
        return tagged or any(w in short for w in ("ของหวาน", "ขนม", "เบเกอรี่", "เค้ก"))
    sweet = str(sum(is_sweet(i) for i in ids0)) if ids0 else "?"
    check("no sweet menus, no duplicates across meals", len(ids0) == 3 and len(set(ids0)) == 3 and sweet == "0", (ids0, sweet))
    check("3 meals in one message = 1 quota", int(usage()) == int(q0) + 1, (q0, usage()))
    gtops = page.eval_on_selector_all(f"{LAST} >> .meal-group", "els => els.map(e => Math.round(e.getBoundingClientRect().top))")
    check("1440: meal sections side by side", len(gtops) == 3 and len(set(gtops)) == 1, gtops)
    shot(page, "6_meals_1440.png")

    # ขอเมนูอื่นเฉพาะมื้อกลางวัน → แทนที่การ์ดมื้อนั้นเท่านั้น
    bots = page.locator(".row.bot").count()
    page.click(f"{LAST} >> .meal-group >> nth=1 >> .meal-more")
    for _ in range(100):
        page.wait_for_timeout(100)
        if last_ids(page) != ids0 and page.locator(f"{LAST} >> .meal-group[aria-busy='true']").count() == 0:
            break
    ids1 = last_ids(page)
    check("'ขอเมนูอื่น' of lunch → only lunch card replaced (not a shown menu), other meals unchanged, no new message, no quota",
          len(ids1) == 3 and ids1[0] == ids0[0] and ids1[2] == ids0[2] and ids1[1] not in ids0
          and page.locator(".row.bot").count() == bots and int(usage()) == int(q0) + 1, (ids0, ids1))

    # ทีละมื้อ: ระหว่างมื้อหนึ่งกำลังโหลด ปุ่มของทุกมื้อกดไม่ได้
    requests.get(f"{MOCK}/__mode?delay=1.5&fail=0")
    page.click(f"{LAST} >> .meal-group >> nth=0 >> .meal-more")
    page.wait_for_selector(f"{LAST} >> .meal-group[aria-busy='true']")
    check("one meal at a time: all 'ขอเมนูอื่น' disabled while a meal is loading",
          page.locator(f"{LAST} >> .meal-more:disabled").count() == 3
          and "กำลังหาเมนู" in page.inner_text(f"{LAST} >> .meal-group >> nth=0 >> .meal-more"))
    page.wait_for_selector(f"{LAST} >> .meal-group[aria-busy='true']", state="detached", timeout=15000)
    requests.get(f"{MOCK}/__mode?delay=0.3&fail=0")
    ids2 = last_ids(page)
    check("breakfast replaced too, still no duplicates across meals", ids2[0] not in ids1 and len(set(ids2)) == 3, ids2)

    # ถูกใจเมนูของมื้อเย็น
    page.click(f"{LAST} >> .meal-group >> nth=2 >> .btn-like")
    page.wait_for_selector(f"{LAST} >> .meal-group >> nth=2 >> .btn-liked")
    src = sql(f"select source from user_recipe_likes where user_id = '{uid}' and recipe_id = '{ids2[2]}'")
    check("like a meal's menu → 'ถูกใจแล้ว', source AI", src == "AI", src)

    # ไม่พบทุกมื้อ (แพ้สระที่มีแทบทุกเมนู) → ข้อความสุภาพ + ไม่พบรายมื้อ ไม่มีการ์ด
    sql(f"""update users set allergies = '["า", "ั", "ิ", "่", "้", "ไ", "เ", "อ"]'::jsonb where id = '{uid}'""")
    ask(page, "ขอเมนูเช้ากับเย็น")
    empties = page.locator(f"{LAST} >> .meal-empty").all_inner_texts()
    reply = page.inner_text(f"{LAST} >> .reply")
    # ไม่พบเพราะอาหารที่แพ้ (ถ้าไม่ตัดจะเจอ) → บอกเหตุผลแทน "ขอโทษนะ…" (2026-10-10)
    check("all meals not found (allergy) → reason reply, 'ไม่พบเมนูสำหรับ…' per meal, no cards",
          empties == ["ไม่พบเมนูสำหรับมื้อเช้าตามเงื่อนไข", "ไม่พบเมนูสำหรับมื้อเย็นตามเงื่อนไข"]
          and page.locator(f"{LAST} >> .menu").count() == 0 and reply.startswith("เมนูที่ตรงกับที่ขอมี")
          and "ซึ่งคุณระบุว่าแพ้" in reply
          and page.locator(f"{LAST} >> .notices li").count() == 0, (empties, reply))   # ไม่ซ้ำกับรายการแจ้งเตือน
    sql(f"""update users set allergies = '{{"keys":["shrimp"],"custom":[]}}'::jsonb where id = '{uid}'""")
    ask(page, "ต้มยำกุ้ง")
    reply = page.inner_text(f"{LAST} >> .reply")
    ncards = page.locator(f"{LAST} >> .menu").count()
    card_ids = page.eval_on_selector_all(f"{LAST} >> .menu a.menu-name", "els => els.map(e => e.getAttribute('href').split('/').pop())")
    bad = sql("select count(*) from recipe_ingredient ri join ingredient_master m on m.id = ri.ingredient_id where ri.menu_id in ('"
              + "','".join(card_ids or ['00000000-0000-0000-0000-000000000000']) + "') and (m.name like '%กุ้ง%' or m.name like '%กะปิ%')")
    check("allergic to shrimp + 'ต้มยำกุ้ง' → reason + safe ต้มยำ alternative cards (no กุ้ง/กะปิ)",
          reply.startswith("เมนูที่ตรงกับที่ขอมีกุ้งซึ่งคุณระบุว่าแพ้ ลอง") and reply.strip().endswith("แทนไหม")
          and ncards >= 1 and len(card_ids) >= 1 and bad == "0", (reply, ncards, bad))
    ask(page, "กุ้ง")
    reply = page.inner_text(f"{LAST} >> .reply")
    check("allergic to shrimp + 'กุ้ง' (no near menu) → reason only, no cards",
          reply.strip() == "เมนูที่ตรงกับที่ขอมีกุ้งซึ่งคุณระบุว่าแพ้ ลองบอกความต้องการแบบอื่นดูนะ"
          and page.locator(f"{LAST} >> .menu").count() == 0, reply)
    sql(f"update users set allergies = '[]'::jsonb where id = '{uid}'")

    # มื้อเดียว → แบบเดิม (ไม่มีหัวข้อมื้อ)
    ask(page, "ขอเมนูเช้า")
    check("single meal → old layout (1 card, no meal sections)",
          page.locator(f"{LAST} >> .meal-group").count() == 0 and page.locator(f"{LAST} >> .menu").count() == 1)

    # 390: กลุ่มมื้อเรียงลง ไม่ล้นจอ
    page.set_viewport_size({"width": 390, "height": 844})
    ask(page, "ขอเมนูเที่ยงกับเย็น")
    tops = page.eval_on_selector_all(f"{LAST} >> .meal-group", "els => els.map(e => Math.round(e.getBoundingClientRect().top))")
    check("390 meals: sections stacked, no horizontal scroll", len(tops) == 2 and tops[0] < tops[1] and no_hscroll(page, 390), tops)
    shot(page, "6_meals_390.png")
    page.set_viewport_size({"width": 1440, "height": 900})

    # 390 หลายเมนูเรียงลง
    clear_saved_chat(page)   # login: แชตที่บันทึกไว้จะกลับมาเมื่อโหลดหน้า — ส่วนนี้ต้องเริ่มแชตใหม่
    page.goto(f"{BASE}/recommend/ai", wait_until="domcontentloaded"); page.wait_for_selector(".chip")
    page.set_viewport_size({"width": 390, "height": 844})
    n0 = page.locator(".row.bot:not([aria-busy])").count()
    page.click(".chip:has-text('ขอ 3 เมนูคลีน')")
    page.wait_for_function(f"document.querySelectorAll('.row.bot:not([aria-busy])').length > {n0}", timeout=20000)
    tops = page.eval_on_selector_all(".row.bot >> nth=-1 >> .menu", "els => els.map(e => Math.round(e.getBoundingClientRect().top))")
    check("390 multi: cards stacked, no horizontal scroll", len(set(tops)) == 3 and no_hscroll(page, 390), tops)
    shot(page, "5_multi_390.png")

    # ---- เปลี่ยนผู้ใช้ → ล้างแชต (นำทางในแอป ไม่รีโหลด — จอกว้างให้เห็นลิงก์ใน navbar) ----
    page.set_viewport_size({"width": 1440, "height": 900})
    page.evaluate("window.__noReload = 2")
    check("before logout: chat has messages", page.locator(".row").count() > 0)
    page.click(".profile-btn"); page.click("#user-menu >> text=ออกจากระบบ"); page.wait_for_selector(".cd-dialog"); page.click(".cd-confirm")
    page.wait_for_selector(".login-btn", timeout=8000)
    page.click(".nav-link:has-text('แนะนำ')"); page.wait_for_url("**/recommend/ai", timeout=8000); page.wait_for_selector("#ai-title")
    check("logout → chat cleared (in-app navigation, no reload)", page.locator(".row").count() == 0
          and page.evaluate("window.__noReload === 2"))
    check("logout → saved chat removed from sessionStorage", page.evaluate("Object.keys(sessionStorage).filter(k => k.startsWith('kinrai_ai_chat:'))") == [])
    ask(page, "อาหารเผ็ด")
    check("guest chat before login, nothing in sessionStorage", page.locator(".row").count() >= 2
          and page.evaluate("Object.keys(sessionStorage).filter(k => k.startsWith('kinrai_ai_chat:'))") == [])
    page.click(".login-btn"); login(page, U)
    page.wait_for_function("location.pathname !== '/login'", timeout=8000)
    page.click(".nav-link:has-text('แนะนำ')"); page.wait_for_url("**/recommend/ai", timeout=8000); page.wait_for_selector("#ai-title")
    check("login again → guest chat not carried over (empty)", page.locator(".row").count() == 0
          and page.evaluate("window.__noReload === 2"))
    page.set_viewport_size({"width": 390, "height": 844})

    # โควตา
    sql(f"""insert into ai_chat_usage (subject_type, subject_key, usage_date, count) values ('USER', '{uid}', '{TODAY}', 30)
            on conflict (subject_type, subject_key, usage_date) do update set count = 30""")
    ask(page, "ของทอด")
    check("quota exceeded → 'วันนี้ถามครบแล้ว กลับมาใหม่พรุ่งนี้นะ'", "วันนี้ถามครบแล้ว กลับมาใหม่พรุ่งนี้นะ" in page.inner_text(".row.bot >> nth=-1"))
    ctx.close()
    b.close()

anon = sql("select count(*) from ai_recommend_history where user_id is null")
sql(f"delete from users where username='{U}'")
print("\n".join(results)); print(f"\n{sum(r.startswith('PASS') for r in results)}/{len(results)} passed")
