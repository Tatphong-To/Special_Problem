"""เครื่องมือเลือกรูป (scraper.processing.images.picker) — Unsplash / Pixabay / ดาวน์โหลดรูป เป็นของปลอมทั้งหมด

    python -m unittest scraper.tests.test_recipe_images_picker
"""

import io
import json
import shutil
import tempfile
import threading
import unittest
import urllib.request
from pathlib import Path
from urllib.error import HTTPError

from openpyxl import Workbook
from PIL import Image

from scraper.processing.images import common, picker as pk

A = "11111111-1111-4111-8111-111111111111"
B = "22222222-2222-4222-8222-222222222222"
C = "33333333-3333-4333-8333-333333333333"
D = "44444444-4444-4444-8444-444444444444"


def jpeg(size=(1600, 1200), color=(200, 60, 30), fmt="JPEG") -> bytes:
    buf = io.BytesIO()
    Image.new("RGB", size, color).save(buf, fmt)
    return buf.getvalue()


class Resp:
    def __init__(self, status=200, data=None, content=b"", headers=None, text=""):
        self.status_code, self._data, self.content, self.headers, self.text = status, data, content, headers or {}, text

    def json(self):
        return self._data

    def raise_for_status(self):
        if self.status_code >= 400:
            raise RuntimeError(f"HTTP {self.status_code}")


def unsplash_hit(i, **extra):
    return {"id": f"u{i}", "width": 4000, "height": 3000,
            "urls": {"raw": f"https://images.unsplash.com/photo-{i}?ixid=x", "small": f"https://images.unsplash.com/photo-{i}?w=400"},
            "links": {"html": f"https://unsplash.com/photos/u{i}", "download_location": f"https://api.unsplash.com/photos/u{i}/download?ixid=x"},
            "user": {"name": f"ช่างภาพ U{i}", "links": {"html": f"https://unsplash.com/@u{i}"}}, **extra}


def pixabay_hit(i):
    return {"id": 100 + i, "pageURL": f"https://pixabay.com/photos/x-{100 + i}/", "webformatURL": f"https://pixabay.com/get/w{i}.jpg",
            "largeImageURL": f"https://pixabay.com/get/l{i}.jpg", "user": f"pix{i}", "user_id": i, "imageWidth": 1280, "imageHeight": 853}


class FakeHttp:
    """จำลอง api.unsplash.com / pixabay.com / ไฟล์รูป — นับทุกคำขอ"""

    def __init__(self):
        self.calls: list[str] = []
        self.unsplash_remaining = 40
        self.unsplash_extra: list[dict] = []
        self.image = jpeg()

    def get(self, url, params=None, headers=None, timeout=None):
        self.calls.append(url)
        if url == "https://api.unsplash.com/search/photos":
            assert headers["Authorization"] == "Client-ID u-key"
            hits = self.unsplash_extra + [unsplash_hit(i) for i in range(1, 8)]
            return Resp(data={"results": hits}, headers={"X-Ratelimit-Remaining": str(self.unsplash_remaining)})
        if url.startswith("https://api.unsplash.com/photos/") and "/download" in url:
            return Resp(data={"url": "https://images.unsplash.com/x"}, headers={"X-Ratelimit-Remaining": "30"})
        if url == "https://pixabay.com/api/":
            assert params["key"] == "p-key" and params["image_type"] == "photo"
            return Resp(data={"hits": [pixabay_hit(i) for i in range(1, 8)]}, headers={"X-RateLimit-Remaining": "90"})
        if url.startswith(("https://images.unsplash.com/", "https://pixabay.com/get/")):
            return Resp(content=self.image)
        if "aroifin" in url:
            raise AssertionError("ห้ามเรียก aroifin.com")
        return Resp(status=404)


def make_checklist(path: Path, notes=None, credits=None, shorts=None) -> None:
    wb = Workbook()
    ws = wb.active
    ws.append([t for _, t, _ in common.COLUMNS])
    for i, mid in enumerate((A, B, C, D), 1):
        row = {"no": i, "id": mid, "file": f"{mid}.jpg", "short": (shorts or {}).get(mid, f"เมนู{i}"), "full": f"เมนูเต็ม {i}", "type": "ผัด",
               "query": f"thai dish {i}", "note": (notes or {}).get(mid, ""), **(credits or {}).get(mid, {})}
        ws.append([row.get(k, "") for k, _, _ in common.COLUMNS])
    wb.save(path)


class PickerTest(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.dir, ignore_errors=True)
        self.path = self.dir / "checklist.xlsx"
        self.incoming = self.dir / "incoming"
        self.incoming.mkdir()
        self.http = FakeHttp()

    def picker(self, keys=None, hidden=None, **checklist):
        make_checklist(self.path, **checklist)
        search = pk.Search(keys if keys is not None else {"unsplash": "u-key", "pixabay": "p-key"}, http=self.http,
                           cache_dir=self.dir / ".cache")
        return pk.Picker(search, pk.Checklist(self.path), self.incoming, ingredients={A: ["หมู", "กะเพรา", "พริก"]},
                         hidden=hidden or set())

    def row(self, mid):
        return common.read_checklist(self.path)[mid]

    def test_shows_pending_menus_in_order_skipping_done_and_skipped(self):
        Image.new("RGB", (800, 600)).save(self.incoming / f"{A}.png")
        p = self.picker(notes={B: "รูปหายาก · ข้าม"})
        m = p.next_after(None)
        self.assertEqual(m["id"], C)
        self.assertEqual(p.next_after(C)["id"], D)
        self.assertEqual(p.next_after(D)["id"], C)                 # วนกลับต้นรายการ
        self.assertEqual(p.progress()["done"], 1)
        self.assertEqual(p.progress()["skipped"], 1)
        self.assertEqual(p.menu(A)["ingredients"], ["หมู", "กะเพรา", "พริก"])

    def test_search_mixes_9_photos_drops_paid_and_caches(self):
        self.http.unsplash_extra = [unsplash_hit(90, premium=True), unsplash_hit(91, plus=True),
                                    unsplash_hit(92, sponsorship={"sponsor": {}}),
                                    {**unsplash_hit(93), "urls": {"raw": "https://plus.unsplash.com/premium_photo-1", "small": "x"}}]
        p = self.picker()
        r = p.find(A, None)
        sites = [x["site"] for x in r["photos"]]
        self.assertEqual(len(r["photos"]), 9)
        self.assertEqual((sites.count("Unsplash"), sites.count("Pixabay")), (5, 4))
        self.assertFalse({"unsplash:u90", "unsplash:u91", "unsplash:u92", "unsplash:u93"} & {x["key"] for x in r["photos"]})
        self.assertTrue(all(x["photographer"] for x in r["photos"]))
        self.assertTrue(all(x["thumb"].startswith("https://images.unsplash.com/") for x in r["photos"] if x["site"] == "Unsplash"))
        n = len(self.http.calls)
        p.find(A, None)                                               # คำเดิม → cache
        self.assertEqual(len(self.http.calls), n)
        p.find(A, "pad krapow")                                       # คำใหม่ → เรียกใหม่
        self.assertEqual(len(self.http.calls), n + 2)

    def test_missing_key_skips_that_site(self):
        p = self.picker(keys={"pixabay": "p-key"})
        r = p.find(A, None)
        self.assertEqual({x["site"] for x in r["photos"]}, {"Pixabay"})
        self.assertTrue(any("UNSPLASH_ACCESS_KEY" in n for n in r["notices"]))
        self.assertFalse(any("unsplash" in c for c in self.http.calls))

    def test_near_unsplash_limit_falls_back_to_pixabay(self):
        self.http.unsplash_remaining = 3
        p = self.picker()
        p.find(A, None)                                               # คำค้นนี้ยังได้ผล Unsplash แต่แจ้งว่าใกล้เพดาน
        r = p.find(A, "another query")
        self.assertEqual({x["site"] for x in r["photos"]}, {"Pixabay"})
        self.assertTrue(any("แสดงเฉพาะผลจาก Pixabay" in n for n in r["notices"]))
        self.assertEqual(sum(1 for c in self.http.calls if c == "https://api.unsplash.com/search/photos"), 1)

    def test_select_unsplash_calls_download_endpoint_saves_jpg_and_fills_checklist(self):
        p = self.picker()
        photos = p.find(A, None)["photos"]
        u = next(x for x in photos if x["site"] == "Unsplash")
        res = p.select(A, u["key"])
        i = self.http.calls.index("https://api.unsplash.com/photos/u1/download?ixid=x")
        self.assertTrue(self.http.calls[i + 1].startswith("https://images.unsplash.com/photo-1?ixid=x&fm=jpg"))   # ดาวน์โหลดหลัง trigger
        self.assertIn("w=1920", self.http.calls[i + 1])
        self.assertEqual(res["saved"], f"{A}.jpg")
        with Image.open(self.incoming / f"{A}.jpg") as im:
            self.assertEqual(im.format, "JPEG")
        row = self.row(A)
        self.assertEqual((row["source"], row["site"], row["photographer"]), ("https://unsplash.com/photos/u1", "Unsplash", "ช่างภาพ U1"))
        self.assertEqual(res["next"]["id"], B)
        self.assertTrue(list((self.dir / "backup").glob("checklist_*_picker.xlsx")))   # สำรองก่อนเขียนครั้งแรก

    def test_select_pixabay_converts_png_and_shrinks(self):
        self.http.image = jpeg((3000, 2000), fmt="PNG")
        p = self.picker()
        px = next(x for x in p.find(A, None)["photos"] if x["site"] == "Pixabay")
        p.select(A, px["key"])
        with Image.open(self.incoming / f"{A}.jpg") as im:
            self.assertEqual((im.format, max(im.size)), ("JPEG", 1920))
        self.assertEqual(self.row(A)["site"], "Pixabay")
        self.assertFalse(any("/download" in c for c in self.http.calls))

    def test_skip_appends_note_without_erasing_owner_text(self):
        p = self.picker(notes={A: "ลองหารูปจาน"})
        r = p.skip(A)
        self.assertEqual(self.row(A)["note"], "ลองหารูปจาน · ข้าม")
        self.assertEqual(r["next"]["id"], B)
        p.skip(B)
        self.assertEqual(self.row(B)["note"], "ข้าม")
        self.assertEqual(p.progress()["skipped"], 2)

    def test_back_then_reselect_replaces_only_what_the_tool_wrote(self):
        p = self.picker()
        photos = p.find(A, None)["photos"]
        p.select(A, photos[0]["key"])
        p.select(A, photos[-1]["key"])                                # ← ย้อนมาเลือกรูปอื่น
        self.assertEqual(self.row(A)["site"], photos[-1]["site"])
        self.assertEqual(sorted(x.name for x in self.incoming.iterdir()), [f"{A}.jpg"])
        p.skip(A)                                                     # ย้อนมาแล้วข้าม → เอารูป + เครดิตที่ใส่ออก
        row = self.row(A)
        self.assertEqual((row["source"], row["site"], row["photographer"], row["note"]), ("", "", "", "ข้าม"))
        self.assertFalse((self.incoming / f"{A}.jpg").exists())

    def test_never_overwrites_owner_values_or_images(self):
        p = self.picker(credits={A: {"site": "Gemini"}})
        key = p.find(A, None)["photos"][0]["key"]
        with self.assertRaises(pk.PickerError):
            p.select(A, key)
        self.assertEqual(self.row(A)["site"], "Gemini")
        self.assertFalse((self.incoming / f"{A}.jpg").exists())
        Image.new("RGB", (800, 600)).save(self.incoming / f"{B}.webp")
        with self.assertRaises(pk.PickerError):
            p.select(B, key)

    def test_excel_lock_reported_and_nothing_written(self):
        p = self.picker()
        key = p.find(A, None)["photos"][0]["key"]
        lockfile = self.dir / "~$checklist.xlsx"
        lockfile.write_bytes(b"x")
        self.assertTrue(p.progress()["locked"])
        with self.assertRaises(pk.ChecklistLocked) as ctx:
            p.select(A, key)
        self.assertIn("ปิด Excel", str(ctx.exception))
        self.assertFalse((self.incoming / f"{A}.jpg").exists())
        self.assertEqual(self.row(A)["source"], "")
        lockfile.unlink()
        p.select(A, key)
        self.assertTrue((self.incoming / f"{A}.jpg").exists())

    def test_too_small_image_rejected(self):
        self.http.image = jpeg((600, 300))
        p = self.picker()
        with self.assertRaises(pk.PickerError):
            p.select(A, p.find(A, None)["photos"][0]["key"])
        self.assertFalse((self.incoming / f"{A}.jpg").exists())

    def test_hidden_menus_are_not_shown(self):
        p = self.picker(hidden={A, C})
        self.assertEqual(p.next_after(None)["id"], B)
        self.assertEqual(p.next_after(B)["id"], D)
        self.assertEqual(p.progress()["total"], 2)

    def test_photo_used_by_other_menu_is_labelled(self):
        p = self.picker(credits={B: {"source": "https://unsplash.com/photos/u2/?ref=x", "site": "Unsplash", "photographer": "x"}})
        photos = {x["key"]: x for x in p.find(A, None)["photos"]}
        self.assertEqual(photos["unsplash:u2"]["used_by"], ["เมนู2"])
        self.assertEqual(photos["unsplash:u1"]["used_by"], [])
        self.assertEqual(p.find(B, None)["photos"][1]["used_by"], [])     # เมนูตัวเองไม่นับ

    def test_use_photo_for_same_short_name_menus(self):
        p = self.picker(shorts={A: "กะเพรา", B: "กะเพรา", C: "กะเพรา"},
                        credits={C: {"site": "Gemini"}})                    # C มีเครดิตของเจ้าของ → ไม่ทับ
        self.assertEqual([x["id"] for x in p.menu(A)["siblings"]], [B, C])
        key = p.find(A, None)["photos"][0]["key"]
        r = p.select(A, key, with_siblings=True)
        self.assertEqual([x["no"] for x in r["also"]], ["2"])
        self.assertEqual(r["not_applied"][0]["why"], "กรอกแหล่งที่มาไว้แล้ว")
        self.assertEqual((self.incoming / f"{A}.jpg").read_bytes(), (self.incoming / f"{B}.jpg").read_bytes())
        self.assertFalse((self.incoming / f"{C}.jpg").exists())
        self.assertEqual(self.row(B)["source"], self.row(A)["source"])
        self.assertEqual(self.row(C)["site"], "Gemini")
        self.assertEqual(r["next"]["id"], C)                                   # B มีรูปแล้ว → ข้ามไป C

    def test_without_toggle_only_current_menu(self):
        p = self.picker(shorts={A: "กะเพรา", B: "กะเพรา"})
        p.select(A, p.find(A, None)["photos"][0]["key"])
        self.assertFalse((self.incoming / f"{B}.jpg").exists())

    def test_separate_groups_have_no_siblings(self):
        p = self.picker(shorts={A: "เมอแรงค์", B: "เมอแรงค์"})
        self.assertEqual(p.menu(A)["siblings"], [])

    def test_http_endpoints_and_locked_message(self):
        p = self.picker()
        server = pk.serve(p, 0, open_browser=False)
        port = server.server_address[1]
        threading.Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        base = f"http://127.0.0.1:{port}"

        def get(path):
            return json.loads(urllib.request.urlopen(base + path).read())

        def post(path, body):
            req = urllib.request.Request(base + path, data=json.dumps(body).encode(), headers={"Content-Type": "application/json"})
            try:
                return 200, json.loads(urllib.request.urlopen(req).read())
            except HTTPError as e:
                with e:
                    return e.code, json.loads(e.read())

        self.assertIn("เลือกรูปเมนู", urllib.request.urlopen(base + "/").read().decode("utf-8"))
        self.assertEqual(get("/api/next")["menu"]["id"], A)
        photos = get(f"/api/search?id={A}")["photos"]
        (self.dir / "~$checklist.xlsx").write_bytes(b"x")
        code, body = post("/api/select", {"id": A, "key": photos[0]["key"]})
        self.assertEqual((code, body["locked"]), (409, True))
        (self.dir / "~$checklist.xlsx").unlink()
        code, body = post("/api/select", {"id": A, "key": photos[0]["key"]})
        self.assertEqual((code, body["next"]["id"]), (200, B))
        code, body = post("/api/skip", {"id": B})
        self.assertEqual((code, body["next"]["id"]), (200, C))
        self.assertEqual(get(f"/api/menu?id={A}")["menu"]["images"], [f"{A}.jpg"])


if __name__ == "__main__":
    unittest.main()
