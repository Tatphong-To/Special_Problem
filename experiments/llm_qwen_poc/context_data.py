"""ข้อมูล "context" จำลอง (mock retrieved data)

ในระบบจริง ส่วนนี้จะมาจากการ query Postgres (recipe / ingredient_master / product /
food_nutrition_serving ...) แล้ว format เป็นข้อความแนบเข้า prompt — เลียนแบบ RAG
สำหรับ POC นี้เรา hardcode ตัวอย่างไว้ให้พอเดโมได้ว่า "LLM ใช้ context ตอบ" จริง
"""

from __future__ import annotations

# --- สูตรอาหารตัวอย่าง (ตัดมาบางส่วน) ------------------------------------------
RECIPES = [
    {
        "name": "ผัดกะเพราไก่",
        "kcal": 480,
        "budget_baht": 45,
        "tags": ["เมนูไก่", "อาหารจานเดียว", "เผ็ด"],
        "ingredients": ["อกไก่ 150 ก.", "ใบกะเพรา", "กระเทียม", "พริกขี้หนู", "น้ำมันหอย", "ข้าวสวย"],
    },
    {
        "name": "ต้มจืดเต้าหู้หมูสับ",
        "kcal": 220,
        "budget_baht": 40,
        "tags": ["เมนูหมู", "น้ำ", "ไม่เผ็ด"],
        "ingredients": ["เต้าหู้ไข่", "หมูสับ 80 ก.", "ตำลึง", "ต้นหอม", "กระเทียม"],
    },
    {
        "name": "ยำวุ้นเส้นทะเล",
        "kcal": 310,
        "budget_baht": 65,
        "tags": ["ยำ", "เผ็ด", "ซีฟู้ด"],
        "ingredients": ["วุ้นเส้น", "กุ้ง", "ปลาหมึก", "มะเขือเทศ", "ขึ้นฉ่าย", "น้ำมะนาว", "พริก"],
    },
    {
        "name": "อกไก่นึ่งมะนาว",
        "kcal": 260,
        "budget_baht": 55,
        "tags": ["เมนูไก่", "คลีน", "เผ็ด"],
        "ingredients": ["อกไก่ 200 ก.", "กระเทียม", "พริกขี้หนู", "น้ำมะนาว", "น้ำปลา"],
    },
    {
        "name": "ข้าวผัดไข่ผักรวม",
        "kcal": 430,
        "budget_baht": 35,
        "tags": ["มังสวิรัติได้", "อาหารจานเดียว", "ไม่เผ็ด"],
        "ingredients": ["ข้าวสวย", "ไข่ไก่ 2 ฟอง", "แครอท", "ถั่วลันเตา", "ต้นหอม", "ซีอิ๊วขาว"],
    },
]

# --- ราคาวัตถุดิบตัวอย่าง (จาก Lotus's / Big C) -------------------------------
INGREDIENT_PRICES = [
    {"name": "อกไก่", "unit": "แพ็ก ~500 ก.", "price_baht": 62, "source": "Lotus's"},
    {"name": "หมูสับ", "unit": "แพ็ก ~500 ก.", "price_baht": 69, "source": "Big C"},
    {"name": "เต้าหู้ไข่", "unit": "หลอด", "price_baht": 12, "source": "Lotus's"},
    {"name": "ไข่ไก่ เบอร์ 2", "unit": "แผง 10 ฟอง", "price_baht": 45, "source": "Big C"},
    {"name": "ใบกะเพรา", "unit": "ถุง 100 ก.", "price_baht": 10, "source": "Lotus's"},
    {"name": "วุ้นเส้น", "unit": "ห่อ 100 ก.", "price_baht": 15, "source": "Big C"},
]

# --- ประวัติการกินจำลอง (user_meal_log) -------------------------------------
MEAL_HISTORY = [
    {"day": "จันทร์", "meals": ["ข้าวมันไก่", "ชานมไข่มุก", "หมูกระทะ"]},
    {"day": "อังคาร", "meals": ["ข้าวขาหมู", "โกโก้เย็น", "ผัดกะเพราหมูกรอบ"]},
    {"day": "พุธ", "meals": ["ข้าวผัดกระเพราไก่ไข่ดาว", "ชาเขียวเย็น", "พิซซ่า 2 ชิ้น"]},
]


def format_context(
    recipes: bool = True,
    prices: bool = True,
    history: bool = False,
) -> str:
    """รวม context ที่เลือกไว้เป็นบล็อกข้อความเดียว แนบเข้า system prompt"""
    parts: list[str] = []

    if recipes:
        lines = ["[สูตรอาหารในฐานข้อมูล]"]
        for r in RECIPES:
            lines.append(
                f"- {r['name']} | ~{r['kcal']} kcal | ~{r['budget_baht']} บาท | "
                f"แท็ก: {', '.join(r['tags'])} | วัตถุดิบ: {', '.join(r['ingredients'])}"
            )
        parts.append("\n".join(lines))

    if prices:
        lines = ["[ราคาวัตถุดิบล่าสุด]"]
        for p in INGREDIENT_PRICES:
            lines.append(
                f"- {p['name']} ({p['unit']}) ~{p['price_baht']} บาท [{p['source']}]"
            )
        parts.append("\n".join(lines))

    if history:
        lines = ["[ประวัติการกิน 3 วันล่าสุดของผู้ใช้]"]
        for h in MEAL_HISTORY:
            lines.append(f"- {h['day']}: {', '.join(h['meals'])}")
        parts.append("\n".join(lines))

    return "\n\n".join(parts)
