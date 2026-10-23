#!/usr/bin/env bash
# smoke test หลัง deploy (Deploy workflow / ซ้อมในเครื่อง) — ไม่แตะ LLM: ผ่านได้แม้ Ollama ปิด
#   bash tests/smoke/smoke.sh https://kinraidee.tech [timeout วินาที = 120]
# ลองซ้ำทุก 5 วิ จนทุกข้อผ่านหรือครบเวลา
set -uo pipefail

BASE="${1:?usage: $0 <base-url> [timeout-seconds]}"
BASE="${BASE%/}"
TIMEOUT="${2:-120}"
deadline=$(( $(date +%s) + TIMEOUT ))

# ชื่อ|path|ข้อความที่ต้องมีในคำตอบ
CHECKS=(
  "health|/actuator/health|\"UP\""
  "หน้าแรก|/|<app-root"
  "SPA route|/menu/smoke-test|<app-root"
  "GET /api/tags|/api/tags|["
  "GET /api/recipes|/api/recipes?size=1|\"id\""
)

run_once() {
  local fails=0 entry name path want body code
  for entry in "${CHECKS[@]}"; do
    IFS='|' read -r name path want <<<"$entry"
    body=$(curl -sS --max-time 10 -w '\n%{http_code}' "$BASE$path" 2>&1) || true
    code=${body##*$'\n'}
    body=${body%$'\n'*}
    if [ "$code" = "200" ] && [[ "$body" == *"$want"* ]]; then
      echo "  PASS $name"
    else
      echo "  FAIL $name (HTTP $code)"
      fails=$((fails + 1))
    fi
  done
  return "$fails"
}

attempt=1
while :; do
  echo "smoke $BASE — รอบที่ $attempt"
  if run_once; then
    echo "OK: smoke test ผ่านทุกข้อ"
    exit 0
  fi
  if [ "$(date +%s)" -ge "$deadline" ]; then
    echo "FAILED: smoke test ไม่ผ่านภายใน ${TIMEOUT} วินาที" >&2
    exit 1
  fi
  attempt=$((attempt + 1))
  sleep 5
done
