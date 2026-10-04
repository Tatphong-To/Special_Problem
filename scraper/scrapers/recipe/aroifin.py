"""Polite recipe collector for Aroifin's public category and tag pages."""

from __future__ import annotations

import hashlib
import json
import re
from datetime import datetime
from typing import Iterable
from urllib.parse import urljoin, urlparse

import pandas as pd
import requests
from bs4 import BeautifulSoup, Tag

from scraper.config import (
    AROIFIN_BASE_URL,
    AROIFIN_CATEGORIES,
    AROIFIN_CHECKPOINT_EVERY,
    AROIFIN_MAX_PAGES_PER_COLLECTION,
    AROIFIN_RAW_FILE,
    AROIFIN_TAGS,
    MAX_DELAY,
    MIN_DELAY,
)
from scraper.scrapers.base_scraper import BaseScraper


HEADINGS = ["h2", "h3", "h4"]
INGREDIENT_KEYWORDS = ("วัตถุดิบ", "ส่วนผสม")
STEP_KEYWORDS = ("วิธีทำ", "วิธีการทำ", "วิธีชง", "ขั้นตอน")
STEP_ITEM = re.compile(r"^\d{1,2}\s+\S")
STEP_MIN_AVG_LEN = 25


class AroifinAccessError(RuntimeError):
    """The source declined a request and collection must stop."""


class AroifinScraper(BaseScraper):
    """Collect recipe URLs from public listings, then scrape their details."""

    def __init__(self):
        super().__init__(min_delay=MIN_DELAY, max_delay=MAX_DELAY)
        self.session = requests.Session()
        self.session.headers.update({
            "User-Agent": "RecommendMenuProject/1.0 (academic project)",
            "Accept-Language": "th-TH,th;q=0.9,en;q=0.8",
        })

    @staticmethod
    def clean_text(value: object) -> str:
        return re.sub(r"\s+", " ", str(value or "")).strip()

    @staticmethod
    def absolute_url(url: str) -> str:
        return urljoin(f"{AROIFIN_BASE_URL}/", url)

    @staticmethod
    def recipe_id(url: str) -> str:
        return hashlib.md5(url.encode("utf-8")).hexdigest()

    def fetch_soup(self, url: str) -> BeautifulSoup:
        response = self.session.get(url, timeout=30)

        if response.status_code in {401, 403, 429}:
            raise AroifinAccessError(
                f"Aroifin declined {url} (HTTP {response.status_code}). "
                "Stop the run and obtain authorised access before continuing."
            )

        response.raise_for_status()
        return BeautifulSoup(response.text, "html.parser")

    @staticmethod
    def listing_url(kind: str, slug: str, page_number: int) -> str:
        if kind == "tag":
            base = f"{AROIFIN_BASE_URL}/recipe_tags/{slug}/"
        else:
            base = f"{AROIFIN_BASE_URL}/recipe-category/{slug}/"

        return base if page_number == 1 else f"{base}page/{page_number}/"

    def extract_recipe_urls(self, soup: BeautifulSoup) -> dict[str, str]:
        recipes: dict[str, str] = {}

        card_selector = (
            "li.post-card a[href*='/recipes/'], "
            "li.fusion-post-cards-grid-column a[href*='/recipes/']"
        )

        for anchor in soup.select(card_selector):
            href = anchor.get("href")
            if not href:
                continue

            url = self.absolute_url(href)
            path = urlparse(url).path.rstrip("/")

            if not path.startswith("/recipes/") or path == "/recipes":
                continue

            name = self.clean_text(anchor.get_text(" ", strip=True))
            if name:
                recipes[url] = name

        return recipes

    def collect_listing_urls(self) -> list[dict[str, str]]:
        collections: list[tuple[str, str]] = [
            ("tag", tag) for tag in AROIFIN_TAGS
        ] + [
            ("category", category) for category in AROIFIN_CATEGORIES
        ]
        recipes: dict[str, dict[str, str]] = {}

        for kind, slug in collections:
            print(f"Collecting {kind}: {slug}")

            for page_number in range(1, AROIFIN_MAX_PAGES_PER_COLLECTION + 1):
                url = self.listing_url(kind, slug, page_number)
                try:
                    soup = self.fetch_soup(url)
                except requests.HTTPError as error:
                    response = error.response
                    if response is not None and response.status_code == 404:
                        if page_number == 1:
                            print(
                                "  Collection URL not found; check this tag/category "
                                "slug in scraper/config.py"
                            )
                        else:
                            print(f"  Page {page_number}: not found (end of collection)")
                        break
                    raise

                found = self.extract_recipe_urls(soup)

                print(f"  Page {page_number}: {len(found)} recipe links")
                if not found:
                    break

                for recipe_url, menu_name in found.items():
                    recipes.setdefault(recipe_url, {
                        "menu_id": self.recipe_id(recipe_url),
                        "menu_name": menu_name,
                        "source_url": recipe_url,
                    })

                self.random_delay()

        return list(recipes.values())

    @staticmethod
    def first_meta(soup: BeautifulSoup, *selectors: str) -> str:
        for selector in selectors:
            element = soup.select_one(selector)
            if element and element.get("content"):
                return str(element["content"]).strip()
        return ""

    def section_groups(self, soup: BeautifulSoup, keywords: Iterable[str]) -> list[list[str]]:
        """Lists of every consecutive section whose heading matches a keyword.

        Recipes split ingredients/steps into groups, each under its own heading
        ("วัตถุดิบแป้งพิซซ่า" -> "วัตถุดิบซอส" -> ...). Collect them all, stopping
        at the first heading that does not match (e.g. "วิธีทำ..." or "TIPS").
        """
        keywords = tuple(keywords)

        def matches(node: Tag) -> bool:
            # "วิธีทํา" (นิคหิต+สระอา) ที่บางหน้าพิมพ์ = "วิธีทำ"
            text = self.clean_text(node.get_text(" ", strip=True)).replace("ํา", "ำ")
            return any(keyword in text for keyword in keywords)

        heading = next((node for node in soup.find_all(HEADINGS) if matches(node)), None)
        if not isinstance(heading, Tag):
            return []

        groups: list[list[str]] = []
        for node in heading.find_all_next([*HEADINGS, "ul", "ol"]):
            if node.name in HEADINGS:
                if node is not heading and not matches(node):
                    break
                continue
            if node.find_parent(["ul", "ol"]) is not None:
                continue  # nested list — already read through its parent <li>
            items = [text for item in node.find_all("li", recursive=False)
                     if (text := self.clean_text(item.get_text(" ", strip=True)))]
            if items:
                groups.append(items)

        return groups

    def section_list(self, soup: BeautifulSoup, keywords: Iterable[str]) -> list[str]:
        return [item for group in self.section_groups(soup, keywords) for item in group]

    @staticmethod
    def looks_like_steps(items: list[str]) -> bool:
        """Numbered sentences ("1 นำปลาดุกมาคลุก...") — some pages put the method under a
        heading that says "วัตถุดิบ..." by mistake."""
        return (bool(items) and all(STEP_ITEM.match(item) for item in items)
                and sum(map(len, items)) / len(items) >= STEP_MIN_AVG_LEN)

    def recipe_sections(self, content: BeautifulSoup | Tag) -> tuple[list[str], list[str]]:
        """(ingredients, instructions); method lists filed under an ingredient heading move to instructions."""
        ingredients: list[str] = []
        misfiled: list[str] = []
        for group in self.section_groups(content, INGREDIENT_KEYWORDS):
            (misfiled if self.looks_like_steps(group) else ingredients).extend(group)
        return ingredients, misfiled + self.section_list(content, STEP_KEYWORDS)

    @staticmethod
    def content_root(soup: BeautifulSoup) -> BeautifulSoup | Tag:
        """<article>/<main> that actually holds the recipe headings — some pages carry
        an unrelated empty <article> (embedded widget) before the real content."""
        for candidate in (soup.select_one("article"), soup.select_one("main")):
            if candidate is not None and candidate.find(HEADINGS):
                return candidate
        return soup

    @staticmethod
    def ingredient_item(text: str) -> dict[str, str]:
        quantity = re.search(
            r"(?:\d{1,3}(?:,\d{3})+|\d+)(?:[./]\d+)?\s*"
            r"(?:กรัม|กก\.?|กิโลกรัม|มล\.?|มิลลิลิตร|ลิตร|ช้อนชา|"
            r"ช้อนโต๊ะ|ถ้วย|ฟอง|ลูก|หัว|กลีบ|ก้าน|ใบ|กำ)",
            text,
        )
        return {
            "name": AroifinScraper.clean_text(text.replace(quantity.group(), "")) if quantity else text,
            "quantity": quantity.group() if quantity else "",
        }

    @staticmethod
    def extract_number(soup: BeautifulSoup, label: str) -> int | None:
        text = soup.get_text(" ", strip=True)
        match = re.search(rf"{label}\s*[:：]?\s*(?:≈\s*)?(\d+)", text)
        return int(match.group(1)) if match else None

    @staticmethod
    def extract_servings(soup: BeautifulSoup) -> str:
        text = soup.get_text(" ", strip=True)
        match = re.search(r"สำหรับ\s*[:：]?\s*(\d+(?:\s*[-–]\s*\d+)?\s*เสิร์ฟ)", text)
        return match.group(1) if match else ""

    def scrape_recipe_detail(self, recipe: dict[str, str]) -> dict[str, object]:
        soup = self.fetch_soup(recipe["source_url"])
        content = self.content_root(soup)
        title_element = content.select_one("h1") or soup.select_one("h1")
        title = self.clean_text(
            title_element.get_text(" ", strip=True) if title_element else ""
        )
        ingredients, instructions = self.recipe_sections(content)
        tags = []

        for anchor in content.select('a[href*="recipe_tags"], a[href*="recipe-category"]'):
            tag = self.clean_text(anchor.get_text(" ", strip=True))
            if tag and tag not in tags:
                tags.append(tag)

        time_element = soup.select_one("time[datetime]")
        image = self.first_meta(soup, 'meta[property="og:image"]')
        if not image:
            image_tag = content.select_one("img[src]")
            image = image_tag.get("src", "") if image_tag else ""

        return {
            "menu_id": recipe["menu_id"],
            "menu_name": title or recipe["menu_name"],
            "tags": " | ".join(tags),
            "description": self.first_meta(soup, 'meta[name="description"]', 'meta[property="og:description"]'),
            "image_url": self.absolute_url(image) if image else "",
            "servings": self.extract_servings(content),
            "ingredients": [self.ingredient_item(item) for item in ingredients],
            "instructions": instructions,
            "prep_time_minutes": self.extract_number(content, "เวลาเตรียม"),
            "cook_time_minutes": self.extract_number(content, "เวลาปรุง"),
            "state": None,
            "quality": None,
            "recipe_type": None,
            "published_at": (
                time_element.get("datetime") if time_element else
                self.first_meta(soup, 'meta[property="article:published_time"]') or None
            ),
            "source": "Aroifin",
            "source_url": recipe["source_url"],
            "scraped_at": datetime.now().isoformat(timespec="seconds"),
        }

    @staticmethod
    def load_existing_results() -> list[dict[str, object]]:
        """Load prior checkpoints so a restarted run does not scrape them again."""
        if not AROIFIN_RAW_FILE.exists():
            return []

        try:
            data = pd.read_excel(AROIFIN_RAW_FILE)
        except (OSError, ValueError) as error:
            print(f"Cannot read existing checkpoint: {error}")
            return []

        for column in ("ingredients", "instructions"):
            if column in data:
                data[column] = data[column].apply(
                    lambda value: json.loads(value) if isinstance(value, str) else []
                )

        return data.to_dict(orient="records")

    def run(self) -> None:
        results = self.load_existing_results()
        existing_urls = {
            str(record["source_url"])
            for record in results
            if record.get("source_url")
        }

        try:
            recipes = self.collect_listing_urls()
        except AroifinAccessError as error:
            print(f"ACCESS STOPPED: {error}")
            return
        except requests.RequestException as error:
            print(f"LISTING ERROR: {error}")
            return

        recipes = [
            recipe for recipe in recipes
            if recipe["source_url"] not in existing_urls
        ]

        print(f"Already saved: {len(existing_urls)} recipes")
        print(f"Remaining recipes: {len(recipes)}")

        for index, recipe in enumerate(recipes, start=1):
            print(f"[{index}/{len(recipes)}] {recipe['menu_name']}")
            try:
                results.append(self.scrape_recipe_detail(recipe))
            except AroifinAccessError as error:
                print(f"ACCESS STOPPED: {error}")
                break
            except requests.RequestException as error:
                print(f"FAILED: {recipe['source_url']} ({error})")

            if len(results) and len(results) % AROIFIN_CHECKPOINT_EVERY == 0:
                if not self.save(results):
                    return
            self.random_delay()

        self.save(results)

    def rescrape(self, urls: Iterable[str]) -> None:
        """Scrape the given recipe URLs again and replace their rows in the raw file
        (same menu_id = md5(url), same position). Back up AROIFIN_RAW_FILE first."""
        results = self.load_existing_results()
        index = {str(record.get("source_url")): i for i, record in enumerate(results)}
        urls = list(dict.fromkeys(u.strip() for u in urls if u.strip()))
        unknown = [u for u in urls if u not in index]
        if unknown:
            print(f"Not in raw file, skipped: {unknown}")
        targets = [u for u in urls if u in index]

        replaced, failed = 0, []
        for n, url in enumerate(targets, start=1):
            old = results[index[url]]
            print(f"[{n}/{len(targets)}] {old.get('menu_name')}")
            try:
                new = self.scrape_recipe_detail({
                    "menu_id": self.recipe_id(url),
                    "menu_name": str(old.get("menu_name") or ""),
                    "source_url": url,
                })
            except AroifinAccessError as error:
                print(f"ACCESS STOPPED: {error}")
                break
            except requests.RequestException as error:
                print(f"FAILED: {url} ({error})")
                failed.append(url)
                continue
            print(f"  ingredients {len(old.get('ingredients') or [])} -> {len(new['ingredients'])}, "
                  f"steps {len(old.get('instructions') or [])} -> {len(new['instructions'])}")
            results[index[url]] = new
            replaced += 1
            if n < len(targets):
                self.random_delay()

        print(f"Re-scraped {replaced}/{len(targets)} (failed {len(failed)})")
        if replaced:
            self.save(results)

    @staticmethod
    def save(results: list[dict[str, object]]) -> bool:
        if not results:
            print("No data to save.")
            return True

        columns = [
            "menu_id", "menu_name", "tags", "description", "image_url", "servings",
            "ingredients", "instructions", "prep_time_minutes", "cook_time_minutes",
            "state", "quality", "recipe_type", "published_at", "source", "source_url",
            "scraped_at",
        ]
        data = pd.DataFrame(results).reindex(columns=columns)
        for column in ("ingredients", "instructions"):
            data[column] = data[column].apply(
                lambda value: json.dumps(value if isinstance(value, list) else [], ensure_ascii=False)
            )

        AROIFIN_RAW_FILE.parent.mkdir(parents=True, exist_ok=True)
        try:
            data.to_excel(AROIFIN_RAW_FILE, index=False)
        except PermissionError:
            print(
                f"CHECKPOINT NOT SAVED: close {AROIFIN_RAW_FILE.name} "
                "in Excel, then run the scraper again to resume."
            )
            return False

        print(f"Checkpoint saved: {len(data)} recipes -> {AROIFIN_RAW_FILE}")
        return True