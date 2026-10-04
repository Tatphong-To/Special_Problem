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

# Phase 2 — ingredient/food matching artefacts (offline, ยังไม่แตะ DB)
MATCH_DIR = DATA_DIR / "match"

RECIPE_RAW_DIR.mkdir(
    parents=True,
    exist_ok=True
)

# หน่วงเวลา
MIN_DELAY = 4.0
MAX_DELAY = 8.0

# ชื่อ source ที่ scraper/main.py orchestration รู้จัก (ลำดับ = ลำดับที่รันใน --scrape all)
SCRAPER_SOURCES = ("aroifin", "lotus", "bigc", "calforlife")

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
# แก้ค่าที่เว็บต้นทางผิดเอง (ดึงใหม่ก็ยังผิด) — aroifin_clean ใช้ตอนสร้าง recipes.csv, raw ไม่ถูกแก้
AROIFIN_OVERRIDES_FILE = DATA_DIR / "overrides" / "aroifin_recipe_overrides.csv"
# รวมทุกแหล่ง (recipe + product + nutrition) ไว้ไฟล์เดียว — build_database.py เป็นคนเขียน
DATABASE_FILE = DATABASE_EXCEL_DIR / "food_database.xlsx"

# =========================================================
# LOTUS INGREDIENT
# =========================================================

INGREDIENT_RAW_DIR = RAW_DIR / "ingredient"
INGREDIENT_RAW_DIR.mkdir(parents=True, exist_ok=True)

LOTUS_BASE_URL = "https://www.lotuss.com/th"
LOTUS_RAW_FILE = INGREDIENT_RAW_DIR / "lotus_raw.xlsx"
LOTUS_CLEAN_DIR = DATA_DIR / "clean" / "ingredient" / "lotus"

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
# BIG C INGREDIENT
# =========================================================

BIGC_BASE_URL = "https://www.bigc.co.th"
BIGC_RAW_FILE = INGREDIENT_RAW_DIR / "bigc_raw.xlsx"
BIGC_CLEAN_DIR = DATA_DIR / "clean" / "ingredient" / "bigc"

BIGC_CATEGORIES = {
    "อาหารแปรรูป": f"{BIGC_BASE_URL}/category/processed-food",
    "ผลไม้": f"{BIGC_BASE_URL}/category/fruit",
    "ผัก": f"{BIGC_BASE_URL}/category/vegetables",
    "ปลาและอาหารทะเล": f"{BIGC_BASE_URL}/category/fish-seafood",
    "เนื้อสัตว์": f"{BIGC_BASE_URL}/category/meat",
    "ไส้กรอก ลูกชิ้น แฮม": f"{BIGC_BASE_URL}/category/sausage-meatball-ham",
    "ไข่": f"{BIGC_BASE_URL}/category/eggs",
    "นมสด": f"{BIGC_BASE_URL}/category/fresh-milk",
    "ผลิตภัณฑ์จากนม": f"{BIGC_BASE_URL}/category/dairy-products",
    "ข้าว ธัญพืช สมุนไพรแห้ง": f"{BIGC_BASE_URL}/category/rice-grains-dried-herbs",
    "เครื่องปรุงรส": f"{BIGC_BASE_URL}/category/seasoning-and-condiment",
    "น้ำมันพืช": f"{BIGC_BASE_URL}/category/vegetable-oil",
    "อาหารกระป๋อง": f"{BIGC_BASE_URL}/category/canned-food",
    "ก๋วยเตี๋ยว พาสต้า สปาเก็ตตี้": f"{BIGC_BASE_URL}/category/noodles-pasta-spaghetti",
    "ซีเรียล สเปรด น้ำสลัด": f"{BIGC_BASE_URL}/category/cereal-spread-salad-dressing",
    "ส่วนผสมเบเกอรี่ สารให้ความหวาน": f"{BIGC_BASE_URL}/category/baking-ingredient-sweetener",

    # "category_name": "category_url",
}

BIGC_CHECKPOINT_EVERY = 20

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

CALFORLIFE_CLEAN_DIR = DATA_DIR / "clean" / "nutrition" / "calforlife"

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