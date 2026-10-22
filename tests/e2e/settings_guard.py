"""ชุดเทสต์ที่คาดค่าตั้งเริ่มต้น (application.yml) — DB จริงอาจมีค่าที่แอดมินตั้งไว้ในตาราง app_setting (เช่น ระหว่างทดสอบ manual).

use_defaults(R): ถ้ามีแถว app_setting → สร้างแอดมินชั่วคราว SetGuard{R} (ลบตอนจบโดย test_cleanup.track(R)), คืนค่าเริ่มต้นผ่าน API
(backend 8082 โหลดค่าใหม่ทันที) แล้วตอนจบสคริปต์คืนแถวเดิมครบ (ค่า + ผู้แก้ + เวลา). ไม่มีแถว → ไม่ทำอะไร.
ต้องเรียกหลัง test_cleanup.track(R) (atexit ทำงานย้อนลำดับ → คืนค่าก่อนลบแอดมินชั่วคราว). ไม่พิมพ์รหัสผ่าน/token
"""
import e2e_config
import atexit, json, subprocess
import requests

API = e2e_config.API


def _sql(q):
    out = subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec",
                          "-tA", "-v", "ON_ERROR_STOP=1"], input=q, capture_output=True, text=True, encoding="utf-8")
    if out.returncode:
        raise RuntimeError(out.stderr)
    return out.stdout.strip()


def _lit(v):
    return "NULL" if v is None else "'" + str(v).replace("'", "''") + "'"


def snapshot():
    return json.loads(_sql("SELECT coalesce(json_agg(json_build_object('key', key, 'value', value, 'by', updated_by, 'at', updated_at)), '[]') "
                           "FROM app_setting"))


def use_defaults(R):
    rows = snapshot()
    if not rows:
        return
    name = f"SetGuard{R}"
    r = requests.post(f"{API}/api/auth/register", json={"username": name, "email": f"{name.lower()}@example.com",
                                                        "password": e2e_config.PW, "confirmPassword": e2e_config.PW})
    assert r.status_code == 201, r.text
    _sql(f"UPDATE users SET role = 'ADMIN' WHERE username = '{name}'")
    tok = requests.post(f"{API}/api/auth/login", json={"username": name, "password": e2e_config.PW}).json()["accessToken"]
    auth = {"Authorization": f"Bearer {tok}"}
    r = requests.post(f"{API}/api/admin/settings/reset", headers=auth, json={"keys": [], "reason": "e2e: เริ่มจากค่าเริ่มต้น"})
    assert r.status_code == 200, r.text
    # แถวที่ backend ไม่รู้จัก (ใส่ตรงใน DB เช่นค่าเท่าค่าเริ่มต้นตอนคืนค่ารอบก่อน) reset ผ่าน API ไม่ลบ — ลบเอง (ค่าที่ใช้จริง = ค่าเริ่มต้นอยู่แล้ว)
    _sql("DELETE FROM app_setting")

    def restore():
        current = {s["definition"]["key"]: s for s in requests.get(f"{API}/api/admin/settings", headers=auth).json()["settings"]}
        # ค่าที่ต่างจากค่าเริ่มต้นคืนผ่าน API (backend โหลดใหม่); ค่าที่เท่าค่าเริ่มต้นใส่แถวตรง ๆ (ค่าที่ใช้จริงเท่าเดิมอยู่แล้ว)
        differs = {x["key"]: x["value"] for x in rows if current.get(x["key"], {}).get("defaultValue") != x["value"]}
        if differs:
            requests.put(f"{API}/api/admin/settings", headers=auth, json={"values": differs, "reason": "e2e: คืนค่าเดิม"})
        for x in rows:
            v = _lit(json.dumps(x["value"], ensure_ascii=False))
            _sql(f"""INSERT INTO app_setting (key, value, updated_by, updated_at) VALUES ({_lit(x['key'])}, {v}::jsonb, {_lit(x['by'])}, {_lit(x['at'])})
                     ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_by = EXCLUDED.updated_by, updated_at = EXCLUDED.updated_at""")
        left = {x["key"] for x in snapshot()} - {x["key"] for x in rows}
        if left:
            _sql("DELETE FROM app_setting WHERE key IN (" + ",".join(_lit(k) for k in left) + ")")

    atexit.register(restore)
