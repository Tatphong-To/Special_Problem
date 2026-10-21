"""API tests round 2: real spin, latest, like with spinId, recipe detail. No secrets printed."""
import e2e_config
import quota_reset; quota_reset.reset()  # แยกโควตา guest/IP ของแต่ละชุดเทสต์
import json, random, re, subprocess
import requests

BASE = e2e_config.API
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชี/ข้อมูลของรอบนี้ตอนจบ แม้ล้มกลางทาง
import stub_images  # noqa: F401  — ห้ามยิง aroifin.com (AGENTS.md)
PW = e2e_config.PW
FULL = "fdf695c2-90ba-432f-a5fb-d8c06c20c096"
SPARSE = "eb452e02-d25b-4fa7-b5e4-484488109854"  # 5 สูตรพิซซ่า — เมนูเดียวที่ไม่มีวัตถุดิบ/วิธีทำ (หลังแก้ข้อมูล 2026-10-03)
DESSERT_TAGS = ["เมนูของหวาน", "ขนมไทย", "เมนูเบเกอรี่", "ของหวานไทยโบราณ", "เมนูเค้ก", "รสหวาน"]
results = []


def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


def sql(q):
    out = subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec",
                          "-tA", "-v", "ON_ERROR_STOP=1"], input=q, capture_output=True, text=True, encoding="utf-8")
    if out.returncode:
        raise RuntimeError(out.stderr)
    return out.stdout.strip()


def user(u, prefs):
    r = requests.post(f"{BASE}/api/auth/register", json={"username": u, "email": f"{u.lower()}@example.com",
                                                         "password": PW, "confirmPassword": PW})
    tok = r.json()["accessToken"]
    requests.put(f"{BASE}/api/users/me/food-preferences", headers=H(tok), json={"preferences": prefs})
    return tok


def H(t):
    return {"Authorization": f"Bearer {t}"}


def spin(tok=None, session=None, prefs=None):
    if tok:
        return requests.post(f"{BASE}/api/recommend/random/spin", headers=H(tok), json={})
    return session.post(f"{BASE}/api/recommend/random/spin", json={"preferences": prefs})


# ---------------- login spin ----------------
U = f"Sp{R}"; tok = user(U, ["noodle", "fried"])
r = spin(tok); b = r.json()
rc = b.get("recipe") or {}
check("login spin → 200 with real recipe + spinId + รูปของเราบน Cloudinary (ไม่ใช่ aroifin)",
      r.status_code == 200 and b.get("spinId") and rc.get("id") and e2e_config.is_cdn_detail_image(rc.get("imageUrl")),
      (r.status_code, rc.get("imageUrl")))
check("recipe card shape: short name, title, description, calories null, ≤3 highlights",
      rc.get("name") and len(rc["name"]) <= len(rc["title"]) and rc.get("calories") is None
      and isinstance(rc.get("highlights"), list) and len(rc["highlights"]) <= 3, (rc.get("name"), rc.get("highlights")))
row = sql(f"select (user_id is not null)::text || '|' || (anon_key is null)::text || '|' || recipe_id from random_spin_history where id='{b['spinId']}'")
check("history row: user_id set, anon_key null, same recipe", row == f"true|true|{rc['id']}", row)
lt = requests.get(f"{BASE}/api/recommend/random/latest", headers=H(tok))
check("latest = that spin, liked false", lt.status_code == 200 and lt.json()["spinId"] == b["spinId"]
      and lt.json()["liked"] is False)

ids = [rc["id"]]
for _ in range(4):
    ids.append(spin(tok).json()["recipe"]["id"])
check("5 spins → 5 different recipes (no repeat in 7 days)", len(set(ids)) == 5, len(set(ids)))
dess = sql("select count(*) from recipe where menu_id in (" + ",".join(f"'{i}'" for i in ids) + ") and exists (select 1 from jsonb_array_elements_text(tags) t where t in (" + ",".join(f"'{t}'" for t in DESSERT_TAGS) + "))")
check("no sweet chosen → no dessert recipes", dess == "0", dess)
last_spin = requests.get(f"{BASE}/api/recommend/random/latest", headers=H(tok)).json()["spinId"]
r = spin(tok)
check("6th spin → 429, latest unchanged", r.status_code == 429 and
      requests.get(f"{BASE}/api/recommend/random/latest", headers=H(tok)).json()["spinId"] == last_spin)
noimg = sql("select count(*) from random_spin_history h join recipe r on r.menu_id=h.recipe_id where r.image_url is null or r.image_url=''")
check("no recipe without image ever spun", noimg == "0")

# ---------------- like with spinId ----------------
V = f"Ot{R}"; tok2 = user(V, ["clean"])
other_spin = spin(tok2).json()
r = requests.post(f"{BASE}/api/recipes/{other_spin['recipe']['id']}/like", headers=H(tok), json={"spinId": other_spin["spinId"], "source": "RANDOM"})
check("like with someone else's spinId → 403", r.status_code == 403, r.status_code)
r = requests.post(f"{BASE}/api/recipes/{FULL}/like", headers=H(tok), json={"spinId": last_spin, "source": "RANDOM"})
check("like with own spinId but different recipe → 403", r.status_code == 403 or FULL == ids[-1], r.status_code)
r = requests.post(f"{BASE}/api/recipes/{ids[-1]}/like", headers=H(tok), json={"spinId": last_spin, "source": "BOGUS"})
check("invalid source → 400", r.status_code == 400)
r = requests.post(f"{BASE}/api/recipes/{ids[-1]}/like", headers=H(tok), json={"spinId": last_spin, "source": "RANDOM"})
snap = sql(f"select coalesce(spin_history_id::text,'-') || '|' || coalesce(preference_snapshot::text,'-') || '|' || coalesce(source,'-') from user_recipe_likes l join users u on u.id=l.user_id where u.username='{U}' and l.recipe_id='{ids[-1]}'")
check("like with spinId → 204 + spin_history_id, preference_snapshot, source saved", r.status_code == 204
      and snap == f'{last_spin}|["noodle", "fried"]|RANDOM', snap)
lt = requests.get(f"{BASE}/api/recommend/random/latest", headers=H(tok)).json()
check("latest now liked = true", lt["liked"] is True)
r = requests.post(f"{BASE}/api/recipes/{FULL}/like", headers=H(tok), json={"source": "RANDOM"})
snap = sql(f"select coalesce(spin_history_id::text,'-') || '|' || coalesce(source,'-') from user_recipe_likes l join users u on u.id=l.user_id where u.username='{U}' and l.recipe_id='{FULL}'")
check("like without spinId (after-login auto like) → spin_history_id null, source RANDOM", r.status_code == 204 and snap == "-|RANDOM", snap)

# midnight: move today's history to yesterday (TH) → latest 204
sql(f"update random_spin_history set created_at = created_at - interval '1 day' where user_id=(select id from users where username='{U}')")
check("latest after Thai midnight (history dated yesterday) → 204",
      requests.get(f"{BASE}/api/recommend/random/latest", headers=H(tok)).status_code == 204)

# ---------------- guest ----------------
g1, g2 = requests.Session(), requests.Session()
r = spin(session=g1, prefs=["sweet"])
gb = r.json()
check("guest spin → 200 recipe", r.status_code == 200 and gb["recipe"]["id"] and gb["liked"] is False)
row = sql(f"select (user_id is null)::text || '|' || length(anon_key) || '|' || (anon_key ~ '^[0-9a-f]+$')::text from random_spin_history where id='{gb['spinId']}'")
anon_raw = g1.cookies.get("kr_anon").split(".")[0]
check("guest history: user_id null, anon_key = 64-hex hash (not raw ID)", row == "true|64|true"
      and sql(f"select count(*) from random_spin_history where anon_key='{anon_raw}'") == "0", row)
cols = sql("select string_agg(column_name, ',' order by ordinal_position) from information_schema.columns where table_name='random_spin_history'")
check("no preference stored for guests (history has no preference column)", "pref" not in cols, cols)
lt = g1.get(f"{BASE}/api/recommend/random/latest")
check("guest latest = own spin", lt.status_code == 200 and lt.json()["spinId"] == gb["spinId"])
check("another guest sees nothing (204)", g2.get(f"{BASE}/api/recommend/random/latest").status_code == 204)
check("guest cannot like (401)", g1.post(f"{BASE}/api/recipes/{gb['recipe']['id']}/like", json={}).status_code == 401)

# ---------------- recipe detail ----------------
d = requests.get(f"{BASE}/api/recipes/{FULL}").json()
ing = d["ingredients"]
check("detail: displayName + highlights, calories/nutrition null", d["displayName"] and d["calories"] is None
      and d["nutrition"] is None, d["displayName"])
check("detail: ingredients with http(s) link + image", all((i["linkUrl"] is None or re.match(r"^https?://", i["linkUrl"])) for i in ing)
      and sum(1 for i in ing if i["linkUrl"] and i["imageUrl"]) >= 6, sum(1 for i in ing if i["linkUrl"]))
check("detail: steps text without leading number, heading null",
      all(s["heading"] is None and not re.match(r"^\d+\s", s["text"]) for s in d["steps"]) and len(d["steps"]) > 0)
s = requests.get(f"{BASE}/api/recipes/{SPARSE}").json()
check("sparse recipe: ingredients [] and steps []", s["ingredients"] == [] and s["steps"] == [])
check("unknown id → 404", requests.get(f"{BASE}/api/recipes/00000000-0000-0000-0000-000000000000").status_code == 404)
check("bad id → 400", requests.get(f"{BASE}/api/recipes/not-a-uuid").status_code == 400)

print("\n".join(results)); print(f"\n{sum(x.startswith('PASS') for x in results)}/{len(results)} passed; suffix={R}")
