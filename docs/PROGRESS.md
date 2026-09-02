# PROGRESS.md — Log ความคืบหน้า

> รูปแบบ (AGENTS.md §4.2):
> ```
> ## YYYY-MM-DD
> - [ไฟล์/โมดูลที่แก้] — สรุปสั้น ๆ ว่าทำอะไร ทำไม
> ```
> ทำเสร็จแต่ละ task ต้อง append ทันที ห้ามสะสมหลาย task แล้วค่อยจด
> entry ใหม่สุดอยู่ล่างสุด

---

## 2026-09-02

- [docs/PLAN.md, docs/PROGRESS.md] — สร้างครั้งแรก: สำรวจโครงสร้าง + โค้ดจริงทั้ง 3 ส่วน
  (scraper / backend / frontend + root) ด้วย Read/Glob/Grep แล้ววางแผนงานที่เหลือแบบ phase
  (Phase 0–8) + Pending decisions + Verification ลง `PLAN.md`; เริ่ม log นี้เป็น baseline
  ก่อนเริ่มพัฒนาต่อ ยังไม่แตะโค้ด/ไฟล์อื่น

### สถานะจริง ณ วันนี้ (baseline ก่อนเริ่มตาม PLAN.md)

**Scraper**
- **Aroifin** (recipe): pipeline ครบ scrape → clean → export
  - `scrapers/recipe/aroifin.py` (340 บรรทัด, requests + BeautifulSoup, checkpoint ทุก 20 รายการ)
  - `processing/clean/aroifin_clean.py` → 4 CSV ที่ `data/clean/recipe/aroifin/`:
    recipes 320 แถว, ingredients 1212, recipe_ingredients 2560, recipe_steps 1908
  - `processing/export/aroifin_export.py` → `database/excel/food_database.xlsx` (399 KB, multi-sheet)
  - raw: `data/raw/recipe/aroifin_raw.xlsx` (490 KB)
- **Lotus** (ingredient): `scrapers/ingredient/lotus.py` (Playwright, 12 หมวด) โค้ดครบ
  - raw: `data/raw/ingredient/lotus_raw.xlsx` (434 KB); **ยังไม่มี clean/export**
- **BigC** (ingredient): `scrapers/ingredient/bigc.py` (Playwright, 16 หมวด) โค้ดครบ
  - raw: `data/raw/ingredient/bigc_raw.xlsx` (138 KB); **ยังไม่มี clean/export**
- **CalforLife** (nutrition): config เต็มใน `config.py` (337 หน้า) แต่
  `scrapers/nutrition/calforlife.py` **ไฟล์ว่างเปล่า**
  - raw บางส่วน: `data/raw/nutrition/calforlife_raw.xlsx` (975 KB) +
    `calforlife_checkpoint.json` (completed_pages 1–70 / 337)
  - เจ้าของตัดสินใจ: หยุดที่ข้อมูลนี้ก่อน (ไม่ scrape ต่อ) แต่ยังต้อง clean/export;
    **ยังไม่มี clean/export**
- **Dead / broken code** (รอลบใน Phase 0.5):
  - `scrapers/recipe/wongnai.py` — import `WONGNAI_*` ที่ถูกลบจาก `config.py` แล้ว → พัง
  - `scrapers/ingredient/makro.py` — ไฟล์ว่าง
  - `processing/clean/wongnai_clean.py`, `processing/export/wongnai_export.py` — ไฟล์ว่าง
  - `processing/profiling/wongnai_profiling.py` — import `WONGNAI_RAW_FILE` ที่ไม่มีแล้ว → พัง
- `main.py`: รันเฉพาะ BigC (บรรทัด Aroifin / Lotus ถูก comment ไว้)
- **ไม่มี** `scraper/.venv`
- `requirements.txt` (playwright, beautifulsoup4, pandas, openpyxl, requests) อยู่ที่ **root เท่านั้น**
  (ไม่ซ้ำใน `scraper/`)

**Backend** (Spring Boot 3.5.5 / Java 17, Maven)
- `pom.xml`: data-jpa, security, validation, web, postgresql, flyway (+ flyway-database-postgresql),
  lombok, devtools, spring-dotenv, hypersistence-utils-hibernate-63 — **ไม่มี** library JWT
- Flyway `V1__init_meal_recommendation_schema.sql` สร้าง **12 ตาราง**:
  `users, refresh_tokens, user_preference, recipe, ingredient_master, recipe_ingredient,
  food_item, food_nutrition_serving, ingredient_food_mapping, product, user_activity_log,
  user_meal_log`
- domain layer: มีแค่ `domain/user/User.java`
  - **ไม่ตรง schema**: entity มี column `preferences` (jsonb) ที่ตาราง `users` ไม่มี;
    ไม่มี getter/setter (Lombok ไม่ถูก annotate) → จะ fail ตอน `ddl-auto=validate`
- `repository/UserRepository.java` — `findByEmail(String)`
- **ไม่มี** controller / service / dto / config (SecurityConfig) / llm code
- anomaly: `src/main/java/com/food/backend/api/controller` เป็น **ไฟล์ 0 byte** (ไม่ใช่ directory);
  packages `batch/ config/ context/ dto/ exception/ llm/ service/` ที่ AGENTS.md §3 อ้าง — ไม่มีจริง
- test: มีแค่ `BackendApplicationTests.contextLoads`
- config ชนกัน:
  - `application.properties` — `ddl-auto=update`, datasource ผ่าน env (`${DB_URL}` ...), `jwt.secret`
  - `application.yml` — `ddl-auto=validate`, datasource hardcode (`jdbc:postgresql://localhost:5432/mealrec`),
    flyway config, `server.port=8080`
  - `.properties` ชนะตาม Spring precedence → ขัดเจตนา "Flyway เป็นเจ้าของ schema"
- **ไม่มี** `backend/.env` (spring-dotenv ต้องการ `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` / `JWT_SECRET`)

**Frontend** (Angular 19, standalone components, `provideHttpClient`)
- หน้าที่เสร็จจริง (template + css + logic):
  - `pages/kinrai` (landing)
  - `pages/preference/step1-taste`, `step2-foodtype`, `step3-budget` — ผูก `preference.service.ts`
    (signal + sessionStorage)
  - `pages/homes/home` (navbar dropdown + `auth.service.ts`)
  - `pages/homes/login` (ฟอร์ม → `authService.login()`)
- หน้า stub (`<p>... works!</p>` + class ว่าง): `register`, `reccommend` (route `ask-ai`),
  `history`, `analysis`, `random`
- services:
  - `auth.service.ts` — `POST /api/auth/login` ส่ง `{username, password}` คาด `{token}`;
    เก็บ JWT ใน localStorage; `saveToken()` → `preferenceService.syncToBackend()`
  - `preference.service.ts` — `POST /api/preferences`
- **ยังไม่มี**: `environment.ts` / base API URL, HTTP interceptor แนบ JWT, register API call, route guard
- routing ครบ (`''`→kinrai, `/preference`, `/onboarding/step1-3`, `/home`, `/random-menu`, `/ask-ai`,
  `/history`, `/analysis`, `/login`, `/signup`)
- โฟลเดอร์ยังสะกด `reccommend` (ควรเป็น `recommend`)
- **ไม่มี** `frontend/node_modules`

**Root / docs**
- `docker-compose.yml` (postgres 16 + pgadmin4) อยู่ที่ root — ตำแหน่งถูกต้อง
- `README.md` + `.gitignore` **ไฟล์ว่างเปล่า**
- **ไม่มี** `.git` — ยังไม่ใช่ git repo
- `database/excel/food_database.xlsx` มีจริง แต่โฟลเดอร์ `database/` ไม่อยู่ใน reference structure
  ของ AGENTS.md §2
- `CLAUDE.md` อยู่ที่ root (reference tree เขียน `docs/CLAUDE.md` — ตัวไฟล์เองระบุว่าอยู่ root)
- `docs/` มีแค่ `AGENTS.md` (ก่อนหน้า commit นี้)

- [docs/AGENTS.md] — ยังไม่แก้; จะอัปเดต reference structure §2 + table list §3 + §7 ใน Phase 0.3
  หลัง confirm

### การตัดสินใจที่ล็อกแล้ว (บันทึกไว้กันลืม — รายละเอียดใน PLAN.md)

- **LLM**: Qwen3.5 9B ผ่าน Ollama (local, OpenAI-compatible endpoint); `LlmClient` เป็น interface
  provider-agnostic; แยกชั้น rule-based engine (deterministic, ไม่ใช้ LLM) กับ LLM phrasing layer
  (เรียบเรียงข้อความไทยจาก output ชั้นแรกเท่านั้น ห้ามเลือกเมนู/เติมข้อมูลนอก context) + validation layer;
  จำกัด context + timeout handling (RTX 5060 8GB VRAM → quantized Q4_K_M)
- **Backend config**: ใช้ `application.yml` เป็นหลัก + `.env` เก็บ secret, `ddl-auto=validate`
  (Flyway เจ้าของ schema); ก่อน Phase 4 ต้องเช็ค schema จริงด้วย `psql \d` เทียบ V1 เผื่อ
  `ddl-auto=update` เดิมทำ schema เพี้ยน
- **Auth**: ใช้ `email` เป็น login key (ไม่แก้ schema); frontend เปลี่ยน login/register ให้ส่ง
  `{email, password}`; กลไก JWT ไม่เปลี่ยน
- **ลำดับงาน**: เก็บข้อมูลให้ครบก่อน; CalforLife หยุดที่ข้อมูลปัจจุบัน (~70/337 หน้า) แต่ยัง clean/export;
  Lotus/BigC clean/export ให้ครบ; เช็ค % nutrition coverage หลัง DB loading (Phase 8.1)
