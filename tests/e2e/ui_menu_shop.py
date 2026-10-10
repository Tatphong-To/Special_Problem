"""Playwright: หน้า /menu/:id "ส่วนประกอบ" (การจัดวางการ์ด/ป้าย — รวมจาก ui_menu_ingredients เดิม) + กล่องเปรียบเทียบสินค้า Big C / Lotus's.
ไม่ต้อง login / ไม่สร้างบัญชี. ต้องเปิด backend 8082 + frontend 4300.
หน้าเว็บร้านค้าภายนอกถูก stub (กันยิงเว็บจริง + ตรวจ URL ของแท็บใหม่ได้แน่นอน)."""
import e2e_config
import json, os, subprocess
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401  — ห้ามยิง aroifin.com (AGENTS.md)

BASE = e2e_config.BASE
API = e2e_config.API + "/api"
S = e2e_config.OUT
SHOTS = os.path.join(S, "shots_shop"); os.makedirs(SHOTS, exist_ok=True)
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
TOMYUM = "1d4b56dd-3706-4d01-8e1e-db97861fe4db"     # ต้มยำไก่: เครื่องในไก่ = 2 ร้าน (BigC ถูกกว่า), พริกแดงจินดา = Lotus ร้านเดียว
YENTAFO = "50ef4bde-56d4-44a1-98c5-978fd9ca0447"
import menu_picks
picks = menu_picks.load()
NONE_IMG = picks["none"][0][0]
ALL_IMG = picks["all"][0][0]
results = []


def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


def sql(q):
    out = subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec", "-tA"],
                         input=q, capture_output=True, text=True, encoding="utf-8")
    return [l for l in out.stdout.splitlines() if l]


def api_ings(mid):
    return requests.get(f"{API}/recipes/{mid}", timeout=20).json()["ingredients"]


def open_menu(page, mid):
    page.goto(f"{BASE}/menu/{mid}")
    page.wait_for_selector(".ing-box", timeout=20000)
    page.locator(".ing-box").scroll_into_view_if_needed()
    page.wait_for_load_state("networkidle")
    page.wait_for_timeout(500)


def dom(page):
    return page.evaluate("""() => {
      const card = [...document.querySelectorAll('.ingredients > li')].map(li => {
        const btn = li.querySelector('button.ing'), img = li.querySelector('img.ing-img'), nm = li.querySelector('.ing-name-text');
        const ir = img.getBoundingClientRect(), nr = nm.getBoundingClientRect(), cs = getComputedStyle(img);
        return { name: nm.textContent.trim(), liTop: Math.round(li.getBoundingClientRect().top), imgTop: Math.round(ir.top),
                 nameTop: Math.round(nr.top), size: Math.round(ir.width) + 'x' + Math.round(ir.height), isButton: !!btn,
                 anchors: li.querySelectorAll('a').length, basket: !!li.querySelector('svg.basket'), ext: !!li.querySelector('svg.ext'),
                 src: img.getAttribute('src'), w: Math.round(ir.width), h: Math.round(ir.height), title: nm.getAttribute('title'),
                 nameH: nr.height, lh: parseFloat(getComputedStyle(nm).lineHeight), clamp: getComputedStyle(nm).webkitLineClamp,
                 fit: cs.objectFit, bg: cs.backgroundColor, radius: cs.borderRadius };
      });
      const chip = [...document.querySelectorAll('.ing-chips > li')].map(li => {
        const el = li.firstElementChild;
        return { name: el.querySelector('b').textContent.trim(), tag: el.tagName, basket: !!el.querySelector('svg.basket'),
                 text: el.textContent.replace(/\\s+/g, ' ').trim() };
      });
      const title = document.querySelector('.ing-other-title');
      const ul = document.querySelector('.ingredients');
      return { card, chip, title: title ? title.textContent.trim() : null,
               titleBorder: title ? getComputedStyle(title).borderTopStyle : null,
               cols: ul ? getComputedStyle(ul).gridTemplateColumns.split(' ').length : 0,
               titleAfterCards: !!(title && ul && (ul.compareDocumentPosition(title) & Node.DOCUMENT_POSITION_FOLLOWING)) };
    }""")


def check_groups(tag, ings, d):
    """การ์ด = มีสินค้า ≥1 ร้าน ตามลำดับสูตร (รูปโหลดไม่ได้ทุกรูป → ป้ายปุ่ม), ป้าย = ที่เหลือตามลำดับสูตร"""
    cards = [c["name"] for c in d["card"]]
    has = lambda x: len(x.get("products") or []) > 0
    check(f"{tag}: การ์ด = วัตถุดิบที่มีสินค้า เรียงตามสูตร", cards == [x["name"] for x in ings if has(x) and x["name"] in cards]
          and all(has(x) for x in ings if x["name"] in cards), cards)
    check(f"{tag}: ป้ายเรียงตามสูตร (ที่เหลือทั้งหมด)", [c["name"] for c in d["chip"]] == [x["name"] for x in ings if x["name"] not in cards])
    by = {x["name"]: x for x in ings}
    ok = all((c["tag"] == "BUTTON" and c["basket"]) if has(by[c["name"]]) else (c["tag"] == "SPAN" and not c["basket"])
             for c in d["chip"])
    check(f"{tag}: ป้ายไม่มีสินค้า = ข้อความธรรมดา (ไม่มีลิงก์/ตะกร้า)", ok, [(c["name"], c["tag"]) for c in d["chip"]])
    missing_qty = [c["name"] for c in d["chip"]
                   if by[c["name"]].get("quantityText") and "· " + by[c["name"]]["quantityText"] not in c["text"]]
    check(f"{tag}: ป้ายแสดง 'ชื่อ · ปริมาณ'", not missing_qty, missing_qty)
    check(f"{tag}: การ์ดเป็นปุ่ม + ไอคอนตะกร้า, ไม่มีลิงก์ภายนอก/ไอคอนลิงก์บนการ์ด",
          all(c["isButton"] and c["basket"] and not c["ext"] and c["anchors"] == 0 for c in d["card"]))
    rows = {}
    for c in d["card"]:
        rows.setdefault(c["liTop"], []).append(c)
    check(f"{tag}: รูป/ชื่อในแถวเดียวกันชิดบนตรงกัน + รูปขนาดเท่ากัน",
          all(len({c["imgTop"] for c in r}) == 1 and len({c["nameTop"] for c in r}) == 1 for r in rows.values())
          and len({c["size"] for c in d["card"]}) <= 1)


def check_layout(tag, d):
    """การจัดวางการ์ดรูป (จาก ui_menu_ingredients เดิม): วงกลมขนาดเท่ากัน, รูป contain พื้นขาว, ชื่อ clamp 2 บรรทัด + title"""
    if not d["card"]:
        return
    sizes = {(c["w"], c["h"]) for c in d["card"]}
    check(f"{tag}: รูปวงกลมขนาดเท่ากันทุกใบ", len(sizes) == 1 and all(w == h for w, h in sizes), sizes)
    c0 = d["card"][0]
    check(f"{tag}: object-fit contain + พื้นขาว + วงกลม", (c0["fit"], c0["bg"], c0["radius"]) == ("contain", "rgb(255, 255, 255)", "50%"),
          (c0["fit"], c0["bg"], c0["radius"]))
    check(f"{tag}: ชื่อ clamp 2 บรรทัด + title ชื่อเต็ม",
          all(c["clamp"] == "2" and c["title"] == c["name"] and c["nameH"] <= 2 * c["lh"] + 1 for c in d["card"]))


def shots(page, mid, name):
    for w, h in ((1440, 900), (390, 844)):
        page.set_viewport_size({"width": w, "height": h})
        open_menu(page, mid)
        page.locator("section[aria-labelledby=ing-title]").screenshot(path=os.path.join(SHOTS, f"ingredients_{name}_{w}.png"))
    page.set_viewport_size({"width": 1440, "height": 900})


def card(page, name):
    return page.locator(".ingredients > li", has=page.locator(".ing-name-text", has_text=name)).locator("button.ing")


def shop(page):
    return page.locator("app-ingredient-shop .shop")


def rect(loc):
    return loc.evaluate("e => { const r = e.getBoundingClientRect(); return {top:r.top, bottom:r.bottom, left:r.left, right:r.right}; }")


with sync_playwright() as p:
    b = p.chromium.launch()
    # CDN ของ Big C ปฏิเสธ UA "HeadlessChrome" → ใช้ UA ของ Chrome ปกติ
    ctx = b.new_context(user_agent=UA, viewport={"width": 1440, "height": 900})
    stub = lambda r: r.fulfill(status=200, content_type="text/html", body="<title>store</title>store page")
    ctx.route("https://www.bigc.co.th/**", stub)
    ctx.route("https://www.lotuss.com/**", stub)
    page = ctx.new_page()
    new_pages = []
    ctx.on("page", lambda pg: new_pages.append(pg))   # หลังสร้างหน้าหลัก — นับเฉพาะแท็บที่เปิดเพิ่ม

    # ---------- กลุ่ม (ปรับจากรอบก่อน) ----------
    ings = api_ings(TOMYUM)
    names_db = sql(f"SELECT m.name FROM recipe_ingredient ri JOIN ingredient_master m ON m.id=ri.ingredient_id "
                   f"WHERE ri.menu_id='{TOMYUM}' ORDER BY ri.position")
    check("API: ลำดับวัตถุดิบ = position ใน DB (ไม่เปลี่ยน)", [x["name"] for x in ings] == names_db)
    names_y = sql(f"SELECT m.name FROM recipe_ingredient ri JOIN ingredient_master m ON m.id=ri.ingredient_id "
                  f"WHERE ri.menu_id='{YENTAFO}' ORDER BY ri.position")
    check("API เย็นตาโฟ: ลำดับวัตถุดิบ = position ใน DB", [x["name"] for x in api_ings(YENTAFO)] == names_y)
    check("API: products ร้านละ ≤1 เรียง BIGC → LOTUS", all(
        [q["store"] for q in x["products"]] in ([], ["BIGC"], ["LOTUS"], ["BIGC", "LOTUS"]) for x in ings))
    open_menu(page, TOMYUM)
    d = dom(page)
    check_groups("ต้มยำไก่ 1440", ings, d)
    check("ต้มยำไก่: การ์ด 11 / ป้าย 5", (len(d["card"]), len(d["chip"])) == (11, 5), (len(d["card"]), len(d["chip"])))
    check("ต้มยำไก่: หัวข้อ 'วัตถุดิบอื่น ๆ' + เส้นคั่น อยู่ใต้การ์ด", d["title"] == "วัตถุดิบอื่น ๆ" and d["titleBorder"] == "solid"
          and d["titleAfterCards"], (d["title"], d["titleBorder"]))
    check("ต้มยำไก่: desktop 6 คอลัมน์", d["cols"] == 6, d["cols"])
    check_layout("ต้มยำไก่ 1440", d)

    # ---------- hover ----------
    two = card(page, "เครื่องในไก่")
    two.hover(); page.wait_for_timeout(100)
    check("hover 100ms: ยังไม่เปิด (ต้องค้าง 200ms)", shop(page).count() == 0)
    page.wait_for_timeout(300)
    check("hover ค้าง → กล่องเปิด", shop(page).count() == 1 and shop(page).is_visible())
    check("aria-expanded=true บนการ์ด", two.get_attribute("aria-expanded") == "true")
    lb = shop(page).get_attribute("aria-labelledby")
    check("role=dialog + aria-labelledby ชี้ชื่อวัตถุดิบ", shop(page).get_attribute("role") == "dialog"
          and page.locator(f"#{lb}").inner_text().strip() == "เครื่องในไก่" and shop(page).get_attribute("aria-modal") is None)
    shop(page).locator(".offer").first.hover(); page.wait_for_timeout(600)
    check("เลื่อนเมาส์เข้ากล่อง → ไม่ปิด", shop(page).count() == 1)
    page.mouse.move(1400, 880); page.wait_for_timeout(150)
    check("ออกจากการ์ด+กล่อง 150ms → ยังไม่ปิด", shop(page).count() == 1)
    page.wait_for_timeout(350)
    check("ออกจากการ์ด+กล่อง 300ms → ปิด", shop(page).count() == 0)

    # ---------- 2 ร้าน: เนื้อหา ----------
    two.click(); page.wait_for_timeout(300)
    offers = shop(page).locator(".offer")
    prods = next(x for x in ings if x["name"] == "เครื่องในไก่")["products"]
    check("กดการ์ด → กล่องเปิด, ไม่มีแท็บใหม่", shop(page).count() == 1 and not new_pages)
    check("2 ร้าน: 2 การ์ด Big C ซ้าย Lotus's ขวา", offers.count() == 2
          and [offers.nth(i).locator(".store-logo").get_attribute("alt") for i in range(2)] == ["Big C", "Lotus's"])
    cheap_i = 0 if prods[0]["price"] < prods[1]["price"] else 1
    check("ป้าย 'ถูกกว่า' อยู่ที่การ์ดราคาต่ำกว่าเท่านั้น", offers.nth(cheap_i).locator(".cheaper").count() == 1
          and offers.nth(1 - cheap_i).locator(".cheaper").count() == 0, [q["price"] for q in prods])
    price_txt = offers.nth(1).locator(".price").inner_text()
    check("ราคา '฿97' + หน่วย '/ กก.'", price_txt.replace("\n", "") == "฿97 / กก.", price_txt)
    imgfit = offers.first.locator(".offer-img > img").first.evaluate("e => getComputedStyle(e).objectFit")
    check("รูปสินค้า object-fit: contain", imgfit == "contain")
    clamp = offers.first.locator(".offer-name").evaluate("e => getComputedStyle(e).webkitLineClamp")
    check("ชื่อสินค้าตัด 2 บรรทัด", clamp == "2")
    check("ท้ายกล่อง: ราคาอาจเปลี่ยนแปลงได้ (ยังไม่มีวันที่เก็บข้อมูล)", shop(page).locator(".note").inner_text() == "ราคาอาจเปลี่ยนแปลงได้")
    buys = shop(page).locator("a.buy")
    check("ปุ่มสนใจซื้อ: target=_blank rel=noopener noreferrer + aria-label",
          buys.count() == 2 and all(buys.nth(i).get_attribute("target") == "_blank"
                                    and buys.nth(i).get_attribute("rel") == "noopener noreferrer" for i in range(2))
          and buys.first.get_attribute("aria-label") == "สนใจซื้อ เครื่องในไก่ ที่ Big C (เปิดในแท็บใหม่)",
          buys.first.get_attribute("aria-label"))
    page.mouse.move(1400, 880)    # เมาส์ออกแล้วกล่องที่เปิดด้วยการกดต้องยังอยู่
    page.wait_for_timeout(500)
    check("เปิดด้วยการกด → เมาส์ออกไม่ปิด", shop(page).count() == 1)
    shop(page).screenshot(path=os.path.join(SHOTS, "popover_box_1440.png"))
    two.scroll_into_view_if_needed()
    page.screenshot(path=os.path.join(SHOTS, "popover_2stores_1440.png"))

    with ctx.expect_page() as pi:
        buys.nth(1).click()
    popup = pi.value; popup.wait_for_load_state("domcontentloaded")
    check("กด 'สนใจซื้อ' Lotus's → แท็บใหม่ไป url ของร้านนั้น", popup.url == prods[1]["url"], (popup.url, prods[1]["url"]))
    popup.close(); new_pages.clear()

    # ---------- ทีละกล่อง / คลิกนอก ----------
    one = card(page, "พริกแดงจินดา")
    one.click(); page.wait_for_timeout(300)
    check("เปิดอันใหม่ → อันเก่าปิด (มีกล่องเดียว)", shop(page).count() == 1 and two.get_attribute("aria-expanded") == "false"
          and one.get_attribute("aria-expanded") == "true")
    check("1 ร้าน: การ์ดเดียว + ไม่มีป้ายถูกกว่า", shop(page).locator(".offer").count() == 1
          and shop(page).locator(".cheaper").count() == 0 and "single" in shop(page).get_attribute("class"))
    page.click("#ing-title"); page.wait_for_timeout(200)
    check("คลิกนอกกล่อง → ปิด", shop(page).count() == 0)
    plain = page.locator(".ing-chips span.ing-chip").first
    plain.click(); page.wait_for_timeout(400)
    check("ป้ายไม่มีสินค้า: กดแล้วไม่มีกล่อง/แท็บใหม่", shop(page).count() == 0 and not new_pages)

    # ---------- คีย์บอร์ด ----------
    page.evaluate("() => { const h = document.querySelector('#ing-title'); h.tabIndex = -1; h.focus(); }")
    page.keyboard.press("Tab")
    check("Tab ถึงการ์ดแรก", page.evaluate("document.activeElement.querySelector('.ing-name-text')?.textContent.trim()") == "เครื่องในไก่")
    page.keyboard.press("Enter"); page.wait_for_timeout(300)
    check("Enter เปิดกล่อง", shop(page).count() == 1)
    page.keyboard.press("Tab")
    check("Tab ถึงปุ่ม 'สนใจซื้อ'", page.evaluate("document.activeElement.classList.contains('buy')"))
    page.keyboard.press("Escape"); page.wait_for_timeout(200)
    check("Esc ปิด + focus กลับการ์ด", shop(page).count() == 0
          and page.evaluate("document.activeElement.querySelector('.ing-name-text')?.textContent.trim()") == "เครื่องในไก่")
    page.keyboard.press(" "); page.wait_for_timeout(300)
    check("Space เปิดกล่อง", shop(page).count() == 1)
    page.keyboard.press("Escape")

    # ---------- ตำแหน่ง ----------
    def place(btn):
        btn.click(); page.wait_for_timeout(400)
        r_s, r_c = rect(shop(page)), rect(btn)
        cls = shop(page).get_attribute("class")
        vw = page.evaluate("document.documentElement.clientWidth")
        page.click("#ing-title"); page.wait_for_timeout(150)
        return r_s, r_c, cls, vw
    # การ์ดชิดบนจอ (ใต้ navbar) → ด้านบนไม่พอ → เด้งลงล่าง
    page.evaluate("y => window.scrollTo(0, y)", two.evaluate("e => e.getBoundingClientRect().top + window.scrollY - 90"))
    rs, rc, cls, vw = place(two)
    check("การ์ดแถวบนชิดจอ → กล่องอยู่ใต้การ์ด", "bottom" in cls and rs["top"] >= rc["bottom"], (cls, rs["top"], rc["bottom"]))
    page.evaluate("y => window.scrollTo(0, y)", two.evaluate("e => e.getBoundingClientRect().top + window.scrollY - 500"))
    rs, rc, cls, vw = place(two)
    check("มีที่ด้านบน → กล่องอยู่เหนือการ์ด", "bottom" not in cls and rs["bottom"] <= rc["top"], (cls, rs["bottom"], rc["top"]))
    for w in (1440, 800):
        page.set_viewport_size({"width": w, "height": 900})
        page.wait_for_timeout(300)
        lis = page.locator(".ingredients > li")
        tops = [lis.nth(i).evaluate("e => Math.round(e.getBoundingClientRect().top)") for i in range(lis.count())]
        first_row = [i for i, t in enumerate(tops) if t == tops[0]]
        for idx, label in ((first_row[0], "ซ้าย"), (first_row[-1], "ขวา")):
            btn = lis.nth(idx).locator("button.ing")
            page.evaluate("y => window.scrollTo(0, y)", btn.evaluate("e => e.getBoundingClientRect().top + window.scrollY - 500"))
            rs, rc, cls, vw = place(btn)
            check(f"{w}px การ์ดขอบ{label}: กล่องไม่ล้นจอ", rs["left"] >= 0 and rs["right"] <= vw, (round(rs["left"]), round(rs["right"]), vw))
    page.set_viewport_size({"width": 1440, "height": 900})

    # ---------- รูปการ์ดโหลดไม่ได้ ----------
    item = next(x for x in ings if x["name"] == "เครื่องในไก่")
    page2 = ctx.new_page(); new_pages.clear()
    page2.route(item["imageUrl"], lambda r: r.fulfill(status=404, body="x"))
    open_menu(page2, TOMYUM)
    d2 = dom(page2)
    c2 = next((c for c in d2["card"] if c["name"] == "เครื่องในไก่"), None)
    check("รูปเดิม 404 → ใช้รูปสินค้าแทน ยังเป็นการ์ด", c2 is not None and c2["src"] != item["imageUrl"], c2 and c2["src"])
    for u in {item["imageUrl"], *[q["imageUrl"] for q in item["products"]]}:
        page2.route(u, lambda r: r.fulfill(status=404, body="x"))
    open_menu(page2, TOMYUM)
    d3 = dom(page2)
    chip3 = next((c for c in d3["chip"] if c["name"] == "เครื่องในไก่"), None)
    check("ทุกรูป 404 → ป้ายปุ่ม (ยังดูราคาได้)", chip3 is not None and chip3["tag"] == "BUTTON", chip3)
    page2.locator(".ing-chips button.ing-chip").first.click(); page2.wait_for_timeout(300)
    check("กดป้ายที่มีสินค้า → กล่องเปิด", shop(page2).count() == 1 and shop(page2).locator(".offer").count() == 2)
    check_groups("ต้มยำไก่ (ทุกรูป 404)", ings, d3)
    page2.close()

    # ---------- เมนูอื่น ----------
    open_menu(page, YENTAFO)
    dy = dom(page)
    check_groups("เย็นตาโฟ 1440", api_ings(YENTAFO), dy)
    check_layout("เย็นตาโฟ 1440", dy)
    for w, cols in ((800, 4), (390, 3)):
        page.set_viewport_size({"width": w, "height": 900})
        open_menu(page, YENTAFO)
        dd = dom(page)
        check(f"เย็นตาโฟ {w}px: {cols} คอลัมน์", dd["cols"] == cols, dd["cols"])
        check_groups(f"เย็นตาโฟ {w}", api_ings(YENTAFO), dd)
        check_layout(f"เย็นตาโฟ {w}", dd)
        sw = page.evaluate("document.documentElement.scrollWidth")
        check(f"เย็นตาโฟ {w}px: ไม่มี scroll แนวนอน", sw <= w, sw)
    page.set_viewport_size({"width": 1440, "height": 900})
    open_menu(page, ALL_IMG)
    da, ings_a = dom(page), api_ings(ALL_IMG)
    check_groups("สินค้าครบ", ings_a, da)
    if all(x.get("products") for x in ings_a) and not da["chip"]:
        check("สินค้าครบ: ไม่มีป้าย, ไม่มีหัวข้อ/เส้นคั่น", page.locator(".ing-chips").count() == 0 and da["title"] is None)
    else:
        results.append(f"INFO  สินค้าครบ: มีป้าย {len(da['chip'])} รายการ (วัตถุดิบไม่มีสินค้า/รูปทุกรูปโหลดไม่ได้) — ข้ามข้อหัวข้อ")
    open_menu(page, NONE_IMG)
    dn = dom(page)
    check_groups("ไม่มีสินค้า", api_ings(NONE_IMG), dn)
    check("ไม่มีสินค้า: ไม่มี grid การ์ด/หัวข้อ", page.locator(".ingredients").count() == 0 and dn["title"] is None)

    # ---------- มือถือ: bottom sheet ----------
    m = b.new_context(user_agent=UA, viewport={"width": 390, "height": 844}, has_touch=True, is_mobile=True)
    m.route("https://www.bigc.co.th/**", stub); m.route("https://www.lotuss.com/**", stub)
    mp = m.new_page()
    open_menu(mp, TOMYUM)
    dm = dom(mp)
    check_groups("ต้มยำไก่ 390", ings, dm)
    mc = card(mp, "เครื่องในไก่")
    mc.tap(); mp.wait_for_timeout(500)
    sh = shop(mp)
    sr = rect(sh)
    check("390: แตะการ์ด → bottom sheet ชิดล่างจอ เต็มกว้าง", sh.count() == 1 and "sheet" in sh.get_attribute("class")
          and abs(sr["bottom"] - 844) <= 1 and sr["left"] <= 0.5 and sr["right"] >= 389.5, sr)
    check("390: การ์ดสินค้า 2 ใบวางคู่กัน", sh.locator(".offer").count() == 2
          and abs(rect(sh.locator(".offer").nth(0))["top"] - rect(sh.locator(".offer").nth(1))["top"]) < 1)
    check("390: sheet aria-modal + ปุ่ม X ได้ focus", sh.get_attribute("aria-modal") == "true"
          and mp.evaluate("document.activeElement.classList.contains('close-btn')"))
    mp.screenshot(path=os.path.join(SHOTS, "sheet_390.png"))
    sh.locator(".close-btn").tap(); mp.wait_for_timeout(300)
    check("390: ปุ่ม X ปิด", shop(mp).count() == 0)
    mc.tap(); mp.wait_for_timeout(500)
    mp.touchscreen.tap(195, 60); mp.wait_for_timeout(300)
    check("390: แตะพื้นหลัง → ปิด", shop(mp).count() == 0)
    sw = mp.evaluate("document.documentElement.scrollWidth")
    check("390: ไม่มี scroll แนวนอน", sw <= 390, sw)
    m.close()
    for mid, name in ((TOMYUM, "tomyum_kai"), (YENTAFO, "yentafo"), (NONE_IMG, "no_products"), (ALL_IMG, "all_products")):
        shots(page, mid, name)
    b.close()

print("\n".join(results))
n = sum(r.startswith("PASS") for r in results); t = sum(r.startswith(("PASS", "FAIL")) for r in results)
print(f"{n}/{t} passed")
raise SystemExit(0 if n == t else 1)
