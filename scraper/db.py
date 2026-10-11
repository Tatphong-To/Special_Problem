"""การเชื่อมต่อ Postgres ของสคริปต์ Python ทั้งโปรเจกต์ — แทน psycopg2 (Windows Application Control บล็อก DLL ของ libpq บนเครื่องนี้).

คุยกับ DB ผ่าน `docker exec -i <container> psql` หนึ่ง session ต่อ connection (transaction ข้ามหลายคำสั่งได้เหมือน psycopg2):
- ชื่อ DB / ผู้ใช้ อ่านจาก DB_URL / DB_USERNAME ใน backend/.env (ไม่ต้องตั้ง environment variable); container = $MEALREC_PG_CONTAINER
  หรือ mealrec-postgres (docker-compose)
- API ที่สคริปต์เดิมใช้: connect(), conn.cursor(), cur.execute(sql, params) แบบ %s / %(name)s, executemany, fetchone/fetchall/
  fetchmany, rowcount, conn.commit()/rollback()/close(), `with connect() as conn` (จบปกติ = commit), execute_values, execute_batch
- AUTOCOMMIT off (เริ่ม transaction เองแบบ psycopg2); คำสั่งพลาด → DatabaseError (ต้อง rollback เอง เหมือน psycopg2)
- ผลลัพธ์อ่านผ่าน row_to_json: int / Decimal (numeric) / bool / str / list / dict (json) ตามชนิดจริง, uuid เป็น str (เหมือน psycopg2),
  date → datetime.date, timestamp → datetime.datetime

ใช้ psql/query/lit สำหรับงานสั้น ๆ ครั้งเดียว (ไม่ต้องเปิด connection)
"""
from __future__ import annotations

import csv
import io
import json
import os
import re
import subprocess
import threading
import uuid
from datetime import date, datetime, time
from decimal import Decimal
from pathlib import Path

REPO = Path(__file__).resolve().parents[1]
BACKEND_ENV = REPO / "backend" / ".env"
PG_CONTAINER = os.environ.get("MEALREC_PG_CONTAINER", "mealrec-postgres")
_END = "__KINRAI_END__"
_ERR = "__KINRAI_ERR__"
_CNT = "__KINRAI_COUNT__"


class DatabaseError(Exception):
    pass


def backend_env(path: Path = BACKEND_ENV) -> dict[str, str]:
    out: dict[str, str] = {}
    if path.exists():
        for line in path.read_text(encoding="utf-8").splitlines():
            line = line.strip()
            if line and not line.startswith("#") and "=" in line:
                k, v = line.split("=", 1)
                out[k.strip()] = v.strip().strip('"').strip("'")
    return out


def target() -> tuple[str, str]:
    """(user, database) จาก DB_URL / DB_USERNAME ใน backend/.env"""
    env = backend_env()
    m = re.match(r"jdbc:postgresql://[^/]+/([\w-]+)", env.get("DB_URL", ""))
    if not m or "DB_USERNAME" not in env:
        raise SystemExit("ไม่พบค่าเชื่อมต่อ DB: ตั้ง DB_URL / DB_USERNAME ใน backend/.env")
    return env["DB_USERNAME"], m.group(1)


def _psql_cmd(*extra: str) -> list[str]:
    user, db = target()
    return ["docker", "exec", "-i", PG_CONTAINER, "psql", "-U", user, "-d", db, "-X", *extra]


# --- ค่าคงที่ SQL ------------------------------------------------------------------------------------

def lit(value) -> str:
    """ค่าคงที่ SQL (standard_conforming_strings = on) แบบที่ psycopg2 แปลงพารามิเตอร์"""
    if value is None:
        return "NULL"
    if isinstance(value, bool):
        return "TRUE" if value else "FALSE"
    if isinstance(value, (int, Decimal)) or (isinstance(value, float) and value == value):
        return str(value)
    if isinstance(value, float):
        return "'NaN'::float8"
    if isinstance(value, (datetime, date, time)):
        return "'" + value.isoformat() + "'"
    if isinstance(value, uuid.UUID):
        return "'" + str(value) + "'"
    if isinstance(value, list):
        return "ARRAY[" + ",".join(lit(v) for v in value) + "]" if value else "'{}'"
    if isinstance(value, tuple):
        return "(" + ",".join(lit(v) for v in value) + ")"
    if isinstance(value, dict):
        value = json.dumps(value, ensure_ascii=False)
    s = str(value)
    if "\x00" in s:
        raise ValueError("ข้อความมีอักขระ NUL")
    return "'" + s.replace("'", "''") + "'"


_PLACEHOLDER = re.compile(r"%(%|s|\((\w+)\)s)")


def mogrify(sql: str, params=None) -> str:
    """แทน %s / %(name)s ด้วยค่าคงที่ (%% → %) — ไม่มี params = ส่ง SQL ตามเดิม (เหมือน psycopg2)"""
    if params is None:
        return sql
    seq = iter(params) if not isinstance(params, dict) else None

    def sub(m):
        if m.group(1) == "%":
            return "%"
        if m.group(2):
            return lit(params[m.group(2)])
        try:
            return lit(next(seq))
        except StopIteration:
            raise DatabaseError("พารามิเตอร์ไม่พอสำหรับ %s ใน SQL") from None

    return _PLACEHOLDER.sub(sub, sql)


# --- งานครั้งเดียว ----------------------------------------------------------------------------------

def psql(sql: str) -> str:
    """รัน SQL (ON_ERROR_STOP, autocommit) คืน stdout แบบไม่มีหัวตาราง; ล้ม → DatabaseError"""
    out = subprocess.run(_psql_cmd("-q", "-v", "ON_ERROR_STOP=1", "-tA"), input=sql, capture_output=True, text=True,
                         encoding="utf-8")
    if out.returncode:
        raise DatabaseError(f"psql ล้ม: {out.stderr.strip()[:400]}")
    return out.stdout


def query(sql: str) -> list[dict]:
    """SELECT → list ของ dict ค่าเป็น str (ผ่าน COPY … CSV HEADER)"""
    text = psql(f"COPY ({sql.strip().rstrip(';')}) TO STDOUT WITH CSV HEADER")
    return list(csv.DictReader(io.StringIO(text)))


# --- connection แบบ psycopg2 -------------------------------------------------------------------------

_RESULT_FIRST = re.compile(r"^\s*(select|with|values|table)\b", re.I)
_DML = re.compile(r"^\s*(insert|update|delete)\b", re.I)
_RETURNING = re.compile(r"\breturning\b", re.I)
_DATE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
_TIMESTAMP = re.compile(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?([+-]\d{2}:\d{2})?$")


def _strip_comments(sql: str) -> str:
    return re.sub(r"--[^\n]*", "", sql).strip()


def _value(v):
    if isinstance(v, str):
        if _DATE.match(v):
            return date.fromisoformat(v)
        if _TIMESTAMP.match(v):
            return datetime.fromisoformat(v)
    return v


class _Pairs(list):
    """object ของ JSON แบบเก็บคู่ครบ (คอลัมน์ชื่อซ้ำ เช่น count, count ไม่หาย)"""


def _plain(v):
    """object ซ้อนใน (คอลัมน์ json/jsonb) → dict ปกติ แบบ psycopg2"""
    if isinstance(v, _Pairs):
        return {k: _plain(x) for k, x in v}
    if isinstance(v, list):
        return [_plain(x) for x in v]
    return v


def _row(line: str) -> tuple:
    pairs = json.loads(line, parse_float=Decimal, object_pairs_hook=_Pairs)
    return tuple(_value(_plain(v)) for _, v in pairs)


class Connection:
    def __init__(self):
        self._p = subprocess.Popen(_psql_cmd("-q", "-tA", "-v", "ON_ERROR_STOP=0", "-v", "AUTOCOMMIT=off"),
                                   stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                                   text=True, encoding="utf-8", bufsize=1)
        # stderr ทิ้ง (error อ่านจากตัวแปร LAST_ERROR_MESSAGE ทาง stdout เพื่อลำดับถูก) — กัน pipe เต็ม
        threading.Thread(target=self._p.stderr.read, daemon=True).start()
        self.closed = False
        # ตรวจว่าเชื่อมต่อได้ (container ไม่รัน / ชื่อผิด → error ตั้งแต่ตอนนี้) แล้วปิด transaction —
        # SET TRANSACTION READ ONLY ต้องมาก่อนคำสั่งแรกของ transaction
        self._run("SELECT 1", "ROLLBACK")

    def _run(self, *statements: str) -> tuple[list[str], list[int]]:
        """ส่งคำสั่ง (ตรวจ error ทีละคำสั่ง) → (บรรทัดผลลัพธ์, ROW_COUNT ของแต่ละคำสั่ง); error แรก → DatabaseError"""
        if self.closed or self._p.poll() is not None:
            raise DatabaseError("connection ปิดแล้ว")
        script = []
        for st in statements:
            script.append(st.rstrip().rstrip(";") + ";")
            script.append(f"\\if :ERROR\n\\echo {_ERR} :LAST_ERROR_MESSAGE\n\\else\n\\echo {_CNT} :ROW_COUNT\n\\endif")
        script.append(f"\\echo {_END}")
        self._p.stdin.write("\n".join(script) + "\n")
        self._p.stdin.flush()
        lines, counts, error = [], [], None
        while True:
            line = self._p.stdout.readline()
            if line == "":
                raise DatabaseError("psql ปิดตัวกลางทาง (docker/container ยังรันอยู่ไหม?)")
            line = line.rstrip("\n")
            if line.startswith(_END):
                break
            if line.startswith(_CNT):
                c = line[len(_CNT):].strip()
                counts.append(int(c) if c.isdigit() else -1)
            elif line.startswith(_ERR):
                error = error or line[len(_ERR):].strip()
            elif error is None:
                lines.append(line)
        if error:
            raise DatabaseError(error)
        return lines, counts

    def cursor(self) -> "Cursor":
        return Cursor(self)

    def commit(self) -> None:
        self._run("COMMIT")

    def rollback(self) -> None:
        self._run("ROLLBACK")

    def close(self) -> None:
        if not self.closed:
            self.closed = True
            try:
                self._p.stdin.write("ROLLBACK;\n\\q\n")
                self._p.stdin.close()
                self._p.wait(timeout=10)
            except (OSError, subprocess.TimeoutExpired):
                self._p.kill()

    def __enter__(self) -> "Connection":
        return self

    def __exit__(self, exc_type, exc, tb) -> None:
        # เหมือน psycopg2: จบ block ปกติ = commit, มี exception = rollback (ไม่ปิด connection)
        if exc_type is None:
            self.commit()
        else:
            self.rollback()

    def __del__(self):
        try:
            self.close()
        except Exception:  # noqa: BLE001
            pass


class Cursor:
    def __init__(self, conn: Connection):
        self.connection = conn
        self.rowcount = -1
        self._rows: list[tuple] = []

    @staticmethod
    def _wrap(sql: str) -> tuple[str, bool]:
        body = _strip_comments(sql).rstrip().rstrip(";")
        if _RESULT_FIRST.match(body) or (_DML.match(body) and _RETURNING.search(body)):
            return f"WITH _q AS (\n{body}\n) SELECT row_to_json(_q) FROM _q", True
        return body, False

    def _send(self, stmt: str) -> None:
        body, returns = self._wrap(stmt)
        lines, counts = self.connection._run(body)
        self._rows = [_row(x) for x in lines if x] if returns else []
        self.rowcount = len(self._rows) if returns else (counts[-1] if counts else -1)

    def execute(self, sql: str, params=None) -> None:
        self._send(mogrify(sql, params))

    def executemany(self, sql: str, seq) -> None:
        stmts = [mogrify(sql, p) for p in seq]
        total = 0
        for i in range(0, len(stmts), 200):
            _, counts = self.connection._run(*stmts[i:i + 200])
            total += sum(c for c in counts if c > 0)
        self._rows, self.rowcount = [], total

    def fetchone(self):
        return self._rows.pop(0) if self._rows else None

    def fetchall(self) -> list[tuple]:
        rows, self._rows = self._rows, []
        return rows

    def fetchmany(self, size: int = 1) -> list[tuple]:
        rows, self._rows = self._rows[:size], self._rows[size:]
        return rows

    def __iter__(self):
        while self._rows:
            yield self._rows.pop(0)

    def close(self) -> None:
        self._rows = []

    def __enter__(self) -> "Cursor":
        return self

    def __exit__(self, *exc) -> None:
        self.close()


def connect() -> Connection:
    return Connection()


def execute_values(cur: Cursor, sql: str, argslist, template: str | None = None, page_size: int = 100, fetch: bool = False):
    """แบบ psycopg2.extras.execute_values: %s ตัวแรกใน SQL = VALUES หลายแถว (ทีละ page_size แถว), %% = %"""
    rows = list(argslist)
    out: list[tuple] = []
    total = 0
    for i in range(0, len(rows), page_size):
        values = ",".join(mogrify(template, r) if template else lit(tuple(r)) for r in rows[i:i + page_size])
        used = []

        def sub(m):
            if m.group(1) == "%":
                return "%"
            if m.group(1) == "s" and not used:
                used.append(1)
                return values
            raise DatabaseError("execute_values: SQL ต้องมี %s ตัวเดียว")

        cur._send(_PLACEHOLDER.sub(sub, sql))
        total += max(cur.rowcount, 0)
        if fetch:
            out.extend(cur.fetchall())
    cur.rowcount = total
    return out if fetch else None


def execute_batch(cur: Cursor, sql: str, argslist, page_size: int = 100) -> None:   # noqa: ARG001 — ส่งทีละ 200 คำสั่งอยู่แล้ว
    """แบบ psycopg2.extras.execute_batch: คำสั่งเดิมซ้ำหลายชุดพารามิเตอร์"""
    cur.executemany(sql, argslist)
