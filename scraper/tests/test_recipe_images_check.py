"""ตรวจรูปเมนูใน incoming/ (scraper.processing.images.check_images) — ไฟล์ชั่วคราว ไม่แตะ DB / Cloudinary

    python -m unittest scraper.tests.test_recipe_images_check
"""

import tempfile
import unittest
from pathlib import Path

from PIL import Image

from scraper.processing.images import check_images, common

A = "11111111-1111-4111-8111-111111111111"
B = "22222222-2222-4222-8222-222222222222"
C = "33333333-3333-4333-8333-333333333333"
D = "44444444-4444-4444-8444-444444444444"
E = "55555555-5555-4555-8555-555555555555"
CREDIT = {"source": "https://www.pexels.com/photo/1/", "site": "pexels", "photographer": "Ann"}


def rows(**credits) -> dict:
    out = {}
    for i, mid in enumerate((A, B, C, D, E)):
        out[mid] = {"id": mid, "short": f"เมนู{i}", "type": "ผัด" if i < 3 else "แกง", **credits.get(mid, CREDIT)}
    return out


def image(path: Path, size=(800, 600), color=(200, 30, 30), fmt=None) -> Path:
    Image.new("RGB", size, color).save(path, fmt)
    return path


class CheckImagesTest(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())

    def test_good_image_is_ready_and_counted_by_type(self):
        image(self.dir / f"{A}.jpg")
        image(self.dir / f"{B}.PNG", color=(1, 2, 3))
        rep = check_images.inspect(self.dir, rows())
        self.assertEqual(set(rep.ok), {A, B})
        self.assertEqual(rep.ready[A], {"site": "Pexels", "photographer": "Ann", "url": "https://www.pexels.com/photo/1/"})
        self.assertEqual(rep.problems, 0)
        text = check_images.render(rep)
        self.assertIn("ทำแล้ว 2/5", text)
        self.assertIn("ผัด 2/3", text)
        self.assertIn("แกง 0/2", text)

    def test_wrong_name_and_extension(self):
        image(self.dir / "ต้มยำ.jpg")
        image(self.dir / "99999999-9999-4999-8999-999999999999.jpg")   # รูปแบบ id ถูก แต่ไม่มีใน checklist
        (self.dir / f"{A}.gif").write_bytes(b"GIF89a")
        rep = check_images.inspect(self.dir, rows())
        self.assertEqual(sorted(rep.bad_name), ["99999999-9999-4999-8999-999999999999.jpg", "ต้มยำ.jpg"])
        self.assertEqual(rep.bad_ext, [f"{A}.gif"])
        self.assertEqual(rep.ok, {})

    def test_duplicate_id(self):
        image(self.dir / f"{A}.jpg")
        image(self.dir / f"{A}.webp", fmt="WEBP")
        rep = check_images.inspect(self.dir, rows())
        self.assertEqual(sorted(rep.duplicate_ids[A]), [f"{A}.jpg", f"{A}.webp"])
        self.assertNotIn(A, rep.ok)

    def test_not_an_image_too_small_too_big(self):
        (self.dir / f"{A}.jpg").write_text("not really a jpeg", encoding="utf-8")
        image(self.dir / f"{B}.jpg", size=(1200, 399))
        big = self.dir / f"{C}.png"
        big.write_bytes(b"\0" * (common.MAX_BYTES + 1))
        rep = check_images.inspect(self.dir, rows())
        self.assertEqual(rep.not_image, [f"{A}.jpg"])
        self.assertEqual(rep.too_small, [(f"{B}.jpg", 1200, 399)])
        self.assertEqual(rep.too_big[0][0], f"{C}.png")
        self.assertEqual(rep.ok, {})

    def test_missing_source(self):
        image(self.dir / f"{A}.jpg")
        image(self.dir / f"{B}.jpg", color=(9, 9, 9))
        r = rows(**{A: {"source": "", "site": "", "photographer": ""},
                    B: {"source": "www.pexels.com/x", "site": "Unsplash", "photographer": ""}})
        rep = check_images.inspect(self.dir, r)
        self.assertEqual(set(rep.ok), {A, B})
        self.assertEqual(rep.ready, {})
        self.assertEqual(rep.missing_credit[A], ["เว็บ / เครื่องมือ AI"])
        self.assertEqual(rep.missing_credit[B], ["แหล่งที่มา (ลิงก์หน้ารูป — เฉพาะรูปจากเว็บ)", "ชื่อช่างภาพ (เฉพาะรูปจากเว็บ)"])
        self.assertIn("ยังไม่กรอกแหล่งที่มา", check_images.render(rep))

    def test_ai_tool_needs_only_the_tool_name(self):
        image(self.dir / f"{A}.jpg")
        image(self.dir / f"{B}.jpg", color=(9, 9, 9))
        r = rows(**{A: {"source": "", "site": "  Microsoft   Designer ", "photographer": ""},
                    B: {"source": "", "site": "pexels", "photographer": ""}})   # เว็บรูปฟรียังต้องมีลิงก์ + ช่างภาพ
        rep = check_images.inspect(self.dir, r)
        self.assertEqual(rep.ready, {A: {"site": "Microsoft Designer", "ai": True}})
        self.assertEqual(set(rep.missing_credit), {B})

    def test_other_image_sites_need_link_and_license(self):
        for i, mid in enumerate((A, B, C, D, E)):
            image(self.dir / f"{mid}.png", color=(i * 40, 10, 10))
        r = rows(**{
            A: {"site": "PxHere", "source": "https://pxhere.com/th/photo/1", "license": "cc0", "photographer": ""},
            B: {"site": "Flickr", "source": "https://www.flickr.com/photos/x/1", "license": "CC BY 2.0", "photographer": ""},
            C: {"site": "Wikimedia Commons", "source": "https://commons.wikimedia.org/wiki/File:x.jpg",
                "license": "CC BY-NC-SA 4.0", "photographer": "Bo"},
            D: {"site": "PicJumbo", "source": "https://picjumbo.com/x", "license": "", "photographer": "jcomp"},
            E: {"site": "Gemini (Imagen)", "source": "", "license": "", "photographer": ""}})
        rep = check_images.inspect(self.dir, r, hidden=set())
        self.assertEqual(rep.ready[A], {"site": "PxHere", "url": "https://pxhere.com/th/photo/1", "license": "CC0"})
        self.assertEqual(rep.missing_credit[B], ["ชื่อช่างภาพ (เฉพาะรูปจากเว็บ)"])          # CC BY ต้องให้เครดิตผู้สร้าง
        self.assertEqual(rep.ready[C]["license"], "CC BY-NC-SA 4.0")                        # NC = เตือน แต่ยังอัปโหลดได้
        self.assertIn("NC", rep.license_warn[C])
        self.assertEqual(rep.missing_credit[D], [common.HEADERS["license"]])   # ชื่ออื่น = เว็บรูป
        self.assertEqual(rep.license_warn[D], "ไม่ได้กรอกใบอนุญาต")
        self.assertEqual(rep.ready[E], {"site": "Gemini (Imagen)", "ai": True})
        self.assertNotIn(E, rep.license_warn)
        text = check_images.render(rep)
        self.assertIn("ใบอนุญาต", text)
        self.assertIn("NC ห้ามใช้เชิงพาณิชย์", text)

    def test_magnific_freepik_designed_by_credit(self):
        image(self.dir / f"{A}.png")
        image(self.dir / f"{B}.png", color=(9, 9, 9))
        image(self.dir / f"{C}.png", color=(90, 9, 9))
        page = "https://www.magnific.com/th/photo_10401102.htm"
        r = rows(**{A: {"site": "magnific", "source": page, "license": "", "photographer": "jcomp"},
                    B: {"site": "Freepik.com", "source": "https://www.freepik.com/free-photo/x_1.htm", "license": "", "photographer": ""},
                    C: {"site": "Magnific", "source": "", "license": "", "photographer": "jcomp"}})
        rep = check_images.inspect(self.dir, r, hidden=set())
        self.assertEqual(rep.ready[A], {"site": "Magnific.com", "photographer": "jcomp", "url": "https://www.magnific.com",
                                        "page": page, "style": "designed-by"})
        self.assertEqual(rep.missing_credit[B], [common.HEADERS["photographer"]])   # ใบอนุญาตบังคับชื่อผู้สร้าง
        self.assertEqual(rep.missing_credit[C], [common.HEADERS["source"]])
        self.assertEqual(rep.license_warn, {})                                         # ไม่ต้องกรอกใบอนุญาต

    def test_cc_by_without_version_warned(self):
        self.assertIn("เวอร์ชัน", common.license_warning("CC BY"))
        self.assertIn("เวอร์ชัน", common.license_warning("CC BY-SA"))
        for ok in ("CC BY 2.0", "cc by-sa 4.0", "CC BY-SA 3.0 Unported", "CC BY 3.0 th", "CC0", "Public Domain"):
            self.assertIsNone(common.license_warning(ok), ok)

    def test_nd_license_warned(self):
        image(self.dir / f"{A}.png")
        rep = check_images.inspect(self.dir, rows(**{A: {"site": "Flickr", "source": "https://flickr.com/p/1",
                                                          "license": "CC BY-ND 2.0", "photographer": "Ann"}}), hidden=set())
        self.assertIn(A, rep.ready)
        self.assertIn("ND", rep.license_warn[A])

    def test_old_checklist_headers_still_read(self):
        from openpyxl import Workbook
        wb = Workbook()
        ws = wb.active
        ws.append(["id", "แหล่งที่มา (ลิงก์หน้ารูป)", "เว็บ", "ชื่อช่างภาพ"])
        ws.append([A, "https://www.pexels.com/photo/1/", "Pexels", "Ann"])
        wb.save(self.dir / "old.xlsx")
        row = common.read_checklist(self.dir / "old.xlsx")[A]
        self.assertEqual((row["source"], row["site"], row["photographer"]), ("https://www.pexels.com/photo/1/", "Pexels", "Ann"))

    def test_hidden_menu_not_counted_and_not_ready(self):
        image(self.dir / f"{A}.jpg")
        image(self.dir / f"{B}.jpg", color=(9, 9, 9))
        rep = check_images.inspect(self.dir, rows(), hidden={B})
        self.assertEqual(rep.total, 4)
        self.assertEqual(set(rep.ready), {A})
        self.assertEqual(rep.hidden, [f"{B}.jpg"])
        self.assertEqual(rep.bad_name, [])
        self.assertIn("ซ่อนแล้ว", check_images.render(rep))

    def test_same_pixels_on_two_menus_is_only_a_warning(self):
        image(self.dir / f"{A}.png")
        image(self.dir / f"{B}.png")   # พิกเซลเดียวกัน คนละไฟล์ (PNG ไม่ lossy)
        image(self.dir / f"{C}.jpg", color=(0, 0, 0))
        rep = check_images.inspect(self.dir, rows())
        self.assertEqual(rep.same_pixels, [sorted([A, B])])
        self.assertEqual(set(rep.ready), {A, B, C})
        self.assertIn("เหมือนกันทุกพิกเซล", check_images.render(rep))


if __name__ == "__main__":
    unittest.main()
