"""กฎจัดหมู่อาหารของวัตถุดิบ (build_food_groups.classify_rule)

    python -m unittest scraper.tests.test_food_groups
"""

import unittest

from scraper.processing.match.build_food_groups import classify_rule


def groups(name: str) -> tuple[str, list[str]] | None:
    r = classify_rule(name)
    return None if r is None else (r["kind"], r["groups"])


class FoodGroupRuleTest(unittest.TestCase):

    def test_main_groups(self):
        self.assertEqual(groups("หมูสับ"), ("food", ["protein"]))
        self.assertEqual(groups("ข้าวสวย"), ("food", ["carb"]))
        self.assertEqual(groups("คะน้า"), ("food", ["mineral"]))
        self.assertEqual(groups("สับปะรด"), ("food", ["vitamin"]))
        self.assertEqual(groups("น้ำมันพืช"), ("food", ["fat"]))

    def test_multiple_groups(self):
        self.assertEqual(groups("ถั่วลิสงคั่ว"), ("food", ["protein", "fat"]))
        self.assertEqual(groups("หมูสามชั้น"), ("food", ["protein", "fat"]))
        self.assertEqual(groups("มอซซาเรลล่าชีส"), ("food", ["protein", "fat"]))

    def test_seasonings_and_herbs_have_no_group(self):
        for name in ["น้ำปลา", "น้ำตาลทราย", "เกลือป่น", "ซอสหอยนางรม", "น้ำมันหอย", "ผงปรุงรสไก่", "ข้าวคั่ว",
                     "ปลาร้า", "น้ำส้มสายชู"]:
            self.assertEqual(groups(name)[1], [], name)
            self.assertEqual(groups(name)[0], "seasoning", name)
        for name in ["กระเทียม", "หอมแดง", "ตะไคร้", "พริกขี้หนู", "ผักชี", "ใบกะเพรา"]:
            self.assertEqual(groups(name), ("herb", []), name)
        self.assertEqual(groups("น้ำเปล่า"), ("water", []))
        self.assertEqual(groups("น้ำซุปไก่"), ("water", []))

    def test_words_inside_other_words(self):
        self.assertEqual(groups("ผักบุ้ง"), ("food", ["mineral"]))            # "กบ"
        self.assertEqual(groups("ปลายข้าวหอมมะลิ"), ("food", ["carb"]))      # "ปลา"
        self.assertEqual(groups("ปลาหมึกกล้วย"), ("food", ["protein"]))       # "กล้วย"
        self.assertEqual(groups("ปลาทับทิม"), ("food", ["protein"]))          # "ทับทิม"
        self.assertEqual(groups("แครอทหั่นเส้น"), ("food", ["mineral"]))      # "เส้น"
        self.assertEqual(groups("เนื้อทุเรียน"), ("food", ["vitamin"]))       # "เนื้อ"
        self.assertEqual(groups("ถั่วงอก"), ("food", ["mineral"]))            # "ถั่ว"
        self.assertEqual(groups("มะม่วงหิมพานต์อบ"), ("food", ["protein", "fat"]))
        self.assertEqual(groups("แป้งสาลีดูรัม"), ("food", ["carb"]))         # "รัม"
        self.assertEqual(groups("แก้วมังกร"), ("food", ["vitamin"]))          # "แก้ว"

    def test_food_word_before_seasoning_word_wins(self):
        self.assertEqual(groups("มะม่วงแก้วขมิ้น"), ("food", ["vitamin"]))
        self.assertEqual(groups("ปลาทูน่ากระป๋องในน้ำเกลือ"), ("food", ["protein"]))

    def test_thai_spelling_variant(self):
        self.assertEqual(groups("นํ้าตาลทราย")[0], "seasoning")  # นิคหิต + ไม้โท + สระอา

    def test_unknown_returns_none(self):
        self.assertIsNone(classify_rule("ฮ่วยซัว"))


if __name__ == "__main__":
    unittest.main()
