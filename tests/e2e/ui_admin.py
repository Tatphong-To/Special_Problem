"""Playwright + API: ระบบแอดมิน (/admin) — สิทธิ์, layout, ทุกหน้าแอดมินที่ 1440 / 390 (4310 → 8082). ไม่พิมพ์รหัสผ่าน/token.

บัญชีทดสอบ: ผู้ใช้ทั่วไป + แอดมิน (ตั้ง role ใน DB ตรง ๆ ก่อน request แรกของบัญชีนั้น) — ลบตอนจบด้วย test_cleanup.track(R)
ภาพหน้าจอ: tests/e2e/shots/admin/<หน้า>_<กว้าง>.png
"""
import e2e_config
import json, os, random, subprocess, sys
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401 — ดักคำขอไป aroifin.com (AGENTS.md §4.9)
from login_helper import fill_login

BASE = e2e_config.BASE
MOCK_CLOUD = os.environ.get("E2E_MOCK_CLOUDINARY", "http://localhost:11502").rstrip("/")
# manifest ที่ backend เทสต์เขียน (--app.recipe-images.manifest-path) — ห้ามชี้ recipe_images/manifest.csv จริง
MANIFEST = os.environ.get("E2E_RECIPE_MANIFEST", "")
API = e2e_config.API
SHOTS = e2e_config.shots("admin")
R = random.randint(10000, 99999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชี/ข้อมูลของรอบนี้ตอนจบ แม้ล้มกลางทาง
import settings_guard; settings_guard.use_defaults(R)   # คาดค่าตั้งเริ่มต้น — คืนค่าเดิมตอนจบ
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
            level = "EXCELLENT" if score >= 80 else "GOOD" if score >= 60 else "FAIR"
            miss = ["vitamin"] if i < 9 else ["vitamin", "mineral"] if i < 12 else ["fat"]
            groups = json.dumps({"missing": miss, "present": [g for g in ("protein", "carb", "mineral", "vitamin", "fat") if g not in miss]})
            sql(f"""INSERT INTO eating_analysis (user_id, analysis_date, status, step, weight_kg, height_cm, age, gender,
                    total_score, score_beneficial, score_limit, score_sweet_fat_salt, score_pattern, level, food_groups, created_at, finished_at)
                    VALUES ({uid}, (now() AT TIME ZONE 'Asia/Bangkok')::date - {day}, 'DONE', 3, 60, 165, 30, 'female',
                    {score}, {score - 3 * (score // 4)}, {score // 4}, {score // 4}, {score // 4}, '{level}', '{groups}', now() - interval '{day} days', now() - interval '{day} days')""")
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
        check("แถบด้านข้างสีแดงเข้ม (--color-primary → --color-primary-active)", "110, 30, 30" in bg and "84, 23, 23" in bg, bg)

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
        # รายการล่าสุด 8 รายการ (การแก้ของแอดมินในวันเดียวกันขึ้นก่อนเหตุการณ์รายวัน) — DB จริงอาจมีการแก้ของแอดมินวันนี้มากพอจะดัน
        # เหตุการณ์ไม่ระบุตัวออก จึงเทียบหน้าเว็บกับ API ช่วงเดียวกัน แล้วตรวจเหตุการณ์ "ผู้ใช้ใหม่" ของบัญชีที่ seed ไว้จาก API แยก
        today = sql("SELECT (now() AT TIME ZONE 'Asia/Bangkok')::date")
        week_ago = sql("SELECT (now() AT TIME ZONE 'Asia/Bangkok')::date - 6")
        act = requests.get(f"{API}/api/admin/overview", params={"from": week_ago, "to": today}, headers=hdr(ADMIN)).json()["activity"]
        feed = page.locator(".feed li").all_inner_texts()
        check("กิจกรรมล่าสุด: แสดงครบตาม API (ไม่เกิน 8 รายการ ใหม่สุดก่อน)",
              len(feed) == len(act) <= 8 and all(a["title"] in f for a, f in zip(act, feed)), (len(feed), [a["title"] for a in act]))
        admin_today = sum(1 for a in act if a["kind"] == "admin" and a["date"] == today)
        check("กิจกรรมล่าสุด: มีเหตุการณ์ไม่ระบุตัว (ผู้ใช้ใหม่ … คน) เว้นแต่การแก้ของแอดมินวันนี้เต็ม 8 รายการ",
              admin_today >= 8 or any("ผู้ใช้ใหม่" in f for f in feed), (admin_today, feed[:3]))
        body = page.inner_text("main")
        check("หน้าภาพรวม: ไม่มีอีเมล / username ของผู้ใช้ / คะแนนรายคน", "@" not in body and f"AdmPop00{R}" not in body)
        check("สถานะข้อมูล: อ่านอย่างเดียว (ไม่มีปุ่ม/ช่องกรอก)", page.locator("#data-status button, #data-status input").count() == 0
              and page.locator("#data-status .tile").count() >= 5)
        check("แนวโน้มการใช้งาน: ตัวเลขจริงทุกจุด (ไม่มีแถบ 'น้อยกว่า 5' / จุดกลวง)",
              page.locator(".trend .band").count() == 0 and page.locator(".trend circle.hollow").count() == 0)
        changes = page.locator(".stat .stat-change").all_inner_texts()
        check("% เทียบช่วงก่อน: แสดง % จริง (ไม่มี Infinity / NaN)",
              all("Infinity" not in c and "NaN" not in c for c in changes) and "%" in changes[1], changes)
        page.screenshot(path=os.path.join(SHOTS, "overview_seeded_1440.png"), full_page=True)

        # ช่วงก่อนหน้าอยู่ก่อนระบบมีข้อมูล (มิ.ย.–ส.ค. 2026) → ช่วงก่อนเป็น 0 → "ใหม่" แทนการหารด้วย 0
        today = sql("SELECT (now() AT TIME ZONE 'Asia/Bangkok')::date")
        page.click(".range-btn")
        page.fill(".range-pop input[name=from]", "2026-08-20")
        page.fill(".range-pop input[name=to]", today)
        page.click(".range-pop .apply")
        page.wait_for_load_state("networkidle")
        page.wait_for_timeout(500)
        changes = page.locator(".stat .stat-change").all_inner_texts()
        check("% เทียบช่วงก่อน: ช่วงก่อนเป็น 0 → 'ใหม่' (ไม่หารด้วย 0)",
              all("ใหม่" in c for c in changes[:3]) and all("%" not in c for c in changes[:3]), changes)
        page.click(".range-btn")
        page.locator(".preset", has_text="7 วันล่าสุด").click()
        page.wait_for_load_state("networkidle")

        # ช่วงที่มีข้อมูลน้อย (2025-03): ตัวนับการใช้งานยังเป็นตัวเลขจริง, คะแนนเฉลี่ย = น้อยกว่า 5
        page.click(".range-btn")
        page.fill(".range-pop input[name=from]", "2025-03-01")
        page.fill(".range-pop input[name=to]", "2025-03-07")
        page.click(".range-pop .apply")
        page.wait_for_load_state("networkidle")
        page.wait_for_timeout(500)
        vals = {k: page.inner_text(f".stat[data-key={k}] .stat-value").strip() for k in ("users", "analyses", "recommendations", "score")}
        check("ข้อมูลน้อย: ผู้ใช้ / วิเคราะห์ / แนะนำ = ตัวเลขจริง (0)", vals["users"] == "0" and vals["analyses"] == "0"
              and vals["recommendations"] == "0", vals)
        check("ข้อมูลน้อย: คะแนนเฉลี่ย = 'น้อยกว่า 5'", "น้อยกว่า 5" in vals["score"], vals["score"])
        check("ข้อมูลน้อย: สัดส่วนเพศยังใช้กติกา 'น้อยกว่า 5'", any("น้อยกว่า 5" in t for t in page.locator(".slices li").all_inner_texts()))
        page.click(".range-btn")
        page.locator(".preset", has_text="7 วันล่าสุด").click()
        page.wait_for_load_state("networkidle")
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
            page.wait_for_load_state("networkidle")
            page.wait_for_timeout(1500)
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

    # ---------- ภาพรวมการวิเคราะห์ (/admin/analysis) ----------
    if want("analysis"):
        seed_population()
        ctx = b.new_context(viewport={"width": 1440, "height": 900})
        page = ctx.new_page()
        login(page, ADMIN)
        page.goto(f"{BASE}/admin/analysis", wait_until="domcontentloaded")
        page.wait_for_selector(".summary .num")
        page.click(".range-btn")
        page.locator(".preset", has_text="7 วันล่าสุด").click()
        page.wait_for_load_state("networkidle")
        page.wait_for_timeout(500)
        nums = page.locator(".summary .num").all_inner_texts()
        check("วิเคราะห์: การ์ดสรุป 3 ใบมีตัวเลข (ผู้ใช้ ≥ 5 คน)", len(nums) == 3 and all(n.strip()[0].isdigit() for n in nums), nums)
        areas = page.locator(".card:has-text('คะแนนเฉลี่ยแต่ละด้าน') .bars li").all_inner_texts()
        check("วิเคราะห์: คะแนนเฉลี่ย 4 ด้าน / 25", len(areas) == 4 and all("/ 25" in a for a in areas), areas)
        levels = page.locator(".card:has-text('สัดส่วนระดับคะแนน') .bars li").all_inner_texts()
        check("วิเคราะห์: ระดับคะแนน 4 ระดับ (มีป้ายข้อความ)", len(levels) == 4 and any("ดี" in l for l in levels), levels)
        missing = page.locator(".ranked li").all_inner_texts()
        check("วิเคราะห์: หมู่อาหารที่ขาด 5 หมู่ เรียงอันดับ", len(missing) == 5 and missing[0].startswith("1"), missing[:2])
        check("วิเคราะห์: กราฟแนวโน้มมีเส้น", (page.get_attribute(".trend path.line", "d") or "").startswith("M"))
        body = page.inner_text("main")
        check("วิเคราะห์: ไม่มีชื่อผู้ใช้ / อีเมล", "@" not in body and f"AdmPop00{R}" not in body)
        page.screenshot(path=os.path.join(SHOTS, "analysis_seeded_1440.png"), full_page=True)

        # ช่วงที่ไม่มีข้อมูล → น้อยกว่า 5 ทุกตัวเลข
        page.click(".range-btn")
        page.fill(".range-pop input[name=from]", "2025-03-01")
        page.fill(".range-pop input[name=to]", "2025-03-07")
        page.click(".range-pop .apply")
        page.wait_for_load_state("networkidle")
        page.wait_for_timeout(500)
        nums = page.locator(".summary .num").all_inner_texts()
        check("วิเคราะห์: ช่วงที่มีผู้ใช้ < 5 → 'น้อยกว่า 5' ทุกการ์ด", all("น้อยกว่า 5" in n for n in nums), nums)
        check("วิเคราะห์: ระดับคะแนนเป็นแถบลายทั้งหมด", page.locator(".fill.hatched").count() >= 4)
        page.click(".range-btn")
        page.locator(".preset", has_text="7 วันล่าสุด").click()
        ctx.close()

        ctx = b.new_context(viewport={"width": 390, "height": 844}, is_mobile=True, has_touch=True)
        page = ctx.new_page()
        login(page, ADMIN)
        page.goto(f"{BASE}/admin/analysis", wait_until="domcontentloaded")
        page.wait_for_selector(".summary .num")
        page.wait_for_load_state("networkidle")
        page.wait_for_timeout(400)
        check("390: วิเคราะห์ไม่มี scroll แนวนอน", no_hscroll(page))
        page.screenshot(path=os.path.join(SHOTS, "analysis_seeded_390.png"), full_page=True)
        ctx.close()

    # ---------- ข้อมูลอาหาร (/admin/menus) ----------
    if want("menus"):
        target = sql("""SELECT r.menu_id FROM recipe r WHERE r.cdn_image_url IS NOT NULL AND r.image_url IS NOT NULL
                        AND NOT EXISTS (SELECT 1 FROM recipe_override o WHERE o.menu_id = r.menu_id)
                        ORDER BY r.menu_id LIMIT 1""")
        auth = hdr(ADMIN)
        detail = lambda: requests.get(f"{API}/api/admin/menus/{target}", headers=auth).json()   # noqa: E731
        source_name = detail()["source"]["shortName"]
        requests.get(f"{MOCK_CLOUD}/__reset", params={"seed": f"kinrai/recipes/recipe_{target}"})
        png = os.path.join(SHOTS, "upload_test.png")
        from PIL import Image
        Image.new("RGB", (900, 700), (40, 140, 90)).save(png)
        ctx = b.new_context(viewport={"width": 1440, "height": 900})
        page = ctx.new_page()
        try:
            login(page, ADMIN)
            # ลิงก์จากกระดิ่ง: เมนูที่แนะนำแต่ไม่มีรูป
            page.goto(f"{BASE}/admin/menus?status=recommended&image=none", wait_until="domcontentloaded")
            page.wait_for_selector(".menus tbody tr")
            page.wait_for_load_state("networkidle")
            check("เมนู: ตัวกรองจาก URL (status=recommended, image=none)",
                  page.input_value("select[name=status]") == "recommended" and page.input_value("select[name=image]") == "none")
            badges = page.locator(".menus tbody tr").all_inner_texts()
            empty = len(badges) == 1 and "ไม่พบเมนู" in badges[0]   # ทุกเมนูที่แนะนำมีรูปแล้ว
            check("เมนู: ทุกแถวเป็น 'แนะนำอยู่' + 'ไม่มีรูป' (หรือไม่มีเลย)",
                  empty or all("แนะนำอยู่" in t and "ไม่มีรูป" in t for t in badges), len(badges))
            page.screenshot(path=os.path.join(SHOTS, "menus_filtered_1440.png"), full_page=True)

            page.goto(f"{BASE}/admin/menus", wait_until="domcontentloaded")
            page.wait_for_selector(".menus tbody tr")
            page.fill("input[name=q]", source_name)
            page.wait_for_timeout(900)
            page.wait_for_load_state("networkidle")
            check("เมนู: ค้นหาด้วยชื่อสั้นเจอเมนู", page.locator(".menus tbody tr", has_text=source_name).count() >= 1)
            page.locator(".menus tbody tr", has_text=source_name).first.locator(".name-btn").click()
            page.wait_for_selector(".panel .block")
            check("เมนู: กดแถว → แผงรายละเอียด (?menu=id)", f"menu={target}" in page.url)
            page.screenshot(path=os.path.join(SHOTS, "menu_detail_1440.png"))

            # ซ่อน: ไม่มีเหตุผล → เตือน; มีเหตุผล → ซ่อน + audit
            page.locator(".block", has_text="สถานะการแนะนำ").locator("button.btn").click()
            page.wait_for_timeout(300)
            check("ซ่อนเมนู: ไม่กรอกเหตุผล → ข้อความเตือน", "กรุณาระบุเหตุผล" in page.inner_text(".panel"))
            page.fill("textarea[name=vreason]", "ทดสอบ e2e ซ่อน")
            page.locator(".block", has_text="สถานะการแนะนำ").locator("button.btn").click()
            page.wait_for_selector(".panel .notice")
            d = detail()
            check("ซ่อนเมนู: สำเร็จ (hidden + แหล่ง 'ซ่อนโดยแอดมิน')", d["hidden"] and d["hiddenSources"][0]["key"] == "admin")
            check("ซ่อนเมนู: ดัชนี/ค้นหาไม่มีเมนูนี้", all(str(r.get("id")) != target for r in requests.get(
                f"{API}/api/recipes/search", params={"q": source_name}).json()))
            check("ซ่อนเมนู: บันทึก audit RECIPE_HIDE พร้อมเหตุผล",
                  sql(f"SELECT reason FROM admin_audit_log WHERE target_id = '{target}' AND action = 'RECIPE_HIDE'") == "ทดสอบ e2e ซ่อน")
            page.fill("textarea[name=vreason]", "ทดสอบ e2e เปิด")
            page.locator(".block", has_text="สถานะการแนะนำ").locator("button.btn").click()
            page.wait_for_timeout(600)
            check("เปิดเมนูกลับ: แนะนำได้อีก", not detail()["hidden"])

            # ชื่อสั้น
            new_name = f"ทดสอบชื่อ{R}"
            page.fill("input[name=shortName]", new_name)
            page.locator(".block", has_text="ชื่อสั้นและ tag").locator("button.btn").click()
            page.wait_for_timeout(700)
            check("แก้ชื่อสั้น: ค่าใหม่ + ต้นทางยังเห็น", detail()["effective"]["shortName"] == new_name
                  and detail()["source"]["shortName"] == source_name)
            pub = page.context.new_page()
            pub.goto(f"{BASE}/menu/{target}", wait_until="domcontentloaded")
            pub.wait_for_selector("h1")
            check("แก้ชื่อสั้น: หน้าเมนูสาธารณะแสดงชื่อใหม่", new_name in pub.inner_text("h1"), pub.inner_text("h1"))
            pub.close()

            # รูป + เครดิต (Cloudinary จำลอง)
            page.set_input_files(".panel input[type=file]", png)
            page.select_option("select[name=site]", "Unsplash")
            page.fill("input[name=url]", "https://unsplash.com/photos/e2e-test")
            page.fill("input[name=photographer]", "")   # ฟอร์มเติมเครดิตเดิมของรูปไว้ให้ — ล้างเพื่อทดสอบช่องที่ขาด
            page.click(".block:has-text('รูปและเครดิต') button.btn.primary")
            page.wait_for_selector(".panel .err", timeout=8000)
            check("อัปโหลดรูป: ไม่กรอกช่างภาพ → ข้อความใต้ช่อง + ยังไม่อัปโหลด",
                  "ช่างภาพ" in page.inner_text(".panel .err") and requests.get(f"{MOCK_CLOUD}/__state").json()["calls"] == [])
            page.fill("input[name=photographer]", "E2E Photographer")
            page.click(".block:has-text('รูปและเครดิต') button.btn.primary")
            page.wait_for_selector(".panel .notice")
            d = detail()
            calls = requests.get(f"{MOCK_CLOUD}/__state").json()["calls"]
            check("อัปโหลดรูป: เก็บสำเนารูปต้นทาง (rename → _source) แล้วอัปโหลดทับ recipe_{id}",
                  [c["action"] for c in calls] == ["rename", "upload"] and calls[0]["to"].endswith("_source"), calls)
            check("อัปโหลดรูป: รูปที่ใช้ = รูปใหม่, เครดิต Unsplash", "localhost:11502" in (d["effective"]["imageUrl"] or "")
                  and d["effective"]["credit"]["photographer"] == "E2E Photographer")
            check("อัปโหลดรูป: ตาราง recipe ไม่ถูกแก้ (ชั้นทับเท่านั้น)",
                  "res.cloudinary.com" in sql(f"SELECT cdn_image_url FROM recipe WHERE menu_id = '{target}'"))
            if MANIFEST:
                text = open(MANIFEST, encoding="utf-8").read()
                check("อัปโหลดรูป: manifest มีแถว admin:upload_test.png", f"{target},admin:upload_test.png" in text)
            page.screenshot(path=os.path.join(SHOTS, "menu_detail_uploaded_1440.png"))

            # ย้อนทั้งหมด
            for cb in page.locator(".block:has-text('ย้อนกลับเป็นค่าต้นทาง') input[type=checkbox]").all():
                cb.check()
            page.click(".block:has-text('ย้อนกลับเป็นค่าต้นทาง') button.btn.danger")
            page.wait_for_selector("app-confirm-dialog button", timeout=5000)
            page.locator("app-confirm-dialog button", has_text="ย้อนกลับ").click()
            page.wait_for_timeout(800)
            d = detail()
            calls = requests.get(f"{MOCK_CLOUD}/__state").json()["calls"]
            check("ย้อนกลับ: ชื่อ/รูปเป็นต้นทาง, ไม่เหลือชั้นทับ", d["override"] is None and d["effective"]["shortName"] == source_name)
            check("ย้อนกลับ: คืนรูปต้นทางบน Cloudinary (rename _source → recipe_{id})",
                  calls[-1]["action"] == "rename" and calls[-1]["from"].endswith("_source"), calls[-1:])
            if MANIFEST:
                check("ย้อนกลับ: manifest ไม่มีแถวของรูปแอดมินแล้ว", "admin:upload_test.png" not in open(MANIFEST, encoding="utf-8").read())
            actions = sql(f"SELECT string_agg(action, ',' ORDER BY id) FROM admin_audit_log WHERE target_id = '{target}'")
            check("audit log ครบทุกการแก้ (ซ่อน เปิด แก้ชื่อ รูป ย้อน)",
                  actions == "RECIPE_HIDE,RECIPE_UNHIDE,RECIPE_EDIT,RECIPE_IMAGE,RECIPE_REVERT", actions)
        finally:
            # เผื่อล้มกลางทาง: ย้อนผ่าน API (backend โหลดชั้นทับใหม่เอง)
            if requests.get(f"{API}/api/admin/menus/{target}", headers=auth).json().get("override"):
                requests.post(f"{API}/api/admin/menus/{target}/revert", headers=auth, json={"reason": "e2e cleanup"})
            ctx.close()

        ctx = b.new_context(viewport={"width": 390, "height": 844}, is_mobile=True, has_touch=True)
        page = ctx.new_page()
        login(page, ADMIN)
        page.goto(f"{BASE}/admin/menus?menu={target}", wait_until="domcontentloaded")
        page.wait_for_selector(".panel .block")
        page.wait_for_load_state("networkidle")
        box = page.locator(".panel").bounding_box()
        check("390: แผงรายละเอียดเต็มจอ", box["width"] >= 389 and no_hscroll(page), box["width"])
        page.screenshot(path=os.path.join(SHOTS, "menu_detail_390.png"))
        page.keyboard.press("Escape")
        page.wait_for_timeout(300)
        check("390: Esc ปิดแผง", page.locator(".panel").count() == 0)
        ctx.close()

    # ---------- ผู้ใช้ (/admin/users) ----------
    if want("users"):
        victim = f"AdmVictim{R}"
        reg = register(victim)
        victim_refresh = reg["refreshToken"]
        victim_access = reg["accessToken"]
        ctx = b.new_context(viewport={"width": 1440, "height": 900})
        page = ctx.new_page()
        login(page, ADMIN)
        page.goto(f"{BASE}/admin/users", wait_until="domcontentloaded")
        page.wait_for_selector(".users tbody tr")
        page.fill("input[name=q]", victim)
        page.wait_for_timeout(900)
        page.wait_for_load_state("networkidle")
        rows = page.locator(".users tbody tr")
        text = rows.first.inner_text()
        check("ผู้ใช้: ค้นหาด้วย username เจอ 1 แถว", rows.count() == 1 and victim in text, rows.count())
        check("ผู้ใช้: อีเมลปิดบางส่วน (ad***@example.com)", f"{victim.lower()[:2]}***@example.com" in text
              and f"{victim.lower()}@" not in page.inner_text("main"), text)
        page.fill("input[name=q]", ADMIN)
        page.wait_for_timeout(900)
        page.wait_for_load_state("networkidle")
        self_row = page.locator(".users tbody tr", has_text="(คุณ)")
        check("ผู้ใช้: แถวของตัวเอง — ปุ่มระงับกดไม่ได้", self_row.count() == 1
              and self_row.locator("button", has_text="ระงับ").is_disabled())

        page.fill("input[name=q]", victim)
        page.wait_for_timeout(900)
        page.wait_for_load_state("networkidle")
        page.locator(".users tbody tr button", has_text="ระงับ").click()
        page.wait_for_selector(".modal")
        page.locator(".modal button", has_text="ระงับบัญชี").click()
        page.wait_for_timeout(300)
        check("ระงับ: ไม่กรอกเหตุผล → เตือน", "กรุณาระบุเหตุผล" in page.inner_text(".modal"))
        page.fill(".modal textarea", "ทดสอบ e2e ระงับ")
        page.screenshot(path=os.path.join(SHOTS, "users_suspend_modal_1440.png"))
        page.locator(".modal button", has_text="ระงับบัญชี").click()
        page.wait_for_selector(".notice")
        page.wait_for_timeout(400)
        check("ระงับ: แถวเป็น 'ถูกระงับ'", "ถูกระงับ" in page.locator(".users tbody tr").first.inner_text())
        check("ระงับ: access token เดิม → 401", requests.get(f"{API}/api/users/me",
              headers={"Authorization": f"Bearer {victim_access}"}).status_code == 401)
        check("ระงับ: refresh token → 401", requests.post(f"{API}/api/auth/refresh",
              json={"refreshToken": victim_refresh}).status_code == 401)
        vctx = b.new_context(viewport={"width": 1440, "height": 900})
        vp = vctx.new_page()
        vp.goto(f"{BASE}/login", wait_until="domcontentloaded")
        fill_login(vp, victim, PW)
        vp.wait_for_timeout(1500)
        check("ระงับ: login ผ่านหน้าเว็บไม่ได้ + ข้อความแจ้ง", "/login" in vp.url and "ระงับ" in vp.inner_text("body"), vp.url)
        vctx.close()

        page.locator(".users tbody tr button", has_text="เปิดบัญชี").click()
        page.fill(".modal textarea", "ทดสอบ e2e เปิดบัญชี")
        page.locator(".modal button", has_text="ยืนยัน").click()
        page.wait_for_timeout(800)
        check("เปิดบัญชี: login ได้อีก", requests.post(f"{API}/api/auth/login",
              json={"username": victim, "password": PW}).status_code == 200)

        page.locator(".users tbody tr button", has_text="เปลี่ยน role").click()
        page.select_option(".modal select[name=newRole]", "ADMIN")
        page.fill(".modal textarea", "ทดสอบ e2e role")
        page.locator(".modal button", has_text="ยืนยัน").click()
        page.wait_for_timeout(800)
        check("เปลี่ยน role → ADMIN: เข้า /api/admin/me ได้ทันที",
              requests.get(f"{API}/api/admin/me", headers=hdr(victim)).status_code == 200)
        page.locator(".users tbody tr button", has_text="เปลี่ยน role").click()
        page.select_option(".modal select[name=newRole]", "USER")
        page.fill(".modal textarea", "คืน role")
        page.locator(".modal button", has_text="ยืนยัน").click()
        page.wait_for_timeout(800)
        check("เปลี่ยน role → USER: 403 ทันที", requests.get(f"{API}/api/admin/me", headers=hdr(victim)).status_code == 403)
        uid = sql(f"SELECT id FROM users WHERE username = '{victim}'")
        actions = sql(f"SELECT string_agg(action, ',' ORDER BY id) FROM admin_audit_log WHERE target_type = 'USER' AND target_id = '{uid}'")
        check("audit log ผู้ใช้ครบ (ระงับ เปิด role×2)",
              actions == "USER_SUSPEND,USER_UNSUSPEND,USER_ROLE_CHANGE,USER_ROLE_CHANGE", actions)
        body = requests.get(f"{API}/api/admin/users", headers=hdr(ADMIN), params={"size": 100}).text
        check("API ผู้ใช้: ไม่มีรหัสผ่าน / ข้อมูลสุขภาพ / อีเมลเต็มของบัญชีทดสอบ",
              "password" not in body.lower() and "weight" not in body and f"{victim.lower()}@" not in body)
        ctx.close()

    # ---------- ตั้งค่า (/admin/settings) ----------
    if want("settings"):
        auth = hdr(ADMIN)
        guest = requests.Session()
        ctx = b.new_context(viewport={"width": 1440, "height": 900})
        page = ctx.new_page()
        try:
            login(page, ADMIN)
            page.goto(f"{BASE}/admin/settings", wait_until="domcontentloaded")
            page.wait_for_selector(".row input.num")
            check("ตั้งค่า: โควตา 4 ช่อง + สวิตช์ + ประเภท", page.locator("input.num").count() == 4
                  and page.locator(".switch input").count() == 1 and page.locator(".cats input").count() >= 4)
            check("ตั้งค่า: ไฟล์กฎแสดงอย่างเดียว (ไม่มีช่องแก้)", page.locator("details.file").count() == 2
                  and page.locator("details.file textarea, details.file input").count() == 0)
            sel = "input[id='set-random.guest-daily-limit']"
            page.fill(sel, "0")
            page.click(".buttons .btn.primary")
            page.wait_for_selector(".row .err")
            err_text = page.inner_text(".row .err")
            stored = sql("SELECT count(*) FROM app_setting WHERE key = 'random.guest-daily-limit'")
            check("ตั้งค่า: ค่าผิดช่วง (0) → ข้อความใต้ช่อง + ไม่บันทึก", "1–100" in err_text and stored == "0", (err_text, stored))
            page.fill(sel, "3")
            page.fill("input[name=reason]", "ทดสอบ e2e โควตา")
            page.click(".buttons .btn.primary")
            page.wait_for_selector(".notice")
            q = guest.get(f"{API}/api/recommend/random/quota").json()
            check("ตั้งค่า: โควตา guest = 3 มีผลทันที (ไม่ restart)", q.get("limit") == 3, q)
            check("ตั้งค่า: audit SETTING_UPDATE ค่าก่อน/หลัง", sql(
                "SELECT after->>'value' FROM admin_audit_log WHERE target_id = 'random.guest-daily-limit' "
                "AND action = 'SETTING_UPDATE' ORDER BY id DESC LIMIT 1") == "3")
            page.screenshot(path=os.path.join(SHOTS, "settings_changed_1440.png"), full_page=True)
            page.click(".buttons .btn.danger")
            page.locator("app-confirm-dialog button", has_text="คืนค่าเริ่มต้น").click()
            page.wait_for_timeout(800)
            q = guest.get(f"{API}/api/recommend/random/quota").json()
            check("ตั้งค่า: คืนค่าเริ่มต้นทั้งหมด → โควตา guest กลับเป็นค่าใน application.yml", q.get("limit") == 1, q)
        finally:
            v = requests.get(f"{API}/api/admin/settings", headers=auth).json()
            if any(x["overridden"] for x in v["settings"]):
                requests.post(f"{API}/api/admin/settings/reset", headers=auth, json={"reason": "e2e cleanup"})
            ctx.close()

    # ---------- ประวัติการแก้ไข (/admin/audit) ----------
    if want("audit"):
        auth = hdr(ADMIN)
        mid = sql("""SELECT r.menu_id FROM recipe r WHERE r.image_url IS NOT NULL
                     AND NOT EXISTS (SELECT 1 FROM recipe_override o WHERE o.menu_id = r.menu_id) ORDER BY r.menu_id DESC LIMIT 1""")
        try:
            requests.put(f"{API}/api/admin/menus/{mid}/visibility", headers=auth, json={"action": "hide", "reason": "e2e audit ซ่อน"})
            requests.put(f"{API}/api/admin/menus/{mid}/visibility", headers=auth, json={"action": "show", "reason": "e2e audit เปิด"})
            uid = sql(f"SELECT id FROM users WHERE username = '{USER}'")
            requests.put(f"{API}/api/admin/users/{uid}/role", headers=auth, json={"role": "ADMIN", "reason": "e2e audit role"})
            requests.put(f"{API}/api/admin/users/{uid}/role", headers=auth, json={"role": "USER", "reason": "e2e audit role คืน"})
            ctx = b.new_context(viewport={"width": 1440, "height": 900})
            page = ctx.new_page()
            login(page, ADMIN)
            page.goto(f"{BASE}/admin/audit", wait_until="domcontentloaded")
            page.wait_for_selector(".log .entry")
            page.wait_for_load_state("networkidle")
            texts = page.locator(".log .entry").all_inner_texts()
            check("ประวัติ: รายการล่าสุดมาก่อน (เปลี่ยน role ผู้ใช้)", "เปลี่ยน role ผู้ใช้" in texts[0] and USER in texts[0], texts[:2])
            check("ประวัติ: แสดงชื่อแอดมิน + เหตุผล", ADMIN in texts[0] and "e2e audit role คืน" in page.inner_text(".log > li >> nth=0"))
            page.select_option("select[name=type]", "RECIPE")
            page.wait_for_load_state("networkidle")
            page.wait_for_timeout(400)
            types = page.locator(".log .type").all_inner_texts()
            check("ประวัติ: กรองประเภท 'เมนู'", types and all(t == "เมนู" for t in types), types[:3])
            page.locator(".log .entry").first.click()
            page.wait_for_selector(".diff")
            diff = page.inner_text(".diff")
            check("ประวัติ: กดรายการ → ค่าก่อน / หลัง", "ก่อน" in diff and "หลัง" in diff and "ซ่อน" in diff, diff[:80])
            page.screenshot(path=os.path.join(SHOTS, "audit_diff_1440.png"), full_page=True)
            page.locator(".diff a", has_text="เปิดเมนูนี้").click()
            page.wait_for_url("**/admin/menus?menu=**")
            check("ประวัติ: ลิงก์ไปแผงแก้ไขเมนู", f"menu={mid}" in page.url)
            page.goto(f"{BASE}/admin/audit", wait_until="domcontentloaded")
            page.wait_for_selector(".filters select[name=admin]")
            page.select_option("select[name=admin]", "script")
            page.wait_for_load_state("networkidle")
            page.wait_for_timeout(400)
            whos = page.locator(".log .who").all_inner_texts()
            check("ประวัติ: กรองแอดมิน = สคริปต์ของระบบ", all(w == "สคริปต์ของระบบ" for w in whos), whos[:3])
            ctx.close()
        finally:
            if requests.get(f"{API}/api/admin/menus/{mid}", headers=auth).json().get("override"):
                requests.post(f"{API}/api/admin/menus/{mid}/revert", headers=auth, json={"reason": "e2e cleanup"})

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
    for path in ["/api/admin/me", "/api/admin/notifications", "/api/admin/data-status", "/api/admin/overview", "/api/admin/menus",
                 "/api/admin/users", "/api/admin/analysis",
                 "/api/admin/settings", "/api/admin/audit"]:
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
