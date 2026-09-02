"""Phase 2.4 — resolve every canonical ingredient to one of three outcomes and
collect the rows a human still needs to look at.

For each ingredient in `ingredient_master.csv`:
  * exact             -> it has at least one row in `ingredient_product_map.csv`
  * category_fallback -> no exact product, but we can bucket it -> a category slug
                         (the real /category/<slug> URL is built later, in Phase 7)
  * none              -> no exact product and no usable bucket (น้ำเย็น, เหล้าจีน,
                         homemade stock, equipment) — do not invent a link

`match_type` is kept explicit so Phase 6 (LLM) never presents a bucket guess as a
real product match.

Outputs to scraper/data/match/:
  ingredient_resolution.csv      one row per canonical ingredient
  ingredient_product_review.csv  low-confidence (0.70-0.88) + gated-out rows for
                                 manual review

Run from the project root:
    python -m scraper.processing.match.build_resolution
"""

from __future__ import annotations

import pandas as pd

from scraper.config import MATCH_DIR
from scraper.processing.match.match_products import (
    _tokens,
    head_noun,
    ingredient_bucket,
)

MASTER_CSV = MATCH_DIR / "ingredient_master.csv"
MAP_CSV = MATCH_DIR / "ingredient_product_map.csv"
GATED_CSV = MATCH_DIR / "ingredient_product_gated.csv"
CANDIDATES_CSV = MATCH_DIR / "ingredient_product_candidates.csv"

OUT_RESOLUTION = MATCH_DIR / "ingredient_resolution.csv"
OUT_REVIEW = MATCH_DIR / "ingredient_product_review.csv"

# 6 coarse category slugs, one per ingredient bucket (Phase 2.2). Kept bucket-level
# on purpose: product.category -> bucket -> slug stays 1:1 derivable for the
# backend category API and the frontend browse page. Split later if too broad.
BUCKET_SLUG = {
    "MEAT": "meat-seafood",
    "PRODUCE": "vegetables-fruits",
    "DAIRY_EGG": "dairy-eggs",
    "DRY_STAPLE": "rice-flour-noodles",
    "SEASONING": "seasonings-sauces",
    "OIL": "cooking-oil",
}

RESOLUTION_COLUMNS = [
    "ingredient_master_id", "name", "norm_key", "quality", "occurrence_count",
    "bucket", "match_type", "fallback_category_slug",
    "exact_product_count", "best_exact_confidence", "best_exact_tier",
    "best_candidate_confidence",   # strongest lexical hit even if it lost the 1:1 or was gated
    "had_gated_candidate", "gated_candidate_product", "gated_candidate_confidence",
]

REVIEW_COLUMNS = [
    "review_reason", "ingredient_master_id", "ingredient_name", "match_confidence",
    "tier", "source", "category", "product_name", "product_key",
]


def _bucket_for(name: str, norm_key: str) -> str:
    return ingredient_bucket(name, head_noun(_tokens(norm_key)))


def build() -> tuple[pd.DataFrame, pd.DataFrame]:
    master = pd.read_csv(MASTER_CSV, encoding="utf-8-sig", dtype=str).fillna("")
    master["occurrence_count"] = pd.to_numeric(master["occurrence_count"], errors="coerce").fillna(0).astype(int)

    exact = pd.read_csv(MAP_CSV, encoding="utf-8-sig", dtype=str).fillna("")
    exact["match_confidence"] = pd.to_numeric(exact["match_confidence"], errors="coerce")
    gated = (
        pd.read_csv(GATED_CSV, encoding="utf-8-sig", dtype=str).fillna("")
        if GATED_CSV.exists() else pd.DataFrame(columns=["ingredient_master_id"])
    )
    if "match_confidence" in gated:
        gated["match_confidence"] = pd.to_numeric(gated["match_confidence"], errors="coerce")

    cand_best = pd.Series(dtype="float64")
    if CANDIDATES_CSV.exists():
        cand = pd.read_csv(CANDIDATES_CSV, encoding="utf-8-sig", dtype=str).fillna("")
        cand["match_confidence"] = pd.to_numeric(cand["match_confidence"], errors="coerce")
        cand_best = cand.groupby("ingredient_master_id")["match_confidence"].max()

    # per-ingredient rollup of the exact matches
    exact_g = exact.groupby("ingredient_master_id")
    exact_count = exact_g.size()
    exact_best = exact_g["match_confidence"].max()
    exact_best_row = exact.sort_values("match_confidence", ascending=False).drop_duplicates("ingredient_master_id")
    exact_best_tier = exact_best_row.set_index("ingredient_master_id")["tier"]
    exact_ids = set(exact["ingredient_master_id"])

    gated_ids = set(gated["ingredient_master_id"])
    gated_best = (
        gated.sort_values("match_confidence", ascending=False)
        .drop_duplicates("ingredient_master_id")
        .set_index("ingredient_master_id")
        if len(gated) else pd.DataFrame()
    )

    rows: list[dict[str, object]] = []
    for r in master.itertuples():
        mid = r.ingredient_master_id
        bucket = "" if r.quality == "review" else _bucket_for(r.name, r.norm_key)

        if mid in exact_ids:
            match_type, slug = "exact", ""
        elif bucket in BUCKET_SLUG:
            match_type, slug = "category_fallback", BUCKET_SLUG[bucket]
        else:
            match_type, slug = "none", ""

        had_gated = mid in gated_ids
        rows.append({
            "ingredient_master_id": mid,
            "name": r.name,
            "norm_key": r.norm_key,
            "quality": r.quality,
            "occurrence_count": r.occurrence_count,
            "bucket": bucket,
            "match_type": match_type,
            "fallback_category_slug": slug,
            "exact_product_count": int(exact_count.get(mid, 0)),
            "best_exact_confidence": round(float(exact_best[mid]), 3) if mid in exact_ids else "",
            "best_exact_tier": exact_best_tier.get(mid, ""),
            "best_candidate_confidence": (
                round(float(cand_best[mid]), 3) if mid in cand_best.index else ""
            ),
            "had_gated_candidate": had_gated,
            "gated_candidate_product": gated_best.loc[mid, "product_name"] if had_gated and len(gated_best) else "",
            "gated_candidate_confidence": (
                round(float(gated_best.loc[mid, "match_confidence"]), 3) if had_gated and len(gated_best) else ""
            ),
        })

    resolution = pd.DataFrame(rows, columns=RESOLUTION_COLUMNS).sort_values(
        ["match_type", "occurrence_count"], ascending=[True, False]
    ).reset_index(drop=True)

    # review file: low-confidence exact matches + everything the gates rejected
    low = exact[exact["tier"] == "review"].copy()
    low["review_reason"] = "low_confidence"
    gated_rev = gated.copy()
    if len(gated_rev):
        gated_rev["review_reason"] = "gated_out"
    review = pd.concat([low, gated_rev], ignore_index=True)
    for col in REVIEW_COLUMNS:
        if col not in review:
            review[col] = ""
    review = review[REVIEW_COLUMNS].sort_values(
        ["review_reason", "match_confidence"], ascending=[True, False]
    ).reset_index(drop=True)
    return resolution, review


def _report(resolution: pd.DataFrame, review: pd.DataFrame) -> None:
    total = len(resolution)
    print(f"canonical ingredients : {total}")
    for kind, group in resolution.groupby("match_type"):
        print(f"  {kind:18} : {len(group):4d}  ({len(group) / total * 100:.0f}%)")
    print("\ncategory_fallback by slug:")
    fb = resolution[resolution["match_type"] == "category_fallback"]
    for slug, group in fb.groupby("fallback_category_slug"):
        near = int(group["had_gated_candidate"].astype(str).isin(["True", "true"]).sum())
        print(f"  {slug:20} : {len(group):4d}  ({near} had a gate-rejected candidate)")
    print(f"\nreview file rows : {len(review)}  "
          f"(low_confidence {int((review['review_reason'] == 'low_confidence').sum())}, "
          f"gated_out {int((review['review_reason'] == 'gated_out').sum())})")
    print(f"\nwrote {OUT_RESOLUTION}")
    print(f"wrote {OUT_REVIEW}")


def main() -> None:
    resolution, review = build()
    MATCH_DIR.mkdir(parents=True, exist_ok=True)
    resolution.to_csv(OUT_RESOLUTION, index=False, encoding="utf-8-sig")
    review.to_csv(OUT_REVIEW, index=False, encoding="utf-8-sig")
    _report(resolution, review)


if __name__ == "__main__":
    main()
