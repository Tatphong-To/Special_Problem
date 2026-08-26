"""Export cleaned Aroifin recipes to a multi-sheet Excel database.

Run from the project root:
    python -m scraper.processing.export.aroifin_export
"""

from __future__ import annotations

from pathlib import Path

import pandas as pd

from scraper.config import AROIFIN_DATABASE_FILE, AROIFIN_RAW_FILE
from scraper.processing.clean.aroifin_clean import TABLE_NAMES, build_tables


def write_database(tables: dict[str, pd.DataFrame], output_file: Path = AROIFIN_DATABASE_FILE) -> None:
    """Write the database workbook; raw scrape data is never modified."""
    output_file.parent.mkdir(parents=True, exist_ok=True)
    with pd.ExcelWriter(output_file, engine="openpyxl") as writer:
        for name in TABLE_NAMES:
            data = tables[name]
            data.to_excel(writer, sheet_name=name, index=False)
            worksheet = writer.sheets[name]
            worksheet.freeze_panes = "A2"
            worksheet.auto_filter.ref = worksheet.dimensions
            for column in worksheet.columns:
                width = min(max(len(str(cell.value or "")) for cell in column) + 2, 48)
                worksheet.column_dimensions[column[0].column_letter].width = width


def main() -> None:
    tables = build_tables(pd.read_excel(AROIFIN_RAW_FILE))
    write_database(tables)
    print(f"Database exported: {AROIFIN_DATABASE_FILE}")
    for name in TABLE_NAMES:
        print(f"  {name}: {len(tables[name])} rows")


if __name__ == "__main__":
    main()
