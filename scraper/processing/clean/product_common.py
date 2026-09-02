"""Shared helpers for turning a raw ingredient/product workbook (Lotus, Big C, ...)
into a table that maps onto the `product` table in
V1__init_meal_recommendation_schema.sql.

The database fills product_id (UUID), ingredient_id and created_at itself, so the
cleaned CSV only carries the scraped fields plus a stable natural key.
"""

from __future__ import annotations

from pathlib import Path
from typing import Any, Callable
from urllib.parse import urlsplit, urlunsplit

import pandas as pd

from scraper.processing.clean.aroifin_clean import stable_id, text


OUTPUT_COLUMNS = [
    "product_key",        # stable per-product id (dedupe / upsert key)
    "product_name",
    "category",
    "price",
    "original_price",
    "image_url",
    "source_url",         # canonical (query string / fragment dropped)
    "source_product_id",  # id from the source site — reference only
    "source",
]

OPTIONAL_FIELDS = ("price", "original_price", "image_url", "source_product_id")

# record + canonical url -> source-site product id (or "")
IdExtractor = Callable[[dict[str, Any], str], str]


def canonical_url(url: Any) -> str:
    """Drop query string + fragment and any trailing slash so one product = one URL."""
    cleaned = text(url)
    if not cleaned:
        return ""
    parts = urlsplit(cleaned)
    return urlunsplit((parts.scheme, parts.netloc, parts.path.rstrip("/"), "", ""))


def as_price(value: Any) -> float | None:
    if pd.isna(value):
        return None
    try:
        return round(float(value), 2)
    except (TypeError, ValueError):
        return None


def completeness(row: dict[str, Any]) -> int:
    """How many optional fields a row has — used to keep the richest duplicate."""
    return sum(bool(row[field]) for field in OPTIONAL_FIELDS)


def blank_count(series: pd.Series) -> int:
    return int((series.isna() | (series.astype(str).str.strip() == "")).sum())


def build_products(
    raw: pd.DataFrame,
    *,
    source: str,
    key_prefix: str,
    id_extractor: IdExtractor,
) -> pd.DataFrame:
    """Normalise rows, drop unusable ones, collapse duplicate canonical URLs."""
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

        key = stable_id("prod", f"{key_prefix}|{url}")
        row = {
            "product_key": key,
            "product_name": name,
            "category": text(record.get("category")),
            "price": as_price(record.get("price")),
            "original_price": as_price(record.get("original_price")),
            "image_url": text(record.get("image_url")),
            "source_url": url,
            "source_product_id": id_extractor(record, url),
            "source": source,
        }

        current = rows.get(key)
        if current is None or completeness(row) > completeness(current):
            rows[key] = row

    frame = pd.DataFrame(list(rows.values()), columns=OUTPUT_COLUMNS)
    frame.attrs["skipped_no_name"] = skipped_no_name
    frame.attrs["skipped_no_url"] = skipped_no_url
    return frame


def save(products: pd.DataFrame, output_dir: Path) -> Path:
    output_dir.mkdir(parents=True, exist_ok=True)
    path = output_dir / "products.csv"
    products.to_csv(path, index=False, encoding="utf-8-sig")
    return path


def print_report(label: str, raw: pd.DataFrame, products: pd.DataFrame, path: Path) -> None:
    print(f"{label} clean: {len(raw)} raw rows -> {path}")
    print(f"  skipped (no name):   {products.attrs.get('skipped_no_name', 0)}")
    print(f"  skipped (no url):    {products.attrs.get('skipped_no_url', 0)}")
    print(f"  unique products out: {len(products)}")
    for column in OPTIONAL_FIELDS:
        print(f"  blank {column}: {blank_count(products[column])}/{len(products)}")
    print(f"  categories: {products['category'].nunique()}")
