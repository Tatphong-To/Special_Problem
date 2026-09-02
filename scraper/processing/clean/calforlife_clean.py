"""Split the CalforLife raw nutrition workbook into two relational tables.

Run from the project root:
    python -m scraper.processing.clean.calforlife_clean

Reads scraper/data/raw/nutrition/calforlife_raw.xlsx (never modified) and writes
    scraper/data/clean/nutrition/calforlife/food_items.csv
    scraper/data/clean/nutrition/calforlife/food_nutrition_servings.csv
Columns map directly onto `food_item` and `food_nutrition_serving` in
V1__init_meal_recommendation_schema.sql (the database fills food_item.created_at
and food_nutrition_serving.id itself).

Coverage note (see docs/PROGRESS.md): the raw file is pages 1-70 of 337
(owner paused the scrape) — 2449 foods. Re-scrape decision deferred to Phase 8.1.
"""

from __future__ import annotations

import re
from typing import Any

import pandas as pd

from scraper.config import CALFORLIFE_CLEAN_DIR, CALFORLIFE_RAW_FILE


FOOD_ITEM_COLUMNS = [
    "food_slug",
    "food_name_en",
    "food_name_th",
    "food_url",
    "source",
]

SERVING_COLUMNS = [
    "food_slug",
    "serving_text",
    "serving_value",
    "serving_index",
    "calories_kcal",
    "fat_g",
    "saturated_fat_g",
    "polyunsaturated_fat_g",
    "monounsaturated_fat_g",
    "trans_fat_g",
    "cholesterol_mg",
    "sodium_mg",
    "potassium_mg",
    "carbohydrate_g",
    "fiber_g",
    "sugar_g",
    "protein_g",
    "vitamin_a_dv",
    "vitamin_c_dv",
    "calcium_dv",
    "iron_dv",
    "vitamin_d_dv",
    "vitamin_b6_dv",
    "vitamin_b12_dv",
    "magnesium_dv",
    "page_number",
    "scrape_datetime",
]

_TEXT_COLUMNS = (
    "food_slug",
    "food_name_en",
    "food_name_th",
    "food_url",
    "serving_text",
    "source",
    "scrape_datetime",
)


def _clean_text(value: Any) -> Any:
    if pd.isna(value):
        return value
    return re.sub(r"\s+", " ", str(value)).strip()


def build_tables(raw: pd.DataFrame) -> dict[str, pd.DataFrame]:
    data = raw.copy()
    for column in _TEXT_COLUMNS:
        if column in data:
            data[column] = data[column].map(_clean_text)

    # drop rows with no usable identity
    data = data[data["food_slug"].astype(str).str.strip().ne("")]

    # one nutrition row per (food_slug, serving_index) — raw has page-1 scraped
    # twice, giving identical rows that differ only by scrape_datetime
    servings = (
        data.sort_values(["food_slug", "serving_index"])
        .drop_duplicates(subset=["food_slug", "serving_index"], keep="first")
        .reindex(columns=SERVING_COLUMNS)
        .reset_index(drop=True)
    )

    # one row per food; name/url are consistent per slug in the raw data
    food_items = (
        data.drop_duplicates(subset=["food_slug"], keep="first")
        .reindex(columns=FOOD_ITEM_COLUMNS)
        .sort_values("food_slug")
        .reset_index(drop=True)
    )

    return {"food_items": food_items, "food_nutrition_servings": servings}


def save_tables(tables: dict[str, pd.DataFrame], output_dir=CALFORLIFE_CLEAN_DIR) -> None:
    output_dir.mkdir(parents=True, exist_ok=True)
    for name, frame in tables.items():
        frame.to_csv(output_dir / f"{name}.csv", index=False, encoding="utf-8-sig")


def main() -> None:
    raw = pd.read_excel(CALFORLIFE_RAW_FILE)
    tables = build_tables(raw)
    save_tables(tables)

    items = tables["food_items"]
    servings = tables["food_nutrition_servings"]
    print(f"CalforLife clean: {len(raw)} raw rows -> {CALFORLIFE_CLEAN_DIR}")
    print(f"  food_items.csv:               {len(items)} rows")
    print(f"    with food_name_th:          {int(items['food_name_th'].notna().sum())}/{len(items)}")
    print(f"  food_nutrition_servings.csv:  {len(servings)} rows")
    print(f"    duplicate (slug, serving) dropped: {len(raw) - len(servings)}")
    print(f"    page_number range: {int(servings['page_number'].min())}-{int(servings['page_number'].max())}")
    all_null = [c for c in SERVING_COLUMNS if servings[c].isna().all()]
    print(f"    columns 100% empty (no data from source): {all_null}")


if __name__ == "__main__":
    main()
