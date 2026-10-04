"""section_list / content_root ของ Aroifin scraper — โครง HTML จำลองจากหน้าจริง (2026-10-03).

    python -m unittest scraper.tests.test_aroifin_sections
"""

import unittest

from bs4 import BeautifulSoup

from scraper.scrapers.recipe.aroifin import AroifinScraper

ING = ("วัตถุดิบ", "ส่วนผสม")
STEPS = ("วิธีทำ", "ขั้นตอน")

# เหมือน /recipes/crispy-chicken-green-curry-pizza/ — วัตถุดิบ 3 กลุ่ม, ตามด้วยวิธีทำ, TIPS, บทความที่เกี่ยวข้อง
PIZZA = """
<article>
  <h2>สูตรพิซซ่าแกงเขียวหวานไก่กรอบ</h2>
  <ul><li>เวลาเตรียม: ≈ 15 นาที</li></ul>
  <h2>วัตถุดิบแป้งพิซซ่า</h2>
  <ul><li>แป้งสำหรับทำพิซซ่า 1 กิโลกรัม</li><li>ยีสต์ 6 กรัม</li></ul>
  <h2>วัตถุดิบซอสเขียวหวาน</h2>
  <ul><li>พริกแกงเขียวหวาน 100 กรัม</li><li>กะทิกล่อง 400 มิลลิลิตร</li></ul>
  <h2>วัตถุดิบตกแต่งหน้าพิซซ่า</h2>
  <ul><li>ไก่ทอดกรอบหั่นชิ้น 50 กรัม</li></ul>
  <h2>วิธีทำพิซซ่าแกงเขียวหวานไก่กรอบ</h2>
  <ul><li>1 นวดแป้ง</li><li>2 อบ</li></ul>
  <h3>TIPS</h3>
  <ul><li>ใส่น้ำแป้งข้าวโพด</li></ul>
  <h4>บทความที่เกี่ยวข้อง</h4>
  <ul><li>วิธีทำ พิซซ่ากะเพราหมูสับ</li></ul>
</article>
"""

# เหมือน /recipes/blackchin-tilapia-thai-fish-cakes/ — ทั้งวัตถุดิบและวิธีทำมี 2 กลุ่ม
FISH_CAKE = """
<article>
  <h2>วัตถุดิบพริกแกงแดง</h2><ul><li>พริกชี้ฟ้าแห้ง 800 กรัม</li><li>กะปิ 50 กรัม</li></ul>
  <h2>วัตถุดิบทอดมัน</h2><ul><li>เนื้อปลาหมอคางดำ 7 กิโลกรัม</li></ul>
  <h2>วิธีทำพริกแกงแดง</h2><ul><li>1 แช่พริก</li></ul>
  <h2>วิธีทำทอดมัน</h2><ul><li>1 ขอดเกล็ดปลา</li><li>2 ทอด</li></ul>
  <h3>TIPS</h3><ul><li>ควักไส้ปลา</li></ul>
</article>
"""

# เหมือน /recipes/grilled-sticky-rice-with-egg/ — มี <article> ว่างของ widget อยู่ก่อนเนื้อหาจริง
EMPTY_ARTICLE = """
<html><body>
  <article class="widget"></article>
  <main>
    <div><h2>วัตถุดิบ ข้าวจี่ทาไข่</h2><div class="sep"></div>
      <ul><li><div>ข้าวเหนียว 1 กิโลกรัม</div></li><li><div>ไข่ไก่ 3 ฟอง</div></li></ul></div>
    <div><h2>วิธีทำ ข้าวจี่ทาไข่</h2><ul><li>1 นึ่งข้าว</li></ul></div>
    <h3>TIPS</h3>
  </main>
</body></html>
"""


def soup(html: str) -> BeautifulSoup:
    return BeautifulSoup(html, "html.parser")


class SectionListTest(unittest.TestCase):
    def setUp(self):
        self.s = AroifinScraper()

    def test_collects_every_ingredient_group(self):
        items = self.s.section_list(soup(PIZZA), ING)
        self.assertEqual(items, ["แป้งสำหรับทำพิซซ่า 1 กิโลกรัม", "ยีสต์ 6 กรัม", "พริกแกงเขียวหวาน 100 กรัม",
                                 "กะทิกล่อง 400 มิลลิลิตร", "ไก่ทอดกรอบหั่นชิ้น 50 กรัม"])

    def test_steps_stop_before_tips_and_related_articles(self):
        self.assertEqual(self.s.section_list(soup(PIZZA), STEPS), ["1 นวดแป้ง", "2 อบ"])

    def test_multi_group_steps(self):
        page = soup(FISH_CAKE)
        self.assertIn("เนื้อปลาหมอคางดำ 7 กิโลกรัม", self.s.section_list(page, ING))
        self.assertEqual(len(self.s.section_list(page, ING)), 3)
        self.assertEqual(self.s.section_list(page, STEPS), ["1 แช่พริก", "1 ขอดเกล็ดปลา", "2 ทอด"])

    def test_no_matching_heading(self):
        self.assertEqual(self.s.section_list(soup("<article><h2>อื่นๆ</h2><ul><li>x</li></ul></article>"), ING), [])

    def test_nested_list_items_are_not_duplicated(self):
        html = "<h2>วัตถุดิบ</h2><ul><li>น้ำจิ้ม<ul><li>พริก</li></ul></li><li>หมู</li></ul><h2>วิธีทำ</h2>"
        self.assertEqual(self.s.section_list(soup(html), ING), ["น้ำจิ้ม พริก", "หมู"])


# เหมือน /recipes/fried-catfish-with-crispy-crumbs/ — หัวข้อวิธีทำถูกตั้งชื่อว่า "วัตถุดิบ..." ที่ต้นทาง
MISFILED_STEPS = """
<article>
  <h2>วัตถุดิบ</h2>
  <ul><li>ปลาดุก 6 ตัว</li><li>เกลือ 1 ช้อนโต๊ะ</li></ul>
  <h2>วัตถุดิบปลาดุกทอด</h2>
  <ul><li>1 นำปลาดุกมาคลุกกับเกลือให้ทั่ว แล้วใช้ผิวมะกรูดถูเอาเมือกออก</li>
      <li>2 ตั้งกระทะ ใส่น้ำมันให้ท่วม ใส่ปลาดุกลงไปทอดจนเหลืองกรอบ</li></ul>
  <h3>TIPS</h3><ul><li>ทอดไฟกลาง</li></ul>
</article>
"""


class RecipeSectionsTest(unittest.TestCase):
    def test_numbered_method_under_ingredient_heading_moves_to_steps(self):
        ingredients, steps = AroifinScraper().recipe_sections(soup(MISFILED_STEPS))
        self.assertEqual(ingredients, ["ปลาดุก 6 ตัว", "เกลือ 1 ช้อนโต๊ะ"])
        self.assertEqual(len(steps), 2)
        self.assertTrue(steps[0].startswith("1 นำปลาดุก"))

    def test_quantities_starting_with_digits_stay_ingredients(self):
        self.assertFalse(AroifinScraper.looks_like_steps(["2 ฟอง", "3 ช้อนโต๊ะ"]))

    def test_step_heading_variants(self):
        # /recipes/thai-dessert-kanom-kai-hong/ ("วิธีการทำ"), /mango-sheet/ ("วิธีทํา" นิคหิต+สระอา),
        # /oliang-yok-lor/ ("วิธีชง")
        html = ("<h2>วัตถุดิบ</h2><ul><li>มะม่วง 1 กิโลกรัม</li></ul>"
                "<h2>วิธีทํามะม่วงกวน</h2><ul><li>1 ผ่าครึ่งมะม่วง</li></ul>"
                "<h2>วิธีการทำไส้</h2><ul><li>1 นึ่งถั่ว</li></ul>"
                "<h2>วิธีชงโอเลี้ยง</h2><ul><li>1 ตักผงกาแฟ</li></ul><h3>TIPS</h3><ul><li>x</li></ul>")
        _, steps = AroifinScraper().recipe_sections(soup(html))
        self.assertEqual(steps, ["1 ผ่าครึ่งมะม่วง", "1 นึ่งถั่ว", "1 ตักผงกาแฟ"])

    def test_normal_page_unchanged(self):
        ingredients, steps = AroifinScraper().recipe_sections(soup(PIZZA))
        self.assertEqual(len(ingredients), 5)
        self.assertEqual(steps, ["1 นวดแป้ง", "2 อบ"])


class ContentRootTest(unittest.TestCase):
    def test_skips_empty_article(self):
        page = soup(EMPTY_ARTICLE)
        root = AroifinScraper.content_root(page)
        self.assertEqual(root.name, "main")
        s = AroifinScraper()
        self.assertEqual(s.section_list(root, ING), ["ข้าวเหนียว 1 กิโลกรัม", "ไข่ไก่ 3 ฟอง"])
        self.assertEqual(s.section_list(root, STEPS), ["1 นึ่งข้าว"])

    def test_prefers_article_with_headings(self):
        self.assertEqual(AroifinScraper.content_root(soup(PIZZA)).name, "article")


if __name__ == "__main__":
    unittest.main()
