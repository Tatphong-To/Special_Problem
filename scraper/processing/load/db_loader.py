"""Phase 3 — load the cleaned + matched CSVs into the Postgres schema (Flyway V1-V3).

Dry-run by default: every INSERT runs inside ONE transaction that is ROLLED BACK,
so you get real row counts, FK validation and the generated-UUID maps without
touching the database. Pass --commit to keep the data.

    python -m scraper.processing.load.db_loader             # dry-run report
    python -m scraper.processing.load.db_loader --commit    # actually load

DSN comes from $MEALREC_DSN, else the docker-compose default. Expects the 7 target
tables to be empty (first load); use --allow-nonempty to override.

Load order (FK-safe):
    ingredient_master -> recipe -> recipe_step -> recipe_ingredient
    -> food_item -> food_nutrition_serving -> product
`ingredient_food_mapping` is skipped (Phase 2.3 parked).
"""

from __future__ import annotations

import argparse
import os
from decimal import Decimal, InvalidOperation

import pandas as pd
import psycopg2
from psycopg2.extras import execute_batch, execute_values

from scraper.config import (
    AROIFIN_CLEAN_DIR,
    BIGC_CLEAN_DIR,
    CALFORLIFE_CLEAN_DIR,
    LOTUS_CLEAN_DIR,
    MATCH_DIR,
)
from scraper.processing.load.quantity import parse_quantity

DSN = os.environ.get(
    "MEALREC_DSN", "postgresql://mealrec_user:mealrec_pass@localhost:5432/mealrec"
)

TARGET_TABLES = [
    "ingredient_master", "recipe", "recipe_step", "recipe_ingredient",
    "food_item", "food_nutrition_serving", "product",
]

NUTRITION_COLS = [
    "calories_kcal", "fat_g", "saturated_fat_g", "polyunsaturated_fat_g",
    "monounsaturated_fat_g", "trans_fat_g", "cholesterol_mg", "sodium_mg",
    "potassium_mg", "carbohydrate_g", "fiber_g", "sugar_g", "protein_g",
    "vitamin_a_dv", "vitamin_c_dv", "calcium_dv", "iron_dv", "vitamin_d_dv",
    "vitamin_b6_dv", "vitamin_b12_dv", "magnesium_dv",
]


# --- small coercers -----------------------------------------------------------

def _s(value, limit: int | None = None) -> str | None:
    text = str(value).strip()
    if not text:
        return None
    return text[:limit] if limit else text


def _int(value) -> int | None:
    try:
        text = str(value).strip()
        return int(float(text)) if text else None
    except (TypeError, ValueError):
        return None


def _num(value) -> Decimal | None:
    text = str(value).strip().replace(",", "")
    if not text:
        return None
    try:
        return Decimal(text)
    except InvalidOperation:
        return None


def _ts(value) -> str | None:
    dt = pd.to_datetime(str(value).strip(), errors="coerce", utc=False)
    return None if pd.isna(dt) else dt.isoformat()


def _read(path) -> pd.DataFrame:
    return pd.read_csv(path, encoding="utf-8-sig", dtype=str).fillna("")


# --- per-table loaders (return generated-id maps where downstream needs them) -

class Report:
    def __init__(self) -> None:
        self.lines: list[str] = []
        self.parse_fail_samples: list[str] = []
        self.parse_fail_count = 0
        self.parse_ok_count = 0

    def add(self, msg: str) -> None:
        self.lines.append(msg)
        print(msg)


def load_ingredient_master(cur, rep: Report) -> dict[str, str]:
    df = _read(MATCH_DIR / "ingredient_master.csv")
    names = [(_s(r.name, 150) or "(unnamed)") for r in df.itertuples()]
    dup = pd.Series(names)[pd.Series(names).duplicated()].unique().tolist()
    if dup:
        rep.add(f"  ! ingredient_master.name collisions after 150-char trim: {len(dup)} -> {dup[:5]}")
    rows = [(names[i], _s(df.iloc[i]["category"], 80)) for i in range(len(df))]
    returned = execute_values(
        cur,
        "INSERT INTO ingredient_master (name, category) VALUES %s "
        "ON CONFLICT (name) DO NOTHING RETURNING id, name",
        rows, fetch=True,
    )
    name_to_uuid = {name: str(uid) for uid, name in returned}
    # rows skipped by ON CONFLICT are not RETURNed — resolve them from the table
    missing = {n for n in names if n not in name_to_uuid}
    if missing:
        cur.execute("SELECT id, name FROM ingredient_master WHERE name = ANY(%s)", (list(missing),))
        name_to_uuid.update({name: str(uid) for uid, name in cur.fetchall()})
    hash_to_uuid = {
        r.ingredient_master_id: name_to_uuid[names[i]]
        for i, r in enumerate(df.itertuples())
        if names[i] in name_to_uuid
    }
    rep.add(f"  ingredient_master : {len(df)} csv -> {len(returned)} inserted, "
            f"{len(hash_to_uuid)} hash->uuid")
    return hash_to_uuid


def load_recipes(cur, rep: Report) -> dict[str, str]:
    df = _read(AROIFIN_CLEAN_DIR / "recipes.csv")
    recs = []
    for r in df.itertuples():
        recs.append((
            _s(r.menu_name, 255) or "(unnamed)",
            r.tags or "[]",
            _s(r.description),
            _s(r.image_url, 500),
            _int(r.servings_count),
            _int(r.prep_time_minutes),
            _int(r.cook_time_minutes),
            "published",
            _s(r.data_status, 30),
            _s(r.recipe_type, 50) if hasattr(r, "recipe_type") else None,
            _ts(r.published_at),
            _s(r.source, 100) or "aroifin",
            _s(r.source_url, 500),
            _ts(r.scraped_at),
        ))
    returned = execute_values(
        cur,
        "INSERT INTO recipe (menu_name, tags, description, image_url, servings, "
        "prep_time_minutes, cook_time_minutes, state, quality, recipe_type, "
        "published_at, source, source_url, scraped_at) VALUES %s RETURNING menu_id",
        recs, fetch=True,
        template="(%s, %s::jsonb, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s)",
    )
    hash_to_uuid = {r.recipe_id: str(returned[i][0]) for i, r in enumerate(df.itertuples())}
    rep.add(f"  recipe           : {len(df)} csv -> {len(returned)} inserted")
    return hash_to_uuid


def load_recipe_steps(cur, rep: Report, recipe_map: dict[str, str]) -> None:
    df = _read(AROIFIN_CLEAN_DIR / "recipe_steps.csv")
    rows, skipped = [], 0
    for r in df.itertuples():
        menu_id = recipe_map.get(r.recipe_id)
        instruction = _s(r.instruction)
        if menu_id is None or instruction is None:
            skipped += 1
            continue
        rows.append((menu_id, _int(r.step_number), instruction))
    execute_values(
        cur,
        "INSERT INTO recipe_step (menu_id, step_number, instruction) VALUES %s",
        rows,
    )
    rep.add(f"  recipe_step      : {len(df)} csv -> {len(rows)} inserted ({skipped} skipped)")


def load_recipe_ingredients(cur, rep: Report, recipe_map, im_uuid_map) -> None:
    alias = _read(MATCH_DIR / "ingredient_alias.csv")
    alias_map = dict(zip(alias["raw_ingredient_id"], alias["ingredient_master_id"]))
    df = _read(AROIFIN_CLEAN_DIR / "recipe_ingredients.csv")

    rows: list[tuple] = []
    seen: set[tuple[str, str, int]] = set()
    skip_recipe = skip_ing = dup_key = 0
    for r in df.itertuples():
        menu_id = recipe_map.get(r.recipe_id)
        im_hash = alias_map.get(r.ingredient_id)
        ing_uuid = im_uuid_map.get(im_hash) if im_hash else None
        if menu_id is None:
            skip_recipe += 1
            continue
        if ing_uuid is None:
            skip_ing += 1
            continue
        position = _int(r.position) or 1
        key = (menu_id, ing_uuid, position)
        if key in seen:
            dup_key += 1
            continue
        seen.add(key)

        qty, unit = parse_quantity(r.quantity_text)
        qtext = _s(r.quantity_text, 200)
        if qty is not None:
            rep.parse_ok_count += 1
        elif qtext and str(r.quantity_missing).strip().lower() != "true":
            rep.parse_fail_count += 1
            if len(rep.parse_fail_samples) < 15:
                rep.parse_fail_samples.append(qtext)
        rows.append((menu_id, ing_uuid, qty, unit, position, qtext))

    execute_values(
        cur,
        "INSERT INTO recipe_ingredient "
        "(menu_id, ingredient_id, quantity, unit, position, quantity_text) VALUES %s",
        rows,
    )
    rep.add(f"  recipe_ingredient: {len(df)} csv -> {len(rows)} inserted "
            f"(skip recipe {skip_recipe}, skip ingredient {skip_ing}, dup key {dup_key})")


def load_food_items(cur, rep: Report) -> None:
    df = _read(CALFORLIFE_CLEAN_DIR / "food_items.csv")
    df = df.drop_duplicates("food_slug")
    rows = [
        (_s(r.food_slug, 255), _s(r.food_name_en, 255), _s(r.food_name_th, 255),
         _s(r.food_url, 500), _s(r.source, 50))
        for r in df.itertuples() if _s(r.food_slug, 255)
    ]
    execute_values(
        cur,
        "INSERT INTO food_item (food_slug, food_name_en, food_name_th, food_url, source) "
        "VALUES %s ON CONFLICT (food_slug) DO NOTHING",
        rows,
    )
    rep.add(f"  food_item        : {len(df)} csv -> {len(rows)} inserted")


def load_food_nutrition(cur, rep: Report) -> None:
    df = _read(CALFORLIFE_CLEAN_DIR / "food_nutrition_servings.csv")
    cur.execute("SELECT food_slug FROM food_item")
    known = {row[0] for row in cur.fetchall()}
    rows, orphan, dup = [], 0, 0
    seen: set[tuple[str, int]] = set()
    for r in df.itertuples():
        slug = _s(r.food_slug, 255)
        idx = _int(r.serving_index)
        if slug not in known:
            orphan += 1
            continue
        if (slug, idx) in seen:
            dup += 1
            continue
        seen.add((slug, idx))
        record = [slug, _s(r.serving_text, 150), _num(r.serving_value), idx]
        record += [_num(getattr(r, col)) for col in NUTRITION_COLS]
        record += [_int(r.page_number), _ts(r.scrape_datetime)]
        rows.append(tuple(record))
    cols = "food_slug, serving_text, serving_value, serving_index, " + \
        ", ".join(NUTRITION_COLS) + ", page_number, scrape_datetime"
    execute_values(
        cur,
        f"INSERT INTO food_nutrition_serving ({cols}) VALUES %s "
        "ON CONFLICT (food_slug, serving_index) DO NOTHING",
        rows,
    )
    rep.add(f"  food_nutrition_serving: {len(df)} csv -> {len(rows)} inserted "
            f"(orphan slug {orphan}, dup key {dup})")


def load_products(cur, rep: Report, im_uuid_map) -> None:
    frames = []
    for clean_dir in (LOTUS_CLEAN_DIR, BIGC_CLEAN_DIR):
        path = clean_dir / "products.csv"
        if path.exists():
            frames.append(_read(path))
    df = pd.concat(frames, ignore_index=True) if frames else pd.DataFrame()

    pmap = _read(MATCH_DIR / "ingredient_product_map.csv")
    pk_to_hash = dict(zip(pmap["product_key"], pmap["ingredient_master_id"]))

    rows, linked = [], 0
    for r in df.itertuples():
        im_hash = pk_to_hash.get(r.product_key)
        ing_uuid = im_uuid_map.get(im_hash) if im_hash else None
        if ing_uuid:
            linked += 1
        rows.append((
            ing_uuid,
            _s(r.product_name, 255) or "(unnamed)",
            _s(r.category, 100),
            _num(r.price),
            _num(r.original_price),
            _s(r.image_url, 500),
            _s(r.source_url, 500),
            _s(r.source, 50),
        ))
    execute_values(
        cur,
        "INSERT INTO product (ingredient_id, product_name, category, price, "
        "original_price, image_url, source_url, source) VALUES %s",
        rows,
    )
    rep.add(f"  product          : {len(df)} csv -> {len(rows)} inserted "
            f"({linked} linked to an ingredient)")


# --- category backfill (Phase 3.7 — prerequisite ของ browse `?category=` filter) --

def update_categories(commit: bool) -> int:
    """UPDATE ingredient_master.category = bucket จาก ingredient_resolution.csv (idempotent).
    match ด้วย name (UNIQUE) — resolution.csv มีทั้ง ingredient_master_id (hash) และ name."""
    res = _read(MATCH_DIR / "ingredient_resolution.csv")
    conn = psycopg2.connect(DSN)
    conn.autocommit = False
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT id, name FROM ingredient_master")
            name_to_uuid = {name: str(uid) for uid, name in cur.fetchall()}

            updates, missing, with_bucket = [], 0, 0
            for r in res.itertuples():
                uuid = name_to_uuid.get(_s(r.name, 150))
                if uuid is None:
                    missing += 1
                    continue
                bucket = _s(r.bucket)
                if bucket:
                    with_bucket += 1
                updates.append((bucket, uuid))

            execute_batch(
                cur,
                "UPDATE ingredient_master SET category = %s WHERE id = %s::uuid",
                updates, page_size=200,
            )
            cur.execute("SELECT category, count(*) FROM ingredient_master GROUP BY category ORDER BY 2 DESC")
            dist = cur.fetchall()

        if commit:
            conn.commit()
            print(f"COMMITTED: {len(updates)} rows updated ({with_bucket} with a bucket, "
                  f"{len(updates) - with_bucket} -> NULL, {missing} csv rows had no matching name)")
        else:
            conn.rollback()
            print(f"DRY-RUN: would update {len(updates)} rows ({with_bucket} with a bucket, "
                  f"{missing} unmatched) — rolled back")
        print("ingredient_master.category distribution:")
        for cat, n in dist:
            print(f"  {cat or '(null)':16} {n}")
        return 0
    finally:
        conn.close()


FOOD_GROUPS = ("protein", "carb", "mineral", "vitamin", "fat")


def load_food_groups(commit: bool, exclude_llm: bool, ddl_file: str | None) -> int:
    """แทนที่ ingredient_food_group ทั้งตารางด้วย ingredient_food_group.csv (idempotent: DELETE แล้ว INSERT).
    match ด้วย name (UNIQUE). --ddl-file = รัน DDL ในทรานแซกชันเดียวกันก่อน (ใช้ทดลองตอนตารางยังไม่มี — dry-run เท่านั้น)"""
    if ddl_file and commit:
        print("ABORT: --ddl-file ใช้กับ dry-run เท่านั้น — ตารางจริงต้องสร้างด้วย Flyway migration")
        return 2
    df = _read(MATCH_DIR / "ingredient_food_group.csv")
    conn = psycopg2.connect(DSN)
    conn.autocommit = False
    try:
        with conn.cursor() as cur:
            if ddl_file:
                with open(ddl_file, encoding="utf-8") as f:
                    cur.execute(f.read())
            cur.execute("SELECT id, name FROM ingredient_master")
            name_to_uuid = {name: str(uid) for uid, name in cur.fetchall()}

            rows, missing, skipped_llm = [], [], 0
            for r in df.itertuples():
                groups = [g for g in _s(r.food_groups).split("|") if g in FOOD_GROUPS] if _s(r.food_groups) else []
                if not groups:
                    continue
                if exclude_llm and r.source == "llm":
                    skipped_llm += 1
                    continue
                uuid = name_to_uuid.get(_s(r.name, 150))
                if uuid is None:
                    missing.append(r.name)
                    continue
                conf = _num(r.confidence)
                rows.extend((uuid, g, r.source, conf) for g in groups)

            cur.execute("SELECT count(*) FROM ingredient_food_group")
            before = cur.fetchone()[0]
            cur.execute("DELETE FROM ingredient_food_group")
            execute_values(cur, "INSERT INTO ingredient_food_group (ingredient_id, food_group, source, confidence) "
                                "VALUES %s", rows, page_size=500)
            cur.execute("SELECT food_group, source, count(*) FROM ingredient_food_group GROUP BY 1, 2 ORDER BY 1, 2")
            dist = cur.fetchall()
            cur.execute("SELECT count(DISTINCT ingredient_id) FROM ingredient_food_group")
            ingredients = cur.fetchone()[0]
            cur.execute("""SELECT count(*) FROM recipe r WHERE NOT EXISTS (
                             SELECT 1 FROM recipe_ingredient ri JOIN ingredient_food_group g ON g.ingredient_id = ri.ingredient_id
                             WHERE ri.menu_id = r.menu_id)""")
            recipes_without = cur.fetchone()[0]

        verb = "COMMITTED" if commit else "DRY-RUN"
        print(f"{verb}: ingredient_food_group {before} -> {len(rows)} rows ({ingredients} ingredients; "
              f"{skipped_llm} llm rows skipped; {len(missing)} csv names not in DB)")
        if missing:
            print(f"  csv names not in DB (first 5): {missing[:5]}")
        for g, src, n in dist:
            print(f"  {g:8} {src:6} {n}")
        print(f"recipes with no food group: {recipes_without}")
        if commit:
            conn.commit()
        else:
            conn.rollback()
            print("rolled back (dry-run).")
        return 0
    finally:
        conn.close()


# --- orchestration ----------------------------------------------------------------

def run(commit: bool, allow_nonempty: bool) -> int:
    rep = Report()
    conn = psycopg2.connect(DSN)
    conn.autocommit = False
    try:
        with conn.cursor() as cur:
            def table_count(name: str) -> int:
                cur.execute(f"SELECT count(*) FROM {name}")
                return cur.fetchone()[0]

            nonempty = {t: c for t in TARGET_TABLES if (c := table_count(t)) > 0}
            if nonempty and not allow_nonempty:
                rep.add(f"ABORT: target tables not empty: {nonempty}. "
                        f"Use --allow-nonempty to load anyway.")
                return 2

            rep.add(f"{'COMMIT' if commit else 'DRY-RUN'} load into {DSN}\n")
            im_map = load_ingredient_master(cur, rep)
            recipe_map = load_recipes(cur, rep)
            load_recipe_steps(cur, rep, recipe_map)
            load_recipe_ingredients(cur, rep, recipe_map, im_map)
            load_food_items(cur, rep)
            load_food_nutrition(cur, rep)
            load_products(cur, rep, im_map)

            rep.add("\nrow counts in this transaction:")
            for table in TARGET_TABLES:
                rep.add(f"  {table:24} {table_count(table)}")

            # FK sanity — nothing dangling
            cur.execute("SELECT count(*) FROM recipe_ingredient ri "
                        "LEFT JOIN recipe r ON r.menu_id = ri.menu_id WHERE r.menu_id IS NULL")
            ri_orphan_recipe = cur.fetchone()[0]
            cur.execute("SELECT count(*) FROM recipe_ingredient ri "
                        "LEFT JOIN ingredient_master im ON im.id = ri.ingredient_id WHERE im.id IS NULL")
            ri_orphan_ing = cur.fetchone()[0]
            cur.execute("SELECT count(*) FROM product WHERE ingredient_id IS NOT NULL AND ingredient_id NOT IN (SELECT id FROM ingredient_master)")
            prod_orphan = cur.fetchone()[0]
            rep.add(f"\nFK check: recipe_ingredient->recipe orphans {ri_orphan_recipe}, "
                    f"->ingredient_master orphans {ri_orphan_ing}, "
                    f"product->ingredient_master orphans {prod_orphan}")

            rep.add(f"\nquantity_text: {rep.parse_ok_count} parsed to number, "
                    f"{rep.parse_fail_count} non-empty & not flagged-missing but unparsed")
            if rep.parse_fail_samples:
                rep.add("  sample unparsed:")
                for s in rep.parse_fail_samples:
                    rep.add(f"    {s!r}")

        if commit:
            conn.commit()
            rep.add("\nCOMMITTED.")
        else:
            conn.rollback()
            rep.add("\nrolled back (dry-run).")
        return 0
    finally:
        conn.close()


def main(argv: list[str] | None = None) -> None:
    parser = argparse.ArgumentParser(prog="python -m scraper.processing.load.db_loader")
    parser.add_argument("--commit", action="store_true", help="keep the data (default: dry-run + rollback)")
    parser.add_argument("--allow-nonempty", action="store_true", help="load even if target tables already have rows")
    parser.add_argument("--update-categories", action="store_true",
                        help="เฉพาะ backfill ingredient_master.category จาก ingredient_resolution.csv (ไม่โหลดอื่น)")
    parser.add_argument("--food-groups", action="store_true",
                        help="เฉพาะแทนที่ ingredient_food_group จาก ingredient_food_group.csv (ไม่โหลดอื่น)")
    parser.add_argument("--exclude-llm", action="store_true", help="--food-groups: ไม่โหลดแถวที่ LLM จัด")
    parser.add_argument("--ddl-file", help="--food-groups dry-run: รัน DDL (ร่าง migration) ก่อนในทรานแซกชันเดียวกัน")
    args = parser.parse_args(argv)
    if args.food_groups:
        raise SystemExit(load_food_groups(commit=args.commit, exclude_llm=args.exclude_llm, ddl_file=args.ddl_file))
    if args.update_categories:
        raise SystemExit(update_categories(commit=args.commit))
    raise SystemExit(run(commit=args.commit, allow_nonempty=args.allow_nonempty))


if __name__ == "__main__":
    main()
