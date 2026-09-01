from scraper.scrapers.recipe.aroifin import AroifinScraper
from scraper.scrapers.ingredient.lotus import LotusScraper
from scraper.scrapers.ingredient.bigc import BigCScraper


def main():

    print("=" * 70)
    print("RECOMMEND MENU SCRAPER")
    print("=" * 70)

    #print("\n[1/3] Aroifin (recipes)")
    #AroifinScraper().run()

    #print("\n[2/3] Lotus's (ingredients)")
    #LotusScraper().run()

    print("\n[3/3] Big C (ingredients)")
    BigCScraper().run()


if __name__ == "__main__":
    main()