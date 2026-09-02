"""Turn the Lotus's raw ingredient workbook into a product table.

Run from the project root:
    python -m scraper.processing.clean.lotus_clean

Reads scraper/data/raw/ingredient/lotus_raw.xlsx (never modified) and writes
scraper/data/clean/ingredient/lotus/products.csv — columns map onto the `product`
table in V1__init_meal_recommendation_schema.sql (minus product_id UUID,
ingredient_id and created_at, which the database fills itself).
"""

from __future__ import annotations

import re
from typing import Any

import pandas as pd

from scraper.config import LOTUS_CLEAN_DIR, LOTUS_RAW_FILE
from scraper.processing.clean.product_common import (
    build_products,
    print_report,
    save,
)


def _lotus_id(value: Any) -> str:
    """Lotus product id from a URL path, e.g. .../th/product/75753176 -> '75753176'.

    Many rows use slug URLs (.../product/lotuss-pathum-...) with no numeric id;
    those come back as "" and rely on product_key for identity.
    """
    match = re.search(r"/product/(\d+)", str(value or ""))
    return match.group(1) if match else ""


def _id_extractor(record: dict[str, Any], canonical: str) -> str:
    return _lotus_id(record.get("source_url")) or _lotus_id(canonical)


def main() -> None:
    raw = pd.read_excel(LOTUS_RAW_FILE)
    products = build_products(
        raw,
        source="Lotus",
        key_prefix="lotus",
        id_extractor=_id_extractor,
    )
    path = save(products, LOTUS_CLEAN_DIR)
    print_report("Lotus", raw, products, path)


if __name__ == "__main__":
    main()
