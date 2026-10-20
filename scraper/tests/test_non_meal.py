"""เมนูที่ไม่ใช่มื้ออาหาร: กฎจัดประเภท (profiling.non_meal_recipes) + เครื่องมือรูปไม่นับ/ไม่อัปโหลด + checklist ชีตแยก
— ไฟล์ชั่วคราว ไม่แตะ DB

    python -m unittest scraper.tests.test_non_meal
"""

import tempfile
import unittest
from pathlib import Path

from PIL import Image

from scraper.processing.images import build_checklist, check_images, common
from scraper.processing.profiling import non_meal_recipes as nm

A = "11111111-1111-4111-8111-111111111111"
B = "22222222-2222-4222-8222-222222222222"
CREDIT = {"source": "https://www.pexels.com/photo/1/", "site": "pexels", "photographer": "Ann"}


class ClassifyTest(unittest.TestCase):
    def test_category_by_tag_then_name(self):
        self.assertEqual(nm.classify("วิธีทำ มาร์การิต้า", ["เมนูค็อกเทล", "เมนูเครื่องดื่ม"]), "cocktail")
        self.assertEqual(nm.classify("วิธีทำ ชานมไข่มุก", ["เมนูเครื่องดื่ม", "เมนูของหวาน"]), "drink")
        self.assertEqual(nm.classify("วิธีทำ ขนมชั้น", ["ขนมไทย"]), "dessert")
        self.assertEqual(nm.classify("วิธีทำน้ำเต้าหู้ เมนูสำหรับคนรักสุขภาพ", ["เมนูต้ม", "น้ำเต้าหู้"]), "drink")
        self.assertIsNone(nm.classify("วิธีทำ น้ำพริกกะปิ ปลาทู", ["เมนูน้ำพริก"]))
        self.assertIsNone(nm.classify("วิธีทำ น้ำซุปกระดูกหมู", ["เมนูซุป"]))
        self.assertEqual(nm.classify("วิธีทำ กล้วยฉาบ หวานกรอบ", ["เมนูทอด"]), "snack")
        self.assertEqual(nm.classify("วิธีทำ มะม่วงแช่อิ่ม", ["เมนูหมักดอง"]), "snack")
        self.assertIsNone(nm.classify("วิธีทำ แคบหมู สูตรกรอบพอง", ["เมนูทอด", "อาหารว่าง"]))
        self.assertIsNone(nm.classify("วิธีทำ ข้าวเกรียบปากหม้อ", ["ของกินเล่น"]))
        self.assertIsNone(nm.classify("วิธีทำ กะเพราหมู", ["เมนูกะเพรา"]))

    def test_keep_list_wins(self):
        rows = [("1730f645-0000-4000-8000-000000000000", "วิธีทำ สาคูไส้หมู", ["ขนมไทย", "เมนูของหวาน"]),
                ("aaaaaaaa-0000-4000-8000-000000000000", "วิธีทำ ขนมชั้น", ["ขนมไทย"])]
        self.assertEqual([i[0][:8] for i in nm.build(rows)], ["aaaaaaaa"])
        self.assertIn("aaaaaaaa-0000-4000-8000-000000000000  # ของหวาน — วิธีทำ ขนมชั้น", nm.render(nm.build(rows)))

    def test_generated_file_matches_backend_resource(self):
        ids = common._id_list(common.NON_MEAL)
        self.assertGreater(len(ids), 100)
        self.assertTrue(all(common.UUID_RE.match(i) for i in ids))
        self.assertFalse({i[:8] for i in ids} & set(nm.KEEP))


class SwitchTest(unittest.TestCase):
    def yml(self, text: str) -> Path:
        p = Path(tempfile.mkdtemp()) / "application.yml"
        p.write_text(text, encoding="utf-8")
        return p

    def test_reads_exclude_under_non_meal_only(self):
        on = self.yml("app:\n  recipe-quality:\n    exclude-suspects: true\n  non-meal:\n    # comment\n    exclude: true\n")
        off = self.yml("app:\n  non-meal:\n    ids-file: x\n    exclude: false   # ปิด\n")
        other = self.yml("app:\n  non-meal:\n    ids-file: x\n  other:\n    exclude: true\n")
        self.assertTrue(common.non_meal_enabled(on))
        self.assertFalse(common.non_meal_enabled(off))
        self.assertFalse(common.non_meal_enabled(other))
        self.assertFalse(common.non_meal_enabled(Path(tempfile.mkdtemp()) / "missing.yml"))
        self.assertEqual(common.non_meal_ids(common.NON_MEAL, off), set())

    def test_backend_switch_is_on(self):
        self.assertTrue(common.non_meal_enabled())
        self.assertTrue(common.non_meal_ids() <= common.hidden_ids())


class ImageToolsTest(unittest.TestCase):
    def test_non_meal_images_kept_but_not_counted_or_ready(self):
        d = Path(tempfile.mkdtemp())
        for mid in (A, B):
            Image.new("RGB", (800, 600), (200, 30, 30) if mid == A else (1, 2, 3)).save(d / f"{mid}.jpg")
        rows = {mid: {"id": mid, "short": "x", "type": "ผัด", **CREDIT} for mid in (A, B)}
        rep = check_images.inspect(d, rows, hidden=set(), non_meal={B})
        self.assertEqual(rep.total, 1)
        self.assertEqual(set(rep.ready), {A})
        self.assertEqual(rep.non_meal, [f"{B}.jpg"])
        self.assertEqual(rep.bad_name, [])
        self.assertIn("ไม่ใช่มื้ออาหาร", check_images.render(rep))
        self.assertTrue((d / f"{B}.jpg").exists())

    def test_checklist_second_sheet_keeps_values(self):
        path = Path(tempfile.mkdtemp()) / "checklist.xlsx"
        meal = {"id": A, "full": "กะเพรา", "short": "กะเพรา", "likes": 0, "spins": 0}
        dessert = {"id": B, "full": "ขนมชั้น", "short": "ขนมชั้น", "likes": 0, "spins": 0, **CREDIT, "note": "เลือกแล้ว"}
        build_checklist.write_xlsx([meal], path, [dessert])
        from openpyxl import load_workbook
        self.assertEqual(load_workbook(path).sheetnames, ["เมนู", common.HIDDEN_SHEET])
        rows = common.read_checklist(path)
        self.assertEqual(set(rows), {A, B})
        self.assertEqual(rows[B]["note"], "เลือกแล้ว")
        self.assertEqual(rows[B]["photographer"], "Ann")


if __name__ == "__main__":
    unittest.main()
