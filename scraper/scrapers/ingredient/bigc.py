import re
import pandas as pd

from scraper.config import BIGC_RAW_FILE
from urllib.parse import urljoin
from playwright.sync_api import Page
from bs4 import BeautifulSoup
from playwright.sync_api import Page, sync_playwright
from scraper.config import BIGC_CATEGORIES

from scraper.scrapers.base_scraper import BaseScraper
from scraper.config import BIGC_BASE_URL

PAGES_PER_CATEGORY = 10
ITEMS_PER_PAGE = 90


class BigCScraper(BaseScraper):
    def __init__(self):
        super().__init__(min_delay=2.0, max_delay=4.0)

    def extract_product_cards(
        self,
        soup: BeautifulSoup,
        category: str,
    ) -> list[dict[str, object]]:
        products = []

        cards = soup.select("li.flex.justify-center")

        for index, card in enumerate(cards, start=1):
            link = card.select_one('a[href*="/v2/product/"]')
            image = card.select_one("img[alt]")

            if not link:
                continue

            title = link.get("aria-label") or (
                image.get("alt", "") if image else ""
            )
            product_url = urljoin(BIGC_BASE_URL, link.get("href", ""))

            # href looks like /v2/product/carrot-0214803.26492
            # trailing number after the dot is the product id
            product_id_match = re.search(r"\.(\d+)$", link.get("href", ""))

            card_text = card.get_text(" ", strip=True)
            prices = re.findall(r"฿\s*([\d,]+(?:\.\d{2})?)", card_text)
            discount_match = re.search(r"-(\d+)%", card_text)

            products.append({
                "product_id": product_id_match.group(1) if product_id_match else "",
                "product_name": title.strip(),
                "price": float(prices[0].replace(",", "")) if prices else None,
                "original_price": (
                    float(prices[1].replace(",", ""))
                    if len(prices) > 1
                    else None
                ),
                "discount_percent": (
                    float(discount_match.group(1)) if discount_match else None
                ),
                "image_url": image.get("src", "") if image else "",
                "source_url": product_url,
                "category": category,
                "source": "BigC",
            })

            print(
                f"[BigC] Processing product {index}/{len(cards)}: "
                f"{title.strip()}"
            )
            self.random_delay()

        return products

    def scrape_page(
        self,
        page: Page,
        url: str,
        category_name: str,
    ) -> list[dict[str, object]]:
        try:
            page.goto(url, wait_until="domcontentloaded", timeout=60_000)
            page.wait_for_selector("li.flex.justify-center", timeout=60_000)
        except Exception as error:
            print(f"[BigC][PAGE ERROR] {url} | {type(error).__name__}: {error}")
            return []

        soup = BeautifulSoup(page.content(), "html.parser")
        return self.extract_product_cards(soup, category_name)

    def scrape_category(
        self,
        category_name: str,
        category_url: str,
    ) -> list[dict[str, object]]:
        print(f"[BigC] Starting category: {category_name}")
        all_products: list[dict[str, object]] = []

        try:
            with sync_playwright() as playwright:
                browser = playwright.chromium.launch(headless=False)
                page = browser.new_page(viewport={"width": 1440, "height": 900})

                try:
                    for page_number in range(1, PAGES_PER_CATEGORY + 1):
                        page_url = (
                            f"{category_url}?limit={ITEMS_PER_PAGE}"
                            f"&page={page_number}"
                        )
                        print(
                            f"[BigC] {category_name} | "
                            f"page {page_number}/{PAGES_PER_CATEGORY}"
                        )

                        products = self.scrape_page(page, page_url, category_name)

                        if not products:
                            print(
                                f"[BigC] No products on page {page_number}, "
                                "stopping category early."
                            )
                            break

                        all_products.extend(products)
                        print(f"[BigC] Total so far: {len(all_products)} products")

                        if page_number < PAGES_PER_CATEGORY:
                            self.random_delay()
                finally:
                    browser.close()

        except Exception as error:
            print(
                f"[BigC][CATEGORY ERROR] {category_name} | "
                f"{type(error).__name__}: {error}"
            )

        print(f"[BigC] Scraped {len(all_products)} products from {category_name}")
        return all_products

    @staticmethod
    def save(products: list[dict[str, object]]) -> bool:
        if not products:
            print("No BigC products to save.")
            return True

        columns = [
            "product_id",
            "product_name",
            "category",
            "price",
            "original_price",
            "discount_percent",
            "image_url",
            "source_url",
            "source",
        ]
        data = pd.DataFrame(products).reindex(columns=columns)

        try:
            data.to_excel(BIGC_RAW_FILE, index=False)
        except PermissionError:
            print(f"Close {BIGC_RAW_FILE.name} in Excel, then try again.")
            return False

        print(f"Saved {len(data)} products -> {BIGC_RAW_FILE}")
        return True

    def run(self) -> None:
        all_products: list[dict[str, object]] = []
        total_categories = len(BIGC_CATEGORIES)

        for index, (category_name, category_url) in enumerate(
            BIGC_CATEGORIES.items(),
            start=1,
        ):
            print(
                f"\n[BigC] Category {index}/{total_categories}: "
                f"{category_name}"
            )

            products = self.scrape_category(category_name, category_url)
            all_products.extend(products)

            print(f"[BigC] Total scraped: {len(all_products)} products")

            if index < total_categories:
                self.random_delay()

        self.save(all_products)


if __name__ == "__main__":
    BigCScraper().run()