"""ผู้ใช้ทดสอบสำหรับตรวจหน้าแอดมิน (manual test) — รันเมื่อสั่งเองเท่านั้น.

สร้างบัญชี KTest01..KTestNN (อีเมล @kinrai-test.local — โดเมนที่ส่งอีเมลไม่ถึงใคร แต่หน้าแอดมินนับเป็นบัญชีจริง ต่างจาก @example.com)
สมัครกระจายย้อนหลัง (--days, ค่าเริ่มต้น 60 → มีทั้งช่วงนี้และช่วงก่อนให้ % เทียบ), เพศ/อายุคละกัน (บางกลุ่มมีตั้งแต่ 5 คน, บางกลุ่ม
น้อยกว่า 5 → เห็นทั้งตัวเลขจริงและ "น้อยกว่า 5"), โปรไฟล์บางคนไม่ครบ, และการใช้งานหลังวันสมัคร: ถูกใจ, สุ่ม, แชต AI, ผลวิเคราะห์ DONE
(is_demo = false — ให้นับในสถิติ; คำแนะนำขึ้นต้นด้วย "[ข้อมูลทดสอบ]") + คำขอของ guest (anon_key ขึ้นต้นด้วย kinrai-test-).
ทุกบัญชีใช้รหัสผ่านเดียวกัน (--password หรือสุ่มให้ตามกฎ แล้วพิมพ์ออกมา) — hash ด้วย BCrypt ของ spring-security-crypto ผ่าน java
(JDK 21; jar จาก ~/.m2) เพราะ bcrypt ของ Python อาจถูก Windows Application Control บล็อกเหมือน psycopg2.

Dry-run เป็นค่าเริ่มต้น (ทำในทรานแซกชันแล้ว ROLLBACK + รายงาน) — ใส่ --commit เพื่อบันทึกจริง. ลบทั้งชุดด้วย --delete
(บัญชี @kinrai-test.local + ข้อมูลที่ผูก (CASCADE) + ตัวนับโควตา + คำขอ guest ของชุดนี้; ประวัติการแก้ไขของแอดมินคงไว้).

    python -m scraper.processing.load.admin_test_users                       # dry-run (30 บัญชี, 60 วัน)
    python -m scraper.processing.load.admin_test_users --commit --seed 21
    python -m scraper.processing.load.admin_test_users --delete --commit

DB: scraper.db (psql ผ่าน docker); ชื่อ DB/ผู้ใช้จาก backend/.env.
"""

from __future__ import annotations

import argparse
import glob
import json
import os
import random
import secrets
import subprocess
import tempfile
from datetime import datetime, time, timedelta
from decimal import Decimal
from pathlib import Path

from scraper import db
from scraper.processing.load.demo_analyses import GROUPS, MAX_PER_CATEGORY, SLOTS, TH, bmi, level_of, levels, split

DOMAIN = "kinrai-test.local"
PREFIX = "KTest"
GUEST_PREFIX = "kinrai-test-guest-"
TAG = "[ข้อมูลทดสอบ]"
JDK = os.environ.get("JAVA21_HOME", r"C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot")
SPECIALS = "!@#$%^&*()_+-=[]{}|;:,.<>?~"   # CredentialRules.PASSWORD_SPECIALS

# สัดส่วนสำหรับ 30 บัญชี (ขยาย/ตัดตาม --count): หญิง/ชาย ≥ 5, อื่น ๆ < 5; ช่วงอายุ 18-25 / 26-35 / 36-45 ≥ 5, ที่เหลือ < 5
GENDERS = ["female"] * 12 + ["male"] * 10 + ["other"] * 2 + [None] * 6
AGES = [(18, 25)] * 9 + [(26, 35)] * 8 + [(36, 45)] * 6 + [(46, 55)] * 3 + [(56, 70)] * 1 + [(15, 17)] * 1 + [None] * 2


def password() -> str:
    """9 ตัวพอดี: a-z 1, A-Z 1, อักขระพิเศษ 1, ตัวเลข 6 (CredentialRules) — สุ่มด้วย secrets ทุกตัว
    (ไม่ใช้ rng ที่มี --seed: seed เดียวกันต้องได้ข้อมูลทดสอบเดิม แต่ไม่ควรได้รหัสผ่านเดิมที่เดาได้)"""
    chars = [secrets.choice("abcdefghijkmnpqrstuvwxyz"), secrets.choice("ABCDEFGHJKLMNPQRSTUVWXYZ"), secrets.choice("!@#$%&*")]
    chars += [str(secrets.randbelow(10)) for _ in range(6)]
    for i in range(len(chars) - 1, 0, -1):          # Fisher–Yates ด้วย secrets (secrets ไม่มี shuffle)
        j = secrets.randbelow(i + 1)
        chars[i], chars[j] = chars[j], chars[i]
    return "".join(chars)


def bcrypt_hash(pw: str) -> str:
    jars = sorted(glob.glob(str(Path.home() / ".m2/repository/org/springframework/security/spring-security-crypto/*/*.jar")))
    if not jars:
        raise SystemExit("ไม่พบ spring-security-crypto ใน ~/.m2 — build backend ก่อน (./mvnw -B -ntp compile)")
    src = ("public class H { public static void main(String[] a) { System.out.println("
           "org.springframework.security.crypto.bcrypt.BCrypt.hashpw(a[0], "
           "org.springframework.security.crypto.bcrypt.BCrypt.gensalt(10))); } }")
    with tempfile.TemporaryDirectory() as d:
        f = Path(d) / "H.java"
        f.write_text(src, encoding="utf-8")
        out = subprocess.run([str(Path(JDK) / "bin" / "java"), "-cp", jars[-1], str(f), pw],
                             capture_output=True, text=True, check=True)
    h = out.stdout.strip()
    if not h.startswith("$2"):
        raise SystemExit(f"hash รหัสผ่านไม่สำเร็จ: {out.stderr[:200]}")
    return h


def at(day, rng: random.Random, start=7, end=23) -> datetime:
    return datetime.combine(day, time(rng.randint(start, end - 1), rng.randint(0, 59), rng.randint(0, 59)), TH)


def people(count: int, days: int, now: datetime, rng: random.Random) -> list[dict]:
    genders = [GENDERS[i % len(GENDERS)] for i in range(count)]
    ages = [AGES[i % len(AGES)] for i in range(count)]
    rng.shuffle(genders)
    rng.shuffle(ages)
    out = []
    for i in range(count):
        g, a = genders[i], ages[i]
        back = min(days, int(rng.triangular(0, days, days * 0.35)))   # สมัครล่าสุดมากกว่า
        created = at((now - timedelta(days=back)).date(), rng)
        if created > now:
            created = now - timedelta(minutes=rng.randint(5, 120))
        complete = g is not None and a is not None and rng.random() < 0.9
        h = rng.uniform(160, 182) if g == "male" else rng.uniform(150, 172)
        bmi_target = rng.choice([rng.uniform(17, 18.4), rng.uniform(18.5, 22.9), rng.uniform(18.5, 22.9),
                                 rng.uniform(23, 24.9), rng.uniform(25, 29.9), rng.uniform(30, 34)])
        out.append({
            "n": i + 1, "username": f"{PREFIX}{i + 1:02d}", "email": f"ktest{i + 1:02d}@{DOMAIN}",
            "display": f"ผู้ทดสอบ {i + 1:02d}", "gender": g, "age": rng.randint(*a) if a else None,
            "height": Decimal(f"{h:.1f}") if complete else None,
            "weight": Decimal(f"{bmi_target * (h / 100) ** 2:.1f}") if complete else None,
            "created": created,
        })
    return out


def create(cur, count: int, days: int, seed: int | None, pw: str | None) -> None:
    cur.execute("SELECT count(*) FROM users WHERE lower(email) LIKE %s OR lower(username) LIKE %s",
                (f"%@{DOMAIN}", PREFIX.lower() + "%"))
    if cur.fetchone()[0]:
        raise SystemExit(f"มีบัญชีทดสอบชุดนี้อยู่แล้ว (@{DOMAIN} / {PREFIX}..) — ลบก่อนด้วย --delete --commit")
    rng = random.Random(seed)
    now = datetime.now(TH)
    pw = pw or password()
    pw_hash = bcrypt_hash(pw)
    cur.execute("""SELECT r.menu_id::text, r.menu_name, array_agg(DISTINCT g.food_group)
                   FROM recipe r JOIN recipe_ingredient ri ON ri.menu_id = r.menu_id
                   JOIN ingredient_food_group g ON g.ingredient_id = ri.ingredient_id
                   WHERE r.image_url LIKE 'http%%' GROUP BY r.menu_id, r.menu_name ORDER BY r.menu_id""")
    menus = cur.fetchall()
    # เมนูยอดนิยมกระจุกที่บางเมนู → อันดับเมนูในหน้าหลักแอดมินไม่แบนเท่ากันหมด
    popular = rng.sample(menus, 15)
    pick = lambda: rng.choice(popular) if rng.random() < 0.6 else rng.choice(menus)
    lv = levels()
    n = {"users": 0, "likes": 0, "spins": 0, "ai": 0, "analyses": 0, "guest": 0}

    for p in people(count, days, now, rng):
        cur.execute("""INSERT INTO users (email, password_hash, display_name, age, gender, height_cm, weight_kg, username,
                                          created_at, updated_at)
                       VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s) RETURNING id::text""",
                    (p["email"], pw_hash, p["display"], p["age"], p["gender"], p["height"], p["weight"], p["username"],
                     p["created"], p["created"]))
        uid = cur.fetchone()[0]
        n["users"] += 1
        span = max(0, (now.date() - p["created"].date()).days)
        when = lambda: max(p["created"] + timedelta(minutes=5), min(now, at(p["created"].date() + timedelta(days=rng.randint(0, span)), rng)))
        active = rng.random() < 0.85                     # บางคนสมัครแล้วไม่ได้ใช้งานต่อ

        liked = set()
        for _ in range(rng.randint(2, 14) if active else 0):
            m = pick()
            if m[0] in liked:
                continue
            liked.add(m[0])
            cur.execute("""INSERT INTO user_recipe_likes (user_id, recipe_id, created_at, source) VALUES (%s, %s, %s, %s)""",
                        (uid, m[0], when(), rng.choice(["RANDOM", "RANDOM", "AI"])))
            n["likes"] += 1
        for _ in range(rng.randint(1, 18) if active else rng.randint(0, 1)):
            cur.execute("INSERT INTO random_spin_history (user_id, recipe_id, created_at) VALUES (%s, %s, %s)", (uid, pick()[0], when()))
            n["spins"] += 1
        for _ in range(rng.randint(0, 10) if active else 0):
            cur.execute("INSERT INTO ai_recommend_history (user_id, recipe_id, created_at) VALUES (%s, %s, %s)", (uid, pick()[0], when()))
            n["ai"] += 1

        if not (active and p["weight"] and rng.random() < 0.75):
            continue
        b, bcat = bmi(p["weight"], p["height"])
        target = rng.uniform(40, 80)
        days_used = sorted(rng.sample(range(span + 1), min(span + 1, rng.randint(1, 10))))
        for back in days_used:
            d = p["created"].date() + timedelta(days=back)
            target = max(25, min(95, target + rng.uniform(-8, 9)))
            picked = rng.sample(menus, rng.randint(1, 4))
            present = {g for m in picked for g in m[2]}
            beneficial = min(MAX_PER_CATEGORY, 4 * len(present) + (5 if {"mineral", "vitamin"} <= present else 0))
            scores = [beneficial, *split(round(target) - beneficial, rng)]
            total = sum(scores)
            created = max(p["created"] + timedelta(minutes=10), min(now - timedelta(minutes=1), at(d, rng, 12, 23)))
            missing = [g for g in GROUPS if g not in present]
            cur.execute("""
                INSERT INTO eating_analysis (user_id, analysis_date, status, step, weight_kg, height_cm, age, gender, bmi,
                  bmi_category, food_groups, score_beneficial, score_limit, score_sweet_fat_salt, score_pattern, total_score,
                  level, advice, advice_source, answers, created_at, finished_at, is_demo)
                VALUES (%s, %s, 'DONE', 3, %s, %s, %s, %s, %s, %s, %s::jsonb, %s, %s, %s, %s, %s, %s, %s, 'template',
                        '{}'::jsonb, %s, %s, false) RETURNING id""",
                (uid, created.date(), p["weight"], p["height"], p["age"], p["gender"], b, bcat,
                 json.dumps({"present": [g for g in GROUPS if g in present], "missing": missing}), *scores, total,
                 level_of(total, lv), f"{TAG} ผลวิเคราะห์ของบัญชีทดสอบ หมู่ที่ขาด: {', '.join(missing) or 'ไม่มี'}",
                 created, created + timedelta(seconds=rng.randint(4, 30))))
            aid = cur.fetchone()[0]
            for pos, (m, (slot, t)) in enumerate(zip(sorted(picked, key=lambda x: x[1]), SLOTS), start=1):
                cur.execute("""INSERT INTO eating_analysis_meal (analysis_id, recipe_id, menu_name, meal_slot, liked_at,
                                                                food_groups, position)
                               VALUES (%s, %s, %s, %s, %s, %s::jsonb, %s)""",
                            (aid, m[0], m[1], slot, datetime.combine(created.date(), t, TH),
                             json.dumps([g for g in GROUPS if g in m[2]]), pos))
            n["analyses"] += 1

    # guest: สุ่ม / แชตโดยไม่ login (นับเป็นคำขอแนะนำในหน้าหลักแอดมิน)
    for g in range(1, 13):
        key = f"{GUEST_PREFIX}{g:02d}"
        for _ in range(rng.randint(1, 6)):
            t = at((now - timedelta(days=rng.randint(0, days))).date(), rng)
            table = rng.choice(["random_spin_history", "ai_recommend_history"])
            cur.execute(f"INSERT INTO {table} (anon_key, recipe_id, created_at) VALUES (%s, %s, %s)", (key, pick()[0], min(now, t)))
            n["guest"] += 1

    print(f"สร้างบัญชี {n['users']} บัญชี ({PREFIX}01..{PREFIX}{count:02d}, @{DOMAIN}) สมัครย้อนหลังไม่เกิน {days} วัน")
    print(f"  ถูกใจ {n['likes']} · สุ่ม {n['spins']} · แชต AI {n['ai']} · ผลวิเคราะห์ {n['analyses']} · คำขอ guest {n['guest']}")
    print(f"  รหัสผ่านของทุกบัญชี: {pw}")


def delete(cur) -> None:
    cur.execute("SELECT id::text FROM users WHERE lower(email) LIKE %s", (f"%@{DOMAIN}",))
    ids = [r[0] for r in cur.fetchall()]
    for t in ("random_spin_usage", "ai_chat_usage"):
        cur.execute(f"DELETE FROM {t} WHERE subject_key = ANY(%s)", (ids,))
    cur.execute("DELETE FROM random_spin_history WHERE anon_key LIKE %s", (GUEST_PREFIX + "%",))
    g = cur.rowcount
    cur.execute("DELETE FROM ai_recommend_history WHERE anon_key LIKE %s", (GUEST_PREFIX + "%",))
    g += cur.rowcount
    cur.execute("DELETE FROM users WHERE lower(email) LIKE %s", (f"%@{DOMAIN}",))
    print(f"ลบบัญชี @{DOMAIN} {cur.rowcount} บัญชี (ถูกใจ/สุ่ม/แชต/ผลวิเคราะห์ของบัญชีเหล่านี้ลบตาม CASCADE) + คำขอ guest {g} แถว")


def run(count: int, days: int, seed: int | None, pw: str | None, remove: bool, commit: bool) -> int:
    conn = db.connect()
    try:
        with conn.cursor() as cur:
            delete(cur) if remove else create(cur, count, days, seed, pw)
        if commit:
            conn.commit()
            print("COMMIT แล้ว")
        else:
            conn.rollback()
            print("dry-run: ROLLBACK (ใส่ --commit เพื่อบันทึกจริง)")
        return 0
    finally:
        conn.close()


def main(argv: list[str] | None = None) -> None:
    p = argparse.ArgumentParser(prog="python -m scraper.processing.load.admin_test_users",
                                description="สร้าง/ลบผู้ใช้ทดสอบ (@kinrai-test.local) สำหรับตรวจหน้าแอดมิน")
    p.add_argument("--count", type=int, default=30, help="จำนวนบัญชี (ค่าเริ่มต้น 30)")
    p.add_argument("--days", type=int, default=60, help="สมัครย้อนหลังไม่เกินกี่วัน (ค่าเริ่มต้น 60)")
    p.add_argument("--seed", type=int, help="seed ของการสุ่ม (ได้ข้อมูลเดิมซ้ำได้)")
    p.add_argument("--password", help="รหัสผ่านของทุกบัญชี (ตามกฎ 9 ตัว) — ไม่ใส่ = สุ่มให้")
    p.add_argument("--delete", action="store_true", help="ลบบัญชีทดสอบชุดนี้ทั้งหมด")
    p.add_argument("--commit", action="store_true", help="บันทึกจริง (ค่าเริ่มต้น: dry-run + rollback)")
    a = p.parse_args(argv)
    if not 1 <= a.count <= 99 or not 1 <= a.days <= 180:
        raise SystemExit("--count ต้องอยู่ระหว่าง 1-99 และ --days 1-180")
    if a.password and (len(a.password) != 9 or sum(c.isdigit() for c in a.password) != 6
                       or not any(c.islower() for c in a.password) or not any(c.isupper() for c in a.password)
                       or not any(c in SPECIALS for c in a.password)):
        raise SystemExit("--password ต้องเป็น 9 ตัว: a-z 1, A-Z 1, อักขระพิเศษ 1, ตัวเลข 6")
    raise SystemExit(run(a.count, a.days, a.seed, a.password, a.delete, a.commit))


if __name__ == "__main__":
    main()
