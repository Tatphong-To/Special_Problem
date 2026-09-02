"""Turn the Lotus's raw ingredient workbook into a product table.

Run from the project root:
    python -m scraper.processing.clean.lotus_clean

Reads scraper/data/raw/ingredient/lotus_raw.xlsx (never modified) and writes
scraper/data/clean/ingredient/lotus/products.csv with columns that map onto the
`product` table in V1__init_meal_recommendation_schema.sql (minus the columns the
database fills itself: product_id UUID, ingredient_id, created_at).
"""

from __future__ import annotations

import re
from pathlib import Path
from typing import Any
from urllib.parse import urlsplit, urlunsplit

import pandas as pd

from scraper.config import LOTUS_CLEAN_DIR, LOTUS_RAW_FILE
from scraper.processing.clean.aroifin_clean import stable_id, text


OUTPUT_COLUMNS = [
    "product_key",        # stable per-product id (dedupe / upsert key)
    "product_name",
    "category",
    "price",
    "original_price",
    "image_url",
    "source_url",         # canonical (query string dropped)
    "source_product_id",  # Lotus id from the URL — reference only, unreliable in raw
    "source",
]

OPTIONAL_FIELDS = ("price", "original_price", "image_url", "source_product_id")


def canonical_url(url: Any) -> str:
    """Drop query string + fragment and any trailing slash so one product = one URL."""
    cleaned = text(url)
    if not cleaned:
        return ""
    parts = urlsplit(cleaned)
    return urlunsplit((parts.scheme, parts.netloc, parts.path.rstrip("/"), "", ""))


def source_product_id(url: Any) -> str:
    """Lotus product id from a URL path, e.g. .../th/product/75753176 -> '75753176'."""
    match = re.search(r"/product/(\d+)", text(url))
    return match.group(1) if match else ""


def as_price(value: Any) -> float | None:
    if pd.isna(value):
        return None
    try:
        return round(float(value), 2)
    except (TypeError, ValueError):
        return None


def _completeness(row: dict[str, Any]) -> int:
    """How many optional fields a row has — used to keep the richest duplicate."""
    return sum(bool(row[field]) for field in OPTIONAL_FIELDS)


def build_products(raw: pd.DataFrame) -> pd.DataFrame:
    """Normalise rows, drop unusable ones, and collapse duplicate URLs."""
    rows: dict[str, dict[str, Any]] = {}
    skipped_no_name = 0
    skipped_no_url = 0

    for record in raw.to_dict(orient="records"):
        name = text(record.get("product_name"))
        url = canonical_url(record.get("source_url"))

        if not name:
            skipped_no_name += 1
            continue
        if not url:
            skipped_no_url += 1
            continue

        key = stable_id("prod", f"lotus|{url}")
        row = {
            "product_key": key,
            "product_name": name,
            "category": text(record.get("category")),
            "price": as_price(record.get("price")),
            "original_price": as_price(record.get("original_price")),
            "image_url": text(record.get("image_url")),
            "source_url": url,
            "source_product_id": (
                source_product_id(record.get("source_url")) or source_product_id(url)
            ),
            "source": "Lotus",
        }

        current = rows.get(key)
        if current is None or _completeness(row) > _completeness(current):
            rows[key] = row

    frame = pd.DataFrame(list(rows.values()), columns=OUTPUT_COLUMNS)
    frame.attrs["skipped_no_name"] = skipped_no_name
    frame.attrs["skipped_no_url"] = skipped_no_url
    return frame


def save(products: pd.DataFrame, output_dir: Path = LOTUS_CLEAN_DIR) -> Path:
    output_dir.mkdir(parents=True, exist_ok=True)
    path = output_dir / "products.csv"
    products.to_csv(path, index=False, encoding="utf-8-sig")
    return path


def _blank_count(series: pd.Series) -> int:
    return int((series.isna() | (series.astype(str).str.strip() == "")).sum())


def main() -> None:
    raw = pd.read_excel(LOTUS_RAW_FILE)
    products = build_products(raw)
    path = save(products)

    print(f"Lotus clean: {LOTUS_RAW_FILE.name} -> {path}")
    print(f"  raw rows:            {len(raw)}")
    print(f"  skipped (no name):   {products.attrs.get('skipped_no_name', 0)}")
    print(f"  skipped (no url):    {products.attrs.get('skipped_no_url', 0)}")
    print(f"  unique products out: {len(products)}")
    for column in OPTIONAL_FIELDS:
        print(f"  blank {column}: {_blank_count(products[column])}/{len(products)}")
    print(f"  categories: {products['category'].nunique()}")


if __name__ == "__main__":
    main()
