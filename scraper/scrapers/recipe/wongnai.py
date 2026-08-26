import json
import re
import pandas as pd

from datetime import datetime
from urllib.parse import urljoin

from playwright.sync_api import sync_playwright

from scraper.scrapers.base_scraper import BaseScraper

from scraper.config import (
    WONGNAI_BASE_URL,
    WONGNAI_RECIPE_API,
    WONGNAI_RECIPE_URL,
    WONGNAI_PAGE_SIZE,
    WONGNAI_MAX_PAGES,
    WONGNAI_EMPTY_PAGE_LIMIT,
    WONGNAI_CHECKPOINT_EVERY,
    WONGNAI_RAW_FILE,
    MIN_DELAY,
    MAX_DELAY,
    WONGNAI_MAX_SHOW_MORE_CLICKS,
    WONGNAI_SHOW_MORE_WAIT_MS,
)


class WongnaiScraper(BaseScraper):

    def __init__(self):
        super().__init__(
            min_delay=MIN_DELAY,
            max_delay=MAX_DELAY
        )

        self.playwright = None
        self.browser = None
        self.context = None
        self.page = None

    # =====================================================
    # UTILITY
    # =====================================================

    @staticmethod
    def clean_text(text):
        if not text:
            return ""

        text = re.sub(r"\s+", " ", str(text))
        return text.strip()

    @staticmethod
    def to_int(value):
        if value is None:
            return None

        match = re.search(r"\d+", str(value))

        if not match:
            return None

        return int(match.group())

    @staticmethod
    def absolute_url(url):
        if not url:
            return ""

        url = str(url).strip()

        if url.startswith("http://") or url.startswith("https://"):
            return url

        return urljoin(WONGNAI_BASE_URL + "/", url)

    # =====================================================
    # START BROWSER
    # =====================================================

    def start(self):

        self.playwright = sync_playwright().start()

        self.browser = self.playwright.chromium.launch(
            headless=True
        )

        self.context = self.browser.new_context(
            locale="th-TH",
            viewport={
                "width": 1440,
                "height": 900
            }
        )

        self.page = self.context.new_page()

    # =====================================================
    # CLOSE BROWSER
    # =====================================================

    def close(self):

        try:
            if self.context:
                self.context.close()
        except Exception:
            pass

        try:
            if self.browser:
                self.browser.close()
        except Exception:
            pass

        try:
            if self.playwright:
                self.playwright.stop()
        except Exception:
            pass

    # =====================================================
    # GET RECIPE LIST FROM API
    # =====================================================

    def get_recipe_list(self, page_number):

        url = (
            f"{WONGNAI_RECIPE_API}"
            f"?_v=5.132"
            f"&locale=th"
            f"&sort.type=1"
            f"&type=1"
            f"&page.number={page_number}"
            f"&page.size={WONGNAI_PAGE_SIZE}"
        )

        print()
        print("=" * 70)
        print(f"Getting API page {page_number}")
        print(url)
        print("=" * 70)

        try:
            response = self.page.request.get(
                url,
                headers={
                    "Accept": "application/json, text/plain, */*",
                    "Referer": WONGNAI_BASE_URL + "/recipes?sort.type=1&type=1",
                    "User-Agent": (
                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                        "AppleWebKit/537.36 (KHTML, like Gecko) "
                        "Chrome/151.0.0.0 Safari/537.36"
                    )
                },
                timeout=60000
            )

        except Exception as e:
            print("API request error:", e)
            return None

        print("Status:", response.status)

        if response.status != 200:
            print("API request failed")
            return None

        try:
            data = response.json()
        except Exception as e:
            print("JSON parse error:", e)
            return None

        return data

    # =====================================================
    # EXTRACT RECIPE ITEMS
    # =====================================================

    def extract_recipe_items(self, data):

        recipes = []
        seen_urls = set()

        def walk(obj):

            if isinstance(obj, dict):
                yield obj

                for value in obj.values():
                    yield from walk(value)

            elif isinstance(obj, list):
                for value in obj:
                    yield from walk(value)

        def find_first_string(item, keys):

            for key in keys:
                value = item.get(key)

                if isinstance(value, str):
                    value = self.clean_text(value)

                    if value:
                        return value

            return ""

        def extract_recipe_url(item):

            url_keys = [
                "url",
                "href",
                "link",
                "recipe_url",
                "recipeUrl",
                "canonical_url",
                "canonicalUrl"
            ]

            for key in url_keys:

                value = item.get(key)

                if not isinstance(value, str):
                    continue

                value = value.strip()

                if "/recipes/ugc/" in value:
                    return value

                if value.startswith("recipes/ugc/"):
                    return value

                if value.startswith("/recipes/ugc/"):
                    return value

            # Some API responses keep URL in nested objects.
            for value in item.values():

                if isinstance(value, dict):
                    result = extract_recipe_url(value)

                    if result:
                        return result

            return ""

        def extract_menu_id(item, recipe_url):

            id_keys = [
                "id",
                "recipe_id",
                "recipeId",
                "menu_id",
                "menuId"
            ]

            for key in id_keys:

                value = item.get(key)

                if value is not None:
                    value = self.clean_text(value)

                    if value:
                        return value

            match = re.search(
                r"/recipes/ugc/([^/?#]+)",
                recipe_url
            )

            if match:
                return match.group(1)

            return ""

        for item in walk(data):

            if not isinstance(item, dict):
                continue

            recipe_url = extract_recipe_url(item)

            if not recipe_url:
                continue

            recipe_url = self.absolute_url(recipe_url)

            if not recipe_url:
                continue

            # Only keep Wongnai UGC recipe pages.
            if "/recipes/ugc/" not in recipe_url:
                continue

            if recipe_url in seen_urls:
                continue

            menu_name = find_first_string(
                item,
                [
                    "name",
                    "title",
                    "menu_name",
                    "recipe_name",
                    "recipeName"
                ]
            )

            # Sometimes the name is inside a nested object.
            if not menu_name:

                for value in item.values():

                    if isinstance(value, dict):

                        menu_name = find_first_string(
                            value,
                            [
                                "name",
                                "title",
                                "menu_name",
                                "recipe_name",
                                "recipeName"
                            ]
                        )

                        if menu_name:
                            break

            if not menu_name:
                continue

            menu_id = extract_menu_id(
                item,
                recipe_url
            )

            recipes.append({
                "menu_id": menu_id,
                "menu_name": menu_name,
                "source_url": recipe_url
            })

            seen_urls.add(recipe_url)

        return recipes

    # =====================================================
    # DOM HELPERS
    # =====================================================

    def first_text(self, selectors):

        for selector in selectors:

            try:
                locator = self.page.locator(selector)

                if locator.count():

                    text = self.clean_text(
                        locator.first.inner_text()
                    )

                    if text:
                        return text

            except Exception:
                pass

        return ""

    def first_attribute(self, selectors, attribute):

        for selector in selectors:

            try:
                locator = self.page.locator(selector)

                if locator.count():

                    value = locator.first.get_attribute(
                        attribute
                    )

                    if value:
                        return value.strip()

            except Exception:
                pass

        return ""

    # =====================================================
    # IMAGE
    # =====================================================

    def extract_image_url(self):

        try:

            images = self.page.locator("img")

            for i in range(min(images.count(), 30)):

                img = images.nth(i)

                candidates = [
                    img.get_attribute("src"),
                    img.get_attribute("data-src"),
                    img.get_attribute("data-original")
                ]

                for src in candidates:

                    if (
                        src
                        and "img.wongnai.com" in src
                    ):
                        return src

        except Exception:
            pass

        return ""

    # =====================================================
    # TAGS
    # =====================================================

    def extract_tags(self):

        tags = []

        try:

            links = self.page.locator(
                'a[href*="/recipes/tags/"]'
            )

            for i in range(links.count()):

                tag = self.clean_text(
                    links.nth(i).inner_text()
                )

                if tag and tag not in tags:
                    tags.append(tag)

        except Exception:
            pass

        return tags

    # =====================================================
    # SERVINGS
    # =====================================================

    def extract_servings(self):

        try:

            body_text = self.clean_text(
                self.page.locator("body").inner_text()
            )

            match = re.search(
                r"สำหรับ\s*([^\n]{1,50}?)\s*ท่าน",
                body_text
            )

            if match:
                return self.clean_text(
                    f"สำหรับ {match.group(1)} ท่าน"
                )

        except Exception:
            pass

        return ""

    # =====================================================
    # INGREDIENTS
    # =====================================================

    def extract_ingredients(self):

        ingredients = []

        try:

            heading = self.page.locator(
                "h3"
            ).filter(
                has_text="ส่วนผสม"
            ).first

            if not heading.count():
                return ingredients

            # The supplied Wongnai structure is:
            # h3 -> parent -> container -> ul -> li
            container = heading.locator(
                "xpath=ancestor::div[1]"
            )

            ul = container.locator(
                "xpath=ancestor::div[1]"
            ).locator("ul").first

            if not ul.count():

                # Fallback: find the nearest following UL.
                ul = heading.locator(
                    "xpath=ancestor::div[contains(@class,'sc-117j4hs-3')][1]"
                ).locator("ul").first

            if not ul.count():
                return ingredients

            items = ul.locator("li")

            for i in range(items.count()):

                li = items.nth(i)

                spans = li.locator("span")

                name = ""
                quantity = ""

                if spans.count() >= 1:

                    name = self.clean_text(
                        spans.nth(0).inner_text()
                    )

                if spans.count() >= 2:

                    quantity = self.clean_text(
                        spans.nth(1).inner_text()
                    )

                if not name:

                    name = self.clean_text(
                        li.inner_text()
                    )

                if name:

                    ingredients.append({
                        "name": name,
                        "quantity": quantity
                    })

        except Exception as e:

            print("Ingredient error:", e)

        return ingredients

    # =====================================================
    # INSTRUCTIONS
    # =====================================================

    def extract_instructions(self):

        instructions = []

        try:

            heading = self.page.locator(
                "h3"
            ).filter(
                has_text="วิธีทำ"
            ).first

            if not heading.count():
                return instructions

            # Find the section containing the method heading.
            section = heading.locator(
                "xpath=ancestor::div[contains(@class,'sc-1b41kso-18')][1]"
            )

            if not section.count():

                section = heading.locator(
                    "xpath=ancestor::div[1]"
                )

            lis = section.locator(
                "li"
            )

            for i in range(lis.count()):

                text = self.clean_text(
                    lis.nth(i).inner_text()
                )

                # Remove "เคล็ดลับ:" from the main instruction
                # only when it appears as a separate text block.
                text = re.sub(
                    r"\s*เคล็ดลับ:\s*.*$",
                    "",
                    text
                ).strip()

                if text:
                    instructions.append(text)

        except Exception as e:

            print("Instruction error:", e)

        return instructions

    # =====================================================
    # PREP / COOK TIME
    # =====================================================

    def extract_times(self):

        prep_time = None
        cook_time = None

        try:

            body_text = self.clean_text(
                self.page.locator("body").inner_text()
            )

            prep_match = re.search(
                r"เวลาเตรียมส่วนผสม:\s*(\d+)\s*นาที",
                body_text
            )

            cook_match = re.search(
                r"เวลาปรุงอาหาร:\s*(\d+)\s*นาที",
                body_text
            )

            if prep_match:
                prep_time = int(
                    prep_match.group(1)
                )

            if cook_match:
                cook_time = int(
                    cook_match.group(1)
                )

        except Exception:
            pass

        return prep_time, cook_time

    # =====================================================
    # DESCRIPTION
    # =====================================================

    def extract_description(self):

        # First try meta description.
        description = self.first_attribute(
            [
                'meta[name="description"]',
                'meta[property="og:description"]'
            ],
            "content"
        )

        if description:
            return self.clean_text(description)

        # Fallback to visible paragraph text.
        try:

            paragraphs = self.page.locator(
                "p"
            )

            for i in range(
                min(paragraphs.count(), 20)
            ):

                text = self.clean_text(
                    paragraphs.nth(i).inner_text()
                )

                if (
                    text
                    and len(text) > 20
                ):
                    return text

        except Exception:
            pass

        return ""

    # =====================================================
    # EXTRA FIELDS
    # =====================================================

    def extract_extra_fields(self):

        state = None
        quality = None
        recipe_type = None
        published_at = None

        # These fields are not present in the HTML structure
        # supplied by the user. Try structured metadata first.
        try:

            scripts = self.page.locator(
                'script[type="application/ld+json"]'
            )

            for i in range(scripts.count()):

                raw = scripts.nth(i).inner_text()

                if not raw:
                    continue

                try:
                    data = json.loads(raw)
                except Exception:
                    continue

                objects = (
                    data
                    if isinstance(data, list)
                    else [data]
                )

                for obj in objects:

                    if not isinstance(obj, dict):
                        continue

                    if not published_at:

                        published_at = (
                            obj.get("datePublished")
                            or obj.get("dateCreated")
                        )

                    if not recipe_type:

                        recipe_type = (
                            obj.get("recipeCategory")
                            or obj.get("recipeCuisine")
                        )

        except Exception:
            pass

        return {
            "state": state,
            "quality": quality,
            "recipe_type": recipe_type,
            "published_at": published_at
        }

    # =====================================================
    # SCRAPE DETAIL
    # =====================================================

    def scrape_recipe_detail(self, recipe):

        url = recipe["source_url"]

        print()
        print("-" * 70)
        print(
            f"Scraping: {recipe['menu_name']}"
        )
        print(url)
        print("-" * 70)

        try:

            self.page.goto(
                url,
                wait_until="domcontentloaded",
                timeout=60000
            )

            # Give React time to render the recipe.
            self.page.wait_for_timeout(1500)

            try:

                self.page.locator(
                    "h1"
                ).first.wait_for(
                    state="visible",
                    timeout=10000
                )

            except Exception:
                pass

        except Exception as e:

            print("Page error:", e)
            return None

        # -------------------------------------------------
        # MENU NAME
        # -------------------------------------------------

        menu_name = self.first_text(
            ["h1"]
        )

        if not menu_name:
            menu_name = recipe["menu_name"]

        # -------------------------------------------------
        # IMAGE
        # -------------------------------------------------

        image_url = self.extract_image_url()

        # -------------------------------------------------
        # TAGS
        # -------------------------------------------------

        tags = self.extract_tags()

        # -------------------------------------------------
        # SERVINGS
        # -------------------------------------------------

        servings = self.extract_servings()

        # -------------------------------------------------
        # INGREDIENTS
        # -------------------------------------------------

        ingredients = self.extract_ingredients()

        # -------------------------------------------------
        # INSTRUCTIONS
        # -------------------------------------------------

        instructions = self.extract_instructions()

        # -------------------------------------------------
        # TIMES
        # -------------------------------------------------

        prep_time, cook_time = (
            self.extract_times()
        )

        # -------------------------------------------------
        # DESCRIPTION
        # -------------------------------------------------

        description = self.extract_description()

        # -------------------------------------------------
        # EXTRA
        # -------------------------------------------------

        extra = self.extract_extra_fields()

        # -------------------------------------------------
        # RETURN
        # -------------------------------------------------

        return {

            "menu_id":
                recipe["menu_id"],

            "menu_name":
                menu_name,

            "tags":
                " | ".join(tags),

            "description":
                description,

            "image_url":
                image_url,

            "servings":
                servings,

            "ingredients":
                ingredients,

            "instructions":
                instructions,

            "prep_time_minutes":
                prep_time,

            "cook_time_minutes":
                cook_time,

            "state":
                extra["state"],

            "quality":
                extra["quality"],

            "recipe_type":
                extra["recipe_type"],

            "published_at":
                extra["published_at"],

            "source":
                "Wongnai",

            "source_url":
                url,

            "scraped_at":
                datetime.now().isoformat(
                    timespec="seconds"
                )
        }

    def get_recipe_list_from_ui(self):

        print("Opening Wongnai recipe list page...")

        self.page.goto(
            WONGNAI_RECIPE_URL,
            wait_until="domcontentloaded",
            timeout=60000
        )
        self.page.wait_for_timeout(3000)

        print("List URL:", self.page.url)
        print("Page title:", self.page.title())

        body_text = self.clean_text(
            self.page.locator("body").inner_text()
        )

        print("Body preview:", body_text[:500])
        print("All links:", self.page.locator("a").count())
        print(
            "Recipe links:",
            self.page.locator(
                'a[href*="recipes/ugc/"]'
            ).count()
        )
        print(
            "Buttons:",
            self.page.locator("button").all_inner_texts()
        )

        recipe_selector = (
            'a[href^="/recipes/ugc/"], '
            'a[href^="recipes/ugc/"]'
        )

        recipes = {}
        no_new_data_count = 0

        for click_number in range(
            WONGNAI_MAX_SHOW_MORE_CLICKS + 1
        ):
            links = self.page.locator(recipe_selector)

            for index in range(links.count()):
                link = links.nth(index)

                href = link.get_attribute("href")
                menu_name = self.clean_text(link.inner_text())

                if not href or not menu_name:
                    continue

                source_url = self.absolute_url(href)

                match = re.search(
                    r"/recipes/ugc/([a-f0-9]{32})",
                    source_url
                )

                if not match:
                    continue

                recipes[source_url] = {
                    "menu_id": match.group(1),
                    "menu_name": menu_name,
                    "source_url": source_url
                }

            print(
                f"Show More clicks: {click_number} | "
                f"Unique recipes: {len(recipes)}"
            )

            show_more = self.page.get_by_role(
                "button",
                name="Show More"
            )

            if not show_more.count():
                print("Show More button not found. Stop.")
                break

            link_count_before = links.count()

            try:
                show_more.last.scroll_into_view_if_needed()
                show_more.last.click()
                self.page.wait_for_timeout(
                    WONGNAI_SHOW_MORE_WAIT_MS
                )
            except Exception as error:
                print("Cannot click Show More:", error)
                break

            link_count_after = self.page.locator(
                recipe_selector
            ).count()

            if link_count_after <= link_count_before:
                no_new_data_count += 1
                print(
                    f"No new menu after click "
                    f"({no_new_data_count}/3)"
                )
            else:
                no_new_data_count = 0

            if no_new_data_count >= 3:
                print("No more menus loaded. Stop.")
                break

            self.random_delay()

        return list(recipes.values())

    # =====================================================
    # RUN
    # =====================================================

    def run(self):

        self.start()

        try:
            # =============================================
            # STEP 1: GET RECIPE LIST
            # =============================================

            all_recipes = self.get_recipe_list_from_ui()

            # =============================================
            # REMOVE DUPLICATES
            # =============================================
            unique = {}

            for recipe in all_recipes:
                key = recipe.get("source_url") or recipe.get("menu_id")

                if key:
                    unique[key] = recipe

            all_recipes = list(unique.values())

            print()
            print(f"Total unique recipes: {len(all_recipes)}")

            if not all_recipes:
                print("No recipe list data found.")
                return

            # =============================================
            # STEP 2: DETAIL
            # =============================================
            results = []

            for index, recipe in enumerate(all_recipes, start=1):
                print()
                print(f"[{index}/{len(all_recipes)}]")

                result = self.scrape_recipe_detail(recipe)

                if result:
                    results.append(result)

                    if len(results) % WONGNAI_CHECKPOINT_EVERY == 0:
                        self.save(results)
                        print(f"Checkpoint saved: {len(results)} recipes")

                    print("OK:", result["menu_name"])
                    print("Ingredients:", len(result["ingredients"]))
                    print("Instructions:", len(result["instructions"]))
                else:
                    print("FAILED:", recipe["source_url"])

                self.random_delay()

            # =============================================
            # SAVE
            # =============================================
            self.save(results)

        finally:
            self.close()

    # =====================================================
    # SAVE EXCEL
    # =====================================================

    def save(self, results):

        if not results:

            print(
                "No data to save."
            )

            return

        columns = [

            "menu_id",
            "menu_name",
            "tags",
            "description",
            "image_url",
            "servings",
            "ingredients",
            "instructions",
            "prep_time_minutes",
            "cook_time_minutes",
            "state",
            "quality",
            "recipe_type",
            "published_at",
            "source",
            "source_url",
            "scraped_at"

        ]

        df = pd.DataFrame(
            results
        )

        # Make sure every requested column exists.
        for column in columns:

            if column not in df.columns:
                df[column] = None

        # Lists/dicts need JSON serialization for Excel.
        df["ingredients"] = (
            df["ingredients"]
            .apply(
                lambda x: json.dumps(
                    x if isinstance(x, list) else [],
                    ensure_ascii=False
                )
            )
        )

        df["instructions"] = (
            df["instructions"]
            .apply(
                lambda x: json.dumps(
                    x if isinstance(x, list) else [],
                    ensure_ascii=False
                )
            )
        )

        df = df.reindex(
            columns=columns
        )

        # Ensure output directory exists.
        WONGNAI_RAW_FILE.parent.mkdir(
            parents=True,
            exist_ok=True
        )

        df.to_excel(
            WONGNAI_RAW_FILE,
            index=False
        )

        print()
        print("=" * 70)
        print(
            "WONGNAI SCRAPING COMPLETE"
        )
        print("=" * 70)

        print(
            f"Rows: {len(df)}"
        )

        print(
            f"Output: {WONGNAI_RAW_FILE}"
        )