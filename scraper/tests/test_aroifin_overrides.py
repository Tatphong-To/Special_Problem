"""override ค่าที่เว็บต้นทางผิดเอง ตอน clean aroifin

    python -m unittest scraper.tests.test_aroifin_overrides
"""

import tempfile
import unittest
from pathlib import Path

import pandas as pd

from scraper.processing.clean.aroifin_clean import apply_overrides, load_overrides


def write(rows: str) -> Path:
    f = tempfile.NamedTemporaryFile("w", suffix=".csv", delete=False, encoding="utf-8-sig")
    f.write("source_url,field,value,reason\n" + rows)
    f.close()
    return Path(f.name)


class OverrideTest(unittest.TestCase):
    def test_replaces_only_matching_recipe(self):
        recipes = pd.DataFrame({"source_url": ["u1", "u2"], "description": ["ผิด", "ถูก"]})
        applied = apply_overrides(recipes, load_overrides(write("u1,description,คำอธิบายที่ถูก,x\n")))
        self.assertEqual(applied, 1)
        self.assertEqual(recipes["description"].tolist(), ["คำอธิบายที่ถูก", "ถูก"])

    def test_unknown_url_changes_nothing(self):
        recipes = pd.DataFrame({"source_url": ["u1"], "description": ["เดิม"]})
        self.assertEqual(apply_overrides(recipes, load_overrides(write("zz,description,x,y\n"))), 0)
        self.assertEqual(recipes["description"].tolist(), ["เดิม"])

    def test_only_whitelisted_fields(self):
        with self.assertRaises(ValueError):
            load_overrides(write("u1,menu_name,x,y\n"))

    def test_missing_file_means_no_overrides(self):
        self.assertEqual(load_overrides(Path("does-not-exist.csv")), {})


if __name__ == "__main__":
    unittest.main()
