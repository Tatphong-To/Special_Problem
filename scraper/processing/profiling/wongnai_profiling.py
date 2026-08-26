"""Profile a Wongnai raw-recipe workbook before scaling a scrape run.

Run from the project root:
    python -m scraper.processing.profiling.wongnai_profiling
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path
from typing import Any

import pandas as pd

from scraper.config import WONGNAI_RAW_FILE


REQUIRED_COLUMNS = (
    "menu_id", "menu_name", "tags", "description", "image_url",
    "ingredients", "instructions", "published_at", "source",
    "source_url", "scraped_at",
)
OPTIONAL_COLUMNS = (
    "servings", "prep_time_minutes", "cook_time_minutes", "state",
    "quality", "recipe_type",
)
MENU_ID_PATTERN = re.compile(r"^[a-f0-9]{32}$")
SOURCE_URL_PATTERN = re.compile(
    r"^https://www\.wongnai\.com/recipes/ugc/[a-f0-9]{32}$"
)
IMAGE_URL_PATTERN = re.compile(r"^https://img\.wongnai\.com/.+")


def is_blank(value: Any) -> bool:
    return pd.isna(value) or (isinstance(value, str) and not value.strip())


def parse_json_list(value: Any) -> list[Any] | None:
    if not isinstance(value, str) or not value.strip():
        return None
    try:
        parsed = json.loads(value)
    except json.JSONDecodeError:
        return None
    return parsed if isinstance(parsed, list) else None


def profile_dataframe(data: pd.DataFrame) -> dict[str, Any]:
    """Return validation metrics and a conservative readiness verdict."""
    row_count = len(data)
    columns = set(data.columns)
    missing_columns = [column for column in REQUIRED_COLUMNS if column not in columns]
    blank_counts = {
        column: int(data[column].map(is_blank).sum())
        for column in data.columns
    }

    ingredient_lists = [parse_json_list(value) for value in data.get("ingredients", [])]
    instruction_lists = [parse_json_list(value) for value in data.get("instructions", [])]
    valid_ingredients = [items for items in ingredient_lists if items]
    valid_instructions = [items for items in instruction_lists if items]
    ingredient_items = [item for items in valid_ingredients for item in items]
    missing_quantities = sum(
        not isinstance(item, dict) or not str(item.get("quantity", "")).strip()
        for item in ingredient_items
    )

    def matches(column: str, pattern: re.Pattern[str]) -> int:
        if column not in columns:
            return 0
        return int(data[column].fillna("").astype(str).map(
            lambda value: bool(pattern.fullmatch(value))
        ).sum())

    core_blank_rows = 0
    if not missing_columns:
        core_blank_rows = int(data[list(REQUIRED_COLUMNS)].map(is_blank).any(axis=1).sum())

    blockers = []
    if missing_columns:
        blockers.append(f"missing required columns: {', '.join(missing_columns)}")
    if core_blank_rows:
        blockers.append(f"{core_blank_rows} rows have a blank required field")
    if data.get("menu_id", pd.Series(dtype=str)).duplicated().sum():
        blockers.append("duplicate menu_id values")
    if data.get("source_url", pd.Series(dtype=str)).duplicated().sum():
        blockers.append("duplicate source_url values")
    if len(valid_ingredients) != row_count or len(valid_instructions) != row_count:
        blockers.append("ingredients or instructions contain empty/invalid JSON lists")

    warnings = []
    for column in OPTIONAL_COLUMNS:
        if column in columns and blank_counts[column]:
            warnings.append(f"{column}: {blank_counts[column]}/{row_count} blank")
    if missing_quantities:
        warnings.append(
            f"ingredient quantities: {missing_quantities}/{len(ingredient_items)} blank"
        )

    verdict = "READY" if not blockers else "NOT READY"
    return {
        "rows": row_count,
        "columns": len(data.columns),
        "blank_counts": blank_counts,
        "duplicates": {
            "menu_id": int(data.get("menu_id", pd.Series(dtype=str)).duplicated().sum()),
            "source_url": int(data.get("source_url", pd.Series(dtype=str)).duplicated().sum()),
        },
        "format_checks": {
            "valid_menu_ids": matches("menu_id", MENU_ID_PATTERN),
            "valid_source_urls": matches("source_url", SOURCE_URL_PATTERN),
            "valid_image_urls": matches("image_url", IMAGE_URL_PATTERN),
            "parseable_published_at": int(pd.to_datetime(data.get("published_at"), errors="coerce").notna().sum()),
            "parseable_scraped_at": int(pd.to_datetime(data.get("scraped_at"), errors="coerce").notna().sum()),
        },
        "structured_fields": {
            "valid_nonempty_ingredients": len(valid_ingredients),
            "valid_nonempty_instructions": len(valid_instructions),
            "ingredient_items": len(ingredient_items),
            "ingredient_items_without_quantity": missing_quantities,
            "average_ingredients_per_recipe": round(
                len(ingredient_items) / len(valid_ingredients), 2
            ) if valid_ingredients else 0,
            "average_steps_per_recipe": round(
                sum(len(items) for items in valid_instructions) / len(valid_instructions), 2
            ) if valid_instructions else 0,
        },
        "verdict": verdict,
        "blockers": blockers,
        "warnings": warnings,
    }


def render_report(report: dict[str, Any]) -> str:
    lines = [
        "WONGNAI DATA PROFILE",
        f"Rows: {report['rows']} | Columns: {report['columns']}",
        f"Verdict: {report['verdict']}",
        "",
        "Blank fields:",
    ]
    lines.extend(
        f"  - {column}: {count}/{report['rows']}"
        for column, count in report["blank_counts"].items()
    )
    lines.extend(["", "Format checks:"])
    lines.extend(f"  - {name}: {count}/{report['rows']}" for name, count in report["format_checks"].items())
    lines.extend(["", "Structured fields:"])
    lines.extend(f"  - {name}: {value}" for name, value in report["structured_fields"].items())
    if report["blockers"]:
        lines.extend(["", "Blockers:"] + [f"  - {item}" for item in report["blockers"]])
    if report["warnings"]:
        lines.extend(["", "Warnings:"] + [f"  - {item}" for item in report["warnings"]])
    return "\n".join(lines)


def main() -> None:
    parser = argparse.ArgumentParser(description="Profile Wongnai raw recipe data.")
    parser.add_argument("--input", type=Path, default=WONGNAI_RAW_FILE)
    parser.add_argument("--json", action="store_true", help="Print the report as JSON.")
    args = parser.parse_args()
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    report = profile_dataframe(pd.read_excel(args.input))
    print(json.dumps(report, ensure_ascii=False, indent=2) if args.json else render_report(report))


if __name__ == "__main__":
    main()
