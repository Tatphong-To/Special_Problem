#!/usr/bin/env bash
# ~/app/deploy.sh — เปลี่ยนเวอร์ชันที่รันบน VPS (Deploy workflow เรียก และใช้ย้อนเวอร์ชันด้วยมือ)
#
#   ./deploy.sh up <sha-xxxxxxx>        ใช้ image tag นี้ (ดึงถ้ายังไม่มีในเครื่อง) → up -d แล้วรอทุก service healthy
#   ./deploy.sh mark-good <sha-xxxxxxx> บันทึกลง .last_good_tag (หลัง smoke test ผ่าน) + ลบ image sha เก่า (เก็บ 3 ล่าสุด)
#   ./deploy.sh rollback                กลับไป tag ใน .last_good_tag — ไม่มีไฟล์ (deploy ครั้งแรก) = แสดง log แล้ว exit 1
#   ./deploy.sh status                  tag ที่รันอยู่ / tag ดีล่าสุด / สถานะ container
#
# compose ใช้ image tag ":deployed" (ชี้ไปที่ sha ที่ deploy อยู่) → docker compose up -d ด้วยมือ (เช่นหลังแก้ .env)
# ได้เวอร์ชันเดิมเสมอ. ห้ามใช้ docker compose pull (ไม่มี tag deployed บน GHCR)
# image บน GHCR เป็น private: ต้อง docker login ghcr.io ก่อนถ้า tag ยังไม่อยู่ในเครื่อง (workflow login ให้แล้ว)
set -euo pipefail
cd "$(dirname "$0")"

SERVICES="backend frontend"
KEEP=3
prefix=$(grep -E '^IMAGE_PREFIX=' .env | head -1 | cut -d= -f2- | tr -d '"'"'"' \r')
[ -n "$prefix" ] || { echo "ไม่พบ IMAGE_PREFIX ใน .env" >&2; exit 1; }

valid_tag() { [[ "$1" =~ ^sha-[0-9a-f]{7,40}$ ]] || { echo "tag ต้องเป็น sha-<hex>: $1" >&2; exit 2; }; }

activate() {
  local tag=$1 s img
  for s in $SERVICES; do
    img="$prefix-$s"
    docker image inspect "$img:$tag" >/dev/null 2>&1 || docker pull -q "$img:$tag"
    docker tag "$img:$tag" "$img:deployed"
  done
  echo "$tag" > .current_tag
  # --wait: รอทุก service healthy (healthcheck ใน compose) — ไม่ healthy ภายในเวลา = exit ≠ 0
  docker compose up -d --remove-orphans --wait --wait-timeout 240
}

prune() {
  local good s
  good=$(cat .last_good_tag 2>/dev/null || true)
  for s in $SERVICES; do
    docker images "$prefix-$s" --format '{{.CreatedAt}}|{{.Tag}}' | grep '|sha-' | sort -r | tail -n +$((KEEP + 1)) | cut -d'|' -f2 |
      while read -r t; do
        [ "$t" = "$good" ] && continue
        docker rmi "$prefix-$s:$t" >/dev/null 2>&1 || true
      done
  done
  docker image prune -f >/dev/null
}

show_logs() {
  docker compose ps || true
  docker compose logs --tail=150 backend frontend || true
}

case "${1:-}" in
  up)
    valid_tag "${2:-}"
    echo "deploy $2 (ก่อนหน้า: $(cat .current_tag 2>/dev/null || echo -), ดีล่าสุด: $(cat .last_good_tag 2>/dev/null || echo -))"
    activate "$2"
    ;;
  mark-good)
    valid_tag "${2:-}"
    echo "$2" > .last_good_tag
    prune
    echo "บันทึก .last_good_tag = $2"
    ;;
  rollback)
    if [ ! -s .last_good_tag ]; then
      echo "ไม่มี .last_good_tag (deploy ครั้งแรก) — ย้อนไม่ได้ ดู log ด้านล่าง" >&2
      show_logs
      exit 1
    fi
    tag=$(cat .last_good_tag)
    echo "rollback → $tag"
    if ! activate "$tag"; then
      echo "rollback ไป $tag ก็ยังไม่ healthy" >&2
      show_logs
      exit 1
    fi
    echo "rollback สำเร็จ: กลับมาใช้ $tag"
    ;;
  status)
    echo "current:   $(cat .current_tag 2>/dev/null || echo -)"
    echo "last good: $(cat .last_good_tag 2>/dev/null || echo -)"
    docker compose ps
    ;;
  *)
    sed -n '2,12p' "$0"
    exit 2
    ;;
esac
