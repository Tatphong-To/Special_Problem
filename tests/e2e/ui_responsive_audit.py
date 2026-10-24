"""ตรวจ responsive ทั้งเว็บ (ไม่ใช่เทสต์ผ่าน/ล้ม — เก็บข้อมูลไปทำรายงาน): ทุกหน้า + pop-up ที่ 360 / 390 / 768 / 1024 / 1440 ทั้ง guest และ login.
วัด: horizontal scroll, element ล้นจอ, ข้อความล้น/ถูกตัด, ปุ่มเล็กกว่า 44×44 (มือถือ), ตัวอักษร < 14px (มือถือ), รูปยืด/บีบ,
pop-up สูงเกินจอแต่เลื่อนไม่ได้. ผล: tests/e2e/shots/responsive/<tag>/findings.json + ภาพเต็มหน้า + ภาพเฉพาะจุด (crops/)
    python ui_responsive_audit.py [tag] [--widths 360,390]
ต้องเปิด backend 8082 + frontend 4300 + mock_ollama 11501 (README.md). ไม่ยิง aroifin.com (stub_images)"""
import e2e_config
import quota_reset; quota_reset.reset(); quota_reset.reset_ai_chat()
import json, os, random, subprocess, sys, time
import requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401
from login_helper import fill_login

TAG = next((a for a in sys.argv[1:] if not a.startswith("--") and not a[0].isdigit()), "before")
WIDTHS = [360, 390, 768, 1024, 1440]
if "--widths" in sys.argv:
    WIDTHS = [int(x) for x in sys.argv[sys.argv.index("--widths") + 1].split(",")]
HEIGHT = {360: 740, 390: 844, 768: 1024, 1024: 768, 1440: 900}
MOBILE = {360, 390}
BASE, API, MOCK, PW = e2e_config.BASE, e2e_config.API, e2e_config.MOCK, e2e_config.PW
OUT = e2e_config.shots(os.path.join("responsive", TAG))
os.makedirs(os.path.join(OUT, "crops"), exist_ok=True)
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)
MENU = "1d4b56dd-3706-4d01-8e1e-db97861fe4db"   # ต้มยำไก่ — มีสินค้า 2 ร้าน (กล่องเปรียบเทียบ)


def sql(q):
    out = subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec", "-tA",
                          "-v", "ON_ERROR_STOP=1"], input=q, capture_output=True, text=True, encoding="utf-8")
    if out.returncode:
        raise RuntimeError(out.stderr)
    return out.stdout.strip()


def H(tok):
    return {"Authorization": f"Bearer {tok}"}


ANSWERS = {"snack": "once", "sweet_drink": "1", "extra_seasoning": "some", "breakfast": "yes", "on_time": "yes", "grazing": "some"}


def make_user(w):
    """บัญชีต่อขนาดจอ (โควตาสุ่ม/วิเคราะห์ และหน้าสุ่มก่อน/หลังสุ่มแยกกัน): โปรไฟล์, ความชอบ, ถูกใจ 2 เมนูวันนี้, ผลวิเคราะห์ 1 ครั้ง"""
    u = f"Resp{w}x{R}"
    tok = requests.post(f"{API}/api/auth/register", json={"username": u, "email": f"{u.lower()}@example.com", "password": PW,
                                                           "confirmPassword": PW}).json()["accessToken"]
    requests.patch(f"{API}/api/users/me", headers=H(tok), json={"age": 30, "gender": "female", "weightKg": 60, "heightCm": 165,
                                                               "allergies": {"keys": ["shrimp"], "custom": ["ผักชี"]}})
    requests.put(f"{API}/api/users/me/food-preferences", headers=H(tok), json={"preferences": ["spicy", "noodle"]})
    for m in sql("select menu_id from recipe where image_url like 'http%' order by menu_name limit 2").split("\n"):
        requests.post(f"{API}/api/recipes/{m}/like", headers=H(tok))
    requests.get(f"{MOCK}/__mode?delay=0.1&fail=0")
    body = {"date": sql("select (now() at time zone 'Asia/Bangkok')::date"), "weightKg": 60, "heightCm": 165, "age": 30,
            "gender": "female", "answers": ANSWERS}
    aid = requests.post(f"{API}/api/analyses", headers=H(tok), json=body).json()["id"]
    for _ in range(60):
        if requests.get(f"{API}/api/analyses/{aid}/status", headers=H(tok)).json()["status"] in ("DONE", "FAILED"):
            break
        time.sleep(0.2)
    return u, tok, aid, body


# ---------- การวัด (รันในหน้า) ----------
MEASURE = r"""(mobile) => {
  const W = document.documentElement.clientWidth, Hh = innerHeight;
  const sel = el => {
    if (!el || el === document.body) return 'body';
    const cls = [...el.classList].filter(c => !c.startsWith('ng-')).slice(0, 2).join('.');
    const host = el.closest('[_nghost-ng-c], app-root *') ? '' : '';
    let s = el.tagName.toLowerCase() + (el.id ? '#' + el.id : '') + (cls ? '.' + cls : '');
    const comp = el.closest('[ng-version], body > *') ? '' : '';
    let p = el.parentElement, depth = 0, chain = s;
    while (p && depth < 2 && p !== document.body) {
      const pc = [...p.classList].filter(c => !c.startsWith('ng-'))[0];
      if (p.tagName.includes('-') || pc) { chain = (p.tagName.includes('-') ? p.tagName.toLowerCase() : p.tagName.toLowerCase() + '.' + pc) + ' > ' + chain; depth++; }
      p = p.parentElement;
    }
    return chain;
  };
  const visible = el => {
    const r = el.getBoundingClientRect(); if (r.width < 1 || r.height < 1) return false;
    const cs = getComputedStyle(el); return cs.visibility !== 'hidden' && cs.display !== 'none' && +cs.opacity > 0.05;
  };
  const clipped = el => {   // มีบรรพบุรุษที่ตัด overflow แนวนอน (ตั้งใจ เช่น carousel) → ไม่นับว่าล้นจอ
    for (let p = el.parentElement; p && p !== document.documentElement; p = p.parentElement) {
      const ox = getComputedStyle(p).overflowX;
      if (ox === 'hidden' || ox === 'auto' || ox === 'scroll' || ox === 'clip') {
        const r = p.getBoundingClientRect(); if (r.right <= W + 1 && r.left >= -1) return true;
      }
      if (getComputedStyle(p).position === 'fixed') break;
    }
    return false;
  };
  const all = [...document.querySelectorAll('body *')].filter(el => !['SCRIPT', 'STYLE', 'svg', 'path', 'circle', 'rect', 'line', 'g', 'text'].includes(el.tagName) && !(el instanceof SVGElement) && visible(el));
  const res = { width: W, hscroll: document.documentElement.scrollWidth - W, offscreen: [], textOverflow: [], truncated: [],
                smallTargets: [], smallText: [], stretched: [], dialogs: [] };
  const seen = new Set();
  for (const el of all) {
    const r = el.getBoundingClientRect();
    if ((r.right > W + 1 || r.left < -1) && !clipped(el)) {
      const parentOff = el.parentElement && (() => { const pr = el.parentElement.getBoundingClientRect(); return pr.right > W + 1 || pr.left < -1; })();
      if (!parentOff) res.offscreen.push({ sel: sel(el), left: Math.round(r.left), right: Math.round(r.right), box: [r.left, r.top, r.width, r.height] });
    }
    const cs = getComputedStyle(el);
    const ownText = [...el.childNodes].some(n => n.nodeType === 3 && n.textContent.trim().length > 1);
    // ::after ของ .hit44 (พื้นที่กดบนมือถือ) ทำให้ scrollWidth เกินโดยข้อความไม่ล้น → ตัวที่มี .hit44 วัดความกว้างข้อความด้วย Range แทน
    const hasHit = el.matches('.hit44') || !!el.querySelector('.hit44');
    const textW = () => { const rg = document.createRange(); rg.selectNodeContents(el); return rg.getBoundingClientRect().width; };
    if (ownText && el.scrollWidth > el.clientWidth + 2 && el.clientWidth > 0 && !['INPUT', 'TEXTAREA', 'SELECT'].includes(el.tagName)
        && (!hasHit || textW() > el.clientWidth + 2)) {
      const item = { sel: sel(el), text: el.textContent.trim().slice(0, 40), sw: el.scrollWidth, cw: el.clientWidth, box: [r.left, r.top, r.width, r.height] };
      if (cs.textOverflow === 'ellipsis') res.truncated.push(item);
      else if (cs.overflowX === 'visible') res.textOverflow.push(item);
      else res.truncated.push(item);
    }
    if (ownText && cs.overflowY === 'hidden' && el.scrollHeight > el.clientHeight + 3 && el.clientHeight > 0 && cs.webkitLineClamp === 'none')
      res.truncated.push({ sel: sel(el), text: el.textContent.trim().slice(0, 40), vertical: true, box: [r.left, r.top, r.width, r.height] });
    if (mobile) {
      // label ไม่นับ (เป้าหมายจริงคือ input ที่วัดแยกอยู่แล้ว); พื้นที่กดจริง = กล่อง + ::before/::after ที่ position:absolute
      // (ถ้าตัวเองไม่ overflow:hidden — ไม่งั้น pseudo ถูกตัด)
      const interactive = el.matches('a[href], button, input:not([type=hidden]), select, textarea, [role=button], [role=link], [role=radio]');
      let ew = r.width, eh = r.height;
      if (interactive && cs.overflow === 'visible') {
        for (const ps of ['::before', '::after']) {
          const pc = getComputedStyle(el, ps);
          if (pc.content !== 'none' && pc.position === 'absolute') { ew = Math.max(ew, parseFloat(pc.width) || 0); eh = Math.max(eh, parseFloat(pc.height) || 0); }
        }
      }
      if (interactive && (ew < 43.5 || eh < 43.5) && !el.closest('.sr-only')) {
        const inlineLink = el.tagName === 'A' && cs.display === 'inline' && el.parentElement && el.parentElement.textContent.trim().length > el.textContent.trim().length + 10;
        const inputInBox = ['INPUT', 'SELECT', 'TEXTAREA'].includes(el.tagName) && r.height >= 36;
        const key = sel(el) + (el.textContent || el.getAttribute('aria-label') || '').trim().slice(0, 20);
        if (!seen.has(key) && !inlineLink && !(el.type === 'radio' || el.type === 'checkbox') && !inputInBox) {
          seen.add(key);
          res.smallTargets.push({ sel: sel(el), label: (el.getAttribute('aria-label') || el.textContent || el.value || '').trim().slice(0, 30), w: Math.round(ew), h: Math.round(eh), box: [r.left, r.top, r.width, r.height] });
        }
      }
      const fs = parseFloat(cs.fontSize);
      if (ownText && fs < 14 && !el.closest('.sr-only') && !(el.closest('[aria-hidden=true]'))) {
        res.smallText.push({ sel: sel(el), fs, text: [...el.childNodes].filter(n => n.nodeType === 3).map(n => n.textContent.trim()).join(' ').slice(0, 30), box: [r.left, r.top, r.width, r.height] });
      }
    }
    if (el.tagName === 'IMG' && el.naturalWidth > 0 && (cs.objectFit === 'fill' || cs.objectFit === '')) {
      const nr = el.naturalWidth / el.naturalHeight, rr = r.width / r.height;
      if (Math.abs(rr - nr) / nr > 0.03) res.stretched.push({ sel: sel(el), src: el.getAttribute('src').slice(-40), natural: [el.naturalWidth, el.naturalHeight], shown: [Math.round(r.width), Math.round(r.height)], box: [r.left, r.top, r.width, r.height] });
    }
  }
  for (const d of document.querySelectorAll('[role=dialog], [role=alertdialog], .mini-dialog, .dropdown[role=menu], #user-menu')) {
    if (!visible(d)) continue;
    const r = d.getBoundingClientRect();
    let scroller = false;
    for (let p = d; p && p !== document.body; p = p.parentElement) {
      const oy = getComputedStyle(p).overflowY; if ((oy === 'auto' || oy === 'scroll') && p.scrollHeight > p.clientHeight) { scroller = true; break; }
    }
    res.dialogs.push({ sel: sel(d), top: Math.round(r.top), bottom: Math.round(r.bottom), left: Math.round(r.left), right: Math.round(r.right),
                       vh: Hh, overflows: r.bottom > Hh + 1 || r.top < -1 || r.right > W + 1 || r.left < -1, scrollable: scroller,
                       box: [r.left, r.top, r.width, r.height] });
  }
  return res;
}"""

results = []


def record(page, state, w, who):
    page.wait_for_timeout(500)
    data = page.evaluate(MEASURE, w in MOBILE)
    name = f"{state}_{w}_{who}"
    page.screenshot(path=os.path.join(OUT, name + ".png"), full_page=True)
    data.update({"state": state, "width": w, "who": who, "url": page.url.replace(BASE, ""), "shot": name + ".png"})
    # ภาพเฉพาะจุด (สูงสุด 6 จุดต่อสถานะ)
    crops = []
    targets = [("offscreen", x) for x in data["offscreen"][:3]] + [("textOverflow", x) for x in data["textOverflow"][:2]] \
        + [("stretched", x) for x in data["stretched"][:2]] + [("dialog", x) for x in data["dialogs"] if x["overflows"] and not x["scrollable"]]
    for i, (kind, item) in enumerate(targets[:6]):
        x, y, bw, bh = item["box"]
        sy = page.evaluate("scrollY")
        clip = {"x": max(0, x - 12), "y": max(0, y + sy - 12), "width": min(w, bw + 24) or 50, "height": min(1600, bh + 24) or 50}
        fn = f"crops/{name}_{kind}{i}.png"
        try:
            page.screenshot(path=os.path.join(OUT, fn), clip=clip, full_page=True)
            item["crop"] = fn
        except Exception:
            pass
    results.append(data)
    print(f"{name:42} hscroll={data['hscroll']:4} off={len(data['offscreen']):2} txt={len(data['textOverflow']):2} "
          f"small={len(data['smallTargets']):3} font={len(data['smallText']):3} img={len(data['stretched'])} dlg={len(data['dialogs'])}", flush=True)


def go(page, path, wait):
    page.goto(f"{BASE}{path}", wait_until="domcontentloaded")
    page.wait_for_selector(wait, timeout=15000)


def safe(fn, *a):
    try:
        fn(*a)
    except Exception as e:
        print("  ! skipped:", fn.__name__, a[1:3], str(e).split("\n")[0][:120], flush=True)


def guest_states(page, w):
    go(page, "/", ".dish-img"); record(page, "landing", w, "guest")
    go(page, "/home", ".hero-img"); record(page, "home", w, "guest")
    if page.locator(".menu-toggle").is_visible():   # เมนู ☰ (≤ 767px)
        page.click(".menu-toggle"); page.wait_for_selector(".nav-links.open"); record(page, "navbar-menu-open", w, "guest")
        page.click(".menu-toggle")
    go(page, "/login", "#login-username"); record(page, "login", w, "guest")
    page.click("text=ลืมรหัสผ่าน?"); page.wait_for_selector(".fp-dialog"); record(page, "popup-forgot-password", w, "guest")
    go(page, "/register", "#reg-username"); record(page, "register", w, "guest")
    go(page, "/recommend/random", ".fpd-dialog"); record(page, "popup-preferences-step1", w, "guest")
    page.click(".fpd-card[data-key='noodle']"); page.click(".fpd-submit"); page.wait_for_selector(".fpa-actions")
    page.wait_for_timeout(300); record(page, "popup-preferences-step2", w, "guest")
    page.click(".fpa-actions .fpd-submit"); page.wait_for_selector(".spin-btn"); record(page, "random-before-spin", w, "guest")
    go(page, f"/menu/{MENU}", ".name"); record(page, "menu-detail", w, "guest")
    go(page, "/recommend/ai", "#ai-title"); record(page, "ai-chat-start", w, "guest")
    page.fill("#ai-input", "ต้มยำ"); page.press("#ai-input", "Enter")
    page.wait_for_selector(".row.bot:not([aria-busy]) .menu", timeout=20000); record(page, "ai-chat-answer", w, "guest")
    page.click(".menu .btn-like"); page.wait_for_selector(".mini-dialog"); record(page, "popup-ai-guest-like", w, "guest")
    go(page, "/analysis", ".guest-login, .groups"); record(page, "analysis-landing", w, "guest")
    go(page, "/history", "main"); page.wait_for_timeout(800); record(page, "history", w, "guest")
    go(page, "/no-such-page", "body"); page.wait_for_timeout(800); record(page, "not-found", w, "guest")


def user_states(page, w, u, tok, aid, body):
    go(page, "/login?returnUrl=%2Fhome", "#login-username"); fill_login(page, u, PW)
    page.wait_for_function("location.pathname === '/home'", timeout=10000); page.wait_for_selector(".hero-img")
    record(page, "home", w, "user")
    if page.locator(".profile-btn").count():
        page.click(".profile-btn"); page.wait_for_selector("#user-menu"); record(page, "navbar-user-menu", w, "user"); page.keyboard.press("Escape")
    go(page, "/recommend/random", ".spin-btn:enabled"); record(page, "random-before-spin", w, "user")
    page.click(".adjust-link"); page.wait_for_selector(".fpd-dialog"); record(page, "popup-preferences-adjust", w, "user")
    page.keyboard.press("Escape"); page.wait_for_timeout(300)
    page.click(".spin-btn"); page.wait_for_selector(".result-title", timeout=20000); page.wait_for_timeout(800)
    record(page, "random-after-spin", w, "user")
    go(page, f"/menu/{MENU}", ".name"); record(page, "menu-detail", w, "user")
    if page.locator("button.ing").count():
        page.locator("button.ing").first.click(); page.wait_for_selector("app-ingredient-shop .shop"); page.wait_for_timeout(300)
        record(page, "popup-ingredient-shop", w, "user"); page.keyboard.press("Escape")
    go(page, "/recommend/ai", "#ai-title")
    page.click(".chip:has-text('ขอ 3 เมนูคลีน')"); page.wait_for_selector(".row.bot:not([aria-busy]) .menu", timeout=20000)
    record(page, "ai-chat-answer", w, "user")
    go(page, "/analysis", ".groups"); record(page, "analysis-landing", w, "user")
    go(page, "/analysis/review", ".meal-list .meal"); record(page, "analysis-review", w, "user")
    page.click(".list-tools .add-btn"); page.wait_for_selector("[role=dialog]"); page.fill("#am-search", "ข้าวผัด")
    page.wait_for_selector(".am-item", timeout=8000); record(page, "popup-add-meal", w, "user"); page.keyboard.press("Escape")
    page.click(".actions .btn-primary"); page.wait_for_selector(".ad-dialog"); record(page, "popup-analysis-step1", w, "user")
    page.click(".ad-primary"); page.wait_for_selector(".questions"); page.wait_for_timeout(300)
    record(page, "popup-analysis-step2", w, "user"); page.keyboard.press("Escape")
    requests.get(f"{MOCK}/__mode?delay=60")
    pid = requests.post(f"{API}/api/analyses", headers=H(tok), json=body).json().get("id")
    if pid:
        go(page, f"/analysis/processing/{pid}", ".steps"); record(page, "analysis-processing", w, "user")
    requests.get(f"{MOCK}/__mode?delay=0.1")
    go(page, f"/analysis/result/{aid}", ".advice-box"); record(page, "analysis-result", w, "user")
    go(page, "/history", ".a-table, .history"); page.wait_for_timeout(800); record(page, "history", w, "user")
    go(page, "/history/liked", "main"); page.wait_for_timeout(800); record(page, "history-liked", w, "user")
    go(page, "/profile/dashboard", ".cards"); page.wait_for_timeout(600); record(page, "dashboard", w, "user")
    go(page, "/profile", ".bmi-row"); record(page, "profile", w, "user")
    page.click(".section >> nth=0 >> .edit-link"); page.wait_for_selector("#pf-weight"); record(page, "profile-edit", w, "user")
    if page.locator(".email-readonly .email-action").count():
        page.click(".email-readonly .email-action"); page.wait_for_selector("[role=dialog]"); page.wait_for_timeout(300)
        record(page, "popup-change-email", w, "user"); page.keyboard.press("Escape"); page.wait_for_timeout(300)
    page.click(".section >> nth=0 >> .form-cancel"); page.wait_for_timeout(400)
    if page.locator("#pw-edit-btn").count():
        page.click("#pw-edit-btn"); page.wait_for_timeout(500)
        if page.locator("[role=dialog]").count():
            record(page, "popup-change-password", w, "user")
        page.keyboard.press("Escape"); page.wait_for_timeout(300)
    page.click(".profile-btn"); page.click("#user-menu >> text=ออกจากระบบ"); page.wait_for_selector(".cd-dialog")
    record(page, "popup-confirm-logout", w, "user")


with sync_playwright() as p:
    b = p.chromium.launch()
    for w in WIDTHS:
        u, tok, aid, body = make_user(w)
        for who in ("guest", "user"):
            ctx = b.new_context(viewport={"width": w, "height": HEIGHT[w]}, is_mobile=w in MOBILE, has_touch=w in MOBILE)
            page = ctx.new_page()
            if who == "guest":
                safe(guest_states, page, w)
            else:
                safe(user_states, page, w, u, tok, aid, body)
            ctx.close()
    b.close()

json.dump(results, open(os.path.join(OUT, "findings.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)
sql(f"delete from users where username like 'Resp%x{R}'")
print("states:", len(results), "→", os.path.join(OUT, "findings.json"))
