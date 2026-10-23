"""ประเมินแชตแนะนำเมนู AI กับเว็บจริง — ถามตาม tests/ai-eval/cases.json แล้วตรวจคำตอบด้วยโค้ด

  python tests/ai-eval/run.py https://kinraidee.tech
  python tests/ai-eval/run.py http://localhost:8190 --cases tests/ai-eval/cases.json

- สมัครบัญชีทดสอบใหม่ทุกครั้ง (aieval<สุ่ม> / aieval_<สุ่ม>@example.com — @example.com ไม่ถูกนับในหน้าแอดมิน) เพื่อไม่ใช้โควตา guest
  ใช้โควตาแชตของบัญชีนี้ 1 ครั้งต่อข้อ (ผู้ใช้ 30/วัน — 10 ข้อพอ)
- ถามทีละข้อ (Ollama บนโน้ตบุ๊กตอบได้ทีละคำขอ) แต่ละข้อรอได้ถึง 100 วิ (backend ตัดที่ LLM_TIMEOUT = 45 วิ แล้วใช้ fallback)
- รายงาน: ตาราง markdown ทั้งบนจอและใน $GITHUB_STEP_SUMMARY (ถ้ามี)
- exit code: 0 = ผ่านทุกข้อ หรือทุกข้อเป็น fallback (โน้ตบุ๊ก/Ollama น่าจะปิด → warning); 1 = มีข้อไม่ผ่าน / เรียก API ไม่ได้
- ไม่มี API ลบบัญชี — ท้ายรายงานพิมพ์คำสั่ง SQL ลบบัญชีทดสอบ (deploy/README.md หัวข้อ "ประเมิน AI")
stdlib อย่างเดียว
"""
import argparse
import http.cookiejar
import json
import os
import random
import re
import string
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")   # console Windows (cp1252) พิมพ์ภาษาไทยไม่ได้

THAI = re.compile(r"[\u0E00-\u0E7F]")
LATIN = re.compile(r"[A-Za-z]")
CJK = re.compile(r"[\u3040-\u30FF\u3400-\u4DBF\u4E00-\u9FFF\uAC00-\uD7AF]")
GHA = os.environ.get("GITHUB_ACTIONS") == "true"


class Api:
    def __init__(self, base):
        self.base = base.rstrip("/")
        self.token = None
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))

    def call(self, method, path, body=None, timeout=30):
        data = None if body is None else json.dumps(body).encode("utf-8")
        req = urllib.request.Request(self.base + path, data=data, method=method)
        if data is not None:
            req.add_header("Content-Type", "application/json")
        if self.token:
            req.add_header("Authorization", "Bearer " + self.token)
        try:
            with self.opener.open(req, timeout=timeout) as res:
                raw = res.read().decode("utf-8")
                return res.status, (json.loads(raw) if raw else None)
        except urllib.error.HTTPError as e:
            raw = e.read().decode("utf-8", "replace")
            try:
                return e.code, json.loads(raw)
            except ValueError:
                return e.code, raw[:200]


def rand(n, alphabet=string.ascii_lowercase + string.digits):
    return "".join(random.choice(alphabet) for _ in range(n))


def create_account(api):
    """สมัคร + login — รหัสผ่านตามกฎ backend: 9 ตัว = พิมพ์ใหญ่ 1, พิมพ์เล็ก 1, ตัวเลข 6, อักขระพิเศษ 1"""
    suffix = rand(10)
    username = "aieval" + suffix
    pw = "Ae" + rand(6, string.digits) + "!"
    st, r = api.call("POST", "/api/auth/register", {"username": username, "email": f"aieval_{suffix}@example.com",
                                                      "password": pw, "confirmPassword": pw, "rememberMe": False})
    if st != 201:
        raise SystemExit(f"สมัครบัญชีทดสอบไม่สำเร็จ: HTTP {st} {r}")
    st, r = api.call("POST", "/api/auth/login", {"username": username, "password": pw})
    if st != 200 or not isinstance(r, dict) or not r.get("accessToken"):
        raise SystemExit(f"login บัญชีทดสอบไม่สำเร็จ: HTTP {st}")
    api.token = r["accessToken"]
    return username


def set_allergies(api, username, keys):
    st, r = api.call("PATCH", "/api/users/me", {"username": username, "allergies": {"keys": keys, "custom": []}})
    if st != 200:
        raise RuntimeError(f"ตั้งอาหารที่แพ้ไม่สำเร็จ: HTTP {st} {r}")


class Details:
    """GET /api/recipes/{id} (มี ingredients + allergyMatches ตามโปรไฟล์บัญชีทดสอบ) — cache ต่อข้อ"""

    def __init__(self, api):
        self.api, self.cache = api, {}

    def get(self, rid):
        if rid not in self.cache:
            st, r = self.api.call("GET", f"/api/recipes/{rid}")
            self.cache[rid] = r if st == 200 and isinstance(r, dict) else {}
        return self.cache[rid]


def without(text, spec, sets):
    """ลบวลียกเว้น (spec.except — เช่น "เนยถั่ว" ไม่ใช่นม) ออกก่อนเทียบคำ แบบเดียวกับ except ใน allergens.yml"""
    for e in sorted(sets.get(spec.get("except"), []), key=len, reverse=True):
        text = text.replace(e, " ")
    return text


def recipe_matches(recipe, spec, sets, details):
    """เมนูตรง spec ถ้าเจอข้อใดข้อหนึ่ง: tag / คำในชื่อเมนู / คำในชื่อวัตถุดิบ → (bool, เหตุที่ตรง)"""
    tags = set(recipe.get("tags") or [])
    for t in sets.get(spec.get("tags"), []):
        if t in tags:
            return True, f"tag {t}"
    name = without(f"{recipe.get('displayName') or ''} {recipe.get('menuName') or ''}", spec, sets)
    for w in sets.get(spec.get("name_words"), []):
        if w in name:
            return True, f"ชื่อมี '{w}'"
    if spec.get("ingredient_words"):
        names = [i.get("name") or i.get("ingredientName") or i.get("rawText") or ""
                 for i in details.get(recipe["id"]).get("ingredients") or []]
        for w in sets.get(spec["ingredient_words"], []):
            hit = next((n for n in names if w in without(n, spec, sets)), None)
            if hit:
                return True, f"วัตถุดิบ '{hit}'"
    return False, ""


def evaluate(case, status, r, took, sets, details):
    """→ (ผ่าน?, [เหตุผล])"""
    exp = case.get("expect", {})
    why = []
    if status != 200 or not isinstance(r, dict):
        return False, [f"HTTP {status}: {str(r)[:120]}"]
    recipes = r.get("recipes") or []
    reply = (r.get("reply") or "").strip()
    if not reply:
        why.append("reply ว่าง")
    if "recipes" in exp and len(recipes) != exp["recipes"]:
        why.append(f"ได้ {len(recipes)} เมนู (คาด {exp['recipes']})")
    if "min_recipes" in exp and len(recipes) < exp["min_recipes"]:
        why.append(f"ได้ {len(recipes)} เมนู (คาดอย่างน้อย {exp['min_recipes']})")
    if "off_topic" in exp and bool(r.get("offTopic")) != exp["off_topic"]:
        why.append(f"offTopic={r.get('offTopic')} (คาด {exp['off_topic']})")
    if exp.get("thai_reply"):
        th, la = len(THAI.findall(reply)), len(LATIN.findall(reply))
        if th < 10 or th < la:
            why.append(f"reply ไม่ใช่ภาษาไทย (ไทย {th} / ละติน {la} ตัว)")
        if CJK.search(reply):
            why.append("reply มีอักษร CJK")
    if "notice_contains" in exp and exp["notice_contains"] not in " ".join(r.get("notices") or []):
        why.append(f"ไม่มีข้อความแจ้ง \"{exp['notice_contains']}\"")
    if "meals" in exp:
        got = sorted(g.get("meal") for g in r.get("groups") or [] if g.get("recipes"))
        if got != sorted(exp["meals"]):
            why.append(f"มื้อที่ได้ {got or '-'} (คาด {sorted(exp['meals'])})")
    if "any_recipe" in exp and recipes:
        if not any(recipe_matches(x, exp["any_recipe"], sets, details)[0] for x in recipes):
            why.append("ไม่มีเมนูไหนตรงเงื่อนไข: " + ", ".join(x.get("displayName", "?") for x in recipes))
    if "all_recipes" in exp:
        miss = [x.get("displayName", "?") for x in recipes if not recipe_matches(x, exp["all_recipes"], sets, details)[0]]
        if miss:
            why.append("ไม่ตรงเงื่อนไข: " + ", ".join(miss))
    if "no_recipe" in exp:
        bad = []
        for x in recipes:
            hit, how = recipe_matches(x, exp["no_recipe"], sets, details)
            if hit:
                bad.append(f"{x.get('displayName', '?')} ({how})")
        if bad:
            why.append("มีเมนูต้องห้าม: " + ", ".join(bad))
    if exp.get("no_allergy_matches"):
        bad = [f"{x.get('displayName', '?')} ({', '.join(m)})" for x in recipes
               if (m := details.get(x["id"]).get("allergyMatches") or [])]
        if bad:
            why.append("เมนูมีของที่แพ้: " + ", ".join(bad))
    return not why, why


def cell(text):
    return str(text).replace("|", "\\|").replace("\n", " ")


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("base_url")
    ap.add_argument("--cases", default=str(Path(__file__).with_name("cases.json")))
    args = ap.parse_args()

    spec = json.loads(Path(args.cases).read_text(encoding="utf-8"))
    sets, cases = spec["sets"], spec["cases"]
    api = Api(args.base_url)
    username = create_account(api)
    print(f"บัญชีทดสอบ: {username} · {len(cases)} ข้อ · {api.base}\n")

    rows, results = [], []
    remaining = None
    for case in cases:
        details = Details(api)
        status, r, took = None, None, 0.0
        try:
            if case.get("profile_allergies"):
                set_allergies(api, username, case["profile_allergies"])
            started = time.monotonic()
            status, r = api.call("POST", "/api/recommend/ai/chat", {"message": case["message"], "history": []}, timeout=100)
            took = time.monotonic() - started
            ok, why = evaluate(case, status, r, took, sets, details)
        except Exception as e:  # noqa: BLE001 — ข้อเดียวพังไม่หยุดทั้งชุด
            ok, why = False, [f"{type(e).__name__}: {e}"]
        finally:
            if case.get("profile_allergies"):
                try:
                    set_allergies(api, username, [])
                except Exception as e:  # noqa: BLE001
                    print(f"  ล้างอาหารที่แพ้ไม่สำเร็จ: {e}")
        source = r.get("source", "-") if isinstance(r, dict) else "-"
        if isinstance(r, dict) and "remaining" in r:
            remaining = r["remaining"]
        names = ", ".join(x.get("displayName", "?") for x in (r.get("recipes") or [])) if isinstance(r, dict) else ""
        results.append({"id": case["id"], "source": source, "ok": ok, "took": took})
        mark = "✅" if ok else "❌"
        print(f"{mark} [{source:8}] {took:5.1f}s  {case['id']}: {case['message']}")
        print(f"    เมนู: {names or '-'}")
        for w in why:
            print(f"    - {w}")
        rows.append(f"| {cell(case['message'])} | {source} | {mark} | {cell('; '.join(why) or names or '-')} | {took:.1f} วิ |")

    llm = sum(1 for x in results if x["source"] == "llm")
    fallback = sum(1 for x in results if x["source"] == "fallback")
    passed = sum(1 for x in results if x["ok"])
    llm_times = [x["took"] for x in results if x["source"] == "llm"]
    avg_all = sum(x["took"] for x in results) / len(results)
    avg_llm = sum(llm_times) / len(llm_times) if llm_times else 0
    all_fallback = fallback == len(results)
    cleanup = ("cd ~/app && docker compose exec -T postgres sh -c 'psql -U \"$POSTGRES_USER\" -d \"$POSTGRES_DB\"' <<'SQL'\n"
               f"DELETE FROM ai_chat_usage WHERE subject_type = 'USER' AND subject_key = (SELECT id::text FROM users WHERE username = '{username}');\n"
               f"DELETE FROM users WHERE username = '{username}';\n"
               "SQL")

    summary = [
        f"## ประเมินแชต AI — {api.base}",
        "",
        "| คำถาม | source | ผ่าน | เหตุผล / เมนูที่ได้ | เวลา |",
        "|---|---|---|---|---|",
        *rows,
        "",
        f"**ตอบด้วย AI จริง (llm): {llm}/{len(results)} ข้อ** · fallback {fallback} · อื่น ๆ {len(results) - llm - fallback} · "
        f"**ผ่านเกณฑ์ {passed}/{len(results)} ข้อ** · เวลาเฉลี่ย {avg_all:.1f} วิ (เฉพาะ llm {avg_llm:.1f} วิ)"
        + (f" · โควตาแชตเหลือ {remaining}" if remaining is not None else ""),
        "",
        f"บัญชีทดสอบ `{username}` (ไม่มี API ลบบัญชี) — ลบบน VPS:",
        "```bash", cleanup, "```",
    ]
    if all_fallback:
        summary.insert(2, "> ⚠️ ทุกข้อเป็น fallback — โน้ตบุ๊ก/Ollama น่าจะปิดอยู่ หรือ backend ตั้ง LLM_PROVIDER=none (ผลนี้ประเมิน AI ไม่ได้)\n")
    text = "\n".join(summary)
    print("\n" + text)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as f:
            f.write(text + "\n")

    if all_fallback:
        if GHA:
            print("::warning::AI eval: ทุกข้อเป็น fallback — โน้ตบุ๊ก/Ollama น่าจะปิดอยู่ ประเมิน AI ไม่ได้รอบนี้")
        sys.exit(0)
    if passed < len(results):
        if GHA:
            print(f"::error::AI eval: ผ่านเกณฑ์ {passed}/{len(results)} ข้อ (llm {llm} ข้อ)")
        sys.exit(1)
    sys.exit(0)


if __name__ == "__main__":
    main()
