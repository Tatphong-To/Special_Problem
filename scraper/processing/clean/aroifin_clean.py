"""Turn Aroifin raw recipes into relational tables without changing the raw file.

Run from the project root:
    python -m scraper.processing.clean.aroifin_clean
"""

from __future__ import annotations

import hashlib
import json
import re
from pathlib import Path
from typing import Any

import pandas as pd

from scraper.config import AROIFIN_CLEAN_DIR, AROIFIN_OVERRIDES_FILE, AROIFIN_RAW_FILE


TABLE_NAMES = ("recipes", "ingredients", "recipe_ingredients", "recipe_steps")
OVERRIDABLE_FIELDS = {"description"}


def text(value: Any) -> str:
    """Return a safe, whitespace-normalised string for Excel/JSON values."""
    if pd.isna(value):
        return ""
    return re.sub(r"\s+", " ", str(value)).strip()


def json_list(value: Any) -> list[Any]:
    if isinstance(value, list):
        return value
    if not isinstance(value, str) or not value.strip():
        return []
    try:
        parsed = json.loads(value)
    except json.JSONDecodeError:
        return []
    return parsed if isinstance(parsed, list) else []


def ingredient_key(name: str) -> str:
    """Create a conservative matching key; keep the original name separately."""
    name = re.sub(r"\([^)]*\)", "", name)
    name = re.sub(r"[^\w\s]", " ", name.casefold())
    return re.sub(r"\s+", " ", name).strip()


def stable_id(prefix: str, value: str) -> str:
    digest = hashlib.sha256(value.encode("utf-8")).hexdigest()[:16]
    return f"{prefix}_{digest}"


def servings_count(value: str) -> int | None:
    match = re.search(r"\d+", value)
    return int(match.group()) if match else None


def as_int(value: Any) -> int | None:
    return None if pd.isna(value) else int(value)


def build_tables(raw: pd.DataFrame) -> dict[str, pd.DataFrame]:
    """Build database-ready tables while retaining incomplete recipes for review."""
    recipe_rows: list[dict[str, Any]] = []
    ingredient_rows: dict[str, dict[str, str]] = {}
    recipe_ingredient_rows: list[dict[str, Any]] = []
    step_rows: list[dict[str, Any]] = []

    for record in raw.to_dict(orient="records"):
        menu_id = text(record.get("menu_id"))
        if not menu_id:
            continue

        ingredient_items = json_list(record.get("ingredients"))
        instructions = json_list(record.get("instructions"))
        valid_ingredients = [item for item in ingredient_items if isinstance(item, dict) and text(item.get("name"))]
        valid_steps = [text(item) for item in instructions if text(item)]
        status = "complete" if valid_ingredients and valid_steps else "needs_review"
        tags = [item.strip() for item in text(record.get("tags")).split("|") if item.strip()]
        serving_text = text(record.get("servings"))

        recipe_rows.append({
            "recipe_id": menu_id,
            "menu_name": text(record.get("menu_name")),
            "description": text(record.get("description")),
            "tags": json.dumps(tags, ensure_ascii=False),
            "image_url": text(record.get("image_url")),
            "servings_text": serving_text,
            "servings_count": servings_count(serving_text),
            "prep_time_minutes": as_int(record.get("prep_time_minutes")),
            "cook_time_minutes": as_int(record.get("cook_time_minutes")),
            "source": text(record.get("source")),
            "source_url": text(record.get("source_url")),
            "published_at": text(record.get("published_at")),
            "scraped_at": text(record.get("scraped_at")),
            "data_status": status,
        })

        for position, item in enumerate(valid_ingredients, start=1):
            raw_name = text(item.get("name"))
            key = ingredient_key(raw_name)
            if not key:
                continue
            ingredient_id = stable_id("ing", key)
            ingredient_rows.setdefault(ingredient_id, {
                "ingredient_id": ingredient_id,
                "ingredient_name": raw_name,
                "ingredient_key": key,
            })
            quantity = text(item.get("quantity"))
            recipe_ingredient_rows.append({
                "recipe_id": menu_id,
                "ingredient_id": ingredient_id,
                "position": position,
                "ingredient_name_raw": raw_name,
                "quantity_text": quantity,
                "quantity_missing": not bool(quantity),
            })

        for position, instruction in enumerate(valid_steps, start=1):
            step_rows.append({
                "recipe_id": menu_id,
                "step_number": position,
                "instruction": instruction,
            })

    return {
        "recipes": pd.DataFrame(recipe_rows),
        "ingredients": pd.DataFrame(ingredient_rows.values()),
        "recipe_ingredients": pd.DataFrame(recipe_ingredient_rows),
        "recipe_steps": pd.DataFrame(step_rows),
    }


def load_overrides(path: Path = AROIFIN_OVERRIDES_FILE) -> dict[str, dict[str, str]]:
    """source_url -> {field: value} สำหรับค่าที่เว็บต้นทางผิดเอง (ไฟล์ไม่มี = ไม่มี override)"""
    if not path.exists():
        return {}
    data = pd.read_csv(path, encoding="utf-8-sig", dtype=str).fillna("")
    out: dict[str, dict[str, str]] = {}
    for row in data.to_dict(orient="records"):
        field = text(row.get("field"))
        if field not in OVERRIDABLE_FIELDS:
            raise ValueError(f"override field not allowed: {field!r} (allowed: {sorted(OVERRIDABLE_FIELDS)})")
        out.setdefault(text(row.get("source_url")), {})[field] = text(row.get("value"))
    return out


def apply_overrides(recipes: pd.DataFrame, overrides: dict[str, dict[str, str]]) -> int:
    applied = 0
    for url, fields in overrides.items():
        mask = recipes["source_url"] == url
        for field, value in fields.items():
            applied += int(mask.sum())
            recipes.loc[mask, field] = value
    return applied


def save_csv_tables(tables: dict[str, pd.DataFrame], output_dir: Path = AROIFIN_CLEAN_DIR) -> None:
    output_dir.mkdir(parents=True, exist_ok=True)
    for name, data in tables.items():
        data.to_csv(output_dir / f"{name}.csv", index=False, encoding="utf-8-sig")


def main() -> None:
    tables = build_tables(pd.read_excel(AROIFIN_RAW_FILE))
    applied = apply_overrides(tables["recipes"], load_overrides())
    save_csv_tables(tables)
    print(f"Overrides applied: {applied} ({AROIFIN_OVERRIDES_FILE.name})")
    print(f"Clean tables saved to {AROIFIN_CLEAN_DIR}")
    for name in TABLE_NAMES:
        print(f"  {name}: {len(tables[name])} rows")


if __name__ == "__main__":
    main()