"""Turn the Big C raw ingredient workbook into a product table.

Run from the project root:
    python -m scraper.processing.clean.bigc_clean

Reads scraper/data/raw/ingredient/bigc_raw.xlsx (never modified) and writes
scraper/data/clean/ingredient/bigc/products.csv — same shape as the Lotus output
so both feed the `product` table the same way.

Note (see docs/PROGRESS.md 2026-09-02): the Big C raw data is only page 1 of each
category (Cloudflare blocks page 2+ for the scraper), so 13/16 categories are
capped at ~90 rows. The owner accepted this coverage; no re-scrape.
The raw `discount_percent` column is 100% empty and is dropped here.
"""

from __future__ import annotations

import re
from typing import Any

import pandas as pd

from scraper.config import BIGC_CLEAN_DIR, BIGC_RAW_FILE
from scraper.processing.clean.product_common import (
    build_products,
    print_report,
    save,
)


def _bigc_id(record: dict[str, Any], canonical: str) -> str:
    """Big C product id — the raw `product_id` column is clean (int, no nulls);
    fall back to the trailing number in the URL (.../product/<slug>.<id>)."""
    pid = record.get("product_id")
    if not pd.isna(pid):
        if isinstance(pid, float) and pid.is_integer():
            return str(int(pid))
        return str(pid).strip()
    match = re.search(r"\.(\d+)$", canonical)
    return match.group(1) if match else ""


def main() -> None:
    raw = pd.read_excel(BIGC_RAW_FILE)
    products = build_products(
        raw,
        source="BigC",
        key_prefix="bigc",
        id_extractor=_bigc_id,
    )
    path = save(products, BIGC_CLEAN_DIR)
    print_report("Big C", raw, products, path)


if __name__ == "__main__":
    main()
