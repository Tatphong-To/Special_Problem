"""Phase 2.2 — match canonical ingredients to Lotus / Big C products.

Lexical fuzzy score alone (token_set_ratio) can't tell "product IS ingredient X"
from "product mentions ingredient X" — a short ingredient name is a substring of
countless long product titles (ไข่ไก่ -> "โอเด้งไข่ไก่พร้อมทาน"). So a candidate
must pass two hard gates before its fuzzy score counts:

  * head-noun anchor : the ingredient's head noun must line up with the product's
    leading core token (after peeling data-derived brand-ish tokens + pack size)
  * category gate     : the ingredient's coarse food bucket must be compatible
    with the product's category bucket (fresh produce never matches canned soup)

token_set_ratio then ranks the survivors; tiers per decision D4:
    auto >= 0.88 | review 0.70-0.88 | drop below

Run from the project root:
    python -m scraper.processing.match.match_products                # sample report
    python -m scraper.processing.match.match_products --sample 120
    python -m scraper.processing.match.match_products --full         # write mapping CSVs
"""

from __future__ import annotations

import argparse
import collections
import re

import pandas as pd
from pythainlp.tokenize import word_tokenize
from rapidfuzz import fuzz, process

from scraper.config import BIGC_CLEAN_DIR, LOTUS_CLEAN_DIR, MATCH_DIR

MASTER_CSV = MATCH_DIR / "ingredient_master.csv"
OUT_MAP = MATCH_DIR / "ingredient_product_map.csv"
OUT_CANDIDATES = MATCH_DIR / "ingredient_product_candidates.csv"
OUT_SAMPLE = MATCH_DIR / "ingredient_product_sample.csv"

AUTO_MIN = 0.88
REVIEW_MIN = 0.70
RANK_POOL = 60          # token_set_ratio candidates pulled before gating
TOP_N = 3               # survivors kept per ingredient

MAP_COLUMNS = [
    "product_key", "product_name", "category", "source",
    "ingredient_master_id", "ingredient_name",
    "match_confidence", "tier", "token_sort", "wratio",
]

# --- tokenisation / normalisation -------------------------------------------------

_tok_cache: dict[str, list[str]] = {}

# longest-first, plus a negative lookahead so bare "ก" only matches when it is NOT
# the first char of a longer Thai word ("ก" in "กรัม" must not match as a unit)
_PACK_UNIT = r"(?:กิโลกรัม|กิโลกรัม|กิโล|กรัม|มิลลิลิตร|มิลลิกรัม|กก|มก|มล|ลิตร|ซีซี|cc|ปอนด์|ออนซ์|ก)(?![ก-๙])"
_SIZE_RE = [
    re.compile(r"\(.*?\)"),
    re.compile(rf"\d+(?:[.,]\d+)?\s*{_PACK_UNIT}\.?", re.IGNORECASE),
    re.compile(rf"(?<![ก-๙]){_PACK_UNIT}\.?"),           # stray unit word, no digits
    re.compile(r"x\s*\d+", re.IGNORECASE),
    re.compile(r"[%\d]+"),
]
_UNIT_TOKENS = {
    *"ก กก กรัม รัม มล ลิตร ล ซีซี cc กิโลกรัม กิโล มก กก. ก. มิลลิลิตร".split(),
    *"ฟอง ชิ้น แพ็ค แพ็ก แพค ห่อ ซอง ถุง กล่อง ขวด กระป๋อง แผ่น ลูก คู่ โหล กระปุก ถ้วย หลอด".split(),
}
_STOP_TOKENS = {
    "ตรา", "สูตร", "ชนิด", "แบบ", "ขนาด", "บรรจุ", "คละ", "ละ", "กก.ละ", "ตัวละ", "กก.ละ",
    "พร้อมทาน", "แท้", "ใหม่", "พิเศษ", "โปรโมชั่น", "คุ้มค่า", "สุดคุ้ม", "เพท", "x",
}


def _norm(text: str) -> str:
    s = str(text).casefold()
    for pattern in _SIZE_RE:
        s = pattern.sub(" ", s)
    return re.sub(r"\s+", " ", s).strip()


def _tokens(text: str) -> list[str]:
    cached = _tok_cache.get(text)
    if cached is None:
        cached = [t for t in word_tokenize(_norm(text), engine="newmm", keep_whitespace=False) if t.strip()]
        _tok_cache[text] = cached
    return cached


def _core_tokens(tokens: list[str]) -> list[str]:
    return [t for t in tokens if t not in _UNIT_TOKENS and t not in _STOP_TOKENS]


# --- head noun -----------------------------------------------------------------

# generic classifiers: merge with the next token so the head stays specific
# ("น้ำ"+"มะนาว", "ผง"+"กะหรี่", "ใบ"+"มะกรูด") instead of collapsing to "น้ำ"/"ผง"
_HEAD_MERGE = {
    "น้ำ", "ผง", "ใบ", "ราก", "ลูก", "เม็ด", "หัว", "ต้น", "ดอก", "เนื้อ",
    "หน่อ", "ยอด", "เปลือก", "น้ำมัน", "หาง", "เครื่อง",
}

# size / prep / variety words: OK for a product to carry these beyond the
# ingredient name without it counting as "a different dish"
_DESCRIPTORS = set(
    "ป่น สด ผง แห้ง บด สับ ซอย หั่น ฝอย เต๋า ท่อน แว่น แผ่น เม็ด ก้อน กลีบ แกะ ลอก "
    "อบ คั่ว ต้ม นึ่ง ทอด ย่าง สุก ดิบ แช่แข็ง แช่เย็น รวม ผสม เข้มข้น ล้วน "
    "ญี่ปุ่น เกาหลี จีน ไทย ยุโรป ออร์แกนิก ธรรมชาติ บริสุทธิ์ แท้ พรีเมียม พิเศษ "
    "แดง เขียว ขาว ดำ เหลือง ม่วง ส้ม ใหญ่ เล็ก มินิ จุก มัด กำ ปลอด อนามัย "
    "ตัดแต่ง เลาะ ไร้ ไม่มี เสริม ไอโอดีน ชนิด สูตร รส กลิ่น เลมอน เหลว".split()
)


def head_noun(tokens: list[str]) -> str:
    core = _core_tokens(tokens)
    if not core:
        return ""
    if len(core) >= 2 and core[0] in _HEAD_MERGE:
        return core[0] + core[1]
    return core[0]


# --- category buckets --------------------------------------------------------------

_PRODUCT_BUCKET = {
    "เนื้อสัตว์": "MEAT", "ไส้กรอก ลูกชิ้น แฮม": "MEAT", "ปลาและอาหารทะเล": "MEAT",
    "ผัก": "PRODUCE", "ผลไม้": "PRODUCE", "ผักและผลไม้": "PRODUCE",
    "ไข่": "DAIRY_EGG", "ไข่ ชีส เนยและโยเกิร์ต": "DAIRY_EGG",
    "นมสด": "DAIRY_EGG", "ผลิตภัณฑ์จากนม": "DAIRY_EGG",
    "ข้าว": "DRY_STAPLE", "ข้าว ธัญพืช สมุนไพรแห้ง": "DRY_STAPLE", "ของแห้ง": "DRY_STAPLE",
    "แป้ง วุ้นเส้น พาสต้า ก๋วยเตี๋ยว": "DRY_STAPLE",
    "ก๋วยเตี๋ยว พาสต้า สปาเก็ตตี้": "DRY_STAPLE",
    "ส่วนผสมเบเกอรี่ สารให้ความหวาน": "DRY_STAPLE", "ส่วนผสมเบเกอรี่และของหวาน": "DRY_STAPLE",
    "เครื่องปรุงรส": "SEASONING", "เครื่องปรุงรสและเครื่องเทศ": "SEASONING",
    "ซอสปรุงรสและทำอาหาร": "SEASONING", "มายองเนสและมัสตาร์ด": "SEASONING",
    "ซีเรียล สเปรด น้ำสลัด": "SEASONING",
    "น้ำมันพืช": "OIL",
    "อาหารกระป๋อง": "CANNED",
    "อาหารแปรรูป": "PROCESSED",
}

# checked in order — put the specific / compound buckets before the broad ones
# ("น้ำปลา" is SEASONING, not MEAT because of the substring "ปลา")
_ING_BUCKET_RULES = [
    ("OIL", "น้ำมันพืช น้ำมันรำข้าว น้ำมันมะพร้าว น้ำมันงา น้ำมันหมู น้ำมันปาล์ม น้ำมันถั่วเหลือง "
            "น้ำมันดอกทานตะวัน น้ำมันมะกอก น้ำมันคาโนลา"),
    ("SEASONING", "ซอส ซีอิ๊ว น้ำปลา น้ำมันหอย หอยนางรม เกลือ น้ำตาล พริกไทย น้ำพริก ผงปรุง ผงชูรส "
                  "กะปิ เต้าเจี้ยว น้ำส้มสายชู น้ำจิ้ม พริกแกง กะทิ ผงกะหรี่ ผงพะโล้ ผงกระหรี่ ซุปก้อน "
                  "มายองเนส น้ำผึ้ง น้ำเชื่อม ปลาร้า มัสตาร์ด สารกันบูด กลิ่นวานิลลา ผงฟู ยีสต์ "
                  "เจลาติน ผงวุ้น น้ำมะขาม น้ำมะนาว น้ำมะกรูด น้ำจิ้มไก่ ครีมออฟทาร์ทาร์ "
                  "เบกกิ้งโซดา เบคกิ้งโซดา โซดา ผงกรอบ น้ำแกง เต้าหู้ยี้ ซีอิ้ว เต้าซี่"),
    ("DAIRY_EGG", "ไข่ไก่ ไข่เป็ด ไข่นกกระทา ไข่แดง ไข่ขาว ไข่ นมสด นมข้น นมผง เนยสด เนยจืด เนยเค็ม "
                  "เนย ชีส โยเกิร์ต วิปครีม วิปปิ้ง ครีม นม"),
    ("DRY_STAPLE", "แป้ง เส้น วุ้นเส้น บะหมี่ พาสต้า สปาเกตตี มักกะโรนี ขนมปัง เกล็ดขนมปัง งา "
                   "ถั่วลิสง ถั่วเขียว ถั่วแดง ถั่วดำ ลูกเดือย ข้าวโอ๊ต คอร์นเฟลก ข้าวสาร ข้าวเหนียว "
                   "ข้าวหอมมะลิ ปลายข้าว มะพร้าวขูด ข้าว สาคู เผือก แห้ว เกาลัด แปะก๊วย"),
    ("MEAT", "หมู ไก่ เป็ด เนื้อวัว เนื้อ กุ้ง ปลา ปู หมึก ทะเล ตับ เครื่องใน สันคอ สามชั้น อกไก่ "
             "สะโพก น่อง ปีก เบคอน แฮม ไส้กรอก ลูกชิ้น หมูยอ กุนเชียง แหนม กระดูก โบโลน่า เลือด "
             "หอยลาย หอยแมลงภู่ ปลาหมึก คอหมู"),
    ("PRODUCE", "ผัก มะเขือ ฟัก แตงกวา แตงร้าน กะหล่ำ คะน้า ผักชี ผักบุ้ง ตำลึง กวางตุ้ง ปวยเล้ง "
                "ต้นหอม หอมแดง หอมใหญ่ หอมหัวใหญ่ หัวหอม กระเทียม พริก ตะไคร้ ข่า ขิง กระชาย ขมิ้น "
                "มะนาว มะกรูด กะเพรา โหระพา แมงลัก สะระแหน่ แครอท มันฝรั่ง มันเทศ เผือก เห็ด ถั่วฝักยาว "
                "ถั่วงอก ถั่วพู ข้าวโพด แตงโม มะม่วง สับปะรด กล้วย มะละกอ ฟักทอง บวบ น้ำเต้า ผักกาด "
                "หน่อไม้ พริกหยวก พริกชี้ฟ้า ใบมะกรูด รากผักชี ดอกกะหล่ำ ผักคะน้า ขึ้นฉ่าย ผักชีลาว "
                "ผักแพว สายบัว ดอกแค ชะอม ยอดมะพร้าว ใบชะพลู ผักแขยง กระเจี๊ยบ มะเขือเทศ แตง "
                "ลูกตำลึง ยอดฟักทอง ดอกโสน ผักหวาน ถั่วลันเตา แคนตาลูป ฝรั่ง องุ่น สตรอเบอร์รี "
                "ลิ้นจี่ ลำไย เงาะ ทุเรียน มังคุด แก้วมังกร แอปเปิ้ล ส้ม"),
]


def ingredient_bucket(name: str, head: str) -> str:
    if head == "น้ำมัน" or name.strip() == "น้ำมัน":     # bare "น้ำมัน" = cooking oil
        return "OIL"
    # "ผง<x>" / "กลิ่น<x>" ingredients are spices / flavourings, not fresh produce
    if head.startswith(("ผง", "กลิ่น")) or name.startswith(("ผง", "กลิ่น")):
        return "SEASONING"
    hay = f"{name} {head}"
    for bucket, words in _ING_BUCKET_RULES:
        if any(w in hay for w in words.split()):
            return bucket
    return ""


# unordered bucket pairs that must never match. Anything not blocked is allowed
# (so PRODUCE<->DRY_STAPLE covers dried chilli / dried mushroom / peanuts, etc.)
_FRESH = {"MEAT", "PRODUCE", "DAIRY_EGG"}
_BLOCK = {
    frozenset({"MEAT", "DRY_STAPLE"}), frozenset({"MEAT", "OIL"}),
    frozenset({"MEAT", "DAIRY_EGG"}), frozenset({"MEAT", "PRODUCE"}),
    frozenset({"DAIRY_EGG", "OIL"}), frozenset({"DAIRY_EGG", "DRY_STAPLE"}),
    frozenset({"DAIRY_EGG", "PRODUCE"}), frozenset({"DAIRY_EGG", "SEASONING"}),
    frozenset({"PRODUCE", "OIL"}), frozenset({"PRODUCE", "SEASONING"}),
}


def _category_ok(ing_bucket: str, prod_bucket: str) -> bool:
    if not ing_bucket or not prod_bucket:
        return True
    if prod_bucket in {"CANNED", "PROCESSED"}:
        return ing_bucket not in _FRESH
    if frozenset({ing_bucket, prod_bucket}) in _BLOCK:
        return False
    return True


# --- brand-ish token detection (data-derived) ------------------------------------

def brandish_tokens(products: pd.DataFrame) -> set[str]:
    """Tokens that are almost always the FIRST token of a product title -> brand."""
    first: collections.Counter[str] = collections.Counter()
    anywhere: collections.Counter[str] = collections.Counter()
    for name in products["product_name"]:
        toks = _tokens(name)
        if not toks:
            continue
        first[toks[0]] += 1
        for tok in set(toks):
            anywhere[tok] += 1
    return {t for t, n in first.items() if n >= 3 and n / anywhere[t] >= 0.6}


_KNOWN_BRANDS = {"โลตัส", "เอโร่", "บิ๊กซี", "เทสโก้", "คุ้มค่า", "ช้อยส์", "เซฟแพ็ค", "ตรามือ"}


def _peel_brand(tokens: list[str], brands: set[str], ing_tokens: set[str]) -> list[str]:
    """Drop up to 3 leading tokens that look like a brand (data-derived set, known
    retailer labels, or a lone character left by over-segmenting a brand name) and
    don't themselves appear in the ingredient name."""
    core = _core_tokens(tokens)
    peeled = 0
    while core and peeled < 3 and core[0] not in ing_tokens and (
        core[0] in brands or core[0] in _KNOWN_BRANDS or len(core[0]) == 1
    ):
        core = core[1:]
        peeled += 1
    return core


# a product whose core STARTS with one of these is a derived product ("น้ำจิ้มเนื้อวัว",
# "ผงหมูแดง", "ซุปฟักทอง") — not the ingredient — unless the ingredient carries the word too
_PREFIX_BLOCK = {
    "น้ำจิ้ม", "ซอส", "ผง", "ซุป", "แกง", "ยำ", "ผัด", "ต้ม", "ทอด", "พริกแกง",
    "น้ำพริก", "ข้าวเกรียบ", "น้ำสลัด", "ไส้", "ชุด", "ขนม", "คุกกี้", "เค้ก", "พาย",
    "น้ำมัน",
}

# ingredient "head" words that are equipment, not food (2.1 quality gate misses a few)
_EQUIP_HEADS = {"ไม้", "เตา", "พิมพ์", "กระดาษ", "ตะแกรง", "ถ้วยฟอยล์", "แม่พิมพ์"}

SHORT_NAME_LEN = 4          # norm_key this short must match a product's core (near-)exactly


def _content_gate(ing_tokens: list[str], prod_core: list[str]) -> tuple[bool, str]:
    """A candidate is the ingredient (branded / packaged) only if, after brand +
    size stripping, at most one product token is unexplained 'content'. Two or more
    extra content words => it's a different dish (ซุปฟักทอง, กระเทียมโทนน้ำผึ้ง)."""
    ing_set = set(ing_tokens)
    matched = [t for t in prod_core if t in ing_set or any(fuzz.ratio(t, i) >= 82 for i in ing_set)]
    if not matched:
        return False, "no-overlap"
    extra = [
        t for t in prod_core
        if t not in matched and t not in _DESCRIPTORS
        and len(t) >= 3 and not t.isascii()          # drop 1-2 char brand fragments / latin
    ]
    if len(extra) > 1:
        return False, f"extra={'+'.join(extra)}"
    return True, ""


# --- matching -----------------------------------------------------------------

def _tier(confidence: float) -> str:
    if confidence >= AUTO_MIN:
        return "auto"
    if confidence >= REVIEW_MIN:
        return "review"
    return "drop"


def load_products() -> pd.DataFrame:
    frames = []
    for clean_dir in (LOTUS_CLEAN_DIR, BIGC_CLEAN_DIR):
        path = clean_dir / "products.csv"
        if path.exists():
            frames.append(pd.read_csv(path, encoding="utf-8-sig", dtype=str).fillna(""))
    if not frames:
        raise FileNotFoundError("no products.csv under Lotus / Big C clean dirs — run --clean first")
    prod = pd.concat(frames, ignore_index=True)
    prod["ktok"] = prod["product_name"].map(_tokens)
    prod["ktokstr"] = prod["ktok"].map(" ".join)
    prod["kbucket"] = prod["category"].map(lambda c: _PRODUCT_BUCKET.get(c, ""))
    return prod


def load_ingredients() -> pd.DataFrame:
    master = pd.read_csv(MASTER_CSV, encoding="utf-8-sig", dtype=str).fillna("")
    master = master[master["quality"] == "ok"].copy()
    master["ktok"] = master["norm_key"].map(_tokens)
    master["ktokstr"] = master["ktok"].map(" ".join)
    master["khead"] = master["ktok"].map(head_noun)
    master["kbucket"] = [ingredient_bucket(n, h) for n, h in zip(master["name"], master["khead"])]
    return master.reset_index(drop=True)


def rank_candidates(
    ingredients: pd.DataFrame,
    products: pd.DataFrame,
    brands: set[str],
    *,
    gates: bool = True,
) -> pd.DataFrame:
    prod_tokstr = products["ktokstr"].tolist()
    prod_tok = products["ktok"].tolist()
    prod_bucket = products["kbucket"].tolist()
    rows: list[dict[str, object]] = []

    for ing in ingredients.itertuples():
        ing_tokens = ing.ktok
        ing_set = set(ing_tokens)
        if gates and ing.khead in _EQUIP_HEADS:
            continue
        pool = process.extract(
            ing.ktokstr, prod_tokstr,
            scorer=fuzz.token_set_ratio, limit=RANK_POOL,
            score_cutoff=REVIEW_MIN * 100,
        )
        # within the same score, a SHORTER product title is likelier to *be* the
        # ingredient (fewer dish words) — surface those before gating drops the pool
        pool.sort(key=lambda hit: (-hit[1], len(prod_tok[hit[2]])))
        kept = 0
        for _, score, idx in pool:
            if kept >= TOP_N:
                break
            prod = products.iloc[idx]
            if gates:
                if not _category_ok(ing.kbucket, prod_bucket[idx]):
                    continue
                core = _peel_brand(prod_tok[idx], brands, ing_set)
                if not core:
                    continue
                # guard 3: derived-product prefix the ingredient itself doesn't carry
                if core[0] in _PREFIX_BLOCK and core[0] not in ing_set:
                    continue
                # guard 2: a single-token ingredient must land in the first 2 core
                # tokens — deeper than that it's only *mentioned* in the title
                if ing.khead:
                    near = any(ing.khead in t or t in ing.khead for t in core[:2])
                    if not near and (len(ing_tokens) == 1 or ing.khead not in "".join(core)):
                        continue
                ok, _reason = _content_gate(ing_tokens, core)
                if not ok:
                    continue
                # guard 1: a very short name (ส้ม, แก้ว, ข่า) must be the core's first
                # token AND leave no other content word — else it's a coincidental hit
                if len(str(ing.norm_key).replace(" ", "")) <= SHORT_NAME_LEN:
                    if core[0] not in ing_set or any(
                        t not in ing_set and t not in _DESCRIPTORS
                        and len(t) >= 3 and not t.isascii()
                        for t in core
                    ):
                        continue
            confidence = round(score / 100, 3)
            rows.append({
                "product_key": prod["product_key"],
                "product_name": prod["product_name"],
                "category": prod["category"],
                "source": prod["source"],
                "ingredient_master_id": ing.ingredient_master_id,
                "ingredient_name": ing.name,
                "match_confidence": confidence,
                "tier": _tier(confidence),
                "token_sort": round(fuzz.token_sort_ratio(ing.ktokstr, prod["ktokstr"]) / 100, 3),
                "wratio": round(fuzz.WRatio(ing.ktokstr, prod["ktokstr"]) / 100, 3),
            })
            kept += 1
    return pd.DataFrame(rows, columns=MAP_COLUMNS)


def best_per_product(candidates: pd.DataFrame) -> pd.DataFrame:
    ordered = candidates.sort_values(
        ["product_key", "match_confidence", "token_sort"], ascending=[True, False, False]
    )
    return ordered.drop_duplicates("product_key", keep="first").reset_index(drop=True)


# --- entry points -----------------------------------------------------------------

def _pick_sample(ingredients: pd.DataFrame, n: int, seed: int) -> pd.DataFrame:
    ordered = ingredients.sort_values("occurrence_count", ascending=False)
    head = ordered.head(n // 2)
    tail = ordered.iloc[n // 2:].sample(min(n - len(head), len(ordered) - len(head)), random_state=seed)
    return pd.concat([head, tail]).drop_duplicates("ingredient_master_id")


def _top1(candidates: pd.DataFrame) -> pd.DataFrame:
    return (
        candidates.sort_values("match_confidence", ascending=False)
        .drop_duplicates("ingredient_master_id", keep="first")
    )


def _dump(title: str, frame: pd.DataFrame) -> None:
    print(f"\n--- {title} ({len(frame)}) ---")
    for row in frame.sort_values("match_confidence", ascending=False).itertuples():
        print(
            f"  {row.match_confidence:.2f} ts={row.token_sort:.2f} wr={row.wratio:.2f}  "
            f"{row.ingredient_name:<22} ->  [{row.source}/{row.category}] {row.product_name}"
        )


def run(*, full: bool, sample_n: int, seed: int) -> None:
    products = load_products()
    ingredients = load_ingredients()
    brands = brandish_tokens(products)
    print(f"loaded {len(ingredients)} ingredients (quality=ok), {len(products)} products, "
          f"{len(brands)} brand-ish tokens")
    print("ingredient buckets: "
          + ", ".join(f"{k}={v}" for k, v in ingredients["kbucket"].value_counts().items()))

    if full:
        candidates = rank_candidates(ingredients, products, brands, gates=True)
        mapping = best_per_product(candidates[candidates["tier"] != "drop"])
        MATCH_DIR.mkdir(parents=True, exist_ok=True)
        candidates.to_csv(OUT_CANDIDATES, index=False, encoding="utf-8-sig")
        mapping.to_csv(OUT_MAP, index=False, encoding="utf-8-sig")

        hit_ids = set(candidates["ingredient_master_id"])
        matched_ing = ingredients[ingredients["ingredient_master_id"].isin(hit_ids)]
        i_auto = int((_top1(candidates)["tier"] == "auto").sum())
        i_review = len(matched_ing) - i_auto
        unmatched = ingredients[~ingredients["ingredient_master_id"].isin(hit_ids)]

        # why is an ingredient unmatched? re-run it WITHOUT gates: if some product
        # still scores >= REVIEW_MIN lexically, a real SKU probably exists and the
        # gates cut it (-> Phase 2.4 pool). Otherwise nothing on the shelf matches.
        ungated = _top1(rank_candidates(unmatched, products, brands, gates=False))
        gated_out = unmatched[unmatched["ingredient_master_id"].isin(set(ungated["ingredient_master_id"]))]
        no_product = unmatched[~unmatched["ingredient_master_id"].isin(set(ungated["ingredient_master_id"]))]
        ungated.merge(
            unmatched[["ingredient_master_id", "occurrence_count", "kbucket"]],
            on="ingredient_master_id",
        ).to_csv(MATCH_DIR / "ingredient_product_gated.csv", index=False, encoding="utf-8-sig")

        print(f"\nwrote {OUT_MAP} ({len(mapping)} products) + {OUT_CANDIDATES}")
        print(f"wrote {MATCH_DIR / 'ingredient_product_gated.csv'} ({len(gated_out)} rows for Phase 2.4)")
        print("\n=== ingredient coverage (of 1706 quality=ok canonical ingredients) ===")
        print(f"  auto-accept  (>= {AUTO_MIN}) : {i_auto:4d}  ({i_auto / len(ingredients) * 100:.0f}%)")
        print(f"  review       ({REVIEW_MIN}-{AUTO_MIN}) : {i_review:4d}  ({i_review / len(ingredients) * 100:.0f}%)")
        print(f"  NO MATCH                : {len(unmatched):4d}  ({len(unmatched) / len(ingredients) * 100:.0f}%)")
        print(f"     - gated out (Phase 2.4) : {len(gated_out):4d}  (a lexical SKU exists, gates rejected it)")
        print(f"     - no product on shelf   : {len(no_product):4d}  (accepted — nothing to match)")
        print("\n=== product coverage ===")
        print(f"  products mapped : {len(mapping)} / {len(products)} "
              f"(auto {int((mapping['tier'] == 'auto').sum())}, review {int((mapping['tier'] == 'review').sum())})")

        print("\n--- 25 'no product on shelf' (weighted by occurrence) ---")
        print("  " + ", ".join(no_product.sort_values("occurrence_count", ascending=False).head(25)["name"]))
        print("\n--- 25 'gated out' -> Phase 2.4 (top rejected candidate shown) ---")
        for row in ungated.sort_values("match_confidence", ascending=False).head(25).itertuples():
            print(f"  {row.match_confidence:.2f}  {row.ingredient_name:<20} -> [{row.source}/{row.category}] {row.product_name}")
        return

    sample = _pick_sample(ingredients, sample_n, seed)
    before = _top1(rank_candidates(sample, products, brands, gates=False))
    after_all = rank_candidates(sample, products, brands, gates=True)
    after = _top1(after_all)

    def _counts(frame: pd.DataFrame) -> str:
        auto = int((frame["tier"] == "auto").sum())
        review = int((frame["tier"] == "review").sum())
        return f"auto {auto} / review {review} / no-match {len(sample) - auto - review}"

    print(f"\nsample size {len(sample)}")
    print(f"  BEFORE gates : {_counts(before)}")
    print(f"  AFTER  gates : {_counts(after)}")

    dropped = before[~before["ingredient_master_id"].isin(set(after["ingredient_master_id"]))]
    print(f"\n=== {len(dropped)} matches removed by the gates (were BEFORE, gone AFTER) ===")
    _dump("removed", dropped)
    _dump("AUTO-ACCEPT after gates", after[after["tier"] == "auto"])
    _dump("REVIEW after gates", after[after["tier"] == "review"])

    watch = ["ไข่ไก่", "ฟักทอง", "พริกไทย", "น้ำผึ้ง", "หอมแดง"]
    print("\n=== watch cases (the 5 known false positives) ===")
    for name in watch:
        hit = after[after["ingredient_name"] == name]
        if len(hit):
            r = hit.iloc[0]
            print(f"  {name:<10} -> STILL MATCHES [{r['source']}/{r['category']}] {r['product_name']} ({r['match_confidence']})")
        else:
            print(f"  {name:<10} -> dropped ✓")

    MATCH_DIR.mkdir(parents=True, exist_ok=True)
    after_all.to_csv(OUT_SAMPLE, index=False, encoding="utf-8-sig")
    print(f"\nwrote {OUT_SAMPLE}")


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="python -m scraper.processing.match.match_products",
        description="Fuzzy-match ingredient_master -> Lotus/BigC products (head-noun + category gated).",
    )
    parser.add_argument("--full", action="store_true", help="run all ingredients and write mapping CSVs")
    parser.add_argument("--sample", type=int, default=100, metavar="N", help="sample size for the dry run (default 100)")
    parser.add_argument("--seed", type=int, default=1, help="random seed for the sample tail (default 1)")
    return parser


def main(argv: list[str] | None = None) -> None:
    args = build_parser().parse_args(argv)
    run(full=args.full, sample_n=args.sample, seed=args.seed)


if __name__ == "__main__":
    main()
