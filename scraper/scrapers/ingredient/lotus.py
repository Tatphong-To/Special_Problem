import re
import pandas as pd

from scraper.config import LOTUS_RAW_FILE
from urllib.parse import urljoin
from playwright.sync_api import Page
from bs4 import BeautifulSoup
from playwright.sync_api import Page, sync_playwright
from scraper.config import LOTUS_CATEGORIES

from scraper.scrapers.base_scraper import BaseScraper
from scraper.config import LOTUS_BASE_URL

class LotusScraper(BaseScraper):
    def __init__(self):
        super().__init__(min_delay=2.0, max_delay=4.0)

    def extract_product_cards(self, soup: BeautifulSoup, category: str,) -> list[dict[str, object]]:
        products = []

        cards = soup.select("div.product-grid-item")

        for index, card in enumerate(cards, start=1):
            link = card.select_one('a[href*="/product/"]')
            title = card.select_one('[data-testid="common-product__title"]')
            image = card.select_one('img[src]')

            if not link or not title:
                continue

            product_url = urljoin(LOTUS_BASE_URL, link.get("href", ""))
            product_id_match = re.search(r"/product/(\d+)", product_url)
            prices = re.findall(
                r"฿\s*([\d,]+(?:\.\d{2})?)",
                card.get_text(" ", strip=True),
            )

            products.append({
                "product_id": product_id_match.group(1) if product_id_match else "",
                "product_name": title.get_text(" ", strip=True),
                "price": float(prices[0].replace(",", "")) if prices else None,
                "original_price": (
                    float(prices[1].replace(",", ""))
                    if len(prices) > 1
                    else None
                ),
                "image_url": image.get("src", "") if image else "",
                "source_url": product_url,
                "category": category,
                "source": "Lotus",
            })

            print(
                f"[Lotus] Processing product {index}/{len(cards)}: "
                f"{title.get_text(' ', strip=True)}"
            )
            self.random_delay()

        return products

    def scroll_until_all_products_loaded(
        self,
        page: Page,
        wait_ms: int = 1_500,
        empty_scroll_limit: int = 3,
    ) -> BeautifulSoup:
        previous_count = 0
        empty_scrolls = 0

        try:
            while empty_scrolls < empty_scroll_limit:
                page.evaluate("""
                    () => {
                        const markers = document.querySelectorAll(
                            'div[style*="min-height: 48px"]'
                        );
                        const marker = markers[markers.length - 1];

                        if (marker) {
                            marker.scrollIntoView({ block: "end" });
                        } else {
                            window.scrollTo(0, document.body.scrollHeight);
                        }
                    }
                """)

                page.wait_for_timeout(wait_ms)
                current_count = page.locator("div.product-grid-item").count()

                if current_count > previous_count:
                    print(f"[Lotus] Loaded {current_count} products")
                    previous_count = current_count
                    empty_scrolls = 0
                else:
                    empty_scrolls += 1
                    print(
                        f"[Lotus] No new products "
                        f"({empty_scrolls}/{empty_scroll_limit})"
                    )

        except Exception as error:
            print(f"[Lotus][SCROLL ERROR] {type(error).__name__}: {error}")
            raise

        print(f"[Lotus] Finished loading {previous_count} products")
        return BeautifulSoup(page.content(), "html.parser")

    def scrape_category(
        self,
        category_name: str,
        category_url: str,
    ) -> list[dict[str, object]]:
        print(f"[Lotus] Starting category: {category_name}")

        try:
            with sync_playwright() as playwright:
                browser = playwright.chromium.launch(headless=False)
                page = browser.new_page(viewport={"width": 1440, "height": 900})

                try:
                    page.goto(
                        category_url,
                        wait_until="domcontentloaded",
                        timeout=60_000,
                    )
                    page.wait_for_selector(
                        "div.product-grid-item",
                        timeout=60_000,
                    )

                    soup = self.scroll_until_all_products_loaded(page)
                    products = self.extract_product_cards(soup, category_name)

                    print(
                        f"[Lotus] Scraped {len(products)} products "
                        f"from {category_name}"
                    )
                    return products
                finally:
                    browser.close()

        except Exception as error:
            print(
                f"[Lotus][CATEGORY ERROR] {category_name} | "
                f"{type(error).__name__}: {error}"
            )
            return []

    @staticmethod
    def save(products: list[dict[str, object]]) -> bool:
        if not products:
            print("No Lotus products to save.")
            return True

        columns = [
            "product_id",
            "product_name",
            "category",
            "price",
            "original_price",
            "image_url",
            "source_url",
            "source",
        ]
        data = pd.DataFrame(products).reindex(columns=columns)

        try:
            data.to_excel(LOTUS_RAW_FILE, index=False)
        except PermissionError:
            print(f"Close {LOTUS_RAW_FILE.name} in Excel, then try again.")
            return False

        print(f"Saved {len(data)} products -> {LOTUS_RAW_FILE}")
        return True

    def run(self) -> None:
        all_products = []
        total_categories = len(LOTUS_CATEGORIES)

        for index, (category_name, category_url) in enumerate(
            LOTUS_CATEGORIES.items(),
            start=1,
        ):
            print(
                f"\n[Lotus] Category {index}/{total_categories}: "
                f"{category_name}"
            )

            products = self.scrape_category(category_name, category_url)
            all_products.extend(products)

            print(f"[Lotus] Total scraped: {len(all_products)} products")

            if index < total_categories:
                self.random_delay()

        self.save(all_products)

if __name__ == "__main__":
        LotusScraper().run()
        
