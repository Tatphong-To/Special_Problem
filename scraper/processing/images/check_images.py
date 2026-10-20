"""ตรวจความคืบหน้ารูปเมนูใน recipe_images/incoming/ เทียบกับ checklist.xlsx — อ่านไฟล์อย่างเดียว ไม่แตะ DB / Cloudinary.

รายงาน: ทำแล้วกี่รูป (รวม + ตามประเภท), ชื่อไฟล์ผิด, id ซ้ำ, ไม่ใช่รูป / เล็กเกิน / ใหญ่เกิน, ยังไม่กรอกแหล่งที่มา, รูปซ้ำกันทุกพิกเซล

    python -m scraper.processing.images.check_images
"""
from __future__ import annotations

import argparse
import hashlib
import sys
from collections import defaultdict
from dataclasses import dataclass, field
from pathlib import Path

from scraper.processing.images import common


@dataclass
class ImageFile:
    id: str
    path: Path
    width: int = 0
    height: int = 0
    bytes: int = 0
    pixel_hash: str = ""


@dataclass
class Report:
    total: int = 0
    by_type_total: dict[str, int] = field(default_factory=dict)
    ok: dict[str, ImageFile] = field(default_factory=dict)          # รูปที่ใช้ได้ (1 id = 1 ไฟล์)
    ready: dict[str, dict] = field(default_factory=dict)           # ใช้ได้ + กรอกเครดิตครบ → {id: credit}
    bad_name: list[str] = field(default_factory=list)              # ไม่ใช่ id ที่มีใน checklist
    bad_ext: list[str] = field(default_factory=list)               # นามสกุลไม่รองรับ
    duplicate_ids: dict[str, list[str]] = field(default_factory=dict)
    not_image: list[str] = field(default_factory=list)
    too_small: list[tuple[str, int, int]] = field(default_factory=list)
    too_big: list[tuple[str, int]] = field(default_factory=list)
    missing_credit: dict[str, list[str]] = field(default_factory=dict)
    license_warn: dict[str, str] = field(default_factory=dict)       # เว็บรูปอื่น: ใบอนุญาต NC / ND / ไม่ได้กรอก
    same_pixels: list[list[str]] = field(default_factory=list)      # กลุ่ม id ที่รูปเหมือนกันทุกพิกเซล
    hidden: list[str] = field(default_factory=list)                 # รูปของเมนูในรายการซ่อน (suspect-recipes.txt) — ไม่นับ/ไม่อัปโหลด
    non_meal: list[str] = field(default_factory=list)               # รูปของเมนูที่ไม่ใช่มื้ออาหาร (non-meal-recipes.txt) — เก็บไว้ ไม่นับ/ไม่อัปโหลด
    admin_image: list[str] = field(default_factory=list)            # เมนูที่แอดมินเปลี่ยนรูปผ่านหน้าเว็บแล้ว — ไม่อัปโหลดทับ
    types: dict[str, str] = field(default_factory=dict)

    @property
    def problems(self) -> int:
        return (len(self.bad_name) + len(self.bad_ext) + len(self.duplicate_ids) + len(self.not_image)
                + len(self.too_small) + len(self.too_big))


def _read_image(f: ImageFile) -> str | None:
    """เปิดรูปจริง → ขนาด + hash ของพิกเซล; ไม่ใช่รูป → คืนข้อความ error"""
    from PIL import Image, UnidentifiedImageError

    try:
        with Image.open(f.path) as im:
            im.verify()
        with Image.open(f.path) as im:
            im.load()
            f.width, f.height = im.size
            rgb = im.convert("RGB")
            f.pixel_hash = hashlib.sha256(f"{rgb.size}".encode() + rgb.tobytes()).hexdigest()
        return None
    except (UnidentifiedImageError, OSError, SyntaxError, ValueError) as exc:
        return type(exc).__name__


def inspect(incoming: Path = common.INCOMING, checklist: dict[str, dict] | None = None,
            hidden: set[str] | None = None, non_meal: set[str] | None = None,
            admin_image: set[str] | None = None) -> Report:
    """hidden = menu_id ในรายการซ่อน (+ ที่แอดมินซ่อน), non_meal = เมนูที่ไม่ใช่มื้ออาหาร (− ที่แอดมินเปิดทับ),
    admin_image = เมนูที่แอดมินเปลี่ยนรูปแล้ว (ค่าเริ่มต้นอ่านจาก backend + recipe_override) — ไม่นับในความคืบหน้า / ไม่อัปโหลด"""
    rows = common.read_checklist() if checklist is None else checklist
    ov = common.admin_overrides() if hidden is None or non_meal is None or admin_image is None else {}
    shown = common.admin_shown_ids(ov)
    hidden = ((common.suspect_ids() - shown) | common.admin_hidden_ids(ov)) if hidden is None else hidden
    non_meal = (common.non_meal_ids() - shown) if non_meal is None else non_meal
    admin_image = common.admin_image_ids(ov) if admin_image is None else admin_image
    rows = {m: r for m, r in rows.items() if m not in hidden and m not in non_meal}
    rep = Report(total=len(rows))
    for mid, row in rows.items():
        t = row.get("type") or "อื่น ๆ"
        rep.types[mid] = t
        rep.by_type_total[t] = rep.by_type_total.get(t, 0) + 1

    files: dict[str, list[Path]] = defaultdict(list)
    if incoming.exists():
        for p in sorted(incoming.iterdir()):
            if not p.is_file() or p.name.startswith(".") or p.name.lower() in ("thumbs.db", "desktop.ini"):
                continue
            if p.suffix.lower() not in common.IMAGE_EXTS:
                rep.bad_ext.append(p.name)
                continue
            stem = p.stem.strip().lower()
            if stem in hidden:
                rep.hidden.append(p.name)
                continue
            if stem in non_meal:
                rep.non_meal.append(p.name)
                continue
            if stem in admin_image:
                rep.admin_image.append(p.name)
                continue
            if stem not in rows:
                rep.bad_name.append(p.name)
                continue
            files[stem].append(p)

    pixels: dict[str, list[str]] = defaultdict(list)
    for mid, paths in files.items():
        if len(paths) > 1:
            rep.duplicate_ids[mid] = [p.name for p in paths]
            continue
        f = ImageFile(mid, paths[0], bytes=paths[0].stat().st_size)
        if f.bytes > common.MAX_BYTES:
            rep.too_big.append((f.path.name, f.bytes))
            continue
        if _read_image(f):
            rep.not_image.append(f.path.name)
            continue
        if min(f.width, f.height) < common.MIN_SIDE:
            rep.too_small.append((f.path.name, f.width, f.height))
            continue
        rep.ok[mid] = f
        pixels[f.pixel_hash].append(mid)
        credit = common.credit_of(rows[mid])
        if common.site_kind(rows[mid]) == "web":
            warn = common.license_warning(common.license_of(rows[mid]))
            if warn:
                rep.license_warn[mid] = warn
        if credit:
            rep.ready[mid] = credit
        else:
            rep.missing_credit[mid] = common.missing_credit_fields(rows[mid])
    rep.same_pixels = [sorted(ids) for ids in pixels.values() if len(ids) > 1]
    return rep


def render(rep: Report, rows: dict[str, dict] | None = None) -> str:
    rows = rows or {}
    name = lambda mid: (rows.get(mid) or {}).get("short") or ""   # noqa: E731
    lines = [f"รูปเมนู: ทำแล้ว {len(rep.ok)}/{rep.total} รูป · พร้อมอัปโหลด (กรอกแหล่งที่มาครบ) {len(rep.ready)} รูป"]
    done_by_type: dict[str, int] = defaultdict(int)
    for mid in rep.ok:
        done_by_type[rep.types.get(mid, "อื่น ๆ")] += 1
    parts = [f"{t} {done_by_type.get(t, 0)}/{n}" for t, n in sorted(rep.by_type_total.items(), key=lambda x: -x[1])]
    lines.append("ตามประเภท: " + " · ".join(parts))

    def section(title: str, items: list[str]) -> None:
        if items:
            lines.append(f"\n{title} ({len(items)})")
            lines.extend(f"  - {x}" for x in items[:30])
            if len(items) > 30:
                lines.append(f"  … อีก {len(items) - 30} รายการ")

    section("ชื่อไฟล์ผิด — ไม่ใช่ id ใน checklist (ต้องเป็น <id>.jpg)", rep.bad_name)
    section("รูปของเมนูที่ซ่อนแล้ว (suspect-recipes.txt) — ไม่นับ/ไม่อัปโหลด ลบทิ้งได้", rep.hidden)
    if rep.non_meal:
        lines.append(f"\nรูปของเมนูที่ไม่ใช่มื้ออาหาร (non-meal-recipes.txt) {len(rep.non_meal)} รูป — เก็บไว้ ไม่นับ/ไม่อัปโหลด")
    section("รูปของเมนูที่แอดมินเปลี่ยนรูปผ่านหน้าเว็บแล้ว — ไม่อัปโหลดทับ (ย้อนรูปในหน้าแอดมินก่อนถ้าจะใช้ไฟล์นี้)",
            rep.admin_image)
    section("นามสกุลไม่รองรับ (ใช้ .jpg .jpeg .png .webp)", rep.bad_ext)
    section("id ซ้ำ — เมนูเดียวมีหลายไฟล์ ให้เหลือไฟล์เดียว", [f"{mid} {name(mid)}: {', '.join(v)}" for mid, v in rep.duplicate_ids.items()])
    section("ไม่ใช่ไฟล์รูป / ไฟล์เสีย", rep.not_image)
    section(f"เล็กเกิน (ด้านสั้นต่ำกว่า {common.MIN_SIDE}px)", [f"{n} {w}×{h}" for n, w, h in rep.too_small])
    section(f"ใหญ่เกิน {common.MAX_BYTES // (1024 * 1024)}MB", [f"{n} {b / 1024 / 1024:.1f}MB" for n, b in rep.too_big])
    section("ยังไม่กรอกแหล่งที่มาใน checklist (ยังไม่อัปโหลด)",
            [f"{mid} {name(mid)}: ขาด {', '.join(v)}" for mid, v in rep.missing_credit.items()])
    section("เตือน: ใบอนุญาตของรูปจากเว็บอื่น (ไม่ได้กรอก = ยังไม่อัปโหลด, NC/ND = อัปโหลดได้แต่ควรเปลี่ยนรูป)",
            [f"{mid} {name(mid)} [{(rows.get(mid) or {}).get('site', '')} · {(rows.get(mid) or {}).get('license') or '-'}]: {w}"
             for mid, w in rep.license_warn.items()])
    section("เตือน: รูปเหมือนกันทุกพิกเซลแต่ใช้กับคนละเมนู (ถ้าตั้งใจก็ไม่เป็นไร)",
            [" = ".join(f"{m} {name(m)}" for m in g) for g in rep.same_pixels])
    if not rep.problems and not rep.missing_credit and not rep.same_pixels and not rep.license_warn:
        lines.append("ไม่พบปัญหา")
    return "\n".join(lines)


def main(argv: list[str] | None = None) -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.parse_args(argv)
    if not common.CHECKLIST.exists():
        sys.exit(f"ไม่พบ {common.CHECKLIST} — สร้างก่อนด้วย python -m scraper.processing.images.build_checklist")
    rows = common.read_checklist()
    print(render(inspect(checklist=rows), rows))


if __name__ == "__main__":
    main()
