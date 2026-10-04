"""ค่า config ทั้งหมดอ่านจาก environment variable (มี default ให้)

ตั้งค่าได้ 2 ทาง:
  1) export ตัวแปรใน shell ก่อนรัน
  2) ใส่ใน experiments/llm_qwen_poc/.env แล้วโหลดเอง (ดู README)

หมายเหตุเรื่องชื่อโมเดล:
  ณ ตอนเขียน ยังไม่มี "qwen3.5:9b" อย่างเป็นทางการบน Ollama
  รุ่นที่ใกล้เคียงและใช้ทดสอบได้:
    - qwen3:8b       (Qwen3, ~8B)  << default ของ POC นี้
    - qwen2.5:7b     (Qwen2.5, 7B)
    - qwen2.5:14b    (Qwen2.5, 14B)
  เปลี่ยนได้ด้วย env OLLAMA_MODEL หรือ flag --model ตอนรัน
"""

from __future__ import annotations

import os


def _load_dotenv() -> None:
    """โหลด .env แบบง่าย ๆ (ไม่พึ่ง python-dotenv) ถ้าไฟล์มีอยู่"""
    here = os.path.dirname(os.path.abspath(__file__))
    path = os.path.join(here, ".env")
    if not os.path.isfile(path):
        return
    with open(path, "r", encoding="utf-8") as fh:
        for line in fh:
            line = line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            key, _, value = line.partition("=")
            key, value = key.strip(), value.strip().strip('"').strip("'")
            os.environ.setdefault(key, value)


_load_dotenv()

OLLAMA_HOST: str = os.getenv("OLLAMA_HOST", "http://localhost:11434").rstrip("/")
OLLAMA_MODEL: str = os.getenv("OLLAMA_MODEL", "qwen3:8b")
REQUEST_TIMEOUT: int = int(os.getenv("OLLAMA_TIMEOUT", "120"))
TEMPERATURE: float = float(os.getenv("OLLAMA_TEMPERATURE", "0.4"))
# num_predict = จำกัดความยาวคำตอบ (token) กัน generate ยาวเกินตอนเดโม
NUM_PREDICT: int = int(os.getenv("OLLAMA_NUM_PREDICT", "800"))
