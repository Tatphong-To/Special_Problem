# สรุปเทสต์อัตโนมัติ — KinRaiDee

อัปเดต 2026-10-21 (หลังเพิ่มระบบแอดมิน + SonarQube รอบ 4; รันเทสต์ครบทุกชุดใหม่ + ไฟล์ CSV) · branch `Natcha-Update` · commit ที่สแกน `62680e4`

เทสต์อัตโนมัติมี 3 ชุด: **backend** (JUnit — unit + integration กับ PostgreSQL จริง), **e2e** (Python: เรียก API + เปิดหน้าเว็บจริงด้วย
Playwright) และ **scraper** (unittest ของสคริปต์ประมวลผลข้อมูล offline). กรณีที่ต้องดูด้วยตาหรือใช้บริการจริง (อีเมล, Cloudinary, LLM จริง)
อยู่ใน `manual-test-cases.xlsx` (สร้างด้วย `build_manual_test_cases.py` — ไม่เขียนทับไฟล์ที่กรอกผลแล้วเว้นแต่ใส่ `--force` และสำรองไฟล์เดิมไว้ที่
`docs/testing/backup/` ก่อนเสมอ)

## ภาพรวม

| ชุด | จำนวนเทสต์ | ผลล่าสุด | วันที่รัน |
|---|---|---|---|
| Backend (JUnit 5 + Spring Boot Test, 57 คลาส) | 391 | 391/391 ผ่าน | 2026-10-22 |
| e2e (`tests/e2e/`, 31 ชุดใน `run_suites.sh`) | 1,258 ข้อตรวจ | 1,258/1,258 ผ่าน | 2026-10-21 – 2026-10-22 |
| Scraper (unittest, 10 ไฟล์) | 86 | 86/86 ผ่าน | 2026-10-21 |
| Frontend build (`ng build`) | — | ผ่าน | 2026-10-21 |

## Backend — 391 เทสต์ (ผ่านทั้งหมด)

รันด้วย JDK 21 (Lombok ยังไม่รองรับ JDK 24+) ต้องเปิด `mealrec-postgres` ก่อน — เทสต์ใช้ DB จริง สร้างบัญชีทดสอบ (`@example.com` / `@example.org`)
แล้วลบเองใน `@AfterEach` (`support/TestUsers`, `AdminFixtures`); เทสต์ที่ต้องใช้ข้อมูลช่วงเวลาเฉพาะใส่ข้อมูลในอดีต (ปี 2025) แล้วลบทิ้ง

| ฟีเจอร์ | คลาส (จำนวนเทสต์) | รวม |
|---|---|---|
| สมัคร / login / ตรวจรูปแบบข้อมูล | CredentialRulesTest (47), AuthRequestValidationTest (9), IpRateLimiterTest (2) | 58 |
| บัญชีของฉัน / ลืมรหัสผ่าน / เปลี่ยนอีเมล | AccountControllerTest (12), EmailChangeControllerTest (10), PasswordOtpControllerTest (9), AccountUnitTest (4), ProfileControllerTest (1) | 36 |
| แชตแนะนำเมนู AI | AiAnswerWriterTest (24), ConditionParserTest (22), NonMealRequestTest (19), AiRecommendControllerTest (16), PoolBuilderTest (8), RotationPickerTest (6), AiChatServiceMultiMealTest (5), PreferenceNameMatchDataTest (5), MealTagDataTest (3), AiRecommendPropertiesTest (2) | 110 |
| วิเคราะห์พฤติกรรมการกิน / ตรวจสอบเมนู | AdviceServiceTest (15), AdviceCheckerTest (10), AnalysisControllerTest (9), AnalysisRulesTest (7), ReviewMealsControllerTest (6) | 47 |
| ประวัติ / Dashboard / แนวโน้ม / ถูกใจ | HistoryControllerTest (9), DashboardControllerTest (5), TrendsControllerTest (4) | 18 |
| สุ่มเมนู / ความชอบ / อาหารที่แพ้ | RandomMenuPickerTest (7), NonMealRecommendationTest (7), PreferenceProfileServiceTest (6), FoodPreferenceTest (5), GuestAllergyControllerTest (5), AllergenMatcherTest (5), SpinQuotaServiceTest (4), AnonymousIdServiceTest (2), RandomSpinRollbackTest (1) | 42 |
| รายละเอียดเมนู / รูปเมนู / ราคาสินค้า | RecipeCdnImageTest (7), RecipePresentationTest (5), ProductOffersTest (4), RecipeImageTest (3), RecipeDetailProductsTest (3), RecommendableRecipesTest (4), SuspectRecipesTest (3), RecipeIdListTest (2), LicenseUrlTest (2), RecipeShortNameDataTest (1) | 34 |
| ระบบแอดมิน | AdminMenuTest (7), AdminPrivacyTest (6), AdminOverviewTest (5), AdminSettingsTest (5), AdminUserTest (5), AdminAccessTest (4), AdminBootstrapRunnerTest (3), CloudinaryRecipeImageStorageTest (3), ImageDimensionsTest (3), AdminAnalysisTest (2), AdminAuditTest (2) | 45 |
| เริ่มระบบ | BackendApplicationTests (1) | 1 |

จุดที่เทสต์แอดมินตรวจ: ทุก endpoint ใต้ `/api/admin/**` (อ่านจากตาราง mapping — endpoint ใหม่ถูกตรวจเอง) ไม่ login ได้ 401 ผู้ใช้ทั่วไปได้ 403;
role / การระงับอ่านจาก DB ทุกคำขอ; ระงับแล้ว login / refresh / token เดิมใช้ไม่ได้; ห้ามระงับตัวเอง / ลด role แอดมินคนสุดท้าย (เทสต์นี้ทำใน
transaction ที่ rollback — บัญชีจริงไม่เปลี่ยน); กติกาความเป็นส่วนตัว (ตัวนับการใช้งานแสดงจริง, คะแนน/เพศ/อายุ/ภาพรวมการวิเคราะห์ใช้ "น้อยกว่า 5",
อีเมลปิดบางส่วน, ไม่นับ `@example.com` / ผลสาธิต); ซ่อนเมนูแล้วไม่ออกในสุ่ม/แชต/เมนูแนะนำ/ค้นหา แล้วเปิดกลับได้; rescrape จำลองแล้วค่าของแอดมินยังอยู่;
อัปโหลดรูป (Cloudinary mock) + manifest + ย้อนกลับ; โควตามีผลทันที ค่าผิดช่วง 400; audit log ครบทุกการแก้

```bash
cd backend && ./mvnw -B -ntp test                      # ทั้งหมด (~5 นาที) + รายงาน JaCoCo → target/site/jacoco/
cd backend && ./mvnw -B -ntp test -Dtest='Admin*Test'  # เฉพาะบางคลาส
```

## e2e — `tests/e2e/` (API + Playwright)

ต้องเปิดระบบเทสต์แยกจากของจริง (วิธีเต็มใน `tests/e2e/README.md`): backend เทสต์พอร์ต 8082, frontend เทสต์ 4310 (หรือ 4300) + proxy → 8082,
Ollama จำลอง 11501 (`mock_ollama.py`), Mailpit 1025/8025 (ชุดที่ใช้อีเมล), Cloudinary จำลอง 11502 (`mock_cloudinary.py`, เฉพาะ `ui_admin menus`).
ทุกชุดสร้างบัญชีทดสอบของรอบนั้นแล้วลบตอนจบผ่าน `test_cleanup.track(R)`; คำขอไป aroifin.com ถูกดักไว้ทั้งหมด (`stub_images.py`)

| ชุด | ข้อตรวจ | ผลล่าสุด | วันที่ | ครอบคลุม |
|---|---|---|---|---|
| `ui_admin` | 150 | 150/150 | 2026-10-22 | ระบบแอดมินทุกหน้า: route guard, layout + ลิ้นชัก ☰, หน้าหลัก (ตัวเลขจริง / "ใหม่" / "น้อยกว่า 5"), ข้อมูลอาหาร (ซ่อน/เปิด, ชื่อ, รูป + เครดิต, ย้อนกลับ), ผู้ใช้ (ระงับ/role), ภาพรวมการวิเคราะห์, ตั้งค่า, ประวัติการแก้ไข, สิทธิ์ API, ภาพทุกหน้าที่ 1440/390 |
| `ui_manual_fixes` | 46 | 46/46 | 2026-10-22 | ทดสอบซ้ำข้อที่ไม่ผ่าน/ข้ามใน manual test (FPW-05, MNU-04/05, ANA-03, DSH-02, ADO-02, ADF-08–11, ADS-04) — ชื่อข้อตรวจขึ้นต้นด้วยรหัสกรณีทดสอบ |
| `ui_menu_shop` | 113 | 113/113 | 2026-10-21 | หน้ารายละเอียดเมนู: การจัดวาง ป้าย คอลัมน์ตามขนาดจอ กล่องเปรียบเทียบสินค้า Big C / Lotus's |
| `ui_analysis` | 68 | 68/68 | 2026-10-21 | วิเคราะห์พฤติกรรมการกินตั้งแต่ตรวจสอบเมนูถึงหน้าผล (LLM จำลอง) |
| `ui_ai_chat` | 60 | 60/60 | 2026-10-21 | แชตแนะนำเมนู AI: ชิป เงื่อนไข ข้อห้าม หลายมื้อ ขอเมนูอื่น โควตา |
| `ui_history` | 52 | 52/52 | 2026-10-21 | ประวัติผลวิเคราะห์ + เมนูที่ถูกใจ |
| `ui_analysis_result` | 50 | 50/50 | 2026-10-21 | หน้าผลวิเคราะห์: การ์ด 5 หมู่ สี/contrast ไอคอนคะแนน กรอบคำแนะนำ |
| `api_test3` | 49 | 49/49 | 2026-10-21 | API สมัคร / อีเมล / login / ลืมรหัสผ่าน (OTP ผ่าน Mailpit) |
| `ui_navbar_mobile` | 48 | 48/48 | 2026-10-21 | navbar ตามขนาดจอ เมนู ☰ หน้าไม่พบ |
| `ui_test3` | 48 | 48/48 | 2026-10-21 | หน้า Login / Register / ลืมรหัสผ่าน |
| `ui_email_change` | 47 | 47/47 | 2026-10-21 | เปลี่ยนอีเมลด้วย OTP |
| `ui_random` | 47 | 47/47 | 2026-10-21 | pop-up ความชอบ 2 ขั้น โหมดสุ่ม โควตา |
| `api_random` | 47 | 47/47 | 2026-10-21 | API ความชอบ likes โควตาสุ่ม — ผลสุ่มต้องเป็นรูปของเราบน Cloudinary (ไม่ใช่ aroifin) |
| `ui_profile` | 45 | 45/45 | 2026-10-21 | หน้าโปรไฟล์ รูปโปรไฟล์ อาหารที่แพ้ |
| `ui_spin2` | 42 | 42/42 | 2026-10-21 | สุ่มจริง ผลล่าสุด ถูกใจจากผลสุ่ม |
| `ui_review_edit` | 36 | 36/36 | 2026-10-21 | แก้รายการมื้อก่อนวิเคราะห์ (เพิ่ม/ลบ) |
| `ui_pref_allergy` | 35 | 35/35 | 2026-10-21 | ขั้นอาหารที่แพ้ใน pop-up ความชอบ (guest / login) |
| `ui_password_otp` | 33 | 33/33 | 2026-10-21 | เปลี่ยนรหัสผ่านด้วย OTP |
| `ui_dashboard_data` | 31 | 31/31 | 2026-10-21 | ตัวเลขใน Dashboard ตรงกับข้อมูล |
| `api_spin2` | 27 | 27/27 | 2026-10-21 | API สุ่มจริง latest like + spinId รายละเอียดเมนู — รูปผลสุ่มเป็น Cloudinary |
| `ui_usermenu` | 27 | 27/27 | 2026-10-21 | dropdown เมนูผู้ใช้ (keyboard / a11y) |
| `ui_trends` | 24 | 24/24 | 2026-10-21 | แนวโน้มของคุณ 7 / 30 วัน |
| `ui_menu_cdn_image` | 23 | 23/23 | 2026-10-21 | รูปเมนูจาก Cloudinary + เครดิต + ภาพสำรอง |
| `ui_close` | 20 | 20/20 | 2026-10-21 | ปุ่มปิด (X) ของหน้า auth |
| `ui_non_meal` | 18 | 18/18 | 2026-10-22 | ซ่อนเมนูที่ไม่ใช่มื้ออาหารทุกจุดรวมค้นหาเพิ่มมื้อ (หน้ารายละเอียดยังเปิดได้) |
| `ui_allergy` | 16 | 16/16 | 2026-10-21 | อาหารที่แพ้ในโปรไฟล์ (`--c` = การกรองทุกจุด) |
| `ui_menu_image` | 15 | 15/15 | 2026-10-21 | ภาพสำรองเมื่อไม่โหลดรูปจาก aroifin.com |
| `ui_dashboard` | 13 | 13/13 | 2026-10-21 | หน้า Dashboard |
| `ui_bmi` | 13 | 13/13 | 2026-10-21 | BMI ในโปรไฟล์ (ขณะพิมพ์ + ขอบเกณฑ์) และใน Dashboard |
| `test_demo_script` | 13 | 13/13 | 2026-10-21 | สคริปต์ข้อมูลสาธิต demo_analyses (สร้าง/ลบ) |
| `ui_guest429` | 2 | 2/2 | 2026-10-21 | โควตาสุ่มของ guest หมด |

หมายเหตุ
1. `api_random` / `api_spin2` เดิมล้มข้อละ 1 ข้อ (ข้อตรวจรูปผลสุ่มยังคาดรูปจาก aroifin) — ปรับเป็นต้องเป็นรูปของเราบน Cloudinary ขนาดหน้ารายละเอียด
   (`e2e_config.is_cdn_detail_image`) แล้วผ่านครบ 2026-10-21
2. รันครบ 30 ชุดใหม่ 2026-10-21 (ทำ CSV): `ui_spin2` / `ui_menu_image` ล้มเพราะยังคาดรูปจาก aroifin (ตั้งแต่ V18 API ให้แต่รูปของเราบน Cloudinary
   หรือ null) — `ui_spin2` ตัดสินจาก URL (Cloudinary → `<img>`, null / aroifin ตอนปิดสวิตช์ → ภาพสำรอง), `ui_menu_image` แก้คำตอบ API ให้เป็น URL aroifin
   ก่อนทดสอบภาพสำรอง, `stub_images.py` ตอบคำขอ `res.cloudinary.com` ด้วยรูปทดสอบในเครื่องทุก context (ไม่พึ่งเน็ต) — แล้วรันซ้ำผ่านครบ.
   `api_test3` ข้อ "server log names the SMTP cause" อ่าน log ของ backend เทสต์ที่ `tests/e2e/shots/boot8082.log` — ต้องเปิด backend 8082
   โดยส่ง log ไปไฟล์นี้ (ตาม `tests/e2e/README.md`). `ui_guest429` มี 2 ข้อตรวจ (ตารางเดิมเขียน 5 ผิด)
3. `ui_responsive_audit` (ตรวจหน้าตาที่ 360–1440px) เป็นเครื่องมือตรวจ ไม่ใช่ pass/fail จึงไม่อยู่ในตาราง
4. 2026-10-22 (แก้ข้อที่ไม่ผ่านใน manual test): ชุดที่คาดค่าตั้งเริ่มต้น (`ui_random`, `ui_pref_allergy`, `ui_ai_chat`, `ui_non_meal`, `ui_admin`, `ui_manual_fixes`) เรียก `settings_guard.use_defaults(R)` — คืนค่าเริ่มต้นก่อนเทสต์และคืนแถว `app_setting` เดิม (ค่าที่แอดมินตั้งไว้) ตอนจบ; `DSH-02` ใน `ui_manual_fixes` ใช้บัญชีทดสอบ KTest (ตั้ง `E2E_KTEST_PASSWORD`, ไม่ตั้ง = ข้าม)

```bash
cd tests/e2e
E2E_FRONTEND=http://localhost:4310 python ui_admin.py                    # ชุดเดียว (venv ของ scraper)
E2E_FRONTEND=http://localhost:4310 python ui_admin.py overview menus     # เฉพาะบางส่วนของ ui_admin
bash run_suites.sh                                                       # ทุกชุด → shots/suite_<ชื่อ>.log
```

## Scraper — 86 เทสต์ (ผ่านทั้งหมด)

| ไฟล์ | จำนวน | ครอบคลุม |
|---|---|---|
| `test_recipe_images_picker.py` | 17 | เครื่องมือเลือกรูปเมนู (Unsplash / Pixabay) |
| `test_recipe_images_upload.py` | 14 | สคริปต์อัปโหลดรูปเมนูขึ้น Cloudinary (dry-run, manifest, เครดิต) |
| `test_recipe_images_check.py` | 13 | ตรวจไฟล์รูปใน incoming/ (ชื่อ ขนาด ชนิด เครดิต) |
| `test_aroifin_sections.py` | 11 | แยกวัตถุดิบ / วิธีทำจากหน้าเว็บสูตร |
| `test_food_groups.py` | 7 | จัดหมู่อาหารของวัตถุดิบ |
| `test_non_meal.py` | 7 | รายการเมนูที่ไม่ใช่มื้ออาหาร |
| `test_admin_overrides.py` | 5 | เครื่องมือรูปอ่านชั้นทับของแอดมิน + ค่าตั้ง (ซ่อน/เปิดทับ/รูปจากแอดมิน, ประเภทเมนูที่ไม่ใช่มื้ออาหาร) |
| `test_aroifin_overrides.py` | 4 | แก้ค่าที่ต้นทางผิดด้วยไฟล์ overrides |
| `test_db.py` | 4 | ตัวเชื่อม DB ผ่าน `docker exec psql` |
| `test_demo_analyses.py` | 4 | ข้อมูลสาธิต (สร้าง/ลบ) |

```bash
python -m unittest discover -s scraper/tests -t .     # ใช้ venv ของ scraper
```

## ไฟล์ CSV (สร้างจากผลการรันจริง)

| ไฟล์ | เนื้อหา |
|---|---|
| `automated-test-summary.csv` | 1 แถวต่อชุดเทสต์ (คลาส JUnit 56 / ชุด e2e 30 / ไฟล์ scraper 10): ชนิด, ชุดเทสต์, ฟีเจอร์ที่ทดสอบ, จำนวนข้อ, ผ่าน, ไม่ผ่าน, ข้าม, วันที่รันล่าสุด |
| `automated-test-cases.csv` | 1 แถวต่อเทสต์แต่ละข้อ: รหัส (`BE-001`, `SC-001`, `E2E-<ชุด>-001`), ชนิด, ชุดเทสต์, ชื่อเทสต์, คำอธิบาย, ฟีเจอร์, ผล, เวลาที่ใช้ (วินาที), วันที่รัน |
| `test-descriptions.csv` | คำอธิบายภาษาไทยของเทสต์ backend / scraper (key = `Backend:<คลาส>.<เมธอด>` / `Scraper:<ไฟล์>.<เทสต์>`) — แก้ที่นี่แล้วสร้างใหม่ |

ทุกไฟล์เป็น UTF-8 with BOM (เปิดใน Excel แล้วภาษาไทยไม่เพี้ยน). ผลมาจาก: รายงาน surefire `backend/target/surefire-reports/TEST-*.xml`,
unittest ของ scraper (สคริปต์รันเองตอนสร้าง) และ log ของ e2e `tests/e2e/shots/suite_<ชุด>.log` + `suite_<ชุด>.meta.json` (เวลาเริ่ม/จบ/exit ที่ `run_suites.sh` เขียน)
— สคริปต์ไม่เขียนผลเอง. เทสต์ JUnit แบบ parameterized นับ 1 แถวต่อชุดข้อมูล (`usernameInvalid [3]`); e2e ใช้ข้อความข้อตรวจใน log เป็นคำอธิบาย
และไม่มีเวลาต่อข้อ (มีแค่เวลาทั้งชุด)

```bash
# 1) (ถ้าต้องการผล e2e ใหม่) เปิดระบบเทสต์ตาม tests/e2e/README.md แล้ว
E2E_FRONTEND=http://localhost:4310 bash tests/e2e/run_suites.sh
# 2) สร้าง CSV ทั้งสองไฟล์ — คำสั่งเดียว (venv ของ scraper, รันจาก root)
python docs/testing/build_automated_test_report.py                 # อ่าน surefire ล่าสุด + รัน scraper unittest + อ่าน log e2e
python docs/testing/build_automated_test_report.py --run-backend   # รัน ./mvnw -B -ntp test ก่อน (JDK 21, ~5 นาที)
```

สคริปต์แจ้งเตือนเมื่อ: เทสต์ใหม่ยังไม่มีคำอธิบายใน `test-descriptions.csv`, คำอธิบายที่ไม่มีเทสต์แล้ว, ชุด e2e ที่ยังไม่มี log,
จำนวนข้อตรวจที่อ่านได้ไม่ตรงกับบรรทัดสรุป `N/M passed` ของชุดนั้น, และคลาส JUnit ใหม่ที่ยังไม่อยู่ในกลุ่มฟีเจอร์ (`BACKEND_FEATURES`)

## SonarQube รอบ 4 (หลังเพิ่มระบบแอดมิน)

รายงานเต็ม: `docs/sonarqube/report-round4-2026-10-21.pdf` (ตารางเทียบ 4 รอบ) · วิธีสแกน: `docs/sonarqube/README.md`

| ตัวชี้วัด | รอบ 1 | รอบ 2 | รอบ 3 | **รอบ 4** |
|---|---|---|---|---|
| commit | 7967bd3 | 6bf17c2 | 5d39b77 | **62680e4** |
| Quality Gate | ผ่าน | ไม่ผ่าน | ผ่าน | **ผ่าน** |
| Bugs | 44 | 1 | 0 | **0** |
| Vulnerabilities | 7 | 0 | 0 | **0** |
| Code Smells | 13 | 11 | 0 | **0** |
| Coverage (backend) | 0% | 0% | 85.9% | **86.0%** |
| Coverage โค้ดใหม่ | – | 0% | 100% | **86.0%** (เกณฑ์ ≥ 80%) |
| บรรทัดโค้ดใหม่ | – | 51 | 51 | **10,465** |
| Duplicated lines | 0.7% | 0.7% | 0.7% | **0.7%** (โค้ดใหม่ 0.21%) |
| Lines of code | 30,312 | 30,312 | 30,312 | **36,682** |
| Ratings (Reliability / Security / Maintainability) | D / D / A | C / A / A | A / A / A | **A / A / A** |
| Open issues | 64 | 12 | 0 | **0** |

รอบ 4: สแกนแรกพบ issue ใหม่ 9 ข้อ (Bugs 2, Code Smells 7 — regex ที่อาจช้า 5, record ที่มี `byte[]`, การ sort ภาษาไทย, `isNaN`,
`tabindex` บน `<pre>`) แก้ครบทุกข้อ ไม่ได้ Accept เพิ่ม; issue ที่ยอมรับไว้ตั้งแต่รอบ 3 ยังเป็น 12 ข้อ (`docs/sonarqube/accepted-issues.csv`).
Coverage วัดเฉพาะ backend (JaCoCo) — frontend ทดสอบด้วย e2e และ scraper ด้วย unittest ซึ่งส่ง coverage ให้ SonarQube ไม่ได้
(`sonar.coverage.exclusions=frontend/**,scraper/**`)
