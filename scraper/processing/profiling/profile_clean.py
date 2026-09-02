"""Data-quality gate for the cleaned CSVs, run before the big matching / DB-load work.

Run from the project root:
    python -m scraper.processing.profiling.profile_clean               # all sources
    python -m scraper.processing.profiling.profile_clean --source lotus
    python -m scraper.processing.profiling.profile_clean --json

Each source is checked against its target table(s) in
V1__init_meal_recommendation_schema.sql. A *blocker* means the data would break a
NOT NULL / UNIQUE / FOREIGN KEY constraint (or is nonsense like a negative price);
a *warning* is worth knowing but does not stop the pipeline.

Exit code: 0 if every requested source is READY, 1 otherwise.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Iterable

import pandas as pd

from scraper.config import (
    AROIFIN_CLEAN_DIR,
    AROIFIN_RAW_FILE,
    BIGC_CATEGORIES,
    BIGC_CLEAN_DIR,
    BIGC_RAW_FILE,
    CALFORLIFE_CLEAN_DIR,
    CALFORLIFE_END_PAGE,
    CALFORLIFE_RAW_FILE,
    LOTUS_CATEGORIES,
    LOTUS_CLEAN_DIR,
    LOTUS_RAW_FILE,
    SCRAPER_SOURCES,
)

_NULLISH = {"", "nan", "none", "nat", "<na>"}


# ---------------------------------------------------------------------------
# report container + generic checks
# ---------------------------------------------------------------------------
class Report:
    def __init__(self, source: str) -> None:
        self.source = source
        self.blockers: list[str] = []
        self.warnings: list[str] = []
        self.metrics: dict[str, object] = {}

    def blocker(self, message: str) -> None:
        self.blockers.append(message)

    def warn(self, message: str) -> None:
        self.warnings.append(message)

    @property
    def verdict(self) -> str:
        return "READY" if not self.blockers else "NOT READY"

    def as_dict(self) -> dict[str, object]:
        return {
            "source": self.source,
            "verdict": self.verdict,
            "blockers": self.blockers,
            "warnings": self.warnings,
            "metrics": self.metrics,
        }


def _blank(series: pd.Series) -> pd.Series:
    return series.isna() | series.astype(str).str.strip().str.lower().isin(_NULLISH)


def _null_rates(frame: pd.DataFrame) -> dict[str, float]:
    return {c: round(float(_blank(frame[c]).mean()) * 100, 1) for c in frame.columns}


def check_key(rep: Report, frame: pd.DataFrame, table: str, cols: list[str]) -> None:
    for col in cols:
        blanks = int(_blank(frame[col]).sum())
        if blanks:
            rep.blocker(f"{table}: {blanks} แถวมี {col} ว่าง (ส่วนหนึ่งของ key)")
    dups = int(frame.duplicated(subset=cols).sum())
    if dups:
        rep.blocker(f"{table}: key {'+'.join(cols)} ซ้ำ {dups} แถว")
    rep.metrics.setdefault(table, {})["key_dups"] = dups  # type: ignore[index]


def check_not_null(rep: Report, frame: pd.DataFrame, table: str, cols: Iterable[str]) -> None:
    for col in cols:
        blanks = int(_blank(frame[col]).sum())
        if blanks:
            rep.blocker(f"{table}: {blanks}/{len(frame)} แถวมี {col} ว่าง (NOT NULL)")


def check_numeric(
    rep: Report,
    frame: pd.DataFrame,
    table: str,
    cols: Iterable[str],
    *,
    non_negative: bool = True,
    positive: bool = False,
) -> None:
    for col in cols:
        numeric = pd.to_numeric(frame[col], errors="coerce")
        unpar_seable = int((numeric.isna() & ~_blank(frame[col])).sum())
        if unpar_seable:
            rep.blocker(f"{table}: {col} มีค่า parse เป็นตัวเลขไม่ได้ {unpar_seable} แถว")
        if positive and int((numeric <= 0).sum()):
            rep.blocker(f"{table}: {col} มีค่า <= 0 จำนวน {int((numeric <= 0).sum())} แถว")
        elif non_negative and int((numeric < 0).sum()):
            rep.blocker(f"{table}: {col} มีค่าติดลบ {int((numeric < 0).sum())} แถว")


def check_fk(
    rep: Report,
    child: pd.DataFrame,
    table: str,
    col: str,
    parent_values: set,
    parent_name: str,
) -> None:
    missing = child[~_blank(child[col]) & ~child[col].isin(parent_values)]
    if len(missing):
        rep.blocker(
            f"{table}: {col} {len(missing)} แถวไม่มีใน {parent_name}"
        )
    rep.metrics.setdefault(table, {})["fk_missing"] = len(missing)  # type: ignore[index]


def _read_csv(path: Path, **kwargs) -> pd.DataFrame | None:
    if not path.exists():
        return None
    return pd.read_csv(path, **kwargs)


def _row_ratio(rep: Report, table: str, clean_rows: int, raw_path: Path) -> None:
    if not raw_path.exists():
        return
    raw_rows = len(pd.read_excel(raw_path))
    rep.metrics.setdefault(table, {})["rows"] = clean_rows  # type: ignore[index]
    rep.metrics[table]["raw_rows"] = raw_rows  # type: ignore[index]
    kept = round(clean_rows / raw_rows * 100, 1) if raw_rows else 0.0
    rep.metrics[table]["kept_pct_of_raw"] = kept  # type: ignore[index]
    if raw_rows and kept < 50:
        rep.warn(f"{table}: clean เหลือ {kept}% ของ raw ({clean_rows}/{raw_rows}) - หดเยอะผิดปกติ?")


# ---------------------------------------------------------------------------
# per-source profilers
# ---------------------------------------------------------------------------
def profile_aroifin() -> Report:
    rep = Report("aroifin")
    recipes = _read_csv(AROIFIN_CLEAN_DIR / "recipes.csv")
    ings = _read_csv(AROIFIN_CLEAN_DIR / "ingredients.csv")
    r_ings = _read_csv(AROIFIN_CLEAN_DIR / "recipe_ingredients.csv")
    steps = _read_csv(AROIFIN_CLEAN_DIR / "recipe_steps.csv")
    if any(f is None for f in (recipes, ings, r_ings, steps)):
        rep.blocker("ไม่พบ clean CSV ครบทั้ง 4 ไฟล์ (รัน `--clean aroifin` ก่อน)")
        return rep

    _row_ratio(rep, "recipes", len(recipes), AROIFIN_RAW_FILE)
    check_key(rep, recipes, "recipes", ["recipe_id"])
    check_not_null(rep, recipes, "recipes", ["menu_name"])  # recipe.menu_name NOT NULL
    check_numeric(rep, recipes, "recipes",
                  ["servings_count", "prep_time_minutes", "cook_time_minutes"])
    bad_json = int(recipes["tags"].dropna().map(_bad_json_array).sum())
    if bad_json:
        rep.warn(f"recipes: tags ไม่ใช่ JSON array ที่ parse ได้ {bad_json} แถว")
    bad_status = sorted(set(recipes["data_status"].dropna()) - {"complete", "needs_review"})
    if bad_status:
        rep.warn(f"recipes: data_status นอกเหนือ complete/needs_review: {bad_status}")
    needs_review = int((recipes["data_status"] == "needs_review").sum())
    rep.metrics["recipes"]["needs_review"] = needs_review  # type: ignore[index]
    if needs_review:
        rep.warn(f"recipes: {needs_review}/{len(recipes)} แถว data_status=needs_review "
                 "(ไม่มี ingredient หรือ step)")

    check_key(rep, ings, "ingredients", ["ingredient_id"])
    check_not_null(rep, ings, "ingredients", ["ingredient_name", "ingredient_key"])
    rep.metrics.setdefault("ingredients", {})["rows"] = len(ings)  # type: ignore[index]

    # UNIQUE (menu_id, ingredient_id, position) ตาม V2 migration — วัตถุดิบซ้ำได้ถ้าคนละ position
    check_key(rep, r_ings, "recipe_ingredients", ["recipe_id", "ingredient_id", "position"])
    check_numeric(rep, r_ings, "recipe_ingredients", ["position"], positive=True)
    check_fk(rep, r_ings, "recipe_ingredients", "recipe_id",
             set(recipes["recipe_id"]), "recipes.recipe_id")
    check_fk(rep, r_ings, "recipe_ingredients", "ingredient_id",
             set(ings["ingredient_id"]), "ingredients.ingredient_id")

    check_key(rep, steps, "recipe_steps", ["recipe_id", "step_number"])
    check_numeric(rep, steps, "recipe_steps", ["step_number"], positive=True)
    check_not_null(rep, steps, "recipe_steps", ["instruction"])
    check_fk(rep, steps, "recipe_steps", "recipe_id",
             set(recipes["recipe_id"]), "recipes.recipe_id")

    complete = recipes.loc[recipes["data_status"] == "complete", "recipe_id"]
    no_ing = int((~complete.isin(r_ings["recipe_id"])).sum())
    no_step = int((~complete.isin(steps["recipe_id"])).sum())
    if no_ing:
        rep.warn(f"recipes: {no_ing} recipe ที่ complete แต่ไม่มี row ใน recipe_ingredients")
    if no_step:
        rep.warn(f"recipes: {no_step} recipe ที่ complete แต่ไม่มี row ใน recipe_steps")

    rep.metrics["null_rate_pct"] = {
        "recipes": _null_rates(recipes),
        "ingredients": _null_rates(ings),
        "recipe_ingredients": _null_rates(r_ings),
        "recipe_steps": _null_rates(steps),
    }
    return rep


def _bad_json_array(value: object) -> bool:
    try:
        parsed = json.loads(value)  # type: ignore[arg-type]
    except (TypeError, ValueError):
        return True
    return not isinstance(parsed, list)


def _profile_product_source(source: str, clean_dir: Path, raw_file: Path,
                            categories: set, source_literal: str) -> Report:
    rep = Report(source)
    products = _read_csv(clean_dir / "products.csv",
                         dtype={"source_product_id": "string"})
    if products is None:
        rep.blocker(f"ไม่พบ {clean_dir / 'products.csv'} (รัน `--clean {source}` ก่อน)")
        return rep

    _row_ratio(rep, "products", len(products), raw_file)
    check_key(rep, products, "products", ["product_key"])
    check_not_null(rep, products, "products", ["product_name"])
    dup_url = int(products.duplicated(subset=["source_url"]).sum())
    if dup_url:
        rep.warn(f"products: source_url ซ้ำ {dup_url} แถว (คาดว่าไม่ควรมี)")
    check_numeric(rep, products, "products", ["price", "original_price"])

    both = products.dropna(subset=["price", "original_price"])
    lower_original = int((pd.to_numeric(both["original_price"], errors="coerce")
                          < pd.to_numeric(both["price"], errors="coerce")).sum())
    if lower_original:
        rep.warn(f"products: original_price < price {lower_original} แถว")

    blank_cat = int(_blank(products["category"]).sum())
    if blank_cat:
        rep.blocker(f"products: category ว่าง {blank_cat} แถว")
    unexpected = sorted(set(products["category"].dropna()) - categories)
    if unexpected:
        rep.warn(f"products: category นอก config: {unexpected}")

    wrong_source = int((products["source"] != source_literal).sum())
    if wrong_source:
        rep.blocker(f"products: source != '{source_literal}' จำนวน {wrong_source} แถว")

    per_cat = products["category"].value_counts()
    rep.metrics["products"]["per_category"] = per_cat.to_dict()  # type: ignore[index]
    if source == "bigc":
        capped = per_cat[per_cat == 90]
        if len(capped) >= 5:
            rep.warn(f"products: {len(capped)} หมวดมี 90 แถวพอดี - อาจ truncated "
                     "(pagination issue ที่รู้แล้ว, ยังไม่ยืนยันสาเหตุ)")

    rep.metrics["null_rate_pct"] = {"products": _null_rates(products)}
    return rep


def profile_lotus() -> Report:
    return _profile_product_source("lotus", LOTUS_CLEAN_DIR, LOTUS_RAW_FILE,
                                   set(LOTUS_CATEGORIES), "Lotus")


def profile_bigc() -> Report:
    return _profile_product_source("bigc", BIGC_CLEAN_DIR, BIGC_RAW_FILE,
                                   set(BIGC_CATEGORIES), "BigC")


def profile_calforlife() -> Report:
    rep = Report("calforlife")
    items = _read_csv(CALFORLIFE_CLEAN_DIR / "food_items.csv")
    servings = _read_csv(CALFORLIFE_CLEAN_DIR / "food_nutrition_servings.csv")
    if items is None or servings is None:
        rep.blocker("ไม่พบ food_items.csv / food_nutrition_servings.csv (รัน `--clean calforlife` ก่อน)")
        return rep

    _row_ratio(rep, "food_nutrition_servings", len(servings), CALFORLIFE_RAW_FILE)
    rep.metrics.setdefault("food_items", {})["rows"] = len(items)  # type: ignore[index]

    check_key(rep, items, "food_items", ["food_slug"])
    for col in ("food_url", "food_name_en"):
        blanks = int(_blank(items[col]).sum())
        if blanks:
            rep.warn(f"food_items: {col} ว่าง {blanks}/{len(items)} แถว")
    th_present = int((~_blank(items["food_name_th"])).sum())
    rep.metrics["food_items"]["with_food_name_th"] = th_present  # type: ignore[index]

    check_key(rep, servings, "food_nutrition_servings", ["food_slug", "serving_index"])
    check_fk(rep, servings, "food_nutrition_servings", "food_slug",
             set(items["food_slug"]), "food_items.food_slug")
    check_numeric(rep, servings, "food_nutrition_servings", ["serving_index"])
    check_numeric(rep, servings, "food_nutrition_servings", ["serving_value"], positive=True)
    check_numeric(rep, servings, "food_nutrition_servings",
                  ["calories_kcal", "fat_g", "carbohydrate_g", "protein_g"])

    page = pd.to_numeric(servings["page_number"], errors="coerce")
    out_of_range = int(((page < 1) | (page > CALFORLIFE_END_PAGE)).sum())
    if out_of_range:
        rep.warn(f"food_nutrition_servings: page_number นอกช่วง 1..{CALFORLIFE_END_PAGE} "
                 f"จำนวน {out_of_range} แถว")

    all_null = [c for c in servings.columns if _blank(servings[c]).all()]
    if all_null:
        rep.metrics["food_nutrition_servings"]["all_null_columns"] = all_null  # type: ignore[index]

    no_serving = int((~items["food_slug"].isin(servings["food_slug"])).sum())
    if no_serving:
        rep.blocker(f"food_items: {no_serving} food ไม่มี serving เลย")

    rep.metrics["null_rate_pct"] = {
        "food_items": _null_rates(items),
        "food_nutrition_servings": _null_rates(servings),
    }
    return rep


PROFILERS = {
    "aroifin": profile_aroifin,
    "lotus": profile_lotus,
    "bigc": profile_bigc,
    "calforlife": profile_calforlife,
}


# ---------------------------------------------------------------------------
# cross-source readiness (rough — early warning before Phase 2)
# ---------------------------------------------------------------------------
def cross_source_match_rate() -> dict[str, object] | None:
    ings = _read_csv(AROIFIN_CLEAN_DIR / "ingredients.csv")
    if ings is None:
        return None
    names = [str(n).strip().lower() for n in ings["ingredient_name"].dropna() if str(n).strip()]
    total = len(names)
    if not total:
        return None

    product_frames = [
        f for f in (
            _read_csv(LOTUS_CLEAN_DIR / "products.csv"),
            _read_csv(BIGC_CLEAN_DIR / "products.csv"),
        ) if f is not None
    ]
    items = _read_csv(CALFORLIFE_CLEAN_DIR / "food_items.csv")

    product_blob = "\x00".join(
        pd.concat(product_frames)["product_name"].dropna().astype(str).str.lower()
    ) if product_frames else ""
    food_blob = "\x00".join(
        pd.concat([items["food_name_en"].dropna().astype(str),
                   items["food_name_th"].dropna().astype(str)]).str.lower()
    ) if items is not None else ""

    prod_hits = sum(1 for n in names if n and n in product_blob)
    food_hits = sum(1 for n in names if n and n in food_blob)
    either = sum(1 for n in names if n and (n in product_blob or n in food_blob))

    return {
        "ingredient_names": total,
        "substring_in_product_name_pct": round(prod_hits / total * 100, 1),
        "substring_in_food_name_pct": round(food_hits / total * 100, 1),
        "in_either_pct": round(either / total * 100, 1),
        "note": "lowercase + substring เท่านั้น (ยังไม่ fuzzy) - เป็นสัญญาณหยาบ ๆ ก่อน Phase 2",
    }


# ---------------------------------------------------------------------------
# rendering + CLI
# ---------------------------------------------------------------------------
def render_text(reports: list[Report], cross: dict[str, object] | None) -> str:
    lines: list[str] = []
    for rep in reports:
        lines.append("=" * 72)
        lines.append(f"{rep.source.upper()}  ->  {rep.verdict}")
        lines.append("=" * 72)
        for table, data in rep.metrics.items():
            if table == "null_rate_pct":
                continue
            if isinstance(data, dict):
                summary = ", ".join(f"{k}={v}" for k, v in data.items()
                                    if not isinstance(v, (dict, list)))
                lines.append(f"  [{table}] {summary}")
        if rep.blockers:
            lines.append("  BLOCKERS:")
            lines.extend(f"    - {item}" for item in rep.blockers)
        if rep.warnings:
            lines.append("  warnings:")
            lines.extend(f"    - {item}" for item in rep.warnings)
        if not rep.blockers and not rep.warnings:
            lines.append("  (no blockers, no warnings)")
        lines.append("")

    if cross is not None:
        lines.append("-" * 72)
        lines.append("CROSS-SOURCE (rough ingredient-name coverage, pre-Phase 2)")
        for key, value in cross.items():
            lines.append(f"  {key}: {value}")
        lines.append("")

    overall = "READY" if all(r.verdict == "READY" for r in reports) else "NOT READY"
    lines.append(f"OVERALL: {overall}")
    return "\n".join(lines)


def profile(sources: list[str] | None) -> tuple[list[Report], dict[str, object] | None]:
    targets = sources or list(SCRAPER_SOURCES)
    reports = [PROFILERS[s]() for s in targets if s in PROFILERS]
    cross = cross_source_match_rate() if set(targets) >= set(SCRAPER_SOURCES) else None
    return reports, cross


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        prog="python -m scraper.processing.profiling.profile_clean",
        description="Profile the cleaned CSVs against the DB schema.",
    )
    parser.add_argument("--source", nargs="+", choices=list(SCRAPER_SOURCES),
                        metavar="SOURCE", help="แหล่งที่จะเช็ค (ไม่ระบุ = ทุกแหล่ง)")
    parser.add_argument("--json", action="store_true", help="พิมพ์เป็น JSON")
    args = parser.parse_args(argv)

    reports, cross = profile(args.source)
    if args.json:
        payload = {
            "reports": [r.as_dict() for r in reports],
            "cross_source": cross,
            "overall": "READY" if all(r.verdict == "READY" for r in reports) else "NOT READY",
        }
        print(json.dumps(payload, ensure_ascii=False, indent=2))
    else:
        print(render_text(reports, cross))

    return 0 if all(r.verdict == "READY" for r in reports) else 1


if __name__ == "__main__":
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")  # type: ignore[union-attr]
    raise SystemExit(main())
