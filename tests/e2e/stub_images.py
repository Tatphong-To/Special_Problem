"""ห้ามเทสต์ยิง aroifin.com (เจ้าของสั่ง 2026-10-10 — IP นี้โดน SiteGround SG-Captcha บล็อกแล้ว; ดู AGENTS.md).
import โมดูลนี้ก่อนใช้ Playwright/requests ในทุกชุดเทสต์:
- ทุก browser context/page: คำขอไป aroifin.com (ทุก subdomain, http/https) ถูกดักในเครื่อง —
  รูป → รูปทดสอบ PNG (สีครีม 96x96), อย่างอื่น → 404 ว่าง (ไม่มีคำขอหลุดออกเน็ต)
- requests (python): เรียก aroifin.com → RuntimeError ทันที
ชุดที่อยากจำลองรูปเสีย/หน้า captcha ให้ route URL นั้นเพิ่มเองหลังสร้าง context (route ที่ลงทีหลังชนะ)."""
import re, struct, zlib
import requests
from playwright.sync_api import Browser

AROIFIN = re.compile(r"^https?://([a-z0-9-]+\.)*aroifin\.com(:\d+)?(/|$)", re.I)
IMAGE_EXT = re.compile(r"\.(webp|jpe?g|png|gif|avif|svg)(\?.*)?$", re.I)


def _png(w, h, rgb):
    raw = b"".join(b"\x00" + bytes(rgb) * w for _ in range(h))
    chunk = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))


PNG = _png(96, 96, (0xE8, 0xC9, 0x9B))
blocked = []   # URL ที่ถูกดัก (ไว้ตรวจว่าไม่มีอะไรหลุด)


def _handle(route):
    url = route.request.url
    blocked.append(url)
    if IMAGE_EXT.search(url.split("#")[0]) or route.request.resource_type == "image":
        route.fulfill(status=200, content_type="image/png", body=PNG)
    else:
        route.fulfill(status=404, content_type="text/plain", body="aroifin.com blocked in tests")


def _stub(ctx):
    ctx.route(AROIFIN, _handle)
    # รูปของเรา (V18) บน Cloudinary: ตอบรูปทดสอบในเครื่อง — ไม่พึ่งเน็ต (ชุดที่จำลองรูปเสียลง route เองทีหลัง)
    ctx.route(CLOUDINARY, lambda r: r.fulfill(status=200, content_type="image/png", body=PNG))
    return ctx


_new_context = Browser.new_context
_new_page = Browser.new_page
Browser.new_context = lambda self, *a, **k: _stub(_new_context(self, *a, **k))


def _page(self, *a, **k):
    page = _new_page(self, *a, **k)
    _stub(page.context)
    return page


Browser.new_page = _page

_request = requests.Session.request


def _guarded(self, method, url, *a, **k):
    if AROIFIN.match(str(url)):
        raise RuntimeError(f"ห้ามเรียก aroifin.com จากเทสต์/สคริปต์: {url}")
    return _request(self, method, url, *a, **k)


requests.Session.request = _guarded


CLOUDINARY = re.compile(r"^https://res\.cloudinary\.com/", re.I)


def _cdn_png(seed: str) -> bytes:
    """รูปทดสอบสีต่างกันตาม URL (ภาพหมุนในแบนเนอร์ต้องแยกออกได้)"""
    h = zlib.crc32(seed.encode())
    return _png(48, 48, ((h >> 16) & 0xFF, (h >> 8) & 0xFF, h & 0xFF))


def fake_cdn_banner(ctx):
    """แบนเนอร์หน้าสุ่มตอนยังไม่มีรูปของเรา (V18: ทุก imageUrl = null → ไม่มีสไลด์): เติม URL Cloudinary ปลอมให้ทุกเมนูในคำตอบ
    /api/recommend/random/banner แล้วตอบ res.cloudinary.com ด้วยรูปทดสอบในเครื่อง — ไม่แก้ DB ไม่ยิงเน็ต"""
    import json

    def banner(route):
        resp = route.fetch()
        items = resp.json()
        for it in items:
            it["imageUrl"] = it.get("imageUrl") or (
                "https://res.cloudinary.com/demo/image/upload/c_limit,w_1200,f_auto,q_auto/kinrai/recipes/recipe_" + it["id"] + ".webp")
        route.fulfill(response=resp, body=json.dumps(items), content_type="application/json")

    ctx.route("**/api/recommend/random/banner*", banner)
    ctx.route(CLOUDINARY, lambda r: r.fulfill(status=200, content_type="image/png", body=_cdn_png(r.request.url)))
    return ctx
