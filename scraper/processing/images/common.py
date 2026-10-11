"""ค่าร่วมของงานรูปเมนู: path, ค่าเชื่อมต่อจาก backend/.env, คอลัมน์ของ checklist.xlsx, การอ่านรูปใน incoming/.

ค่าเชื่อมต่อ DB (ชื่อ DB/ผู้ใช้) และ Cloudinary อ่านจาก backend/.env เสมอ (เจ้าของไม่ต้องตั้ง environment variable).
"""
from __future__ import annotations

import hashlib
import os
import re
from dataclasses import dataclass, field
from pathlib import Path
from urllib.parse import unquote, urlparse

REPO = Path(__file__).resolve().parents[3]
IMAGES_DIR = Path(os.environ.get("RECIPE_IMAGES_DIR", REPO / "recipe_images"))
INCOMING = IMAGES_DIR / "incoming"
CHECKLIST = IMAGES_DIR / "checklist.xlsx"
MANIFEST = IMAGES_DIR / "manifest.csv"
BACKEND_ENV = REPO / "backend" / ".env"
SUSPECTS = REPO / "backend" / "src" / "main" / "resources" / "recipe-quality" / "suspect-recipes.txt"
BACKUP_DIR = REPO / "database" / "backup"

IMAGE_EXTS = (".jpg", ".jpeg", ".png", ".webp")
MIN_SIDE = 400                    # ด้านสั้นต่ำกว่านี้ = เล็กเกิน
MAX_BYTES = 15 * 1024 * 1024      # ไฟล์ใหญ่เกิน 15MB
SITES = ("Pexels", "Unsplash", "Pixabay")
UUID_RE = re.compile(r"^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")

# คอลัมน์ของ checklist.xlsx (หัวตารางภาษาไทย) — (key, หัวตาราง, ความกว้าง)
COLUMNS = [
    ("no", "ลำดับ", 7),
    ("id", "id", 38),
    ("file", "ชื่อไฟล์ (คัดลอกไปตั้งชื่อรูป)", 42),
    ("short", "ชื่อสั้น", 24),
    ("full", "ชื่อเต็ม", 60),
    ("type", "ประเภท", 14),
    ("query", "คำค้นภาษาอังกฤษ", 34),
    ("likes", "ถูกใจ", 8),
    ("spins", "สุ่มได้", 8),
    ("source", "แหล่งที่มา (ลิงก์หน้ารูป)", 48),
    ("site", "เว็บ", 12),
    ("photographer", "ชื่อช่างภาพ", 24),
    ("note", "หมายเหตุ", 30),
]
HEADERS = {key: title for key, title, _ in COLUMNS}
# คอลัมน์ที่เจ้าของกรอก/แก้เอง — สร้าง checklist ใหม่แล้วค่าเดิมต้องอยู่ครบ
USER_KEYS = ("query", "source", "site", "photographer", "note")


# --- ค่าเชื่อมต่อ -----------------------------------------------------------------------------------

def backend_env(path: Path = BACKEND_ENV) -> dict[str, str]:
    out: dict[str, str] = {}
    if path.exists():
        for line in path.read_text(encoding="utf-8").splitlines():
            line = line.strip()
            if line and not line.startswith("#") and "=" in line:
                k, v = line.split("=", 1)
                out[k.strip()] = v.strip().strip('"').strip("'")
    return out


# psycopg2 ใช้ไม่ได้บนเครื่องนี้ (Windows Application Control บล็อก DLL ของ libpq) → คุย DB ผ่าน psql ใน container ของ docker-compose
PG_CONTAINER = os.environ.get("MEALREC_PG_CONTAINER", "mealrec-postgres")


def db_target() -> tuple[str, str]:
    """(user, database) จาก DB_URL / DB_USERNAME ใน backend/.env"""
    env = backend_env()
    m = re.match(r"jdbc:postgresql://[^/]+/([\w-]+)", env.get("DB_URL", ""))
    if not m or "DB_USERNAME" not in env:
        raise SystemExit("ไม่พบค่าเชื่อมต่อ DB: ตั้ง DB_URL / DB_USERNAME ใน backend/.env")
    return env["DB_USERNAME"], m.group(1)


def psql(sql: str) -> str:
    """รัน SQL ใน container (ON_ERROR_STOP) คืน stdout; ล้ม → RuntimeError"""
    import subprocess

    user, db = db_target()
    out = subprocess.run(["docker", "exec", "-i", PG_CONTAINER, "psql", "-U", user, "-d", db, "-X", "-q", "-v", "ON_ERROR_STOP=1",
                          "-tA"], input=sql, capture_output=True, text=True, encoding="utf-8")
    if out.returncode:
        raise RuntimeError(f"psql ล้ม: {out.stderr.strip()[:400]}")
    return out.stdout


def query(sql: str) -> list[dict]:
    """SELECT → list ของ dict (ผ่าน COPY … CSV HEADER — ค่าที่มี , / ขึ้นบรรทัด ถูกต้อง)"""
    import csv
    import io

    text = psql(f"COPY ({sql.strip().rstrip(';')}) TO STDOUT WITH CSV HEADER")
    return list(csv.DictReader(io.StringIO(text)))


def lit(value) -> str:
    """ค่าคงที่ SQL (standard_conforming_strings = on) — None → NULL"""
    if value is None:
        return "NULL"
    return "'" + str(value).replace("'", "''") + "'"


@dataclass(frozen=True)
class CloudinaryCreds:
    cloud_name: str
    api_key: str
    api_secret: str = field(repr=False)


def cloudinary_creds() -> CloudinaryCreds:
    """CLOUDINARY_URL=cloudinary://<api_key>:<api_secret>@<cloud_name> ใน backend/.env (ตัวเดียวกับรูปโปรไฟล์)"""
    url = os.environ.get("CLOUDINARY_URL") or backend_env().get("CLOUDINARY_URL", "")
    p = urlparse(url)
    if p.scheme != "cloudinary" or not (p.username and p.password and p.hostname):
        raise SystemExit("ไม่พบ CLOUDINARY_URL ใน backend/.env (รูปแบบ cloudinary://<api_key>:<api_secret>@<cloud_name>)")
    return CloudinaryCreds(p.hostname, unquote(p.username), unquote(p.password))


def suspect_ids(path: Path = SUSPECTS) -> set[str]:
    """menu_id ในรายการซ่อน (suspect-recipes.txt ของ backend)"""
    out: set[str] = set()
    if path.exists():
        for line in path.read_text(encoding="utf-8").splitlines():
            token = line.split("#", 1)[0].strip()
            if token:
                out.add(token.lower())
    return out


# --- checklist --------------------------------------------------------------------------------------

def read_checklist(path: Path = CHECKLIST) -> dict[str, dict]:
    """{id: {key: value}} จาก checklist.xlsx (อ่านตามหัวตาราง ไม่สนลำดับคอลัมน์); ไม่มีไฟล์ → {}"""
    if not path.exists():
        return {}
    from openpyxl import load_workbook

    wb = load_workbook(path, read_only=True, data_only=True)
    ws = wb.worksheets[0]
    rows = ws.iter_rows(values_only=True)
    header = next(rows, None) or ()
    by_title = {title: key for key, title, _ in COLUMNS}
    keys = [by_title.get(str(h).strip()) if h is not None else None for h in header]
    out: dict[str, dict] = {}
    for row in rows:
        rec = {k: (row[i] if i < len(row) else None) for i, k in enumerate(keys) if k}
        mid = str(rec.get("id") or "").strip().lower()
        if UUID_RE.match(mid):
            out[mid] = {k: ("" if v is None else str(v).strip()) for k, v in rec.items()}
    wb.close()
    return out


def credit_of(row: dict) -> dict | None:
    """เครดิตจากแถว checklist: {site, photographer, url} — กรอกไม่ครบ/ลิงก์ไม่ใช่ http(s)/เว็บไม่อยู่ในรายการ → None"""
    url = (row.get("source") or "").strip()
    site = next((s for s in SITES if s.lower() == (row.get("site") or "").strip().lower()), None)
    who = (row.get("photographer") or "").strip()
    if not (url.startswith(("http://", "https://")) and site and who):
        return None
    return {"site": site, "photographer": who, "url": url}


def missing_credit_fields(row: dict | None) -> list[str]:
    if row is None:
        return ["แถวใน checklist"]
    out = []
    if not (row.get("source") or "").strip().startswith(("http://", "https://")):
        out.append(HEADERS["source"])
    if (row.get("site") or "").strip().lower() not in {s.lower() for s in SITES}:
        out.append(HEADERS["site"])
    if not (row.get("photographer") or "").strip():
        out.append(HEADERS["photographer"])
    return out


# --- ไฟล์รูป ---------------------------------------------------------------------------------------

def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()
