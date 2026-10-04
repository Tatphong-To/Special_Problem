"""ชุดสถานการณ์ทดสอบ (demo scenarios) สำหรับนำเสนอ

แต่ละ scenario = system prompt (persona + context) + คำถามผู้ใช้
build_messages() คืน list[messages] พร้อมส่งเข้า OllamaClient.chat()
"""

from __future__ import annotations

from dataclasses import dataclass

from . import rulebase

SYSTEM_PERSONA = (
    "คุณคือผู้ช่วยเรียบเรียงคำตอบภาษาไทยจากผลที่ rulebase ตรวจสอบแล้ว\n"
    "กติกา:\n"
    "1. ตอบเป็นภาษาไทย กระชับ เป็นข้อ ๆ อ่านง่าย\n"
    "2. ใช้เฉพาะ [ผลลัพธ์ที่ rulebase ตรวจสอบแล้ว] และ [ข้อเท็จจริงที่ตรวจจากข้อมูลแล้ว]\n"
    "3. ห้ามเลือกเมนูใหม่ ห้ามเพิ่มเมนูนอกข้อมูล ห้ามคำนวณหรือเดาตัวเลขใหม่\n"
    "4. ถ้าไม่พบผลลัพธ์ ให้บอกเพียงว่าไม่พบผลที่ผ่านเงื่อนไข และไม่เสนอทางเลือกเอง\n"
    "5. ทำหน้าที่สรุปและเรียบเรียงเท่านั้น ไม่ใช่ผู้ตัดสินใจหรือผู้ให้คำปรึกษาทางการแพทย์\n"
)


@dataclass
class Scenario:
    key: str
    title: str
    user_prompt: str
    rules: rulebase.RuleSpec | None = None
    include_history_summary: bool = False

    def build_messages(self) -> list[dict]:
        checked = rulebase.evaluate_history() if self.include_history_summary else rulebase.evaluate(self.rules or rulebase.RuleSpec())
        system = f"{SYSTEM_PERSONA}\n\n=== ข้อมูลที่อนุญาตให้ใช้ตอบ ===\n{checked.format_for_llm()}"
        return [
            {"role": "system", "content": system},
            {"role": "user", "content": self.user_prompt},
        ]


SCENARIOS: list[Scenario] = [
    Scenario(
        key="fridge",
        title="มีของในตู้เย็น อยากได้เมนูมื้อเย็น",
        user_prompt=(
            "ตอนนี้ในตู้เย็นมี อกไก่ ไข่ไก่ ใบกะเพรา กระเทียม พริก และข้าวสวย "
            "อยากได้เมนูมื้อเย็น 2 ตัวเลือก ทำง่าย ใช้เวลาไม่เกิน 20 นาที บอกแคลด้วย"
        ),
        rules=rulebase.RuleSpec(
            pantry=("อกไก่", "ไข่ไก่", "ใบกะเพรา", "กระเทียม", "พริก", "ข้าวสวย"),
            max_missing_pantry_items=2,
            limit=2,
        ),
    ),
    Scenario(
        key="diet_budget",
        title="กำลังลดน้ำหนัก งบมื้อเที่ยง 60 บาท",
        user_prompt=(
            "กำลังลดน้ำหนัก งบมื้อเที่ยงไม่เกิน 60 บาท อยากได้เมนูที่แคลไม่เกิน 350 kcal "
            "และอิ่มพอสมควร แนะนำมา 1 เมนู เรียงจากแคลน้อยไปมาก"
        ),
        rules=rulebase.RuleSpec(max_kcal=350, max_budget_baht=60, limit=3),
    ),
    Scenario(
        key="allergy",
        title="แพ้กุ้ง แต่อยากกินแนวยำ/ซีฟู้ด",
        user_prompt=(
            "ฉันแพ้กุ้ง แต่อยากกินอะไรแนวยำเปรี้ยว ๆ เผ็ด ๆ วันนี้ "
            "มีเมนูไหนในฐานข้อมูลกินได้บ้าง ถ้ามีเมนูที่ต้องดัดแปลงให้บอกวิธีเปลี่ยนวัตถุดิบด้วย"
        ),
        rules=rulebase.RuleSpec(exclude_ingredients=("กุ้ง",), limit=3),
    ),
    Scenario(
        key="history_review",
        title="วิเคราะห์ประวัติการกิน 3 วัน แล้วแนะนำ",
        user_prompt=(
            "ช่วยดูประวัติการกิน 3 วันล่าสุดของฉันหน่อย ว่ามีอะไรที่ควรปรับ "
            "แล้วแนะนำเมนูวันนี้ 2 มื้อ (เที่ยง + เย็น) ที่ช่วยบาลานซ์ให้ดีขึ้น"
        ),
        include_history_summary=True,
    ),
]


def get(key: str) -> Scenario:
    for s in SCENARIOS:
        if s.key == key:
            return s
    raise KeyError(key)
