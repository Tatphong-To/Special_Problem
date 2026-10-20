"""Playwright + API: ระบบแอดมิน (/admin) — สิทธิ์, layout, ทุกหน้าแอดมินที่ 1440 / 390 (4310 → 8082). ไม่พิมพ์รหัสผ่าน/token.

บัญชีทดสอบ: ผู้ใช้ทั่วไป + แอดมิน (ตั้ง role ใน DB ตรง ๆ ก่อน request แรกของบัญชีนั้น) — ลบตอนจบด้วย test_cleanup.track(R)
ภาพหน้าจอ: tests/e2e/shots/admin/<หน้า>_<กว้าง>.png
"""
import e2e_config
import os, random, subprocess, sys
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401 — ดักคำขอไป aroifin.com (AGENTS.md §4.9)
from login_helper import fill_login

BASE = e2e_config.BASE
API = e2e_config.API
SHOTS = e2e_config.shots("admin")
R = random.randint(10000, 99999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชี/ข้อมูลของรอบนี้ตอนจบ แม้ล้มกลางทาง
PW = e2e_config.PW
ONLY = set(sys.argv[1:])   # เช่น `python ui_admin.py layout` = เฉพาะบางส่วน (ว่าง = ทั้งหมด)
results = []
import atexit
atexit.register(lambda: print(chr(10).join(results)) if results and not results[-1].startswith("DONE") else None)


def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


def want(part):
    return not ONLY or part in ONLY


def sql(q):
    out = subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec",
                          "-tA", "-v", "ON_ERROR_STOP=1"], input=q, capture_output=True, text=True, encoding="utf-8")
    if out.returncode:
        raise RuntimeError(out.stderr)
    return out.stdout.strip()


def register(name, domain="example.com"):
    r = requests.post(f"{API}/api/auth/register", json={"username": name, "email": f"{name.lower()}@{domain}",
                                                        "password": PW, "confirmPassword": PW})
    assert r.status_code == 201, r.text
    return r.json()


USER = f"AdmUser{R}"
ADMIN = f"AdmBoss{R}"
register(USER)
register(ADMIN)
sql(f"UPDATE users SET role = 'ADMIN' WHERE username = '{ADMIN}'")   # ก่อน request แรก → ไม่ติด cache role


def token(name):
    r = requests.post(f"{API}/api/auth/login", json={"username": name, "password": PW, "rememberMe": False})
    assert r.status_code == 200, r.text
    return r.json()["accessToken"]


def hdr(name):
    return {"Authorization": f"Bearer {token(name)}"}


def login(page, name):
    page.goto(f"{BASE}/login", wait_until="domcontentloaded")
    fill_login(page, name, PW)
    page.wait_for_url("**/home")
    page.wait_for_selector(".profile-btn")


def no_hscroll(page):
    return page.evaluate("document.documentElement.scrollWidth <= window.innerWidth + 1")


SEEDED = []


def seed_population():
    """ข้อมูลจำลองให้หน้าภาพรวมมีตัวเลข: 14 บัญชี @example.org (นับในสถิติ — ลบตอนจบด้วย track(R)) + เพศ/อายุ,
    ผลวิเคราะห์ 7 วันล่าสุด, สุ่มเมนู, ถูกใจ. ข้อมูลจริงไม่ถูกแตะ"""
    if SEEDED:
        return
    genders = ["female"] * 7 + ["male"] * 5 + [None, "other"]
    ages = [22, 24, 28, 31, 33, 29, 41, 23, 35, 27, 50, 38, None, 19]
    recipes = sql("SELECT menu_id FROM recipe WHERE cdn_image_url IS NOT NULL ORDER BY menu_id LIMIT 6").split()
    for i in range(14):
        name = f"AdmPop{i:02d}{R}"
        register(name, "example.org")
        SEEDED.append(name)
        g = f"'{genders[i]}'" if genders[i] else "NULL"
        a = ages[i] if ages[i] else "NULL"
        sql(f"UPDATE users SET gender = {g}, age = {a} WHERE username = '{name}'")
        uid = f"(SELECT id FROM users WHERE username = '{name}')"
        for day in range(i % 4, 7, 2):
            score = 55 + (i * 7 + day * 3) % 40
            sql(f"""INSERT INTO eating_analysis (user_id, analysis_date, status, step, weight_kg, height_cm, age, gender,
                    total_score, score_beneficial, score_limit, score_sweet_fat_salt, score_pattern, food_groups, created_at, finished_at)
                    VALUES ({uid}, (now() AT TIME ZONE 'Asia/Bangkok')::date - {day}, 'DONE', 3, 60, 165, 30, 'female',
                    {score}, {score - 3 * (score // 4)}, {score // 4}, {score // 4}, {score // 4}, '{{"protein": 2, "carb": 1}}', now() - interval '{day} days', now() - interval '{day} days')""")
        for k in range(1 + i % 3):
            rid = recipes[(i + k) % len(recipes)]
            sql(f"INSERT INTO random_spin_history (user_id, recipe_id, created_at) VALUES ({uid}, '{rid}', now() - interval '{k} days')")
        if i % 2 == 0:
            sql(f"INSERT INTO user_recipe_likes (user_id, recipe_id, created_at) VALUES ({uid}, '{recipes[0]}', now() - interval '1 day')")


PAGES = [("", "แดชบอร์ดผู้ดูแลระบบ", "overview"), ("/users", "ผู้ใช้", "users"), ("/menus", "ข้อมูลอาหาร", "menus"),
         ("/analysis", "ภาพรวมการวิเคราะห์", "analysis"), ("/audit", "ประวัติการแก้ไข", "audit"),
         ("/settings", "ตั้งค่า", "settings")]

with sync_playwright() as p:
    b = p.chromium.launch()

    # ---------- สิทธิ์ (route guard + navbar) ----------
    if want("guard"):
        ctx = b.new_context(viewport={"width": 1440, "height": 900})
        page = ctx.new_page()
        page.goto(f"{BASE}/admin", wait_until="domcontentloaded")
        page.wait_for_url("**/login**")
        check("guest /admin → /login?returnUrl=/admin", "returnUrl=%2Fadmin" in page.url, page.url)

        login(page, USER)
        page.click(".profile-btn")
        page.wait_for_selector("#user-menu [role=menuitem]")
        items = page.locator("#user-menu [role=menuitem]").all_inner_texts()
        check("ผู้ใช้ทั่วไป: เมนูผู้ใช้ไม่มี 'จัดการระบบ'", "จัดการระบบ" not in items, items)
        page.keyboard.press("Escape")
        page.goto(f"{BASE}/admin/users", wait_until="domcontentloaded")
        page.wait_for_url("**/home")
        check("ผู้ใช้ทั่วไปพิมพ์ /admin/users เอง → หน้าหลัก (backend ตอบ 403)", page.url.endswith("/home"), page.url)
        ctx.close()

        ctx = b.new_context(viewport={"width": 1440, "height": 900})
        page = ctx.new_page()
        login(page, ADMIN)
        page.click(".profile-btn")
        page.wait_for_selector("#user-menu [role=menuitem]")
        items = page.locator("#user-menu [role=menuitem]").all_inner_texts()
        check("แอดมิน: เมนูผู้ใช้มี 'จัดการระบบ'", "จัดการระบบ" in items, items)
        page.locator("#user-menu [role=menuitem]", has_text="จัดการระบบ").click()
        page.wait_for_url("**/admin")
        page.wait_for_selector(".admin-shell")
        check("กด 'จัดการระบบ' → /admin + layout แอดมิน", page.locator(".sidebar").is_visible())
        ctx.close()

    # ---------- layout ----------
    if want("layout"):
        ctx = b.new_context(viewport={"width": 1440, "height": 900})
        page = ctx.new_page()
        login(page, ADMIN)
        page.goto(f"{BASE}/admin", wait_until="domcontentloaded")
        page.wait_for_selector(".admin-shell .side-link")
        labels = [t.strip() for t in page.locator(".side-link .side-label").all_inner_texts()]
        check("เมนูด้านข้าง 6 รายการตามลำดับ", labels == ["หน้าหลัก", "ผู้ใช้", "ข้อมูลอาหาร", "ภาพรวมการวิเคราะห์",
                                                         "ประวัติการแก้ไข", "ตั้งค่า"], labels)
        check("หัวหน้า: ชื่อหน้า + คำอธิบาย", page.inner_text(".heading h1") == "แดชบอร์ดผู้ดูแลระบบ"
              and "Kinrai" in page.inner_text(".heading p"))
        check("หัวหน้า: ช่วงวันที่ + กระดิ่ง + ชื่อแอดมิน", page.locator(".range-btn").is_visible()
              and page.locator(".bell").is_visible() and ADMIN in page.inner_text(".admin-name"))
        check("โลโก้ในแถบด้านข้าง", page.locator(".sidebar .logo").is_visible())
        bg = page.evaluate("getComputedStyle(document.querySelector('.sidebar')).backgroundImage")
        check("แถบด้านข้างสีแดงเข้ม", "111, 30, 32" in bg or "79, 18, 22" in bg, bg)

        # ช่วงวันที่: preset + กำหนดเองที่ผิด
        page.click(".range-btn")
        page.locator(".preset", has_text="7 วันล่าสุด").click()
        page.wait_for_timeout(200)
        label7 = page.inner_text(".range-text .long")
        page.click(".range-btn")
        page.locator(".preset", has_text="30 วันล่าสุด").click()
        page.wait_for_timeout(200)
        label30 = page.inner_text(".range-text .long")
        check("เลือก 30 วันล่าสุด → ป้ายเปลี่ยน + ปิด popover", label30 != label7 and " - " in label30
              and page.locator(".range-pop").count() == 0, (label7, label30))
        page.click(".range-btn")
        page.fill(".range-pop input[name=from]", "2026-10-10")
        page.fill(".range-pop input[name=to]", "2026-10-01")
        page.click(".range-pop .apply")
        check("กำหนดเอง: วันเริ่มหลังวันสิ้นสุด → ข้อความเตือน", "วันเริ่ม" in page.inner_text(".range-pop .err"))
        page.keyboard.press("Escape")

        # กระดิ่ง
        page.click(".bell")
        page.wait_for_selector(".bell-pop")
        notices = page.locator(".bell-pop .notice").count()
        badge = page.locator(".bell .badge")
        check("กระดิ่ง: จำนวนบน badge = จำนวนเรื่อง", (badge.count() == 0 and notices == 0)
              or (badge.count() == 1 and badge.inner_text() == str(notices)), notices)
        page.keyboard.press("Escape")

        # ☰ จอกว้าง = ย่อแถบ
        w0 = page.locator(".sidebar").bounding_box()["width"]
        page.click(".menu-btn")
        page.wait_for_timeout(300)
        w1 = page.locator(".sidebar").bounding_box()["width"]
        check("☰ จอกว้าง: ย่อแถบด้านข้างเหลือไอคอน", w1 < w0 and page.locator(".side-label").first.is_hidden(), (w0, w1))
        page.click(".menu-btn")
        ctx.close()

        # มือถือ: ลิ้นชัก
        ctx = b.new_context(viewport={"width": 390, "height": 844}, is_mobile=True, has_touch=True)
        page = ctx.new_page()
        login(page, ADMIN)
        page.goto(f"{BASE}/admin", wait_until="domcontentloaded")
        page.wait_for_selector(".admin-shell")
        check("390: แถบด้านข้างพับ (มองไม่เห็น)", not page.locator(".sidebar").is_visible())
        page.click(".menu-btn")
        page.wait_for_timeout(300)
        check("390: ☰ เปิดลิ้นชัก", page.locator(".sidebar").is_visible())
        page.screenshot(path=os.path.join(SHOTS, "drawer_390.png"))
        page.keyboard.press("Escape")
        page.wait_for_timeout(300)
        check("390: Esc ปิดลิ้นชัก", not page.locator(".sidebar").is_visible())
        page.click(".menu-btn")
        page.wait_for_timeout(300)
        page.locator(".side-link", has_text="ตั้งค่า").click()
        page.wait_for_url("**/admin/settings")
        page.wait_for_timeout(300)
        check("390: เลือกเมนู → ไปหน้านั้น + ปิดลิ้นชัก", not page.locator(".sidebar").is_visible())
        ctx.close()

    # ---------- หน้าหลัก (ภาพรวม) ----------
    if want("overview"):
        seed_population()
        real_users = int(sql("SELECT count(*) FROM users WHERE email IS NULL OR lower(email) NOT LIKE '%@example.com'"))
        ctx = b.new_context(viewport={"width": 1440, "height": 900})
        page = ctx.new_page()
        login(page, ADMIN)
        page.goto(f"{BASE}/admin", wait_until="domcontentloaded")
        page.wait_for_selector(".stat .stat-value")
        page.click(".range-btn")
        page.locator(".preset", has_text="7 วันล่าสุด").click()
        page.wait_for_load_state("networkidle")
        page.wait_for_timeout(500)
        titles = [t.split("(")[0].strip() for t in page.locator(".stat h2").all_inner_texts()]
        check("การ์ด 4 ใบ: ผู้ใช้ทั้งหมด / การวิเคราะห์ / จำนวนครั้งที่แนะนำ / คะแนนเฉลี่ย",
              titles == ["ผู้ใช้ทั้งหมด", "การวิเคราะห์ทั้งหมด", "จำนวนครั้งที่แนะนำ", "คะแนนเฉลี่ย"], titles)
        users_val = page.inner_text(".stat[data-key=users] .stat-value").strip()
        check("ผู้ใช้ทั้งหมด = บัญชีจริงใน DB (ไม่นับ @example.com)", users_val.replace(",", "") == str(real_users),
              (users_val, real_users))
        check("การวิเคราะห์ / แนะนำ / คะแนนเฉลี่ย มีตัวเลข (ผู้ใช้ ≥ 5 คน)", all(
            page.inner_text(f".stat[data-key={k}] .stat-value").strip()[0].isdigit() for k in ("analyses", "recommendations", "score")))
        check("กราฟแนวโน้ม: 3 เส้น + คำอธิบาย", page.locator(".trend .legend li").count() == 3
              and page.locator(".trend path.line:not(.dashed)").count() == 3)
        page.hover(".trend .hit >> nth=3")
        check("กราฟ: ชี้แล้วมี tooltip 3 ค่า", page.locator(".trend .tip span").count() == 3)
        page.click(".trend .foot .link-btn")
        page.wait_for_selector(".trend tbody tr")
        check("กราฟ: ดูเป็นตาราง = 7 แถว", page.locator(".trend tbody tr").count() == 7)
        page.click(".trend .foot .link-btn")
        legend = page.locator(".slices li").all_inner_texts()
        check("สัดส่วนเพศ: หญิง / ชาย / อื่น ๆ / ไม่ระบุ", len(legend) == 4 and "ไม่ระบุ" in legend[3], legend)
        check("สัดส่วนเพศ: กลุ่มน้อยกว่า 5 แสดง 'น้อยกว่า 5'", any("น้อยกว่า 5" in t for t in legend), legend)
        ages = page.locator(".bar-col .bar-label").all_inner_texts()
        check("ช่วงอายุ: 7 ช่วงรวม 'ไม่ระบุ'", len(ages) == 7 and ages[-1] == "ไม่ระบุ", ages)
        check("ช่วงอายุ: ช่วงที่น้อยกว่า 5 เป็นแท่งลาย + '<5'", page.locator(".bar.hidden-bar").count() >= 1
              and "<5" in page.locator(".bar-val").all_inner_texts())
        tops = page.locator(".top li .top-name").count()
        check("อาหารยอดนิยม: 1–5 อันดับพร้อมรูป", 1 <= tops <= 5 and page.locator(".top app-menu-image").count() == tops, tops)
        check("กิจกรรมล่าสุด: มีเหตุการณ์ไม่ระบุตัว (ผู้ใช้ใหม่ … คน)",
              any("ผู้ใช้ใหม่" in t for t in page.locator(".feed li").all_inner_texts()))
        body = page.inner_text("main")
        check("หน้าภาพรวม: ไม่มีอีเมล / username ของผู้ใช้ / คะแนนรายคน", "@" not in body and f"AdmPop00{R}" not in body)
        check("สถานะข้อมูล: อ่านอย่างเดียว (ไม่มีปุ่ม/ช่องกรอก)", page.locator("#data-status button, #data-status input").count() == 0
              and page.locator("#data-status .tile").count() >= 5)
        page.screenshot(path=os.path.join(SHOTS, "overview_seeded_1440.png"), full_page=True)
        page.locator(".popular .link-all").click()
        page.wait_for_url("**/admin/menus?sort=popular")
        check("อาหารยอดนิยม 'ดูทั้งหมด' → /admin/menus?sort=popular", "sort=popular" in page.url)
        page.goto(f"{BASE}/admin", wait_until="domcontentloaded")
        page.wait_for_selector(".stat .stat-value")
        page.click(".bell")
        price = page.locator(".bell-pop .notice", has_text="ราคาสินค้า")
        if price.count():
            price.click()
            page.wait_for_url("**/admin?focus=data-status")
            page.wait_for_timeout(800)
            top = page.locator("#data-status").bounding_box()["y"]
            check("กระดิ่ง: ราคาสินค้า → เลื่อนไปการ์ดสถานะข้อมูล", 0 <= top < 400, top)
        ctx.close()

        ctx = b.new_context(viewport={"width": 390, "height": 844}, is_mobile=True, has_touch=True)
        page = ctx.new_page()
        login(page, ADMIN)
        page.goto(f"{BASE}/admin", wait_until="domcontentloaded")
        page.wait_for_selector(".stat .stat-value")
        page.wait_for_load_state("networkidle")
        page.wait_for_timeout(500)
        check("390: ภาพรวมไม่มี scroll แนวนอน", no_hscroll(page))
        page.screenshot(path=os.path.join(SHOTS, "overview_seeded_390.png"), full_page=True)
        ctx.close()

    # ---------- ทุกหน้าแอดมิน: 1440 / 390 ----------
    if want("shots"):
        for width, height in ((1440, 900), (390, 844)):
            ctx = b.new_context(viewport={"width": width, "height": height}, is_mobile=width < 500, has_touch=width < 500)
            page = ctx.new_page()
            login(page, ADMIN)
            for path, title, name in PAGES:
                page.goto(f"{BASE}/admin{path}", wait_until="domcontentloaded")
                page.wait_for_selector(".admin-shell .heading h1")
                page.wait_for_load_state("networkidle")
                page.wait_for_timeout(400)
                check(f"{width}: /admin{path} ชื่อหน้า '{title}'", page.inner_text(".heading h1") == title)
                check(f"{width}: /admin{path} ไม่มี scroll แนวนอน", no_hscroll(page))
                page.screenshot(path=os.path.join(SHOTS, f"{name}_{width}.png"), full_page=True)
            ctx.close()

    b.close()

# ---------- API: สิทธิ์ ----------
if want("api"):
    for path in ["/api/admin/me", "/api/admin/notifications", "/api/admin/data-status", "/api/admin/overview"]:
        check(f"API {path}: ไม่ login 401", requests.get(API + path).status_code == 401)
        check(f"API {path}: ผู้ใช้ทั่วไป 403", requests.get(API + path, headers=hdr(USER)).status_code == 403)
        check(f"API {path}: แอดมิน 200", requests.get(API + path, headers=hdr(ADMIN)).status_code == 200)

if want("api"):
    ov = requests.get(f"{API}/api/admin/overview", headers=hdr(ADMIN)).text
    check("API overview: ไม่มีอีเมล / รหัสผ่าน / ข้อมูลสุขภาพรายคน", "@" not in ov and "password" not in ov.lower()
          and "weightKg" not in ov and "allergies" not in ov)
    check("API overview: ช่วงวันที่ผิด → 400", requests.get(f"{API}/api/admin/overview?from=2026-02-01&to=2026-01-01",
                                                          headers=hdr(ADMIN)).status_code == 400)

passed = sum(r.startswith("PASS") for r in results)
print("\n".join(results))
print(f"DONE {passed}/{len(results)} passed")
results.append("DONE")
