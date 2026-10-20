"""รายการเมนูที่ "ไม่ใช่มื้ออาหาร" (ของหวาน เครื่องดื่ม ค็อกเทล ขนมขบเคี้ยว) — ซ่อนจากการแนะนำทั้งระบบ.

อ่าน recipe จาก DB แบบ READ ONLY แล้วจัดประเภทตามกฎด้านล่าง → เขียน
`backend/src/main/resources/recipe-quality/non-meal-recipes.txt` (1 บรรทัด = 1 menu_id + ประเภท + ชื่อ).
backend (app.non-meal.*) และเครื่องมือรูป (scraper.processing.images) อ่านไฟล์นี้ไฟล์เดียว — ข้อมูลใน DB ไม่เปลี่ยน.
โหลดเมนูใหม่เข้า DB แล้วให้รันสคริปต์นี้ซ้ำ (ตรวจผลก่อน commit).

    python -m scraper.processing.profiling.non_meal_recipes            # พิมพ์สรุป ไม่เขียนไฟล์
    python -m scraper.processing.profiling.non_meal_recipes --write

กฎ (เจ้าของยืนยัน 2026-10-20): ค็อกเทล > เครื่องดื่ม > ของหวาน ตาม tag (+ ชื่อเครื่องดื่มที่ไม่มี tag เช่น น้ำเต้าหู้);
ขนมขบเคี้ยวตามคำในชื่อ;
KEEP = เมนูคาวที่ติด tag ขนม (ยังแนะนำ). แคบหมู/แคปหมูไม่มี tag ของหวาน จึงยังแนะนำโดยไม่ต้องยกเว้น
"""

from __future__ import annotations

import argparse
import re
from collections import Counter
from pathlib import Path

REPO = Path(__file__).resolve().parents[3]
OUT = REPO / "backend" / "src" / "main" / "resources" / "recipe-quality" / "non-meal-recipes.txt"

COCKTAIL_TAGS = {"เมนูค็อกเทล", "เมนูมาร์การิต้า"}
DRINK_TAGS = {"เมนูเครื่องดื่ม", "เครื่องดื่ม", "น้ำผลไม้", "เมนูปั่น"}
DESSERT_TAGS = {"เมนูของหวาน", "ขนมไทย", "เมนูเบเกอรี่", "ของหวานไทยโบราณ", "เมนูเค้ก", "เมนูคุกกี้",
                "ขนมมงคล", "ขนมแป้งข้าวเจ้า", "ขนมนึ่ง", "ขนมปังญี่ปุ่น", "ขนมฝั่งไทย"}
# ของหวานที่ไม่มี tag ของหวาน (เจ้าของสั่งเพิ่ม 2026-10-20)
DESSERT_NAME = re.compile(r"โฮต๊อก|ขนมโตเกียว")
# เครื่องดื่มที่ไม่มี tag — คำเดียวกับ name-patterns ของ drink ใน ai-recommend-rules.yml (ชื่อหลังคำนำหน้า "วิธีทำ")
DRINK_NAME = re.compile(r"^(?:วิธี(?:ทำ|ชง)|แจกสูตร|สูตร)?\s*(?:น้ำเต้าหู้|น้ำ(?:ผลไม้|ผัก|ส้ม|มะนาว|แตงโม|ใบเตย|ลำไย|กระเจี๊ยบ|อัญชัน|ขิง))(?:\s|$)")
SNACK_NAME = re.compile(r"ฉาบ|ข้าวเกรียบ(?!ปากหม้อ)|ข้าวตัง|ถั่ว\S*ทอด|ทองม้วน|กล้วยอบธัญพืช|อบแห้ง|ตากแห้ง|กล้วยตาก|มะม่วงแช่อิ่ม")

# เมนูคาวที่ติด tag ขนม — ยังแนะนำ (menu_id ขึ้นต้น 8 ตัว)
KEEP = {
    "f923731e": "ข้าวโพดทอด", "91cb2ce5": "กุยช่ายทอด", "9835e31f": "ไก่ห่อสาหร่าย", "1dc0f8a7": "ขนมเบื้องญวน",
    "1730f645": "สาคูไส้หมู", "800047c2": "ข้าวเกรียบปากหม้อ", "d86c8776": "ขนมปังกระเทียม", "5937bf4c": "ยากิโซบะปัง",
    "e707fc94": "ขนมปังไส้ทะลักไก่หยองน้ำสลัด", "f7168a99": "ขนมปังไส้ทะลักไก่หยองพริกเผา", "e12e1847": "หมูกระจก",
    "f4dc13b2": "กุ้งฝอยชุบแป้งทอด", "10093e6c": "ก๋วยเตี๋ยวปากหม้อ", "9e5b7494": "ขนมผักกาด", "2b3d6305": "บ๊ะจ่าง",
    "9c61ab22": "ทาโกะยากิ", "9d0ddc49": "ข้าวจี่ทาไข่", "bcf39133": "ปาท่องโก๋ทอด",
}
LABELS = {"cocktail": "ค็อกเทล", "drink": "เครื่องดื่ม", "dessert": "ของหวาน", "snack": "ขนมขบเคี้ยว"}


def classify(name: str, tags: list[str] | set[str]) -> str | None:
    """ประเภทเมนูที่ไม่ใช่มื้ออาหาร หรือ None (ไม่ดู KEEP)"""
    tags = set(tags or ())
    if tags & COCKTAIL_TAGS:
        return "cocktail"
    if tags & DRINK_TAGS or DRINK_NAME.search(name or ""):
        return "drink"
    if tags & DESSERT_TAGS or DESSERT_NAME.search(name or ""):
        return "dessert"
    if SNACK_NAME.search(name or ""):
        return "snack"
    return None


def fetch() -> list[tuple[str, str, list[str]]]:
    from scraper import db

    with db.connect() as conn, conn.cursor() as cur:
        cur.execute("SET TRANSACTION READ ONLY")
        cur.execute("SELECT menu_id::text, menu_name, tags FROM recipe ORDER BY created_at, menu_id")
        return [(r[0], r[1], r[2] or []) for r in cur.fetchall()]


def build(rows: list[tuple[str, str, list[str]]]) -> list[tuple[str, str, str]]:
    """[(menu_id, category, menu_name)] เรียงตามประเภท แล้วตามลำดับเดิม"""
    order = list(LABELS)
    out = [(mid, cat, name) for mid, name, tags in rows
           if mid[:8] not in KEEP and (cat := classify(name, tags))]
    return sorted(out, key=lambda x: order.index(x[1]))


def render(items: list[tuple[str, str, str]]) -> str:
    lines = [
        "# เมนูที่ไม่ใช่มื้ออาหาร (ของหวาน เครื่องดื่ม ค็อกเทล ขนมขบเคี้ยว) — ซ่อนจากการแนะนำทุกจุดเมื่อ app.non-meal.exclude=true",
        "# (สุ่ม แบนเนอร์ แชต AI เมนูแนะนำ หน้าแรก) — ค้นหาเพิ่มมื้อ / หน้า /menu/:id / ประวัติ ยังเห็น; เครื่องมือรูปไม่นับ/ไม่อัปโหลด",
        "# สร้างด้วย python -m scraper.processing.profiling.non_meal_recipes --write — อย่าแก้มือ (แก้กฎในสคริปต์แล้วสร้างใหม่)",
    ]
    cur = None
    for mid, cat, name in items:
        if cat != cur:
            cur = cat
            lines.append(f"# --- {LABELS[cat]} ({sum(1 for i in items if i[1] == cat)})")
        lines.append(f"{mid}  # {LABELS[cat]} — {' '.join(name.split())[:60]}")
    return "\n".join(lines) + "\n"


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--write", action="store_true", help=f"เขียน {OUT.relative_to(REPO)}")
    args = ap.parse_args()
    rows = fetch()
    items = build(rows)
    missing = set(KEEP) - {mid[:8] for mid, _, _ in rows}
    c = Counter(cat for _, cat, _ in items)
    print(f"เมนูทั้งหมด {len(rows)} · ซ่อน {len(items)}: " + ", ".join(f"{LABELS[k]} {c[k]}" for k in LABELS)
          + f" · ยกเว้น (ของคาว) {len(KEEP) - len(missing)}")
    if missing:
        print("⚠️ KEEP ที่ไม่พบใน DB:", ", ".join(f"{k} {KEEP[k]}" for k in sorted(missing)))
    if args.write:
        OUT.write_text(render(items), encoding="utf-8", newline="\n")
        print(f"เขียน {OUT.relative_to(REPO)}")


if __name__ == "__main__":
    main()
