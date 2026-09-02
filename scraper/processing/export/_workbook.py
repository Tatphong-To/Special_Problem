"""Write a set of DataFrames as formatted sheets in one .xlsx file.

Shared by the export step. Formatting (frozen header row, auto-filter, column
widths) was factored out of the old aroifin_export.write_database().
"""

from __future__ import annotations

from pathlib import Path

import pandas as pd


def write_workbook(path: Path, sheets: dict[str, pd.DataFrame]) -> None:
    """Overwrite `path` with one sheet per {name: DataFrame} entry.

    Each sheet gets a frozen header row, an auto-filter over the used range, and
    column widths clamped to a readable maximum.
    """
    path.parent.mkdir(parents=True, exist_ok=True)

    with pd.ExcelWriter(path, engine="openpyxl") as writer:
        for name, frame in sheets.items():
            frame.to_excel(writer, sheet_name=name, index=False)
            worksheet = writer.sheets[name]
            worksheet.freeze_panes = "A2"
            worksheet.auto_filter.ref = worksheet.dimensions
            for column in worksheet.columns:
                longest = max(
                    (len(str(cell.value)) for cell in column if cell.value is not None),
                    default=0,
                )
                letter = column[0].column_letter
                worksheet.column_dimensions[letter].width = min(longest + 2, 48)
