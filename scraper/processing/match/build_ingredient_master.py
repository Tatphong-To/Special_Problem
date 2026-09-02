"""Phase 2.1 — build a canonical `ingredient_master` from the Aroifin recipe data.

Aroifin's cleaned `ingredients.csv` has 2 483 distinct strings, but a large share are
the *same* ingredient written with an embedded quantity / unit / prep-note
("น้ำตาลทราย", "น้ำตาลทราย 1+", "น้ำตาล 3.5 ขีด", ...). This script:

  1. normalises each raw name (strip quantities / units / "(...)" / "สำหรับ..." / list tails)
  2. groups the raw names by their normalised key
  3. emits one canonical row per group -> `ingredient_master.csv`
  4. emits a raw -> canonical map for every original id  -> `ingredient_alias.csv`
     (the DB loader rewrites `recipe_ingredient.ingredient_id` through this map)

It only *reads* `data/clean/recipe/aroifin/`; nothing here touches the DB or the raw
workbooks. Deterministic: same input -> byte-identical output.

Run from the project root:
    python -m scraper.processing.match.build_ingredient_master
"""

from __future__ import annotations

import re

import pandas as pd

from scraper.config import AROIFIN_CLEAN_DIR, MATCH_DIR
from scraper.processing.clean.aroifin_clean import stable_id, text


ING_CSV = AROIFIN_CLEAN_DIR / "ingredients.csv"
RECIPE_ING_CSV = AROIFIN_CLEAN_DIR / "recipe_ingredients.csv"

MASTER_CSV = MATCH_DIR / "ingredient_master.csv"
ALIAS_CSV = MATCH_DIR / "ingredient_alias.csv"

MASTER_COLUMNS = [
    "ingredient_master_id",  # stable id (hash of norm_key) — FK target after loading
    "name",                  # canonical display name (<=150 chars -> ingredient_master.name)
    "norm_key",              # normalised matching key (feeds Phase 2.2 / 2.3)
    "category",              # left blank here; filled by a later task / manual review
    "occurrence_count",      # rows in recipe_ingredients that resolve here
    "recipe_count",          # distinct recipes that use it
    "variant_count",         # how many raw strings collapsed into this row
    "quality",               # ok | review  (review = long / list-like / equipment)
    "raw_variants",          # sample of the original strings ( | separated, capped)
]

ALIAS_COLUMNS = [
    "raw_ingredient_id",     # the ing_* id from ingredients.csv
    "raw_ingredient_name",
    "ingredient_master_id",
    "name",
    "norm_key",
]

# --- normalisation vocabulary -------------------------------------------------

_FRACTIONS = "½¼¾⅓⅔⅕⅖⅗⅘⅙⅚⅛⅜⅝⅞"

# measurement / classifier words. Peeled ONLY when they are the trailing token(s)
# so "หัว กะทิ" (space from bad scraping) still normalises to "หัวกะทิ", not "กะทิ".
_TRAIL_DROP = {
    "กิโลกรัม", "กิโล", "กรัม", "กก", "ขีด", "มิลลิลิตร", "มิลลิกรัม", "มิลลิตร", "มล", "ลิตร",
    "ซีซี", "ช้อนโต๊ะ", "ช้อนโต้ะ", "ช้อนชา", "ช้อนคาว", "ช้อน", "ถ้วยตวง", "ถ้วย", "แก้ว",
    "ทัพพี", "ฟอง", "ลูก", "ผล", "ใบ", "หัว", "แง่ง", "กลีบ", "เม็ด", "ต้น", "ราก", "มัด",
    "กำ", "กอง", "ห่อ", "กล่อง", "กระป๋อง", "ถุง", "ขวด", "แผ่น", "ชิ้น", "ท่อน", "อัน",
    "คู่", "ปีก", "น่อง", "ตัว", "ดอก", "ฝัก", "หวี", "แว่น", "กระบอก", "นิ้ว", "ฟุต",
    "เปอร์เซ็นต์", "ปอนด์", "ออนซ์", "กระบวย", "จับ", "ชาม", "ก้อน", "ซอง",
    # not units, but pure measure/prep noise that only ever trails a name
    "ตวง", "พอประมาณ", "เล็กน้อย", "พอดี", "นิดหน่อย", "ตามชอบ", "ตามต้องการ",
}

# a marker + everything after it is prep instruction / an open list, not the ingredient
_HEAD_SPLIT_RE = re.compile(r"\s+(?:เช่น|ได้แก่|อาทิ|ตัวอย่างเช่น|หรือ|และ)|\s*ฯลฯ")
_TAIL_MARKERS = (" ตามชอบ", " ตามต้องการ", " ตามใจชอบ", " ตามสะดวก")

_EQUIPMENT_HINTS = (
    "พิมพ์", "ไม้นวด", "เตา", "กระดาษรอง", "ตะแกรง", "ตะเกียบ", "ไม้กลัด", "ไม้จิ้ม",
    "กระทะ", "หม้อ", "ครก", "เขียง", "ผ้าขาวบาง", "ถ้วยฟอยล์", "จาน ชาม", "ถุงพลาสติก",
)
_REVIEW_RE = re.compile(r"[,/]|ฯลฯ|เช่น| และ | หรือ ")


def normalize_ingredient(raw: str) -> str:
    """Best-effort reduction of a recipe ingredient string to its bare name."""
    s = text(raw)
    if not s:
        return ""

    # 0. drop zero-width / nbsp / BOM chars that survive whitespace normalisation
    s = re.sub("[​‌‍﻿\xa0]", " ", s)
    s = re.sub(r"\s+", " ", s).strip()

    # 1. drop "(...)" notes, then any dangling "(...." with no close
    prev = None
    while prev != s:
        prev = s
        s = re.sub(r"\([^()]*\)", " ", s)
    s = re.sub(r"\(.*$", " ", s)

    # 2. cut an open list / alternative ("... เช่น a b c", "... หรือ x") to its head
    s = _HEAD_SPLIT_RE.split(s, maxsplit=1)[0]

    # 3. drop a trailing purpose clause ("... สำหรับหมักหมู") / "ตามชอบ" tails
    s = re.split(r"\s*สำหรับ", s, maxsplit=1)[0]
    for marker in _TAIL_MARKERS:
        idx = s.find(marker)
        if idx != -1:
            s = s[:idx]

    # 4. strip quantities: fraction glyphs, then digit runs (incl. 1/2, 3-4, 3.5)
    s = re.sub(f"[{_FRACTIONS}]", " ", s)
    s = re.sub(r"\d[\d.,/]*", " ", s)

    # 5. tidy leftover symbols / stray punctuation
    s = re.sub(r"[+\-–—×xX*/.,๐-๙:;·•]", " ", s)
    s = re.sub(r"\s+", " ", s).strip(" ๆ").strip()

    # 6. peel trailing measurement / classifier tokens ("กุ้งสด ขีด" -> "กุ้งสด")
    tokens = s.split(" ")
    while len(tokens) > 1 and tokens[-1] in _TRAIL_DROP:
        tokens.pop()
    return " ".join(tokens).strip()


def _fallback_key(raw: str) -> str:
    """Used only when full normalisation empties the string (rare)."""
    s = re.sub(r"\([^)]*\)", " ", text(raw))
    s = re.sub(r"\d[\d.,/]*", " ", s)
    s = re.sub(r"\s+", " ", s).strip()
    return s or text(raw)


def canonical_forms(raw: str) -> tuple[str, str]:
    """Return (display_norm, group_key). group_key ignores internal spaces so
    'พริก ไทย' and 'พริกไทย' land together (Thai has no intra-word spaces)."""
    norm = normalize_ingredient(raw) or _fallback_key(raw)
    return norm, norm.replace(" ", "")


def _needs_review(name: str) -> bool:
    if not name or len(name) > 25:
        return True
    if any(hint in name for hint in _EQUIPMENT_HINTS):
        return True
    return bool(_REVIEW_RE.search(name))


def _sample_variants(names: list[str], cap: int = 8) -> str:
    uniq = sorted(dict.fromkeys(n for n in names if n))
    head = " | ".join(uniq[:cap])
    if len(uniq) > cap:
        head += f" | …(+{len(uniq) - cap})"
    return head


def build(ingredients: pd.DataFrame, recipe_ingredients: pd.DataFrame) -> tuple[pd.DataFrame, pd.DataFrame]:
    alias = ingredients.rename(
        columns={"ingredient_id": "raw_ingredient_id", "ingredient_name": "raw_ingredient_name"}
    )[["raw_ingredient_id", "raw_ingredient_name"]].copy()

    forms = alias["raw_ingredient_name"].map(canonical_forms)
    alias["norm_key"] = [f[0] for f in forms]
    alias["_group_key"] = [f[1] for f in forms]
    alias["ingredient_master_id"] = alias["_group_key"].map(lambda k: stable_id("im", k))

    # usage counts, resolved through the alias map so variant merges are not double-counted
    usage = recipe_ingredients.merge(
        alias[["raw_ingredient_id", "ingredient_master_id"]],
        left_on="ingredient_id",
        right_on="raw_ingredient_id",
        how="left",
    )
    occ = usage.groupby("ingredient_master_id").size()
    rcp = usage.groupby("ingredient_master_id")["recipe_id"].nunique()

    master_rows: list[dict[str, object]] = []
    for master_id, group in alias.groupby("ingredient_master_id", sort=False):
        # pick the display name: the variant whose normalised form is shortest,
        # tie-broken lexicographically -> stable and quantity-free
        best_norm = min(sorted(group["norm_key"].unique()), key=lambda s: (len(s), s))
        name = best_norm[:150]
        master_rows.append(
            {
                "ingredient_master_id": master_id,
                "name": name,
                "norm_key": best_norm,
                "category": "",
                "occurrence_count": int(occ.get(master_id, 0)),
                "recipe_count": int(rcp.get(master_id, 0)),
                "variant_count": int(group["raw_ingredient_id"].nunique()),
                "quality": "review" if _needs_review(name) else "ok",
                "raw_variants": _sample_variants(group["raw_ingredient_name"].tolist()),
            }
        )

    master = (
        pd.DataFrame(master_rows, columns=MASTER_COLUMNS)
        .sort_values(["occurrence_count", "name"], ascending=[False, True])
        .reset_index(drop=True)
    )

    # give alias the canonical display name too, then drop the helper column
    name_by_id = master.set_index("ingredient_master_id")["name"]
    alias["name"] = alias["ingredient_master_id"].map(name_by_id)
    alias = alias[ALIAS_COLUMNS].sort_values("raw_ingredient_id").reset_index(drop=True)
    return master, alias


def save(master: pd.DataFrame, alias: pd.DataFrame) -> None:
    MATCH_DIR.mkdir(parents=True, exist_ok=True)
    master.to_csv(MASTER_CSV, index=False, encoding="utf-8-sig")
    alias.to_csv(ALIAS_CSV, index=False, encoding="utf-8-sig")


def _report(master: pd.DataFrame, alias: pd.DataFrame) -> None:
    ok = int((master["quality"] == "ok").sum())
    review = int((master["quality"] == "review").sum())
    singletons = int((master["occurrence_count"] <= 1).sum())
    print(f"raw ingredient strings : {len(alias)}")
    print(f"canonical masters      : {len(master)}  (collapse {len(alias) - len(master)})")
    print(f"  quality ok           : {ok}")
    print(f"  quality review       : {review}")
    print(f"  used once or never    : {singletons}")
    print(f"\nwrote {MASTER_CSV}")
    print(f"wrote {ALIAS_CSV}")
    print("\ntop 20 canonical ingredients by occurrence:")
    for row in master.head(20).itertuples():
        print(f"  {row.occurrence_count:4d}  {row.name}")


def main() -> None:
    ingredients = pd.read_csv(ING_CSV, encoding="utf-8-sig", dtype=str).fillna("")
    recipe_ingredients = pd.read_csv(RECIPE_ING_CSV, encoding="utf-8-sig", dtype=str).fillna("")
    master, alias = build(ingredients, recipe_ingredients)
    save(master, alias)
    _report(master, alias)


if __name__ == "__main__":
    main()
