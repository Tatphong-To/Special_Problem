#!/usr/bin/env bash
# สร้าง ~/app/.env บน VPS ครั้งแรก — สุ่ม DB_PASSWORD / JWT_SECRET / ANON_ID_SECRET / IP_HASH_SECRET (ตัวอักษร+ตัวเลขเท่านั้น)
# ส่วน MAIL_* / CLOUDINARY_URL เป็นค่าว่างหรือ placeholder ให้แก้เองทีหลัง
#
# ใช้:  ./make-env.sh <image-prefix> [--llm none|ollama]
#   ./make-env.sh ghcr.io/tatphong-to/special_problem                 LLM ปิด (คำแนะนำ/แชต AI ใช้ template) — ค่าเริ่มต้น
#   ./make-env.sh ghcr.io/tatphong-to/special_problem --llm ollama    Ollama บนโน้ตบุ๊กผ่าน Tailscale (ปิดอยู่ → template อัตโนมัติ)
#   (ENV_FILE=/path/.env ./make-env.sh ... เพื่อเขียนที่อื่น — ค่าเริ่มต้น = .env ข้างสคริปต์)
# ไม่เขียนทับ .env ที่มีอยู่แล้ว (secret เดิมหาย = ผู้ใช้หลุด login / รหัส DB ไม่ตรงกับ volume) — สลับ LLM ภายหลังให้แก้ .env เอง (deploy/README.md)
set -euo pipefail

OLLAMA_URL_DEFAULT="http://100.75.70.33:11434"   # โน้ตบุ๊กเจ้าของใน Tailscale
OLLAMA_MODEL_DEFAULT="qwen3.5:9b"

usage() { echo "usage: $0 <image-prefix> [--llm none|ollama]   เช่น  $0 ghcr.io/tatphong-to/special_problem --llm ollama" >&2; exit 2; }

IMAGE_PREFIX=""
LLM_MODE="none"
while [ $# -gt 0 ]; do
  case "$1" in
    --llm) [ $# -ge 2 ] || usage; LLM_MODE="$2"; shift 2 ;;
    --llm=*) LLM_MODE="${1#--llm=}"; shift ;;
    -*) usage ;;
    *) [ -z "$IMAGE_PREFIX" ] || usage; IMAGE_PREFIX="$1"; shift ;;
  esac
done
[ -n "$IMAGE_PREFIX" ] || usage
case "$IMAGE_PREFIX" in
  *[A-Z]*) echo "image prefix ต้องเป็นตัวพิมพ์เล็ก (GHCR): $IMAGE_PREFIX" >&2; exit 2 ;;
  */*) ;;
  *) usage ;;
esac
case "$LLM_MODE" in
  none|ollama) ;;
  *) echo "--llm ต้องเป็น none หรือ ollama: $LLM_MODE" >&2; exit 2 ;;
esac

ENV_FILE="${ENV_FILE:-$(cd "$(dirname "$0")" && pwd)/.env}"
if [ -e "$ENV_FILE" ]; then
  echo "มี $ENV_FILE อยู่แล้ว — ไม่เขียนทับ (แก้ด้วยมือ หรือย้ายไฟล์เดิมออกก่อนถ้าตั้งใจสร้างใหม่จริง)" >&2
  exit 1
fi

# สุ่มตัวอักษร+ตัวเลข n ตัว (head ปิด pipe ก่อน tr → ไม่ใช้ pipefail ตรงนี้)
rand() {
  local s
  s=$(set +o pipefail; LC_ALL=C tr -dc 'A-Za-z0-9' </dev/urandom | head -c "$1")
  [ "${#s}" -eq "$1" ] || { echo "สุ่มค่าไม่สำเร็จ" >&2; exit 1; }
  printf '%s' "$s"
}

if [ "$LLM_MODE" = "ollama" ]; then
  LLM_BLOCK="LLM_PROVIDER=ollama
OLLAMA_BASE_URL=$OLLAMA_URL_DEFAULT
LLM_MODEL=$OLLAMA_MODEL_DEFAULT
LLM_TIMEOUT=45s
LLM_KEEP_ALIVE=30m
LLM_WARMUP=true"
else
  LLM_BLOCK="LLM_PROVIDER=none
# สลับเป็น Ollama: LLM_PROVIDER=ollama + OLLAMA_BASE_URL=$OLLAMA_URL_DEFAULT + LLM_MODEL=$OLLAMA_MODEL_DEFAULT แล้ว docker compose up -d backend"
fi

umask 077
cat >"$ENV_FILE" <<EOF
# สร้างโดย make-env.sh เมื่อ $(date -u +%Y-%m-%dT%H:%M:%SZ) — ห้าม commit / ห้ามแชร์
# รายละเอียดแต่ละค่า: deploy/.env.example ใน repo

IMAGE_PREFIX=$IMAGE_PREFIX

DB_NAME=mealrec
DB_USERNAME=mealrec_user
DB_PASSWORD=$(rand 32)

JWT_SECRET=$(rand 64)
ANON_ID_SECRET=$(rand 48)
IP_HASH_SECRET=$(rand 48)

# อีเมล (Gmail App Password) — ใส่ค่าจริงก่อนเปิดให้ผู้ใช้ลืมรหัสผ่าน/เปลี่ยนอีเมล
MAIL_HOST=smtp.gmail.com
MAIL_PORT=587
MAIL_USERNAME=CHANGE_ME@gmail.com
MAIL_PASSWORD=CHANGE_ME
MAIL_SMTP_AUTH=true
MAIL_STARTTLS=true
MAIL_FROM=KinRai <CHANGE_ME@gmail.com>

# Cloudinary: cloudinary://<api_key>:<api_secret>@<cloud_name> — ว่างไว้ = อัปโหลดรูปตอบ 503 (แอปยังเปิดได้)
CLOUDINARY_URL=

# LLM ($LLM_MODE)
$LLM_BLOCK

SPRINGDOC_API_DOCS_ENABLED=false
SPRINGDOC_SWAGGER_UI_ENABLED=false
LOGGING_LEVEL_ROOT=WARN
LOGGING_LEVEL_APP=INFO
EOF
chmod 600 "$ENV_FILE"
echo "สร้าง $ENV_FILE แล้ว (chmod 600, LLM=$LLM_MODE) — แก้ MAIL_* และ CLOUDINARY_URL ก่อนใช้งานจริง"
