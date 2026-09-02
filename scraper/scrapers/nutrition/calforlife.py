import json
import re
from datetime import datetime
from pathlib import Path
from urllib.parse import urljoin, urlparse

import pandas as pd
from bs4 import BeautifulSoup
from playwright.sync_api import Page, sync_playwright

from scraper.scrapers.base_scraper import BaseScraper
import scraper.config as _config
from scraper.config import (
    CALFORLIFE_BASE_URL,
    CALFORLIFE_DETAIL_TIMEOUT,
    CALFORLIFE_END_PAGE,
    CALFORLIFE_FOOD_PAGE_URL,
    CALFORLIFE_HEADLESS,
    CALFORLIFE_MIN_DELAY,
    CALFORLIFE_MAX_DELAY,
    CALFORLIFE_PAGE_TIMEOUT,
    CALFORLIFE_RAW_FILE,
    CALFORLIFE_SERVING_WAIT_MS,
    CALFORLIFE_START_PAGE,
    CALFORLIFE_VIEWPORT,
)

# =========================================================
# CHECKPOINT / RESUME (เพิ่มใหม่)
# -----------------------------------------------------------
# ไม่บังคับให้แก้ config.py — ถ้ามีค่านี้อยู่แล้วจะถูกใช้ทันที
# ถ้ายังไม่มี จะ fallback ไปเก็บไฟล์ checkpoint ไว้ข้าง ๆ
# CALFORLIFE_RAW_FILE และ checkpoint ทุก 5 หน้าโดย default
#
# ถ้าต้องการกำหนดเอง ให้เพิ่มใน config.py:
#   CALFORLIFE_CHECKPOINT_FILE = DATA_RAW_DIR / "calforlife_checkpoint.json"
#   CALFORLIFE_CHECKPOINT_EVERY = 5
# =========================================================

CALFORLIFE_CHECKPOINT_FILE = getattr(
    _config,
    "CALFORLIFE_CHECKPOINT_FILE",
    CALFORLIFE_RAW_FILE.parent / "calforlife_checkpoint.json",
)

CALFORLIFE_CHECKPOINT_EVERY = getattr(
    _config,
    "CALFORLIFE_CHECKPOINT_EVERY",
    5,
)


class CalforlifeScraper(BaseScraper):

    def __init__(self):

        super().__init__(
            min_delay=CALFORLIFE_MIN_DELAY,
            max_delay=CALFORLIFE_MAX_DELAY,
        )

        # ป้องกันอาหารซ้ำ (ภายใน run เดียว)
        self.seen_urls = set()

        # ป้องกันแถวข้อมูลซ้ำข้าม run (food_slug + serving_index)
        # (เพิ่มใหม่)
        self.seen_keys = set()

        # หน้าที่ scrape ครบแล้ว (สำหรับ resume) (เพิ่มใหม่)
        self.completed_pages = set()

    # =========================================================
    # HELPER
    # =========================================================

    @staticmethod
    def clean_text(text: str) -> str:

        return re.sub(
            r"\s+",
            " ",
            text or "",
        ).strip()

    @staticmethod
    def parse_number(value: str):

        if value is None:
            return None

        value = value.strip()

        if not value:
            return None

        value = value.replace(",", "")

        match = re.search(
            r"-?\d+(?:\.\d+)?",
            value,
        )

        if not match:
            return None

        try:
            return float(match.group(0))
        except ValueError:
            return None

    @staticmethod
    def extract_slug(url: str) -> str:

        path = urlparse(url).path.rstrip("/")

        if not path:
            return ""

        return path.split("/")[-1]

    @staticmethod
    def split_food_name(text: str):

        text = CalforlifeScraper.clean_text(text)

        if " - " in text:

            food_name_en, food_name_th = text.rsplit(
                " - ",
                1,
            )

            return (
                food_name_en.strip(),
                food_name_th.strip(),
            )

        return text, ""

    # =========================================================
    # ROW KEY (เพิ่มใหม่)
    # -----------------------------------------------------------
    # ใช้ food_slug + serving_index เป็น key กันข้อมูลซ้ำ
    # รองรับทั้ง dict ปกติ และแถวที่โหลดกลับมาจากไฟล์ Excel เดิม
    # (ซึ่งค่าที่ไม่มีข้อมูลจะเป็น NaN แทน None)
    # =========================================================

    @staticmethod
    def make_row_key(row: dict) -> str:

        slug = row.get("food_slug") or ""

        serving_index = row.get("serving_index")

        if serving_index is None or (
            isinstance(serving_index, float)
            and pd.isna(serving_index)
        ):
            serving_index = "NA"

        return f"{slug}|{serving_index}"

    # =========================================================
    # LIST PAGE
    # =========================================================

    def extract_food_links(
        self,
        page: Page,
        page_number: int,
    ) -> list[dict[str, object]]:

        soup = BeautifulSoup(
            page.content(),
            "html.parser",
        )

        foods = []

        cards = soup.select(
            "div.menu-block div.inner-box"
        )

        print(
            f"[CalForLife] "
            f"Page {page_number}: "
            f"Found {len(cards)} food cards"
        )

        for index, card in enumerate(
            cards,
            start=1,
        ):

            link = card.select_one(
                "a.viewcount[href]"
            )

            if not link:
                continue

            href = link.get("href", "").strip()

            if not href:
                continue

            food_url = urljoin(
                CALFORLIFE_BASE_URL,
                href,
            )

            # ป้องกัน URL ซ้ำ
            if food_url in self.seen_urls:
                continue

            self.seen_urls.add(food_url)

            raw_name = self.clean_text(
                link.get_text(
                    " ",
                    strip=True,
                )
            )

            food_name_en, food_name_th = (
                self.split_food_name(raw_name)
            )

            food_slug = self.extract_slug(
                food_url
            )

            foods.append({

                "food_name_en": food_name_en,

                "food_name_th": food_name_th,

                "food_slug": food_slug,

                "food_url": food_url,

                "page_number": page_number,

            })

            print(
                f"[CalForLife] "
                f"Food {index}/{len(cards)}: "
                f"{food_name_th}"
            )

        return foods

    # =========================================================
    # SERVING
    # =========================================================

    def get_serving_options(
        self,
        page: Page,
    ) -> list[dict[str, object]]:

        select = page.locator(
            "#nut-tb-serving"
        )

        if select.count() == 0:

            print(
                "[CalForLife] "
                "Serving selector not found"
            )

            return []

        options = select.locator(
            "option"
        )

        result = []

        for index in range(
            options.count()
        ):

            option = options.nth(index)

            value = option.get_attribute(
                "value"
            )

            serv_index = option.get_attribute(
                "serv_i"
            )

            text = self.clean_text(
                option.inner_text()
            )

            result.append({

                "serving_text": text,

                "serving_value":
                    self.parse_number(value),

                "serving_index":
                    self.parse_number(serv_index),

                "option_value": value,

            })

        return result

    def select_serving(
        self,
        page: Page,
        serving: dict[str, object],
    ) -> None:

        select = page.locator(
            "#nut-tb-serving"
        )

        select.select_option(
            value=serving["option_value"]
        )

        page.wait_for_timeout(
            CALFORLIFE_SERVING_WAIT_MS
        )

    # =========================================================
    # NUTRITION
    # =========================================================

    @staticmethod
    def get_itemprop_value(
        page: Page,
        itemprop: str,
    ):

        locator = page.locator(
            f'#nut-tb [itemprop="{itemprop}"]'
        ).first

        if locator.count() == 0:
            return None

        return CalforlifeScraper.parse_number(
            locator.inner_text()
        )

    @staticmethod
    def get_label_value(
        page: Page,
        label: str,
    ):

        """
        ใช้กับข้อมูลที่ไม่มี itemprop
        เช่น

        ไขมันไม่อิ่มตัวเชิงซ้อน
        ไขมันไม่อิ่มตัวเชิงเดี่ยว
        ไขมันทราน
        โพแทสเซียม
        น้ำตาล
        """

        paragraphs = page.locator(
            "#nut-tb p.nut-left"
        )

        for index in range(
            paragraphs.count()
        ):

            paragraph = paragraphs.nth(index)

            text = CalforlifeScraper.clean_text(
                paragraph.inner_text()
            )

            if label not in text:
                continue

            value_text = text[
                text.find(label) + len(label):
            ]

            return CalforlifeScraper.parse_number(
                value_text
            )

        return None

    @staticmethod
    def get_vitamin_dv(
        page: Page,
        label: str,
    ):

        """
        Vitamin / Mineral ใน HTML
        ไม่มี itemprop และแสดงค่าเป็น %DV
        """

        rows = page.locator(
            "#nut-tb .nut-sm-line.nut-50"
        )

        for index in range(
            rows.count()
        ):

            row = rows.nth(index)

            name = CalforlifeScraper.clean_text(
                row.locator(
                    "p.nut-left"
                ).inner_text()
            )

            if label not in name:
                continue

            value = CalforlifeScraper.parse_number(
                row.locator(
                    "p.nut-right"
                ).inner_text()
            )

            return value

        return None

    def extract_nutrition(
        self,
        page: Page,
        food: dict[str, object],
        serving: dict[str, object],
    ) -> dict[str, object]:

        return {

            # =================================================
            # FOOD
            # =================================================

            "food_name_en":
                food["food_name_en"],

            "food_name_th":
                food["food_name_th"],

            "food_slug":
                food["food_slug"],

            "food_url":
                food["food_url"],

            # =================================================
            # SERVING
            # =================================================

            "serving_text":
                serving["serving_text"],

            "serving_value":
                serving["serving_value"],

            "serving_index":
                serving["serving_index"],

            # =================================================
            # NUTRITION
            # =================================================

            "calories_kcal":
                self.get_itemprop_value(
                    page,
                    "calories",
                ),

            "fat_g":
                self.get_itemprop_value(
                    page,
                    "fatContent",
                ),

            "saturated_fat_g":
                self.get_itemprop_value(
                    page,
                    "saturatedFatContent",
                ),

            "polyunsaturated_fat_g":
                self.get_label_value(
                    page,
                    "ไขมันไม่อิ่มตัวเชิงซ้อน",
                ),

            "monounsaturated_fat_g":
                self.get_label_value(
                    page,
                    "ไขมันไม่อิ่มตัวเชิงเดี่ยว",
                ),

            "trans_fat_g":
                self.get_label_value(
                    page,
                    "ไขมันทราน",
                ),

            "cholesterol_mg":
                self.get_itemprop_value(
                    page,
                    "cholesterolContent",
                ),

            "sodium_mg":
                self.get_itemprop_value(
                    page,
                    "sodiumContent",
                ),

            "potassium_mg":
                self.get_label_value(
                    page,
                    "โพแทสเซียม",
                ),

            "carbohydrate_g":
                self.get_itemprop_value(
                    page,
                    "carbohydrateContent",
                ),

            "fiber_g":
                self.get_label_value(
                    page,
                    "ใยอาหาร",
                ),

            "sugar_g":
                self.get_label_value(
                    page,
                    "น้ำตาล",
                ),

            "protein_g":
                self.get_itemprop_value(
                    page,
                    "proteinContent",
                ),

            # =================================================
            # VITAMINS / MINERALS
            # =================================================

            "vitamin_a_dv":
                self.get_vitamin_dv(
                    page,
                    "วิตามินเอ",
                ),

            "vitamin_c_dv":
                self.get_vitamin_dv(
                    page,
                    "วิตามินซี",
                ),

            "calcium_dv":
                self.get_vitamin_dv(
                    page,
                    "แคลเซียม",
                ),

            "iron_dv":
                self.get_vitamin_dv(
                    page,
                    "เหล็ก",
                ),

            "vitamin_d_dv":
                self.get_vitamin_dv(
                    page,
                    "วิตามืนดี",
                ),

            "vitamin_b6_dv":
                self.get_vitamin_dv(
                    page,
                    "วิตามินบี 6",
                ),

            "vitamin_b12_dv":
                self.get_vitamin_dv(
                    page,
                    "วิตามินบี 12",
                ),

            "magnesium_dv":
                self.get_vitamin_dv(
                    page,
                    "แมกนีเซียม",
                ),

            # =================================================
            # META
            # =================================================

            "page_number":
                food["page_number"],

            "source":
                "CalForLife",

            "scrape_datetime":
                datetime.now().strftime(
                    "%Y-%m-%d %H:%M:%S"
                ),
        }

    # =========================================================
    # SCRAPE DETAIL
    # =========================================================

    def scrape_food_detail(
        self,
        page: Page,
        food: dict[str, object],
    ) -> list[dict[str, object]]:

        print()
        print(
            f"[CalForLife] "
            f"Opening: {food['food_name_th']}"
        )

        page.goto(
            food["food_url"],
            wait_until="domcontentloaded",
            timeout=CALFORLIFE_DETAIL_TIMEOUT,
        )

        page.wait_for_selector(
            "#nut-tb",
            timeout=CALFORLIFE_DETAIL_TIMEOUT,
        )

        servings = self.get_serving_options(
            page
        )

        if not servings:

            print(
                "[CalForLife] "
                "No serving options"
            )

            return []

        print(
            f"[CalForLife] "
            f"Found {len(servings)} servings"
        )

        results = []

        for index, serving in enumerate(
            servings,
            start=1,
        ):

            print(
                f"[CalForLife] "
                f"Serving {index}/{len(servings)}: "
                f"{serving['serving_text']}"
            )

            try:

                self.select_serving(
                    page,
                    serving,
                )

                nutrition = (
                    self.extract_nutrition(
                        page,
                        food,
                        serving,
                    )
                )

                # ---------------------------------------------
                # กันข้อมูลซ้ำด้วย food_slug + serving_index
                # (เพิ่มใหม่)
                # ---------------------------------------------

                row_key = self.make_row_key(
                    nutrition
                )

                if row_key in self.seen_keys:

                    print(
                        "[CalForLife] "
                        f"Skip duplicate row: {row_key}"
                    )

                    continue

                self.seen_keys.add(row_key)

                results.append(
                    nutrition
                )

            except Exception as error:

                print(
                    "[CalForLife][SERVING ERROR] "
                    f"{food['food_name_th']} | "
                    f"{serving['serving_text']} | "
                    f"{type(error).__name__}: "
                    f"{error}"
                )

        return results

    # =========================================================
    # CHECKPOINT / RESUME (เพิ่มใหม่)
    # =========================================================

    def load_checkpoint(self) -> list[dict[str, object]]:

        """
        โหลด checkpoint (หน้าที่ทำเสร็จแล้ว + key ที่เจอแล้ว)
        และโหลดข้อมูลเดิมจาก CALFORLIFE_RAW_FILE กลับมา
        เพื่อให้ resume ต่อได้โดยไม่เสียข้อมูลเก่า
        คืนค่าเป็น list ของแถวข้อมูลเดิม (อาจว่างเปล่า)
        """

        existing_products: list[dict[str, object]] = []

        # -----------------------------------------------------
        # โหลดไฟล์ checkpoint (หน้า + key)
        # -----------------------------------------------------

        checkpoint_path = Path(
            CALFORLIFE_CHECKPOINT_FILE
        )

        if checkpoint_path.exists():

            try:

                with open(
                    checkpoint_path,
                    "r",
                    encoding="utf-8",
                ) as file:

                    checkpoint = json.load(file)

                self.completed_pages = set(
                    checkpoint.get(
                        "completed_pages",
                        [],
                    )
                )

                self.seen_keys = set(
                    checkpoint.get(
                        "seen_keys",
                        [],
                    )
                )

                print(
                    "[CalForLife] "
                    f"Resume checkpoint found: "
                    f"{len(self.completed_pages)} page(s) done, "
                    f"{len(self.seen_keys)} row key(s) seen"
                )

            except Exception as error:

                print(
                    "[CalForLife][CHECKPOINT ERROR] "
                    f"Failed to read checkpoint: "
                    f"{type(error).__name__}: {error}"
                )

        # -----------------------------------------------------
        # โหลดข้อมูลเดิมจากไฟล์ผลลัพธ์ (ถ้ามี)
        # -----------------------------------------------------

        raw_path = Path(CALFORLIFE_RAW_FILE)

        if raw_path.exists():

            try:

                existing_df = pd.read_excel(
                    raw_path
                )

                existing_products = (
                    existing_df.to_dict(
                        "records"
                    )
                )

                print(
                    "[CalForLife] "
                    f"Loaded {len(existing_products)} "
                    f"existing row(s) from "
                    f"{raw_path.name}"
                )

                # เผื่อ checkpoint ไฟล์หาย แต่มีไฟล์ผลลัพธ์เดิมอยู่
                # ให้ seed seen_keys จากข้อมูลเดิมด้วย

                for row in existing_products:

                    self.seen_keys.add(
                        self.make_row_key(row)
                    )

            except Exception as error:

                print(
                    "[CalForLife][RESUME WARNING] "
                    f"Could not read existing "
                    f"{raw_path.name}: "
                    f"{type(error).__name__}: {error}"
                )

        return existing_products

    def save_checkpoint(
        self,
        last_page: int,
    ) -> None:

        checkpoint_path = Path(
            CALFORLIFE_CHECKPOINT_FILE
        )

        checkpoint_path.parent.mkdir(
            parents=True,
            exist_ok=True,
        )

        checkpoint = {

            "completed_pages": sorted(
                self.completed_pages
            ),

            "seen_keys": sorted(
                self.seen_keys
            ),

            "last_page": last_page,

            "updated_at":
                datetime.now().strftime(
                    "%Y-%m-%d %H:%M:%S"
                ),
        }

        try:

            with open(
                checkpoint_path,
                "w",
                encoding="utf-8",
            ) as file:

                json.dump(
                    checkpoint,
                    file,
                    ensure_ascii=False,
                    indent=2,
                )

            print(
                "[CalForLife] "
                f"Checkpoint saved -> "
                f"{checkpoint_path}"
            )

        except Exception as error:

            print(
                "[CalForLife][CHECKPOINT ERROR] "
                f"Failed to save checkpoint: "
                f"{type(error).__name__}: {error}"
            )

    # =========================================================
    # SAVE
    # =========================================================

    @staticmethod
    def save(
        products: list[dict[str, object]],
    ) -> bool:

        if not products:

            print(
                "[CalForLife] "
                "No products to save."
            )

            return True

        columns = [

            "food_name_en",
            "food_name_th",
            "food_slug",
            "food_url",

            "serving_text",
            "serving_value",
            "serving_index",

            "calories_kcal",
            "fat_g",
            "saturated_fat_g",
            "polyunsaturated_fat_g",
            "monounsaturated_fat_g",
            "trans_fat_g",
            "cholesterol_mg",
            "sodium_mg",
            "potassium_mg",
            "carbohydrate_g",
            "fiber_g",
            "sugar_g",
            "protein_g",

            "vitamin_a_dv",
            "vitamin_c_dv",
            "calcium_dv",
            "iron_dv",
            "vitamin_d_dv",
            "vitamin_b6_dv",
            "vitamin_b12_dv",
            "magnesium_dv",

            "page_number",
            "source",
            "scrape_datetime",
        ]

        data = (
            pd.DataFrame(products)
            .reindex(columns=columns)
        )

        CALFORLIFE_RAW_FILE.parent.mkdir(
            parents=True,
            exist_ok=True,
        )

        try:

            data.to_excel(
                CALFORLIFE_RAW_FILE,
                index=False,
            )

        except PermissionError:

            print(
                f"[CalForLife] "
                f"Close {CALFORLIFE_RAW_FILE.name} "
                f"in Excel, then try again."
            )

            return False

        print()
        print(
            f"[CalForLife] "
            f"Saved {len(data)} rows -> "
            f"{CALFORLIFE_RAW_FILE}"
        )

        return True

    # =========================================================
    # RUN
    # =========================================================

    def run(self) -> None:

        # -----------------------------------------------------
        # RESUME: โหลด checkpoint + ข้อมูลเดิม (เพิ่มใหม่)
        # -----------------------------------------------------

        all_products = self.load_checkpoint()

        total_pages = (
            CALFORLIFE_END_PAGE
            - CALFORLIFE_START_PAGE
            + 1
        )

        print("=" * 70)
        print("CALFORLIFE SCRAPING START")
        print("=" * 70)

        if self.completed_pages:

            print(
                f"[CalForLife] "
                f"Resuming — skipping "
                f"{len(self.completed_pages)} completed page(s)"
            )

        with sync_playwright() as playwright:

            browser = playwright.chromium.launch(
                headless=CALFORLIFE_HEADLESS
            )

            context = browser.new_context(
                viewport=CALFORLIFE_VIEWPORT
            )

            page = context.new_page()

            try:

                for page_number in range(
                    CALFORLIFE_START_PAGE,
                    CALFORLIFE_END_PAGE + 1,
                ):

                    # -----------------------------------------
                    # RESUME: ข้ามหน้าที่ทำเสร็จแล้ว (เพิ่มใหม่)
                    # -----------------------------------------

                    if page_number in self.completed_pages:

                        print(
                            f"[CalForLife] "
                            f"Page {page_number}: "
                            f"already done, skip"
                        )

                        continue

                    page_index = (
                        page_number
                        - CALFORLIFE_START_PAGE
                        + 1
                    )

                    print()
                    print("=" * 70)

                    print(
                        f"[CalForLife] "
                        f"PAGE {page_index}/{total_pages} "
                        f"(page_number={page_number})"
                    )

                    print("=" * 70)

                    list_url = (
                        CALFORLIFE_FOOD_PAGE_URL.format(
                            page_number
                        )
                    )

                    # ---------------------------------------------
                    # LIST PAGE
                    # ---------------------------------------------

                    try:

                        page.goto(
                            list_url,
                            wait_until="domcontentloaded",
                            timeout=CALFORLIFE_PAGE_TIMEOUT,
                        )

                        page.wait_for_selector(
                            "div.menu-block",
                            timeout=CALFORLIFE_PAGE_TIMEOUT,
                        )

                    except Exception as error:

                        print(
                            "[CalForLife][PAGE ERROR] "
                            f"Page {page_number} | "
                            f"{type(error).__name__}: "
                            f"{error}"
                        )

                        # หน้านี้ error ไม่ถือว่าเสร็จ
                        # จะถูกลองใหม่ใน run ถัดไป (ไม่ mark completed)

                        continue

                    # ---------------------------------------------
                    # GET FOOD LINKS
                    # ---------------------------------------------

                    foods = self.extract_food_links(
                        page,
                        page_number,
                    )

                    print(
                        f"[CalForLife] "
                        f"New foods: {len(foods)}"
                    )

                    # ---------------------------------------------
                    # DETAIL
                    # ---------------------------------------------

                    for index, food in enumerate(
                        foods,
                        start=1,
                    ):

                        print()
                        print(
                            f"[CalForLife] "
                            f"Food {index}/{len(foods)}"
                        )

                        try:

                            products = (
                                self.scrape_food_detail(
                                    page,
                                    food,
                                )
                            )

                            all_products.extend(
                                products
                            )

                            print(
                                f"[CalForLife] "
                                f"Added {len(products)} rows"
                            )

                            print(
                                f"[CalForLife] "
                                f"Total rows: "
                                f"{len(all_products)}"
                            )

                        except Exception as error:

                            print(
                                "[CalForLife][FOOD ERROR] "
                                f"{food['food_name_th']} | "
                                f"{type(error).__name__}: "
                                f"{error}"
                            )

                        self.random_delay()

                    # -----------------------------------------
                    # หน้านี้ทำเสร็จแล้ว (เพิ่มใหม่)
                    # -----------------------------------------

                    self.completed_pages.add(
                        page_number
                    )

                    # -----------------------------------------
                    # CHECKPOINT ทุก N หน้า (เพิ่มใหม่)
                    # บันทึกข้อมูลระหว่างทาง ไม่รอจนจบ 337 หน้า
                    # -----------------------------------------

                    if (
                        page_index
                        % CALFORLIFE_CHECKPOINT_EVERY
                        == 0
                    ):

                        print()
                        print(
                            f"[CalForLife] "
                            f"Checkpoint at page "
                            f"{page_number} "
                            f"({page_index}/{total_pages})"
                        )

                        self.save(all_products)

                        self.save_checkpoint(
                            page_number
                        )

            finally:

                browser.close()

        # =========================================================
        # COMPLETE
        # =========================================================

        print()
        print("=" * 70)
        print("CALFORLIFE SCRAPING COMPLETE")
        print("=" * 70)

        print(
            f"Unique foods (this run): "
            f"{len(self.seen_urls)}"
        )

        print(
            f"Total rows: {len(all_products)}"
        )

        self.save(all_products)

        # บันทึก checkpoint สุดท้ายเสมอ ไม่ว่าจะจบครบหรือหยุดกลางทาง

        self.save_checkpoint(
            CALFORLIFE_END_PAGE
        )


if __name__ == "__main__":

    CalforlifeScraper().run()