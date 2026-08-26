from scraper.scrapers.recipe.aroifin import AroifinScraper


def main():

    print("=" * 70)
    print("RECOMMEND MENU SCRAPER")
    print("=" * 70)

    scraper = AroifinScraper()
    scraper.run()


if __name__ == "__main__":
    main()
