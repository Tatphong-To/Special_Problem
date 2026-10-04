"""Refresh selected recipes already in Postgres from the clean + match CSVs (after a re-scrape).

    python -m scraper.processing.load.recipe_refresh --urls URL_FILE --old-master OLD.csv            # dry-run
    python -m scraper.processing.load.recipe_refresh --urls URL_FILE --old-master OLD.csv --commit

Unlike db_loader (first load, INSERT only) this keeps every `recipe.menu_id`:
user_recipe_likes / random_spin_history / user_activity_log reference it ON DELETE CASCADE,
so a recipe row is never deleted — only UPDATEd in place.

Per recipe in URL_FILE (matched by `recipe.source_url`):
  * recipe            : UPDATE content columns (name, description, tags, image, times, ...)
  * recipe_step       : replace the whole set
  * recipe_ingredient : replace the whole set
Shared tables:
  * ingredient_master : INSERT only the masters that are new (name ON CONFLICT -> reuse)
  * product           : link products whose new match points at a NEW master, only when the
                        product is unlinked today (never re-points a product other recipes use)
Everything runs in ONE transaction; dry-run rolls back. Rows of other recipes are checksummed
before/after and the run aborts if they changed.

`--old-master` = ingredient_master.csv from BEFORE re-running the matcher: maps an existing
master hash to the name stored in the DB (the canonical name can shift when variants are added).
"""

from __future__ import annotations

import argparse
from pathlib import Path

import psycopg2
from psycopg2.extras import execute_values

from scraper.config import AROIFIN_CLEAN_DIR, BIGC_CLEAN_DIR, LOTUS_CLEAN_DIR, MATCH_DIR
from scraper.processing.load.db_loader import DSN, _int, _read, _s, _ts
from scraper.processing.load.quantity import parse_quantity

USER_TABLES = ["user_recipe_likes", "random_spin_history", "user_activity_log", "user_meal_log"]
SHARED_COUNTS = ["recipe", "ingredient_master", "product"]


def read_urls(path: Path) -> list[str]:
    with open(path, encoding="utf-8") as f:
        urls = [line.split("#", 1)[0].strip() for line in f]
    return list(dict.fromkeys(u for u in urls if u))


def checksum_others(cur, menu_ids: list[str]) -> tuple:
    """count + md5 of steps/ingredients of every recipe NOT being refreshed"""
    cur.execute(
        "SELECT (SELECT count(*) || ':' || coalesce(md5(string_agg(menu_id || '|' || step_number || '|' || instruction,"
        "  ',' ORDER BY menu_id, step_number)), '') FROM recipe_step WHERE NOT (menu_id = ANY(%s::uuid[]))),"
        " (SELECT count(*) || ':' || coalesce(md5(string_agg(menu_id || '|' || ingredient_id || '|' || position || '|'"
        "  || coalesce(quantity_text, ''), ',' ORDER BY menu_id, position, ingredient_id)), '')"
        "  FROM recipe_ingredient WHERE NOT (menu_id = ANY(%s::uuid[]))),"
        " (SELECT count(*) || ':' || md5(string_agg(r::text, ',' ORDER BY menu_id))"
        "  FROM recipe r WHERE NOT (menu_id = ANY(%s::uuid[])))",
        (menu_ids, menu_ids, menu_ids),
    )
    return cur.fetchone()


def counts(cur, tables: list[str]) -> dict[str, int]:
    out = {}
    for t in tables:
        cur.execute(f"SELECT count(*) FROM {t}")
        out[t] = cur.fetchone()[0]
    return out


def run(url_file: Path, old_master: Path, commit: bool) -> int:
    urls = read_urls(url_file)
    recipes = _read(AROIFIN_CLEAN_DIR / "recipes.csv")
    recipes = recipes[recipes["source_url"].isin(urls)]
    steps = _read(AROIFIN_CLEAN_DIR / "recipe_steps.csv")
    ings = _read(AROIFIN_CLEAN_DIR / "recipe_ingredients.csv")
    alias = _read(MATCH_DIR / "ingredient_alias.csv")
    master = _read(MATCH_DIR / "ingredient_master.csv")
    resolution = _read(MATCH_DIR / "ingredient_resolution.csv")
    pmap = _read(MATCH_DIR / "ingredient_product_map.csv")
    old = _read(old_master)

    alias_map = dict(zip(alias["raw_ingredient_id"], alias["ingredient_master_id"]))
    new_name = {h: _s(n, 150) for h, n in zip(master["ingredient_master_id"], master["name"])}
    old_name = {h: _s(n, 150) for h, n in zip(old["ingredient_master_id"], old["name"])}
    bucket = {h: _s(b, 80) for h, b in zip(resolution["ingredient_master_id"], resolution["bucket"])}

    conn = psycopg2.connect(DSN)
    conn.autocommit = False
    try:
        with conn.cursor() as cur:
            print(f"{'COMMIT' if commit else 'DRY-RUN'} refresh of {len(urls)} recipe URLs\n")
            cur.execute("SELECT source_url, menu_id::text FROM recipe WHERE source_url = ANY(%s)", (urls,))
            url_to_menu = dict(cur.fetchall())
            missing_db = [u for u in urls if u not in url_to_menu]
            missing_csv = sorted(set(urls) - set(recipes["source_url"]))
            if missing_db or missing_csv:
                print(f"ABORT: not in DB {missing_db} / not in clean recipes.csv {missing_csv}")
                return 2
            menu_ids = [url_to_menu[u] for u in urls]
            rid_to_menu = {r.recipe_id: url_to_menu[r.source_url] for r in recipes.itertuples()}

            before_users = counts(cur, USER_TABLES)
            before_shared = counts(cur, SHARED_COUNTS)
            before_others = checksum_others(cur, menu_ids)
            cur.execute("SELECT count(*) FROM recipe_step WHERE menu_id = ANY(%s::uuid[])", (menu_ids,))
            old_steps = cur.fetchone()[0]
            cur.execute("SELECT count(*) FROM recipe_ingredient WHERE menu_id = ANY(%s::uuid[])", (menu_ids,))
            old_ings = cur.fetchone()[0]

            # 1) recipe — UPDATE in place (menu_id kept)
            cur.executemany(
                "UPDATE recipe SET menu_name = %s, tags = %s::jsonb, description = %s, image_url = %s, servings = %s,"
                " prep_time_minutes = %s, cook_time_minutes = %s, quality = %s, published_at = %s, scraped_at = %s"
                " WHERE menu_id = %s::uuid",
                [(_s(r.menu_name, 255) or "(unnamed)", r.tags or "[]", _s(r.description), _s(r.image_url, 500),
                  _int(r.servings_count), _int(r.prep_time_minutes), _int(r.cook_time_minutes),
                  _s(r.data_status, 30), _ts(r.published_at), _ts(r.scraped_at), rid_to_menu[r.recipe_id])
                 for r in recipes.itertuples()],
            )
            print(f"  recipe            : {len(recipes)} updated in place (menu_id kept)")

            # 2) ingredient_master — map hash -> DB uuid; insert only brand-new masters
            needed = {alias_map.get(r.ingredient_id) for r in ings.itertuples() if r.recipe_id in rid_to_menu}
            needed.discard(None)
            cur.execute("SELECT name, id::text FROM ingredient_master")
            db_by_name = dict(cur.fetchall())
            im_uuid, to_insert = {}, []
            for h in sorted(needed):
                for name in (old_name.get(h), new_name.get(h)):
                    if name and name in db_by_name:
                        im_uuid[h] = db_by_name[name]
                        break
                else:
                    to_insert.append((new_name.get(h) or "(unnamed)", bucket.get(h), h))
            new_master_hashes = set()
            if to_insert:
                returned = execute_values(
                    cur, "INSERT INTO ingredient_master (name, category) VALUES %s "
                         "ON CONFLICT (name) DO UPDATE SET name = EXCLUDED.name RETURNING id::text, name, (xmax = 0)",
                    [(n, c) for n, c, _ in to_insert], fetch=True)
                by_name = {name: (uid, inserted) for uid, name, inserted in returned}
                for name, _, h in to_insert:
                    uid, inserted = by_name[name]
                    im_uuid[h] = uid
                    if inserted:
                        new_master_hashes.add(h)
            print(f"  ingredient_master : {len(needed)} used by these recipes -> {len(new_master_hashes)} new inserted")
            for name, cat, h in to_insert:
                if h in new_master_hashes:
                    print(f"      + {name} [{cat or '-'}]")

            # 3) steps — replace whole set
            cur.execute("DELETE FROM recipe_step WHERE menu_id = ANY(%s::uuid[])", (menu_ids,))
            step_rows = [(rid_to_menu[r.recipe_id], _int(r.step_number), _s(r.instruction))
                         for r in steps.itertuples() if r.recipe_id in rid_to_menu and _s(r.instruction)]
            if step_rows:
                execute_values(cur, "INSERT INTO recipe_step (menu_id, step_number, instruction) VALUES %s", step_rows)
            print(f"  recipe_step       : {old_steps} -> {len(step_rows)}")

            # 4) ingredients — replace whole set
            cur.execute("DELETE FROM recipe_ingredient WHERE menu_id = ANY(%s::uuid[])", (menu_ids,))
            ing_rows, seen, skipped = [], set(), 0
            for r in ings.itertuples():
                menu_id = rid_to_menu.get(r.recipe_id)
                if menu_id is None:
                    continue
                uid = im_uuid.get(alias_map.get(r.ingredient_id))
                if uid is None:
                    skipped += 1
                    continue
                position = _int(r.position) or 1
                if (menu_id, uid, position) in seen:
                    continue
                seen.add((menu_id, uid, position))
                qty, unit = parse_quantity(r.quantity_text)
                ing_rows.append((menu_id, uid, qty, unit, position, _s(r.quantity_text, 200)))
            if ing_rows:
                execute_values(cur, "INSERT INTO recipe_ingredient "
                                    "(menu_id, ingredient_id, quantity, unit, position, quantity_text) VALUES %s",
                               ing_rows)
            print(f"  recipe_ingredient : {old_ings} -> {len(ing_rows)} (unmapped skipped {skipped})")

            # 5) products — link to NEW masters only, and only if the product is unlinked
            products = [_read(d / "products.csv") for d in (LOTUS_CLEAN_DIR, BIGC_CLEAN_DIR)
                        if (d / "products.csv").exists()]
            pk_to_url = {}
            for df in products:
                pk_to_url.update(zip(df["product_key"], df["source_url"]))
            links = [(im_uuid[h], pk_to_url[pk]) for pk, h in zip(pmap["product_key"], pmap["ingredient_master_id"])
                     if h in new_master_hashes and pk in pk_to_url]
            linked = already = 0
            for uid, url in links:
                cur.execute("UPDATE product SET ingredient_id = %s::uuid WHERE source_url = %s AND ingredient_id IS NULL",
                            (uid, url))
                if cur.rowcount:
                    linked += 1
                else:
                    already += 1
            print(f"  product           : {len(links)} matched to new masters -> {linked} linked, "
                  f"{already} kept (already linked to another ingredient)")
            cur.execute("SELECT count(DISTINCT ri.ingredient_id), count(DISTINCT p.ingredient_id) FROM recipe_ingredient ri"
                        " LEFT JOIN product p ON p.ingredient_id = ri.ingredient_id WHERE ri.menu_id = ANY(%s::uuid[])",
                        (menu_ids,))
            used, with_product = cur.fetchone()
            print(f"  -> ingredients of these recipes with ≥1 product: {with_product}/{used}")

            # safety
            after_users = counts(cur, USER_TABLES)
            after_shared = counts(cur, SHARED_COUNTS)
            after_others = checksum_others(cur, menu_ids)
            cur.execute("SELECT count(*) FROM ingredient_master im WHERE NOT EXISTS "
                        "(SELECT 1 FROM recipe_ingredient ri WHERE ri.ingredient_id = im.id)")
            unused = cur.fetchone()[0]
            print(f"\nuser tables      : {before_users} -> {after_users}")
            print(f"shared counts    : {before_shared} -> {after_shared}")
            print(f"other recipes    : steps/ingredients/recipe rows "
                  f"{'UNCHANGED' if before_others == after_others else 'CHANGED'}")
            print(f"ingredient_master rows not used by any recipe: {unused}")
            ok = (before_users == after_users and before_others == after_others
                  and before_shared["recipe"] == after_shared["recipe"])
            if not ok:
                print("\nABORT: safety check failed — rolled back")
                conn.rollback()
                return 3

        if commit:
            conn.commit()
            print("\nCOMMITTED.")
        else:
            conn.rollback()
            print("\nrolled back (dry-run).")
        return 0
    finally:
        conn.close()


def main(argv: list[str] | None = None) -> None:
    parser = argparse.ArgumentParser(prog="python -m scraper.processing.load.recipe_refresh")
    parser.add_argument("--urls", type=Path, required=True, help="recipe source_url ที่จะ refresh (บรรทัดละ 1)")
    parser.add_argument("--old-master", type=Path, required=True,
                        help="ingredient_master.csv ก่อนรัน matcher ใหม่ (hash -> ชื่อที่อยู่ใน DB)")
    parser.add_argument("--commit", action="store_true", help="keep the changes (default: dry-run + rollback)")
    args = parser.parse_args(argv)
    raise SystemExit(run(args.urls, args.old_master, args.commit))


if __name__ == "__main__":
    main()
