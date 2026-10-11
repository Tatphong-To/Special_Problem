"""scraper.db — ส่วนที่ไม่แตะ DB: แปลงพารามิเตอร์เป็นค่าคงที่ SQL, ห่อคำสั่งที่มีผลลัพธ์, อ่านแถว JSON

    python -m unittest scraper.tests.test_db
"""

import unittest
import uuid
from datetime import date, datetime, timezone
from decimal import Decimal

from scraper import db


class LiteralTest(unittest.TestCase):
    def test_values(self):
        self.assertEqual(db.lit(None), "NULL")
        self.assertEqual(db.lit(True), "TRUE")
        self.assertEqual(db.lit(3), "3")
        self.assertEqual(db.lit(Decimal("60.5")), "60.5")
        self.assertEqual(db.lit("it's"), "'it''s'")
        self.assertEqual(db.lit("back\\slash"), "'back\\slash'")              # standard_conforming_strings = on
        self.assertEqual(db.lit(date(2026, 1, 2)), "'2026-01-02'")
        self.assertEqual(db.lit(datetime(2026, 1, 2, 8, 0, tzinfo=timezone.utc)), "'2026-01-02T08:00:00+00:00'")
        self.assertEqual(db.lit(uuid.UUID(int=1)), "'00000000-0000-0000-0000-000000000001'")
        self.assertEqual(db.lit(["a", "b"]), "ARRAY['a','b']")
        self.assertEqual(db.lit((1, "x")), "(1,'x')")
        self.assertEqual(db.lit({"k": "ไทย"}), "'{\"k\": \"ไทย\"}'")
        with self.assertRaises(ValueError):
            db.lit("nul\x00")

    def test_mogrify_positional_named_and_percent(self):
        self.assertEqual(db.mogrify("SELECT %s, %s LIKE 'a%%'", (1, "o'k")), "SELECT 1, 'o''k' LIKE 'a%'")
        self.assertEqual(db.mogrify("WHERE a = %(a)s AND b = %(a)s", {"a": 2}), "WHERE a = 2 AND b = 2")
        self.assertEqual(db.mogrify("LIKE 'http%%'"), "LIKE 'http%%'")    # ไม่มีพารามิเตอร์ = ส่งตามเดิม (เหมือน psycopg2)
        self.assertEqual(db.mogrify("SELECT %s", ["%s"]), "SELECT '%s'")   # ค่าที่แทนแล้วไม่ถูกแทนซ้ำ
        with self.assertRaises(db.DatabaseError):
            db.mogrify("SELECT %s, %s", (1,))


class WrapAndRowTest(unittest.TestCase):
    def test_statements_with_results_are_wrapped(self):
        for sql in ("SELECT 1", "  with x as (select 1) select * from x;", "INSERT INTO t VALUES (1) RETURNING id",
                    "-- c\nUPDATE t SET a = 1 RETURNING a"):
            self.assertTrue(db.Cursor._wrap(sql)[1], sql)
        for sql in ("UPDATE t SET a = 1", "DELETE FROM t", "SET TRANSACTION READ ONLY", "CREATE TEMP TABLE t (a int)"):
            self.assertFalse(db.Cursor._wrap(sql)[1], sql)
        self.assertNotIn(";", db.Cursor._wrap("SELECT 1;")[0])

    def test_row_types_and_duplicate_column_names(self):
        row = db._row('{"count": 3, "count": 4, "w": 60.5, "ok": true, "d": "2026-10-11", "ts": "2026-10-11T08:00:00+07:00", '
                      '"j": {"a": [1, {"b": 2}]}, "arr": ["x"], "n": null, "t": "ต้มยำ"}')
        self.assertEqual(row[:2], (3, 4))
        self.assertEqual(row[2], Decimal("60.5"))
        self.assertIs(row[3], True)
        self.assertEqual(row[4], date(2026, 10, 11))
        self.assertEqual(row[5].utcoffset().total_seconds(), 7 * 3600)
        self.assertEqual(row[6], {"a": [1, {"b": 2}]})
        self.assertEqual(row[7:], (["x"], None, "ต้มยำ"))


if __name__ == "__main__":
    unittest.main()
