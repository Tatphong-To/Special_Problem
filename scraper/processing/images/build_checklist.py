"""สร้าง/อัปเดต recipe_images/checklist.xlsx — รายการเมนูที่ต้องหารูปเอง เรียงตามความนิยม (ถูกใจ + สุ่มได้) มากไปน้อย.

- ไม่รวมเมนูในรายการซ่อน (backend/.../recipe-quality/suspect-recipes.txt)
- เมนูที่ไม่ใช่มื้ออาหาร (non-meal-recipes.txt เมื่อ app.non-meal.exclude=true) อยู่ชีต "เมนูที่ไม่แนะนำ" — ไม่ต้องหารูป,
  ค่าที่กรอกไว้เก็บต่อ (ปิดสวิตช์แล้วสร้างใหม่ → ย้ายกลับชีตหลัก)
- ชื่อสั้น = displayName จาก backend API (/api/recipes/{id}) — logic ชื่อสั้นอยู่ที่ backend ที่เดียว → ต้องเปิด backend ก่อน
- คำค้นภาษาอังกฤษ = ร่างจาก LLM ในเครื่อง (Ollama) เก็บ cache ที่ scraper/data/images/search_terms_cache.json (รันซ้ำไม่ถามใหม่)
- สร้างซ้ำได้: ค่าที่เจ้าของกรอกเอง (คำค้น, แหล่งที่มา, เว็บ, ช่างภาพ, หมายเหตุ) ของเมนูเดิมคงไว้ทั้งหมด; ไฟล์เดิมสำรองไว้ใน recipe_images/backup/
- อ่าน DB อย่างเดียว

    python -m scraper.processing.images.build_checklist                  # backend ที่ localhost:8080
    python -m scraper.processing.images.build_checklist --api http://localhost:8082 --no-llm
"""
from __future__ import annotations

import argparse
import json
import os
import shutil
import sys
import time
from datetime import datetime
from pathlib import Path

import requests

from scraper.processing.images import common
from scraper.processing.images.common import COLUMNS

CACHE = common.REPO / "scraper" / "data" / "images" / "search_terms_cache.json"
OLLAMA_HOST = os.environ.get("OLLAMA_HOST", "http://localhost:11434").rstrip("/")
LLM_MODEL = os.environ.get("SEARCH_TERM_LLM_MODEL", "qwen3.5:9b")
LLM_BATCH = 20

# ประเภท: tag เครื่องดื่ม/ของหวาน (แม่นสุด) → คำขึ้นต้นชื่อเมนู → tag อื่น → คำในชื่อ → "อื่น ๆ"
# (tag "เมนูข้าวราดแกง" = ข้าวราดกับข้าว ไม่ใช่แกง จึงไม่นับ)
TYPE_TAGS_FIRST = [
    ("เครื่องดื่ม", {"เมนูเครื่องดื่ม"}),
    ("ของหวาน", {"เมนูของหวาน", "ขนมไทย", "เมนูเบเกอรี่", "ขนมแป้งข้าวเจ้า"}),
]
TYPE_PREFIXES = [   # ลำดับสำคัญ: เส้นก่อนผัด (ผัดไทย, ผัดซีอิ๊ว)
    ("ก๋วยเตี๋ยว/เส้น", ("ก๋วยเตี๋ยว", "บะหมี่", "ราดหน้า", "ขนมจีน", "สปาเก็ตตี้", "เส้น", "หมี่", "มาม่า", "ผัดไทย", "ผัดซีอิ๊ว",
                        "เกาเหลา", "ข้าวซอย", "เย็นตาโฟ", "สุกี้")),
    ("ยำ/ตำ", ("ยำ", "ตำ", "ส้มตำ", "ลาบ", "พล่า", "น้ำตก", "ก้อย")),
    ("แกง", ("แกง", "ฉู่ฉี่", "พะแนง", "มัสมั่น", "ฮังเล")),
    ("ต้ม", ("ต้ม", "ซุป", "โจ๊ก", "ข้าวต้ม", "ต้มยำ", "ต้มข่า")),
    ("ผัด", ("ผัด", "กะเพรา", "คั่ว")),
    ("ทอด", ("ทอด",)),
    ("ปิ้ง/ย่าง", ("ย่าง", "ปิ้ง")),
    ("นึ่ง", ("นึ่ง",)),
    ("อบ", ("อบ",)),
]
TYPE_TAGS = [
    ("ก๋วยเตี๋ยว/เส้น", {"เมนูเส้น"}),
    ("แกง", {"เมนูแกง"}),
    ("ต้ม", {"เมนูต้ม"}),
    ("ยำ/ตำ", {"เมนูยำ/ตำ", "เมนูยำ"}),
    ("ผัด", {"เมนูผัด"}),
    ("ทอด", {"เมนูทอด"}),
    ("ปิ้ง/ย่าง", {"เมนูปิ้ง/ย่าง"}),
    ("อบ", {"เมนูอบ"}),
    ("นึ่ง", {"เมนูนึ่ง"}),
    ("จานเดียว", {"อาหารจานเดียว", "อาหารตามสั่ง", "เมนูข้าวราดแกง"}),
    ("ของว่าง", {"อาหารว่าง", "ของกินเล่น", "เมนูกับแกล้ม"}),
]
TYPE_CONTAINS = [("ทอด", ("ทอด",)), ("ผัด", ("ผัด",)), ("ปิ้ง/ย่าง", ("ย่าง",)), ("ต้ม", ("ต้ม",)), ("แกง", ("แกง",)),
                 ("นึ่ง", ("นึ่ง",)), ("อบ", ("อบ",)), ("จานเดียว", ("ข้าว",))]
OTHER = "อื่น ๆ"

LLM_SYSTEM = (
    "You write short English search queries for free stock photo sites (Pexels, Unsplash, Pixabay). "
    "Each item is a Thai dish (short name | full article title). Return a 2-6 word lowercase query that would find a photo "
    "of the finished dish: use the common English dish name when one exists (e.g. ต้มยำไก่ → tom yum chicken soup, "
    "ผัดกะเพราหมู → thai basil pork stir fry, ส้มตำ → papaya salad), otherwise describe the main ingredient, the cooking method "
    "and add 'thai' when it helps. No quotes, no hashtags, no Thai script."
)


def dish_type(tags: list[str], name: str) -> str:
    tagset, name = set(tags or []), (name or "").strip()
    for label, hits in TYPE_TAGS_FIRST:
        if tagset & hits:
            return label
    for label, words in TYPE_PREFIXES:
        if name.startswith(words):
            return label
    for label, hits in TYPE_TAGS:
        if tagset & hits:
            return label
    for label, words in TYPE_CONTAINS:
        if any(w in name for w in words):
            return label
    return OTHER


def load_menus() -> tuple[list[dict], list[dict]]:
    """(เมนูที่ต้องหารูป, เมนูที่ไม่ใช่มื้ออาหาร) — ไม่รวมรายการซ่อน; มียอดถูกใจ/สุ่มได้ เรียงความนิยม
    (ถูกใจ + สุ่มได้) มากไปน้อย แล้วตามชื่อ"""
    ov = common.admin_overrides()   # ชั้นทับของแอดมิน: ซ่อน = ไม่ต้องหารูป, เปิดทับ = ต้องหารูป
    hidden = (common.suspect_ids() - common.admin_shown_ids(ov)) | common.admin_hidden_ids(ov)
    non_meal = common.non_meal_ids() - common.admin_shown_ids(ov)
    rows = common.query("""
        SELECT r.menu_id::text AS id, r.menu_name AS name, r.tags::text AS tags,
               (SELECT count(*) FROM user_recipe_likes l WHERE l.recipe_id = r.menu_id) AS likes,
               (SELECT count(*) FROM random_spin_history h WHERE h.recipe_id = r.menu_id) AS spins
        FROM recipe r""")
    menus = [{"id": r["id"], "full": r["name"], "tags": json.loads(r["tags"] or "[]"), "likes": int(r["likes"]),
              "spins": int(r["spins"])} for r in rows if r["id"].lower() not in hidden]
    menus.sort(key=lambda m: (-(m["likes"] + m["spins"]), -m["likes"], m["full"]))
    return [m for m in menus if m["id"].lower() not in non_meal], [m for m in menus if m["id"].lower() in non_meal]


def short_names(menus: list[dict], api: str) -> None:
    session = requests.Session()
    for i, m in enumerate(menus, 1):
        r = session.get(f"{api}/api/recipes/{m['id']}", timeout=20)
        r.raise_for_status()
        m["short"] = r.json().get("displayName") or m["full"]
        if i % 100 == 0:
            print(f"  ชื่อสั้น {i}/{len(menus)}")


def llm_queries(items: list[dict]) -> dict[str, str]:
    """ร่างคำค้นทีละชุด → {id: query}; ชุดที่ล้มสองครั้งข้ามไป (คอลัมน์ว่าง ให้กรอกเอง)"""
    out: dict[str, str] = {}
    for start in range(0, len(items), LLM_BATCH):
        batch = items[start:start + LLM_BATCH]
        listing = "\n".join(f"{i + 1}. {m['short']} | {m['full']}" for i, m in enumerate(batch))
        user = (f"{len(batch)} dishes:\n{listing}\n\n"
                'Answer as {"items":[{"i":1,"q":"tom yum chicken soup"}, ...]} with one entry per number.')
        for attempt in (1, 2):
            t0 = time.perf_counter()
            try:
                r = requests.post(f"{OLLAMA_HOST}/api/chat", timeout=240, json={
                    "model": LLM_MODEL, "stream": False, "think": False, "format": "json",
                    "options": {"temperature": 0, "seed": 7, "num_predict": 1500},
                    "messages": [{"role": "system", "content": LLM_SYSTEM}, {"role": "user", "content": user}],
                })
                r.raise_for_status()
                got = 0
                for it in json.loads(r.json()["message"]["content"]).get("items", []):
                    idx = int(it.get("i", 0)) - 1
                    q = " ".join(str(it.get("q") or "").replace('"', "").split()).lower()
                    if 0 <= idx < len(batch) and q and q.isascii():
                        out[batch[idx]["id"]] = q
                        got += 1
                print(f"  คำค้น ชุด {start // LLM_BATCH + 1}/{(len(items) + LLM_BATCH - 1) // LLM_BATCH}: "
                      f"{got}/{len(batch)} ({time.perf_counter() - t0:.0f}s)", flush=True)
                break
            except Exception as exc:  # noqa: BLE001 — ลองอีกครั้ง แล้วข้าม
                print(f"  คำค้น ชุด {start // LLM_BATCH + 1} ครั้งที่ {attempt} ล้ม: {type(exc).__name__}", flush=True)
    return out


def search_terms(menus: list[dict], use_llm: bool) -> None:
    cache = json.loads(CACHE.read_text(encoding="utf-8")) if CACHE.exists() else {}
    todo = [m for m in menus if (cache.get(m["id"]) or {}).get("name") != m["full"]]
    if todo and use_llm:
        print(f"ร่างคำค้นภาษาอังกฤษ {len(todo)} เมนูด้วย {LLM_MODEL} ...")
        found = llm_queries(todo)
        for m in todo:
            if m["id"] in found:
                cache[m["id"]] = {"name": m["full"], "query": found[m["id"]]}
        CACHE.parent.mkdir(parents=True, exist_ok=True)
        CACHE.write_text(json.dumps(dict(sorted(cache.items())), ensure_ascii=False, indent=1), encoding="utf-8")
    for m in menus:
        c = cache.get(m["id"]) or {}
        m["query"] = c.get("query", "") if c.get("name") == m["full"] else ""


def write_xlsx(menus: list[dict], path: Path, non_meal: list[dict] | None = None) -> None:
    from openpyxl import Workbook

    wb = Workbook()
    ws = wb.active
    ws.title = "เมนู"
    _fill_sheet(ws, menus)
    if non_meal:
        _fill_sheet(wb.create_sheet(common.HIDDEN_SHEET), non_meal)
    path.parent.mkdir(parents=True, exist_ok=True)
    wb.save(path)


def _fill_sheet(ws, menus: list[dict]) -> None:
    from openpyxl.styles import Alignment, Font, PatternFill
    from openpyxl.utils import get_column_letter
    from openpyxl.worksheet.datavalidation import DataValidation

    ws.append([title for _, title, _ in COLUMNS])
    for no, m in enumerate(menus, 1):
        row = {"no": no, "file": f"{m['id']}.jpg", **m}
        ws.append([row.get(key, "") for key, _, _ in COLUMNS])
    body = Font(name="Tahoma", size=10)
    head = Font(name="Tahoma", size=10, bold=True, color="FFFFFF")
    head_fill = PatternFill("solid", fgColor="6E1E1E")
    user_fill = PatternFill("solid", fgColor="FFF8E1")   # คอลัมน์ที่เจ้าของกรอก
    user_cols = {i for i, (key, _, _) in enumerate(COLUMNS, 1) if key in ("source", "site", "license", "photographer", "note")}
    for c, (_, _, width) in enumerate(COLUMNS, 1):
        ws.column_dimensions[get_column_letter(c)].width = width
    for r, cells in enumerate(ws.iter_rows(), 1):
        for c, cell in enumerate(cells, 1):
            cell.font = head if r == 1 else body
            cell.alignment = Alignment(vertical="center", wrap_text=(r == 1))
            if r == 1:
                cell.fill = head_fill
            elif c in user_cols:
                cell.fill = user_fill
    ws.row_dimensions[1].height = 32
    ws.freeze_panes = "A2"
    ws.auto_filter.ref = ws.dimensions
    site_col = get_column_letter([k for k, _, _ in COLUMNS].index("site") + 1)
    # ตัวเลือก = เว็บรูปฟรี + เว็บรูปอื่น + เครื่องมือ AI ที่ใช้บ่อย (สูตร list ของ Excel ยาวได้ไม่เกิน 255 ตัวอักษร)
    # พิมพ์ชื่ออื่นเองได้ (ไม่ขึ้น error) — ชื่อที่ไม่ใช่เครื่องมือ AI ที่รู้จัก (common.AI_TOOLS) ถือเป็นเว็บรูป
    options = common.SITES + common.OTHER_SITES + common.AI_TOOLS[:5]
    dv = DataValidation(type="list", formula1='"' + ",".join(options) + '"', allow_blank=True, showErrorMessage=False,
                        promptTitle="เว็บ / เครื่องมือ AI",
                        prompt="เว็บรูป: ลิงก์หน้ารูป + ใบอนุญาต (Pexels/Unsplash/Pixabay/Magnific/Freepik ไม่ต้อง แต่ต้องมีชื่อช่างภาพ) · AI: ชื่อเครื่องมืออย่างเดียว")
    dv.showInputMessage = True
    dv.add(f"{site_col}2:{site_col}{len(menus) + 1}")
    ws.add_data_validation(dv)
    lic_col = get_column_letter([k for k, _, _ in COLUMNS].index("license") + 1)
    lv = DataValidation(type="list", formula1='"' + ",".join(common.LICENSES) + '"', allow_blank=True, showErrorMessage=False,
                        promptTitle="ใบอนุญาต", prompt="CC BY / CC BY-SA ต้องกรอกชื่อช่างภาพ · มี NC/ND สคริปต์ตรวจจะเตือน")
    lv.showInputMessage = True
    lv.add(f"{lic_col}2:{lic_col}{len(menus) + 1}")
    ws.add_data_validation(lv)


def build(api: str, use_llm: bool, path: Path = common.CHECKLIST) -> int:
    old = common.read_checklist(path)
    menus, non_meal = load_menus()
    print(f"เมนู {len(menus)} รายการ (ไม่รวมรายการซ่อน + ที่แอดมินซ่อน) · ไม่ใช่มื้ออาหาร {len(non_meal)} รายการ (ชีตแยก)")
    try:
        short_names(menus + non_meal, api)
    except requests.RequestException as exc:
        raise SystemExit(f"เรียก backend ที่ {api} ไม่ได้ ({type(exc).__name__}) — เปิด backend ก่อน หรือระบุ --api") from exc
    search_terms(menus, use_llm)
    search_terms(non_meal, False)   # ไม่ต้องหารูป — ใช้คำค้นใน cache อย่างเดียว
    for m in menus + non_meal:
        m["type"] = dish_type(m["tags"], m.get("short") or m["full"])
        prev = old.get(m["id"].lower())
        if prev:
            for key in common.USER_KEYS:
                if prev.get(key):
                    m[key] = prev[key]
    if path.exists():
        backup = path.parent / "backup" / f"checklist_{datetime.now():%Y%m%d_%H%M%S}.xlsx"
        backup.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(path, backup)
        print(f"สำรอง checklist เดิม → {backup.relative_to(common.REPO)}")
    write_xlsx(menus, path, non_meal)
    filled = lambda ms: sum(1 for m in ms if any(m.get(k) for k in ("source", "site", "license", "photographer", "note")))  # noqa: E731
    no_query = sum(1 for m in menus if not m.get("query"))
    lost = [mid for mid, row in old.items() if any(row.get(k) for k in common.USER_KEYS)
            and mid not in {m["id"].lower() for m in menus + non_meal}]
    print(f"เขียน {path.relative_to(common.REPO)}: {len(menus)} แถว · คงค่าที่กรอกไว้ {filled(menus)} แถว · ยังไม่มีคำค้น {no_query} แถว"
          f" · ชีต \"{common.HIDDEN_SHEET}\" {len(non_meal)} แถว (คงค่าที่กรอกไว้ {filled(non_meal)})")
    if lost:
        print(f"⚠️ ค่าที่กรอกไว้ของ {len(lost)} เมนูไม่อยู่ใน checklist ใหม่ (รายการซ่อน/ลบจาก DB) — ยังอยู่ในไฟล์สำรอง: {', '.join(lost[:10])}")
    return 0


def main(argv: list[str] | None = None) -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--api", default="http://localhost:8080", help="backend สำหรับชื่อสั้น (default %(default)s)")
    ap.add_argument("--no-llm", action="store_true", help="ไม่ร่างคำค้นใหม่ (ใช้เฉพาะที่อยู่ใน cache)")
    args = ap.parse_args(argv)
    sys.exit(build(args.api.rstrip("/"), not args.no_llm))


if __name__ == "__main__":
    main()
