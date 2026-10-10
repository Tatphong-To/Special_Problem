"""ค่าตั้งของชุดเทสต์ e2e (API + Playwright) — ทุกชุด import ไฟล์นี้ ไม่มี secret ในโค้ด.

URL/พอร์ตอ่านจาก env (ค่าเริ่มต้น = พอร์ตเทสต์ใน docs/AGENTS.md):
  E2E_FRONTEND  http://localhost:4300   (ng serve --port 4300 + proxy /api → 8082)
  E2E_API       http://localhost:8082   (backend สำหรับเทสต์)
  E2E_MOCK_LLM  http://localhost:11501  (mock_ollama.py)
  E2E_MAILPIT   http://localhost:8025   (Mailpit web/API — SMTP 1025)
รหัสผ่านของบัญชีทดสอบ (สร้างแล้วลบทุกรอบ) สุ่มใหม่ทุกครั้งที่รัน ตามกฎ backend (9 ตัว: a-z, A-Z, อักขระพิเศษ อย่างละ 1 + ตัวเลข 6)
หรือกำหนดเองด้วย E2E_TEST_PASSWORD / E2E_TEST_NEW_PASSWORD.
DB: เข้าผ่าน `docker exec <E2E_PG_CONTAINER> psql` (ไม่ใช้รหัสผ่าน) หรือ DSN จาก $MEALREC_DSN / backend/.env (ดู dsn())
"""
import os
import random
import re
from urllib.parse import quote

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))
# ผลของการรัน (ภาพหน้าจอ, state.json, ledger ของ test_cleanup) — อยู่ใน .gitignore
OUT = os.path.join(HERE, "shots")
os.makedirs(OUT, exist_ok=True)

BASE = os.environ.get("E2E_FRONTEND", "http://localhost:4300").rstrip("/")
API = os.environ.get("E2E_API", "http://localhost:8082").rstrip("/")
MOCK = os.environ.get("E2E_MOCK_LLM", "http://localhost:11501").rstrip("/")
MAIL = os.environ.get("E2E_MAILPIT", "http://localhost:8025").rstrip("/")
PG_CONTAINER = os.environ.get("E2E_PG_CONTAINER", "mealrec-postgres")
VENV_PY = os.environ.get("E2E_PYTHON", os.path.join(ROOT, "scraper", ".venv", "Scripts", "python.exe"))


def _password(upper: str, lower: str, special: str) -> str:
    return upper + lower + "".join(random.choice("0123456789") for _ in range(6)) + special


PW = os.environ.get("E2E_TEST_PASSWORD") or _password("A", "b", "!")
NEW_PW = os.environ.get("E2E_TEST_NEW_PASSWORD") or _password("C", "d", "?")
if NEW_PW == PW:
    NEW_PW = _password("E", "f", "#")


def other_password(pw: str) -> str:
    """รหัสผ่านที่ถูกกฎแต่ไม่ตรงกับ pw (ทดสอบ "ยืนยันรหัสผ่านไม่ตรง" / รหัสผิด)"""
    last = pw[-2]
    return pw[:-2] + ("1" if last != "1" else "2") + pw[-1]


def backend_env() -> dict:
    """อ่าน backend/.env (ไม่พิมพ์ค่า) — ว่างถ้าไม่มีไฟล์"""
    path = os.path.join(ROOT, "backend", ".env")
    if not os.path.exists(path):
        return {}
    out = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line and not line.startswith("#") and "=" in line:
                k, v = line.split("=", 1)
                out[k.strip()] = v.strip()
    return out


def dsn() -> str:
    """DSN ของ Postgres สำหรับสคริปต์ Python ในโปรเจกต์: $MEALREC_DSN ก่อน ไม่งั้นสร้างจาก DB_URL/DB_USERNAME/DB_PASSWORD ใน backend/.env"""
    if os.environ.get("MEALREC_DSN"):
        return os.environ["MEALREC_DSN"]
    env = backend_env()
    m = re.match(r"jdbc:postgresql://([^/]+)/(\w+)", env.get("DB_URL", ""))
    if not m or "DB_USERNAME" not in env:
        raise SystemExit("ตั้ง $MEALREC_DSN หรือ DB_URL/DB_USERNAME/DB_PASSWORD ใน backend/.env ก่อน")
    return f"postgresql://{quote(env['DB_USERNAME'])}:{quote(env.get('DB_PASSWORD', ''))}@{m.group(1)}/{m.group(2)}"


def shots(name: str) -> str:
    """โฟลเดอร์ภาพหน้าจอของชุดนั้น: tests/e2e/shots/<name>"""
    path = os.path.join(OUT, name)
    os.makedirs(path, exist_ok=True)
    return path


def bcrypt_hash(password: str) -> str:
    """bcrypt ($2a$, cost 10 — ตัวเดียวกับ Spring BCryptPasswordEncoder) สำหรับบัญชี fixture ที่ใส่ตรงเข้า DB.
    ใช้ pgcrypto ที่ติดตั้งใน DB อยู่แล้ว (SELECT อย่างเดียว ไม่เขียน DB) — venv ไม่ต้องมี bcrypt; ห้ามใช้กับรหัสผ่านจริง"""
    import subprocess
    lit = password.replace("'", "''")
    out = subprocess.run(["docker", "exec", "-i", PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec", "-tA"],
                         input=f"SELECT crypt('{lit}', gen_salt('bf', 10))", capture_output=True, text=True, encoding="utf-8")
    h = out.stdout.strip()
    if not h.startswith("$2a$"):
        raise RuntimeError("สร้าง bcrypt hash ไม่สำเร็จ: " + out.stderr.strip())
    return h
