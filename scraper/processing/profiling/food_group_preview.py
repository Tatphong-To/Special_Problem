"""ทดลองคำนวณหมู่อาหารของทุกเมนูจากวัตถุดิบ (ก่อนโหลด ingredient_food_group เข้า DB).

อ่าน recipe + recipe_ingredient + ingredient_master จาก DB แบบ READ ONLY แล้วจับคู่ชื่อวัตถุดิบกับ
`data/match/ingredient_food_group.csv` (ชื่อ ingredient_master เป็น UNIQUE) → หมู่ของเมนู = union ของหมู่วัตถุดิบ.
เขียนผลไว้ที่ `data/audit/recipe_food_groups_preview.csv` และพิมพ์สรุป — ไม่เขียน DB.

    MEALREC_DSN=postgresql://... python -m scraper.processing.profiling.food_group_preview
"""

from __future__ import annotations

import os
import random

import pandas as pd

from scraper.config import DATA_DIR, MATCH_DIR
from scraper.processing.match.build_food_groups import GROUPS

DSN = os.environ.get("MEALREC_DSN", "postgresql://mealrec_user:mealrec_pass@localhost:5432/mealrec")
FOOD_GROUP_CSV = MATCH_DIR / "ingredient_food_group.csv"
OUT_CSV = DATA_DIR / "audit" / "recipe_food_groups_preview.csv"

SQL = """
SELECT r.menu_id::text, r.menu_name, m.name
FROM recipe r
LEFT JOIN recipe_ingredient ri ON ri.menu_id = r.menu_id
LEFT JOIN ingredient_master m ON m.id = ri.ingredient_id
ORDER BY r.menu_name, ri.position
"""


def fetch() -> pd.DataFrame:
    import psycopg2

    with psycopg2.connect(DSN) as conn, conn.cursor() as cur:
        cur.execute("SET TRANSACTION READ ONLY")
        cur.execute(SQL)
        return pd.DataFrame(cur.fetchall(), columns=["menu_id", "menu_name", "ingredient"])


def main() -> None:
    fg = pd.read_csv(FOOD_GROUP_CSV, encoding="utf-8-sig", dtype=str).fillna("")
    by_name = {r.name: r for r in fg.itertuples()}
    rows = fetch()

    missing = sorted({n for n in rows["ingredient"].dropna() if n not in by_name})
    out = []
    for (menu_id, menu_name), sub in rows.groupby(["menu_id", "menu_name"], sort=False):
        groups, llm_groups, ings = set(), set(), []
        for name in sub["ingredient"].dropna():
            hit = by_name.get(name)
            ings.append(name)
            if hit is None or not hit.food_groups:
                continue
            gs = set(hit.food_groups.split("|"))
            (llm_groups if hit.source == "llm" else groups).update(gs)
        only_llm = llm_groups - groups
        all_groups = [g for g in GROUPS if g in groups | llm_groups]
        out.append({
            "menu_id": menu_id,
            "menu_name": menu_name,
            "food_groups": "|".join(all_groups),
            "food_groups_th": "|".join(GROUPS[g] for g in all_groups),
            "group_count": len(all_groups),
            "groups_only_from_llm": "|".join(g for g in GROUPS if g in only_llm),
            "ingredient_count": len(ings),
            "ingredients": " | ".join(ings),
        })
    df = pd.DataFrame(out)
    OUT_CSV.parent.mkdir(parents=True, exist_ok=True)
    df.to_csv(OUT_CSV, index=False, encoding="utf-8-sig")

    n = len(df)
    print(f"recipes: {n} -> {OUT_CSV}")
    if missing:
        print(f"! ingredient names in DB not found in {FOOD_GROUP_CSV.name}: {len(missing)} e.g. {missing[:5]}")
    print("recipes per food group:")
    for g, th in GROUPS.items():
        k = df["food_groups"].str.split("|").apply(lambda gs: g in gs).sum()
        print(f"  {g:8} {th:10} {k:4} ({k / n:.0%})")
    print("recipes by number of groups:", df["group_count"].value_counts().sort_index().to_dict())
    print(f"recipes with a group that only an LLM-labelled ingredient gives: {(df['groups_only_from_llm'] != '').sum()}")
    none = df[df["group_count"] == 0]
    print(f"recipes with NO group: {len(none)}")
    for r in none.itertuples():
        print(f"  - {r.menu_name[:70]}  [{r.ingredient_count} ingredients: {r.ingredients[:120]}]")
    print("10 sample recipes:")
    for r in df.sample(n=min(10, n), random_state=random.Random(3).randint(0, 999)).itertuples():
        print(f"  - {r.menu_name[:60]} → {r.food_groups_th or '-'}")


if __name__ == "__main__":
    main()
