"""demo_analyses: ส่วนที่ไม่แตะ DB (แบ่งคะแนน, วางแผนข้อมูลย้อนหลัง, ระดับจาก analysis-rules.yml)."""
import random
import unittest
from datetime import date, timedelta

from scraper.processing.load import demo_analyses as demo

MENUS = [(f"id{i}", f"เมนู{i}", groups) for i, groups in enumerate([
    ["protein", "carb"], ["protein", "fat"], ["mineral", "vitamin"], ["carb"], ["protein", "carb", "mineral"],
    ["vitamin"], ["fat", "carb"], ["protein"],
])]


class DemoAnalysesTest(unittest.TestCase):

    def test_levels_come_from_rules_file(self):
        lv = demo.levels()
        self.assertEqual(lv[0], ("EXCELLENT", 80))
        self.assertEqual(demo.level_of(80, lv), "EXCELLENT")
        self.assertEqual(demo.level_of(79, lv), "GOOD")
        self.assertEqual(demo.level_of(0, lv), lv[-1][0])

    def test_split_stays_in_bounds_and_sums(self):
        rng = random.Random(1)
        for rest in [-5, 0, 7, 40, 75, 90]:
            parts = demo.split(rest, rng)
            self.assertEqual(len(parts), 3)
            self.assertTrue(all(0 <= p <= 25 for p in parts), parts)
            self.assertEqual(sum(parts), max(0, min(75, rest)))

    def test_plan_has_gaps_varied_scores_and_skips_real_days(self):
        today = date(2026, 10, 10)
        real = {today - timedelta(days=5)}
        rows = demo.plan(MENUS, 30, today, real, random.Random(42), demo.levels())
        dates = [r["date"] for r in rows]
        self.assertTrue(10 <= len(rows) < 30, len(rows))                 # เว้นบางวัน
        self.assertNotIn(today, dates)                                     # ไม่รวมวันนี้
        self.assertNotIn(today - timedelta(days=5), dates)                 # ข้ามวันที่มีผลจริง
        self.assertEqual(dates, sorted(dates))
        totals = [r["total"] for r in rows]
        self.assertGreater(len(set(totals)), 5)                            # มีขึ้นลง ไม่ใช่ค่าเดียว
        for r in rows:
            self.assertEqual(r["total"], sum(r["scores"]))
            self.assertTrue(all(0 <= s <= 25 for s in r["scores"]))
            self.assertEqual(sorted(r["present"] + r["missing"]), sorted(demo.GROUPS))
            self.assertTrue(2 <= len(r["meals"]) <= 4)

    def test_same_seed_same_data(self):
        today = date(2026, 10, 10)
        a = demo.plan(MENUS, 30, today, set(), random.Random(7), demo.levels())
        b = demo.plan(MENUS, 30, today, set(), random.Random(7), demo.levels())
        self.assertEqual([(r["date"], r["total"]) for r in a], [(r["date"], r["total"]) for r in b])


if __name__ == "__main__":
    unittest.main()
