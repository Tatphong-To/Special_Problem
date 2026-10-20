"""เครื่องมือรูปอ่านชั้นทับของแอดมิน (recipe_override, /admin/menus) — DB จำลองด้วย mock ไม่แตะ DB จริง

    python -m unittest scraper.tests.test_admin_overrides
"""

import tempfile
import unittest
from pathlib import Path
from unittest import mock

from PIL import Image

from scraper.processing.images import check_images, common

A = "11111111-1111-4111-8111-111111111111"   # แอดมินซ่อน
B = "22222222-2222-4222-8222-222222222222"   # อยู่ใน suspect แต่แอดมินเปิดทับ
C = "33333333-3333-4333-8333-333333333333"   # แอดมินเปลี่ยนรูปแล้ว
D = "44444444-4444-4444-8444-444444444444"   # ปกติ
OV = {A: {"visibility": "HIDDEN", "short_name": "", "admin_image": False},
      B: {"visibility": "SHOWN", "short_name": "ชื่อใหม่", "admin_image": False},
      C: {"visibility": "", "short_name": "", "admin_image": True}}
CREDIT = {"source": "https://www.pexels.com/photo/1/", "site": "pexels", "photographer": "Ann"}


class AdminOverridesTest(unittest.TestCase):
    def test_hidden_ids_adds_admin_hidden_and_removes_admin_shown(self):
        with mock.patch.object(common, "admin_overrides", return_value=OV), \
             mock.patch.object(common, "suspect_ids", return_value={B}), \
             mock.patch.object(common, "non_meal_ids", return_value=set()):
            self.assertEqual(common.hidden_ids(), {A})
        self.assertEqual(common.admin_image_ids(OV), {C})
        self.assertEqual(common.admin_shown_ids(OV), {B})

    def test_no_table_or_db_means_no_overrides(self):
        with mock.patch.object(common, "psql", side_effect=RuntimeError("db down")):
            self.assertEqual(common.admin_overrides(), {})
        with mock.patch.object(common, "psql", return_value="f\n"):
            self.assertEqual(common.admin_overrides(), {})

    def test_check_images_skips_admin_hidden_and_admin_image_but_counts_shown(self):
        d = Path(tempfile.mkdtemp())
        for mid in (A, B, C, D):
            Image.new("RGB", (800, 600), (len(mid) * 3 % 255, 10, 10)).save(d / f"{mid}.jpg")
        rows = {mid: {"id": mid, "short": mid[:4], "type": "ผัด", **CREDIT} for mid in (A, B, C, D)}
        with mock.patch.object(common, "admin_overrides", return_value=OV), \
             mock.patch.object(common, "suspect_ids", return_value={B}), \
             mock.patch.object(common, "non_meal_ids", return_value=set()):
            rep = check_images.inspect(d, rows)
        self.assertEqual(set(rep.ready), {B, D})                  # B เปิดทับ → ต้องมีรูป
        self.assertEqual(rep.hidden, [f"{A}.jpg"])
        self.assertEqual(rep.admin_image, [f"{C}.jpg"])
        self.assertIn("แอดมินเปลี่ยนรูป", check_images.render(rep, rows))


class AdminSettingsTest(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        self.file = self.dir / "non-meal.txt"
        self.file.write_text(f"# --- ของหวาน (1)\n{A}  # ของหวาน — ขนมชั้น\n# --- ค็อกเทล (1)\n{B}  # ค็อกเทล — โมจิโต้\n",
                             encoding="utf-8")
        self.yml = self.dir / "application.yml"
        self.yml.write_text("app:\n  non-meal:\n    exclude: true\n", encoding="utf-8")

    def test_categories_from_settings(self):
        self.assertEqual(common.non_meal_categories(self.file), {A: "ของหวาน", B: "ค็อกเทล"})
        self.assertEqual(common.non_meal_ids(self.file, self.yml, {}), {A, B})
        self.assertEqual(common.non_meal_ids(self.file, self.yml, {"non-meal.categories": ["ค็อกเทล"]}), {B})
        self.assertEqual(common.non_meal_ids(self.file, self.yml, {"non-meal.exclude": False}), set())

    def test_no_table_means_no_settings(self):
        with mock.patch.object(common, "psql", side_effect=RuntimeError("db down")):
            self.assertEqual(common.admin_settings(), {})


if __name__ == "__main__":
    unittest.main()
