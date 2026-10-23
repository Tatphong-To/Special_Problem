#!/usr/bin/env bash
# โหลดข้อมูลตั้งต้น (database/seed/reference.sql.gz = schema ถึง Flyway ล่าสุด + เมนู/วัตถุดิบ/สินค้า/โภชนาการ) เข้า postgres ใน compose
# รันใน ~/app บน VPS (ใช้ docker-compose.yml + .env ในโฟลเดอร์เดียวกับสคริปต์) ครั้งเดียวตอนตั้งเครื่อง
#
# ใช้:  ./restore-seed.sh [seed.sql.gz] [--reset]      (ค่าเริ่มต้น seed/reference.sql.gz)
#   DB ว่าง (ยังไม่เคยเปิด backend)   → โหลดเลย
#   DB มีแค่ schema ว่าง (backend/deploy เคยรันแล้ว แต่ยังไม่มีเมนูและผู้ใช้) → ต้องใส่ --reset (ล้าง schema public แล้วโหลดใหม่)
#   DB มีเมนูหรือผู้ใช้แล้ว → ไม่ทำอะไร (กันทับข้อมูลจริง)
set -euo pipefail
cd "$(dirname "$0")"

SEED="seed/reference.sql.gz"
RESET=0
for a in "$@"; do
  case "$a" in
    --reset) RESET=1 ;;
    -*) echo "ไม่รู้จัก option: $a" >&2; exit 2 ;;
    *) SEED="$a" ;;
  esac
done
[ -f "$SEED" ] || { echo "ไม่พบไฟล์ seed: $SEED" >&2; exit 1; }
gzip -t "$SEED"

psql_at() { docker compose exec -T postgres sh -c 'psql -X -At -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"' <<<"$1"; }

docker compose up -d postgres
echo -n "รอ postgres "
for _ in $(seq 1 60); do
  docker compose exec -T postgres sh -c 'pg_isready -q -U "$POSTGRES_USER" -d "$POSTGRES_DB"' && break
  echo -n "."; sleep 2
done
echo

if [ "$(psql_at "select to_regclass('public.flyway_schema_history') is not null")" = "t" ]; then
  users=$(psql_at "select count(*) from users")
  recipes=$(psql_at "select count(*) from recipe")
  echo "DB มี schema แล้ว: users=$users recipe=$recipes"
  if [ "$users" != "0" ] || [ "$recipes" != "0" ]; then
    echo "มีข้อมูลอยู่แล้ว — ไม่ restore (ถ้าต้องการเริ่มใหม่จริง: สำรองด้วย ./backup-db.sh แล้วลบ volume เอง)" >&2
    exit 1
  fi
  if [ "$RESET" != "1" ]; then
    echo "schema ว่างจากการเปิด backend ครั้งก่อน — รันใหม่พร้อม --reset เพื่อล้าง schema แล้วโหลด seed" >&2
    exit 1
  fi
  docker compose stop backend frontend
  psql_at "SET client_min_messages = warning; DROP SCHEMA public CASCADE; CREATE SCHEMA public;" >/dev/null
  echo "ล้าง schema public แล้ว"
else
  docker compose stop backend frontend 2>/dev/null || true
fi

echo "กำลังโหลด $SEED ..."
gzip -dc "$SEED" | docker compose exec -T postgres sh -c \
  'psql -X -q -v ON_ERROR_STOP=1 --single-transaction -U "$POSTGRES_USER" -d "$POSTGRES_DB"' >/dev/null
echo "โหลดเสร็จ: recipe=$(psql_at "select count(*) from recipe") product=$(psql_at "select count(*) from product") flyway=$(psql_at "select max(version::int) from flyway_schema_history")"

# backend โหลดเมนู/ค่าตั้งเข้าหน่วยความจำตอนเริ่ม → เปิดใหม่หลังมีข้อมูล
# image อยู่บน GHCR แบบ private: ครั้งแรกยังไม่มีในเครื่อง → ให้ Deploy workflow (login ด้วย GITHUB_TOKEN) ดึงและเปิดให้
missing=0
for img in $(docker compose config --images); do
  docker image inspect "$img" >/dev/null 2>&1 || { echo "ยังไม่มี image: $img"; missing=1; }
done
if [ "$missing" = "0" ]; then
  docker compose up -d
  echo "เปิด backend/frontend แล้ว — ดูสถานะ: docker compose ps"
else
  echo "ข้อมูลพร้อมแล้ว — รัน GitHub Actions → Deploy → Run workflow (branch main) เพื่อดึง image และเปิดระบบ"
fi
