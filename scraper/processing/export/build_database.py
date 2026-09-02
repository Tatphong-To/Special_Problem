"""Assemble every cleaned CSV into database/excel/food_database.xlsx.

Run from the project root:
    python -m scraper.processing.export.build_database

One deterministic pass: read data/clean/**, write the whole workbook. Sheets
whose source CSV is missing are skipped, so a partial run (only some sources
cleaned) still produces a valid file.

Replaces the former per-source exporters. Lotus and Big C share a single
`products` sheet (told apart by the `source` column), matching the one `product`
table in V1__init_meal_recommendation_schema.sql (P5 decision, 2026-09-02).
"""

from __future__ import annotations

from pathlib import Path

import pandas as pd

from scraper.config import (
    AROIFIN_CLEAN_DIR,
    BIGC_CLEAN_DIR,
    CALFORLIFE_CLEAN_DIR,
    DATABASE_FILE,
    LOTUS_CLEAN_DIR,
)
from scraper.processing.export._workbook import write_workbook


def _read(path: Path, **kwargs) -> pd.DataFrame | None:
    if not path.exists():
        print(f"  skip (missing): {path}")
        return None
    return pd.read_csv(path, **kwargs)


def collect_sheets() -> dict[str, pd.DataFrame]:
    sheets: dict[str, pd.DataFrame] = {}

    # Aroifin recipes -> one sheet each
    for name in ("recipes", "ingredients", "recipe_ingredients", "recipe_steps"):
        frame = _read(AROIFIN_CLEAN_DIR / f"{name}.csv")
        if frame is not None:
            sheets[name] = frame

    # Lotus + Big C -> a single `products` sheet (source column tells them apart)
    product_parts = [
        frame
        for frame in (
            _read(LOTUS_CLEAN_DIR / "products.csv", dtype={"source_product_id": "string"}),
            _read(BIGC_CLEAN_DIR / "products.csv", dtype={"source_product_id": "string"}),
        )
        if frame is not None
    ]
    if product_parts:
        sheets["products"] = pd.concat(product_parts, ignore_index=True)

    # CalforLife nutrition -> two sheets
    for name in ("food_items", "food_nutrition_servings"):
        frame = _read(CALFORLIFE_CLEAN_DIR / f"{name}.csv")
        if frame is not None:
            sheets[name] = frame

    return sheets


def main() -> None:
    print(f"Building {DATABASE_FILE}")
    sheets = collect_sheets()
    if not sheets:
        print("No cleaned CSVs found - nothing to write.")
        return

    write_workbook(DATABASE_FILE, sheets)

    print(f"Wrote {len(sheets)} sheet(s):")
    for name, frame in sheets.items():
        print(f"  {name:26} {len(frame):>6} rows x {len(frame.columns)} cols")


if __name__ == "__main__":
    main()
