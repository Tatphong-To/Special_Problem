"""อัปโหลดรูปเมนูของเรา (recipe_images/incoming/) ไป Cloudinary แล้วเขียน recipe.cdn_image_url + image_credit — รันซ้ำได้ ทำต่อจากรอบก่อน.

- ใช้เฉพาะรูปที่ผ่านการตรวจ (scraper.processing.images.check_images) และกรอกแหล่งที่มา/เว็บ/ช่างภาพใน checklist ครบ
- ครอปตรงกลาง 1:1 → ด้านยาวไม่เกิน 1200px → WebP q85 → Cloudinary folder kinrai/recipes, public_id recipe_{id}
  (อัปโหลดซ้ำ = ทับรูปเดิมของเมนูนั้น); ไม่แตะ kinrai/avatars
- recipe_images/manifest.csv: id, source_file, public_id, secure_url, sha256, uploaded_at — รูปเดิม (sha256 เท่าเดิม) ไม่อัปโหลดซ้ำ;
  เปลี่ยนแค่เครดิตใน checklist → แก้ DB อย่างเดียว
- ค่าเริ่มต้น = dry-run (แสดงแผน ไม่อัปโหลด ไม่เขียน DB); --commit = เช็กการใช้งาน Cloudinary (เกิน --max-usage% → หยุด)
  → pg_dump ตาราง recipe ไป database/backup/ → อัปโหลด → เขียน DB (transaction เดียว) → manifest
- ค่าเชื่อมต่อ DB / Cloudinary อ่านจาก backend/.env; ไม่เรียก aroifin.com
- --remove <id> … = ลบรูปของเมนูนั้นออกจาก Cloudinary + DB (cdn_image_url/image_credit = NULL) + manifest (dry-run เหมือนกัน)

    python -m scraper.processing.load.recipe_images                      # dry-run
    python -m scraper.processing.load.recipe_images --commit --limit 50  # อัปโหลดจริงทีละ 50 รูป
"""
from __future__ import annotations

import argparse
import csv
import hashlib
import io
import json
import subprocess
import sys
import time
from dataclasses import dataclass, field
from datetime import datetime, timezone
from pathlib import Path

from scraper.processing.images import common

FOLDER = "kinrai/recipes"
MAX_SIDE = 1200
WEBP_QUALITY = 85
MANIFEST_FIELDS = ["id", "source_file", "public_id", "secure_url", "sha256", "uploaded_at"]


# --- รูป ------------------------------------------------------------------------------------------

def prepare(path: Path) -> tuple[bytes, tuple[int, int]]:
    """ครอปตรงกลาง 1:1 (สัดส่วนที่หน้าเว็บใช้: รูปหลัก/จานเป็นวงกลม, การ์ด object-fit:cover) → ≤ 1200px → WebP q85"""
    from PIL import Image, ImageOps

    with Image.open(path) as im:
        im = ImageOps.exif_transpose(im).convert("RGB")
        w, h = im.size
        s = min(w, h)
        im = im.crop(((w - s) // 2, (h - s) // 2, (w - s) // 2 + s, (h - s) // 2 + s))
        if s > MAX_SIDE:
            im = im.resize((MAX_SIDE, MAX_SIDE), Image.LANCZOS)
        buf = io.BytesIO()
        im.save(buf, "WEBP", quality=WEBP_QUALITY, method=6)
        return buf.getvalue(), im.size


# --- Cloudinary -----------------------------------------------------------------------------------

class Cloudinary:
    """Upload API แบบ signed (requests) — ใช้ public_id ใต้ kinrai/recipes เท่านั้น"""

    def __init__(self, creds: common.CloudinaryCreds):
        import requests

        self.c = creds
        self.http = requests.Session()
        self.base = f"https://api.cloudinary.com/v1_1/{creds.cloud_name}"

    def _signed(self, params: dict) -> dict:
        params = {k: v for k, v in params.items() if v is not None}
        params["timestamp"] = int(time.time())
        to_sign = "&".join(f"{k}={str(v).lower() if isinstance(v, bool) else v}" for k, v in sorted(params.items()))
        params["signature"] = hashlib.sha1((to_sign + self.c.api_secret).encode()).hexdigest()
        params["api_key"] = self.c.api_key
        return {k: (str(v).lower() if isinstance(v, bool) else v) for k, v in params.items()}

    def upload(self, data: bytes, menu_id: str) -> dict:
        params = self._signed({"folder": FOLDER, "public_id": f"recipe_{menu_id}", "overwrite": True, "invalidate": True})
        r = self.http.post(f"{self.base}/image/upload", data=params, files={"file": (f"recipe_{menu_id}.webp", data, "image/webp")},
                           timeout=120)
        if r.status_code != 200:
            raise RuntimeError(f"upload HTTP {r.status_code}: {r.text[:200]}")
        res = r.json()
        if not str(res.get("public_id", "")).startswith(FOLDER + "/"):
            raise RuntimeError(f"public_id ไม่อยู่ใต้ {FOLDER}: {res.get('public_id')}")
        return res

    def destroy(self, public_id: str) -> str:
        if not public_id.startswith(FOLDER + "/"):
            raise ValueError(f"ลบได้เฉพาะ {FOLDER}/ — ได้ {public_id}")
        r = self.http.post(f"{self.base}/image/destroy", data=self._signed({"public_id": public_id, "invalidate": True}), timeout=60)
        r.raise_for_status()
        return r.json().get("result", "")

    def usage(self) -> dict:
        r = self.http.get(f"{self.base}/usage", auth=(self.c.api_key, self.c.api_secret), timeout=30)
        r.raise_for_status()
        return r.json()


def usage_after(usage: dict, add_bytes: int) -> tuple[float, str]:
    """% ของแพ็กเกจหลังอัปโหลด (โดยประมาณ): แพ็กเกจแบบ credits (ฟรี) คิด 1 credit = 1GB พื้นที่; แบบแยกโควตาคิดจาก storage"""
    gb = add_bytes / 1e9
    credits = usage.get("credits") or {}
    if credits.get("limit"):
        now = float(credits.get("used_percent") or 0)
        return now + gb / float(credits["limit"]) * 100, f"credits {credits.get('usage')}/{credits['limit']} ({now:.1f}%)"
    storage = usage.get("storage") or {}
    if storage.get("limit"):
        now = float(storage.get("used_percent") or 0)
        return now + add_bytes / float(storage["limit"]) * 100, f"storage {storage.get('usage')}/{storage['limit']} bytes ({now:.1f}%)"
    raise RuntimeError("อ่านโควตาแพ็กเกจจาก Cloudinary usage API ไม่ได้")


# --- DB (ผ่าน psql ใน container — ดู common.psql) ----------------------------------------------------

class Db:
    def has_columns(self) -> bool:
        return len(common.query("""SELECT column_name FROM information_schema.columns
                                   WHERE table_name = 'recipe' AND column_name IN ('cdn_image_url', 'image_credit')""")) == 2

    def current(self, ids: list[str]) -> dict[str, dict]:
        if not ids:
            return {}
        arr = ",".join(common.lit(i) for i in ids)
        rows = common.query(f"SELECT menu_id::text AS id, cdn_image_url, image_credit::text AS credit FROM recipe "
                            f"WHERE menu_id IN ({arr})")
        return {r["id"]: {"url": r["cdn_image_url"] or None, "credit": json.loads(r["credit"]) if r["credit"] else None}
                for r in rows}

    def apply(self, updates: dict[str, tuple[str, dict]]) -> int:
        """{id: (secure_url, credit)} ใน transaction เดียว → จำนวนแถวที่เปลี่ยน"""
        if not updates:
            return 0
        values = ",\n".join(f"({common.lit(i)}::uuid, {common.lit(u)}, {common.lit(json.dumps(c, ensure_ascii=False))}::jsonb)"
                            for i, (u, c) in updates.items())
        out = common.psql(f"BEGIN;\nUPDATE recipe r SET cdn_image_url = v.url, image_credit = v.credit\n"
                          f"FROM (VALUES {values}) AS v(id, url, credit) WHERE r.menu_id = v.id RETURNING r.menu_id;\nCOMMIT;\n")
        return len([x for x in out.splitlines() if x.strip()])

    def clear(self, ids: list[str]) -> int:
        if not ids:
            return 0
        arr = ",".join(common.lit(i) for i in ids)
        out = common.psql(f"BEGIN;\nUPDATE recipe SET cdn_image_url = NULL, image_credit = NULL WHERE menu_id IN ({arr}) "
                          f"AND (cdn_image_url IS NOT NULL OR image_credit IS NOT NULL) RETURNING menu_id;\nCOMMIT;\n")
        return len([x for x in out.splitlines() if x.strip()])


def pg_dump(label: str) -> Path:
    """สำรองตาราง recipe (custom format) ก่อนเขียน DB → database/backup/ (local, ไม่เข้า git)"""
    user, db = common.db_target()
    common.BACKUP_DIR.mkdir(parents=True, exist_ok=True)
    out = common.BACKUP_DIR / f"mealrec_before_recipe_images_{label}_{datetime.now():%Y-%m-%d_%H%M%S}.dump"
    with open(out, "wb") as f:
        r = subprocess.run(["docker", "exec", common.PG_CONTAINER, "pg_dump", "-U", user, "-d", db, "-Fc", "-t", "recipe"],
                           stdout=f, stderr=subprocess.PIPE)
    if r.returncode or out.stat().st_size == 0:
        raise SystemExit(f"pg_dump ล้ม — ไม่เขียน DB: {r.stderr.decode(errors='replace')[:300]}")
    return out


# --- manifest -------------------------------------------------------------------------------------

def read_manifest(path: Path = common.MANIFEST) -> dict[str, dict]:
    if not path.exists():
        return {}
    with open(path, encoding="utf-8", newline="") as f:
        return {row["id"]: row for row in csv.DictReader(f)}


def write_manifest(rows: dict[str, dict], path: Path = common.MANIFEST) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(".tmp")
    with open(tmp, "w", encoding="utf-8", newline="") as f:
        w = csv.DictWriter(f, fieldnames=MANIFEST_FIELDS)
        w.writeheader()
        for mid in sorted(rows):
            w.writerow({k: rows[mid].get(k, "") for k in MANIFEST_FIELDS})
    tmp.replace(path)


# --- แผน + รัน -----------------------------------------------------------------------------------

@dataclass
class Plan:
    upload: list[str] = field(default_factory=list)        # รูปใหม่ / รูปเปลี่ยน / DB ยังไม่มี url
    credit: list[str] = field(default_factory=list)        # รูปเดิม แต่เครดิตใน checklist เปลี่ยน → แก้ DB อย่างเดียว
    skip: list[str] = field(default_factory=list)          # อัปโหลดแล้ว ไม่เปลี่ยน
    sha: dict[str, str] = field(default_factory=dict)


def make_plan(report, manifest: dict[str, dict], current: dict[str, dict]) -> Plan:
    plan = Plan()
    for mid in sorted(report.ready):
        f = report.ok[mid]
        sha = common.sha256_file(f.path)
        plan.sha[mid] = sha
        m = manifest.get(mid)
        db = current.get(mid) or {}
        if not m or m.get("sha256") != sha or not db.get("url") or db.get("url") != m.get("secure_url"):
            plan.upload.append(mid)
        elif db.get("credit") != report.ready[mid]:
            plan.credit.append(mid)
        else:
            plan.skip.append(mid)
    return plan


def run(commit: bool, limit: int | None = None, max_usage: float = 70.0, *, client=None, db: Db | None = None,
        dumper=pg_dump, report=None, rows: dict | None = None, manifest_path: Path = common.MANIFEST, out=print) -> int:
    from scraper.processing.images import check_images

    db = db or Db()
    rows = common.read_checklist() if rows is None else rows
    report = report or check_images.inspect(checklist=rows)
    if not db.has_columns():
        out("ยังไม่มีคอลัมน์ recipe.cdn_image_url / image_credit — เปิด backend ให้ Flyway apply V18 ก่อน")
        return 2
    manifest = read_manifest(manifest_path)
    current = db.current(sorted(report.ready))
    plan = make_plan(report, manifest, current)
    todo = plan.upload[:limit] if limit else plan.upload
    left = len(plan.upload) - len(todo)
    name = lambda mid: (rows.get(mid) or {}).get("short", "")   # noqa: E731

    out(f"{'COMMIT' if commit else 'DRY-RUN'} · รูปพร้อมอัปโหลด {len(report.ready)} · อัปโหลด {len(todo)}"
        f"{f' (เหลือรอบหน้า {left})' if left else ''} · แก้เครดิตอย่างเดียว {len(plan.credit)} · ไม่เปลี่ยน (ข้าม) {len(plan.skip)}")
    if report.problems or report.missing_credit:
        out(f"  (ไม่รวม: ไฟล์มีปัญหา {report.problems}, ยังไม่กรอกแหล่งที่มา {len(report.missing_credit)} — ดู check_images)")
    prepared: dict[str, bytes] = {}
    for mid in todo:
        data, size = prepare(report.ok[mid].path)
        prepared[mid] = data
        out(f"  อัปโหลด {mid} {name(mid)} ← {report.ok[mid].path.name} → {size[0]}×{size[1]} WebP {len(data) / 1024:.0f}KB")
    for mid in plan.credit:
        out(f"  แก้เครดิต {mid} {name(mid)}")
    if not commit:
        out("dry-run: ไม่ได้อัปโหลด/เขียน DB/แก้ manifest — ใส่ --commit เพื่อทำจริง")
        return 0
    if not todo and not plan.credit:
        out("ไม่มีอะไรต้องทำ")
        return 0

    client = client or Cloudinary(common.cloudinary_creds())
    if todo:
        pct, detail = usage_after(client.usage(), sum(len(b) for b in prepared.values()))
        out(f"Cloudinary: {detail} → หลังอัปโหลดประมาณ {pct:.1f}%")
        if pct > max_usage:
            out(f"หยุด: จะเกิน {max_usage:.0f}% ของแพ็กเกจ — ไม่ได้อัปโหลด/เขียน DB")
            return 3
    backup = dumper("upload")
    out(f"pg_dump → {backup}")

    updates: dict[str, tuple[str, dict]] = {}
    uploaded: dict[str, dict] = {}
    failed = 0
    for mid in todo:
        try:
            res = client.upload(prepared[mid], mid)
            uploaded[mid] = res
            updates[mid] = (res["secure_url"], report.ready[mid])
        except Exception as exc:  # noqa: BLE001 — รูปนี้ล้ม ข้ามไป รอบหน้าลองใหม่
            failed += 1
            out(f"  อัปโหลดไม่สำเร็จ {mid}: {exc}")
    for mid in plan.credit:
        updates[mid] = (current[mid]["url"], report.ready[mid])
    changed = db.apply(updates)
    now = datetime.now(timezone.utc).isoformat(timespec="seconds")
    for mid, res in uploaded.items():
        manifest[mid] = {"id": mid, "source_file": report.ok[mid].path.name, "public_id": res["public_id"],
                         "secure_url": res["secure_url"], "sha256": plan.sha[mid], "uploaded_at": now}
    write_manifest(manifest, manifest_path)
    out(f"เสร็จ: อัปโหลด {len(uploaded)} รูป, ล้ม {failed}, แก้เครดิต {len(plan.credit)} · DB แถวที่เปลี่ยน {changed}")
    return 1 if failed else 0


def remove(ids: list[str], commit: bool, *, client=None, db: Db | None = None, dumper=pg_dump,
           manifest_path: Path = common.MANIFEST, out=print) -> int:
    db = db or Db()
    ids = [i.strip().lower() for i in ids]
    bad = [i for i in ids if not common.UUID_RE.match(i)]
    if bad:
        out(f"id ไม่ถูกต้อง: {bad}")
        return 2
    manifest = read_manifest(manifest_path)
    for mid in ids:
        pid = (manifest.get(mid) or {}).get("public_id") or f"{FOLDER}/recipe_{mid}"
        out(f"{'ลบ' if commit else 'จะลบ'} {mid}: Cloudinary {pid} + DB cdn_image_url/image_credit + manifest")
    if not commit:
        out("dry-run: ไม่ได้ลบอะไร — ใส่ --commit เพื่อทำจริง")
        return 0
    client = client or Cloudinary(common.cloudinary_creds())
    out(f"pg_dump → {dumper('remove')}")
    for mid in ids:
        pid = (manifest.get(mid) or {}).get("public_id") or f"{FOLDER}/recipe_{mid}"
        out(f"  Cloudinary destroy {pid}: {client.destroy(pid)}")
        manifest.pop(mid, None)
    changed = db.clear(ids)
    write_manifest(manifest, manifest_path)
    out(f"เสร็จ: DB แถวที่เปลี่ยน {changed}")
    return 0


def main(argv: list[str] | None = None) -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--commit", action="store_true", help="อัปโหลด/เขียน DB จริง (ไม่ใส่ = dry-run)")
    ap.add_argument("--limit", type=int, help="อัปโหลดไม่เกิน N รูปในรอบนี้")
    ap.add_argument("--max-usage", type=float, default=70.0, help="หยุดถ้าการใช้งาน Cloudinary หลังอัปโหลดเกินกี่ %% (default 70)")
    ap.add_argument("--remove", nargs="+", metavar="ID", help="ลบรูปของเมนูเหล่านี้ (Cloudinary + DB + manifest)")
    args = ap.parse_args(argv)
    if args.remove:
        sys.exit(remove(args.remove, args.commit))
    sys.exit(run(args.commit, args.limit, args.max_usage))


if __name__ == "__main__":
    main()
