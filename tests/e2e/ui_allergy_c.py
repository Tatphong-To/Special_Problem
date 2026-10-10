"""ส่วน C ของ ui_allergy: ผู้ใช้แพ้ "กุ้ง" (key) + "ผักชี" (เพิ่มเอง) → สุ่ม/แบนเนอร์/แชต AI/หน้าแรกไม่มีเมนูที่มี
กุ้ง กะปิ น้ำพริกเผา หรือผักชี; หน้ารายละเอียดเมนูที่มีกุ้งแสดงแถบเตือน (login) / ไม่แสดง (ไม่ login)."""
import e2e_config
import os
import requests

BASE = e2e_config.BASE
API = e2e_config.API + "/api"
BAD = "(กุ้ง|กะปิ|น้ำพริกเผา|น้ำพริกกะปิ|ผักชี)"


def run(b, ctx, page, H, U, check, sql, SHOTS):
    def bad_ids(ids):
        ids = [i for i in ids if i]
        if not ids:
            return []
        lst = ",".join(f"'{i}'" for i in ids)
        return sql(f"""SELECT DISTINCT ri.menu_id FROM recipe_ingredient ri JOIN ingredient_master m ON m.id = ri.ingredient_id
                       WHERE ri.menu_id IN ({lst}) AND m.name ~ '{BAD}'""")

    stored = sql(f"select allergies::text from users where username = '{U}'")[0]
    check("C: ผู้ใช้ทดสอบแพ้ shrimp + ผักชี", "shrimp" in stored and "ผักชี" in stored, stored)

    # --- หน้าแรก (/api/recipes ตอน login) ---
    anon = requests.get(f"{API}/recipes", params={"size": 100, "sort": "newest"}).json()
    auth = requests.get(f"{API}/recipes", params={"size": 100, "sort": "newest"}, headers=H).json()
    a_ids = [r["id"] for r in auth["content"]]
    check("หน้าแรก login: ไม่มีเมนูที่มีกุ้ง/กะปิ/ผักชี", not bad_ids(a_ids), bad_ids(a_ids)[:3])
    check("หน้าแรก ไม่ login: ยังเห็นเมนูกุ้ง (กรองเฉพาะคนที่แพ้)", len(bad_ids([r["id"] for r in anon["content"]])) > 0)
    check("หน้าแรก login: จำนวนต่อหน้ายังครบ (กรองใน query)", len(a_ids) == 100 and auth["totalElements"] < anon["totalElements"],
          (len(a_ids), auth["totalElements"], anon["totalElements"]))

    # --- สุ่มเมนู (โควตา 5/วัน) + แบนเนอร์ ---
    spun = []
    for _ in range(5):
        r = requests.post(f"{API}/recommend/random/spin", headers=H, json={})
        if r.status_code == 200:
            spun.append(r.json()["recipe"]["id"])
    check("สุ่ม 5 ครั้ง: ไม่มีเมนูที่มีกุ้ง/กะปิ/ผักชี", len(spun) == 5 and not bad_ids(spun), (len(spun), bad_ids(spun)))
    ban = requests.get(f"{API}/recommend/random/banner", headers=H).json()
    check("แบนเนอร์หน้าสุ่ม: ไม่มีเมนูที่แพ้", ban and not bad_ids([x["id"] for x in ban]), len(ban))

    # --- แชต AI ---
    chat_ids, statuses = [], []
    # ขอกุ้ง/ต้มยำ → เมนูที่ตรงถูกตัดหมด (ได้ 0 ก็ถูก); ขอผัด/แกง/ยำ → ได้เมนูจริงที่ไม่มีของที่แพ้
    for msg in ("อยากกินกุ้ง ขอ 3 เมนู", "ขอเมนูต้มยำ 3 เมนู", "ขอเมนูผัด 3 เมนู", "ขอเมนูแกง 3 เมนู", "ขอเมนูยำ 3 เมนู"):
        r = requests.post(f"{API}/recommend/ai/chat", headers=H, json={"message": msg, "history": []}, timeout=90)
        statuses.append(r.status_code if r.status_code == 200 else f"{r.status_code}:{r.text[:120]}")
        if r.status_code == 200:
            chat_ids += [x["id"] for x in r.json().get("recipes", [])]
    check("แชต AI (ขอกุ้ง/ต้มยำ/ผัด/แกง/ยำ): ได้เมนู และไม่มีเมนูที่แพ้", chat_ids and not bad_ids(chat_ids), (len(chat_ids), bad_ids(chat_ids)[:3], statuses))

    # --- หน้ารายละเอียดเมนูที่มีกุ้ง + กะปิ ---
    mid = sql("""SELECT ri.menu_id FROM recipe_ingredient ri JOIN ingredient_master m ON m.id = ri.ingredient_id
                 GROUP BY ri.menu_id HAVING bool_or(m.name LIKE 'กุ้ง%') AND bool_or(m.name = 'กะปิ')
                 ORDER BY count(*) LIMIT 1""")[0]
    api = requests.get(f"{API}/recipes/{mid}", headers=H).json()
    check("API รายละเอียด (login): allergyMatches มีกุ้ง + กะปิ", api.get("allergyMatches")
          and any(x.startswith("กุ้ง") for x in api["allergyMatches"]) and "กะปิ" in api["allergyMatches"], api.get("allergyMatches"))
    check("API รายละเอียด (ไม่ login): allergyMatches = null", requests.get(f"{API}/recipes/{mid}").json().get("allergyMatches") is None)
    page.goto(f"{BASE}/menu/{mid}"); page.wait_for_selector(".name"); page.wait_for_timeout(800)
    warn = page.locator(".allergy-warn")
    txt = warn.inner_text() if warn.count() else ""
    check("หน้ารายละเอียด (login): แถบเตือนใต้ชื่อเมนู 'เมนูนี้มี … ซึ่งคุณระบุว่าแพ้'",
          warn.count() == 1 and "กะปิ" in txt and "ซึ่งคุณระบุว่าแพ้" in txt and txt.startswith("เมนูนี้มี"), txt)
    marked = page.eval_on_selector_all("li.allergen", "els => els.map(e => (e.querySelector('.ing-name-text') || e.querySelector('b')).textContent.trim())")
    check("ไฮไลต์วัตถุดิบที่แพ้ในส่วนประกอบ = รายการใน allergyMatches", sorted(marked) == sorted(x for x in api["allergyMatches"]
          if x in [i["name"].strip() for i in api["ingredients"]]), marked)
    warn.scroll_into_view_if_needed()
    page.screenshot(path=os.path.join(SHOTS, "detail_warning_1440.png"))
    page.locator("section[aria-labelledby=ing-title]").screenshot(path=os.path.join(SHOTS, "detail_highlight_1440.png"))
    guest = b.new_context(viewport={"width": 1440, "height": 900}).new_page()
    guest.goto(f"{BASE}/menu/{mid}"); guest.wait_for_selector(".name"); guest.wait_for_timeout(800)
    check("หน้ารายละเอียด (ไม่ login): ไม่มีแถบเตือน/ไฮไลต์", guest.locator(".allergy-warn").count() == 0 and guest.locator("li.allergen").count() == 0)
    guest.context.close()
