"""Playwright: app-menu-image (สวิตช์ environment.loadExternalMenuImages=false → ไม่โหลดรูป aroifin.com) (ภาพสำรองเมื่อรูปเมนูโหลดไม่ได้) + การ์ดหน้าแรก (ชื่อสั้น, ไม่แสดง 0 กิโลแคลอรี่).
ไม่ยิง aroifin.com: stub_images ตอบรูปทดสอบในเครื่อง; จำลองบล็อก SG-Captcha ด้วย 202 text/html. ต้องเปิด 8082 + 4300."""
import e2e_config
import os, re, sys
from playwright.sync_api import sync_playwright
import stub_images

BASE = e2e_config.BASE
S = e2e_config.OUT
SHOTS = os.path.join(S, "shots_menu_image"); os.makedirs(SHOTS, exist_ok=True)
TOMYUM = "1d4b56dd-3706-4d01-8e1e-db97861fe4db"
CHECK_HOME_TEXT = "--home-text" in sys.argv     # ข้อ 3: ชื่อสั้น + ไม่มี "0 กิโลแคลอรี่"
results = []


def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


CAPTCHA = lambda r: r.fulfill(status=202, content_type="text/html",
                              body='<html><head><meta http-equiv="refresh" content="0;/.well-known/sgcaptcha/"></head></html>')


def as_aroifin(ctx, first=None):
    """ตั้งแต่ V18 API ให้แต่รูปของเรา (Cloudinary) หรือ null — ชุดนี้ทดสอบภาพสำรองของรูป aroifin จึงแก้คำตอบ /api/recipes
    (หน้าแรก + รายละเอียด TOMYUM) ให้ทุกรูปเป็น URL aroifin; first = URL ของการ์ดใบแรก (ทดสอบรูปโดเมนอื่น)"""
    def lst(route):
        resp = route.fetch(); data = resp.json()
        for i, it in enumerate(data.get("content") or []):
            it["imageUrl"] = first if (i == 0 and first) else f"https://aroifin.com/wp-content/uploads/e2e-{i}.jpg"
        route.fulfill(response=resp, json=data)

    def detail(route):
        resp = route.fetch(); data = resp.json()
        data["imageUrl"] = "https://aroifin.com/wp-content/uploads/e2e-detail.jpg"
        route.fulfill(response=resp, json=data)

    ctx.route(re.compile(r".*/api/recipes\?.*"), lst)
    ctx.route(re.compile(r".*/api/recipes/" + TOMYUM + r"(\?.*)?$"), detail)
    return ctx


def home(page):
    page.goto(f"{BASE}/home")
    page.wait_for_selector(".menu-card", timeout=20000)
    page.locator(".menu-grid").scroll_into_view_if_needed()
    page.wait_for_load_state("networkidle"); page.wait_for_timeout(500)
    return page.evaluate("""() => [...document.querySelectorAll('.menu-card')].map(c => {
        const img = c.querySelector('app-menu-image img'), fb = c.querySelector('app-menu-image .fallback');
        const box = c.querySelector('app-menu-image').getBoundingClientRect();
        return { img: !!img, loaded: !!(img && img.complete && img.naturalWidth > 0), fb: !!fb,
                 fbLabel: fb && fb.getAttribute('aria-label'), w: Math.round(box.width), h: Math.round(box.height),
                 text: c.innerText.replace(/\\s+/g, ' ').trim(), name: c.querySelector('.menu-name').textContent.trim(),
                 cal: c.querySelector('.menu-cal') ? c.querySelector('.menu-cal').textContent.trim() : null };
    })""")


with sync_playwright() as p:
    b = p.chromium.launch()

    # --- environment.loadExternalMenuImages = false: ไม่ขอรูปจาก aroifin.com เลย → ภาพสำรองทันที ---
    ctx = as_aroifin(b.new_context(viewport={"width": 1440, "height": 900}))
    page = ctx.new_page()
    aroifin_reqs = []
    page.on("request", lambda r: aroifin_reqs.append(r.url) if stub_images.AROIFIN.match(r.url) else None)
    cards = home(page)
    check("หน้าแรก: สวิตช์ปิด → ภาพสำรองทุกการ์ด (ไม่มี <img>)", cards and all(c["fb"] and not c["img"] for c in cards), len(cards))
    page.goto(f"{BASE}/menu/{TOMYUM}"); page.wait_for_selector(".hero-img", timeout=20000); page.wait_for_timeout(800)
    check("รายละเอียดเมนู: สวิตช์ปิด → รูปหลักเป็นภาพสำรอง", page.locator(".hero-img app-menu-image .fallback").count() == 1)
    check("สวิตช์ปิด → ไม่มีคำขอไป aroifin.com เลย (หน้าแรก + รายละเอียด)", not aroifin_reqs and not stub_images.blocked, aroifin_reqs[:2])
    ctx.close()
    try:
        import requests; requests.get("https://aroifin.com/")
        check("requests ไป aroifin.com ถูกห้าม", False)
    except RuntimeError:
        check("requests ไป aroifin.com ถูกห้าม", True)

    # --- รูปจากโดเมนอื่น (Cloudinary) ยังโหลดตามปกติ: แก้ imageUrl ใน /api/recipes ใบแรก ---
    CLOUD = "https://res.cloudinary.com/kinrai-test/image/upload/v1/menu-test.png"
    ctx = b.new_context(viewport={"width": 1440, "height": 900})
    ctx.route(CLOUD, lambda r: r.fulfill(status=200, content_type="image/png", body=stub_images.PNG))
    as_aroifin(ctx, first=CLOUD)
    page = ctx.new_page()
    cards = home(page)
    check("รูปโดเมนอื่น (Cloudinary) โหลดปกติ แม้สวิตช์ปิด", cards and cards[0]["img"] and cards[0]["loaded"] and not cards[0]["fb"]
          and all(c["fb"] for c in cards[1:]), [(c["img"], c["fb"]) for c in cards[:3]])
    if CHECK_HOME_TEXT:
        check("หน้าแรก: ชื่อสั้น (ไม่มี 'วิธีทำ' นำหน้า)", all(not c["name"].startswith("วิธีทำ") for c in cards), [c["name"] for c in cards[:3]])
        check("หน้าแรก: ไม่มี '0 กิโลแคลอรี่' (ไม่มีข้อมูล → ซ่อน)", all(c["cal"] is None and "กิโลแคลอรี่" not in c["text"] for c in cards))
    ctx.close()

    # --- จำลองบล็อก SG-Captcha: aroifin ตอบ 202 HTML แทนรูป ---
    for w, h in ((1440, 900), (390, 844)):
        ctx = b.new_context(viewport={"width": w, "height": h})
        as_aroifin(ctx).route(stub_images.AROIFIN, CAPTCHA)
        page = ctx.new_page()
        cards = home(page)
        check(f"{w}px หน้าแรก: รูปเสีย → ภาพสำรองทุกใบ, ไม่มี <img> เสีย", cards and all(c["fb"] and not c["img"] for c in cards), len(cards))
        check(f"{w}px หน้าแรก: ภาพสำรองขนาดเท่ากรอบรูปเดิม (ไม่ยุบ)", all(c["w"] > 80 and c["h"] > 60 for c in cards), {(c["w"], c["h"]) for c in cards})
        check(f"{w}px หน้าแรก: ไม่มีข้อความ alt ยาวโผล่ในการ์ด (ชื่อเมนูปรากฏครั้งเดียว)",
              all(c["text"].count(c["name"]) == 1 for c in cards))
        check(f"{w}px ภาพสำรองมี aria-label", all(c["fbLabel"] and c["fbLabel"].endswith("(ไม่มีรูป)") for c in cards))
        page.screenshot(path=os.path.join(SHOTS, f"home_blocked_{w}.png"))
        page.goto(f"{BASE}/menu/{TOMYUM}"); page.wait_for_selector(".hero-img", timeout=20000); page.wait_for_timeout(800)
        hero = page.locator(".hero-img app-menu-image")
        check(f"{w}px รายละเอียดเมนู: รูปหลักเสีย → ภาพสำรองในวงกลม", hero.locator(".fallback").count() == 1 and hero.locator("img").count() == 0)
        page.locator(".hero").screenshot(path=os.path.join(SHOTS, f"detail_blocked_{w}.png"))
        ctx.close()
    b.close()

print("\n".join(results))
n = sum(r.startswith("PASS") for r in results); t = sum(r.startswith(("PASS", "FAIL")) for r in results)
print(f"{n}/{t} passed")
raise SystemExit(0 if n == t else 1)
