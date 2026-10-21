# ชุดเทสต์ e2e (API + Playwright)

สคริปต์ Python ที่ยิง API ของ backend และเปิดหน้าเว็บจริงด้วย Playwright (Chromium) แต่ละไฟล์คือหนึ่งชุด
พิมพ์ผล `PASS`/`FAIL` ทีละข้อ และสรุป `N/M passed` ตอนจบ ไม่พิมพ์รหัสผ่าน, token หรือ OTP

ทุกชุดสร้างบัญชีทดสอบใหม่ (อีเมล `@example.com`) แล้วลบตอนจบผ่าน `test_cleanup.track(R)`
ลบแม้สคริปต์ล้มกลางทาง ถ้า process ถูก kill ไปแบบ hard รอบถัดไปจะลบให้จาก ledger

## ติดตั้ง

ใช้ venv ของ scraper (ห้ามติดตั้ง package แบบ global — AGENTS.md §4.4) ซึ่งมี `playwright` และ `requests` อยู่แล้ว:

```bash
source scraper/.venv/Scripts/activate          # Windows Git Bash
pip install -r scraper/requirements.txt         # ถ้ายังไม่ได้ติดตั้ง
python -m playwright install chromium           # ครั้งแรกครั้งเดียว
```

ต้องมี Docker (`mealrec-postgres` เปิดอยู่) เพราะสคริปต์อ่าน/เตรียมข้อมูลผ่าน `docker exec mealrec-postgres psql`

## เปิดระบบสำหรับเทสต์

ใช้พอร์ตของเทสต์ ไม่แตะ backend 8080 / frontend 4200 ของเจ้าของ (ตารางพอร์ตอยู่ใน docs/AGENTS.md §5.1)

| บริการ | พอร์ต | คำสั่ง (รันจาก root ของ repo) |
|---|---|---|
| Ollama จำลอง | 11501 | `python tests/e2e/mock_ollama.py` |
| Cloudinary จำลอง (เฉพาะ `ui_admin menus`) | 11502 | `python tests/e2e/mock_cloudinary.py` |
| Mailpit (SMTP / เว็บ+API) | 1025 / 8025 | `docker run -d --rm --name kinrai-mailpit-test -p 1025:1025 -p 8025:8025 axllent/mailpit` |
| Backend เทสต์ | 8082 | `cd backend && OLLAMA_BASE_URL=http://localhost:11501 MAIL_HOST=localhost MAIL_PORT=1025 ./mvnw -B -ntp spring-boot:run -Dspring-boot.run.arguments="--server.port=8082 --app.password-reset.ip-max-requests=100" > ../tests/e2e/shots/boot8082.log 2>&1` (api_test3 อ่าน log นี้) |
| Frontend เทสต์ | 4300 | `cd frontend && npx ng serve --port 4300 --proxy-config ../tests/e2e/proxy.e2e.json` |

- backend อ่านค่าเชื่อมต่อ DB / JWT / ฯลฯ จาก `backend/.env` ตามปกติ และต้องรันด้วย JDK 21
- `ui_admin` (ส่วน menus = อัปโหลดรูปเมนู) ต้องเพิ่ม `--app.cloudinary.url=cloudinary://mockkey:mocksecret@mockcloud?upload_prefix=http://localhost:11502`
  และ `--app.recipe-images.manifest-path=<ไฟล์ชั่วคราวที่มีแค่หัวตาราง>` ใน `spring-boot.run.arguments` (ห้ามให้เทสต์เขียน
  recipe_images/manifest.csv จริง) แล้วตั้ง env `E2E_RECIPE_MANIFEST=<ไฟล์เดียวกัน>` ให้สคริปต์ตรวจแถว
- `api_test3` ยิง forgot-password เกิน 10 ครั้งต่อ 10 นาที ให้เพิ่ม `--app.password-reset.ip-max-requests=100` ใน `spring-boot.run.arguments`
- ถ้า `ng serve` ไม่เห็นไฟล์ที่แก้ (เสิร์ฟ bundle เก่า) ให้ปิดแล้วเปิดใหม่ ตรวจได้ด้วย `curl -s localhost:4300/main.js | grep <โค้ดใหม่>`
- ปิดทุกตัวเมื่อเสร็จ ส่วน Mailpit ปิดด้วย `docker stop kinrai-mailpit-test`

## ค่าตั้ง (env — ไม่บังคับ)

| ตัวแปร | ค่าเริ่มต้น | ใช้ทำอะไร |
|---|---|---|
| `E2E_FRONTEND` / `E2E_API` | `http://localhost:4300` / `http://localhost:8082` | ที่อยู่หน้าเว็บ / backend (4300 ถูก IT Project ใช้อยู่ → `ng serve --port 4310` + `E2E_FRONTEND=http://localhost:4310`) |
| `E2E_MOCK_LLM` / `E2E_MAILPIT` | `http://localhost:11501` / `http://localhost:8025` | Ollama จำลอง / Mailpit |
| `E2E_PG_CONTAINER` | `mealrec-postgres` | container ของ Postgres |
| `E2E_TEST_PASSWORD` / `E2E_TEST_NEW_PASSWORD` | สุ่มใหม่ทุกครั้ง (กฎ 9 ตัวของ backend) | รหัสผ่านของบัญชีทดสอบ |
| `E2E_PYTHON` | `scraper/.venv/Scripts/python(.exe)` | Python ที่ใช้ใน `run_suites.sh` / `test_demo_script` |

ทุกค่าอยู่ใน `e2e_config.py` และในโค้ดไม่มี secret

## รัน

```bash
cd tests/e2e
python ui_random.py                      # ชุดเดียว
bash run_suites.sh                       # ทุกชุดตามลำดับ (log: shots/suite_<ชื่อ>.log)
bash run_suites.sh ui_random ui_spin2    # เฉพาะบางชุด
```

ภาพหน้าจอ, log, `state.json` และ ledger ของ test_cleanup อยู่ใน `tests/e2e/shots/` ซึ่งอยู่ใน `.gitignore` ไม่ commit

| ชุด | ทดสอบอะไร | ต้องใช้ |
|---|---|---|
| `api_test3` | สมัคร/อีเมล, login, ลืมรหัสผ่าน (OTP) — `python api_test3.py iplimit` = ทดสอบเพดาน IP | Mailpit, backend `ip-max-requests=100` |
| `api_random` | ความชอบ, likes, โควตาสุ่ม — `python api_random.py restart` หลังรีสตาร์ต backend = โควตาไม่รีเซ็ต | |
| `api_spin2` | สุ่มจริง, latest, like + spinId, รายละเอียดเมนู | |
| `ui_navbar_mobile` | navbar ตามขนาดจอ (เมนู ☰ ≤ 767px, แท็บบรรทัดเดียว 768–1440) + หน้าไม่พบ (route `**`) | |
| `ui_test3`, `ui_close` | หน้า Login / Register / ลืมรหัสผ่าน, ปุ่ม X | Mailpit (`ui_test3`) |
| `ui_usermenu`, `ui_profile` | เมนูผู้ใช้, หน้าโปรไฟล์ (รวมรูป, อาหารที่แพ้) | Mailpit (`ui_profile`) |
| `ui_password_otp`, `ui_email_change` | เปลี่ยนรหัสผ่าน / อีเมลด้วย OTP | Mailpit |
| `ui_random`, `ui_spin2`, `ui_guest429` | pop-up ความชอบ 2 ขั้น, โหมดสุ่ม, โควตา guest | |
| `ui_pref_allergy` | ขั้น "อาหารที่แพ้" ใน pop-up (guest หน่วยความจำ / login โปรไฟล์) | |
| `ui_allergy` | อาหารที่แพ้ในโปรไฟล์ — `python ui_allergy.py --c` = รวมการกรองทุกจุด (`ui_allergy_c.py`) | Ollama จำลอง (`--c`) |
| `ui_menu_image` | ภาพสำรองเมื่อ `loadExternalMenuImages=false` — `--home-text` = ตรวจการ์ดหน้าแรกด้วย | |
| `ui_menu_cdn_image` | รูปเมนูของเราจาก Cloudinary + เครดิตรูป/สูตร ในหน้ารายละเอียด, ไม่มีรูป → ภาพสำรอง (ใส่ค่า DB ชั่วคราว + Cloudinary ปลอม; `--real <id,...>` = ตรวจรูปที่อัปโหลดจริง) | |
| `ui_menu_shop` | ส่วนประกอบหน้ารายละเอียดเมนู (การจัดวางการ์ด/ป้าย, คอลัมน์ตามขนาดจอ) + กล่องเปรียบเทียบสินค้า | |
| `ui_ai_chat` | แชตแนะนำเมนู AI | Ollama จำลอง |
| `ui_analysis`, `ui_review_edit` | วิเคราะห์พฤติกรรมการกิน, แก้รายการมื้อก่อนวิเคราะห์ | Ollama จำลอง |
| `ui_analysis_result` | หน้าผลวิเคราะห์: การ์ด 5 หมู่ เขียว/แดง + contrast, ไอคอนคะแนนเป็นรูป (โหลดไม่ได้ → emoji), กรอบคำแนะนำกว้างเท่าการ์ดคะแนน | |
| `ui_history`, `ui_dashboard`, `ui_dashboard_data`, `ui_trends` | ประวัติ, Dashboard, แนวโน้ม | |
| `ui_non_meal` | ซ่อนเมนูที่ไม่ใช่มื้ออาหาร (app.non-meal): สุ่ม/แบนเนอร์/การ์ดหน้าแรก/แชต AI ไม่มีเมนูที่ซ่อน, แชตตอบปฏิเสธเมื่อขอของหวาน/เครื่องดื่ม/ค็อกเทล, pop-up ไม่มี "รสหวาน" (ค่าที่บันทึกไว้ยังอยู่), ค้นหาเพิ่มมื้อ + หน้ารายละเอียดยังเห็น | Ollama จำลอง |
| `ui_bmi` | BMI ในหน้าโปรไฟล์ (ดู / ขณะพิมพ์ — ตรงกับ backend ที่ขอบเกณฑ์) + การ์ด BMI ใน Dashboard | |
| `ui_admin` | ระบบแอดมิน (/admin): route guard (guest → login, ผู้ใช้ทั่วไป → หน้าหลัก), ลิงก์ "จัดการระบบ" เฉพาะแอดมิน, layout (แถบด้านข้าง/ช่วงวันที่/กระดิ่ง, ลิ้นชัก ☰ ที่ 390), สิทธิ์ API 401/403, ภาพทุกหน้าแอดมินที่ 1440/390 (`shots/admin/`), หน้าหลัก (สร้างบัญชี @example.org ชั่วคราวให้มีตัวเลข), ข้อมูลอาหาร (ซ่อน/เปิด, ชื่อสั้น, อัปโหลดรูป + เครดิต, ย้อนกลับ, audit log) ภาพรวมการวิเคราะห์, ผู้ใช้ (ระงับ → login/refresh/token เดิมไม่ได้, role), ตั้งค่า (โควตามีผลทันที, ค่าผิดช่วง), ประวัติการแก้ไข — `python ui_admin.py guard layout overview analysis menus users settings audit shots api` = บางส่วน | Cloudinary จำลอง (menus) |
| `test_demo_script` | สคริปต์ข้อมูลสาธิต `scraper.processing.load.demo_analyses` (สร้าง/ลบ) | `backend/.env` (DB ผ่าน `scraper.db`) |

`ui_responsive_audit` ไม่อยู่ใน `run_suites.sh` — เป็นเครื่องมือตรวจ ไม่ใช่ pass/fail: ถ่ายทุกหน้า/pop-up ที่ 360/390/768/1024/1440 (guest + login) วัด scroll แนวนอน ข้อความล้น ปุ่ม < 44px และตัวอักษร < 14px (เฉพาะมือถือ) รูปยืด pop-up ล้นจอ → `shots/responsive/<tag>/findings.json` + ภาพ. `python ui_responsive_audit.py before` / `after` (`--widths 360,390` = บางขนาด) ใช้ Ollama จำลอง

## Helper

- `e2e_config.py` — URL, พอร์ต, path, รหัสผ่านทดสอบ และ DSN
- `stub_images.py` — import ก่อนเปิด browser ทุกชุด: ดักทุกคำขอไป `*.aroifin.com` (รูปตอบด้วย PNG ทดสอบ, อื่น ๆ ตอบ 404)
  และให้ `requests` ไป aroifin.com raise ทันที (ห้ามยิง aroifin.com — AGENTS.md §4.9)
- `test_cleanup.py` — `track(R)` ลบบัญชี/ข้อมูลของรอบนั้นตอนจบ
- `quota_reset.py` — ล้างโควตาสุ่มเมนูของ guest/IP ของวันนี้ก่อนชุดที่สุ่มแบบ guest
- `login_helper.py` — `fill_login` รอช่องพร้อมแล้วตรวจค่าก่อนกด (กันกดตอนช่องยังว่าง — สาเหตุที่ `ui_spin2`/`ui_guest429` เคยล้มเป็นบางครั้ง)
- `mock_cloudinary.py` — Cloudinary จำลอง (upload / rename / destroy, `GET /__state`, `GET /__reset?seed=<public_id>`)
- `mock_ollama.py` — Ollama จำลอง: `GET /__mode?delay=3&fail=0` ปรับความหน่วง/ให้ล้ม, `GET /__last` ดู body ล่าสุด

## หมายเหตุ

- แอปใช้ `eventCoalescing` ทำให้ DOM อัปเดตในเฟรมถัดไป หลังคลิกควรรอสั้น ๆ หรือรอ selector ก่อนอ่านค่า
- ชุดที่ใช้ `quota_reset` ล้างโควตา guest/IP ของ "วันนี้" ทั้งหมดใน DB ในเครื่อง
- เทสต์ backend (JUnit) อยู่ที่ `backend/src/test` รันด้วย `./mvnw test` ส่วนเทสต์ของ scraper อยู่ที่ `scraper/tests`
