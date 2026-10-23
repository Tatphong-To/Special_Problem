#!/usr/bin/env bash
# สร้าง database/seed/reference.sql.gz จาก DB ในเครื่อง (mealrec-postgres) — รันในเครื่องเจ้าของเท่านั้น
#
# ได้: schema ทั้งหมด (ตาม Flyway ล่าสุด + flyway_schema_history) + ข้อมูลอ้างอิงเท่านั้น
#      (เมนู/วิธีทำ/วัตถุดิบ/สินค้า/โภชนาการ/หมู่อาหาร + ชั้นทับของแอดมิน recipe_override + ค่าตั้ง app_setting)
# ไม่มี: ผู้ใช้ / token / OTP / ประวัติ / ถูกใจ / ผลวิเคราะห์ / audit log — ตารางที่ไม่อยู่ใน REFERENCE_TABLES ไม่ export ข้อมูลเสมอ
#        (ตารางใหม่ในอนาคตจึงไม่หลุดออกไปเอง); updated_by ของ recipe_override / app_setting เป็น NULL (ไม่มีผู้ใช้ใน seed)
#
# ใช้:  bash deploy/export-seed.sh            (PG_CONTAINER=mealrec-postgres DB_NAME=mealrec DB_USER=mealrec_user)
# ใช้ทั้ง VPS (deploy/restore-seed.sh), CI (backend tests) และ docker-compose.dev.yml
set -euo pipefail
export MSYS_NO_PATHCONV=1   # Git Bash บน Windows: ไม่แปลง /tmp/... ใน argument ของ docker

PG_CONTAINER="${PG_CONTAINER:-mealrec-postgres}"
DB_NAME="${DB_NAME:-mealrec}"
DB_USER="${DB_USER:-mealrec_user}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/database/seed/reference.sql.gz"

REFERENCE_TABLES="flyway_schema_history recipe recipe_step recipe_ingredient ingredient_master ingredient_food_mapping
product food_item food_nutrition_serving ingredient_food_group"
# ตารางที่มี updated_by → users: export แยกโดยตั้ง updated_by เป็น NULL
NULL_USER_TABLES="recipe_override app_setting"

psql_c() { docker exec "$PG_CONTAINER" psql -X -At -v ON_ERROR_STOP=1 -U "$DB_USER" -d "$DB_NAME" -c "$1"; }

# shellcheck disable=SC2086  # ตั้งใจแยกคำ: รายชื่อตาราง → 'a','b',...
keep=$(printf "'%s'," $REFERENCE_TABLES); keep=${keep%,}
exclude_args=""
for t in $(psql_c "select tablename from pg_tables where schemaname='public' and tablename not in ($keep) order by 1"); do
  exclude_args="$exclude_args --exclude-table-data=public.$t"
done

echo "== app_setting (ตรวจว่าไม่มี secret / ค่าเฉพาะเครื่องก่อน export)"
psql_c "select key || ' = ' || value::text from app_setting order by key"

docker exec "$PG_CONTAINER" sh -c "pg_dump -U '$DB_USER' -d '$DB_NAME' --no-owner --no-privileges $exclude_args > /tmp/seed.sql"

for t in $NULL_USER_TABLES; do
  cols=$(psql_c "select string_agg(column_name, ', ' order by ordinal_position) from information_schema.columns where table_schema='public' and table_name='$t'")
  sel=$(psql_c "select string_agg(case when column_name='updated_by' then 'NULL::uuid' else column_name end, ', ' order by ordinal_position) from information_schema.columns where table_schema='public' and table_name='$t'")
  docker exec "$PG_CONTAINER" sh -c "
    { printf '\n-- %s (updated_by = NULL: seed ไม่มีผู้ใช้)\nCOPY public.%s (%s) FROM stdin;\n' '$t' '$t' '$cols'
      psql -X -U '$DB_USER' -d '$DB_NAME' -v ON_ERROR_STOP=1 -c \"COPY (SELECT $sel FROM public.$t) TO STDOUT\"
      printf '\\\\.\n'; } >> /tmp/seed.sql"
done

docker exec "$PG_CONTAINER" sh -c "gzip -n -9 -c /tmp/seed.sql > /tmp/seed.sql.gz && rm /tmp/seed.sql"
mkdir -p "$(dirname "$OUT")"
docker exec "$PG_CONTAINER" cat /tmp/seed.sql.gz > "$OUT"
docker exec "$PG_CONTAINER" rm -f /tmp/seed.sql.gz

echo "== จำนวนแถวที่ export"
for t in $REFERENCE_TABLES $NULL_USER_TABLES; do echo "$t $(psql_c "select count(*) from public.$t")"; done
echo "== เขียนแล้ว: $OUT ($(du -h "$OUT" | cut -f1))"
