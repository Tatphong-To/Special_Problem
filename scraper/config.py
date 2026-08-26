from pathlib import Path


# =========================================================
# PROJECT PATH
# =========================================================

BASE_DIR = Path(__file__).resolve().parent

DATA_DIR = BASE_DIR / "data"
PROJECT_DIR = BASE_DIR.parent
DATABASE_EXCEL_DIR = PROJECT_DIR / "database" / "excel"

RAW_DIR = DATA_DIR / "raw"
RECIPE_RAW_DIR = RAW_DIR / "recipe"

RECIPE_RAW_DIR.mkdir(
    parents=True,
    exist_ok=True
)


# =========================================================
# WONGNAI
# =========================================================

WONGNAI_BASE_URL = "https://www.wongnai.com"

WONGNAI_RECIPE_API = (
    "https://www.wongnai.com/_api/v1.6/cooking/recipes"
)

WONGNAI_RECIPE_URL = (
    "https://www.wongnai.com/recipes?sort.type=1&type=1"
)


# =========================================================
# SCRAPING SETTINGS
# =========================================================

WONGNAI_PAGE_SIZE = 20

# ตอนทดสอบให้ใช้ 1 ก่อน
WONGNAI_MAX_PAGES = 100_000

WONGNAI_MAX_SHOW_MORE_CLICKS = 24_000
WONGNAI_SHOW_MORE_WAIT_MS = 3_000

WONGNAI_EMPTY_PAGE_LIMIT = 3
WONGNAI_CHECKPOINT_EVERY = 20

# หน่วงเวลา
MIN_DELAY = 4.0
MAX_DELAY = 8.0




# =========================================================
# OUTPUT
# =========================================================

WONGNAI_RAW_FILE = (
    RECIPE_RAW_DIR / "wongnai_raw.xlsx"
)


# =========================================================
# AROIFIN
# =========================================================

AROIFIN_BASE_URL = "https://aroifin.com"

AROIFIN_TAGS = (
    "ขนมไทย", "เมนูอาหารคลีน", "อาหารเพื่อสุขภาพ", "อาหารมังสวิรัติ",
    "ของกินเล่น", "เมนูกับแกล้ม", "อาหารตามสั่ง", "เมนูกับข้าว",
    "เมนูอาหารเช้า", "เมนูข้าวกล่อง", "อาหารว่าง", "อาหารจานเดียว",
    "เมนูข้าวราดแกง", "เมนูเครื่องดื่ม", "เมนูไก่", "เมนูกุ้ง", "เมนูไข่",
    "เมนูปลา", "เมนูหมู", "เมนูปู", "เมนูหมูสับ", "เมนูผัก",
    "เมนูหมูสามชั้น", "เมนูเส้น", "เมนูปลาหมึก", "เมนูเห็ด",
    "เมนูวุ้นเส้น", "เมนูเนื้อ", "เมนูผักกาดขาว",
)

AROIFIN_CATEGORIES = (
    "soups", "stir-fries", "curries", "fried", "spicy-salad", "grill",
    "roasted", "steamed", "stewed", "soup", "pickled-marinated",
    "wraps-rolls",
)

AROIFIN_MAX_PAGES_PER_COLLECTION = 1_000
AROIFIN_CHECKPOINT_EVERY = 20
AROIFIN_RAW_FILE = RECIPE_RAW_DIR / "aroifin_raw.xlsx"
AROIFIN_CLEAN_DIR = DATA_DIR / "clean" / "recipe" / "aroifin"
AROIFIN_DATABASE_FILE = DATABASE_EXCEL_DIR / "food_database.xlsx"

# =========================================================
# LOTUS INGREDIENT
# =========================================================

INGREDIENT_RAW_DIR = RAW_DIR / "ingredient"
INGREDIENT_RAW_DIR.mkdir(parents=True, exist_ok=True)

LOTUS_BASE_URL = "https://www.lotuss.com/th"
LOTUS_RAW_FILE = INGREDIENT_RAW_DIR / "lotus_raw.xlsx"

LOTUS_CATEGORIES = {
    "ข้าว": (
        "https://www.lotuss.com/th/category/"
        "dried-food-and-ingredients-1/"
        "dried-food-and-ingredients-rice-1"
        "?sort=relevance%3ADESC"
    ),
    "แป้ง วุ้นเส้น พาสต้า ก๋วยเตี๋ยว": (
        "https://www.lotuss.com/th/category/"
        "dried-food-and-ingredients-1/"
        "noodle-and-pasta"
        "?sort=relevance%3ADESC"
    ),
    "มายองเนสและมัสตาร์ด": (
        "https://www.lotuss.com/th/category/"
        "dried-food-and-ingredients-1/"
        "86587-mayonaise-and-mustard"
        "?sort=relevance%3ADESC"
    ),
    "อาหารกระป๋อง": (
        "https://www.lotuss.com/th/category/"
        "dried-food-and-ingredients-1/"
        "86587-canned-food"
        "?sort=relevance%3ADESC"
    ),
    "ส่วนผสมเบเกอรี่และของหวาน": (
        "https://www.lotuss.com/th/category/" 
        "dried-food-and-ingredients-1/"
        "86587-baking-needs"
        "?sort=relevance%3ADESC"
    ),
    "ของแห้ง": (
        "https://www.lotuss.com/th/category/"
        "dried-food-and-ingredients-1/"
        "dry-products"
        "?sort=relevance%3ADESC"
    ),
    "เครื่องปรุงรสและเครื่องเทศ": (
        "https://www.lotuss.com/th/category/"
        "dried-food-and-ingredients-1/"
        "seasoning-and-spices"
        "?sort=relevance%3ADESC"
    ),
    "น้ำมันพืช": (
        "https://www.lotuss.com/th/category/"
        "dried-food-and-ingredients-1/"
        "cooking-oils"
        "?sort=relevance%3ADESC"
    ),
    "ซอสปรุงรสและทำอาหาร": (
        "https://www.lotuss.com/th/category/"
        "dried-food-and-ingredients-1/"
        "cooking-sauce"
        "?sort=relevance%3ADESC"
    ),
    "เนื้อสัตว์": (
        "https://www.lotuss.com/th/category/"
        "meat"
        "?sort=relevance%3ADESC"
    ),
    "ผักและผลไม้": (
        "https://www.lotuss.com/th/category/"
        "vegetable-and-fruit"
        "?sort=relevance%3ADESC"
    ),
    "ไข่ ชีส เนยและโยเกิร์ต": (
        "https://www.lotuss.com/th/category/"
        "egg-cheese-butter-and-yogurt"
        "?sort=relevance%3ADESC"
    ),

    # "category_name": "category_url",
}

LOTUS_CHECKPOINT_EVERY = 20

# =========================================================
# CALFORLIFE NUTRITION
# =========================================================

NUTRITION_RAW_DIR = RAW_DIR / "nutrition"

NUTRITION_RAW_DIR.mkdir(
    parents=True,
    exist_ok=True
)

CALFORLIFE_BASE_URL = (
    "https://www.calforlife.com"
)

CALFORLIFE_FOOD_PAGE_URL = (
    CALFORLIFE_BASE_URL
    + "/th/calories/food/page{}"
)

# ตอนทดสอบใช้ 1 ก่อน
CALFORLIFE_START_PAGE = 1
CALFORLIFE_END_PAGE = 337

CALFORLIFE_RAW_FILE = (
    NUTRITION_RAW_DIR
    / "calforlife_raw.xlsx"
)

# Browser
CALFORLIFE_HEADLESS = False

CALFORLIFE_VIEWPORT = {
    "width": 1440,
    "height": 900,
}

# Timeout
CALFORLIFE_PAGE_TIMEOUT = 60_000
CALFORLIFE_DETAIL_TIMEOUT = 60_000

# รอหลังเปลี่ยน serving
CALFORLIFE_SERVING_WAIT_MS = 500

# Delay
CALFORLIFE_MIN_DELAY = 2.0
CALFORLIFE_MAX_DELAY = 4.0