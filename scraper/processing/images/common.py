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

# DB: โมดูลกลาง scraper.db (psql ผ่าน docker — psycopg2 ถูก Windows บล็อก); ชื่อเดิมคงไว้ให้สคริปต์ในแพ็กเกจนี้
from scraper.db import PG_CONTAINER, backend_env, lit, psql, query  # noqa: F401
from scraper.db import target as db_target  # noqa: F401

REPO = Path(__file__).resolve().parents[3]
IMAGES_DIR = Path(os.environ.get("RECIPE_IMAGES_DIR", REPO / "recipe_images"))
INCOMING = IMAGES_DIR / "incoming"
CHECKLIST = IMAGES_DIR / "checklist.xlsx"
MANIFEST = IMAGES_DIR / "manifest.csv"
SUSPECTS = REPO / "backend" / "src" / "main" / "resources" / "recipe-quality" / "suspect-recipes.txt"
BACKUP_DIR = REPO / "database" / "backup"

IMAGE_EXTS = (".jpg", ".jpeg", ".png", ".webp")
MIN_SIDE = 400                    # ด้านสั้นต่ำกว่านี้ = เล็กเกิน
MAX_BYTES = 15 * 1024 * 1024      # ไฟล์ใหญ่เกิน 15MB
SITES = ("Pexels", "Unsplash", "Pixabay")       # เว็บรูปฟรี: ต้องมีลิงก์หน้ารูป + ชื่อช่างภาพ
# ค่าอื่นในช่อง "เว็บ / เครื่องมือ AI" = ชื่อเครื่องมือที่สร้างรูปด้วย AI (ไม่ต้องมีลิงก์/ช่างภาพ) — รายการนี้แค่ตัวเลือกใน dropdown
AI_TOOLS = ("Microsoft Designer", "Canva", "Gemini", "ChatGPT", "Adobe Firefly")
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
    ("source", "แหล่งที่มา (ลิงก์หน้ารูป — เฉพาะรูปจากเว็บ)", 48),
    ("site", "เว็บ / เครื่องมือ AI", 22),
    ("photographer", "ชื่อช่างภาพ (เฉพาะรูปจากเว็บ)", 26),
    ("note", "หมายเหตุ", 30),
]
HEADERS = {key: title for key, title, _ in COLUMNS}
# หัวตารางรุ่นก่อน (checklist ที่สร้างก่อนรองรับรูป AI) — อ่านได้ ค่าที่กรอกไว้ไม่หาย
OLD_HEADERS = {"แหล่งที่มา (ลิงก์หน้ารูป)": "source", "เว็บ": "site", "ชื่อช่างภาพ": "photographer"}
# คอลัมน์ที่เจ้าของกรอก/แก้เอง — สร้าง checklist ใหม่แล้วค่าเดิมต้องอยู่ครบ
USER_KEYS = ("query", "source", "site", "photographer", "note")


# --- ค่าเชื่อมต่อ -----------------------------------------------------------------------------------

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
    by_title = {**OLD_HEADERS, **{title: key for key, title, _ in COLUMNS}}
    keys = [by_title.get(str(h).strip()) if h is not None else None for h in header]
    out: dict[str, dict] = {}
    for row in rows:
        rec = {k: (row[i] if i < len(row) else None) for i, k in enumerate(keys) if k}
        mid = str(rec.get("id") or "").strip().lower()
        if UUID_RE.match(mid):
            out[mid] = {k: ("" if v is None else str(v).strip()) for k, v in rec.items()}
    wb.close()
    return out


def stock_site(row: dict) -> str | None:
    """ชื่อเว็บรูปฟรีแบบตัวสะกดมาตรฐาน — ไม่ใช่เว็บรูปฟรี → None"""
    v = (row.get("site") or "").strip().lower()
    return next((s for s in SITES if s.lower() == v), None)


def credit_of(row: dict) -> dict | None:
    """เครดิตจากแถว checklist:
    - เว็บรูปฟรี → {site, photographer, url} (ต้องมีลิงก์ http(s) + ชื่อช่างภาพ)
    - ค่าอื่นในช่องเว็บ = รูปสร้างด้วย AI → {site: ชื่อเครื่องมือ, ai: true} (ไม่ต้องมีลิงก์/ช่างภาพ)
    - ไม่กรอกเว็บ / กรอกไม่ครบ → None"""
    site = (row.get("site") or "").strip()
    if not site:
        return None
    stock = stock_site(row)
    if not stock:
        return {"site": " ".join(site.split()), "ai": True}
    url = (row.get("source") or "").strip()
    who = (row.get("photographer") or "").strip()
    if not (url.startswith(("http://", "https://")) and who):
        return None
    return {"site": stock, "photographer": who, "url": url}


def missing_credit_fields(row: dict | None) -> list[str]:
    if row is None:
        return ["แถวใน checklist"]
    if not (row.get("site") or "").strip():
        return [HEADERS["site"]]
    if not stock_site(row):
        return []                                     # รูป AI: ชื่อเครื่องมืออย่างเดียวพอ
    out = []
    if not (row.get("source") or "").strip().startswith(("http://", "https://")):
        out.append(HEADERS["source"])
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
