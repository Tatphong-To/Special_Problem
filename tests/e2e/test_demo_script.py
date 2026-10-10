"""ทดสอบ scraper.processing.load.demo_analyses กับบัญชีทดสอบ (DemoT<R>) แล้วลบทิ้ง — ไม่แตะบัญชีจริง."""
import e2e_config
import os, random, subprocess
from datetime import datetime, timedelta, timezone
import requests

R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)

API = e2e_config.API
PW = e2e_config.PW
TH = timezone(timedelta(hours=7))
TODAY = datetime.now(TH).date()
PY = e2e_config.VENV_PY
results = []

DSN = e2e_config.dsn()   # $MEALREC_DSN หรือ backend/.env (ไม่พิมพ์ค่า)


def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


def sql(q):
    out = subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec", "-tA",
                          "-v", "ON_ERROR_STOP=1"], input=q, capture_output=True, text=True, encoding="utf-8")
    if out.returncode:
        raise RuntimeError(out.stderr)
    return out.stdout.strip()


def demo(*args):
    out = subprocess.run([PY, "-m", "scraper.processing.load.demo_analyses", *args], cwd=e2e_config.ROOT,
                         capture_output=True, text=True, encoding="utf-8", env={**os.environ, "MEALREC_DSN": DSN,
                                                                                 "PYTHONIOENCODING": "utf-8"})
    return out.returncode, (out.stdout + out.stderr).strip()


U, O = f"DemoT{R}", f"DemoO{R}"
for u in (U, O):
    assert requests.post(f"{API}/api/auth/register", json={"username": u, "email": f"{u.lower()}@example.com",
                                                            "password": PW, "confirmPassword": PW}).status_code == 201
uid = sql(f"select id from users where username='{U}'")
oid = sql(f"select id from users where username='{O}'")
real_day = TODAY - timedelta(days=5)
ins = """insert into eating_analysis (user_id, analysis_date, status, step, weight_kg, height_cm, age, gender, food_groups,
         total_score, level, created_at) values ('{u}', '{d}', 'DONE', 3, 60, 165, 30, 'female',
         '{{"present":["protein"],"missing":["carb","mineral","vitamin","fat"]}}', 55, 'FAIR', now()) returning id"""
real_id = sql(ins.format(u=uid, d=real_day)).split("\n")[0]
other_id = sql(ins.format(u=oid, d=real_day)).split("\n")[0]

rc, out = demo("--user", U)
check("dry-run: exits 0, nothing saved", rc == 0 and "ROLLBACK" in out
      and sql(f"select count(*) from eating_analysis where user_id='{uid}' and is_demo") == "0", out[-200:])
rc, out = demo("--user", "NoSuchUser" + str(R))
check("unknown account → error, exit != 0", rc != 0 and "ไม่พบบัญชี" in out, out[-120:])
rc, out = demo("--user", U, "--commit")
n = int(sql(f"select count(*) from eating_analysis where user_id='{uid}' and is_demo"))
check("--commit creates demo analyses (gaps: < 30)", rc == 0 and 10 <= n < 30, (n, out[-160:]))
dates = sql(f"select analysis_date from eating_analysis where user_id='{uid}' and is_demo order by 1").split("\n")
check("demo days are within the last 30 days, not today", dates[0] >= str(TODAY - timedelta(days=30)) and str(TODAY) not in dates, dates[:2])
check("day with a real analysis is skipped", str(real_day) not in dates)
totals = sql(f"select count(distinct total_score) from eating_analysis where user_id='{uid}' and is_demo")
check("scores vary (not one value)", int(totals) > 5, totals)
meals = sql(f"""select count(*) filter (where n between 2 and 4), count(*) from (select count(m.id) n from eating_analysis a
               join eating_analysis_meal m on m.analysis_id = a.id where a.user_id='{uid}' and a.is_demo group by a.id) x""")
check("each demo analysis has 2-4 meals", meals.split("|")[0] == meals.split("|")[1] == str(n), meals)
adv = sql(f"select bool_and(advice like '[ข้อมูลสาธิต]%') from eating_analysis where user_id='{uid}' and is_demo")
check("advice tagged '[ข้อมูลสาธิต]'", adv == "t")
tok = requests.post(f"{API}/api/auth/login", json={"username": U, "password": PW}).json()["accessToken"]
t = requests.get(f"{API}/api/users/me/dashboard/trends?days=30", headers={"Authorization": f"Bearer {tok}"}).json()
check("trends API sees demo data (≥10 days, enough)", t["recordedDays"] >= 10 and t["enough"], t["recordedDays"])
rc, out = demo("--user", U, "--commit")
check("second run refused (already has demo data)", rc != 0 and "มีข้อมูลสาธิตอยู่แล้ว" in out, out[-120:])
rc, out = demo("--user", U, "--delete")
check("--delete dry-run keeps data", rc == 0 and sql(f"select count(*) from eating_analysis where user_id='{uid}' and is_demo") == str(n))
rc, out = demo("--user", U, "--delete", "--commit")
check("--delete --commit removes all demo rows + their meals", rc == 0
      and sql(f"select count(*) from eating_analysis where user_id='{uid}' and is_demo") == "0"
      and sql(f"select count(*) from eating_analysis_meal m join eating_analysis a on a.id = m.analysis_id where a.user_id='{uid}'") == "0",
      out[-120:])
check("real analyses untouched (own + other account)",
      sql(f"select count(*) from eating_analysis where id in ('{real_id}', '{other_id}')") == "2")

sql(f"delete from users where username in ('{U}', '{O}')")
print("\n".join(results)); print(f"\n{sum(r.startswith('PASS') for r in results)}/{len(results)} passed")
