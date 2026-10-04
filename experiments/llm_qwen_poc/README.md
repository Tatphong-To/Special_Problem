# LLM POC — Qwen บน Ollama (ตัวทดสอบเบื้องต้นไว้นำเสนอ)

การทดลอง **แยกเดี่ยว** สำหรับพิสูจน์ flow แบบควบคุมได้: rulebase ใน Python
คัดกรองข้อมูลเมนูตามเงื่อนไขก่อน แล้ว LLM (Qwen ผ่าน Ollama) ทำหน้าที่
**สรุปและเรียบเรียงเฉพาะผลที่ผ่านกฎแล้ว** ไม่เลือกเมนูหรือคำนวณข้อมูลเอง

> ไม่แตะ pipeline หลัก (scraper / backend / frontend) และไม่ยุ่งกับฐานข้อมูลจริง
> context ที่ใช้เป็นข้อมูล **จำลอง** ใน [`context_data.py`](context_data.py)

---

## หมายเหตุเรื่องชื่อโมเดล

ณ ตอนที่เขียน **ยังไม่มี `qwen3.5:9b`** เป็นทางการบน Ollama รุ่นที่ใช้แทนได้:

| โมเดล | ขนาด | คำสั่ง pull |
|---|---|---|
| `qwen3:8b` (default) | ~8B | `ollama pull qwen3:8b` |
| `qwen2.5:7b` | 7B | `ollama pull qwen2.5:7b` |
| `qwen2.5:14b` | 14B | `ollama pull qwen2.5:14b` |

เปลี่ยนรุ่นได้ด้วย env `OLLAMA_MODEL` หรือ flag `--model` ตอนรัน

---

## เตรียมเครื่อง (ครั้งเดียว)

1. ติดตั้ง Ollama — <https://ollama.com/download> แล้วเปิด service
   ```bash
   ollama serve            # ถ้ายังไม่ได้เปิดอัตโนมัติ
   ```
2. โหลดโมเดล
   ```bash
   ollama pull qwen3:8b
   ```
3. venv + deps (รันจาก **root ของโปรเจกต์**)
   ```bash
   python -m venv experiments/llm_qwen_poc/.venv
   source experiments/llm_qwen_poc/.venv/Scripts/activate   # Windows Git Bash
   # PowerShell: experiments\llm_qwen_poc\.venv\Scripts\Activate.ps1
   pip install -r experiments/llm_qwen_poc/requirements.txt
   ```
4. (ถ้าต้องปรับค่า) ก็อป `.env.example` เป็น `.env`
   ```bash
   cp experiments/llm_qwen_poc/.env.example experiments/llm_qwen_poc/.env
   ```

---

## รัน

รันเป็น module จาก **root ของโปรเจกต์** เสมอ (`python -m experiments.llm_qwen_poc.run_demo`)

```bash
# 1) เช็คว่าต่อ Ollama ได้ + มีโมเดลอะไรบ้าง
python -m experiments.llm_qwen_poc.run_demo --check

# 2) รันทุก scenario แบบเห็นคำตอบไหลทีละ token (เหมาะกับตอนนำเสนอ)
python -m experiments.llm_qwen_poc.run_demo --stream

# 3) รัน scenario เดียว (คีย์: fridge / diet_budget / allergy / history_review)
python -m experiments.llm_qwen_poc.run_demo --scenario diet_budget --stream

# 4) เปลี่ยนโมเดล + เก็บผลเป็น JSON ไว้แนบสไลด์
python -m experiments.llm_qwen_poc.run_demo --model qwen2.5:7b --json experiments/llm_qwen_poc/demo.out.json

# 5) โหมดคุยโต้ตอบสด
python -m experiments.llm_qwen_poc.run_demo --interactive
```

ทุกคำตอบจะพิมพ์บรรทัด `[stats]` ต่อท้าย — เวลา, จำนวน token, tokens/s (ไว้พูดเรื่อง performance)

---

## ไฟล์ในโฟลเดอร์นี้

| ไฟล์ | หน้าที่ |
|---|---|
| [`config.py`](config.py) | อ่าน env / `.env` (host, model, temperature, ...) |
| [`client.py`](client.py) | client บาง ๆ เรียก Ollama `/api/chat` (มี stream + สถิติ) |
| [`context_data.py`](context_data.py) | ข้อมูลเมนู/ราคา/ประวัติการกิน **จำลอง** |
| [`rulebase.py`](rulebase.py) | กฎ deterministic สำหรับคัดแคลอรี งบ แพ้ และของในตู้เย็น |
| [`scenarios.py`](scenarios.py) | 4 สถานการณ์ทดสอบ + เงื่อนไข rulebase + prompt สำหรับการเรียบเรียง |
| [`run_demo.py`](run_demo.py) | CLI: `--check / --stream / --scenario / --model / --json / --interactive` |

---

## ต่อยอดเข้าระบบจริง

- `context_data` → เปลี่ยนเป็น query Postgres จริง (recipe / ingredient_master /
  product / food_nutrition_serving) แล้วส่งข้อมูลเข้า `rulebase` แทน hardcode
- `client.OllamaClient` → ย้าย logic ไป `backend/` (package `llm/` ตาม PLAN Phase 4–6)
  หรือครอบเป็น service ให้ controller เรียก
- system prompt ใน `scenarios.SYSTEM_PERSONA` → เก็บเป็น prompt template ของระบบ
