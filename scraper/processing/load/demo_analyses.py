"""ข้อมูลสาธิต: ผลวิเคราะห์พฤติกรรมการกินย้อนหลังสำหรับนำเสนอส่วน "แนวโน้มของคุณ" (Dashboard) — รันเมื่อสั่งเองเท่านั้น.

สร้างผลวิเคราะห์ DONE ย้อนหลัง N วัน (ไม่รวมวันนี้) ให้บัญชีที่ระบุ: เมนูสุ่มจาก DB (มีรูป + มีหมู่อาหาร) วันละ 2-4 เมนู
→ หมู่อาหาร/หมู่ที่ขาดตามเมนูจริง, คะแนนเดินแบบสุ่ม (มีขึ้นลง แนวโน้มค่อย ๆ ดีขึ้น), เว้นบางวัน (ไม่มีผลวิเคราะห์).
ทุกแถวติดป้าย eating_analysis.is_demo = true (Flyway V17) → ลบได้ด้วยคำสั่งเดียวโดยไม่แตะผลวิเคราะห์จริง;
วันที่มีผลวิเคราะห์จริงอยู่แล้วจะข้าม (ไม่ปนกัน). คำแนะนำในผลสาธิตขึ้นต้นด้วย "[ข้อมูลสาธิต]".

Dry-run เป็นค่าเริ่มต้น (ทำในทรานแซกชันแล้ว ROLLBACK + รายงาน) — ใส่ --commit เพื่อบันทึกจริง.

    python -m scraper.processing.load.demo_analyses --user <username>                     # dry-run
    python -m scraper.processing.load.demo_analyses --user <username> --commit            # สร้าง 30 วัน
    python -m scraper.processing.load.demo_analyses --user <username> --days 14 --seed 7 --commit
    python -m scraper.processing.load.demo_analyses --user <username> --delete --commit   # ลบข้อมูลสาธิตของบัญชีนี้

DSN จาก $MEALREC_DSN (เครื่องนี้ postgres อยู่ที่ localhost:5434 — ตั้งให้ตรง backend/.env) ไม่งั้นค่า default ของ docker-compose.
"""

from __future__ import annotations

import argparse
import json
import os
import random
import re
from datetime import date, datetime, time, timedelta, timezone
from decimal import ROUND_HALF_UP, Decimal
from pathlib import Path

import psycopg2

DSN = os.environ.get("MEALREC_DSN", "postgresql://mealrec_user:mealrec_pass@localhost:5432/mealrec")
TH = timezone(timedelta(hours=7))
RULES = Path(__file__).resolve().parents[3] / "backend" / "src" / "main" / "resources" / "analysis-rules.yml"
GROUPS = ["protein", "carb", "mineral", "vitamin", "fat"]          # ลำดับเดียวกับ food-groups ใน analysis-rules.yml
SLOTS = [("breakfast", time(8, 0)), ("lunch", time(12, 30)), ("dinner", time(18, 30)), ("late", time(21, 30))]
MAX_PER_CATEGORY = 25
DEMO_TAG = "[ข้อมูลสาธิต]"


def levels() -> list[tuple[str, int]]:
    """(code, min) จาก analysis-rules.yml (เรียงจาก min มาก → น้อย ตามไฟล์)"""
    text = RULES.read_text(encoding="utf-8")
    out = [(m.group(1), int(m.group(2))) for m in re.finditer(r"\{\s*code:\s*(\w+),\s*min:\s*(\d+)", text)]
    if not out:
        raise SystemExit(f"อ่านระดับคะแนนจาก {RULES} ไม่ได้")
    return out


def level_of(total: int, lv: list[tuple[str, int]]) -> str:
    return next((code for code, mn in lv if total >= mn), lv[-1][0])


def bmi(weight: Decimal, height: Decimal) -> tuple[Decimal, str]:
    v = (weight / ((height / 100) ** 2)).quantize(Decimal("0.1"), rounding=ROUND_HALF_UP)
    for below, label in [(18.5, "น้ำหนักน้อย"), (23.0, "ปกติ"), (25.0, "น้ำหนักเกิน"), (30.0, "อ้วนระดับ 1")]:
        if v < Decimal(str(below)):
            return v, label
    return v, "อ้วนระดับ 2"


def split(rest: int, rng: random.Random) -> list[int]:
    """แบ่ง rest เป็น 3 ด้าน (แต่ละด้าน 0..25) แบบมีความต่าง"""
    rest = max(0, min(3 * MAX_PER_CATEGORY, rest))
    parts = [0, 0, 0]
    weights = [rng.uniform(0.7, 1.3) for _ in parts]
    for i in range(3):
        parts[i] = min(MAX_PER_CATEGORY, int(rest * weights[i] / sum(weights)))
    i = 0
    while sum(parts) < rest:                      # เศษที่เหลือ
        if parts[i % 3] < MAX_PER_CATEGORY:
            parts[i % 3] += 1
        i += 1
    return parts


def plan(menus: list[tuple], days: int, today: date, skip: set[date], rng: random.Random, lv) -> list[dict]:
    rows = []
    target = rng.uniform(48, 60)                  # จุดเริ่ม แล้วค่อย ๆ ดีขึ้น + แกว่ง
    for back in range(days, 0, -1):
        d = today - timedelta(days=back)
        target = max(30, min(92, target + rng.uniform(-6, 7.5)))
        if d in skip or rng.random() < 0.22:      # เว้นบางวัน (และวันที่มีผลจริงอยู่แล้ว)
            continue
        picked = rng.sample(menus, rng.randint(2, 4))
        present = {g for m in picked for g in m[2]}
        beneficial = min(MAX_PER_CATEGORY, 4 * len(present) + (5 if {"mineral", "vitamin"} <= present else 0))
        others = split(round(target + rng.uniform(-5, 5)) - beneficial, rng)
        total = beneficial + sum(others)
        rows.append({
            "date": d, "present": [g for g in GROUPS if g in present], "missing": [g for g in GROUPS if g not in present],
            "scores": [beneficial, *others], "total": total, "level": level_of(total, lv),
            "meals": [(m, SLOTS[i]) for i, m in enumerate(sorted(picked, key=lambda x: x[1]))],
        })
    return rows


def create(cur, user: dict, days: int, seed: int | None) -> int:
    cur.execute("SELECT count(*) FROM eating_analysis WHERE user_id = %s AND is_demo", (user["id"],))
    if cur.fetchone()[0]:
        raise SystemExit("บัญชีนี้มีข้อมูลสาธิตอยู่แล้ว — ลบก่อนด้วย --delete --commit")
    today = datetime.now(TH).date()
    cur.execute("""SELECT DISTINCT analysis_date FROM eating_analysis
                   WHERE user_id = %s AND NOT is_demo AND analysis_date >= %s""", (user["id"], today - timedelta(days=days)))
    real = {r[0] for r in cur.fetchall()}
    cur.execute("""SELECT r.menu_id::text, r.menu_name, array_agg(DISTINCT g.food_group)
                   FROM recipe r JOIN recipe_ingredient ri ON ri.menu_id = r.menu_id
                   JOIN ingredient_food_group g ON g.ingredient_id = ri.ingredient_id
                   WHERE r.image_url LIKE 'http%%' GROUP BY r.menu_id, r.menu_name ORDER BY r.menu_id""")
    menus = cur.fetchall()
    rng = random.Random(seed)
    weight = Decimal(str(user["weight"] or 60)).quantize(Decimal("0.1"))
    height = Decimal(str(user["height"] or 165)).quantize(Decimal("0.1"))
    b, bcat = bmi(weight, height)
    rows = plan(menus, days, today, real, rng, levels())
    for r in rows:
        at = datetime.combine(r["date"], time(20, 0), TH)
        missing_txt = ", ".join(r["missing"]) if r["missing"] else "ไม่มี"
        cur.execute("""
            INSERT INTO eating_analysis (user_id, analysis_date, status, step, weight_kg, height_cm, age, gender, bmi, bmi_category,
              food_groups, score_beneficial, score_limit, score_sweet_fat_salt, score_pattern, total_score, level, advice,
              advice_source, answers, created_at, finished_at, is_demo)
            VALUES (%s, %s, 'DONE', 3, %s, %s, %s, %s, %s, %s, %s::jsonb, %s, %s, %s, %s, %s, %s, %s, 'template', '{}'::jsonb,
                    %s, %s, true) RETURNING id""",
            (user["id"], r["date"], weight, height, user["age"] or 25, user["gender"] or "other", b, bcat,
             json.dumps({"present": r["present"], "missing": r["missing"]}), *r["scores"], r["total"], r["level"],
             f"{DEMO_TAG} ผลวิเคราะห์ตัวอย่างสำหรับนำเสนอ หมู่ที่ขาดในวันนี้: {missing_txt}", at, at + timedelta(seconds=5)))
        aid = cur.fetchone()[0]
        for pos, ((menu_id, name, groups), (slot, t)) in enumerate(r["meals"], start=1):
            cur.execute("""INSERT INTO eating_analysis_meal (analysis_id, recipe_id, menu_name, meal_slot, liked_at, food_groups, position)
                           VALUES (%s, %s, %s, %s, %s, %s::jsonb, %s)""",
                        (aid, menu_id, name, slot, datetime.combine(r["date"], t, TH),
                         json.dumps([g for g in GROUPS if g in groups]), pos))
    totals = [r["total"] for r in rows]
    print(f"สร้างผลสาธิต {len(rows)} วัน จาก {days} วันย้อนหลัง (ข้ามวันที่มีผลจริง {len(real)} วัน); "
          f"คะแนน {min(totals, default=0)}–{max(totals, default=0)}")
    return len(rows)


def delete(cur, user: dict) -> int:
    cur.execute("DELETE FROM eating_analysis WHERE user_id = %s AND is_demo", (user["id"],))
    print(f"ลบผลสาธิต {cur.rowcount} แถว (เมนูของผลนั้นลบตาม CASCADE; ผลวิเคราะห์จริงไม่ถูกแตะ)")
    return cur.rowcount


def run(username: str, days: int, seed: int | None, remove: bool, commit: bool) -> int:
    conn = psycopg2.connect(DSN)
    try:
        with conn.cursor() as cur:
            cur.execute("""SELECT id::text, weight_kg, height_cm, age, gender FROM users WHERE lower(username) = lower(%s)""",
                        (username,))
            row = cur.fetchone()
            if not row:
                raise SystemExit(f"ไม่พบบัญชี '{username}'")
            user = dict(zip(["id", "weight", "height", "age", "gender"], row))
            if remove:
                delete(cur, user)
            else:
                create(cur, user, days, seed)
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
    p = argparse.ArgumentParser(prog="python -m scraper.processing.load.demo_analyses",
                                description="สร้าง/ลบผลวิเคราะห์สาธิตย้อนหลัง (ติดป้าย is_demo)")
    p.add_argument("--user", required=True, help="ชื่อผู้ใช้ (username) ของบัญชีที่จะใส่ข้อมูลสาธิต")
    p.add_argument("--days", type=int, default=30, help="ย้อนหลังกี่วัน (ไม่รวมวันนี้, ค่าเริ่มต้น 30)")
    p.add_argument("--seed", type=int, help="seed ของการสุ่ม (ได้ข้อมูลเดิมซ้ำได้)")
    p.add_argument("--delete", action="store_true", help="ลบข้อมูลสาธิตของบัญชีนี้ (ไม่แตะผลวิเคราะห์จริง)")
    p.add_argument("--commit", action="store_true", help="บันทึกจริง (ค่าเริ่มต้น: dry-run + rollback)")
    a = p.parse_args(argv)
    if not 1 <= a.days <= 90:
        raise SystemExit("--days ต้องอยู่ระหว่าง 1-90")
    raise SystemExit(run(a.user, a.days, a.seed, a.delete, a.commit))


if __name__ == "__main__":
    main()
