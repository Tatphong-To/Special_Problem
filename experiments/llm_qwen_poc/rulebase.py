"""กฎคัดกรองข้อมูลก่อนส่งให้ LLM.

โมดูลนี้เป็นจุดตัดสินใจของ POC: ใช้ Python คัดกรองข้อมูลแบบ deterministic
จาก ``context_data`` และคืนเฉพาะข้อเท็จจริงที่ผ่านเงื่อนไขแล้ว.  LLM จึงมีหน้าที่
เรียบเรียงผลลัพธ์ ไม่ใช่เลือกเมนู คำนวณราคา หรือวินิจฉัยข้อจำกัดของผู้ใช้เอง.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any

from . import context_data


@dataclass(frozen=True)
class RuleSpec:
    """เงื่อนไขที่ backend รู้แน่ชัดก่อนเรียก LLM."""

    max_kcal: int | None = None
    max_budget_baht: int | None = None
    exclude_ingredients: tuple[str, ...] = ()
    pantry: tuple[str, ...] = ()
    max_missing_pantry_items: int | None = None
    limit: int | None = None


@dataclass
class RuleResult:
    """ผลที่ rulebase ยืนยันแล้ว พร้อมข้อมูลสำหรับนำไปเรียบเรียง."""

    recipes: list[dict[str, Any]] = field(default_factory=list)
    rejected: list[dict[str, str]] = field(default_factory=list)
    facts: list[str] = field(default_factory=list)

    def format_for_llm(self) -> str:
        """สร้าง context แบบ read-only ที่ LLM ใช้ตอบได้เท่านั้น."""
        lines = ["[ผลลัพธ์ที่ rulebase ตรวจสอบแล้ว]"]
        if self.recipes:
            for recipe in self.recipes:
                lines.append(
                    f"- เมนู: {recipe['name']} | {recipe['kcal']} kcal | "
                    f"{recipe['budget_baht']} บาท | เหตุผลผ่านกฎ: {recipe['rule_reason']}"
                )
                if recipe.get("missing_pantry_items"):
                    lines.append(
                        "  - วัตถุดิบที่ต้องเพิ่ม: "
                        + ", ".join(recipe["missing_pantry_items"])
                    )
        else:
            lines.append("- ไม่พบเมนูที่ผ่านเงื่อนไขที่กำหนด")

        if self.facts:
            lines.append("[ข้อเท็จจริงที่ตรวจจากข้อมูลแล้ว]")
            lines.extend(f"- {fact}" for fact in self.facts)
        return "\n".join(lines)


# ชื่อวัตถุดิบมาตรฐานของข้อมูลตัวอย่าง. ระบบจริงควรได้จาก ingredient_master.
_RECIPE_INGREDIENTS: dict[str, tuple[str, ...]] = {
    "ผัดกะเพราไก่": ("อกไก่", "ใบกะเพรา", "กระเทียม", "พริก", "น้ำมันหอย", "ข้าวสวย"),
    "ต้มจืดเต้าหู้หมูสับ": ("เต้าหู้ไข่", "หมูสับ", "ตำลึง", "ต้นหอม", "กระเทียม"),
    "ยำวุ้นเส้นทะเล": ("วุ้นเส้น", "กุ้ง", "ปลาหมึก", "มะเขือเทศ", "ขึ้นฉ่าย", "น้ำมะนาว", "พริก"),
    "อกไก่นึ่งมะนาว": ("อกไก่", "กระเทียม", "พริก", "น้ำมะนาว", "น้ำปลา"),
    "ข้าวผัดไข่ผักรวม": ("ข้าวสวย", "ไข่ไก่", "แครอท", "ถั่วลันเตา", "ต้นหอม", "ซีอิ๊วขาว"),
}


def evaluate(spec: RuleSpec) -> RuleResult:
    """คัดสูตรตามกฎ โดยผลลัพธ์เดิมต้องเหมือนเดิมเสมอเมื่อ input เท่ากัน."""
    result = RuleResult()
    pantry = set(spec.pantry)

    for recipe in context_data.RECIPES:
        name = recipe["name"]
        ingredients = _RECIPE_INGREDIENTS[name]
        failure: str | None = None

        if spec.max_kcal is not None and recipe["kcal"] > spec.max_kcal:
            failure = f"{recipe['kcal']} kcal เกินเพดาน {spec.max_kcal} kcal"
        elif spec.max_budget_baht is not None and recipe["budget_baht"] > spec.max_budget_baht:
            failure = f"{recipe['budget_baht']} บาท เกินงบ {spec.max_budget_baht} บาท"
        else:
            allergen = next((item for item in spec.exclude_ingredients if item in ingredients), None)
            if allergen:
                failure = f"มีวัตถุดิบที่ต้องตัดออก: {allergen}"

        missing = tuple(item for item in ingredients if item not in pantry) if pantry else ()
        if failure is None and spec.max_missing_pantry_items is not None and len(missing) > spec.max_missing_pantry_items:
            failure = f"ขาดวัตถุดิบ {len(missing)} รายการ (กำหนดได้ไม่เกิน {spec.max_missing_pantry_items})"

        if failure:
            result.rejected.append({"name": name, "reason": failure})
            continue

        verified = dict(recipe)
        verified["missing_pantry_items"] = list(missing)
        verified["rule_reason"] = _rule_reason(spec, missing)
        result.recipes.append(verified)

    result.recipes.sort(key=lambda item: (item["kcal"], item["budget_baht"], item["name"]))
    if spec.limit is not None:
        result.recipes = result.recipes[: spec.limit]
    return result


def evaluate_history() -> RuleResult:
    """สรุปข้อเท็จจริงจาก meal log โดยไม่ให้ LLM ตีความข้อมูลดิบเอง."""
    result = RuleResult()
    all_meals = [meal for day in context_data.MEAL_HISTORY for meal in day["meals"]]
    sweet_drink_days = sum(
        any(keyword in meal for meal in day["meals"] for keyword in ("ชานม", "โกโก้", "ชาเขียว"))
        for day in context_data.MEAL_HISTORY
    )
    fried_or_high_fat = sum(
        any(keyword in meal for meal in all_meals)
        for keyword in ("หมูกระทะ", "ขาหมู", "หมูกรอบ", "พิซซ่า")
    )
    result.facts = [
        f"บันทึกอาหารมี {len(context_data.MEAL_HISTORY)} วัน และ {len(all_meals)} รายการ",
        f"มีเครื่องดื่มหวานใน {sweet_drink_days} จาก {len(context_data.MEAL_HISTORY)} วัน",
        f"พบเมนูที่อยู่ในรายการเฝ้าระวังเรื่องไขมัน/พลังงานสูง {fried_or_high_fat} ประเภท",
    ]
    balanced = evaluate(RuleSpec(max_kcal=350, max_budget_baht=60, limit=2))
    result.recipes = balanced.recipes
    result.rejected = balanced.rejected
    return result


def _rule_reason(spec: RuleSpec, missing: tuple[str, ...]) -> str:
    reasons: list[str] = []
    if spec.max_kcal is not None:
        reasons.append(f"ไม่เกิน {spec.max_kcal} kcal")
    if spec.max_budget_baht is not None:
        reasons.append(f"ไม่เกิน {spec.max_budget_baht} บาท")
    if spec.exclude_ingredients:
        reasons.append("ไม่มี " + ", ".join(spec.exclude_ingredients))
    if spec.max_missing_pantry_items is not None:
        reasons.append(f"ขาดของ {len(missing)} รายการ")
    return "; ".join(reasons) or "ผ่านกฎที่กำหนด"
