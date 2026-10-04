"""ตรวจความสอดคล้องของข้อมูลเมนูใน DB: ชื่อ ↔ คำอธิบาย / รูป / วัตถุดิบ / วิธีทำ (อ่านอย่างเดียว).

    python -m scraper.processing.profiling.recipe_consistency                 # อ่านจาก DB ($MEALREC_DSN)
    python -m scraper.processing.profiling.recipe_consistency --from-csv x.csv  # อ่านจากไฟล์ export
    python -m scraper.processing.profiling.recipe_consistency --suspects-out \
        backend/src/main/resources/recipe-quality/suspect-recipes.txt            # เขียนรายการซ่อนใหม่ด้วย

ผลลัพธ์: CSV เฉพาะเมนูที่ไม่ใช่ "ok" → scraper/data/audit/recipe_data_audit.csv
กลุ่ม: ok / mismatch (ข้อมูลเป็นของเมนูอื่น) / incomplete (ขาดวัตถุดิบหรือวิธีทำ) / unknown (บอกไม่ได้)

วิธีตรวจ (heuristic — ต้องดูด้วยตาซ้ำก่อนแก้ข้อมูล):
- คำอธิบาย: 3-gram ของชื่อสั้นเทียบกับต้นคำอธิบาย; ถ้าไม่ตรง หาเมนูอื่นที่ชื่อตรงคำอธิบายมากกว่า
- รูป: โปรตีนหลักในชื่อไฟล์รูป vs slug ของ source_url
- วัตถุดิบ/วิธีทำ: โปรตีนหลักในชื่อเมนูต้องปรากฏ (ตัดเครื่องปรุงเช่น น้ำปลา/น้ำมันหอย ออกก่อน)
"""

from __future__ import annotations

import argparse
import collections
import csv
import re
import sys
from pathlib import Path

from scraper.config import DATA_DIR

AUDIT_DIR = DATA_DIR / "audit"

EXPORT_SQL = """
SELECT r.menu_id::text, r.menu_name, r.description, r.image_url, r.source_url, r.scraped_at::text,
       r.tags::text AS tags,
       (SELECT string_agg(im.name, '|' ORDER BY ri.position) FROM recipe_ingredient ri
          JOIN ingredient_master im ON im.id = ri.ingredient_id WHERE ri.menu_id = r.menu_id) AS ingredients,
       (SELECT string_agg(s.instruction, ' || ' ORDER BY s.step_number) FROM recipe_step s
          WHERE s.menu_id = r.menu_id) AS steps
FROM recipe r ORDER BY r.scraped_at, r.menu_id
"""
COLUMNS = ["menu_id", "menu_name", "description", "image_url", "source_url", "scraped_at", "tags",
           "ingredients", "steps"]

# ตรวจด้วยตาแล้ว (2026-10-03): ชื่อไฟล์รูป/slug ต้นทางผิด แต่ภาพและเนื้อหาตรงกับชื่อ → ไม่นับว่าผิด
VERIFIED_OK = {
    "e1cb136f-15f4-4519-8eec-a199063859f2": "slug ต้นทาง/ชื่อไฟล์รูปเป็น fried-pork-crackling แต่ภาพจริงคือหอยแครง ตรงกับเนื้อหา",
    "7ec6b355-f1e8-404d-a60d-5d13c5dcb332": "ชื่อไฟล์รูป Saladrolls แต่ภาพจริงคือทอดมันกุ้ง ตรงกับเนื้อหา",
}

PREFIXES = ["รวมสูตรวิธีทำ", "รวมสูตร", "วิธีทำ", "แจกสูตร", "แกะสูตร", "สอนทำ", "วิธีชง", "สอนชง", "แจก", "สูตร"]
TONES = re.compile("[็-์]")  # ไม้ไต่คู้..การันต์ — ตัดเวลาเทียบ (แซลม่อน = แซลมอน)

# โปรตีนหลัก: คำไทยในชื่อ ↔ คำอังกฤษใน slug
PROTEIN_TH = {
    "เป็ด": "duck", "ไก่": "chicken", "หมู": "pork", "กุ้ง": "shrimp", "ปลาหมึก": "squid", "หมึก": "squid",
    "ปู": "crab", "แซลมอน": "salmon", "ปลา": "fish", "เนื้อวัว": "beef", "เนื้อสันใน": "beef", "หอย": "shellfish",
    "เต้าหู้": "tofu", "ไข่": "egg", "ทูน่า": "fish", "สามชั้น": "pork", "สันคอ": "pork",
    # ส่วนของวัว (เนื้อใบพาย / เนื้อน่องลาย / เนื้อสะโพก ...) — เนื้อของสัตว์อื่นถูกจับด้วยคำที่ยาวกว่าก่อน
    "เนื้อปลา": "fish", "เนื้อหมู": "pork", "เนื้อไก่": "chicken", "เนื้อเป็ด": "duck", "เนื้อ": "beef",
}
PROTEIN_EN = {
    "duck": "duck", "chicken": "chicken", "pork": "pork", "shrimp": "shrimp", "prawn": "shrimp", "prawns": "shrimp",
    "squid": "squid", "crab": "crab", "salmon": "salmon", "fish": "fish", "tuna": "fish", "catfish": "fish",
    "mackerel": "fish", "beef": "beef", "clam": "shellfish", "clams": "shellfish", "mussel": "shellfish",
    "mussels": "shellfish", "oyster": "shellfish", "oysters": "shellfish", "tofu": "tofu", "egg": "egg", "eggs": "egg",
}
FISHLIKE = {"fish", "salmon"}
# คำที่มีคำโปรตีนปนแต่ไม่ใช่โปรตีน (เครื่องปรุง, ไข่มุก, "เนื้อนุ่ม") — ตัดออกก่อนหาโปรตีน
CONDIMENTS = ["น้ำปลาร้า", "ปลาร้า", "น้ำปลา", "ซอสปลา", "น้ำมันหอย", "ซอสหอยนางรม", "ซุปก้อน", "ผงปรุงรส",
              "รสไก่", "รสหมู", "ไข่มุก", "น้ำเต้าหู้", "เนื้อนุ่ม", "เนื้อสัมผัส", "เนื้อเดียว"]


# --- text helpers ---------------------------------------------------------------

def norm(t: str | None) -> str:
    """ํา (นิคหิต+สระอา) → ำ ให้ "วิธีทํา" = "วิธีทำ" """
    return (t or "").replace("ํา", "ำ")


def short_name(t: str) -> str:
    t = re.sub(r"^[\d\s]*สูตร\s*", "", re.sub("[“”\"']", "", norm(t))).strip()
    for p in PREFIXES:
        if t.startswith(p):
            t = t[len(p):].strip()
            break
    first = t.split(" ")[0] if " " in t else t
    return first if len(first) >= 3 else t


def grams(s: str, n: int = 3) -> set[str]:
    s = TONES.sub("", re.sub(r"\s+", "", norm(s)))
    return {s[i:i + n] for i in range(max(0, len(s) - n + 1))}


def coverage(name: str, text: str) -> float:
    g = grams(name)
    return len(g & grams(text)) / len(g) if g else 0.0


def lead(desc: str) -> str:
    """ส่วนต้นของคำอธิบาย (ชื่อเมนูมักอยู่ช่วงแรก) — ตัดคำนำหน้า"""
    d = norm(desc).strip()
    for p in ["รวมสูตรวิธีทำ", "รวมสูตร", "วิธีทำ", "ชวนทำ", "แจกสูตร", "สูตร", "เมนู"]:
        if d.startswith(p):
            d = d[len(p):].strip()
    return d[:120]


def th_proteins(text: str) -> set[str]:
    found, t = set(), norm(text).replace("ไข่ไก่", "ไข่").replace("ไข่เป็ด", "ไข่")
    for c in CONDIMENTS:
        t = t.replace(c, " ")
    for k in sorted(PROTEIN_TH, key=len, reverse=True):  # ยาวก่อน (ปลาหมึก ก่อน ปลา)
        if k in t:
            found.add(PROTEIN_TH[k])
            t = t.replace(k, " ")
    return found


def slug_tokens(url: str) -> list[str]:
    m = re.search(r"/recipes/([^/]+)/?", url or "") or re.search(r"/([^/]+)\.(webp|jpe?g|png)$", url or "")
    s = re.sub(r"(fermented-)?fish-sauce", "", m.group(1)) if m else ""  # น้ำปลา/ปลาร้า ไม่ใช่โปรตีน
    return [t for t in re.split(r"[-_]", s.lower()) if t and not t.isdigit() and t not in {"cover", "scaled"}]


def compatible(a: set[str], b: set[str]) -> bool:
    """โปรตีนสองชุดเข้ากันได้ไหม (ปลา ~ แซลมอน)"""
    f = lambda s: {("fish" if x in FISHLIKE else x) for x in s}  # noqa: E731
    return not a or not b or bool(f(a) & f(b))


# --- analysis ---------------------------------------------------------------------

def analyze(rows: list[dict]) -> list[dict]:
    """เติมผลตรวจรายส่วนลงแต่ละแถว (desc/img/ing/step) — rows เรียงตามลำดับการ scrape"""
    for i, r in enumerate(rows):
        r["idx"] = i
        r["short"] = short_name(r["menu_name"])
        r["lead"] = lead(r["description"])
        r["p_name"] = th_proteins(r["short"])
        r["src_tok"], r["img_tok"] = slug_tokens(r["source_url"]), slug_tokens(r["image_url"])
        r["p_src"] = {PROTEIN_EN[t] for t in r["src_tok"] if t in PROTEIN_EN}
        r["p_img"] = {PROTEIN_EN[t] for t in r["img_tok"] if t in PROTEIN_EN}
        r["ings"], r["steps"] = r["ingredients"] or "", r["steps"] or ""
        r["p_ing"], r["p_steps"] = th_proteins(r["ings"]), th_proteins(r["steps"])

    # 1) คำอธิบาย
    candidates = [o for o in rows if len(grams(o["short"])) >= 3 and o["short"] not in ("วิธีทำ", "สูตร")]
    for r in rows:
        core = re.sub(r"^(" + "|".join(PREFIXES) + r")\s*", "", norm(r["menu_name"]).strip())[:25]
        own = max(coverage(r["short"], r["lead"]), coverage(core, norm(r["description"])[:250]))
        best, best_s = None, 0.0
        if own < 0.6:
            for o in candidates:
                if o is not r and (s := coverage(o["short"], r["lead"])) > best_s:
                    best, best_s = o, s
        r["desc_own"], r["desc_best"], r["desc_best_s"] = own, best, best_s
        if own >= 0.6:
            r["desc"] = "ok"
        elif best is not None and best_s >= 0.8 and best_s - own >= 0.4:
            r["desc"] = "bad"  # คำอธิบายเป็นของเมนูอื่นชัดเจน
        else:
            r["desc"] = "unknown"

    # 2) รูป
    for r in rows:
        if r["img_tok"] and r["p_img"] and r["p_src"] and not compatible(r["p_img"], r["p_src"]):
            r["img"] = "bad"
        else:
            r["img"] = "ok" if set(r["img_tok"]) & set(r["src_tok"]) else "unknown"
    return rows


def classify(r: dict) -> tuple[str, str, str]:
    """(category, suspect_parts, detail)"""
    target = r["p_name"] or r["p_src"]
    if r["desc"] == "bad":
        b = r["desc_best"]
        return "mismatch", "description", f"คำอธิบายเป็นของเมนู [{b['short']}] ({b['menu_id']})"
    if r["menu_id"] in VERIFIED_OK:
        return "ok", "", VERIFIED_OK[r["menu_id"]]
    if r["img"] == "bad":
        return "mismatch", "image", f"รูป {sorted(r['p_img'])} vs URL {sorted(r['p_src'])}"
    if not r["ings"] and not r["steps"]:
        return "incomplete", "ingredients;steps", "ไม่มีทั้งวัตถุดิบและวิธีทำ"
    probs = []
    # ชื่อสั้นอาจตัดโปรตีนตัวที่สองทิ้ง ("คั่วไก่ ปลาหมึก") → รวมโปรตีนจาก slug ต้นทางด้วย
    missing = ((r["p_name"] | r["p_src"]) - r["p_ing"]) & r["p_steps"]
    if not r["ings"]:
        probs.append(("ingredients", "ไม่มีวัตถุดิบ"))
    elif missing:
        # วิธีทำพูดถึงโปรตีนหลัก แต่รายการวัตถุดิบไม่มี → ได้มาไม่ครบทุกกลุ่ม
        probs.append(("ingredients", f"วัตถุดิบไม่มี {sorted(missing)} แต่วิธีทำมี (ได้ไม่ครบทุกกลุ่ม)"))
    if not r["steps"]:
        probs.append(("steps", "ไม่มีวิธีทำ"))
    if probs:
        return "incomplete", ";".join(p for p, _ in probs), " | ".join(d for _, d in probs)
    if r["desc"] == "unknown":
        return "unknown", "description", f"ชื่อ/คำอธิบายตรงกันแค่ {r['desc_own']:.0%} (ชื่อบทความไม่มีชื่อเมนูชัดเจน)"
    return "ok", "", ""


# --- io ---------------------------------------------------------------------------

def fetch_rows(dsn: str) -> list[dict]:
    import psycopg2

    with psycopg2.connect(dsn) as conn, conn.cursor() as cur:
        cur.execute("SET TRANSACTION READ ONLY")
        cur.execute(EXPORT_SQL)
        return [dict(zip(COLUMNS, row)) for row in cur.fetchall()]


def read_csv(path: Path) -> list[dict]:
    with open(path, encoding="utf-8-sig") as f:
        return list(csv.DictReader(f))


def run(rows: list[dict], out_csv: Path, suspects_out: Path | None = None) -> dict:
    analyze(rows)
    groups, parts = collections.Counter(), collections.Counter()
    out_csv.parent.mkdir(parents=True, exist_ok=True)
    flagged = []
    with open(out_csv, "w", encoding="utf-8-sig", newline="") as f:
        w = csv.writer(f)
        w.writerow(["menu_id", "category", "short_name", "menu_name", "description_80", "suspect_parts", "detail",
                    "source_url", "image_url", "scrape_order"])
        for r in rows:
            cat, part, det = classify(r)
            r["category"] = cat
            groups[cat] += 1
            for p in filter(None, part.split(";")):
                parts[f"{cat}:{p}"] += 1
            if cat != "ok":
                flagged.append(r)
                w.writerow([r["menu_id"], cat, r["short"], r["menu_name"], (r["description"] or "")[:80], part,
                            det, r["source_url"], r["image_url"], r["idx"]])
    if suspects_out is not None:
        write_suspects(suspects_out, [r for r in flagged if r["category"] in ("mismatch", "incomplete")])
    return {"total": len(rows), "groups": dict(groups), "parts": dict(parts)}


def write_suspects(path: Path, rows: list[dict]) -> None:
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write("# เมนูที่ข้อมูลไม่ตรง/ไม่ครบ — ซ่อนจากการสุ่ม/แบนเนอร์เมื่อ app.recipe-quality.exclude-suspects=true\n")
        f.write("# สร้างโดย scraper.processing.profiling.recipe_consistency (category=mismatch + incomplete)"
                " — 1 บรรทัด = 1 menu_id\n")
        for r in rows:
            f.write(f"{r['menu_id']}  # {r['short']} [{r['category']}]\n")


def main(argv: list[str] | None = None) -> None:
    parser = argparse.ArgumentParser(prog="python -m scraper.processing.profiling.recipe_consistency")
    parser.add_argument("--from-csv", type=Path, help="อ่านจาก CSV ที่ export ไว้ (คอลัมน์ตาม EXPORT_SQL) แทน DB")
    parser.add_argument("--out", type=Path, default=AUDIT_DIR / "recipe_data_audit.csv")
    parser.add_argument("--suspects-out", type=Path, help="เขียนรายการ menu_id ที่ควรซ่อน (mismatch+incomplete)")
    args = parser.parse_args(argv)

    if args.from_csv:
        rows = read_csv(args.from_csv)
    else:
        from scraper.processing.load.db_loader import DSN
        rows = fetch_rows(DSN)
    summary = run(rows, args.out, args.suspects_out)
    sys.stdout.reconfigure(encoding="utf-8")
    print(f"recipes: {summary['total']}")
    print(f"groups : {summary['groups']}")
    print(f"parts  : {summary['parts']}")
    print(f"csv    : {args.out}")


if __name__ == "__main__":
    main()
