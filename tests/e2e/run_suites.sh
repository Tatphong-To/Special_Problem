#!/usr/bin/env bash
# รันชุดเทสต์ API/Playwright ตามลำดับ (Git Bash) — ต้องเปิด backend 8082 + frontend 4300 + mock LLM 11501 + Mailpit ก่อน (ดู README.md)
#   bash tests/e2e/run_suites.sh                 # ทุกชุด
#   bash tests/e2e/run_suites.sh ui_random ui_spin2   # เฉพาะบางชุด
# log ของแต่ละชุดอยู่ที่ tests/e2e/shots/suite_<ชื่อ>.log (+ suite_<ชื่อ>.meta.json = เวลาเริ่ม/จบ, exit code)
cd "$(dirname "$0")"
ROOT="$(cd ../.. && pwd)"
PY="${E2E_PYTHON:-$ROOT/scraper/.venv/Scripts/python}"
PG="${E2E_PG_CONTAINER:-mealrec-postgres}"
export PYTHONIOENCODING=utf-8
mkdir -p shots
count() { docker exec "$PG" psql -U mealrec_user -d mealrec -tAc "SELECT 'example.com=' || count(*) FILTER (WHERE lower(email) LIKE '%@example.com') || ' noemail_test=' || count(*) FILTER (WHERE email IS NULL AND username ~ '[0-9]{4}') || ' total=' || count(*) FROM users"; }

ALL="api_test3 api_random api_spin2 ui_test3 ui_close ui_navbar_mobile ui_usermenu ui_profile ui_password_otp ui_email_change
     ui_random ui_spin2 ui_guest429 ui_pref_allergy ui_allergy ui_menu_image ui_menu_cdn_image ui_menu_shop
     ui_ai_chat ui_analysis ui_analysis_result ui_review_edit ui_history ui_dashboard ui_dashboard_data ui_trends ui_bmi ui_non_meal ui_admin ui_reviewer ui_manual_fixes test_demo_script"
SUITES="${*:-$ALL}"

echo "before: $(count)"
for s in $SUITES; do
  echo "== $s"
  start=$(date +%s)
  "$PY" "$s.py" > "shots/suite_$s.log" 2>&1
  code=$?
  # เวลาเริ่ม/จบ + exit code ของชุด — docs/testing/build_automated_test_report.py อ่านไปทำวันที่รัน
  printf '{"suite": "%s", "start": %s, "end": %s, "exit": %s}\n' "$s" "$start" "$(date +%s)" "$code" > "shots/suite_$s.meta.json"
  echo "exit=$code $(grep -E '[0-9]+/[0-9]+ passed|^FAIL' "shots/suite_$s.log" | tail -3 | tr '\n' ' ')"
  echo "   accounts now: $(count)"
done
echo "after: $(count)"
echo "ledger: $(cat shots/.test_runs.json 2>/dev/null)"
