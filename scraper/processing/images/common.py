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
RESOURCES = REPO / "backend" / "src" / "main" / "resources"
SUSPECTS = RESOURCES / "recipe-quality" / "suspect-recipes.txt"
# เมนูที่ไม่ใช่มื้ออาหาร — ไม่แนะนำ จึงไม่ต้องหารูป (สวิตช์ app.non-meal.exclude ใน application.yml ตัวเดียวกับ backend)
NON_MEAL = RESOURCES / "recipe-quality" / "non-meal-recipes.txt"
APP_YML = RESOURCES / "application.yml"
HIDDEN_SHEET = "เมนูที่ไม่แนะนำ"     # ชีตที่ 2 ของ checklist: เมนูที่ไม่ใช่มื้ออาหาร (ค่าที่กรอกไว้เก็บต่อ ไม่นับ/ไม่อัปโหลด)
BACKUP_DIR = REPO / "database" / "backup"

IMAGE_EXTS = (".jpg", ".jpeg", ".png", ".webp")
MIN_SIDE = 400                    # ด้านสั้นต่ำกว่านี้ = เล็กเกิน
MAX_BYTES = 15 * 1024 * 1024      # ไฟล์ใหญ่เกิน 15MB
# ช่อง "เว็บ / เครื่องมือ AI" มี 3 แบบ:
# 1) เว็บรูปฟรีที่มีใบอนุญาตของตัวเอง (Unsplash/Pixabay/Pexels License) — ต้องมีลิงก์หน้ารูป + ชื่อช่างภาพ, ไม่ต้องกรอกใบอนุญาต
SITES = ("Pexels", "Unsplash", "Pixabay")
# 2) เครื่องมือ AI ที่รู้จัก (เทียบชื่อแบบไม่สนตัวพิมพ์/ช่องว่าง, ขึ้นต้นด้วยชื่อนี้ก็นับ เช่น "Gemini (Imagen)") — กรอกแค่ชื่อเครื่องมือ
AI_TOOLS = ("Microsoft Designer", "Canva", "Gemini", "ChatGPT", "Adobe Firefly", "DALL-E", "DALL·E", "Midjourney",
            "Copilot", "Bing Image Creator", "Ideogram", "Leonardo", "Stable Diffusion", "Imagen", "Flux", "Grok")
# 3) เว็บที่ใบอนุญาตกำหนดข้อความเครดิตเอง (Freepik License) — ต้องมีลิงก์หน้ารูป + ชื่อช่างภาพ, ไม่ต้องกรอกใบอนุญาต;
#    เครดิตบนเว็บ "designed by {ชื่อ} - {โดเมน}" ลิงก์ไปหน้าแรกของเว็บ (ตามใบอนุญาต PDF ใน recipe_images/licenses/)
DESIGNED_BY_SITES = {"magnific": ("Magnific.com", "https://www.magnific.com"),
                     "freepik": ("Freepik.com", "https://www.freepik.com")}
# 4) ชื่ออื่นทั้งหมด = เว็บรูปอื่น — ต้องมีลิงก์หน้ารูป + ใบอนุญาต; ชื่อช่างภาพบังคับเมื่อใบอนุญาตต้องให้เครดิต (CC BY, CC BY-SA)
OTHER_SITES = ("Magnific", "Freepik", "PxHere", "Flickr", "Wikimedia Commons")        # ตัวเลือกใน dropdown (พิมพ์ชื่อเว็บอื่นได้)
LICENSES = ("CC0", "CC BY", "CC BY-SA", "Public Domain")        # ตัวเลือกใน dropdown (พิมพ์อย่างอื่นได้ แต่สคริปต์ตรวจจะเตือน)
# CC BY / CC BY-SA ที่ลิงก์หน้าใบอนุญาตได้ — ตรงกับ RecipeQueryService.licenseUrl ของ backend
CC_BY_VERSION = re.compile(r"^CC BY(-SA)? (1\.0|2\.0|2\.5|3\.0|4\.0)( (unported|[a-z]{2,3}))?$", re.I)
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
    ("license", "ใบอนุญาต (เฉพาะเว็บอื่น เช่น PxHere, Flickr)", 20),
    ("photographer", "ชื่อช่างภาพ (เฉพาะรูปจากเว็บ)", 26),
    ("note", "หมายเหตุ", 30),
]
HEADERS = {key: title for key, title, _ in COLUMNS}
# หัวตารางรุ่นก่อน (checklist ที่สร้างก่อนรองรับรูป AI) — อ่านได้ ค่าที่กรอกไว้ไม่หาย
OLD_HEADERS = {"แหล่งที่มา (ลิงก์หน้ารูป)": "source", "เว็บ": "site", "ชื่อช่างภาพ": "photographer",
               "ใบอนุญาต (เว็บอื่นนอกจาก Pexels/Unsplash/Pixabay)": "license"}
# คอลัมน์ที่เจ้าของกรอก/แก้เอง — สร้าง checklist ใหม่แล้วค่าเดิมต้องอยู่ครบ
USER_KEYS = ("query", "source", "site", "license", "photographer", "note")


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
    return _id_list(path)


def non_meal_enabled(path: Path = APP_YML) -> bool:
    """app.non-meal.exclude ใน application.yml ของ backend (ไม่มีหัวข้อ/อ่านไม่ได้ → False)"""
    if not path.exists():
        return False
    indent = None
    for line in path.read_text(encoding="utf-8").splitlines():
        body = line.split("#", 1)[0].rstrip()
        if not body.strip():
            continue
        depth = len(body) - len(body.lstrip())
        if indent is None:
            if body.strip() == "non-meal:":
                indent = depth
        elif depth <= indent:
            return False                       # จบหัวข้อ non-meal แล้วไม่เจอ exclude
        elif body.strip().startswith("exclude:"):
            return body.split(":", 1)[1].strip().lower() == "true"
    return False


def admin_settings() -> dict:
    """ค่าตั้งที่แอดมินแก้ในหน้า /admin/settings (ตาราง app_setting ของ backend, V21): {key: ค่า JSON}.
    ยังไม่มีตาราง / ต่อ DB ไม่ได้ → {} (ใช้ค่าจาก application.yml)"""
    try:
        if psql("SELECT to_regclass('public.app_setting') IS NOT NULL").strip() != "t":
            return {}
        rows = query("SELECT key, value::text AS value FROM app_setting")
    except Exception:  # noqa: BLE001 — DB ไม่ขึ้นก็ยังใช้เครื่องมือรูปได้
        return {}
    import json as _json
    return {r["key"]: _json.loads(r["value"]) for r in rows}


def non_meal_categories(path: Path = NON_MEAL) -> dict[str, str]:
    """{menu_id: ประเภท} จาก non-meal-recipes.txt — หัวกลุ่ม "# --- ประเภท (n)" หรือ comment ท้ายบรรทัด "# ประเภท — ชื่อ"
    (กฎเดียวกับ backend RecipeIdList.readCategories)"""
    out: dict[str, str] = {}
    if not path.exists():
        return out
    section = None
    for line in path.read_text(encoding="utf-8").splitlines():
        head = _section_name(line)
        if head:
            section = head
            continue
        token = line.split("#", 1)[0].strip()
        if not token:
            continue
        out[token.lower()] = _inline_category(line) or section or "อื่น ๆ"
    return out


def _section_name(line: str) -> str | None:
    """หัวกลุ่ม "# --- ค็อกเทล (14)" → "ค็อกเทล" (แยกด้วยสตริง ไม่ใช้ regex — เหมือน RecipeIdList.section)"""
    t = line.strip()
    if not t.startswith("#"):
        return None
    t = t[1:].strip()
    if not t.startswith("---"):
        return None
    t = t[3:].strip()
    open_at = t.rfind("(")
    if not t.endswith(")") or open_at < 0 or not t[open_at + 1:-1].isdigit():
        return None
    return t[:open_at].strip() or None


def _inline_category(line: str) -> str | None:
    """comment ท้าย id "# ค็อกเทล — วิธีทำ ..." → "ค็อกเทล"; ไม่มี → None"""
    if "#" not in line:
        return None
    comment = line.split("#", 1)[1]
    if "—" not in comment:
        return None
    name = comment.split("—", 1)[0].strip()
    return None if not name or "#" in name else name


def non_meal_ids(path: Path = NON_MEAL, yml: Path = APP_YML, settings: dict | None = None) -> set[str]:
    """menu_id ของเมนูที่ไม่ใช่มื้ออาหารที่ซ่อนอยู่ตอนนี้: สวิตช์ + ประเภทจากหน้าตั้งค่าแอดมิน (app_setting) ถ้ามี
    ไม่งั้น app.non-meal.exclude ใน application.yml (ทุกประเภท); ปิด → ว่าง.
    ใช้ไฟล์ค่าเริ่มต้นเท่านั้นที่อ่าน DB (เทสต์ที่ส่ง path เองไม่แตะ DB)"""
    if settings is None:
        settings = admin_settings() if path == NON_MEAL and yml == APP_YML else {}
    enabled = settings.get("non-meal.exclude")
    if not (enabled if isinstance(enabled, bool) else non_meal_enabled(yml)):
        return set()
    cats = settings.get("non-meal.categories")
    if not isinstance(cats, list):
        return _id_list(path)
    return {mid for mid, cat in non_meal_categories(path).items() if cat in cats}


def admin_overrides() -> dict[str, dict]:
    """ชั้นทับของแอดมิน (ตาราง recipe_override ของ backend, V20 — หน้า /admin/menus):
    {id: {"visibility": "HIDDEN" | "SHOWN" | "", "short_name": str, "admin_image": bool}}.
    อ่านอย่างเดียว; ยังไม่มีตาราง / ต่อ DB ไม่ได้ → {} (ใช้รายการจากไฟล์อย่างเดียว)"""
    try:
        if psql("SELECT to_regclass('public.recipe_override') IS NOT NULL").strip() != "t":
            return {}
        rows = query("SELECT menu_id::text AS id, coalesce(visibility, '') AS visibility, coalesce(short_name, '') AS short_name,"
                     " (cdn_image_url IS NOT NULL)::text AS admin_image FROM recipe_override")
    except Exception:  # noqa: BLE001 — DB ไม่ขึ้นก็ยังใช้เครื่องมือรูปได้ (รายการจากไฟล์)
        return {}
    return {r["id"].lower(): {"visibility": r["visibility"], "short_name": r["short_name"],
                              "admin_image": r["admin_image"] == "true"} for r in rows}


def _ids_with(ov: dict[str, dict], key: str, value) -> set[str]:
    return {mid for mid, o in ov.items() if o.get(key) == value}


def admin_hidden_ids(ov: dict[str, dict] | None = None) -> set[str]:
    """แอดมินซ่อน (HIDDEN) — ซ่อนจากการแนะนำทุกจุด ไม่ต้องหารูป"""
    return _ids_with(admin_overrides() if ov is None else ov, "visibility", "HIDDEN")


def admin_shown_ids(ov: dict[str, dict] | None = None) -> set[str]:
    """แอดมินเปิดทับ (SHOWN) — แสดงแม้อยู่ในรายการซ่อน/ไม่ใช่มื้ออาหาร จึงต้องมีรูป"""
    return _ids_with(admin_overrides() if ov is None else ov, "visibility", "SHOWN")


def admin_image_ids(ov: dict[str, dict] | None = None) -> set[str]:
    """เมนูที่แอดมินเปลี่ยนรูปผ่านหน้าเว็บแล้ว — สคริปต์ไม่อัปโหลดทับ (ย้อนรูปในหน้าแอดมินก่อนถ้าจะใช้รูปจากเครื่อง)"""
    return _ids_with(admin_overrides() if ov is None else ov, "admin_image", True)


def hidden_ids() -> set[str]:
    """เมนูที่ไม่ต้องหารูป/ไม่อัปโหลด = (รายการซ่อน + เมนูที่ไม่ใช่มื้ออาหาร − ที่แอดมินเปิดทับ) + ที่แอดมินซ่อน
    (ตัวกรองเดียวกับการแนะนำของ backend: RecommendableRecipes)"""
    ov = admin_overrides()
    return ((suspect_ids() | non_meal_ids()) - admin_shown_ids(ov)) | admin_hidden_ids(ov)


def _id_list(path: Path) -> set[str]:
    out: set[str] = set()
    if path.exists():
        for line in path.read_text(encoding="utf-8").splitlines():
            token = line.split("#", 1)[0].strip()
            if token:
                out.add(token.lower())
    return out


# --- checklist --------------------------------------------------------------------------------------

def read_checklist(path: Path = CHECKLIST) -> dict[str, dict]:
    """{id: {key: value}} จาก checklist.xlsx ทุกชีต (อ่านตามหัวตาราง ไม่สนลำดับคอลัมน์; id ซ้ำ → ชีตแรกชนะ); ไม่มีไฟล์ → {}"""
    if not path.exists():
        return {}
    from openpyxl import load_workbook

    wb = load_workbook(path, read_only=True, data_only=True)
    by_title = {**OLD_HEADERS, **{title: key for key, title, _ in COLUMNS}}
    out: dict[str, dict] = {}
    for ws in wb.worksheets:
        rows = ws.iter_rows(values_only=True)
        header = next(rows, None) or ()
        keys = [by_title.get(str(h).strip()) if h is not None else None for h in header]
        for row in rows:
            rec = {k: (row[i] if i < len(row) else None) for i, k in enumerate(keys) if k}
            mid = str(rec.get("id") or "").strip().lower()
            if UUID_RE.match(mid) and mid not in out:
                out[mid] = {k: ("" if v is None else str(v).strip()) for k, v in rec.items()}
    wb.close()
    return out


def _norm(v: str) -> str:
    return " ".join((v or "").split()).lower()


def stock_site(row: dict) -> str | None:
    """ชื่อเว็บรูปฟรี (มีใบอนุญาตของตัวเอง) แบบตัวสะกดมาตรฐาน — ไม่ใช่ → None"""
    v = _norm(row.get("site", ""))
    return next((s for s in SITES if s.lower() == v), None)


def is_ai_tool(site: str) -> bool:
    v = _norm(site)
    return bool(v) and any(v == t.lower() or v.startswith(t.lower() + " ") or v.startswith(t.lower() + "(") for t in AI_TOOLS)


def designed_by_site(row: dict) -> tuple[str, str] | None:
    """(โดเมนในเครดิต, ลิงก์หน้าแรก) ของ Magnific / Freepik (พิมพ์ .com ต่อท้ายก็ได้) — ไม่ใช่ → None"""
    return DESIGNED_BY_SITES.get(_norm(row.get("site", "")).removeprefix("www.").removesuffix(".com"))


def site_kind(row: dict) -> str:
    """'' (ยังไม่กรอก) | 'stock' (Pexels/Unsplash/Pixabay) | 'designed-by' (Magnific/Freepik) | 'ai' (เครื่องมือ AI ที่รู้จัก)
    | 'web' (เว็บรูปอื่น)"""
    site = (row.get("site") or "").strip()
    if not site:
        return ""
    if stock_site(row):
        return "stock"
    if designed_by_site(row):
        return "designed-by"
    return "ai" if is_ai_tool(site) else "web"


def license_of(row: dict) -> str:
    """ใบอนุญาตแบบตัวสะกดมาตรฐานถ้าตรงตัวเลือก (cc by-sa 4.0 → CC BY-SA 4.0 คงเลขรุ่นไว้) ไม่งั้นตามที่กรอก"""
    raw = " ".join((row.get("license") or "").split())
    up = raw.upper().replace("PUBLIC DOMAIN", "Public Domain")
    return up if up.startswith(("CC", "Public Domain")) else raw


def license_needs_name(lic: str) -> bool:
    """CC BY / CC BY-SA (และรุ่นที่มี BY) ต้องให้เครดิตผู้สร้าง"""
    return "BY" in lic.upper().replace("-", " ").split()


def license_warning(lic: str) -> str | None:
    """เตือน: ไม่ได้กรอก / ห้ามใช้เชิงพาณิชย์ (NC) / ห้ามดัดแปลง (ND — เราครอปและย่อรูป)"""
    if not lic:
        return "ไม่ได้กรอกใบอนุญาต"
    parts = lic.upper().replace("-", " ").split()
    found = [why for flag, why in (("NC", "NC ห้ามใช้เชิงพาณิชย์"), ("ND", "ND ห้ามดัดแปลง (เราครอป/ย่อรูป)")) if flag in parts]
    if not found and license_needs_name(lic) and not CC_BY_VERSION.match(" ".join(lic.split())):
        # เครดิตบนเว็บลิงก์ไปหน้าใบอนุญาตตามเวอร์ชัน (backend RecipeQueryService.licenseUrl) — ไม่มีเวอร์ชัน = ไม่มีลิงก์
        found.append("ไม่ได้ระบุเวอร์ชัน (เช่น CC BY-SA 4.0) — ลิงก์ไปหน้าใบอนุญาตไม่ได้")
    return ", ".join(found) or None


def credit_of(row: dict) -> dict | None:
    """เครดิตจากแถว checklist (None = กรอกไม่ครบ ยังไม่อัปโหลด):
    - Pexels/Unsplash/Pixabay → {site, photographer, url} (ต้องมีลิงก์ http(s) + ชื่อช่างภาพ)
    - Magnific/Freepik → {site: โดเมน, photographer, url: หน้าแรกของเว็บ, page: ลิงก์หน้ารูป, style: designed-by}
      (หน้าเว็บแสดง "designed by {photographer} - {site}" ตามที่ใบอนุญาตกำหนด)
    - เครื่องมือ AI → {site: ชื่อเครื่องมือ, ai: true}
    - เว็บรูปอื่น → {site, url, license[, photographer]} (ต้องมีลิงก์ + ใบอนุญาต; ช่างภาพบังคับเมื่อใบอนุญาตมี BY)"""
    if missing_credit_fields(row):
        return None
    kind = site_kind(row)
    site = " ".join((row.get("site") or "").split())
    url = (row.get("source") or "").strip()
    who = (row.get("photographer") or "").strip()
    if kind == "ai":
        return {"site": site, "ai": True}
    if kind == "stock":
        return {"site": stock_site(row), "photographer": who, "url": url}
    if kind == "designed-by":
        domain, home = designed_by_site(row)
        return {"site": domain, "photographer": who, "url": home, "page": url, "style": "designed-by"}
    credit = {"site": site, "url": url, "license": license_of(row)}
    if who:
        credit["photographer"] = who
    return credit


def missing_credit_fields(row: dict | None) -> list[str]:
    if row is None:
        return ["แถวใน checklist"]
    kind = site_kind(row)
    if not kind:
        return [HEADERS["site"]]
    if kind == "ai":
        return []                                     # รูป AI: ชื่อเครื่องมืออย่างเดียวพอ
    out = []
    if not (row.get("source") or "").strip().startswith(("http://", "https://")):
        out.append(HEADERS["source"])
    if kind == "web" and not license_of(row):
        out.append(HEADERS["license"])
    need_name = kind in ("stock", "designed-by") or license_needs_name(license_of(row))
    if need_name and not (row.get("photographer") or "").strip():
        out.append(HEADERS["photographer"])
    return out


# --- ไฟล์รูป ---------------------------------------------------------------------------------------

def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()
