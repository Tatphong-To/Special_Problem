#!/usr/bin/env bash
# สำรอง DB บน VPS: pg_dump แบบ custom (บีบอัดแล้ว) → ~/backups/mealrec_YYYYmmdd_HHMMSS.dump เก็บ 7 วันล่าสุด
# ใช้ docker-compose.yml + .env ในโฟลเดอร์เดียวกับสคริปต์ (~/app)
#
#   ./backup-db.sh                         (BACKUP_DIR=~/backups KEEP_DAYS=7)
#   cron ทุกวัน 03:15:  15 3 * * * /home/deploy/app/backup-db.sh >> /home/deploy/backups/backup.log 2>&1
#   กู้คืน:  docker compose exec -T postgres sh -c 'pg_restore --clean --if-exists --no-owner -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < ไฟล์.dump
set -euo pipefail
cd "$(dirname "$0")"

BACKUP_DIR="${BACKUP_DIR:-$HOME/backups}"
KEEP_DAYS="${KEEP_DAYS:-7}"
mkdir -p "$BACKUP_DIR"
chmod 700 "$BACKUP_DIR"
umask 077

out="$BACKUP_DIR/mealrec_$(date +%Y%m%d_%H%M%S).dump"
docker compose exec -T postgres sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Fc -Z 6' >"$out.part"
# dump เสีย/ว่าง → ไม่นับเป็นไฟล์สำรอง และไม่ลบไฟล์เก่า
docker compose exec -T postgres pg_restore --list >/dev/null <"$out.part"
mv "$out.part" "$out"
find "$BACKUP_DIR" -maxdepth 1 -name 'mealrec_*.dump' -mtime +"$((KEEP_DAYS - 1))" -delete
echo "$(date '+%F %T') สำรองแล้ว: $out ($(du -h "$out" | cut -f1))"
