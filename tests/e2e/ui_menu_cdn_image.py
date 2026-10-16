"""Playwright: รูปเมนูของเราจาก Cloudinary (V18 recipe.cdn_image_url) + เครดิต ในหน้ารายละเอียดเมนู.

ค่าเริ่มต้น: ใส่ cdn_image_url / image_credit ให้ 1 เมนูชั่วคราว (คืนค่าเดิมตอนจบ) และตอบคำขอ res.cloudinary.com ด้วยรูปทดสอบในเครื่อง
--real <id,id,...>: ตรวจเมนูที่อัปโหลดรูปจริงแล้ว (ไม่แก้ DB, โหลดรูปจาก Cloudinary จริง) — ใช้ตอนทดลองสคริปต์อัปโหลด

ตรวจ: รูปหลักมาจาก Cloudinary (w_1200,f_auto,q_auto) + โหลดได้, "ภาพโดย … จาก …" ลิงก์ไปหน้ารูป (แท็บใหม่), "สูตรอาหารจาก aroifin.com"
ลิงก์ไป source_url ทุกเมนู, เมนูที่ไม่มีรูปของเรา → ภาพสำรอง + ไม่มีเครดิตรูป, การ์ดค้นหาใช้ขนาด w_600, ไม่มีคำขอไป aroifin.com.
ต้องเปิด backend 8082 + frontend 4300."""
import e2e_config
import os, subprocess, sys
import requests
from playwright.sync_api import sync_playwright
import stub_images

BASE, API = e2e_config.BASE, e2e_config.API
SHOTS = e2e_config.shots("shots_menu_cdn_image")
REAL = sys.argv[sys.argv.index("--real") + 1].split(",") if "--real" in sys.argv else None
CDN = "https://res.cloudinary.com/demo/image/upload/v1760000000/kinrai/recipes/recipe_e2e.webp"
CREDIT = '{"site": "Unsplash", "photographer": "E2E Photographer", "url": "https://unsplash.com/photos/e2e-test"}'
results = []


def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


def sql(q):
    out = subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec", "-tA",
                          "-v", "ON_ERROR_STOP=1"], input=q, capture_output=True, text=True, encoding="utf-8")
    if out.returncode:
        raise RuntimeError(out.stderr)
    return out.stdout.strip()


def detail(page, mid):
    page.goto(f"{BASE}/menu/{mid}", wait_until="domcontentloaded")
    page.wait_for_selector("h1.name", timeout=20000)
    page.wait_for_load_state("networkidle"); page.wait_for_timeout(400)
    return page.evaluate("""() => {
      const img = document.querySelector('.hero-img app-menu-image img'), fb = document.querySelector('.hero-img app-menu-image .fallback');
      const ic = document.querySelector('.img-credit a'), rc = document.querySelector('.recipe-credit a');
      const steps = document.querySelector('[aria-labelledby=step-title]');
      return { src: img ? img.currentSrc || img.src : null, loaded: !!(img && img.complete && img.naturalWidth > 0), fallback: !!fb,
               credit: ic ? { text: ic.textContent.trim(), href: ic.href, target: ic.target, rel: ic.rel } : null,
               recipe: rc ? { text: rc.textContent.trim(), href: rc.href, target: rc.target, rel: rc.rel } : null,
               recipeAfterSteps: !!(rc && steps && (steps.compareDocumentPosition(rc) & Node.DOCUMENT_POSITION_FOLLOWING)),
               creditBeforeName: !!(ic && (ic.compareDocumentPosition(document.querySelector('h1.name')) & Node.DOCUMENT_POSITION_FOLLOWING)) };
    }""")


def source_url(mid):
    return requests.get(f"{API}/api/recipes/{mid}", timeout=20).json().get("sourceUrl")


if REAL:
    with_ids = REAL
    saved = None
else:
    with_ids = [sql("SELECT menu_id FROM recipe WHERE cdn_image_url IS NULL AND menu_name LIKE '%ต้มยำ%' ORDER BY menu_id LIMIT 1")]
    saved = sql(f"SELECT coalesce(cdn_image_url,'') || '|' || coalesce(image_credit::text,'') FROM recipe WHERE menu_id = '{with_ids[0]}'")
    sql(f"UPDATE recipe SET cdn_image_url = '{CDN}', image_credit = '{CREDIT}'::jsonb WHERE menu_id = '{with_ids[0]}'")
without = sql("SELECT menu_id FROM recipe WHERE cdn_image_url IS NULL AND source_url LIKE 'https://aroifin.com/%' ORDER BY menu_id LIMIT 1")

try:
    with sync_playwright() as p:
        b = p.chromium.launch()
        for w, h in ((1440, 900), (390, 844)):
            ctx = b.new_context(viewport={"width": w, "height": h})
            if not REAL:
                ctx.route("https://res.cloudinary.com/**", lambda r: r.fulfill(status=200, content_type="image/png", body=stub_images.PNG))
            aroifin = []
            ctx.on("request", lambda r: aroifin.append(r.url) if stub_images.AROIFIN.match(r.url) else None)
            page = ctx.new_page()
            for mid in with_ids:
                api = requests.get(f"{API}/api/recipes/{mid}", timeout=20).json()
                cred = api.get("imageCredit") or {}
                d = detail(page, mid)
                check(f"{w} {mid[:8]}: รูปหลักจาก Cloudinary ขนาดรูปหลัก (w_1200,f_auto,q_auto) + โหลดได้",
                      (d["src"] or "").startswith("https://res.cloudinary.com/") and "/c_limit,w_1200,f_auto,q_auto/" in d["src"]
                      and d["loaded"] and not d["fallback"], d["src"])
                check(f"{w} {mid[:8]}: เครดิตรูป 'ภาพโดย … จาก …' ลิงก์หน้ารูป แท็บใหม่ อยู่ใต้รูปก่อนชื่อเมนู",
                      d["credit"] is not None and d["credit"]["text"] == f"ภาพโดย {cred.get('photographer')} จาก {cred.get('site')}"
                      and d["credit"]["href"] == cred.get("url") and d["credit"]["target"] == "_blank"
                      and "noopener" in d["credit"]["rel"] and d["creditBeforeName"], d["credit"])
                check(f"{w} {mid[:8]}: 'สูตรอาหารจาก aroifin.com' ลิงก์ source_url แท็บใหม่ ใต้วิธีทำ",
                      d["recipe"] is not None and d["recipe"]["text"] == "สูตรอาหารจาก aroifin.com" and d["recipe"]["href"] == source_url(mid)
                      and d["recipe"]["target"] == "_blank" and d["recipeAfterSteps"], d["recipe"])
                page.screenshot(path=os.path.join(SHOTS, f"with_image_{mid[:8]}_{w}.png"), full_page=True)
            d = detail(page, without)
            check(f"{w} ไม่มีรูปของเรา: ภาพสำรอง + ไม่มีเครดิตรูป", d["src"] is None and d["fallback"] and d["credit"] is None, d)
            check(f"{w} ไม่มีรูปของเรา: ยังมีเครดิตสูตร aroifin.com", d["recipe"] is not None and d["recipe"]["href"] == source_url(without))
            page.screenshot(path=os.path.join(SHOTS, f"no_image_{w}.png"))
            check(f"{w}: ไม่มีคำขอไป aroifin.com", aroifin == [], aroifin[:3])
            ctx.close()
        if not REAL:   # เครดิตแบบอื่น: รูป AI (ชื่อเครื่องมือ ไม่มีลิงก์), เว็บรูปอื่น + ใบอนุญาต (มี/ไม่มีชื่อช่างภาพ)
            cases = [
                ('{"site": "Canva", "ai": true}', "ภาพสร้างด้วย AI (Canva)", []),
                ('{"site": "PxHere", "url": "https://pxhere.com/th/photo/1", "license": "CC0"}', "ภาพจาก PxHere (CC0)",
                 ["https://pxhere.com/th/photo/1"]),
                # CC BY / CC BY-SA: ชื่อเว็บลิงก์หน้ารูป + ชื่อใบอนุญาตลิงก์หน้าใบอนุญาตตามเวอร์ชัน + บอกว่าดัดแปลง
                ('{"site": "Flickr", "url": "https://www.flickr.com/photos/x/1", "license": "CC BY 2.0", "photographer": "Ann"}',
                 "ภาพโดย Ann จาก Flickr ใบอนุญาต CC BY 2.0 (ครอปและย่อขนาด)",
                 ["https://www.flickr.com/photos/x/1", "https://creativecommons.org/licenses/by/2.0/"]),
                ('{"site": "Wikimedia Commons", "url": "https://commons.wikimedia.org/wiki/File:x.jpg", "license": "CC BY-SA 4.0", '
                 '"photographer": "Bo"}',
                 "ภาพโดย Bo จาก Wikimedia Commons ใบอนุญาต CC BY-SA 4.0 (ครอปและย่อขนาด)",
                 ["https://commons.wikimedia.org/wiki/File:x.jpg", "https://creativecommons.org/licenses/by-sa/4.0/"]),
                ('{"site": "Magnific.com", "photographer": "jcomp", "url": "https://www.magnific.com", '
                 '"page": "https://www.magnific.com/th/p_1.htm", "style": "designed-by"}',
                 "designed by jcomp - Magnific.com", ["https://www.magnific.com/"]),   # a.href เติม / ท้าย
            ]
            for n, (credit, text, hrefs) in enumerate(cases):
                sql(f"UPDATE recipe SET image_credit = '{credit}'::jsonb WHERE menu_id = '{with_ids[0]}'")
                for w, h in ((1440, 900), (390, 844)):
                    ctx = b.new_context(viewport={"width": w, "height": h})
                    ctx.route("https://res.cloudinary.com/**", lambda r: r.fulfill(status=200, content_type="image/png", body=stub_images.PNG))
                    page = ctx.new_page()
                    detail(page, with_ids[0])
                    cr = page.evaluate("""() => { const p = document.querySelector('.img-credit');
                        return p ? { text: p.textContent.replace(/\\s+/g, ' ').trim(),
                                     hrefs: [...p.querySelectorAll('a')].map(a => a.href),
                                     blank: [...p.querySelectorAll('a')].every(a => a.target === '_blank' && a.rel.includes('noopener')) } : null; }""")
                    check(f"{w} เครดิต '{text}'", cr is not None and cr["text"] == text and cr["hrefs"] == hrefs and cr["blank"], cr)
                    page.screenshot(path=os.path.join(SHOTS, f"credit_{n}_{w}.png"))
                    ctx.close()
        b.close()
    # การ์ด (ค้นหา) ใช้ขนาดการ์ด
    items = requests.get(f"{API}/api/recipes/search", params={"q": requests.get(f"{API}/api/recipes/{with_ids[0]}").json()["displayName"]}).json()
    it = next((x for x in items if x["id"] == with_ids[0]), None)
    check("API ค้นหา: รูปขนาดการ์ด w_600", it is not None and "/c_limit,w_600,f_auto,q_auto/" in (it["imageUrl"] or ""), it and it["imageUrl"])
finally:
    if saved is not None:
        url, _, credit = saved.partition("|")
        lit = lambda v: "NULL" if not v else "'" + v.replace("'", "''") + "'"   # noqa: E731
        sql(f"UPDATE recipe SET cdn_image_url = {lit(url)}, image_credit = {lit(credit)}::jsonb WHERE menu_id = '{with_ids[0]}'")

fails = [x for x in results if x.startswith("FAIL")]
results.append(f"DONE  {len(results) - len(fails)}/{len(results)} passed")
print(chr(10).join(results))
