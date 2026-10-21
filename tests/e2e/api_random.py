"""API tests: food preferences, likes, random-spin quota. Never prints tokens/secrets.
usage: api_random.py            -> main suite (writes state.json for phase 2)
       api_random.py restart    -> after backend restart: quota unchanged"""
import e2e_config
import quota_reset; quota_reset.reset()  # แยกโควตา guest/IP ของแต่ละชุดเทสต์
import concurrent.futures as cf
import json, os, random, subprocess, sys, time
import requests

BASE = e2e_config.API
S = e2e_config.OUT
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชี/ข้อมูลของรอบนี้ตอนจบ แม้ล้มกลางทาง
import stub_images  # noqa: F401  — ห้ามยิง aroifin.com (AGENTS.md)
PW = e2e_config.PW
results = []


def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


def sql(q):
    out = subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec",
                          "-tA", "-v", "ON_ERROR_STOP=1"], input=q, capture_output=True, text=True, encoding="utf-8")
    if out.returncode:
        raise RuntimeError(out.stderr)
    return out.stdout.strip()


def register(u):
    r = requests.post(f"{BASE}/api/auth/register", json={"username": u, "email": f"{u.lower()}@example.com",
                                                         "password": PW, "confirmPassword": PW})
    assert r.status_code == 201, r.text
    return r.json()["accessToken"]


def login(u):
    return requests.post(f"{BASE}/api/auth/login", json={"username": u, "password": PW}).json()["accessToken"]


def H(tok):
    return {"Authorization": f"Bearer {tok}"}


def done():
    print("\n".join(results)); print(f"\n{sum(x.startswith('PASS') for x in results)}/{len(results)} passed")


if len(sys.argv) > 1 and sys.argv[1] == "restart":
    st = json.load(open(f"{S}/state.json"))
    tok = login(st["user"])
    q = requests.get(f"{BASE}/api/recommend/random/quota", headers=H(tok)).json()
    check("after backend restart: user quota unchanged (0)", q["remaining"] == 0, q["remaining"])
    s = requests.Session(); s.cookies.set("kr_anon", st["guestCookie"], domain="localhost.local")
    q = requests.get(f"{BASE}/api/recommend/random/quota", cookies={"kr_anon": st["guestCookie"]}).json()
    check("after backend restart: guest quota unchanged (0)", q["remaining"] == 0, q["remaining"])
    done(); sys.exit()

started = sql("select now()")

# ================= preferences =================
U1 = f"Rnd{R}"
tok = register(U1)
check("GET prefs without login → 401", requests.get(f"{BASE}/api/users/me/food-preferences").status_code == 401)
check("PUT prefs without login → 401", requests.put(f"{BASE}/api/users/me/food-preferences",
                                                     json={"preferences": ["spicy"]}).status_code == 401)
r = requests.get(f"{BASE}/api/users/me/food-preferences", headers=H(tok))
check("new user → preferences null", r.status_code == 200 and r.json()["preferences"] is None)
for body, why in [({"preferences": []}, "empty"), ({"preferences": ["bogus"]}, "unknown"),
                  ({"preferences": ["spicy", "spicy"]}, "duplicate"), ({}, "missing")]:
    r = requests.put(f"{BASE}/api/users/me/food-preferences", headers=H(tok), json=body)
    check(f"PUT prefs {why} → 400 preferences", r.status_code == 400 and "preferences" in (r.json().get("fieldErrors") or {}),
          (r.json().get("fieldErrors") or {}).get("preferences"))
r = requests.put(f"{BASE}/api/users/me/food-preferences", headers=H(tok), json={"preferences": ["noodle", "spicy"]})
check("PUT prefs valid → 200", r.status_code == 200 and r.json()["preferences"] == ["noodle", "spicy"])
check("GET prefs returns saved", requests.get(f"{BASE}/api/users/me/food-preferences", headers=H(tok)).json()["preferences"]
      == ["noodle", "spicy"])
check("DB users.food_preferences jsonb", sql(f"select food_preferences::text from users where username='{U1}'") == '["noodle", "spicy"]')

# ================= likes =================
r1, r2 = sql("select menu_id from recipe order by menu_name limit 2").split("\n")
check("like without login → 401", requests.post(f"{BASE}/api/recipes/{r1}/like").status_code == 401)
check("liked list without login → 401", requests.get(f"{BASE}/api/users/me/liked-recipes").status_code == 401)
c1 = requests.post(f"{BASE}/api/recipes/{r1}/like", headers=H(tok)).status_code
c2 = requests.post(f"{BASE}/api/recipes/{r1}/like", headers=H(tok)).status_code
rows = sql(f"select count(*) from user_recipe_likes l join users u on u.id=l.user_id where u.username='{U1}'")
check("like twice → 204/204, one row", c1 == c2 == 204 and rows == "1", f"{c1},{c2} rows={rows}")
time.sleep(1.1)
requests.post(f"{BASE}/api/recipes/{r2}/like", headers=H(tok))
lst = requests.get(f"{BASE}/api/users/me/liked-recipes", headers=H(tok), params={"size": 1}).json()
check("liked list newest first + paging", lst["totalElements"] == 2 and lst["content"][0]["recipe"]["id"] == r2
      and lst["hasNext"] is True, lst.get("totalElements"))
fake = "00000000-0000-0000-0000-000000000000"
check("like missing recipe → 404", requests.post(f"{BASE}/api/recipes/{fake}/like", headers=H(tok)).status_code == 404)
check("unlike missing recipe → 404", requests.delete(f"{BASE}/api/recipes/{fake}/like", headers=H(tok)).status_code == 404)
d1 = requests.delete(f"{BASE}/api/recipes/{r2}/like", headers=H(tok)).status_code
d2 = requests.delete(f"{BASE}/api/recipes/{r2}/like", headers=H(tok)).status_code
check("unlike twice → 204/204", d1 == d2 == 204)
requests.post(f"{BASE}/api/recipes/{r2}/like", headers=H(tok))
requests.put(f"{BASE}/api/users/me/food-preferences", headers=H(tok), json={"preferences": ["clean"]})
rows = sql(f"select count(*) from user_recipe_likes l join users u on u.id=l.user_id where u.username='{U1}'")
check("'ปรับความชอบ' (PUT) keeps like history", rows == "2", rows)

# ================= banner =================
b = requests.get(f"{BASE}/api/recommend/random/banner", params={"preferences": "noodle"})
items = b.json()
noodle_tags = {"เมนูเส้น", "เมนูวุ้นเส้น", "เมนูผัดหมี่", "ก๋วยเตี๋ยวคั่วไก่", "ยำมาม่า", "เมนูสปาเก็ตตี้"}
ids = ",".join(f"'{i['id']}'" for i in items)
matching = int(sql(f"select count(*) from recipe where menu_id in ({ids}) and exists "
                   f"(select 1 from jsonb_array_elements_text(tags) t where t in ({','.join(repr(t) for t in noodle_tags)}))"))
check("guest banner: 8 items ranked by preference", b.status_code == 200 and len(items) == 8 and matching == 8, f"{matching}/8 noodle")
b = requests.get(f"{BASE}/api/recommend/random/banner", params={"preferences": "salty"})
check("salty (no tag yet) → still ≥5 images (random fill)", b.status_code == 200 and len(b.json()) >= 5, len(b.json()))
check("banner bad prefs → 400", requests.get(f"{BASE}/api/recommend/random/banner", params={"preferences": "x"}).status_code == 400)
check("login banner (profile) → 200", requests.get(f"{BASE}/api/recommend/random/banner", headers=H(tok)).status_code == 200)

# ================= user quota =================
q = requests.get(f"{BASE}/api/recommend/random/quota", headers=H(tok)).json()
check("user quota starts 5/5 + resetsAt Bangkok midnight", q["remaining"] == 5 and q["limit"] == 5
      and q["resetsAt"].endswith("T00:00:00+07:00"), q)
check("user quota GET sets no kr_anon cookie", "kr_anon" not in requests.get(f"{BASE}/api/recommend/random/quota",
                                                                           headers=H(tok)).headers.get("Set-Cookie", ""))
spins = [requests.post(f"{BASE}/api/recommend/random/spin", headers=H(tok), json={}).json() for _ in range(5)]
rem = [s["remaining"] for s in spins]
r = requests.post(f"{BASE}/api/recommend/random/spin", headers=H(tok), json={})
check("user: 5 spins (4..0) then 6th → 429 DAILY_SPIN_LIMIT", rem == [4, 3, 2, 1, 0] and r.status_code == 429
      and r.json()["code"] == "DAILY_SPIN_LIMIT" and r.json()["remaining"] == 0 and r.json()["resetsAt"], (rem, r.status_code))
picked = [(s.get("recipe") or {}).get("id") for s in spins]
check("each spin returns spinId + recipe card (id, name, imageUrl = รูปของเราบน Cloudinary ไม่ใช่ aroifin)",
      all(s.get("spinId") and (s.get("recipe") or {}).get("name") and e2e_config.is_cdn_detail_image(s["recipe"].get("imageUrl"))
          for s in spins), [(s.get("recipe") or {}).get("imageUrl") for s in spins if not e2e_config.is_cdn_detail_image((s.get("recipe") or {}).get("imageUrl"))])
check("5 spins → 5 different recipes (7-day no repeat)", len(set(picked)) == 5, picked)
SUSPECTS = {l.split("#")[0].strip() for l in open(os.path.join(e2e_config.ROOT, "backend", "src", "main", "resources", "recipe-quality", "suspect-recipes.txt"),
                                                   encoding="utf-8") if l.split("#")[0].strip()}
check("spun recipes not in suspect list", not (set(picked) & SUSPECTS), len(SUSPECTS))
tok2 = login(U1)
check("logout/login again → still 0", requests.get(f"{BASE}/api/recommend/random/quota", headers=H(tok2)).json()["remaining"] == 0)
check("stale/invalid Bearer on spin → 401 (not counted as guest)",
      requests.post(f"{BASE}/api/recommend/random/spin", headers=H("garbage"), json={"preferences": ["spicy"]}).status_code == 401)

# midnight: same counts but dated yesterday (Bangkok) → today fresh
sql(f"update random_spin_usage set usage_date = usage_date - 1 where subject_type='USER' and subject_key="
    f"(select id::text from users where username='{U1}')")
check("usage from yesterday (TH) does not count → 5 again", requests.get(f"{BASE}/api/recommend/random/quota",
                                                                         headers=H(tok2)).json()["remaining"] == 5)
for _ in range(5):
    requests.post(f"{BASE}/api/recommend/random/spin", headers=H(tok2), json={})

# concurrency: 1 left, 10 at once
U2 = f"Race{R}"; tok3 = register(U2)
for _ in range(4):
    requests.post(f"{BASE}/api/recommend/random/spin", headers=H(tok3), json={})
with cf.ThreadPoolExecutor(10) as ex:
    codes = list(ex.map(lambda _: requests.post(f"{BASE}/api/recommend/random/spin", headers=H(tok3), json={}).status_code,
                        range(10)))
cnt = sql(f"select count from random_spin_usage where subject_type='USER' and subject_key=(select id::text from users where username='{U2}')")
check("10 concurrent spins with 1 left → exactly one 200", codes.count(200) == 1 and codes.count(429) == 9 and cnt == "5",
      f"200x{codes.count(200)} 429x{codes.count(429)} db={cnt}")

# ================= guest =================
g = requests.Session()
r = g.get(f"{BASE}/api/recommend/random/quota")
sc = r.headers.get("Set-Cookie", "")
check("guest first call → kr_anon cookie HttpOnly; SameSite=Lax; ~1 year; not Secure on http",
      sc.startswith("kr_anon=") and "HttpOnly" in sc and "SameSite=Lax" in sc and "Max-Age=31536000" in sc
      and "Secure" not in sc, sc.split(";")[1:] if sc else sc)
check("guest quota 1/1", r.json()["remaining"] == 1 and r.json()["limit"] == 1)
guest_cookie = g.cookies.get("kr_anon")
check("cookie value has no preference data", all(k not in guest_cookie for k in ["spicy", "noodle", "clean"]))
r = g.post(f"{BASE}/api/recommend/random/spin", json={})
check("guest spin without preferences → 400, quota untouched", r.status_code == 400
      and g.get(f"{BASE}/api/recommend/random/quota").json()["remaining"] == 1)
r = g.post(f"{BASE}/api/recommend/random/spin", json={"preferences": ["spicy", "bogus"]})
check("guest spin bad preferences → 400", r.status_code == 400)
r = g.post(f"{BASE}/api/recommend/random/spin", json={"preferences": ["spicy"]})
check("guest spin → 200 remaining 0 + recipe card", r.status_code == 200 and r.json()["remaining"] == 0
      and (r.json().get("recipe") or {}).get("id") and r.json().get("spinId"))
check("guest spin recipe not in suspect list", r.json()["recipe"]["id"] not in SUSPECTS)
check("same cookie reused (no new Set-Cookie)", "kr_anon" not in r.headers.get("Set-Cookie", ""))
r = g.post(f"{BASE}/api/recommend/random/spin", json={"preferences": ["spicy"]})
check("guest 2nd spin → 429", r.status_code == 429 and r.json()["code"] == "DAILY_SPIN_LIMIT")
check("guest and account quotas separate (new account = 5)",
      requests.get(f"{BASE}/api/recommend/random/quota", headers=H(register(f"Sep{R}"))).json()["remaining"] == 5)

# forged signature → new ID issued
anon_id = guest_cookie.split(".")[0]
forged = anon_id + "." + "A" * 43
r = requests.get(f"{BASE}/api/recommend/random/quota", headers={"Cookie": f"kr_anon={forged}"})
new_cookie = r.headers.get("Set-Cookie", "").split(";")[0].removeprefix("kr_anon=")
check("forged signature → cookie replaced with a new ID", new_cookie and new_cookie != forged
      and new_cookie.split(".")[0] != anon_id)

# clear cookie repeatedly → new IDs but IP cap (10/day) stops it
ip_used = 1  # guest spin above (+ forged session not spun)
codes = []
for i in range(12):
    s = requests.Session()
    codes.append(s.post(f"{BASE}/api/recommend/random/spin", json={"preferences": ["sweet"]}).status_code)
    last_id = s.cookies.get("kr_anon").split(".")[0]
check("fresh cookies: 9 more pass then IP cap → 429", codes[:9] == [200] * 9 and set(codes[9:]) == {429}, codes)
blocked_guest_rows = sql(f"select coalesce(sum(count),0) from random_spin_usage where subject_type='GUEST' and subject_key='{last_id}'")
check("IP cap hit → that new anon ID's quota NOT consumed (rollback)", blocked_guest_rows == "0", blocked_guest_rows)
r = requests.post(f"{BASE}/api/recommend/random/spin", json={"preferences": ["sweet"]},
                  headers={"Cookie": f"kr_anon={anon_id}.{'B' * 43}"})
check("forged/new ID at IP cap → 429 (no extra quota from forging)", r.status_code == 429)
ip_rows = sql("select count(*) from random_spin_usage where subject_type='IP' and length(subject_key)=64 and subject_key ~ '^[0-9a-f]+$'")
check("IP stored as 64-hex hash only (no raw IP)", int(ip_rows) >= 1 and sql(
    "select count(*) from random_spin_usage where subject_key in ('127.0.0.1','0:0:0:0:0:0:0:1','::1')") == "0")

json.dump({"user": U1, "guestCookie": guest_cookie}, open(f"{S}/state.json", "w"))
# test cleanup: ล้างเพดาน IP ที่เทสต์นี้ใช้ไป (ไม่งั้น guest ใน Playwright จะโดนเพดานเดียวกัน)
json.dump({"started": started}, open(f"{S}/started.json", "w"))
done()
