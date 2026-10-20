"""ล้างข้อมูลที่ชุดเทสต์ API/Playwright สร้าง — เรียก track(R) ครั้งเดียวหลังสุ่ม R (เลขที่อยู่ในชื่อผู้ใช้ทุกคนของรอบนั้น).

ลบเมื่อสคริปต์จบทุกกรณีที่ Python ยังทำงานต่อได้ (จบปกติ / exception / assert / sys.exit / Ctrl+C / SIGTERM):
  - users ที่ชื่อมี R, สร้างหลังเริ่มรอบนี้, อีเมล @example.com/.org หรือไม่มีอีเมล  (ข้อมูลผูก user ลบตาม CASCADE)
  - ตัวนับโควตา USER ของผู้ใช้เหล่านั้น (random_spin_usage, ai_chat_usage ไม่มี FK)
  - audit log ของแอดมิน (admin_audit_log) ที่บัญชีเหล่านั้นแก้หรือถูกแก้
  - OTP ของอีเมลรอบนี้ (อีเมลมี R) ที่สร้างหลังเริ่มรอบ
  - ประวัติ guest (สุ่มเมนู/แชต AI) ของ anon id ที่เกิดครั้งแรกในรอบนี้
ถ้า process ถูก kill แบบ hard (cleanup ไม่ได้ทำงาน) → รอบถัดไปที่เรียก track() จะลบให้จาก ledger.
ไม่แตะบัญชีอื่น (อีเมลจริง) และไม่แตะข้อมูลเมนู
"""
import e2e_config
import atexit, json, os, signal, subprocess, sys

LEDGER = os.path.join(e2e_config.OUT, ".test_runs.json")   # อยู่ใน tests/e2e/shots (.gitignore)
_mine = []


def _sql(q):
    return subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec",
                           "-v", "ON_ERROR_STOP=1", "-tA"], input=q, capture_output=True, text=True, encoding="utf-8")


def _read():
    try:
        with open(LEDGER, encoding="utf-8") as f:
            return json.load(f)
    except (OSError, ValueError):
        return []


def _write(runs):
    with open(LEDGER, "w", encoding="utf-8") as f:
        json.dump(runs, f)


def _alive(pid):
    # CSV: "image","PID",... — เทียบช่อง PID ตรงตัว (เดิมเทียบ substring → ตัวเลขอื่นในผลลัพธ์ทำให้คิดว่ายังทำงาน)
    out = subprocess.run(["tasklist", "/FI", f"PID eq {pid}", "/FO", "CSV", "/NH"], capture_output=True, text=True).stdout
    return any(len(f) > 1 and f[1] == str(pid) for f in (line.replace('"', "").split(",") for line in out.splitlines()))


def cleanup_run(r, start):
    r = "".join(ch for ch in str(r) if ch.isdigit())   # R เป็นตัวเลขเท่านั้น (กัน SQL แปลก)
    if len(r) < 4:
        return None
    q = f"""
BEGIN;
CREATE TEMP TABLE t ON COMMIT DROP AS SELECT id FROM users
  WHERE username LIKE '%{r}%' AND created_at >= '{start}'::timestamptz - interval '5 seconds'
    AND (email IS NULL OR email ~* '@example\\.(com|org)$');
DELETE FROM random_spin_usage WHERE subject_type = 'USER' AND subject_key IN (SELECT id::text FROM t);
DELETE FROM ai_chat_usage WHERE subject_type = 'USER' AND subject_key IN (SELECT id::text FROM t);
-- audit log ของแอดมิน (V19, admin_id เป็น SET NULL ไม่ลบตาม CASCADE): ที่บัญชีทดสอบแก้ และที่บัญชีทดสอบถูกแก้
DELETE FROM admin_audit_log WHERE admin_id IN (SELECT id FROM t)
  OR (target_type = 'USER' AND target_id IN (SELECT id::text FROM t));
DELETE FROM users WHERE id IN (SELECT id FROM t);
-- สคริปต์ที่ลบผู้ใช้เองก่อน cleanup → ตัวนับ USER ที่ใช้ในรอบนี้ไม่มีเจ้าของแล้ว
DELETE FROM random_spin_usage u WHERE subject_type = 'USER' AND updated_at >= '{start}'::timestamptz
  AND NOT EXISTS (SELECT 1 FROM users x WHERE x.id::text = u.subject_key);
DELETE FROM ai_chat_usage u WHERE subject_type = 'USER' AND updated_at >= '{start}'::timestamptz
  AND NOT EXISTS (SELECT 1 FROM users x WHERE x.id::text = u.subject_key);
DELETE FROM password_reset_otp WHERE email LIKE '%{r}%' AND email ~* '@example\\.(com|org)$'
  AND created_at >= '{start}'::timestamptz - interval '5 seconds';
DELETE FROM random_spin_history WHERE user_id IS NULL AND anon_key IN (
  SELECT anon_key FROM random_spin_history WHERE user_id IS NULL GROUP BY anon_key HAVING min(created_at) >= '{start}'::timestamptz);
DELETE FROM ai_recommend_history WHERE user_id IS NULL AND anon_key IN (
  SELECT anon_key FROM ai_recommend_history WHERE user_id IS NULL GROUP BY anon_key HAVING min(created_at) >= '{start}'::timestamptz);
SELECT 'cleanup R={r}: done';
COMMIT;"""
    res = _sql(q)
    if res.returncode != 0:
        print(f"[test_cleanup] cleanup R={r} failed: {res.stderr.strip()[:300]}", file=sys.stderr)
    return res.returncode == 0


def _finish():
    runs = _read()
    for run in _mine:
        if cleanup_run(run["r"], run["start"]):
            runs = [x for x in runs if not (x["pid"] == run["pid"] and x["r"] == run["r"])]
    _write(runs)
    _mine.clear()


def _on_signal(signum, frame):
    sys.exit(128 + signum)   # ให้ atexit ทำงาน


def track(r):
    """เรียกครั้งเดียวต่อรอบ หลังสุ่ม R"""
    # รอบก่อนที่ถูก kill: process ไม่อยู่แล้ว → ลบแทน
    runs = _read()
    keep = []
    for run in runs:
        if run["pid"] != os.getpid() and not _alive(run["pid"]):
            if not cleanup_run(run["r"], run["start"]):
                keep.append(run)
        else:
            keep.append(run)
    start = _sql("SELECT now();").stdout.strip()
    run = {"pid": os.getpid(), "r": str(r), "start": start}
    keep.append(run)
    _write(keep)
    if not _mine:
        atexit.register(_finish)
        for name in ("SIGINT", "SIGTERM", "SIGBREAK"):
            if hasattr(signal, name):
                try:
                    signal.signal(getattr(signal, name), _on_signal)
                except (ValueError, OSError):
                    pass
    _mine.append(run)
