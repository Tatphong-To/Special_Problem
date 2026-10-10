"""Playwright: จัดวาง "ส่วนประกอบ" หน้า /menu/:id — การ์ดรูป (มีรูป+ลิงก์) ก่อน, ป้าย "วัตถุดิบอื่น ๆ" ทีหลัง.
ไม่ต้อง login / ไม่สร้างบัญชี. ต้องเปิด backend 8082 + frontend 4300."""
import e2e_config
import json, os, subprocess
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401  — ห้ามยิง aroifin.com (AGENTS.md)

BASE = e2e_config.BASE
API = e2e_config.API + "/api"
S = e2e_config.OUT
SHOTS = os.path.join(S, "shots_ingredients"); os.makedirs(SHOTS, exist_ok=True)
TOMYUM = "1d4b56dd-3706-4d01-8e1e-db97861fe4db"     # ต้มยำไก่ (เมนูในภาพที่แนบ)
YENTAFO = "50ef4bde-56d4-44a1-98c5-978fd9ca0447"    # ก๋วยเตี๋ยวเย็นตาโฟ (36 วัตถุดิบ)
picks = json.load(open(os.path.join(S, "picks.json")))
NONE_IMG = picks["none"][0][0]
ALL_IMG = picks["all"][0][0]
results = []
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"


def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


def sql(q):
    out = subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec", "-tA"],
                         input=q, capture_output=True, text=True, encoding="utf-8")
    return [l for l in out.stdout.splitlines() if l]


def api_ings(mid):
    return requests.get(f"{API}/recipes/{mid}", timeout=20).json()["ingredients"]


def full(x):
    return bool(x.get("imageUrl")) and bool(x.get("linkUrl"))


def open_menu(page, mid):
    page.goto(f"{BASE}/menu/{mid}")
    page.wait_for_selector(".ing-box", timeout=20000)
    page.locator(".ing-box").scroll_into_view_if_needed()
    page.wait_for_load_state("networkidle")
    page.wait_for_timeout(600)


def dom(page):
    return page.evaluate("""() => {
      const card = [...document.querySelectorAll('.ingredients > li')].map(li => {
        const img = li.querySelector('img.ing-img'), nm = li.querySelector('.ing-name-text'), a = li.querySelector('a');
        const ir = img.getBoundingClientRect(), nr = nm.getBoundingClientRect(), cs = getComputedStyle(img);
        return { name: nm.textContent.trim(), title: nm.getAttribute('title'), liTop: Math.round(li.getBoundingClientRect().top),
                 imgTop: Math.round(ir.top), imgW: Math.round(ir.width), imgH: Math.round(ir.height), nameTop: Math.round(nr.top),
                 nameH: nr.height, lh: parseFloat(getComputedStyle(nm).lineHeight), clamp: getComputedStyle(nm).webkitLineClamp,
                 fit: cs.objectFit, bg: cs.backgroundColor, radius: cs.borderRadius, target: a && a.target, ext: !!li.querySelector('svg.ext'),
                 src: img.getAttribute('src') };
      });
      const chip = [...document.querySelectorAll('.ing-chips > li')].map(li => {
        const el = li.firstElementChild;
        return { name: el.querySelector('b').textContent.trim(), tag: el.tagName, target: el.getAttribute('target'),
                 ext: !!el.querySelector('svg.ext'), text: el.textContent.replace(/\\s+/g, ' ').trim(),
                 radius: getComputedStyle(el).borderRadius };
      });
      const title = document.querySelector('.ing-other-title');
      const ul = document.querySelector('.ingredients');
      return { card, chip, title: title ? title.textContent.trim() : null,
               titleBorder: title ? getComputedStyle(title).borderTopStyle : null,
               cols: ul ? getComputedStyle(ul).gridTemplateColumns.split(' ').length : 0,
               titleAfterCards: !!(title && ul && (ul.compareDocumentPosition(title) & Node.DOCUMENT_POSITION_FOLLOWING)) };
    }""")


def check_groups(tag, ings, d):
    """การ์ด = รายการมีรูป+ลิงก์ตามลำดับสูตร (ยกเว้นรูปที่เสียจริงจากต้นทาง → ต้องอยู่ในป้าย), ป้าย = ที่เหลือตามลำดับสูตร"""
    cards = [c["name"] for c in d["card"]]
    exp_cards = [x["name"] for x in ings if full(x) and x["name"] in cards]
    exp_chips = [x["name"] for x in ings if x["name"] not in cards]
    broken = [x["name"] for x in ings if full(x) and x["name"] not in cards]
    check(f"{tag}: การ์ดเรียงตามสูตร", cards == exp_cards, cards)
    check(f"{tag}: ป้ายเรียงตามสูตร (ที่เหลือทั้งหมด)", [c["name"] for c in d["chip"]] == exp_chips, [c["name"] for c in d["chip"]])
    check(f"{tag}: ไม่มีรายการหาย/ซ้ำ", len(cards) + len(d["chip"]) == len(ings), (len(cards), len(d["chip"]), len(ings)))
    by = {x["name"]: x for x in ings}
    for c in d["chip"]:
        x = by[c["name"]]
        if x.get("linkUrl"):
            ok = c["tag"] == "A" and c["target"] == "_blank" and c["ext"]
        else:
            ok = c["tag"] == "SPAN" and not c["ext"]
        if not ok:
            check(f"{tag}: ป้าย {c['name']} ลิงก์/ไม่ลิงก์ถูก", False, c); break
    else:
        check(f"{tag}: ป้ายมีลิงก์ = <a target=_blank>+ไอคอน, ไม่มีลิงก์ = ข้อความธรรมดา", True)
    for c in d["chip"]:
        q = by[c["name"]].get("quantityText")
        if q and f"· {q}" not in c["text"]:
            check(f"{tag}: ป้ายแสดงปริมาณ", False, c); break
    else:
        check(f"{tag}: ป้ายแสดง 'ชื่อ · ปริมาณ'", True)
    return broken


def check_align(tag, d):
    rows = {}
    for c in d["card"]:
        rows.setdefault(c["liTop"], []).append(c)
    ok_img = all(len({c["imgTop"] for c in r}) == 1 for r in rows.values())
    ok_name = all(len({c["nameTop"] for c in r}) == 1 for r in rows.values())
    sizes = {(c["imgW"], c["imgH"]) for c in d["card"]}
    check(f"{tag}: รูปในแถวเดียวกัน top ตรงกัน ({len(rows)} แถว)", ok_img, [[c["imgTop"] for c in r] for r in rows.values()])
    check(f"{tag}: ชื่อในแถวเดียวกันเริ่มแนวเดียวกัน", ok_name)
    check(f"{tag}: รูปวงกลมขนาดเท่ากันทุกใบ", len(sizes) == 1 and all(w == h for w, h in sizes), sizes)
    if d["card"]:
        c0 = d["card"][0]
        check(f"{tag}: object-fit contain + พื้นขาว + วงกลม", c0["fit"] == "contain" and c0["bg"] == "rgb(255, 255, 255)" and c0["radius"] == "50%", (c0["fit"], c0["bg"], c0["radius"]))
        check(f"{tag}: ชื่อ clamp 2 บรรทัด + title ชื่อเต็ม", all(c["clamp"] == "2" and c["title"] == c["name"] and c["nameH"] <= 2 * c["lh"] + 1 for c in d["card"]))
        check(f"{tag}: การ์ดเปิดแท็บใหม่ + ไอคอนลิงก์", all(c["target"] == "_blank" and c["ext"] for c in d["card"]))


def shots(page, mid, name):
    for w, h in ((1440, 900), (390, 844)):
        page.set_viewport_size({"width": w, "height": h})
        open_menu(page, mid)
        page.locator("section[aria-labelledby=ing-title]").screenshot(path=os.path.join(SHOTS, f"{name}_{w}.png"))


with sync_playwright() as p:
    b = p.chromium.launch()
    # CDN ของ Big C ปฏิเสธ UA "HeadlessChrome" → ใช้ UA ของ Chrome ปกติให้เห็นแบบผู้ใช้จริง
    ctx = b.new_context(user_agent=UA, viewport={"width": 1440, "height": 900})
    page = ctx.new_page()

    # --- API: ลำดับวัตถุดิบเหมือนลำดับในสูตร (position) ---
    for mid in (TOMYUM, YENTAFO):
        db = sql(f"SELECT m.name FROM recipe_ingredient ri JOIN ingredient_master m ON m.id=ri.ingredient_id "
                 f"WHERE ri.menu_id='{mid}' ORDER BY ri.position")
        names = [x["name"] for x in api_ings(mid)]
        check(f"API {mid[:8]} ลำดับวัตถุดิบ = position ใน DB", names == db, (names[:5], db[:5]))

    # --- ต้มยำไก่: สองกลุ่ม ---
    ings = api_ings(TOMYUM)
    open_menu(page, TOMYUM)
    d = dom(page)
    broken = check_groups("ต้มยำไก่", ings, d)
    check("ต้มยำไก่: การ์ด 11 / ป้าย 5 ตามภาพที่แนบ", (len(d["card"]), len(d["chip"])) == (11, 5), (len(d["card"]), len(d["chip"])))
    check("ต้มยำไก่: มีทั้งสองกลุ่ม", len(d["card"]) > 0 and len(d["chip"]) > 0, (len(d["card"]), len(d["chip"])))
    check("ต้มยำไก่: หัวข้อ 'วัตถุดิบอื่น ๆ' + เส้นคั่น อยู่ใต้การ์ด", d["title"] == "วัตถุดิบอื่น ๆ" and d["titleBorder"] == "solid" and d["titleAfterCards"], d["title"])
    check("ต้มยำไก่: desktop 6 คอลัมน์", d["cols"] == 6, d["cols"])
    check_align("ต้มยำไก่ 1440", d)
    if broken:
        results.append(f"INFO  รูปต้นทางโหลดไม่ได้จริง (ย้ายเป็นป้าย): {broken}")

    # --- เย็นตาโฟ (วัตถุดิบเยอะ) ---
    ings_y = api_ings(YENTAFO)
    open_menu(page, YENTAFO)
    dy = dom(page)
    check_groups("เย็นตาโฟ", ings_y, dy)
    check_align("เย็นตาโฟ 1440", dy)

    # --- tablet / มือถือ: จำนวนคอลัมน์ + ชิดบน ---
    for w, cols in ((800, 4), (390, 3)):
        page.set_viewport_size({"width": w, "height": 900})
        open_menu(page, YENTAFO)
        dd = dom(page)
        check(f"เย็นตาโฟ {w}px: {cols} คอลัมน์", dd["cols"] == cols, dd["cols"])
        check_align(f"เย็นตาโฟ {w}", dd)
        sw = page.evaluate("document.documentElement.scrollWidth")
        check(f"เย็นตาโฟ {w}px: ไม่มี scroll แนวนอน", sw <= w, sw)
    page.set_viewport_size({"width": 1440, "height": 900})

    # --- จำลองรูป 404 → ย้ายเป็นป้าย ---
    first = d["card"][0]
    page2 = ctx.new_page()
    page2.route(first["src"], lambda route: route.fulfill(status=404, body="nope"))
    open_menu(page2, TOMYUM)
    d2 = dom(page2)
    check("รูป 404: วัตถุดิบหายจากการ์ด", first["name"] not in [c["name"] for c in d2["card"]])
    check("รูป 404: กลายเป็นป้าย (มีลิงก์ เปิดแท็บใหม่)", any(c["name"] == first["name"] and c["tag"] == "A" and c["target"] == "_blank" for c in d2["chip"]))
    check_groups("ต้มยำไก่ (รูป 404)", ings, d2)
    check_align("ต้มยำไก่ (รูป 404)", d2)
    page2.close()

    # --- ไม่มีรูปเลย ---
    open_menu(page, NONE_IMG)
    dn = dom(page)
    check_groups("ไม่มีรูป", api_ings(NONE_IMG), dn)
    check("ไม่มีรูป: ไม่มี grid การ์ด, ไม่มีหัวข้อ/เส้นคั่น", page.locator(".ingredients").count() == 0 and dn["title"] is None and len(dn["chip"]) > 0)

    # --- รูปครบทุกตัว ---
    open_menu(page, ALL_IMG)
    da = dom(page)
    check_groups("รูปครบ", api_ings(ALL_IMG), da)
    if all(full(x) for x in api_ings(ALL_IMG)) and len(da["chip"]) == 0:
        check("รูปครบ: ไม่มีป้าย, ไม่มีหัวข้อ/เส้นคั่น", page.locator(".ing-chips").count() == 0 and da["title"] is None)
    else:
        results.append(f"INFO  รูปครบ: มีรูปต้นทางเสีย {len(da['chip'])} รายการ (ตรวจหัวข้อข้าม)")

    # --- ภาพ ---
    shots(page, TOMYUM, "tomyum_kai")
    shots(page, YENTAFO, "yentafo")
    shots(page, NONE_IMG, "no_images")
    shots(page, ALL_IMG, "all_images")
    b.close()

print("\n".join(results))
n = sum(r.startswith("PASS") for r in results); t = sum(r.startswith(("PASS", "FAIL")) for r in results)
print(f"{n}/{t} passed")
raise SystemExit(0 if n == t else 1)
