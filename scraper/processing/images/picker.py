"""เครื่องมือเลือกรูปเมนูจาก Unsplash + Pixabay — หน้าเว็บในเครื่อง ทีละเมนูตามลำดับใน checklist.

    python -m scraper.processing.images.picker            # เปิด http://127.0.0.1:8770 ในเบราว์เซอร์
    python -m scraper.processing.images.picker --port 8771 --no-browser

- ข้ามเมนูที่มีรูปใน recipe_images/incoming/ แล้ว หรือหมายเหตุมีคำว่า "ข้าม" หรืออยู่ในรายการซ่อนของ backend
- รูปที่เมนูอื่นใช้แล้ว (ลิงก์หน้ารูปตรงกับ checklist) มีป้าย "ใช้แล้วกับ …" + จางลง (ยังเลือกได้); เมนูที่ชื่อสั้นซ้ำ
  (ยกเว้น SEPARATE_SHORT_NAMES) มีปุ่ม "ใช้รูปนี้กับเมนูชื่อเดียวกันด้วย" — เลือกครั้งเดียวได้รูป + เครดิตทุกเมนูในกลุ่มที่ยังว่าง
- แสดงชื่อสั้น ประเภท วัตถุดิบหลัก (จาก DB) + ผลค้นจากคำค้นภาษาอังกฤษใน checklist รวม 9 รูป
- เลือก = ดาวน์โหลดขนาดกลาง (ด้านยาว ≤ 1920px) เป็น incoming/{id}.jpg + เขียนลิงก์หน้ารูป/เว็บ/ช่างภาพลง checklist แล้วไปเมนูถัดไป
- key ใน backend/.env: UNSPLASH_ACCESS_KEY, PIXABAY_API_KEY (ไม่มี = ข้ามเว็บนั้น)

กติกา API: Unsplash — รูปตัวอย่าง hotlink จาก images.unsplash.com, เลือกแล้วเรียก download_location ก่อนดาวน์โหลด, ไม่แสดง
Unsplash+/premium/สปอนเซอร์, แสดงชื่อช่างภาพ + Unsplash; Pixabay — ติดป้าย Pixabay ทุกผล, cache ผลค้น 24 ชม., ดาวน์โหลดมาเก็บเอง.
ผลค้นทุกเว็บ cache ใน recipe_images/.cache/ (คำเดิมไม่เรียก API ซ้ำ); ใกล้ rate limit ของ Unsplash → ใช้ Pixabay อย่างเดียวชั่วคราว.
checklist: เขียนเฉพาะช่องว่างหรือช่องที่เครื่องมือนี้เขียนเองในรอบนี้, สำรองไฟล์ก่อนเขียนครั้งแรก, เปิดค้างใน Excel → แจ้งบนหน้า
"""
from __future__ import annotations

import argparse
import hashlib
import io
import json
import os
import shutil
import threading
import time
import webbrowser
from dataclasses import dataclass, field
from datetime import datetime
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse

from scraper.processing.images import common

PORT = 8770
PAGE = Path(__file__).with_name("picker.html")
CACHE_DIR = common.IMAGES_DIR / ".cache"
APP_NAME = "kinrai"
PER_SITE = 9                       # ขอจากแต่ละเว็บ (ไว้เติมเมื่ออีกเว็บได้น้อย)
SHOW = 9                           # แสดงรวม
UNSPLASH_SHARE = 5                 # แบ่ง Unsplash 5 + Pixabay 4 (ขาดฝั่งไหนเติมจากอีกฝั่ง)
TTL = {"unsplash": 7 * 24 * 3600, "pixabay": 24 * 3600}   # Pixabay: cache 24 ชม. (URL รูปของ Pixabay ใช้ได้ราว 24 ชม.)
RESERVE = {"unsplash": 5, "pixabay": 3}                     # เหลือโควตาเท่านี้ → พักเว็บนั้น
PAUSE = {"unsplash": 3600, "pixabay": 60}                   # Unsplash รีเซ็ตรายชั่วโมง, Pixabay ทุก 60 วินาที
MAX_SIDE = 1920
SKIP_WORD = "ข้าม"
CREDIT_KEYS = ("source", "site", "photographer")
# ชื่อสั้นซ้ำแต่คนละจาน/หน้าตาต่างกัน (เจ้าของตัดสิน 2026-10-11) → ไม่เสนอ "ใช้รูปนี้กับเมนูชื่อเดียวกันด้วย"
SEPARATE_SHORT_NAMES = {"ขนมปังไส้ทะลัก", "น้ำผักผลไม้", "เมอแรงค์", "น้ำเต้าหู้"}


def page_key(url: str) -> str:
    """ลิงก์หน้ารูปแบบเทียบกันได้ (ตัด query / fragment / / ท้าย, ตัวพิมพ์เล็ก)"""
    u = urlparse((url or "").strip())
    return f"{(u.hostname or '').lower().removeprefix('www.')}{u.path.rstrip('/').lower()}" if u.hostname else ""


class PickerError(Exception):
    """ข้อความที่แสดงบนหน้าได้ตรง ๆ"""


class ChecklistLocked(PickerError):
    pass


# --- ค้นรูป ---------------------------------------------------------------------------------------

@dataclass
class Photo:
    key: str                  # unsplash:<id> | pixabay:<id>
    site: str                 # Unsplash | Pixabay
    thumb: str                # รูปตัวอย่าง (Unsplash hotlink / Pixabay webformat ชั่วคราว)
    page: str                 # ลิงก์หน้ารูป → ช่องแหล่งที่มา
    photographer: str
    profile: str = ""
    download: str = ""        # URL รูปขนาดกลางที่จะดาวน์โหลด
    download_location: str = ""   # Unsplash: ต้องเรียกก่อนดาวน์โหลด
    width: int = 0
    height: int = 0


def _utm(url: str) -> str:
    return f"{url}{'&' if '?' in url else '?'}utm_source={APP_NAME}&utm_medium=referral" if url else url


class Search:
    """ค้นรูปจาก Unsplash + Pixabay พร้อม cache และ rate limit. http = requests.Session (เทสต์ส่งของปลอม)"""

    def __init__(self, keys: dict[str, str], http=None, cache_dir: Path = CACHE_DIR, now=time.time):
        import requests

        self.keys = {k: v for k, v in keys.items() if v}
        self.http = http or requests.Session()
        self.cache_dir = cache_dir
        self.now = now
        self.paused_until: dict[str, float] = {}
        self.photos: dict[str, Photo] = {}
        self.lock = threading.Lock()

    def sites(self) -> list[str]:
        return [s for s in ("unsplash", "pixabay") if s in self.keys]

    def _cache_path(self, site: str, q: str) -> Path:
        return self.cache_dir / f"{site}_{hashlib.sha1(q.strip().lower().encode()).hexdigest()[:16]}.json"

    def _cached(self, site: str, q: str) -> list[Photo] | None:
        p = self._cache_path(site, q)
        if p.exists():
            data = json.loads(p.read_text(encoding="utf-8"))
            if self.now() - data["time"] < TTL[site]:
                return [Photo(**x) for x in data["photos"]]
        return None

    def _store(self, site: str, q: str, photos: list[Photo]) -> None:
        self.cache_dir.mkdir(parents=True, exist_ok=True)
        self._cache_path(site, q).write_text(json.dumps({"q": q, "time": self.now(), "photos": [p.__dict__ for p in photos]},
                                                        ensure_ascii=False), encoding="utf-8")

    def _note_limit(self, site: str, headers) -> None:
        rem = headers.get("X-Ratelimit-Remaining") or headers.get("X-RateLimit-Remaining")
        if rem is not None and str(rem).isdigit() and int(rem) <= RESERVE[site]:
            self.paused_until[site] = self.now() + PAUSE[site]

    def paused(self, site: str) -> bool:
        return self.paused_until.get(site, 0) > self.now()

    def _unsplash(self, q: str) -> list[Photo]:
        r = self.http.get("https://api.unsplash.com/search/photos", timeout=20,
                          params={"query": q, "per_page": PER_SITE, "content_filter": "high"},
                          headers={"Authorization": f"Client-ID {self.keys['unsplash']}", "Accept-Version": "v1"})
        self._note_limit("unsplash", r.headers)
        if r.status_code == 403 and "Rate Limit" in (r.text or ""):
            self.paused_until["unsplash"] = self.now() + PAUSE["unsplash"]
            return []
        r.raise_for_status()
        out = []
        for x in r.json().get("results", []):
            urls, user, links = x.get("urls") or {}, x.get("user") or {}, x.get("links") or {}
            # Unsplash+ / premium / สปอนเซอร์ / รูปที่ไม่ได้อยู่บน images.unsplash.com → ไม่แสดง
            if x.get("premium") or x.get("plus") or x.get("sponsorship") or not str(urls.get("raw", "")).startswith(
                    "https://images.unsplash.com/"):
                continue
            raw = urls["raw"]
            out.append(Photo(key=f"unsplash:{x['id']}", site="Unsplash", thumb=urls.get("small") or urls.get("thumb", ""),
                             page=links.get("html", ""), photographer=(user.get("name") or user.get("username") or "").strip(),
                             profile=(user.get("links") or {}).get("html", ""),
                             download=f"{raw}{'&' if '?' in raw else '?'}fm=jpg&q=85&fit=max&w={MAX_SIDE}&h={MAX_SIDE}",
                             download_location=links.get("download_location", ""),
                             width=x.get("width") or 0, height=x.get("height") or 0))
        return out

    def _pixabay(self, q: str) -> list[Photo]:
        r = self.http.get("https://pixabay.com/api/", timeout=20,
                          params={"key": self.keys["pixabay"], "q": q, "image_type": "photo", "safesearch": "true",
                                  "per_page": max(PER_SITE, 3)})
        self._note_limit("pixabay", r.headers)
        if r.status_code == 429:
            self.paused_until["pixabay"] = self.now() + PAUSE["pixabay"]
            return []
        r.raise_for_status()
        out = []
        for x in r.json().get("hits", []):
            dl = x.get("largeImageURL") or ""
            if not dl.startswith("https://") or "pixabay.com" not in urlparse(dl).hostname:
                continue
            out.append(Photo(key=f"pixabay:{x['id']}", site="Pixabay", thumb=x.get("webformatURL") or x.get("previewURL", ""),
                             page=x.get("pageURL", ""), photographer=(x.get("user") or "").strip(),
                             profile=f"https://pixabay.com/users/{x.get('user', '')}-{x.get('user_id', '')}/",
                             download=dl, width=x.get("imageWidth") or 0, height=x.get("imageHeight") or 0))
        return out

    def find(self, q: str) -> tuple[list[Photo], list[str]]:
        """รวม 9 รูป (Unsplash 5 + Pixabay 4 ขาดเติมจากอีกฝั่ง) + ข้อความแจ้งบนหน้า"""
        q = " ".join((q or "").split())
        notices: list[str] = []
        got: dict[str, list[Photo]] = {}
        if not q:
            return [], ["ยังไม่มีคำค้น — พิมพ์คำค้นภาษาอังกฤษแล้วกด Enter"]
        for site in ("unsplash", "pixabay"):
            if site not in self.keys:
                notices.append(f"ไม่มี {'UNSPLASH_ACCESS_KEY' if site == 'unsplash' else 'PIXABAY_API_KEY'} ใน backend/.env — ข้าม{site.title()}")
                continue
            cached = self._cached(site, q)
            if cached is not None:
                got[site] = cached
                continue
            if self.paused(site):
                mins = max(1, int((self.paused_until[site] - self.now()) / 60))
                notices.append(f"{site.title()} ใกล้เพดานจำนวนครั้งที่เรียกได้ — พักไว้ราว {mins} นาที "
                               f"{'แสดงเฉพาะผลจาก Pixabay' if site == 'unsplash' else ''}".strip())
                continue
            try:
                photos = self._unsplash(q) if site == "unsplash" else self._pixabay(q)
            except Exception as exc:  # noqa: BLE001 — เว็บนี้ล้ม แสดงอีกเว็บ
                notices.append(f"ค้น {site.title()} ไม่สำเร็จ ({type(exc).__name__})")
                continue
            if self.paused(site):
                notices.append(f"{site.title()} ใกล้เพดานจำนวนครั้งที่เรียกได้ — คำค้นถัดไปจะพักเว็บนี้ชั่วคราว")
            got[site] = photos
            self._store(site, q, photos)
        u, p = got.get("unsplash", []), got.get("pixabay", [])
        nu = min(len(u), max(UNSPLASH_SHARE, SHOW - len(p)))
        shown = (u[:nu] + p[:SHOW - nu])[:SHOW]
        with self.lock:
            for ph in shown:
                self.photos[ph.key] = ph
        if not shown and not notices:
            notices.append("ไม่พบรูป — ลองแก้คำค้นแล้วกด Enter")
        return shown, notices

    def fetch(self, key: str) -> tuple[Photo, bytes]:
        """ดาวน์โหลดรูปที่เลือก (Unsplash: เรียก download_location ก่อน) — URL ต้องเป็นของเว็บนั้นเท่านั้น"""
        ph = self.photos.get(key)
        if not ph:
            raise PickerError("ไม่พบรูปนี้ในผลค้นล่าสุด — ค้นใหม่แล้วเลือกอีกครั้ง")
        host = urlparse(ph.download).hostname or ""
        if ph.site == "Unsplash":
            if host != "images.unsplash.com" or not ph.download_location.startswith("https://api.unsplash.com/"):
                raise PickerError("ลิงก์รูป Unsplash ไม่ถูกต้อง")
            t = self.http.get(ph.download_location, timeout=20,
                              headers={"Authorization": f"Client-ID {self.keys['unsplash']}", "Accept-Version": "v1"})
            self._note_limit("unsplash", t.headers)
            t.raise_for_status()
        elif not host.endswith("pixabay.com"):
            raise PickerError("ลิงก์รูป Pixabay ไม่ถูกต้อง")
        r = self.http.get(ph.download, timeout=60)
        r.raise_for_status()
        return ph, r.content


def to_jpeg(data: bytes) -> bytes:
    """รูปที่ได้ → JPEG ด้านยาว ≤ 1920px (JPEG ขนาดพอดีอยู่แล้วเก็บตามเดิม); ไม่ใช่รูป/เล็กเกิน → PickerError"""
    from PIL import Image, ImageOps, UnidentifiedImageError

    try:
        with Image.open(io.BytesIO(data)) as im:
            im.load()
            fmt, size = im.format, im.size
            if min(size) < common.MIN_SIDE:
                raise PickerError(f"รูปเล็กเกิน ({size[0]}×{size[1]}) — เลือกรูปอื่น")
            if fmt == "JPEG" and max(size) <= MAX_SIDE:
                return data
            im = ImageOps.exif_transpose(im).convert("RGB")
            im.thumbnail((MAX_SIDE, MAX_SIDE), Image.LANCZOS)
            buf = io.BytesIO()
            im.save(buf, "JPEG", quality=90, optimize=True)
            return buf.getvalue()
    except (UnidentifiedImageError, OSError) as exc:
        raise PickerError("ไฟล์ที่ได้ไม่ใช่รูป — เลือกรูปอื่น") from exc


# --- checklist ------------------------------------------------------------------------------------

class Checklist:
    """เขียน checklist.xlsx ทีละแถว: ไม่ทับค่าที่เจ้าของกรอก (ทับได้เฉพาะค่าที่เครื่องมือเขียนเองในรอบนี้), สำรองก่อนเขียนครั้งแรก"""

    def __init__(self, path: Path = common.CHECKLIST):
        self.path = path
        self.backed_up = False
        self.ours: dict[str, dict[str, str]] = {}       # id → {key: ค่าที่เราเขียน}

    def locked(self) -> bool:
        if (self.path.parent / f"~${self.path.name}").exists():
            return True
        try:
            with open(self.path, "r+b"):
                return False
        except PermissionError:
            return True

    def ensure_writable(self) -> None:
        if self.locked():
            raise ChecklistLocked("checklist.xlsx เปิดค้างอยู่ใน Excel — บันทึกแล้วปิด Excel ก่อน แล้วลองใหม่ (ยังไม่ได้บันทึกอะไร)")

    def is_ours(self, mid: str, key: str, value: str) -> bool:
        return value != "" and self.ours.get(mid, {}).get(key) == value

    def update(self, mid: str, values: dict[str, str]) -> None:
        self.update_rows({mid: values})

    def update_rows(self, changes: dict[str, dict[str, str]]) -> None:
        """{id: {key: ค่าใหม่ ('' = ลบค่าที่เราเขียน)}} บันทึกครั้งเดียว — ช่องที่มีค่าของเจ้าของ → PickerError ไม่เขียนอะไรเลย"""
        from openpyxl import load_workbook

        self.ensure_writable()
        wb = load_workbook(self.path)
        ws = wb.worksheets[0]
        by_title = {**common.OLD_HEADERS, **{t: k for k, t, _ in common.COLUMNS}}
        col = {by_title[str(c.value).strip()]: c.column for c in ws[1] if c.value is not None and str(c.value).strip() in by_title}
        index = {str(ws.cell(r, col["id"]).value or "").strip().lower(): r for r in range(2, ws.max_row + 1)}
        for mid, values in changes.items():
            row = index.get(mid)
            if row is None:
                raise PickerError("ไม่พบเมนูนี้ใน checklist")
            for key, new in values.items():
                cur = str(ws.cell(row, col[key]).value or "").strip()
                appended = key == "note" and new.startswith(cur + " · ")     # ต่อท้ายหมายเหตุของเจ้าของ (ไม่ลบข้อความเดิม)
                if cur and cur != new and not appended and not self.is_ours(mid, key, cur):
                    raise PickerError(f"ช่อง \"{common.HEADERS[key]}\" ของเมนูนี้มีค่าที่กรอกไว้แล้ว — ไม่ทับ (แก้ใน checklist เองถ้าจะเปลี่ยน)")
        for mid, values in changes.items():
            row = index[mid]
            for key, new in values.items():
                ws.cell(row, col[key]).value = new or None
                if new:
                    self.ours.setdefault(mid, {})[key] = new
                else:
                    self.ours.get(mid, {}).pop(key, None)
        if not self.backed_up:
            backup = self.path.parent / "backup" / f"checklist_{datetime.now():%Y%m%d_%H%M%S}_picker.xlsx"
            backup.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(self.path, backup)
            self.backed_up = True
        tmp = self.path.with_name(f".{self.path.stem}.tmp.xlsx")
        wb.save(tmp)
        try:
            os.replace(tmp, self.path)
        except PermissionError as exc:
            tmp.unlink(missing_ok=True)
            raise ChecklistLocked("checklist.xlsx เปิดค้างอยู่ใน Excel — บันทึกแล้วปิด Excel ก่อน แล้วลองใหม่") from exc


# --- สถานะของเครื่องมือ -------------------------------------------------------------------------------

def load_ingredients() -> dict[str, list[str]]:
    """วัตถุดิบหลักต่อเมนู: ที่มีหมู่อาหารก่อน (ตามลำดับสูตร) ไม่เกิน 5 อย่าง ไม่พอ 3 เติมจากที่เหลือ"""
    rows = common.query("""SELECT ri.menu_id::text AS id, m.name,
                                  EXISTS (SELECT 1 FROM ingredient_food_group g WHERE g.ingredient_id = m.id) AS food
                           FROM recipe_ingredient ri JOIN ingredient_master m ON m.id = ri.ingredient_id
                           ORDER BY ri.menu_id, ri.position""")
    food: dict[str, list[str]] = {}
    other: dict[str, list[str]] = {}
    for r in rows:
        (food if r["food"] == "t" else other).setdefault(r["id"], []).append(r["name"])
    out = {}
    for mid in set(food) | set(other):
        main = list(dict.fromkeys(food.get(mid, [])))[:5]
        if len(main) < 3:
            main += [x for x in dict.fromkeys(other.get(mid, [])) if x not in main][:3 - len(main)]
        out[mid] = main
    return out


class Picker:
    def __init__(self, search: Search, checklist: Checklist, incoming: Path = common.INCOMING,
                 ingredients: dict[str, list[str]] | None = None, hidden: set[str] | None = None):
        self.search = search
        self.checklist = checklist
        self.incoming = incoming
        self.ingredients = ingredients if ingredients is not None else {}
        self.hidden = common.hidden_ids() if hidden is None else hidden      # รายการซ่อน + ไม่ใช่มื้ออาหาร ของ backend — ไม่แสดง
        self.our_images: set[str] = set()
        self.lock = threading.Lock()
        self.reload()

    def reload(self) -> None:
        rows = {m: r for m, r in common.read_checklist(self.checklist.path).items() if m not in self.hidden}
        self.rows = rows
        self.order = sorted(rows, key=lambda m: int(rows[m].get("no") or 0))

    def images_of(self, mid: str) -> list[Path]:
        return [p for p in self.incoming.glob(f"{mid}.*") if p.suffix.lower() in common.IMAGE_EXTS] if self.incoming.exists() else []

    def skipped(self, mid: str) -> bool:
        return SKIP_WORD in (self.rows[mid].get("note") or "")

    def pending(self, mid: str) -> bool:
        return not self.images_of(mid) and not self.skipped(mid)

    def progress(self) -> dict:
        done = sum(1 for m in self.order if self.images_of(m))
        skipped = sum(1 for m in self.order if not self.images_of(m) and self.skipped(m))
        return {"done": done, "skipped": skipped, "total": len(self.order),
                "left": len(self.order) - done - skipped, "locked": self.checklist.locked(),
                "sites": [s.title() for s in self.search.sites()]}

    def siblings(self, mid: str) -> list[str]:
        """เมนูอื่นที่ชื่อสั้นเดียวกัน (ไม่รวมรายการซ่อน และกลุ่มที่เจ้าของให้แยก)"""
        short = (self.rows.get(mid) or {}).get("short", "").strip()
        if not short or short in SEPARATE_SHORT_NAMES:
            return []
        return [m for m in self.order if m != mid and self.rows[m].get("short", "").strip() == short]

    def sibling_state(self, mid: str) -> str:
        if self.images_of(mid) and mid not in self.our_images:
            return "มีรูปแล้ว"
        if any(self.rows[mid].get(k) and not self.checklist.is_ours(mid, k, self.rows[mid][k]) for k in CREDIT_KEYS):
            return "กรอกแหล่งที่มาไว้แล้ว"
        return ""

    def menu(self, mid: str) -> dict:
        r = self.rows.get(mid)
        if not r:
            raise PickerError("ไม่พบเมนูนี้ใน checklist")
        return {"id": mid, "no": r.get("no"), "short": r.get("short"), "full": r.get("full"), "type": r.get("type"),
                "query": r.get("query"), "ingredients": self.ingredients.get(mid, []),
                "images": [p.name for p in self.images_of(mid)], "skipped": self.skipped(mid),
                "credit": {k: r.get(k, "") for k in CREDIT_KEYS}, "note": r.get("note", ""),
                "ours": mid in self.our_images or bool(self.checklist.ours.get(mid)),
                "siblings": [{"id": m, "no": self.rows[m].get("no"), "full": self.rows[m].get("full"), "state": self.sibling_state(m)}
                             for m in self.siblings(mid)]}

    def next_after(self, mid: str | None) -> dict | None:
        start = self.order.index(mid) + 1 if mid in self.order else 0
        nxt = next((m for m in self.order[start:] if self.pending(m)), None)
        if nxt is None:
            nxt = next((m for m in self.order[:start] if self.pending(m)), None)   # วนกลับต้นรายการ
        return self.menu(nxt) if nxt else None

    def find(self, mid: str, q: str | None) -> dict:
        query = q if q is not None else (self.rows.get(mid) or {}).get("query", "")
        photos, notices = self.search.find(query)
        used: dict[str, list[str]] = {}                     # ลิงก์หน้ารูป → ชื่อเมนูอื่นที่ใช้รูปนี้แล้ว (จาก checklist)
        for m, r in self.rows.items():
            k = page_key(r.get("source", ""))
            if m != mid and k:
                used.setdefault(k, []).append(r.get("short") or m)
        return {"query": query, "photos": [{k: getattr(p, k) for k in ("key", "site", "thumb", "page", "photographer", "profile")}
                                           | {"profile": _utm(p.profile), "page_utm": _utm(p.page) if p.site == "Unsplash" else p.page,
                                              "used_by": used.get(page_key(p.page), [])}
                                           for p in photos], "notices": notices}

    def _check_free(self, mid: str) -> None:
        existing = self.images_of(mid)
        if existing and not (mid in self.our_images and [p.name for p in existing] == [f"{mid}.jpg"]):
            raise PickerError(f"เมนูนี้มีรูปใน incoming อยู่แล้ว ({', '.join(p.name for p in existing)}) — ไม่ทับ")
        for k in CREDIT_KEYS:
            cur = self.rows[mid].get(k, "")
            if cur and not self.checklist.is_ours(mid, k, cur):
                raise PickerError(f"ช่อง \"{common.HEADERS[k]}\" ของเมนูนี้มีค่าที่กรอกไว้แล้ว — ไม่ทับ")

    def _values(self, mid: str, photo: Photo) -> dict[str, str]:
        values = {"source": photo.page, "site": photo.site, "photographer": photo.photographer or "-"}
        note = self.rows[mid].get("note", "")
        if SKIP_WORD in note and self.checklist.is_ours(mid, "note", note):
            values["note"] = self._without_skip(note)
        return values

    def select(self, mid: str, key: str, with_siblings: bool = False) -> dict:
        """เลือกรูป; with_siblings = ใช้รูป + เครดิตเดียวกันกับเมนูชื่อสั้นเดียวกันที่ยังว่าง (ที่มีรูป/เครดิตของเจ้าของแล้วข้าม)"""
        with self.lock:
            self.reload()
            if mid not in self.rows:
                raise PickerError("ไม่พบเมนูนี้ใน checklist")
            self._check_free(mid)
            targets, skipped = [mid], []
            if with_siblings:
                for m in self.siblings(mid):
                    state = self.sibling_state(m)
                    (skipped.append({"short": self.rows[m].get("short"), "no": self.rows[m].get("no"), "why": state})
                     if state else targets.append(m))
            self.checklist.ensure_writable()
            photo, data = self.search.fetch(key)
            data = to_jpeg(data)
            self.incoming.mkdir(parents=True, exist_ok=True)
            previous = {}
            for m in targets:
                target = self.incoming / f"{m}.jpg"
                previous[m] = target.read_bytes() if target.exists() else None
                target.write_bytes(data)
            try:
                self.checklist.update_rows({m: self._values(m, photo) for m in targets})
            except Exception:
                for m, old in previous.items():
                    if old is None:
                        (self.incoming / f"{m}.jpg").unlink(missing_ok=True)
                    else:
                        (self.incoming / f"{m}.jpg").write_bytes(old)
                raise
            self.our_images.update(targets)
            self.reload()
            return {"saved": f"{mid}.jpg", "site": photo.site, "photographer": photo.photographer,
                    "also": [{"short": self.rows[m].get("short"), "no": self.rows[m].get("no")} for m in targets[1:]],
                    "not_applied": skipped, "progress": self.progress(), "next": self.next_after(mid)}

    @staticmethod
    def _without_skip(note: str) -> str:
        parts = [p.strip() for p in note.split("·") if p.strip() and p.strip() != SKIP_WORD]
        return " · ".join(parts)

    def skip(self, mid: str) -> dict:
        with self.lock:
            self.reload()
            if mid not in self.rows:
                raise PickerError("ไม่พบเมนูนี้ใน checklist")
            note = self.rows[mid].get("note", "")
            values: dict[str, str] = {}
            if SKIP_WORD not in note:
                values["note"] = f"{note} · {SKIP_WORD}" if note else SKIP_WORD
            if mid in self.our_images:               # ย้อนกลับมาข้ามเมนูที่เพิ่งเลือก → เอารูป + เครดิตที่เราใส่ออก
                values.update({k: "" for k in CREDIT_KEYS if self.checklist.ours.get(mid, {}).get(k)})
            if values:
                self.checklist.update(mid, values)
            if mid in self.our_images:
                (self.incoming / f"{mid}.jpg").unlink(missing_ok=True)
                self.our_images.discard(mid)
            self.reload()
            return {"progress": self.progress(), "next": self.next_after(mid)}


# --- HTTP -----------------------------------------------------------------------------------------

def make_handler(picker: Picker):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args):   # เงียบ (ไม่พิมพ์ทุกคำขอ)
            pass

        def _send(self, status: int, body: bytes, ctype: str) -> None:
            self.send_response(status)
            self.send_header("Content-Type", ctype)
            self.send_header("Cache-Control", "no-store")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def _json(self, data, status: int = 200) -> None:
            self._send(status, json.dumps(data, ensure_ascii=False).encode("utf-8"), "application/json; charset=utf-8")

        def _run(self, fn) -> None:
            try:
                self._json(fn())
            except ChecklistLocked as exc:
                self._json({"error": str(exc), "locked": True}, 409)
            except PickerError as exc:
                self._json({"error": str(exc)}, 400)
            except Exception as exc:  # noqa: BLE001
                self._json({"error": f"เกิดข้อผิดพลาด: {type(exc).__name__}: {exc}"}, 500)

        def do_GET(self) -> None:
            u = urlparse(self.path)
            q = {k: v[0] for k, v in parse_qs(u.query).items()}
            if u.path == "/":
                self._send(200, PAGE.read_bytes(), "text/html; charset=utf-8")
            elif u.path == "/api/progress":
                self._run(picker.progress)
            elif u.path == "/api/next":
                self._run(lambda: {"menu": picker.next_after(q.get("after")), "progress": picker.progress()})
            elif u.path == "/api/menu":
                self._run(lambda: {"menu": picker.menu(q.get("id", "")), "progress": picker.progress()})
            elif u.path == "/api/search":
                self._run(lambda: picker.find(q.get("id", ""), q.get("q")))
            else:
                self._send(404, b"not found", "text/plain")

        def do_POST(self) -> None:
            u = urlparse(self.path)
            body = json.loads(self.rfile.read(int(self.headers.get("Content-Length") or 0)) or b"{}")
            if u.path == "/api/select":
                self._run(lambda: picker.select(body.get("id", ""), body.get("key", ""), bool(body.get("with_siblings"))))
            elif u.path == "/api/skip":
                self._run(lambda: picker.skip(body.get("id", "")))
            else:
                self._send(404, b"not found", "text/plain")

    return Handler


def serve(picker: Picker, port: int, open_browser: bool = True) -> ThreadingHTTPServer:
    server = ThreadingHTTPServer(("127.0.0.1", port), make_handler(picker))
    if open_browser:
        threading.Timer(0.6, lambda: webbrowser.open(f"http://127.0.0.1:{port}/")).start()
    return server


def main(argv: list[str] | None = None) -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--port", type=int, default=PORT)
    ap.add_argument("--no-browser", action="store_true")
    args = ap.parse_args(argv)
    if not common.CHECKLIST.exists():
        raise SystemExit(f"ไม่พบ {common.CHECKLIST} — สร้างก่อนด้วย python -m scraper.processing.images.build_checklist")
    env = common.backend_env()
    keys = {"unsplash": env.get("UNSPLASH_ACCESS_KEY", ""), "pixabay": env.get("PIXABAY_API_KEY", "")}
    if not any(keys.values()):
        raise SystemExit("ไม่มี UNSPLASH_ACCESS_KEY / PIXABAY_API_KEY ใน backend/.env")
    picker = Picker(Search(keys), Checklist(), ingredients=load_ingredients())
    server = serve(picker, args.port, not args.no_browser)
    p = picker.progress()
    print(f"เครื่องมือเลือกรูป: http://127.0.0.1:{args.port}/  (ทำแล้ว {p['done']}/{p['total']}, ข้าม {p['skipped']}) — Ctrl+C เพื่อปิด")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
