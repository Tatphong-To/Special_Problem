"""Orchestrator for the scraper pipeline.

Run from the project root:

    python -m scraper.main --scrape aroifin lotus bigc   # run specific scrapers
    python -m scraper.main --scrape all                  # every source EXCEPT the parked ones
    python -m scraper.main --scrape calforlife --yes     # a parked source, named explicitly
    python -m scraper.main --rescrape-aroifin urls.txt   # scrape listed recipe URLs again (replace in raw)
    python -m scraper.main --clean                       # run every clean step
    python -m scraper.main --clean lotus bigc            # clean specific sources
    python -m scraper.main --export                      # rebuild database/excel/food_database.xlsx
    python -m scraper.main --all                         # --clean (all) + --export
    python -m scraper.main --match                       # Phase 2: ingredient_master -> product -> resolution

--scrape has no default and is never part of --all: it hits live sites, is slow,
and can trip anti-bot protection. --clean / --export are safe to re-run.
"""

from __future__ import annotations

import argparse
import sys

from scraper.config import SCRAPER_SOURCES
from scraper.processing.clean import (
    aroifin_clean,
    bigc_clean,
    calforlife_clean,
    lotus_clean,
)
from scraper.processing.export import build_database
from scraper.scrapers.ingredient.bigc import BigCScraper
from scraper.scrapers.ingredient.lotus import LotusScraper
from scraper.scrapers.nutrition.calforlife import CalforlifeScraper
from scraper.scrapers.recipe.aroifin import AroifinScraper


# parked: left out of `--scrape all`, must be named explicitly, and asks to confirm
PARKED_SCRAPERS = {"calforlife"}

SCRAPERS = {
    "aroifin": AroifinScraper,
    "lotus": LotusScraper,
    "bigc": BigCScraper,
    "calforlife": CalforlifeScraper,
}

CLEANERS = {
    "aroifin": aroifin_clean.main,
    "lotus": lotus_clean.main,
    "bigc": bigc_clean.main,
    "calforlife": calforlife_clean.main,
}

# printed before a scrape run, no prompt — just so a re-scrape is not confusing
SCRAPE_WARNINGS = {
    "bigc": (
        "[!] BigC: pagination เคยเจอปัญหา — ได้แค่หน้าแรกใน 13/16 หมวด "
        "(สาเหตุยังไม่ยืนยันแน่ชัด). re-scrape อาจได้ข้อมูลเท่าเดิม."
    ),
}


def _banner(text: str) -> None:
    print("\n" + "=" * 70)
    print(text)
    print("=" * 70)


def _resolve_scrape_targets(requested: list[str]) -> list[str]:
    if "all" in requested:
        if len(requested) != 1:
            sys.exit("--scrape all ใช้เดี่ยว ๆ เท่านั้น (อย่าปนกับชื่อ source อื่น)")
        return [s for s in SCRAPER_SOURCES if s not in PARKED_SCRAPERS]

    unknown = [s for s in requested if s not in SCRAPERS]
    if unknown:
        sys.exit(
            f"ไม่รู้จัก source: {', '.join(unknown)} "
            f"(มี: {', '.join(SCRAPER_SOURCES)}, all)"
        )
    # keep the canonical order, drop duplicates
    return [s for s in SCRAPER_SOURCES if s in set(requested)]


def _confirm_parked(source: str, assume_yes: bool) -> bool:
    if assume_yes:
        return True
    try:
        reply = input(
            f"'{source}' เป็น scraper ที่ parked ไว้ (ยิงเว็บจริง). พิมพ์ 'yes' เพื่อรัน: "
        )
    except EOFError:
        return False
    return reply.strip().lower() == "yes"


def run_scrape(requested: list[str], assume_yes: bool) -> None:
    for source in _resolve_scrape_targets(requested):
        if source in SCRAPE_WARNINGS:
            print(SCRAPE_WARNINGS[source])
        if source in PARKED_SCRAPERS and not _confirm_parked(source, assume_yes):
            print(f"ข้าม {source} (ไม่ได้ยืนยัน)")
            continue
        _banner(f"SCRAPE: {source}")
        SCRAPERS[source]().run()


def run_rescrape_aroifin(url_file: str) -> None:
    with open(url_file, encoding="utf-8") as f:
        urls = [line.split("#", 1)[0].strip() for line in f]
    _banner(f"RE-SCRAPE: aroifin ({sum(bool(u) for u in urls)} urls)")
    AroifinScraper().rescrape(urls)


def run_clean(requested: list[str]) -> None:
    targets = requested or list(CLEANERS)
    unknown = [s for s in targets if s not in CLEANERS]
    if unknown:
        sys.exit(f"ไม่รู้จัก source: {', '.join(unknown)} (มี: {', '.join(CLEANERS)})")
    for source in targets:
        _banner(f"CLEAN: {source}")
        try:
            CLEANERS[source]()
        except FileNotFoundError as error:
            print(f"ข้าม {source}: ไม่พบไฟล์ raw ({error})")
        except Exception as error:  # report and keep going to the next source
            print(f"CLEAN {source} ล้มเหลว: {type(error).__name__}: {error}")


def run_export() -> None:
    _banner("EXPORT: build_database")
    build_database.main()


def run_profile(sources: list[str]) -> int:
    from scraper.processing.profiling import profile_clean

    _banner("PROFILE: clean CSV data-quality gate")
    return profile_clean.main(["--source", *sources] if sources else None)


def run_match() -> None:
    """Phase 2 offline matching: canonical ingredient_master -> products -> resolution.
    Nutrition matching (2.3) is parked until Phase 8.1 — not part of this chain."""
    from scraper.processing.match import (
        build_ingredient_master,
        build_resolution,
        match_products,
    )

    _banner("MATCH: build ingredient_master")
    build_ingredient_master.main()
    _banner("MATCH: ingredient -> product (full)")
    match_products.main(["--full"])
    _banner("MATCH: resolution + review file")
    build_resolution.main()


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="python -m scraper.main",
        description="Orchestrate the scraper pipeline (scrape / clean / export).",
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument(
        "--scrape",
        nargs="+",
        metavar="SOURCE",
        help=(
            f"รัน scraper: {', '.join(SCRAPER_SOURCES)}, หรือ 'all' "
            f"(ยกเว้น {', '.join(sorted(PARKED_SCRAPERS))})"
        ),
    )
    parser.add_argument(
        "--rescrape-aroifin",
        metavar="URL_FILE",
        help="ดึงสูตร aroifin ใหม่เฉพาะ URL ในไฟล์ (บรรทัดละ 1) แล้วแทนแถวเดิมใน aroifin_raw.xlsx — backup ก่อน",
    )
    parser.add_argument(
        "--clean",
        nargs="*",
        metavar="SOURCE",
        help="รัน clean step (ไม่ระบุ source = ทุกแหล่ง)",
    )
    parser.add_argument(
        "--export",
        action="store_true",
        help="rebuild database/excel/food_database.xlsx จาก clean CSV",
    )
    parser.add_argument(
        "--all",
        action="store_true",
        help="= --clean (ทุกแหล่ง) + --export (ไม่รวม --scrape)",
    )
    parser.add_argument(
        "--profile",
        nargs="*",
        metavar="SOURCE",
        help="รัน data-quality profiler บน clean CSV (ไม่ระบุ source = ทุกแหล่ง)",
    )
    parser.add_argument(
        "--match",
        action="store_true",
        help="Phase 2 offline matching: ingredient_master → product → resolution (ไม่รวม nutrition/2.3)",
    )
    parser.add_argument(
        "--yes",
        action="store_true",
        help="ข้ามการยืนยัน scraper ที่ parked",
    )
    return parser


def main(argv: list[str] | None = None) -> None:
    parser = build_parser()
    args = parser.parse_args(argv)

    if args.all and (args.clean is not None or args.export):
        parser.error("--all ใช้แทน --clean/--export อยู่แล้ว อย่าใส่ซ้ำ")

    did_something = False

    if args.scrape:
        run_scrape(args.scrape, args.yes)
        did_something = True

    if args.rescrape_aroifin:
        run_rescrape_aroifin(args.rescrape_aroifin)
        did_something = True

    if args.all:
        run_clean([])
        run_export()
        did_something = True
    else:
        if args.clean is not None:
            run_clean(args.clean)
            did_something = True
        if args.export:
            run_export()
            did_something = True

    if args.profile is not None:
        run_profile(args.profile)
        did_something = True

    if args.match:
        run_match()
        did_something = True

    if not did_something:
        parser.print_help()


if __name__ == "__main__":
    main()
