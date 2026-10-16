"""สคริปต์อัปโหลดรูปเมนู (scraper.processing.load.recipe_images) — Cloudinary / DB / pg_dump เป็นของปลอมทั้งหมด

    python -m unittest scraper.tests.test_recipe_images_upload
"""

import io
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from PIL import Image

from scraper.processing.images import check_images, common
from scraper.processing.load import recipe_images as up

A = "11111111-1111-4111-8111-111111111111"
B = "22222222-2222-4222-8222-222222222222"
C = "33333333-3333-4333-8333-333333333333"


class FakeCloudinary:
    def __init__(self, used_percent=10.0, limit=25):
        self.uploads, self.destroyed, self.usage_calls = [], [], 0
        self.used_percent, self.limit = used_percent, limit

    def usage(self):
        self.usage_calls += 1
        return {"credits": {"usage": 2.5, "limit": self.limit, "used_percent": self.used_percent}}

    def upload(self, data, menu_id):
        self.uploads.append(menu_id)
        n = len(self.uploads)
        return {"public_id": f"kinrai/recipes/recipe_{menu_id}",
                "secure_url": f"https://res.cloudinary.com/demo/image/upload/v{n}/kinrai/recipes/recipe_{menu_id}.webp"}

    def destroy(self, public_id):
        self.destroyed.append(public_id)
        return "ok"


class FakeDb(up.Db):
    def __init__(self):
        self.rows: dict[str, dict] = {}
        self.applied: list[dict] = []
        self.cleared: list[list[str]] = []

    def has_columns(self):
        return True

    def current(self, ids):
        return {i: dict(self.rows[i]) for i in ids if i in self.rows}

    def apply(self, updates):
        self.applied.append(dict(updates))
        for mid, (url, credit) in updates.items():
            self.rows[mid] = {"url": url, "credit": credit}
        return len(updates)

    def clear(self, ids):
        self.cleared.append(list(ids))
        return sum(1 for i in ids if self.rows.pop(i, None))


def image(path: Path, size=(1600, 900), color=(180, 40, 20)) -> Path:
    Image.new("RGB", size, color).save(path)
    return path


class UploadTest(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        self.manifest = self.dir / "manifest.csv"
        self.rows = {mid: {"id": mid, "short": f"เมนู{i}", "type": "ผัด", "source": f"https://www.pexels.com/photo/{i}/",
                           "site": "Pexels", "photographer": f"ช่างภาพ {i}"} for i, mid in enumerate((A, B, C))}
        self.rows[C].update(source="")   # C ยังไม่กรอกแหล่งที่มา → ไม่อัปโหลด
        image(self.dir / f"{A}.jpg")
        image(self.dir / f"{B}.png", (500, 700), (10, 120, 40))
        image(self.dir / f"{C}.jpg", color=(1, 1, 1))
        self.cloud, self.db, self.dumps, self.log = FakeCloudinary(), FakeDb(), [], []

    def run_(self, commit, **kw):
        report = check_images.inspect(self.dir, self.rows)
        return up.run(commit, client=self.cloud, db=self.db, dumper=lambda label: self.dumps.append(label) or Path("x.dump"),
                      report=report, rows=self.rows, manifest_path=self.manifest, out=self.log.append, **kw)

    def test_dry_run_touches_nothing(self):
        self.assertEqual(self.run_(False), 0)
        self.assertEqual((self.cloud.uploads, self.cloud.usage_calls, self.dumps, self.db.applied), ([], 0, [], []))
        self.assertFalse(self.manifest.exists())
        self.assertIn("อัปโหลด 2", self.log[0])

    def test_commit_then_rerun_does_not_upload_again(self):
        self.assertEqual(self.run_(True), 0)
        self.assertEqual(sorted(self.cloud.uploads), [A, B])
        self.assertEqual(self.dumps, ["upload"])
        self.assertEqual(self.db.rows[A]["credit"], {"site": "Pexels", "photographer": "ช่างภาพ 0", "url": "https://www.pexels.com/photo/0/"})
        self.assertTrue(self.db.rows[A]["url"].startswith("https://res.cloudinary.com/"))
        man = up.read_manifest(self.manifest)
        self.assertEqual(set(man), {A, B})
        self.assertEqual(man[A]["public_id"], f"kinrai/recipes/recipe_{A}")
        self.assertEqual(man[A]["sha256"], common.sha256_file(self.dir / f"{A}.jpg"))
        self.assertIn("DB แถวที่เปลี่ยน 2", self.log[-1])
        self.log.clear()
        self.assertEqual(self.run_(True), 0)                       # รอบสอง: ไม่มีอะไรเปลี่ยน
        self.assertEqual(len(self.cloud.uploads), 2)
        self.assertEqual(self.dumps, ["upload"])                  # ไม่ dump / ไม่เขียน DB ซ้ำ
        self.assertIn("ไม่เปลี่ยน (ข้าม) 2", self.log[0])

    def test_changed_image_is_uploaded_again_over_the_same_public_id(self):
        self.run_(True)
        old = up.read_manifest(self.manifest)[A]
        image(self.dir / f"{A}.jpg", color=(0, 90, 200))          # เปลี่ยนรูป ชื่อเดิม
        self.run_(True)
        self.assertEqual((len(self.cloud.uploads), self.cloud.uploads[-1]), (3, A))   # อัปโหลดเฉพาะ A ซ้ำ
        new = up.read_manifest(self.manifest)[A]
        self.assertEqual(new["public_id"], old["public_id"])
        self.assertNotEqual(new["sha256"], old["sha256"])
        self.assertNotEqual(self.db.rows[A]["url"], old["secure_url"])

    def test_credit_only_change_updates_db_without_upload(self):
        self.run_(True)
        self.rows[B]["photographer"] = "ชื่อใหม่"
        self.run_(True)
        self.assertEqual(len(self.cloud.uploads), 2)
        self.assertEqual(self.db.rows[B]["credit"]["photographer"], "ชื่อใหม่")
        self.assertEqual(list(self.db.applied[-1]), [B])

    def test_ai_image_credit_stored_without_link_or_photographer(self):
        self.rows[C].update(site="Canva", source="", photographer="")
        self.run_(True)
        self.assertIn(C, self.cloud.uploads)
        self.assertEqual(self.db.rows[C]["credit"], {"site": "Canva", "ai": True})

    def test_other_site_credit_stored_with_license(self):
        self.rows[C].update(site="PxHere", source="https://pxhere.com/th/photo/9", license="CC0", photographer="")
        self.run_(True)
        self.assertEqual(self.db.rows[C]["credit"], {"site": "PxHere", "url": "https://pxhere.com/th/photo/9", "license": "CC0"})

    def test_magnific_credit_links_home_page(self):
        self.rows[C].update(site="Magnific", source="https://www.magnific.com/th/p_1.htm", license="", photographer="jcomp")
        self.run_(True)
        self.assertEqual(self.db.rows[C]["credit"], {"site": "Magnific.com", "photographer": "jcomp", "url": "https://www.magnific.com",
                                                     "page": "https://www.magnific.com/th/p_1.htm", "style": "designed-by"})

    def test_stops_when_usage_would_pass_limit(self):
        self.cloud.used_percent = 69.99
        with mock.patch.object(up, "usage_after", return_value=(70.5, "credits 17.5/25")):
            self.assertEqual(self.run_(True), 3)
        self.assertEqual((self.cloud.uploads, self.dumps, self.db.applied), ([], [], []))
        self.assertFalse(self.manifest.exists())

    def test_limit_uploads_in_batches(self):
        self.run_(True, limit=1)
        self.assertEqual(len(self.cloud.uploads), 1)
        self.run_(True, limit=1)
        self.assertEqual(sorted(self.cloud.uploads), [A, B])

    def test_prepare_crops_center_square_max_1200_webp(self):
        data, size = up.prepare(self.dir / f"{A}.jpg")
        self.assertEqual(size, (900, 900))
        big = image(self.dir / "big.jpg", (3000, 2000))
        data, size = up.prepare(big)
        self.assertEqual(size, (1200, 1200))
        self.assertEqual(Image.open(io.BytesIO(data)).format, "WEBP")

    def test_usage_after(self):
        pct, _ = up.usage_after({"credits": {"usage": 5, "limit": 25, "used_percent": 20.0}}, 2_500_000_000)
        self.assertAlmostEqual(pct, 30.0)

    def test_remove_dry_run_then_commit(self):
        self.run_(True)
        up.remove([A], False, client=self.cloud, db=self.db, dumper=lambda l: Path("x"), manifest_path=self.manifest, out=self.log.append)
        self.assertEqual((self.cloud.destroyed, self.db.cleared), ([], []))
        up.remove([A], True, client=self.cloud, db=self.db, dumper=lambda l: Path("x"), manifest_path=self.manifest, out=self.log.append)
        self.assertEqual(self.cloud.destroyed, [f"kinrai/recipes/recipe_{A}"])
        self.assertNotIn(A, self.db.rows)
        self.assertEqual(set(up.read_manifest(self.manifest)), {B})

    def test_real_client_never_destroys_outside_recipes_folder(self):
        client = up.Cloudinary(common.CloudinaryCreds("demo", "key", "secret"))
        with self.assertRaises(ValueError):
            client.destroy("kinrai/avatars/user_1")

    def test_signature_matches_cloudinary_docs_example(self):
        client = up.Cloudinary(common.CloudinaryCreds("demo", "1234", "abcd"))
        with mock.patch.object(up.time, "time", return_value=1315060510):
            p = client._signed({"public_id": "sample_image", "eager": "w_400,h_300,c_pad|w_260,h_200,c_crop"})
        self.assertEqual(p["signature"], "bfd09f95f331f558cbd1320e67aa8d488770583e")


if __name__ == "__main__":
    unittest.main()
