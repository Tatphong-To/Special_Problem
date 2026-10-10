"""Playwright: หน้าผลการวิเคราะห์ (/analysis/result/:id) — การ์ด 5 หมู่ (ครบ = เขียว / ไม่ครบ = แดง + contrast), ไอคอนคะแนน 4 ด้านเป็นรูป
(โหลดไม่ได้ → emoji เดิม), กรอบคำแนะนำกว้างเท่าการ์ดคะแนน + ชิดซ้าย ที่ 1440/1024/390. ผลวิเคราะห์ใส่ตรงเข้า DB (ไม่เรียก LLM).
ต้องเปิด backend 8082 + frontend 4300. ไม่พิมพ์รหัสผ่าน/token."""
import e2e_config
import json, os, random, subprocess, uuid
from datetime import datetime, timedelta, timezone
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401 — ดัก aroifin.com
from login_helper import fill_login

BASE, API, PW = e2e_config.BASE, e2e_config.API, e2e_config.PW
SHOTS = e2e_config.shots("shots_analysis_result")
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชี/ข้อมูลของรอบนี้ตอนจบ แม้ล้มกลางทาง
TODAY = datetime.now(timezone(timedelta(hours=7))).date()
SCORE_KEYS = ["beneficial", "limit", "sweet-fat-salt", "pattern"]
results = []
import atexit
atexit.register(lambda: print(chr(10).join(results)) if results and not results[-1].startswith("DONE") else None)


def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


def sql(q):
    out = subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec",
                          "-tA", "-v", "ON_ERROR_STOP=1"], input=q, capture_output=True, text=True, encoding="utf-8")
    if out.returncode:
        raise RuntimeError(out.stderr)
    return out.stdout.strip()


def insert(uid, day, missing):
    present = [g for g in ("protein", "carb", "mineral", "vitamin", "fat") if g not in missing]
    aid = str(uuid.uuid4())
    advice = ("วันนี้คุณกินโปรตีนและคาร์โบไฮเดรตได้ดี ลองเพิ่มผักใบเขียวและผลไม้สด เช่น ส้ม ฝรั่ง หรือผักต้มจิ้มน้ำพริก "
              "เพื่อให้ได้วิตามินและใยอาหารครบถ้วน และดื่มน้ำเปล่าแทนเครื่องดื่มหวานในมื้อถัดไป")
    sql(f"""insert into eating_analysis (id, user_id, analysis_date, status, step, weight_kg, height_cm, age, gender, bmi, bmi_category,
            food_groups, score_beneficial, score_limit, score_sweet_fat_salt, score_pattern, total_score, level, advice, advice_source,
            created_at, finished_at) values ('{aid}', '{uid}', '{day}', 'DONE', 3, 60, 165, 30, 'female', 22.0, 'ปกติ',
            '{json.dumps({"missing": missing, "present": present})}'::jsonb, 20, 18, 15, 17, 70, 'GOOD', '{advice}', 'template', now(), now())""")
    return aid


def contrast(rgb):
    def lin(c):
        c /= 255
        return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4
    r, g, b = [int(x) for x in rgb.strip("rgba() ").split(",")[:3]]
    lum = 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
    return (1.05) / (lum + 0.05)


def card_state(page):
    return page.evaluate("""() => {
      const h = document.querySelector('.pair-left h2'), s = document.querySelector('.pair-left .siren');
      return { text: h.textContent.trim(), color: getComputedStyle(h).color, sirenCls: s.className,
               stroke: getComputedStyle(s.querySelector('svg')).stroke, bg: getComputedStyle(s).backgroundColor };
    }""")


def edges(page):
    return page.evaluate("""() => {
      const a = document.querySelector('.scores').getBoundingClientRect(), b = document.querySelector('.advice-box').getBoundingClientRect();
      return { sl: a.left, sr: a.right, al: b.left, ar: b.right, align: getComputedStyle(document.querySelector('.advice-box')).textAlign };
    }""")


def icons(page):
    return page.evaluate("""() => [...document.querySelectorAll('.bar-row')].map(r => {
      const box = r.querySelector('.bar-icon'), img = box.querySelector('img'), b = box.getBoundingClientRect();
      return { label: r.querySelector('.bar-label span').textContent.trim(), w: Math.round(b.width), h: Math.round(b.height),
               img: img ? { src: img.getAttribute('src'), alt: img.alt, ok: img.complete && img.naturalWidth > 0 } : null,
               text: img ? '' : box.textContent.trim() };
    })""")


u = f"ARes{R}"
reg = requests.post(f"{API}/api/auth/register", json={"username": u, "email": f"{u.lower()}@example.com", "password": PW, "confirmPassword": PW})
assert reg.status_code == 201, reg.text
tok = reg.json()["accessToken"]
uid = sql(f"select id from users where username='{u}'")
complete_id = insert(uid, TODAY, [])
partial_id = insert(uid, TODAY - timedelta(days=1), ["vitamin", "fat"])
api = requests.get(f"{API}/api/analyses/{complete_id}", headers={"Authorization": f"Bearer {tok}"}).json()
emoji = {c["key"]: c["icon"] for c in api["scores"]["categories"]}
check("API: complete=true / false ตามที่ใส่", api["complete"] is True and requests.get(
    f"{API}/api/analyses/{partial_id}", headers={"Authorization": f"Bearer {tok}"}).json()["complete"] is False)

with sync_playwright() as p:
    b = p.chromium.launch()
    for w, h in [(1440, 900), (1024, 768), (390, 844)]:
        ctx = b.new_context(viewport={"width": w, "height": h})
        page = ctx.new_page()
        page.goto(f"{BASE}/login", wait_until="domcontentloaded"); fill_login(page, u, PW); page.wait_for_url("**/home")
        for case, aid in (("ครบ", complete_id), ("ไม่ครบ", partial_id)):
            page.goto(f"{BASE}/analysis/result/{aid}", wait_until="domcontentloaded")
            page.wait_for_selector(".advice-box"); page.wait_for_load_state("networkidle"); page.wait_for_timeout(300)
            st = card_state(page)
            if case == "ครบ":
                check(f"{w} ครบ: หัวข้อ 'กินครบ 5 หมู่วันนี้' สีเขียว + ไอคอนเขียว",
                      st["text"] == "กินครบ 5 หมู่วันนี้" and st["color"] == "rgb(47, 74, 16)" and "tone-good" in st["sirenCls"]
                      and st["stroke"] == "rgb(47, 74, 16)" and st["bg"] == "rgb(230, 244, 200)", st)
            else:
                check(f"{w} ไม่ครบ: หัวข้อ 'กินไม่ครบ 5 หมู่…' สีแดง + ไซเรนแดง",
                      st["text"].startswith("กินไม่ครบ 5 หมู่") and st["color"] == "rgb(155, 28, 28)" and "tone-bad" in st["sirenCls"]
                      and st["stroke"] == "rgb(155, 28, 28)" and st["bg"] == "rgb(252, 218, 218)", st)
                check(f"{w} ไม่ครบ: ไซเรนเป็นรูปไซเรน (ไม่ใช่เครื่องหมายถูก)", page.locator(".siren.tone-bad svg path").count() == 1
                      and page.locator(".siren.tone-bad svg circle").count() == 0)
            check(f"{w} {case}: ตัวอักษรหัวข้อบนพื้นขาว contrast ≥ 4.5:1", contrast(st["color"]) >= 4.5, round(contrast(st["color"]), 2))
            e = edges(page)
            check(f"{w} {case}: กรอบคำแนะนำขอบซ้าย/ขวาตรงการ์ดคะแนน", abs(e["sl"] - e["al"]) <= 1 and abs(e["sr"] - e["ar"]) <= 1, e)
            check(f"{w} {case}: ข้อความคำแนะนำชิดซ้าย", e["align"] in ("left", "start"), e["align"])
            ic = icons(page)
            check(f"{w} {case}: ไอคอน 4 ด้านเป็นรูปจาก score/*.webp โหลดได้ + alt = ชื่อด้าน",
                  len(ic) == 4 and all(x["img"] and x["img"]["ok"] and x["img"]["alt"] == x["label"]
                                       and x["img"]["src"] == f"images/analysis/score/{k}.webp" for x, k in zip(ic, SCORE_KEYS)), ic)
            check(f"{w} {case}: ขนาดไอคอนเท่าเดิม 38×38", all((x["w"], x["h"]) == (38, 38) for x in ic), [(x["w"], x["h"]) for x in ic])
            sw = page.evaluate("document.documentElement.scrollWidth")
            check(f"{w} {case}: ไม่มี scroll แนวนอน", sw <= w, sw)
            if w in (1440, 390):
                tag = "complete" if case == "ครบ" else "incomplete"
                page.screenshot(path=os.path.join(SHOTS, f"result_{tag}_{w}.png"), full_page=True)
        ctx.close()

    # ---- รูปไอคอนโหลดไม่ได้ → emoji เดิม ----
    for w, h in [(1440, 900), (390, 844)]:
        ctx = b.new_context(viewport={"width": w, "height": h})
        ctx.route("**/images/analysis/score/*", lambda r: r.fulfill(status=404, body="x"))
        page = ctx.new_page()
        page.goto(f"{BASE}/login", wait_until="domcontentloaded"); fill_login(page, u, PW); page.wait_for_url("**/home")
        page.goto(f"{BASE}/analysis/result/{complete_id}", wait_until="domcontentloaded")
        page.wait_for_selector(".advice-box"); page.wait_for_load_state("networkidle"); page.wait_for_timeout(300)
        ic = icons(page)
        check(f"{w} รูป 404: ไอคอนกลับเป็น emoji เดิมครบ 4 ด้าน", len(ic) == 4 and all(x["img"] is None and x["text"] == emoji[k]
                                                                               for x, k in zip(ic, SCORE_KEYS)), ic)
        check(f"{w} รูป 404: ขนาดไอคอนยัง 38×38", all((x["w"], x["h"]) == (38, 38) for x in ic))
        page.locator(".scores").screenshot(path=os.path.join(SHOTS, f"scores_emoji_fallback_{w}.png"))
        ctx.close()
    b.close()

fails = [x for x in results if x.startswith("FAIL")]
results.append(f"DONE  {len(results) - len(fails)}/{len(results)} passed")
print(chr(10).join(results))
