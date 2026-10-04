"""จัดหมู่อาหาร (อาหารหลัก 5 หมู่ของไทย) ให้ ingredient_master ทุกตัว → `ingredient_food_group.csv`.

หมู่ (key ใช้ทั้งระบบ):
    protein = เนื้อสัตว์ (หมู่ 1: เนื้อสัตว์ ไข่ นม ถั่ว)   carb    = ข้าว-แป้ง (หมู่ 2)
    mineral = เกลือแร่ (หมู่ 3: ผัก)                       vitamin = วิตามิน (หมู่ 4: ผลไม้)
    fat     = ไขมัน (หมู่ 5)
วัตถุดิบหนึ่งตัวอยู่ได้หลายหมู่ (เช่น ถั่วลิสง = protein+fat). ไม่นับเป็นหมู่ใด:
    seasoning (น้ำปลา น้ำตาล เกลือ ซอส ผงปรุง เครื่องเทศ ...), herb (สมุนไพร/เครื่องหอมที่ใส่ปริมาณน้อย:
    กระเทียม หอมแดง ข่า ตะไคร้ พริก ผักชี ...), water (น้ำ น้ำแข็ง น้ำซุป), non_food (ใบตอง ...)

ขั้นตอน:
  1. กฎคำสำคัญ (deterministic) — ลำดับสำคัญ: กฎ "stop" (เครื่องปรุง/สมุนไพร/ข้อยกเว้น) จบที่กฎแรกที่ตรง,
     กฎที่เหลือ "สะสม" หมู่จากทุกคำที่ตรง
  2. ชื่อที่กฎจับไม่ได้ → ถาม LLM (Ollama, ทีละชุด) แล้วติดป้าย source=llm; คำตอบเก็บใน cache
     (`food_group_llm_cache.json`) — รันซ้ำได้ผลเดิมโดยไม่เรียก LLM อีก (--no-llm = ใช้กฎอย่างเดียว)

อ่านแค่ `data/match/ingredient_master.csv` และเขียนไฟล์ใน `data/match/` — ไม่แตะ DB / raw.

    python -m scraper.processing.match.build_food_groups              # กฎ + LLM (ใช้ cache)
    python -m scraper.processing.match.build_food_groups --no-llm     # กฎอย่างเดียว
    OLLAMA_HOST / FOOD_GROUP_LLM_MODEL ปรับได้ทาง env
"""

from __future__ import annotations

import argparse
import json
import os
import re
import time

import pandas as pd

from scraper.config import MATCH_DIR

MASTER_CSV = MATCH_DIR / "ingredient_master.csv"
OUT_CSV = MATCH_DIR / "ingredient_food_group.csv"
LLM_CACHE = MATCH_DIR / "food_group_llm_cache.json"

OLLAMA_HOST = os.environ.get("OLLAMA_HOST", "http://localhost:11434").rstrip("/")
LLM_MODEL = os.environ.get("FOOD_GROUP_LLM_MODEL", "qwen3.5:9b")
LLM_BATCH = 25
LLM_CONFIDENCE_CAP = 0.8   # ความมั่นใจของ LLM สูงสุดเท่านี้ (ต่ำกว่ากฎเสมอ — ให้ตรวจก่อน)

GROUPS = {
    "protein": "เนื้อสัตว์",
    "carb": "ข้าว-แป้ง",
    "mineral": "เกลือแร่",
    "vitamin": "วิตามิน",
    "fat": "ไขมัน",
}

OUT_COLUMNS = ["ingredient_master_id", "name", "food_groups", "food_groups_th", "kind", "source",
               "confidence", "matched", "needs_review", "recipe_count"]
REVIEW_BELOW = 0.8   # ความมั่นใจต่ำกว่านี้ / มาจาก LLM / ไม่รู้หมู่ → needs_review = yes

# --- กฎ "stop": ตรงกฎแรกแล้วจบ (kind, groups, confidence, label, regex) ------------------------------
# ลำดับสำคัญ: ข้อยกเว้นเฉพาะเจาะจงต้องมาก่อนคำกว้าง (เช่น "ซอสมายองเนส" ก่อน "ซอส", "ถั่วงอก" ก่อน "ถั่ว")
STOP_RULES: list[tuple[str, tuple[str, ...], float, str, str]] = [
    # ข้อยกเว้นที่มีคำซ้อนกับเครื่องปรุง/สมุนไพร
    ("food", ("fat",), 0.9, "มายองเนส", r"มายองเนส|น้ำสลัดครีม"),
    ("food", ("protein", "fat"), 0.9, "เนยถั่ว", r"เนยถั่ว|พีนัทบัตเตอร์"),
    ("food", ("protein", "fat"), 0.9, "ถั่วเปลือกแข็ง", r"หิมพานต์|อัลมอนด์|วอลนัท|พิสตาชิโอ|แมคคาเดเมีย|เฮเซลนัท"),
    ("food", ("mineral",), 0.9, "ผักตระกูลถั่ว", r"ถั่วงอก|ถั่วฝักยาว|ถั่วแขก|ถั่วพู|ถั่วลันเตา|ถั่วหวาน"),
    ("food", ("mineral",), 0.9, "ผักใบ/ต้นที่ชื่อซ้อนสมุนไพร", r"ต้นกระเทียม|กุยช่าย|ใบชะพลู|ผักชีลาว"),
    ("food", ("mineral",), 0.9, "พริกหวาน", r"พริกหวาน|พริกหยวก|พริกยักษ์|เบลล์"),
    ("food", ("mineral",), 0.85, "มะละกอดิบ", r"มะละกอ(ดิบ|สับ|เส้น|ขูด)"),
    ("food", ("mineral",), 0.9, "ข้าวโพดอ่อน/หยวกกล้วย", r"ข้าวโพดอ่อน|หยวกกล้วย"),
    ("food", ("vitamin",), 0.85, "มะพร้าวอ่อน", r"มะพร้าวอ่อน|น้ำมะพร้าว"),
    ("food", ("fat",), 0.8, "เนื้อมะพร้าว", r"มะพร้าว(ขูด|ทึนทึก|แก่)|เนื้อมะพร้าว"),
    ("food", ("carb",), 0.9, "ไข่มุก/สาคู", r"ไข่มุก|สาคู|ทาปิโอก้า"),
    ("food", ("fat",), 0.8, "ครีมเทียม", r"ครีมเทียม"),
    ("food", ("protein",), 0.85, "นมข้น", r"นมข้น"),
    ("food", ("mineral",), 0.85, "มะเขือเทศ", r"^มะเขือเทศ"),
    ("food", ("mineral",), 0.85, "หอมใหญ่", r"หอม(หัว)?ใหญ่|หอมแขก"),
    ("food", ("protein",), 0.85, "นมพร่องมันเนย", r"นม.*(พร่อง|ขาด)มันเนย"),
    ("seasoning", (), 0.9, "ส้มแขก", r"ส้มแขก"),
    # น้ำ / น้ำซุป
    ("water", (), 0.95, "น้ำ", r"^น้ำ(เปล่า|สะอาด|เย็น|ร้อน|อุ่น|ต้มสุก|แข็ง|เย็นจัด|ปูนใส|ลอยดอก)|^น้ำ$|^น้ำแข็ง|^น้ำ[0-9]"),
    ("water", (), 0.9, "น้ำซุป", r"น้ำซุป|น้ำสต็อก|สต๊อก|ซุปก้อน|ซุปผง|ผงซุป|ดาชิ|คนอร์|น้ำดื่ม|น้ำเดือด|น้ำอุณหภูมิ|น้ำต้มสะอาด"),
    # เครื่องปรุง
    ("seasoning", (), 0.95, "เครื่องปรุงรส",
     r"น้ำปลา|ซีอิ๊ว|ซีอิ้ว|ซอส|มัสตาร์ด|ซัลซ่า|กรดมะนาว|แกงกะหรี่|^เครื่อง(พะโล้|ต้มยำ|ยาจีน|ปรุง|แกง)|ซอย(หอย|ปรุง)|เกลือ|น้ำตาล|ผงปรุง|รสดี|ผงชูรส|น้ำส้มสายชู|พริกไทย|น้ำมันหอย|"
     r"โชยุ|มิริน|มิโซะ|โคชูจัง|เต้าเจี้ยว|กะปิ|ปลาร้า|น้ำบูดู|น้ำผึ้ง|น้ำเชื่อม|แบะแซ|กลูโคส|ไซรัป|"
     r"มะขามเปียก|น้ำมะขาม|น้ำมะนาว|^มะนาว|เลมอน|ผิวมะกรูด|น้ำพริก|พริกแกง|น้ำจิ้ม|สามเกลอ|ข้าวคั่ว|ข้าวเบือ|"
     r"น้ำกระเทียมดอง|น้ำส้มพริกดอง"),
    ("seasoning", (), 0.95, "เครื่องเทศ/สารช่วย",
     r"^ผง|ผงฟู|เบกกิ้ง|เบคกิ้ง|โป๊ยกั้ก|ไทม์|ดอกจันท|ลูกจันท|ยีสต์|กลิ่น|วานิลลา|วนิลา|สีผสม|ผงกะหรี่|ผงพะโล้|ผงขมิ้น|อบเชย|โป๊ยกั๊ก|โป้ยกั๊ก|ยี่หร่า|"
     r"ลูกผักชี|เม็ดผักชี|กานพลู|กระวาน|ออริกาโน|โรสแมรี|ไธม์|ปาปริก้า|ปาปิก้า|คาเยน|ชวงเจีย|ผงวุ้น|เจลาติน|"
     r"ครีมออฟทาร์ทาร์|สารส้ม|ผงโกโก้|โกโก้|ผงชาเขียว|ผงกาแฟ|กาแฟ|ใบชา|ชาไทย|ใบเตย|ดอกอัญชัน|ดอกมะลิ"),
    ("food", ("fat",), 0.95, "น้ำมัน", r"^น้ำมัน"),
    ("seasoning", (), 0.9, "เครื่องดื่มแอลกอฮอล์", r"เหล้า|ไวน์|สาเก|เตกีล่า|วอดก้า|รัม$|บรั่นดี|เบียร์|โซจู"),
    # สมุนไพร / เครื่องหอม (ใส่ปริมาณน้อย ไม่นับเป็นผัก)
    ("herb", (), 0.85, "สมุนไพร/เครื่องหอม",
     r"กระเทียม|กระเทียบ|หอมแดง|หัวหอม|หอมหัวเล็ก|ตระไคร้|สาระแหน่|สะระแน่|มินต์|พาร์สเล่|หอมเจียว|^ข่า|ตะไคร้|มะกรูด|รากผักชี|ผักชี|ต้นหอม|^พริก|ขิง|กระชาย|ขมิ้น|"
     r"โหระพา|กะเพรา|กระเพรา|แมงลัก|สะระแหน่|ผักแพว|พาร์สลี|พาสลีย์|เบซิล|โรสแมรี่|ใบยี่หร่า|ใบกระวาน"),
    # ไม่ใช่อาหาร
    ("non_food", (), 0.9, "ไม่ใช่อาหาร", r"ใบตอง|ไม้เสียบ|กระทง|^แก้ว$|^ถุง|ถุงพลาสติก|ฟอยล์|ฟรอยด์|กระดาษ|ขวด|เชือก|^เตา|พิมพ์|^มีด|^ถ้วย|พิชเชอร์|"
     r"^หม้อ|พลาสติก|^เทียน|กระบอก|หัวบีบ|^ไม้|ใบไผ่|ใบจาก|กาบมะพร้าว|^เครื่อง(ตี|อบ)|หลักไม้"),
]

# --- กฎสะสม: ทุกคำที่ตรงเพิ่มหมู่ (group, confidence, label, regex) -------------------------------
ACCUMULATE_RULES: list[tuple[str, float, str, str]] = [
    # หมู่ 1 เนื้อสัตว์ ไข่ นม ถั่ว
    ("protein", 0.95, "เนื้อสัตว์",
     r"หมู|ไก่|วัว|^เนื้อ$|เนื้อ(วัว|โค|สัน|หมู|ไก่|ปลา|บด|สไลซ์|ริบ|แดดเดียว|ใบพาย|น่อง|แกะ|เป็ด|ปู|กุ้ง|ติดมัน|ออส|วากิว|อก|สะโพก|เสือ|ซี่โครง|แดง|ล้วน|เอ็น|สัตว์|กบ)|กระเพาะ|^หัวใจ|โบโลน่า|"
     r"กุ้ง|ปลา(?!ย)|หมึก|หอย|^ปู|ปูม้า|ปูอัด|ปูนา|กรรเชียงปู|เป็ด|ไข่|ตับ|ไส้(กรอก|อ่อน|ตัน|หมู|อั่ว|ไก่|วัว)|เครื่องใน|สามชั้น|ซี่โครง|สันคอ|สันนอก|"
     r"สันใน|สะโพก|น่อง|ปีก|ตีนไก่|แฮม|ไส้กรอก|เบคอน|ลูกชิ้น|กุนเชียง|แหนม|แซลมอน|ทูน่า|กั้ง|ปลาหมึก|ซูริมิ|"
     r"^กบ|เนื้อแกะ|หนังหมู|แคบหมู|แซลม่อน|มีทบอล|เปปเปอโรนี|แอนโชวี|ชิคุวะ"),
    ("protein", 0.7, "กระดูก (ต้มน้ำซุป)", r"กระดูก|^เล้ง"),
    ("protein", 0.9, "ถั่ว/เต้าหู้", r"ถั่ว|ถัว|เต้าหู้|ฟองเต้าหู้|โปรตีนเกษตร|เทมเป้"),
    ("protein", 0.9, "นม/ชีส", r"^นม|นมสด|นมผง|หัวนม|โยเกิร์ต|ชีส|มอซซาเรลล่า|พาร์เมซาน|เชดดาร์|ครีมชีส"),
    # หมู่ 2 ข้าว-แป้ง
    ("carb", 0.95, "ข้าว-แป้ง",
     r"ข้าว|แป้ง|^เส้น|วุ้นเส้น|เส้นหมี่|ก๋วยเตี๋ยว|สปาเกต|ธัญพืช|คอนเฟลก|บะหมี่|หมี่|มาม่า|ขนมจีน|ขนมปัง|เกี๊ยว|มันฝรั่ง|มันเทศ|มันสำปะหลัง|มันม่วง|"
     r"มันญี่ปุ่น|มันหวาน|มันบด|เผือก|โอ๊ต|ซีเรียล|พาสต้า|สปาเก็ตตี|มักกะโรนี|ตอร์ติญ่า|โรตี|พาย|ครัวซองต์|บิสกิต|แครกเกอร์|"
     r"ลูกเดือย|ข้าวโพด|ขนมถ้วย|ต๊อก"),
    # หมู่ 3 ผัก
    ("mineral", 0.9, "ผัก",
     r"ผัก|คะน้า|กะหล่ำ|แครอท|แคร์รอต|แคร์รอท|แตง(?!โม)|บวบ|มะเขือ|เห็ด|ไชเท้า|ไช้เท้า|แห้ว|ชะอม|ตำลึง|บรอกโคลี|บร็อคโคลี|"
     r"บล็อคโคลี|หน่อไม้|หัวปลี|ไหลบัว|สายบัว|ฟักทอง|ฟัก|ขึ้นฉ่าย|เซเลอรี|มะระ|ดอกแค|^ยอด|ยอดมะพร้าว|กระถิน|กวางตุ้ง|บ๊อกฉ่อย|กรีนโอ๊ค|บีทรูท|สะตอ|ซูกินี|"
     r"กิมจิ|มันแกว|รากบัว|ถั่วงอก|ผักโขม|ปวยเล้ง|คื่นช่าย|ใบชะพลู|ใบบัวบก|บัวบก|ผักกาด|สลัด|ข้าวโพดอ่อน|มะละกอดิบ|"
     r"มะรุม|ผักหวาน|เพกา|ลิ้นฟ้า|ผักเหลียง|ใบย่านาง|ย่านาง|หน่อ|ดอกขจร|ดอกกุยช่าย|สาหร่าย"),
    # หมู่ 4 ผลไม้
    ("vitamin", 0.9, "ผลไม้",
     r"(?<!หมึก)กล้วย|มะม่วง(?!หิมพานต์)|สับปะรด|สัปปะรด|สตอเบอ|แคนตาลูป|กระท้อน|มะยงชิด|มะละกอ|^ส้ม|ส้มเขียวหวาน|ส้มโอ|แอปเปิ|แอ๊ปเปิ้ล|องุ่น|สตรอ|แตงโม|เมลอน|^ฝรั่ง|ลำไย|"
     r"ลิ้นจี่|เงาะ|มังคุด|ทุเรียน|ขนุน|ลูกเกด|พุทรา|เชอร์รี|บลูเบอร์รี|ราสเบอร์รี|เบอร์รี่|กีวี|มะยม|มะขามหวาน|"
     r"ลูกตาล|ลูกชิด|อะโวคาโด|อาโวคาโด|เสาวรส|มะเฟือง|แก้วมังกร|ผลไม้|ลูกพีช|พีช|ลูกแพร์|สาลี่|(?<!ปลา)ทับทิม|"
     r"น้ำส้ม(?!สายชู)|มะปราง|ละมุด|ชมพู่|น้อยหน่า|ระกำ|สละ|ลองกอง|มะขามป้อม|ตะลิงปลิง|มะดัน|ส้มแขก"),
    # หมู่ 5 ไขมัน
    ("fat", 0.95, "ไขมัน",
     r"น้ำมัน|(?<!พร่องมัน)เนย|มาการีน|ชอร์ตเทนนิ่ง|กะทิ|ครีม|มายองเนส|มันหมู|มันแข็ง|มันไก่|สามชั้น|เบคอน|หนังหมู|แคบหมู|"
     r"ช็อกโกแลต|ช็อคโกแลต|อะโวคาโด|อาโวคาโด|ถั่วลิสง|^งา|งาขาว|งาดำ|เมล็ดทานตะวัน|ชีส|มอซซาเรลล่า|พาร์เมซาน|เชดดาร์"),
]

_STOP = [(k, g, c, label, re.compile(rx)) for k, g, c, label, rx in STOP_RULES]
SOFT_STOP_KINDS = {"seasoning", "herb", "water", "non_food"}
_ACC = [(g, c, label, re.compile(rx)) for g, c, label, rx in ACCUMULATE_RULES]


def normalize(name: str) -> str:
    return re.sub(r"\s+", "", str(name)).replace("ํ้า", "้ำ").replace("ํา", "ำ")


def classify_rule(name: str) -> dict | None:
    """คืน dict(kind, groups, confidence, matched) หรือ None ถ้าไม่มีกฎไหนตรง"""
    n = normalize(name)
    # คำอาหารที่ขึ้นต้นก่อนคำเครื่องปรุง/สมุนไพรในชื่อ = ตัววัตถุดิบหลัก ("มะม่วงแก้วขมิ้น", "เป็ดย่างเกลือ")
    # ส่วน "น้ำปลา" / "ผงปรุงรสไก่" คำเครื่องปรุงขึ้นก่อน → ยังเป็นเครื่องปรุง
    acc_starts = [m.start() for *_, rx in _ACC if (m := rx.search(n))]
    first_food = min(acc_starts) if acc_starts else None
    for kind, groups, conf, label, rx in _STOP:
        m = rx.search(n)
        if not m:
            continue
        if kind in SOFT_STOP_KINDS and first_food is not None and first_food < m.start():
            continue
        return {"kind": kind, "groups": list(groups), "confidence": conf, "matched": label}
    groups: list[str] = []
    confs: list[float] = []
    labels: list[str] = []
    for group, conf, label, rx in _ACC:
        if rx.search(n) and group not in groups:
            groups.append(group)
            confs.append(conf)
            labels.append(label)
    if not groups:
        return None
    return {"kind": "food", "groups": order_groups(groups), "confidence": min(confs), "matched": "+".join(labels)}


def order_groups(groups) -> list[str]:
    return [g for g in GROUPS if g in set(groups)]


# --- LLM ---------------------------------------------------------------------------------------

LLM_SYSTEM = (
    "คุณเป็นนักโภชนาการไทย จัดวัตถุดิบเข้าอาหารหลัก 5 หมู่ของไทย ตอบเป็น JSON เท่านั้น\n"
    "หมู่: protein = หมู่ 1 เนื้อสัตว์ เครื่องใน ไข่ นม ถั่วเมล็ดแห้ง | carb = หมู่ 2 ข้าว แป้ง เส้น เผือก มัน ธัญพืช | "
    "mineral = หมู่ 3 ผัก (รวมผักดอง) | vitamin = หมู่ 4 ผลไม้ (รวมผลไม้แห้ง/ดอง) | "
    "fat = หมู่ 5 น้ำมัน ไขมันสัตว์ กะทิ เนย มะพร้าวแก่\n"
    "กติกา:\n"
    "- kind=food ต้องมี groups อย่างน้อย 1 หมู่ ถ้าตอบหมู่ไม่ได้ให้ใช้ kind อื่น\n"
    "- groups เป็น [] เมื่อ kind เป็น seasoning (เครื่องปรุง ซอส น้ำตาล น้ำเชื่อม เครื่องเทศ สารเคมีทำอาหาร), "
    "herb (สมุนไพรหรือยาจีนที่ใส่ปริมาณน้อย), water (น้ำ เครื่องดื่มที่ไม่มีสารอาหารหลัก), "
    "non_food (อุปกรณ์ ภาชนะ ของตกแต่งที่ไม่ได้กิน)\n"
    "- วัตถุดิบอยู่ได้หลายหมู่ ถ้าเป็นอาหารสำเร็จหรือขนมให้ใส่หมู่ของส่วนประกอบหลัก\n"
    "ตัวอย่าง: ถั่วลิสง → food [protein, fat] | ผักกาดดอง → food [mineral] | ลูกพรุน → food [vitamin] | "
    "ขนมเปี๊ยะ → food [carb, fat] | นมเปรี้ยว → food [protein] | น้ำอัดลม → water [] | โสม → herb [] | "
    "ตะเกียบ → non_food []\n"
    "confidence = ความมั่นใจ 0 ถึง 1 (ไม่แน่ใจให้ต่ำกว่า 0.6)"
)


def llm_classify(names: list[str], model: str) -> dict[str, dict]:
    """ถาม LLM ทีละชุด คืน {name: {kind, groups, confidence}} — ชุดที่ล้มเหลวจะไม่มีใน dict"""
    import requests

    out: dict[str, dict] = {}
    for start in range(0, len(names), LLM_BATCH):
        batch = names[start:start + LLM_BATCH]
        listing = "\n".join(f"{i + 1}. {n}" for i, n in enumerate(batch))
        user = (f"จัดหมู่ให้วัตถุดิบ {len(batch)} รายการนี้\n{listing}\n\n"
                'ตอบรูปแบบ {"items":[{"i":1,"kind":"food","groups":["protein"],"confidence":0.8}, ...]} '
                "ให้ครบทุกข้อตามหมายเลข")
        for attempt in (1, 2):
            t0 = time.perf_counter()
            try:
                r = requests.post(f"{OLLAMA_HOST}/api/chat", timeout=180, json={
                    "model": model, "stream": False, "think": False, "format": "json",
                    "options": {"temperature": 0, "seed": 7, "num_predict": 2500},
                    "messages": [{"role": "system", "content": LLM_SYSTEM}, {"role": "user", "content": user}],
                })
                r.raise_for_status()
                items = json.loads(r.json()["message"]["content"]).get("items", [])
                got = 0
                for it in items:
                    idx = int(it.get("i", 0)) - 1
                    if not 0 <= idx < len(batch):
                        continue
                    groups = order_groups(g for g in (it.get("groups") or []) if g in GROUPS)
                    kind = it.get("kind") if it.get("kind") in ("food", "seasoning", "herb", "water", "non_food") else None
                    kind = kind or ("food" if groups else "seasoning")
                    if kind != "food":
                        groups = []
                    elif not groups:
                        kind = "unknown"   # LLM บอกว่าเป็นอาหารแต่ระบุหมู่ไม่ได้ → ให้คนตรวจ
                    conf = it.get("confidence")
                    conf = min(float(conf), LLM_CONFIDENCE_CAP) if isinstance(conf, (int, float)) else 0.5
                    out[batch[idx]] = {"kind": kind, "groups": groups, "confidence": round(conf, 2)}
                    got += 1
                print(f"  llm batch {start // LLM_BATCH + 1}: {got}/{len(batch)} in {time.perf_counter() - t0:.1f}s")
                break
            except Exception as exc:  # noqa: BLE001 — ชุดนี้ล้ม → ลองอีกครั้ง แล้วข้าม (ไปอยู่ unknown)
                print(f"  llm batch {start // LLM_BATCH + 1} attempt {attempt} failed: {type(exc).__name__}")
    return out


# --- main ----------------------------------------------------------------------------------------

def build(use_llm: bool, model: str) -> pd.DataFrame:
    master = pd.read_csv(MASTER_CSV, encoding="utf-8-sig", dtype=str).fillna("")
    cache: dict[str, dict] = json.loads(LLM_CACHE.read_text(encoding="utf-8")) if LLM_CACHE.exists() else {}

    rows, pending = [], []
    for r in master.itertuples():
        res = classify_rule(r.name)
        if res:
            rows.append({**res, "source": "rule"})
        else:
            rows.append(None)
            pending.append(r.name)

    if use_llm:
        todo = [n for n in dict.fromkeys(pending) if n not in cache]
        if todo:
            print(f"LLM ({model}) for {len(todo)} names not in cache ...")
            fresh = llm_classify(todo, model)
            for name, v in fresh.items():
                cache[name] = {**v, "model": model}
            LLM_CACHE.write_text(json.dumps(dict(sorted(cache.items())), ensure_ascii=False, indent=1), encoding="utf-8")

    out = []
    for r, res in zip(master.itertuples(), rows):
        if res is None:
            hit = cache.get(r.name) if use_llm else None
            if hit:
                res = {"kind": hit["kind"], "groups": hit["groups"], "confidence": hit["confidence"],
                       "matched": f"llm:{hit.get('model', '')}", "source": "llm"}
            else:
                res = {"kind": "unknown", "groups": [], "confidence": 0.0, "matched": "", "source": "none"}
        out.append({
            "ingredient_master_id": r.ingredient_master_id,
            "name": r.name,
            "food_groups": "|".join(res["groups"]),
            "food_groups_th": "|".join(GROUPS[g] for g in res["groups"]),
            "kind": res["kind"],
            "source": res["source"],
            "confidence": res["confidence"],
            "matched": res["matched"],
            "needs_review": "yes" if res["source"] != "rule" or res["confidence"] < REVIEW_BELOW else "",
            "recipe_count": r.recipe_count,
        })
    return pd.DataFrame(out, columns=OUT_COLUMNS)


def main(argv: list[str] | None = None) -> None:
    p = argparse.ArgumentParser(prog="python -m scraper.processing.match.build_food_groups")
    p.add_argument("--no-llm", action="store_true", help="ใช้กฎคำสำคัญอย่างเดียว (ที่เหลือเป็น unknown)")
    p.add_argument("--model", default=LLM_MODEL, help=f"โมเดล Ollama (default {LLM_MODEL})")
    args = p.parse_args(argv)

    df = build(use_llm=not args.no_llm, model=args.model)
    df.to_csv(OUT_CSV, index=False, encoding="utf-8-sig")
    print(f"wrote {OUT_CSV} ({len(df)} rows)")
    print(df.groupby(["source", "kind"]).size().to_string())
    for g, th in GROUPS.items():
        n = df["food_groups"].str.split("|").apply(lambda gs: g in gs).sum()
        print(f"  {g:8} {th:10} {n}")


if __name__ == "__main__":
    main()
