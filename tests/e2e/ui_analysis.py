"""Playwright: ฟีเจอร์วิเคราะห์พฤติกรรมการกิน (4300 → 8082, LLM = mock_ollama 11501). ไม่พิมพ์รหัสผ่าน/token."""
import e2e_config
import os, random, subprocess, time, uuid
from datetime import datetime, timedelta, timezone
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401

BASE = e2e_config.BASE
API = e2e_config.API
MOCK = e2e_config.MOCK
S = e2e_config.OUT
SHOTS = os.path.join(S, "shots_analysis"); os.makedirs(SHOTS, exist_ok=True)
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชี/ข้อมูลของรอบนี้ตอนจบ แม้ล้มกลางทาง
PW = e2e_config.PW
results = []
TH = timezone(timedelta(hours=7))
TODAY = datetime.now(TH).date()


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
    page.wait_for_selector("#login-username")
    page.fill("#login-username", u); page.fill("#login-password", PW); page.click(".auth-submit")


def no_hscroll(page, w):
    return page.evaluate("document.documentElement.scrollWidth") <= w


def shot(page, name):
    page.screenshot(path=os.path.join(SHOTS, name), full_page=True)


ANSWERS = {"snack": "once", "sweet_drink": "1", "extra_seasoning": "some", "breakfast": "yes", "on_time": "yes", "grazing": "some"}
WORSE = {"snack": "two_plus", "sweet_drink": "two_plus", "extra_seasoning": "every", "breakfast": "no", "on_time": "irregular", "grazing": "often"}

A, E, B = f"AnaA{R}", f"AnaE{R}", f"AnaB{R}"
tok_a = register(A); tok_e = register(E); tok_b = register(B)
uid_a = sql(f"select id from users where username='{A}'")
sql(f"update users set weight_kg=60, height_cm=165, age=30, gender='female' where id='{uid_a}'")
menus = sql("""select r.menu_id from recipe r where r.image_url like 'http%' and exists (select 1 from recipe_ingredient ri
               join ingredient_food_group g on g.ingredient_id = ri.ingredient_id where ri.menu_id = r.menu_id)
               order by r.menu_name limit 3""").split("\n")
for m, hh in zip(menus, ["08:10", "12:30", "18:45"]):
    assert requests.post(f"{API}/api/recipes/{m}/like", headers=H(tok_a)).status_code == 204
    sql(f"update user_recipe_likes set created_at = '{TODAY} {hh}:00+07' where user_id='{uid_a}' and recipe_id='{m}'")
review_api = requests.get(f"{API}/api/analyses/review", headers=H(tok_a)).json()
requests.get(f"{MOCK}/__mode?delay=3&fail=0")

with sync_playwright() as p:
    b = p.chromium.launch()

    # ================= ไม่ login: หน้าชวนเข้าสู่ระบบ (shared/guest-empty-state) =================
    NAVY = "rgb(31, 45, 77)"
    for w, h in [(1440, 900), (390, 844)]:
        ctx = b.new_context(viewport={"width": w, "height": h}); page = ctx.new_page()
        calls = []
        page.on("request", lambda r: calls.append(r.url) if "/api/analyses" in r.url else None)
        page.goto(f"{BASE}/analysis", wait_until="domcontentloaded"); page.wait_for_selector("#guest-title"); page.wait_for_timeout(800)
        if w == 1440:
            check("guest /analysis: 'ไม่สามารถวิเคราะห์ได้' + subtitle + 'เข้าสู่ระบบ' + register link",
                  page.inner_text("#guest-title") == "ไม่สามารถวิเคราะห์ได้"
                  and "กรุณาสมัครสมาชิก เพื่อรับบริการวิเคราะห์ข้อมูลโภชนาการของเรา" in page.inner_text(".guest")
                  and page.inner_text(".guest-login").strip() == "เข้าสู่ระบบ"
                  and " ".join(page.inner_text(".guest-register").split()) == "ยังไม่มีบัญชี? สมัครสมาชิก")
            check("guest: breadcrumb band 'วิเคราะห์'", page.inner_text(".breadcrumb").strip() == "วิเคราะห์")
            check("guest: no 5-group band / start button / summary cards",
                  page.locator(".band").count() == 0 and page.locator(".groups").count() == 0
                  and page.locator(".start-btn").count() == 0 and page.locator(".cards").count() == 0)
            check("guest: no /api/analyses requests", calls == [], calls)
            check("guest: navbar 'วิเคราะห์' active (only one)", page.locator(".nav-link.active").all_inner_texts() == ["วิเคราะห์"])
            check("guest: brain art (images/history/brain.png or its placeholder)",
                  page.locator("img.guest-art[src='images/history/brain.png']").count() == 1
                  or "images/history/brain.png" in page.inner_text(".guest"))
            st = page.evaluate("""() => { const t = getComputedStyle(document.querySelector('#guest-title'));
                 const btn = getComputedStyle(document.querySelector('.guest-login'));
                 const sub = getComputedStyle(document.querySelector('.guest-sub'));
                 return [t.color, parseFloat(t.fontSize), btn.backgroundColor, parseFloat(btn.borderTopLeftRadius), sub.color]; }""")
            check("guest: title navy & large, button navy & rounded, subtitle grey",
                  st[0] == NAVY and st[1] >= 32 and st[2] == NAVY and st[3] >= 12 and st[4] == "rgb(138, 138, 138)", st)
            check("guest: footer at bottom (page fills viewport)",
                  page.evaluate("document.querySelector('.footer-bar').getBoundingClientRect().bottom") >= 900 - 1)
        else:
            m = page.evaluate("""() => { const art = document.querySelector('.guest-art').getBoundingClientRect();
                 const els = [...document.querySelectorAll('#guest-title, .guest-sub, .guest-login, .guest-register')];
                 return { artW: art.width, overflow: els.some(e => e.scrollWidth > e.clientWidth + 1 || e.getBoundingClientRect().right > innerWidth) }; }""")
            check("guest 390: art shrinks to screen, text not overflowing, no horizontal scroll",
                  m["artW"] <= 390 - 32 and not m["overflow"] and no_hscroll(page, 390), m)
        shot(page, f"landing_guest_{w}.png")
        ctx.close()

    # "สมัครสมาชิก" → /register?returnUrl=/analysis
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    page.goto(f"{BASE}/analysis", wait_until="domcontentloaded"); page.wait_for_selector(".guest-register a")
    page.click(".guest-register a"); page.wait_for_function("location.pathname === '/register'")
    check("'สมัครสมาชิก' → /register?returnUrl=/analysis", page.url.endswith("/register?returnUrl=%2Fanalysis"), page.url)
    # สมัครเสร็จ → กลับ /analysis (returnUrl) แทนหน้าหลัก — ชื่อมี R ให้ test_cleanup ลบตอนจบ
    NEWU = f"AnaReg{R}"
    page.fill("#reg-username", NEWU); page.fill("#reg-email", f"{NEWU.lower()}@example.com")
    page.fill("#reg-password", PW); page.fill("#reg-confirm", PW); page.click(".auth-submit")
    page.wait_for_function("location.pathname === '/analysis'", timeout=8000); page.wait_for_selector(".start-btn")
    check("register with returnUrl → back to /analysis logged in (normal landing)",
          page.locator("#guest-title").count() == 0 and page.locator(".groups li").count() == 5)
    ctx.close()

    # หน้าย่อยตอนไม่ login → หน้าชวนเข้าสู่ระบบ (ไม่ใช่ Login ตรง ๆ) พร้อม returnUrl
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    calls = []
    page.on("request", lambda r: calls.append(r.url) if "/api/analyses" in r.url else None)
    for sub in ["/analysis/processing/00000000-0000-0000-0000-000000000001", "/analysis/result/00000000-0000-0000-0000-000000000001"]:
        page.goto(f"{BASE}{sub}", wait_until="domcontentloaded"); page.wait_for_selector("#guest-title")
        check(f"guest {sub.rsplit('/', 1)[0]}/:id → /analysis guest page with returnUrl",
              page.url.split("?")[0].endswith("/analysis") and "returnUrl=" + sub.replace("/", "%2F") in page.url, page.url)
    check("guest sub pages: no /api/analyses requests", calls == [], calls)
    ctx.close()

    # "เข้าสู่ระบบ" → login → กลับ /analysis เห็นหน้าแรกวิเคราะห์ปกติ + การ์ดสรุป
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    page.goto(f"{BASE}/analysis", wait_until="domcontentloaded"); page.wait_for_selector(".guest-login")
    page.click(".guest-login"); page.wait_for_function("location.pathname === '/login'")
    check("'เข้าสู่ระบบ' → /login?returnUrl=/analysis", page.url.endswith("/login?returnUrl=%2Fanalysis"), page.url)
    login(page, A)
    page.wait_for_function("location.pathname === '/analysis'", timeout=8000); page.wait_for_selector(".cards .score-card")
    check("login → back to /analysis: normal landing (5 groups, start button, summary cards), no guest page",
          page.locator(".groups li").count() == 5 and page.locator(".start-btn").count() == 1
          and page.locator(".cards").count() == 1 and page.locator("#guest-title").count() == 0)
    # มีไฟล์ภาพ → <img>, ยังไม่มี → กรอบบอก path (เจ้าของทยอยวางไฟล์)
    check("5 food-group images (real file or placeholder path)", all(
        page.locator(f".groups li >> nth={i} >> img[src='images/analysis/groups/{k}.webp']").count() == 1
        or f"images/analysis/groups/{k}.webp" in page.inner_text(f".groups li >> nth={i}")
        for i, k in enumerate(["protein", "carb", "mineral", "vitamin", "fat"])))
    ctx.close()

    # ไม่ login เข้า /analysis/review ตรง ๆ → หน้าชวนเข้าสู่ระบบ → login → กลับ /analysis/review
    ctx = b.new_context(viewport={"width": 1440, "height": 900}); page = ctx.new_page()
    page.goto(f"{BASE}/analysis/review", wait_until="domcontentloaded"); page.wait_for_selector("#guest-title")
    check("guest /analysis/review → /analysis?returnUrl=/analysis/review (guest page)",
          page.url.endswith("/analysis?returnUrl=%2Fanalysis%2Freview"), page.url)
    page.click(".guest-login"); page.wait_for_function("location.pathname === '/login'")
    check("'เข้าสู่ระบบ' keeps returnUrl=/analysis/review", "returnUrl=%2Fanalysis%2Freview" in page.url, page.url)
    login(page, A)
    page.wait_for_function("location.pathname === '/analysis/review'", timeout=8000)
    check("login → back to /analysis/review", page.url.endswith("/analysis/review"))

    # ================= review =================
    page.wait_for_selector(".meal-list .meal")
    check("breadcrumb 'วิเคราะห์ / ตรวจสอบเมนูที่บันทึก'", " ".join(page.inner_text(".breadcrumb").split()) == "วิเคราะห์ / ตรวจสอบเมนูที่บันทึก")
    check("navbar 'วิเคราะห์' active on sub page", page.locator(".nav-link.active").all_inner_texts() == ["วิเคราะห์"])
    labels = page.eval_on_selector_all(".slot-select select", "els => els.map(e => e.options[e.selectedIndex].text.trim())")
    check("3 liked menus in time order with meal names", labels == ["มื้อเช้า", "มื้อกลางวัน", "มื้อเย็น"], labels)
    check("count pill '3 รายการ'", page.inner_text(".count-pill").strip() == "3 รายการ")
    chips_ok = True
    for i, it in enumerate(review_api["items"]):
        got = page.locator(".meal-list li").nth(i).locator(".chip").count()
        chips_ok &= got == len(it["foodGroups"])
    check("food-group chips per menu = API (ingredient_food_group)", chips_ok)
    href = page.get_attribute(".meal-list li >> nth=0 >> a.meal", "href")
    check("row arrow → /menu/:id", href == f"/menu/{menus[0]}", href)
    on = page.locator(".mark.on").count(); off = page.locator(".mark.off").count()
    exp_on = sum(g["present"] for g in review_api["overview"]["groups"])
    check("overview: 5 marks, present/missing match API", on + off == 5 and on == exp_on, (on, off))
    msg = page.inner_text(".overview .alert")
    check("overview alert text", (msg.startswith("ระบบตรวจพบว่าคุณยังขาดสารอาหารในหมวด") and msg.endswith("สำหรับวันนี้"))
          or msg == "วันนี้คุณกินครบ 5 หมู่แล้ว", msg)
    check("'วิเคราะห์พฤติกรรม' enabled; 'ดูประวัติย้อนหลัง' → /history",
          page.is_enabled(".actions .btn-primary") and page.get_attribute(".actions .btn-soft", "href") == "/history")
    opts = page.eval_on_selector_all("#review-date option", "els => els.map(e => e.textContent.trim())")
    check("date options: วันนี้, เมื่อวาน, ... (7 days)", len(opts) == 7 and opts[0] == "วันนี้" and opts[1] == "เมื่อวาน", opts)
    shot(page, "review_1440.png")
    page.select_option("#review-date", index=1); page.wait_for_selector(".meals .empty")
    check("เมื่อวาน: empty state + button disabled", "ยังไม่มีเมนูที่บันทึกใน" in page.inner_text(".meals") and not page.is_enabled(".actions .btn-primary"))
    page.select_option("#review-date", index=0); page.wait_for_selector(".meal-list .meal")

    # ================= pop-up =================
    page.click(".btn-primary"); page.wait_for_selector("[role=dialog]")
    page.wait_for_function("document.querySelector('#ad-weight').value === '60'")
    check("pop-up step 1: prefilled from profile", page.input_value("#ad-weight") == "60" and page.input_value("#ad-height") == "165"
          and page.input_value("#ad-age") == "30" and page.locator(".gender-btn.selected").inner_text().strip() == "หญิง")
    check("pop-up a11y: role=dialog aria-modal + focus inside", page.get_attribute("[role=dialog]", "aria-modal") == "true"
          and page.evaluate("document.querySelector('[role=dialog]').contains(document.activeElement)"))
    shot(page, "dialog_step1_1440.png")
    page.keyboard.press("Escape"); page.wait_for_timeout(200)
    check("Esc closes pop-up", page.locator("[role=dialog]").count() == 0)
    page.click(".btn-primary"); page.wait_for_selector("[role=dialog]")
    page.fill("#ad-weight", "10"); page.click(".ad-primary")
    page.wait_for_function("document.querySelector('#ad-weight-err').textContent.includes('20-300')", timeout=5000)
    check("invalid weight → error, stays on step 1", "20-300" in page.inner_text("#ad-weight-err") and page.locator("#ad-weight").count() == 1)
    page.fill("#ad-weight", "55.5"); page.fill("#ad-height", "160"); page.fill("#ad-age", "25")
    page.click(".gender-btn:has-text('อื่นๆ')")
    page.click(".ad-primary"); page.wait_for_selector(".questions")
    qs = page.locator(".q-card").count()
    check("step 2: 6 questions from config", qs == 6, qs)
    page.click(".ad-primary"); page.wait_for_timeout(200)
    check("submit without answers → 'กรุณาตอบให้ครบทุกข้อ'", "กรุณาตอบให้ครบทุกข้อ" in page.inner_text("[role=dialog]"))
    page.click(".ad-back"); page.wait_for_selector("#ad-weight")
    check("back to step 1 keeps values", page.input_value("#ad-weight") == "55.5")
    page.click(".ad-primary"); page.wait_for_selector(".questions")
    for k, v in ANSWERS.items():
        page.evaluate("([k, v]) => [...document.querySelectorAll(`input[name='q-${k}']`)].find(i => i.value === v).closest('label').click()", [k, v])
    shot(page, "dialog_step2_1440.png")

    # ================= processing =================
    t0 = time.time()
    page.click(".ad-primary"); page.wait_for_url("**/analysis/processing/**")
    aid = page.url.rsplit("/", 1)[1]
    page.wait_for_selector(".steps")
    check("breadcrumb 'วิเคราะห์ / ประมวลผลข้อมูล' + back link", "ประมวลผลข้อมูล" in page.inner_text(".breadcrumb")
          and page.get_attribute(".back-link", "href") == "/analysis/review")
    page.wait_for_selector(".step.active:has-text('สรุปผลและคำแนะนำ')", timeout=8000)
    done_steps = [t.strip() for t in page.locator(".step.done").all_inner_texts()]
    api_status = requests.get(f"{API}/api/analyses/{aid}/status", headers=H(tok_a)).json()
    check("processing shows real backend step (SUMMARY while LLM works; steps 1-2 done)",
          api_status["status"] in ("SUMMARY", "DONE") and len(done_steps) == 2, (api_status["status"], done_steps))
    shot(page, "processing_1440.png")
    page.wait_for_url(f"**/analysis/result/{aid}", timeout=20000)
    check("DONE → result page automatically", page.url.endswith(f"/analysis/result/{aid}"), f"{time.time() - t0:.1f}s")

    # ================= result =================
    page.wait_for_selector(".advice-box")
    res = requests.get(f"{API}/api/analyses/{aid}", headers=H(tok_a)).json()
    stats = " ".join(page.inner_text(".me-stats").split())
    check("person: real values + BMI 21.7 ปกติ (no mockup numbers)", "55.5 กก." in stats and "160 ซม." in stats and "25 ปี" in stats
          and "อื่นๆ" in stats and "21.7" in stats and "ปกติ" in stats, stats)
    check("missing groups card", (res["complete"] and "กินครบ 5 หมู่" in page.inner_text(".pair-left"))
          or (page.locator(".pair-left .chip").count() == len(res["missing"]) and "กินไม่ครบ 5 หมู่วันนี้" in page.inner_text(".pair-left")))
    check("score donut total + 4 bars /25", page.inner_text(".donut-text strong") == str(res["scores"]["total"])
          and page.locator(".bar-row").count() == 4 and all("/25" in t for t in page.locator(".bar-label b").all_inner_texts()))
    check("advice from (mock) LLM + disclaimer", res["adviceSource"] == "llm" and page.inner_text(".advice-box").startswith("วันนี้คุณควรเพิ่มผัก")
          and "ไม่ใช่คำวินิจฉัยทางการแพทย์" in page.inner_text(".disclaimer"))
    rec_links = page.eval_on_selector_all(".rec-go", "els => els.map(e => e.getAttribute('href'))")
    check("8 recommended menus → /menu/:id, none eaten today", len(rec_links) == 8 and all(l.startswith("/menu/") for l in rec_links)
          and not any(l.split("/")[-1] in menus for l in rec_links))
    check("calories hidden (no data)", page.locator(".rec-text small").count() == 0)
    check("buttons Dashboard → /profile/dashboard, วิเคราะห์อีกครั้ง → /analysis/review",
          page.get_attribute(".end-actions .btn-primary", "href") == "/profile/dashboard"
          and page.get_attribute(".end-actions .btn-soft", "href") == "/analysis/review")
    body = requests.get(f"{MOCK}/__last").json()
    prompt = " ".join(m["content"] for m in body.get("messages", []))
    check("LLM got think=false, keep_alive, schema; no username/email in prompt",
          body.get("think") is False and body.get("keep_alive") and "advice" in str(body.get("format"))
          and A.lower() not in prompt.lower() and "@" not in prompt)
    shot(page, "result_1440.png")
    prof = sql(f"select weight_kg||'|'||height_cm||'|'||age||'|'||gender from users where id='{uid_a}'")
    check("pop-up values saved back to profile", prof == "55.50|160.00|25|other", prof)
    page.goto(f"{BASE}/profile", wait_until="domcontentloaded"); page.wait_for_selector(".info")
    check("profile page shows gender 'อื่นๆ'", "อื่นๆ" in page.inner_text(".info"))

    # ================= history =================
    page.goto(f"{BASE}/history", wait_until="domcontentloaded"); page.wait_for_selector(".a-table tbody tr")
    row = [c.strip() for c in page.locator(".a-table tbody tr").nth(0).locator("td").all_inner_texts()]
    check("history: new row (date, 3 รายการ, score, status)", row[0] == TODAY.strftime("%d/%m/%Y") and row[1] == "3 รายการ"
          and row[3] == str(res["scores"]["total"]) and row[4] == res["scores"]["level"]["label"], row)
    check("history stats: score = result, meals 3", f"{res['scores']['total']} /100" in " ".join(page.inner_text(".stat[data-stat=score]").split())
          and page.inner_text(".stat[data-stat=meals]").startswith("3"))
    page.click(".a-table tbody tr >> nth=0 >> .row-link"); page.wait_for_url(f"**/analysis/result/{aid}")
    check("history row link → result page", page.url.endswith(f"/analysis/result/{aid}"))

    # ================= landing summary + delta =================
    page.goto(f"{BASE}/analysis", wait_until="domcontentloaded"); page.wait_for_selector(".donut-text")
    check("landing card: latest score, level, no delta first time", page.inner_text(".donut-text strong") == str(res["scores"]["total"])
          and page.locator(".delta").count() == 0 and page.inner_text(".count").strip() == "3")
    shot(page, "landing_user_1440.png")
    requests.get(f"{MOCK}/__mode?delay=0.2")
    a2 = requests.post(f"{API}/api/analyses", headers=H(tok_a), json={"date": str(TODAY), "weightKg": 55.5, "heightCm": 160,
                                                                      "age": 25, "gender": "other", "answers": WORSE}).json()["id"]
    for _ in range(50):
        if requests.get(f"{API}/api/analyses/{a2}/status", headers=H(tok_a)).json()["status"] == "DONE": break
        time.sleep(0.2)
    t2 = requests.get(f"{API}/api/analyses/{a2}", headers=H(tok_a)).json()["scores"]["total"]
    diff = res["scores"]["total"] - t2
    page.reload(); page.wait_for_selector(".delta")
    dtxt = " ".join(page.inner_text(".delta").split())
    check("landing delta: 'คะแนนลดลง N คะแนน จากครั้งก่อน'", f"คะแนนลดลง {diff} คะแนน" in dtxt and "จากครั้งก่อน" in dtxt
          and "down" in page.get_attribute(".delta", "class"), dtxt)

    # ================= error → retry =================
    fid = str(uuid.uuid4())
    sql(f"""insert into eating_analysis (id, user_id, analysis_date, status, step, weight_kg, height_cm, age, gender, answers,
            failure_reason, created_at, finished_at) values ('{fid}', '{uid_a}', '{TODAY}', 'FAILED', 0, 55.5, 160, 25, 'other',
            '{{"snack":"none","sweet_drink":"0","extra_seasoning":"never","breakfast":"yes","on_time":"yes","grazing":"no"}}'::jsonb,
            null, now(), now())""")
    page.goto(f"{BASE}/analysis/processing/{fid}", wait_until="domcontentloaded"); page.wait_for_selector("text=วิเคราะห์ไม่สำเร็จ")
    check("FAILED → 'วิเคราะห์ไม่สำเร็จ' + ลองใหม่ + กลับ", page.locator("button:has-text('ลองใหม่')").count() == 1
          and page.get_attribute("a.btn-soft:has-text('กลับ')", "href") == "/analysis/review")
    shot(page, "processing_failed_1440.png")
    page.click("button:has-text('ลองใหม่')"); page.wait_for_url(f"**/analysis/result/{fid}", timeout=15000)
    check("ลองใหม่ → runs again → result", page.url.endswith(f"/analysis/result/{fid}"))

    # ================= other user's result =================
    ctxb = b.new_context(viewport={"width": 1440, "height": 900}); pb = ctxb.new_page()
    pb.goto(f"{BASE}/login?returnUrl=%2Fanalysis%2Fresult%2F{aid}", wait_until="domcontentloaded"); login(pb, B)
    pb.wait_for_selector("text=ไม่พบผลการวิเคราะห์", timeout=8000)
    check("other user's result → 'ไม่พบผลการวิเคราะห์' (404)", "ไม่พบผลการวิเคราะห์" in pb.inner_text("main"))
    ctxb.close()

    # ================= mobile 390 =================
    page.set_viewport_size({"width": 390, "height": 844})
    for path, sel, name in [("/analysis", ".donut-text", "landing_user_390.png"), ("/analysis/review", ".meal-list .meal", "review_390.png"),
                            (f"/analysis/result/{aid}", ".advice-box", "result_390.png")]:
        page.goto(f"{BASE}{path}", wait_until="domcontentloaded"); page.wait_for_selector(sel); page.wait_for_timeout(400)
        check(f"390 {path.split('/')[2] if path.count('/') > 1 else 'landing'}: no horizontal scroll", no_hscroll(page, 390),
              page.evaluate("document.documentElement.scrollWidth"))
        shot(page, name)
    page.goto(f"{BASE}/analysis/review", wait_until="domcontentloaded"); page.wait_for_selector(".meal-list .meal")
    cols = page.evaluate("getComputedStyle(document.querySelector('.cols')).gridTemplateColumns.split(' ').length")
    check("390 review: columns stacked", cols == 1, cols)
    page.click(".btn-primary"); page.wait_for_selector("[role=dialog]")
    box = page.eval_on_selector(".ad-dialog", "e => { const r = e.getBoundingClientRect(); return [r.x, r.width, r.height]; }")
    check("390 pop-up: 16px margin each side (dimmed page visible), fits 844 without scrolling",
          box[0] == 16 and box[1] == 358 and box[2] <= 844 - 32, box)
    shot(page, "dialog_step1_390.png")
    page.click(".ad-primary"); page.wait_for_selector(".questions")
    shot(page, "dialog_step2_390.png")
    page.keyboard.press("Escape")
    requests.get(f"{MOCK}/__mode?delay=30")
    r3 = requests.post(f"{API}/api/analyses", headers=H(tok_a), json={"date": str(TODAY), "weightKg": 55.5, "heightCm": 160,
                                                                      "age": 25, "gender": "other", "answers": ANSWERS}).json()["id"]
    page.goto(f"{BASE}/analysis/processing/{r3}", wait_until="domcontentloaded"); page.wait_for_selector(".step.active"); page.wait_for_timeout(500)
    check("390 processing: no horizontal scroll", no_hscroll(page, 390))
    shot(page, "processing_390.png")
    requests.get(f"{MOCK}/__mode?delay=0.2")
    ctx.close()

    # ================= user without likes =================
    for w, h in [(1440, 900), (390, 844)]:
        ctx = b.new_context(viewport={"width": w, "height": h}); page = ctx.new_page()
        page.goto(f"{BASE}/login?returnUrl=%2Fanalysis%2Freview", wait_until="domcontentloaded"); login(page, E)
        page.wait_for_selector(".meals .empty", timeout=8000)
        if w == 1440:
            check("no likes: empty state 'ยังไม่มีเมนูที่บันทึกในวันนี้' + 'ไปสุ่มเมนู'", "ยังไม่มีเมนูที่บันทึกในวันนี้" in page.inner_text(".meals")
                  and page.get_attribute(".meals a.empty-btn", "href") == "/recommend/random")
            check("no likes: 'วิเคราะห์พฤติกรรม' disabled", not page.is_enabled(".actions .btn-primary"))
            page.goto(f"{BASE}/analysis", wait_until="domcontentloaded")
            # .empty มีตั้งแต่ตอน "กำลังโหลด..." → รอข้อความจริงหลังโหลดเสร็จ (เดิมเช็กเร็วเกิน = flaky)
            page.wait_for_function("document.querySelector('.score-card .empty')?.textContent.includes('ยังไม่มีผลการวิเคราะห์')")
            check("landing without analysis: 'ยังไม่มีผลการวิเคราะห์', meals 0", "ยังไม่มีผลการวิเคราะห์" in page.inner_text(".score-card")
                  and page.inner_text(".count").strip() == "0")
            shot(page, "landing_noresult_1440.png")
            page.goto(f"{BASE}/analysis/review", wait_until="domcontentloaded"); page.wait_for_selector(".meals .empty")
        shot(page, f"review_empty_{w}.png")
        ctx.close()
    b.close()

time.sleep(1)
sql(f"delete from users where username in ('{A}', '{E}', '{B}')")
print("\n".join(results)); print(f"\n{sum(r.startswith('PASS') for r in results)}/{len(results)} passed")
