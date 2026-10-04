"""เทียบจำนวนวัตถุดิบ/วิธีทำในหน้าเว็บ Aroifin (ด้วย parser ปัจจุบัน) กับ aroifin_raw.xlsx — อ่านอย่างเดียว.

    python -m scraper.processing.profiling.aroifin_source_check            # ทุก URL ใน raw (resume ได้)
    python -m scraper.processing.profiling.aroifin_source_check --limit 5

ไม่เขียน raw / clean / DB. ผลต่อ URL ต่อท้ายใน scraper/data/audit/aroifin_source_check.csv ทันทีที่ดึงเสร็จ
(รันซ้ำจะข้าม URL ที่มีผลแล้ว). เมนูที่ "เว็บมีมากกว่า raw" = ข้อมูลเราไม่ครบ → ดึงใหม่ด้วย
`python -m scraper.main --rescrape-aroifin` แล้วโหลดด้วย recipe_refresh.
"""

from __future__ import annotations

import argparse
import csv
import json
import sys
from pathlib import Path

import pandas as pd
import requests

from scraper.config import AROIFIN_RAW_FILE, DATA_DIR
from scraper.scrapers.recipe.aroifin import AroifinAccessError, AroifinScraper

OUT = DATA_DIR / "audit" / "aroifin_source_check.csv"
COLUMNS = ["source_url", "menu_name", "raw_ingredients", "web_ingredients", "raw_steps", "web_steps", "status"]


def raw_counts() -> list[dict]:
    raw = pd.read_excel(AROIFIN_RAW_FILE)
    out = []
    for r in raw.to_dict(orient="records"):
        ing = json.loads(r["ingredients"]) if isinstance(r["ingredients"], str) else []
        steps = json.loads(r["instructions"]) if isinstance(r["instructions"], str) else []
        out.append({"source_url": r["source_url"], "menu_name": r["menu_name"],
                    "raw_ingredients": len(ing), "raw_steps": len(steps)})
    return out


def status(raw_i: int, web_i: int, raw_s: int, web_s: int) -> str:
    if web_i > raw_i or web_s > raw_s:
        return "web_has_more"
    if web_i < raw_i or web_s < raw_s:
        return "web_has_less"
    return "same"


def main(argv: list[str] | None = None) -> None:
    parser = argparse.ArgumentParser(prog="python -m scraper.processing.profiling.aroifin_source_check")
    parser.add_argument("--out", type=Path, default=OUT)
    parser.add_argument("--limit", type=int, help="ตรวจแค่ N URL แรกที่ยังไม่มีผล")
    args = parser.parse_args(argv)
    sys.stdout.reconfigure(encoding="utf-8")

    done = set()
    if args.out.exists():
        with open(args.out, encoding="utf-8-sig") as f:
            done = {row["source_url"] for row in csv.DictReader(f) if row["status"] != "error"}
    todo = [r for r in raw_counts() if r["source_url"] not in done]
    if args.limit:
        todo = todo[:args.limit]
    print(f"already checked {len(done)}, to check {len(todo)}")

    args.out.parent.mkdir(parents=True, exist_ok=True)
    new_file = not args.out.exists()
    scraper = AroifinScraper()
    with open(args.out, "a", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=COLUMNS)
        if new_file:
            w.writeheader()
        for n, r in enumerate(todo, start=1):
            try:
                content = scraper.content_root(scraper.fetch_soup(r["source_url"]))
                ing, steps = scraper.recipe_sections(content)
                row = {**r, "web_ingredients": len(ing), "web_steps": len(steps),
                       "status": status(r["raw_ingredients"], len(ing), r["raw_steps"], len(steps))}
            except AroifinAccessError as error:
                print(f"ACCESS STOPPED: {error}")
                break
            except requests.RequestException as error:
                row = {**r, "web_ingredients": "", "web_steps": "", "status": "error"}
                print(f"  error {r['source_url']}: {error}")
            w.writerow(row)
            f.flush()
            if row["status"] != "same":
                print(f"[{n}/{len(todo)}] {row['status']}: {r['menu_name'][:40]} "
                      f"ing {r['raw_ingredients']}->{row['web_ingredients']} steps {r['raw_steps']}->{row['web_steps']}")
            if n < len(todo):
                scraper.random_delay()
    print("done")


if __name__ == "__main__":
    main()
