พ# PROGRESS.md — Log ความคืบหน้า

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

### Git setup (Phase 0.2)

- [.git, .gitignore] — `git init` (โปรเจกต์ไม่เคยมี git มาก่อน); เขียน `.gitignore` จริง — ignore
  `__pycache__/`, `*.pyc`, `.venv/`, `backend/target/`, `*.class`, `node_modules/`, `.angular/`,
  `dist/`, `.env`, `.vscode/`, `.idea/`, **`.claude/`**; ตั้งใจ **commit** `scraper/data/` (raw + clean)
  และ `database/excel/food_database.xlsx` เข้า repo (ข้อมูลมีค่า — AGENTS.md §4.6)
- [git history] — commit แรกทำเป็น orphan (`git init`) แล้วพบว่า working copy = เนื้อหา branch
  `origin/add-agent/planning` (branch ของเพื่อน) + docs ที่เพิ่งเพิ่ม; เจ้าของเลือก **แยกงานออกมา**
  → re-root: `git reset --soft origin/main` แล้ว commit ใหม่บน `origin/main` (`bc15e83 "first commit"`)
  → branch **`Tatphong-Update`** commit `b296bf1` "chore: baseline snapshot + add docs/PLAN.md,
  docs/PROGRESS.md"; เก็บ branch สำรอง `baseline-orphan-backup` ไว้ชั่วคราว
- [.claude/] — `git rm -r --cached .claude` (skill bundles ของ Claude Code 333 ไฟล์ / 5.6 MB
  ไม่ใช่โค้ดโปรเจกต์); ไฟล์บนเครื่องอยู่ครบ แค่ไม่ track
- [remote] — `git remote add origin https://github.com/Tatphong-To/Special_Problem.git`;
  `git push -u origin Tatphong-Update` สำเร็จ (branch ใหม่บน remote, ไม่โดน non-fast-forward reject)
- **เทียบ `b296bf1` กับ `origin/main`**: `144 files changed, +20709, -1301`
  - `+20709` = frontend/backend/docs/docker-compose/migration ฯลฯ ที่ `origin/main` (แค่ "first commit")
    ไม่มี
  - `-1301` ตรวจครบทุกไฟล์แล้ว = `calforlife.py` 1249 (ดูด้านล่าง) + `config.py` -43 (ตัด block
    `WONGNAI_*` ที่ตายแล้ว) + `main.py` -3 + `requirements.txt` -2 + 4 ไฟล์ "no newline at EOF"
    (whitespace ล้วน) — **ไม่มีของมีค่าอื่นหายนอกจาก calforlife.py**
- **⚠️ ของมีค่าใน `origin/main`**: `scraper/scrapers/nutrition/calforlife.py` เวอร์ชันจริง **1249 บรรทัด**
  (branch นี้เป็นไฟล์ว่าง) — กู้ได้ด้วย `git show bc15e83:scraper/scrapers/nutrition/calforlife.py`;
  PLAN Phase 1.8 ปรับใหม่: ดึงโค้ดนี้มาเทียบกับ `config.py` ปัจจุบัน เขียนสรุปให้เจ้าของดูก่อนตัดสินใจ
  จะเอามาต่อยอด — ยังไม่ integrate ทันที

### Phase 0.3 — sync AGENTS.md กับของจริง

- [docs/AGENTS.md] — อัปเดต reference structure §2 + สถานะ §3 + §7 ให้ตรงกับที่สำรวจจริง:
  - §2: เอา `scraper/docker-compose.yml` + `scraper/requirements.txt` ออก (ไม่มีจริง), ย้ายแสดงที่ root;
    เพิ่ม `database/excel/food_database.xlsx`, `README.md`, `.gitignore`, `CLAUDE.md` (ที่ root);
    ใส่ `calforlife_raw.xlsx` + `calforlife_checkpoint.json` ใน `data/raw/nutrition/`;
    มาร์ค dead code (makro/wongnai*) ว่า "รอลบ Phase 0.5"; หมายเหตุ `calforlife.py` ว่าง +
    โค้ดจริงอยู่ origin/main; แก้ backend packages เหลือที่มีจริง (`domain/user`, `repository`, `api/` ว่าง)
    + มาร์ค `batch/config/context/dto/exception/llm/service` = planned; เอา `CLAUDE.md` ออกจาก `docs/`
  - §2 หมายเหตุใต้บล็อค: เพิ่มว่า `database/` ใช้เก็บ `excel/food_database.xlsx` เท่านั้น
  - §3 Backend: table list เพิ่ม `user_preference` (เป็น 12 ตาราง); แก้ข้อความ "package เริ่มวางแล้ว"
    เป็น "มีจริงแค่ domain/user + repository; api/ ว่าง; ที่เหลือยังไม่สร้าง; ไม่มี lib JWT ใน pom"
  - §7 bullet แรก: `docker-compose.yml` + `requirements.txt` ยืนยันอยู่ที่ root เท่านั้น ไม่ซ้ำใน scraper/
    แล้ว; requirements.txt จะย้ายหรือไม่ = PLAN Pending P2

### Phase 0.4 — ลบไฟล์ผิดปกติ

- [backend/src/main/java/com/food/backend/api/controller] — `git rm` ไฟล์ 0 byte ที่ไม่มีนามสกุล/เนื้อหา
  (เป็นไฟล์ ไม่ใช่ package); โฟลเดอร์ `api/` หายไปจาก tree ด้วย (git ไม่ track โฟลเดอร์ว่าง) —
  จะสร้าง `api/` เป็น package controllers จริงตอน PLAN Phase 4

### Phase 0.5 — ลบ dead code (Wongnai / Makro)

- [scraper/] — `git rm` 5 ไฟล์ (grep ยืนยันไม่มีไฟล์อื่น import ถึง):
  - `scrapers/recipe/wongnai.py` (30 KB, import `WONGNAI_*` ที่ถูกลบจาก config → พัง)
  - `scrapers/ingredient/makro.py` (0 byte)
  - `processing/clean/wongnai_clean.py` (0 byte)
  - `processing/export/wongnai_export.py` (0 byte)
  - `processing/profiling/wongnai_profiling.py` (6.7 KB, import `WONGNAI_RAW_FILE` → พัง)
  - โฟลเดอร์ `processing/profiling/` ว่าง → git ไม่ track (จะสร้างใหม่ตอน PLAN 1.9)
- backup ทั้ง 5 ไฟล์ไว้ที่ `scratchpad/phase0.5-deadcode-backup/` (session-local)
- **`wongnai_profiling.py`** เป็น reference pattern ของ PLAN Phase 1.9 (profiling verdict READY/NOT READY) —
  กู้ได้จาก git history: `git show 11b3548:scraper/processing/profiling/wongnai_profiling.py`

### P2 — ย้าย requirements.txt

- [requirements.txt → scraper/requirements.txt] — `git mv` (Pending P2 ตัดสินใจแล้ว: deps ของ scraper
  ควรอยู่ใน scraper/); อัปเดต AGENTS.md §2 + §7 และ PLAN 1.1/8.2/Pending ให้ตรง
- ยืนยัน Python บนเครื่อง: `python` = 3.13.3 (`C:\Python313\python.exe`), `py -3.13` = 3.13.3;
  py launcher ไม่มี 3.14 → Phase 1.1 ใช้ 3.13

### Phase 1.1 — ตั้ง venv scraper

- [scraper/.venv/] — `python -m venv .venv` (Python 3.13.3); pip 26.2.1; ไม่ track ใน git
  (`.gitignore` มี `scraper/.venv/`)
- [scraper/requirements.txt] — `pip install -r requirements.txt` สำเร็จ; เวอร์ชันที่ติดตั้ง (สำหรับ repro):
  beautifulsoup4 4.15.0 · pandas 3.0.5 · numpy 2.5.2 · openpyxl 3.1.5 · playwright 1.62.0 ·
  requests 2.34.2 (+ deps: greenlet, pyee, soupsieve, et-xmlfile, python-dateutil, tzdata, urllib3 ฯลฯ)
  — requirements.txt ยังเป็น top-level ไม่ pin version (ถ้าต้องการ reproducible build ค่อย pin ทีหลัง)
- [playwright] — `playwright install chromium` → `chromium-1234` + `chromium_headless_shell-1234`
  ที่ `C:\Users\USER\AppData\Local\ms-playwright\`; ทดสอบ `chromium.launch()` ผ่าน (v151.0.7922.34)
- import test ผ่าน: `scraper.config`, `scraper.scrapers.{recipe.aroifin, ingredient.lotus, ingredient.bigc}`,
  `scraper.processing.clean.aroifin_clean` — รันจาก project root ด้วย venv python
- **วิธีรัน scraper ต่อจากนี้**: `cd scraper && .venv\Scripts\activate` แล้ว
  `python -m scraper.<module>` จาก project root (หรือ `.venv/Scripts/python.exe -m ...`)

### Phase 1.2 — Lotus clean

- [scraper/config.py] — เพิ่ม `LOTUS_CLEAN_DIR = DATA_DIR / "clean" / "ingredient" / "lotus"`
- [scraper/processing/clean/lotus_clean.py] — ใหม่: อ่าน `lotus_raw.xlsx` → normalize → dedupe บน
  canonical source_url (ตัด query string) → map เข้ารูปตาราง `product` → `products.csv`;
  reuse `stable_id()` + `text()` จาก `aroifin_clean.py`
- [scraper/data/clean/ingredient/lotus/products.csv] — ผลรัน:
  raw 5903 → **unique 5813** (dup url 90 ตัวถูกยุบ); 12 หมวด; blank price/image_url/name/url = 0;
  blank original_price 4559 (= ไม่มีส่วนลด); blank `source_product_id` 2540 (URL แบบ slug ไม่ใช่ตัวเลข
  เช่น `/product/lotuss-pathum-...` — เป็นสินค้าจริง แค่คนละ URL scheme, `source_product_id` เป็น
  reference-only อยู่แล้ว, key จริงคือ `product_key` = hash ของ canonical url, dup = 0)

### BigC — pagination ไม่ครบทุกหน้าในบางหมวด (Phase 1.4)

**สิ่งที่สังเกตได้ (ข้อเท็จจริง):**
- `scraper/scrapers/ingredient/bigc.py` **มี** pagination loop (`scrape_category`: วน `page_number` 1→10,
  URL `{category_url}?limit=90&page={N}`, `break` เมื่อหน้าไหนได้ 0 สินค้า)
- ในข้อมูลดิบ: 13/16 หมวดได้ **90 แถวเป๊ะ** (= `ITEMS_PER_PAGE`), อีก 3 หมวด < 90
  (ผัก 87, ปลาและอาหารทะเล 83, ไข่ 38); `product_id`/`source_url` **ซ้ำ 0** ทั้งไฟล์
  → หน้า 2+ ของแต่ละหมวดคืน `[]` → `break` หลังหน้า 1
- เทียบ Lotus (สินค้าประเภทเดียวกัน, scraper ใช้ scroll): เนื้อสัตว์ Lotus 1139 vs BigC 90
- diag ด้วย headful Playwright ยิงเว็บจริง (`scratchpad/bigc_diag*.py`):
  - หน้า 1 (`vegetables?...&page=1`): หลังหน้า challenge ของ Cloudflare เคลียร์เอง → เห็น **87 การ์ด**
    (`li.flex.justify-center`); selector นับการ์ดได้ปกติ **รวมการ์ดที่ติดป้าย `สินค้าจะมีเร็วๆนี้`**;
    DOM หน้า 1 ไม่มี `?page=N` link / ปุ่มเลขหน้า
  - หน้า 2 + 3: ค้างที่หน้า challenge ของ Cloudflare (`รอสักครู่...`, body 257 bytes) ภายใน 50 วิ
    → `wait_for_selector` timeout → scraper คืน `[]`
  - headless: โดนหน้า challenge ทุกหน้า (แม้หน้า 1); scraper เดิมใช้ `headless=False`
- `discount_percent` regex ไม่เคย match → คอลัมน์ว่าง 100% (bigc_clean drop ทิ้ง)

**⚠️ ยังไม่สรุปสาเหตุ:** สาเหตุที่ scraper ได้ 0 items หลังหน้า 1 ของ 13/16 หมวด **ยังไม่ได้สืบให้แน่ชัด**
(ไม่เคย log response body/สถานะ, ไม่เคยเช็ค response code/header ของ Cloudflare) — สมมติฐานที่เป็นไปได้:
Cloudflare/anti-bot บล็อก · selector หลุดที่การ์ดสินค้าหมดสต็อก · pagination mechanism ไม่ตรงกับที่คาด
(เจ้าของทดสอบในเบราว์เซอร์คนจริงแล้ว `?page=2` ใช้งานได้ + มีปุ่มเลขหน้า → ขัดกับสมมติฐาน
"scroll ไม่ใช่ pagination")

**การตัดสินใจของเจ้าของ (2026-09-02):** ประเมินว่าข้อมูล **1378 แถวที่มีครอบคลุมเพียงพอ**
ตัดสินใจ **ไม่ re-scrape เพิ่มตอนนี้ ไม่แตะ `bigc.py`** — ถ้า Phase 8.1 (coverage check) พบว่าไม่พอ
ต้อง**กลับมาสืบสาเหตุจริงก่อนแก้ ไม่ใช่แก้ตามสมมติฐาน Cloudflare ที่ยังไม่ยืนยัน**

### Phase 1.4 — Big C clean (+ refactor shared helper)

- [scraper/processing/clean/product_common.py] — ใหม่: helper ที่ใช้ร่วมกันของ Lotus/BigC clean
  (`canonical_url`, `as_price`, `completeness`, `blank_count`, `build_products(source, key_prefix,
  id_extractor)`, `save`, `print_report`) — map เข้ารูปตาราง `product`; reuse `stable_id()`/`text()`
  จาก `aroifin_clean.py`
  > deviation จาก PLAN เดิม (ที่ให้แยก lotus_clean/bigc_clean อิสระ) — ยุบ logic ซ้ำมาไว้ที่เดียว
  > lotus_clean/bigc_clean เหลือแค่ส่วนเฉพาะแหล่ง (regex ดึง id + prefix)
- [scraper/processing/clean/lotus_clean.py] — refactor ให้เรียก `product_common`; ผลลัพธ์เท่าเดิม
  (5903 → 5813 unique, 12 หมวด — behavior-preserving)
- [scraper/config.py] — เพิ่ม `BIGC_CLEAN_DIR`
- [scraper/processing/clean/bigc_clean.py] — ใหม่: อ่าน `bigc_raw.xlsx` → drop `discount_percent`
  (ว่าง 100%) → dedupe canonical url → `data/clean/ingredient/bigc/products.csv`
- [scraper/data/clean/ingredient/bigc/products.csv] — ผลรัน: raw 1378 → **unique 1378** (ไม่มี dup);
  16 หมวด; blank price/image_url/source_product_id/name/url = 0; blank original_price 982 (= ไม่มีส่วนลด)

### Phase 1.6 — CalforLife clean

- inspect `calforlife_raw.xlsx`: 6631 แถว × 31 คอลัมน์ — **โครงสร้างตรงกับ schema V1 อยู่แล้ว**
  (คอลัมน์ = `food_item` + `food_nutrition_serving` รวมกันแบบ flat, 1 แถว = 1 serving)
  - 2449 food_slug unique, avg 2.7 serving/food (1–13); page_number 1–70 (= checkpoint 70/337)
  - **69 คู่ `(food_slug, serving_index)` ซ้ำ** — เกิดจากหน้า 1 ถูก scrape 2 รอบ, ค่าเหมือนกันหมด
    ต่างแค่ `scrape_datetime` → drop keep=first
  - name/url สม่ำเสมอต่อ slug (0 conflict); `food_name_th` มีแค่ 184/2449 foods
- [scraper/config.py] — เพิ่ม `CALFORLIFE_CLEAN_DIR = DATA_DIR / "clean" / "nutrition" / "calforlife"`
- [scraper/processing/clean/calforlife_clean.py] — ใหม่: split flat raw → 2 ตาราง
  - `food_items.csv` (2449 แถว): food_slug, food_name_en/th, food_url, source
  - `food_nutrition_servings.csv` (6562 แถว): serving + สารอาหารครบ + page_number + scrape_datetime;
    FK ครบ (ทุก slug ใน servings อยู่ใน food_items), ไม่มี dup key
  - คอลัมน์ที่ว่าง 100% (source ไม่ให้ข้อมูล): `polyunsaturated_fat_g, monounsaturated_fat_g,
    trans_fat_g, sugar_g` — เก็บคอลัมน์ไว้ (schema มี) แต่เป็น NULL หมด

### Phase 1.3 — export (ยุบ 1.3/1.5/1.7 เป็นโมดูลเดียว)

- **P5 = (c)**: Lotus + BigC รวมเป็น sheet `products` เดียว (คอลัมน์ `source` แยกแหล่ง) — ตรงกับตาราง
  `product` เดียวใน schema DB
- [scraper/config.py] — เปลี่ยน `AROIFIN_DATABASE_FILE` → `DATABASE_FILE` (ไฟล์รวมทุกแหล่ง)
- [scraper/processing/export/aroifin_export.py] — **`git rm` (deprecated)**: เวอร์ชันเดิม re-derive
  จาก raw แล้วเขียนทับทั้งไฟล์ → ถ้าทำ exporter แยกต่อแหล่งจะชนกัน; ใช้ `build_database.py` แทน
- [scraper/processing/export/_workbook.py] — ใหม่: `write_workbook(path, {sheet: df})` — freeze header +
  autofilter + column width (ยกมาจาก `aroifin_export.write_database()` เดิม)
- [scraper/processing/export/build_database.py] — ใหม่: อ่าน `data/clean/**` ทั้งหมด → เขียน
  `database/excel/food_database.xlsx` ครบทั้งไฟล์รอบเดียว (deterministic, ข้าม sheet ที่ CSV ยังไม่มี)
- [database/excel/food_database.xlsx] — rebuild: **7 sheets** — recipes 320 / ingredients 1212 /
  recipe_ingredients 2560 / recipe_steps 1908 / **products 7191** (Lotus 5813 + BigC 1378, dup key 0) /
  food_items 2449 / food_nutrition_servings 6562; ไฟล์ 399 KB → 1.97 MB
- [docs/AGENTS.md] — อัปเดต §2 tree: `processing/clean/` + `processing/export/` ให้ตรง (build_database.py,
  _workbook.py, product_common.py, *_clean.py); comment ของ food_database.xlsx

### Phase 1.8 — integrate CalforLife scraper จาก origin/main

- ที่มา: `git show bc15e83:scraper/scrapers/nutrition/calforlife.py` (1248 บรรทัด) — branch นี้ไฟล์ว่าง
- **ผลเทียบ verdict = (ข) ต้องปรับก่อน แต่แค่ 3 บรรทัด import**:
  - **ตรงอยู่แล้ว ไม่แตะ**:
    - constants ที่ import 12 ตัว (`CALFORLIFE_BASE_URL, _FOOD_PAGE_URL, _START_PAGE, _END_PAGE,
      _RAW_FILE, _HEADLESS, _VIEWPORT, _PAGE_TIMEOUT, _DETAIL_TIMEOUT, _SERVING_WAIT_MS, _MIN_DELAY,
      _MAX_DELAY`) → มีครบใน `config.py` ปัจจุบัน (block `CALFORLIFE NUTRITION`)
    - `CALFORLIFE_CHECKPOINT_FILE` / `CALFORLIFE_CHECKPOINT_EVERY` → ใช้ `getattr(_config, ..., default)`
      = optional, fallback `calforlife_checkpoint.json` ข้าง raw / ทุก 5 หน้า
    - `save()` เขียน **31 คอลัมน์ตรงเป๊ะ** กับ `calforlife_raw.xlsx` และกับที่ `calforlife_clean.py` กิน
    - checkpoint dedup key `food_slug|serving_index` + `completed_pages` set → ตรงกับ
      `calforlife_checkpoint.json` (`completed_pages, seen_keys, last_page, updated_at`) → resume จาก
      หน้า 71/337 ได้ทันที
    - `super().__init__(min_delay=, max_delay=)` เข้ากับ `base_scraper.py` ปัจจุบัน
    - lib ครบใน venv; AST parse ผ่าน (Python 3.13 valid)
  - **แก้ (3 บรรทัด, flat layout → package `scraper.`)** — ให้ตรงกับ `aroifin.py`/`bigc.py` ปัจจุบัน:
    - `from scrapers.base_scraper import BaseScraper` → `from scraper.scrapers.base_scraper import BaseScraper`
    - `import config as _config` → `import scraper.config as _config`
    - `from config import (` → `from scraper.config import (`
  - ทั้งไฟล์ไม่มี bare `config.` / `scrapers.` อื่น (นอก comment)
- [scraper/scrapers/nutrition/calforlife.py] — copy จาก bc15e83 + แก้ 3 บรรทัด import
- ยืนยัน: `python -c "import scraper.scrapers.nutrition.calforlife"` → OK; sibling modules import ครบ
- **สถานะ = parked** (ไม่รัน scrape จริง) — รอ Phase 8.1 ตัดสินใจว่าจะ resume จากหน้า 71 ไหม

### fix(data) — resync clean CSV ของ Aroifin กับ raw (พบตอนทดสอบ Phase 1.10 `--all`)

- **อาการ**: clean CSV ของ Aroifin ที่ commit ไว้ (`bc15e83 "first commit"`, ไม่เคย regenerate)
  มี recipes 320 / ingredients 1212 / recipe_ingredients 2560 / recipe_steps 1908
  แต่ `aroifin_raw.xlsx` จริงมี **711 recipes** (711 unique menu_id)
- **สาเหตุ**: clean CSV ชุดเดิมมาจาก Aroifin scrape รอบเก่าที่เล็กกว่า — หลังจากนั้น Aroifin scrape
  เพิ่มขึ้นเป็น 711 แต่ **ไม่มีใครรัน `aroifin_clean` ซ้ำ** clean CSV เลยค้างที่ 320
  (raw ไม่ถูกแตะ; lotus/bigc/calforlife clean เพิ่ง regenerate ใน Phase 1.2/1.4/1.6 แต่ aroifin ไม่ได้แตะ)
- **แก้**: รัน `python -m scraper.processing.clean.aroifin_clean` (deterministic — รัน 2 รอบผลเท่ากัน)
  → recipes **711** / ingredients **2483** / recipe_ingredients **6338** / recipe_steps **4311**
- **ตรวจ sanity 391 recipes ที่เพิ่ม**: ชื่อเมนูไทยจริง, `source_url` อังกฤษ-slug ไม่ซ้ำ, tags/servings/
  เวลา สมเหตุผล; dup recipe_id/menu_name = 0, blank = 0, removed 0 (recipe เดิม 320 อยู่ครบ);
  data_status 683 complete + 28 needs_review → **ข้อมูลจริง ไม่ใช่ junk/dupe**
- rebuild `database/excel/food_database.xlsx` ด้วย (recipe sheets เพิ่มตามจริง; products/nutrition เท่าเดิม)

### Phase 1.10 — main.py orchestration

- [scraper/config.py] — เพิ่ม `SCRAPER_SOURCES = ("aroifin", "lotus", "bigc", "calforlife")` (list เฉย ๆ)
- [scraper/main.py] — เขียนใหม่เป็น argparse CLI:
  - `--scrape SOURCE... | all` — **ไม่มี default** (ยิงเว็บจริง ช้า/เสี่ยง); `all` = ทุกแหล่งยกเว้น
    `calforlife` (parked); `calforlife` ต้องระบุชื่อตรง + ยืนยัน `yes` (หรือ `--yes`); `bigc` print
    เตือน pagination ก่อนรัน (ไม่ block)
  - `--clean [SOURCE...]` — ไม่ระบุ = ทุกแหล่ง; ข้าม + รายงานถ้า raw หาย, ทำต่อ source อื่น
  - `--export` — รัน `build_database.main()`
  - `--all` — = `--clean` (ทุกแหล่ง) + `--export`; `parser.error` ถ้าใส่คู่กับ `--clean`/`--export`
  - `--yes` — ข้ามการยืนยัน parked
  - registry `SCRAPERS` / `CLEANERS` dict ใน main.py; ไม่มี flag รวม scrape→clean→export
- ทดสอบ path ปลอดภัย/error ผ่านหมด (help, unknown source, parked skip, `--all`+`--export` conflict,
  `--all` รัน clean×4 + export) — ไม่รัน `--scrape` จริง

### schema V2 — recipe_ingredient unique constraint (จาก Phase 1.9 finding)

- **ที่มา**: Phase 1.9 profiler พบ `recipe_ingredients` มี key `(recipe_id, ingredient_id)` ซ้ำ
  **49 คู่ / 39 recipes** — วัตถุดิบเดียวกันใช้หลายขั้นตอนในสูตรเดียว (เช่น "เกลือ" ตอนหมัก 200 ก. +
  ตอนปรุง 10 ก.); `ingredient_key` ยุบ "เกลือ (สำหรับหมัก)" กับ "เกลือ" เป็นตัวเดียวถูกต้อง
  → ทั้ง 49 คู่ position ต่างกันหมด (ตรวจแล้ว)
- **มติเจ้าของ**: เปลี่ยน `UNIQUE (menu_id, ingredient_id)` → `UNIQUE (menu_id, ingredient_id, position)`
  (ไม่ใช่ตัด unique ทิ้ง — position ที่มีอยู่แล้วแยกแต่ละครั้งที่ใช้ได้ + ยังกัน junk dup จริง)
- [backend/.../db/migration/V2__recipe_ingredient_allow_repeat_per_position.sql] — ใหม่:
  (1) `ADD COLUMN position INT NOT NULL DEFAULT 1` (V1 ไม่มีคอลัมน์นี้ — clean CSV มีอยู่แล้ว)
  (2) `DROP CONSTRAINT recipe_ingredient_menu_id_ingredient_id_key` (ชื่อ PG auto)
  (3) `ADD CONSTRAINT uq_recipe_ingredient_position UNIQUE (menu_id, ingredient_id, position)`
- **⚠️ caveat ตอน apply**: ต้องยืนยันชื่อ constraint เดิมด้วย `SELECT conname FROM pg_constraint ...`
  ก่อน DROP จริง (มี comment เตือนในไฟล์ + note ใน PLAN Phase 4.0); ยังไม่มี DB รันในตอนนี้ →
  Flyway จะ apply V1+V2 ตอน Phase 3/4

### Phase 1.9 — data-quality profiler

- [scraper/processing/profiling/profile_clean.py] — ใหม่: เช็ค clean CSV ทั้ง 4 แหล่ง vs schema
  V1/V2 — key null/dup (blocker), NOT NULL (blocker), numeric parse/ติดลบ (blocker), FK ครบ (blocker),
  row-count เทียบ raw, null-rate ทุกคอลัมน์, value domain (`source` literal, `category` ⊆ config);
  warnings: needs_review, original_price<price, BigC 90-cap, food ไม่มี TH name ฯลฯ
  - `Report` class (blockers/warnings/metrics/verdict); helper `check_key/check_not_null/check_numeric/check_fk`
  - **cross-source metric** (rough, ก่อน Phase 2): ingredient names 2483 → lowercase+substring ใน
    product_name 16.8% / food_name (EN+TH) 2.6% / either 17.0%
  - CLI `--source [..] --json`, exit 0 = ทุกแหล่ง READY / 1 = มี NOT READY
- [scraper/main.py] — เพิ่ม `--profile [SOURCE...]` → เรียก `profile_clean.main()`
- **ผลรัน**: NOT READY ครั้งแรกที่ aroifin (recipe_ingredients key ซ้ำ 49 คู่) → หลัง V2 + แก้ profiler
  ให้ key = `(recipe_id, ingredient_id, position)` → **ทุกแหล่ง READY, exit 0**

### Phase 2 — design decisions (ถาม-ตอบเจ้าของ, 2026-09-02)

- **D1** fuzzy lib = `rapidfuzz` · **D2** tokenizer = `pythainlp` (`newmm`) · **D3** normalize สองฝั่ง,
  product/food เข้ม, **ไม่** strip แบรนด์รอบแรก (พึ่ง `token_set_ratio`) · **D4** threshold
  0.88 auto / 0.70–0.88 review / <0.70 ทิ้ง — **ต้องรัน sample 50–100 โชว์ผลก่อนล็อก** ·
  **D5** food match top-3 ต่อ ingredient, product 1:1
- rapidfuzz + pythainlp **ยังไม่ติดตั้ง** ใน venv — จะติดตั้ง + เพิ่ม `requirements.txt` ตอนเริ่ม 2.2

### Phase 2.1 — canonical ingredient_master

- [scraper/config.py] — เพิ่ม `MATCH_DIR = DATA_DIR / "match"` (artefact Phase 2)
- [scraper/processing/match/build_ingredient_master.py] — ใหม่: อ่าน `data/clean/recipe/aroifin/`
  {ingredients, recipe_ingredients}.csv → `normalize_ingredient()` (strip `(...)`, list-tail `เช่น/หรือ/ได้แก่`,
  `สำหรับ...` clause, fraction glyph + digit run, trailing measure-token peel เช่น `กุ้งสด ขีด`→`กุ้งสด`,
  zero-width/nbsp strip) → group ด้วย norm_key ที่ลบ space ภายใน (`หัว กะทิ`→`หัวกะทิ`) →
  **2 483 raw → 1 769 canonical** (collapse 714)
  - trailing-only unit strip (ไม่ strip กลางคำ) กัน bug `หัว` (หน่วย) vs `หัวกะทิ`/`หัวหอม`
  - output `scraper/data/match/`:
    - `ingredient_master.csv` — `ingredient_master_id`(hash norm_key), `name`(≤150), `norm_key`,
      `category`(เว้นว่าง — เติมทีหลัง), `occurrence_count`, `recipe_count`, `variant_count`,
      `quality`(ok/review), `raw_variants`(ตัวอย่าง ≤8)
    - `ingredient_alias.csv` — raw `ing_*` → `ingredient_master_id` ครบ 2 483 แถว (ให้ Phase 3 loader
      rewrite `recipe_ingredient.ingredient_id`; Phase 2.2 match ที่ระดับ canonical)
  - `quality=review` 63 ตัว = compound/list ("พริกแดง กระเทียม พริกไทย"), อุปกรณ์ ("พิมพ์", "เตาปิ้งย่าง",
    "ไม้นวดแป้ง") — กระทบแค่ 65 / 6 338 ingredient occurrences (~1%)
  - deterministic: รัน 2 ครั้ง byte-identical
  - **known limit** (แก้ที่ 2.2 ด้วย pythainlp): คำเขียนติดกัน ("เกลือป่นเล็กน้อย") + สะกดต่าง
    ("ปิ๊บ/ปี๊บ", "ซีอิ้ว/ซีอิ๊ว") ยังไม่ยุบ — เป็นงาน fuzzy ไม่ใช่ normalize
- **ยังไม่ทำ**: `--match` ใน main.py (รอ chain 2.1–2.4 ครบ), category enrichment, pythainlp

### Phase 2.2 — ingredient ↔ product matching

- [scraper/requirements.txt] — เพิ่ม `rapidfuzz`, `pythainlp` (ติดตั้งใน venv แล้ว)
- [scraper/processing/match/match_products.py] — ใหม่: match `ingredient_master` (quality=ok 1706)
  ↔ Lotus+BigC products (7191)
  - **บทเรียน**: `token_set_ratio` อย่างเดียวให้ 1.00 กับทุกสินค้าที่ *เอ่ยถึง* ชื่อวัตถุดิบ
    (`ไข่ไก่`→`โอเด้งไข่ไก่`, `ฟักทอง`→`ซุปฟักทอง`) — lexical fuzzy เพดานต่ำ ต้องมี gate
  - **gates** (ต้องผ่านหมดก่อนนับ score): category bucket (keyword bucketer 7 กลุ่ม ฝั่ง ingredient +
    map product category → bucket + blocklist, FRESH↔CANNED/PROCESSED บล็อก) · head-noun anchor
    (token แรก merge `น้ำ/ผง/ใบ/ราก/...`, ต้องอยู่ 2 token แรกของ product core) · content-gate
    (ลอกแบรนด์ data-derived+retailer list + ขนาด → เหลือ content word เกิน ≤ 1) · guard ชื่อสั้น ≤4 ตัว
    ต้อง exact · block prefix `น้ำจิ้ม/ซอส/ผง/น้ำมัน X` · block equipment head (`ไม้ เตา พิมพ์`)
  - bug ที่เจอ+แก้: `_norm` ตัด "500 กรัม" ไม่หมด (regex `ก|...|กรัม` เจอ `ก` ก่อน) → เศษ `รัม`
    ปนทุก token → fix ด้วย longest-first + `(?![ก-๙])` lookahead
  - **ผล --full** (deterministic): auto ≥0.88 = **508 (30%)**, review 0.70–0.88 = **352 (21%)**,
    no-match = **846 (50%)**
    - no-match แยก 2 กลุ่ม (ตามที่เจ้าของสั่ง): **526 "ไม่มีสินค้าจริง"** (`น้ำเย็น น้ำร้อน เหล้าจีน
      น้ำสต็อก` prep-compound — ยอมรับ ไม่ต้องแก้) + **320 "gated out"** (มี SKU แต่ gate ตัด → Phase 2.4)
    - product coverage 1066 / 7191 (auto 875, review 191)
    - auto-tier precision spot-check 45 สุ่ม ≈ **88–90%** (แก้ 5/6 เคสผิดเดิม: ส้ม/แก้ว/หมูแดง/
      เมล็ดทานตะวัน/ไม้เสียบ → no-match, เนื้อวัว → ถูก; เหลือ `ปลาสลิด` ที่เป็นคำในแบรนด์ "ติ๋มปลาสลิด")
  - output `data/match/`: `ingredient_product_map.csv` (1066, product→ingredient 1:1),
    `ingredient_product_candidates.csv` (top-3 ทุกตัว ≥0.70), `ingredient_product_gated.csv` (320 → 2.4)
  - CLI: `--full` (เขียน CSV) / ไม่มี flag = sample report ก่อน/หลัง gates / `--sample N --seed`
- **ยังไม่ทำ**: Phase 2.3 (nutrition), 2.4 (review low-conf + gated pool), `--match` ใน main.py

### Phase 2 — category fallback (ฟีเจอร์ใหม่ ตัดสินใจ 2026-09-02)

- **ที่มา**: ingredient ที่ไม่มี exact product match (no-match 846 + review) — แทนที่จะปล่อยว่าง
  ให้ลิงก์ไปหน้า "เรียกดูตามหมวดหมู่" ของเว็บเราเอง (ไม่ใช่ URL BigC/Lotus/Aroifin/CalforLife)
- หน้า category browse **ยังไม่มีใน frontend** → Phase 2 เก็บแค่ `category_slug` ไม่ generate URL จริง
  (URL จริงไปทำ Phase 7 ตอนมีหน้าแล้ว)
- **Phase 2.4** จะออก `ingredient_resolution.csv` (1 แถว/canonical ingredient) มี:
  - `match_type` = `exact` (อยู่ใน `ingredient_product_map.csv`) | `category_fallback` (ไม่มี exact แต่มี
    bucket) | `none` (ไม่มีสินค้าจริง เช่น น้ำเย็น/น้ำร้อน/เหล้าจีน/น้ำสต็อก) — **แยกชัด ไม่ปนกับ 1066 exact**
    เพื่อให้ Phase 6 LLM ไม่พูดว่า match แล้วทั้งที่เดาหมวด
  - `fallback_category_slug` (slug เท่านั้น) จาก bucket → slug mapping (7 buckets → 6 slug + blank=none)
- **task ใหม่ใน PLAN.md**: 5.5 (backend `GET /api/categories` + `/api/categories/{slug}`),
  7.11 (frontend route `/category/:slug` + ลิงก์ใน reccommend)
- **confirm แล้ว (2026-09-02)**: 6 slugs ระดับ bucket (`meat-seafood`, `vegetables-fruits`, `dairy-eggs`,
  `rice-flour-noodles`, `seasonings-sauces`, `cooking-oil`; blank → `none`) — 1:1 derivable จาก
  product.category สำคัญกว่าความละเอียด; แตกทีหลังตอน Phase 7 มี frontend ทดสอบจริง

### Phase 2.4 — ingredient resolution + review file

- [scraper/processing/match/build_resolution.py] — ใหม่: อ่าน `ingredient_master.csv` +
  `ingredient_product_{map,gated,candidates}.csv` → 2 ไฟล์:
  - `ingredient_resolution.csv` — 1 แถว/canonical ingredient (1769): `match_type` =
    **`exact`** (มี row ใน map.csv, ชนะ product 1:1) / **`category_fallback`** (ไม่มี exact + bucket ไม่ว่าง
    → `fallback_category_slug`) / **`none`** (bucket ว่าง หรือ quality=review) ·
    `best_candidate_confidence` (lexical hit แรงสุดแม้แพ้ 1:1 — ให้ Phase 6 เห็น signal) ·
    `had_gated_candidate` + product/conf
  - `ingredient_product_review.csv` — 516 แถว (`review_reason` = low_confidence 191 [tier=review จาก map] +
    gated_out 325 [gate ตัด — คนตัดสินว่าใช่จริงไหม])
  - **ผล**: exact **506 (29%)** / category_fallback **928 (52%)** / none **335 (19%)**
    (none = 63 quality=review + 272 quality=ok: `น้ำเปล่า น้ำแข็ง น้ำร้อน เหล้าจีน น้ำสต็อก` ฯลฯ)
  - fallback by slug: vegetables-fruits 406 · meat-seafood 171 · seasonings-sauces 132 ·
    rice-flour-noodles 130 · dairy-eggs 85 · cooking-oil 4
- [scraper/processing/match/match_products.py] — เพิ่ม bucketer keyword (`เนย ขึ้นฉ่าย โซดา` + ผลไม้
  + `แปะก๊วย เผือก` + bare `น้ำมัน`→OIL + `โบโลน่า เลือด` MEAT) → none ลดจาก ~412 เหลือ 272 (quality=ok);
  re-run 2.2 --full deterministic (map เดิม 1066 → 1061 products หลังปรับ bucket)
- **หลักการ category-fallback** (ตามที่เจ้าของกำหนด): ไม่ generate URL จริง — เก็บแค่ slug; URL ไป Phase 7;
  ของที่ไม่มีขายจริง (น้ำเย็น/เหล้า/homemade) = `none` ไม่ต้องฝืนหา fallback
- **ยังไม่ทำ**: Phase 5.5 / 7.11 (category API + browse page)

### Phase 2.3 — PARKED (ตัดสินใจ 2026-09-02)

- **สืบข้อมูลแล้ว**: CalforLife `food_items.csv` (2449) มี `food_name_th` แค่ **184 (8%)** — ที่เหลือเป็น
  ชื่อ USDA อังกฤษล้วน (`Beef, round, bottom round, steak, separable lean and fat...`)
- crude substring: ingredient quality=ok (1706) ตรงกับ 184 ชื่อไทย ~103 ตัว; 184 เอียงไปเนื้อสัตว์
  (หมู 16, เนื้อวัว 14)
- Thai↔English fuzzy **ทำไม่ได้** (`กระเทียม` vs `garlic` = 0 overlap) → 92% ของ nutrition data เข้าไม่ถึง
  = ปัญหา **ข้อมูล** ไม่ใช่ algorithm
- **ทางเลือกที่พิจารณา** (เก็บไว้ไม่ต้องสืบใหม่): (A) Thai-name only reuse 2.2 gates → ~80–120 matches
  (~6%); (B) A + hand-curated Thai→USDA dict top ~60 → +~50; **(C) เลื่อน ← เลือก**
- **เหตุผลเลื่อน**: coverage ต่ำเพราะข้อมูล + ขึ้นกับ Phase 8.1 ว่าจะ resume scrape CalforLife ไหม
  (ถ้า scrape เพิ่ม สัดส่วน th/en เปลี่ยน → matching ต้องรื้อ) → ย้ายเป็น **Phase 8.1a** ใน PLAN.md

### Phase 2.5 — --match orchestration + Phase 2 done

- [scraper/main.py] — เพิ่ม `--match` → chain `build_ingredient_master` → `match_products --full` →
  `build_resolution` (ผ่าน `run_match()`); ไม่รวม nutrition (2.3 parked). ทดสอบแล้ว deterministic,
  ไม่ dirty git tree
- **Phase 2 เสร็จ** (2.1 ✅ / 2.2 ✅ / 2.4 ✅ / 2.5 ✅ / 2.3 ⏸ parked → 8.1a) — output ทั้งหมดใน
  `scraper/data/match/` พร้อมให้ Phase 3 DB loader ใช้ต่อ (ยังไม่แตะ DB)

### Phase 4.0 — schema verify + apply V1/V2 (2026-09-02)

- `docker compose up -d postgres` — postgres **16.15-alpine**, volume
  `special_problem-add-agent-planning_mealrec_pgdata` **สร้างใหม่** (ไม่เคยมี) → DB `mealrec` ว่างเปล่า
- **ไม่มี schema drift** — DB ไม่เคยถูกรันใส่ (ไม่มี `flyway_schema_history`, ไม่มีตาราง) →
  ความกังวลเรื่อง `ddl-auto=update` เดิม N/A กับ DB instance นี้
- **config conflict ยืนยัน** (ยังไม่แก้ — รอ Phase 4.1): `application.properties` (`ddl-auto=update`,
  `spring.datasource.url=${DB_URL}` env) ชนะ precedence เหนือ `application.yml` (`ddl-auto: validate`,
  datasource hardcode, flyway config)
- **apply V1+V2 ผ่าน Flyway CLI** (`flyway/flyway:10` docker, mount `backend/.../db/migration`,
  `-baselineOnMigrate=true -baselineVersion=0`) → สำเร็จทั้ง 2 migration
  - **12 ตาราง** + `flyway_schema_history` (V1, V2 success=t; ไม่มี baseline row เพราะ schema ว่าง)
  - `\d recipe_ingredient`: `position INT NOT NULL DEFAULT 1` เพิ่มแล้ว, constraint เดิม
    `recipe_ingredient_menu_id_ingredient_id_key` ถูก DROP, ใหม่ = **`uq_recipe_ingredient_position`
    UNIQUE (menu_id, ingredient_id, position)** ✓ (V2 caveat assumption ถูกต้อง)
- schema = clean baseline ที่ v2, Docker ค้างไว้ (Phase 3 ใช้ต่อ) — **ยังไม่ authorize Phase 3.3 loader**

### Phase 3 — DB loading pipeline (2026-09-02)

- **P4 resolved**: Python loader (`scraper/processing/load/`) — ไม่รอ backend; schema เป็น contract
- [backend/.../db/migration/V3__recipe_step_and_quantity_text.sql] — ใหม่, apply ผ่าน Flyway CLI (schema v3):
  ตาราง `recipe_step` (id, **`menu_id`** FK→recipe(menu_id) ON DELETE CASCADE, step_number, instruction,
  UNIQUE(menu_id, step_number)) + `ALTER recipe_ingredient ADD quantity_text VARCHAR(200)`
  - ใช้ `menu_id` ไม่ใช่ `recipe_id` — ให้ตรงกับ recipe_ingredient/user_activity_log/user_meal_log
- [scraper/processing/load/quantity.py] — `parse_quantity("1,000 กรัม")` → `(Decimal, unit)`; รองรับ
  fraction (`1/2`, `⅓`), mixed (`1 1/2`, `2+½`), Thai digit, comma; reject range (`4-5`) / "ตามชอบ" → `(None, None)`
- [scraper/processing/load/db_loader.py] — loader, dry-run = default (INSERT ใน 1 txn แล้ว ROLLBACK):
  - โหลดตามลำดับ FK; `ingredient_master` RETURNING → `name→uuid` → `im_hash→uuid`; `recipe` RETURNING →
    `recipe_hash→uuid`; `recipe_ingredient` rewrite ผ่าน `ingredient_alias.csv` (raw `ing_*` → canonical `im_*`)
  - `recipe.state='published'` / `quality=data_status` / `recipe_type=NULL` / `instructions=NULL` (→ recipe_step)
  - `product` link ingredient ผ่าน `ingredient_product_map.csv` (product_key → im_hash → uuid), ไม่ link = NULL
  - first-load guard: abort ถ้าตารางเป้าหมายไม่ว่าง (เว้น `--allow-nonempty`)
  - report: row count เทียบ CSV, FK orphan check, quantity parse sample
- [scraper/requirements.txt] — +`psycopg2-binary`
- **dry-run ผ่านสะอาด**: ทุกตาราง insert = CSV เป๊ะ (im 1769 / recipe 711 / recipe_step 4311 /
  recipe_ingredient 6338 [skip 0, dup 0] / food_item 2449 / food_nutrition_serving 6562 [orphan 0] /
  product 7191 [linked 1061]); **FK orphan 0 ทุกจุด**; quantity: 4641 parsed / 1697 ว่าง / **0 parse-fail**
  (aroifin quantity_text สะอาด — range/"ตามชอบ" อยู่ในชื่อ ถูกจัดการที่ Phase 1/2.1 แล้ว)
- **`--commit` แล้ว (2026-09-02)** — row count จริงใน DB = dry-run เป๊ะ (im 1769 / recipe 711 /
  recipe_step 4311 / recipe_ingredient 6338 / food_item 2449 / food_nutrition_serving 6562 /
  product 7191 [linked 1061] / ingredient_food_mapping 0)
  - sample JOIN ตรวจแล้ว: (1) 1 เมนู + 12 ingredient (canonical name + quantity/unit/quantity_text) +
    6 steps ครบถูกต้อง (2) **V2 ทำงาน** — `เกลือ` position {2,3} qtext `{"2 ช้อนโต๊ะ","1 ช้อนโต๊ะ"}`
    ในเมนูเดียว (3) `หมูบด` → 3 Lotus products ผ่าน `product.ingredient_id` (4) `แอปเปิ้ล,ฟูจิ` → 5 serving
    rows (calories/protein/sodium ครบ)
  - **Phase 3 เสร็จ** — DB `mealrec` มีข้อมูล recipe/ingredient/product/nutrition พร้อมให้ Phase 4/5 ใช้

### Phase 4.1 — ยุบ config + JDK guard (2026-09-02)

- **JDK**: เครื่องมี jdk-21/24/26; `JAVA_HOME` default = **jdk-26** ซึ่ง **Lombok annotation processor พัง**
  (พึ่ง `com.sun.tools.javac` internals ที่เปลี่ยนใน JDK 24+). ทุก `./mvnw` ต้อง prefix
  `JAVA_HOME="C:/Program Files/Java/jdk-21"` — บันทึกใน **AGENTS.md §5** (ไม่ใช่แค่ log นี้)
- [backend/pom.xml] — เพิ่ม `maven-enforcer-plugin` execution `enforce-build-jdk`:
  `requireJavaVersion [17,24)` → build ด้วย JDK 24+ = **BUILD FAILURE** ทันทีพร้อมข้อความบอกให้ตั้ง JAVA_HOME
  (ทดสอบแล้ว: JDK 21 pass, JDK 26 fail); bytecode target ยังเป็น release 17 ตามเดิม (`java.version=17`)
- [backend/src/main/resources/application.properties] — **ลบทิ้ง** (`git rm`) — เดิมชนะ precedence เหนือ
  yml ทำให้ `ddl-auto=update` + `${DB_URL}` (ไม่มี default → start ไม่ขึ้น) มีผลจริง
- [backend/src/main/resources/application.yml] — เขียนใหม่ รวมทุก key:
  - `datasource.url/username/password` = `${DB_URL:jdbc:postgresql://localhost:5432/mealrec}` /
    `${DB_USERNAME:mealrec_user}` / `${DB_PASSWORD:mealrec_pass}` — ทำงานทันทีกับ docker local, override
    ผ่าน `.env` ได้ (ชื่อ var ตรง `.env.example`)
  - `jpa.hibernate.ddl-auto: validate` (ยืนยัน — ไม่มี `update` หลงเหลือที่ไหนแล้ว)
  - `jwt.secret: ${JWT_SECRET}` — **ไม่มี default** บังคับมาจาก `.env` (ใช้ Phase 4.5)
  - ตัด `hibernate.dialect` (Hibernate auto-detect PostgreSQL) · flyway config เดิม · `server.port: 8080`
- `./mvnw -B -ntp -DskipTests compile` (JDK 21) → **BUILD SUCCESS** (3 source files, release 17)
- **ยังไม่รัน `spring-boot:run`** — รอ 4.2 (.env) + 4.3 (User.java) เสร็จก่อน

### Phase 4.2 — .env + .env.example (2026-09-02)

- [backend/.env.example] — ใหม่ (commit): template `DB_URL`/`DB_USERNAME`/`DB_PASSWORD` (ค่า docker local)
  + `JWT_SECRET` (placeholder + วิธีสร้าง)
- [backend/.env] — ใหม่ (**gitignore** ผ่าน `backend/.gitignore:36` `.env`): ค่าจริงสำหรับ dev,
  `JWT_SECRET` = base64 48-byte random (`secrets.token_bytes(48)`)
- spring-dotenv (มีใน pom แล้ว) โหลด `backend/.env` เข้า Spring Environment ตอนรัน `./mvnw` จาก `backend/`
  → `application.yml` `${JWT_SECRET}` (ไม่มี default) resolve ได้
- **ยังไม่รัน `spring-boot:run`** — รอ 4.3 (User.java) เพราะ `ddl-auto=validate` จะ fail กับ entity เดิม

### Phase 4.3 — User.java ตรง schema (2026-09-02)

- [backend/.../domain/user/User.java] — ลบ field `preferences` (jsonb) — ตาราง `users` (V1) **ไม่มี**
  column นี้ (ความชอบด้าน recommendation อยู่ตาราง `user_preference` แยก) → เดิมทำให้ `ddl-auto=validate` fail
  - เพิ่ม `@Getter @Setter` (Lombok) — เดิมมีแต่ comment `// getters / setters` ไม่มีจริง
  - field อื่นตรง `\d users` อยู่แล้ว (id uuid, email unique, password_hash, display_name, age, gender,
    height_cm/weight_kg numeric(5,2), activity_level, diet_goal, diet_type, allergies jsonb,
    created_at/updated_at timestamptz + `@PrePersist`/`@PreUpdate`)
- `./mvnw -DskipTests compile` (JDK 21) → BUILD SUCCESS
- **4.1 + 4.3 เสร็จทั้งคู่** → พร้อมทดสอบ `./mvnw spring-boot:run` ครั้งแรก (verify Flyway v3 no-op +
  `ddl-auto=validate` ผ่าน) — รอ confirm

### Phase 4.1+4.3 verify — `./mvnw spring-boot:run` ครั้งแรก (2026-09-02)

รัน `JAVA_HOME=jdk-21 ./mvnw -B -ntp spring-boot:run` (background) → เห็นครบทุกข้อแล้ว stop ทันที:
1. ✅ start สำเร็จ = spring-dotenv โหลด `backend/.env` → `${JWT_SECRET}` (no default) resolve ได้
2. ✅ `HikariPool-1 - Added connection ... PgConnection` → ต่อ `jdbc:postgresql://localhost:5432/mealrec` (PG 16.15)
3. ✅ Flyway: `Successfully validated 3 migrations` — **ไม่มี "Migrating schema"** = V1/V2/V3 apply แล้ว
   checksum ตรง ไม่มี migration ค้าง
4. ✅ Hibernate ORM 6.6.26 + `ddl-auto=validate` — **ไม่มี Schema-validation error / exception** →
   `User` entity ตรงตาราง `users` (fix `preferences` ได้ผล; มี entity เดียวตอนนี้)
5. ✅ `Tomcat started on port 8080` → `Started BackendApplication in 4.126 seconds`
- stop: TaskStop + `taskkill` forked java (pid 4556) — port 8080 ว่าง
- **Phase 4.0–4.3 เสร็จ** — backend boot สะอาด, config conflict หมด, schema ↔ entity ตรง

### Phase 4.4 — domain + repository ครบ 12 ตาราง (2026-09-02)

- [backend/.../domain/] — 11 entity ใหม่ (+ User เดิม):
  - `user/RefreshToken` (@ManyToOne LAZY → User), `user/UserPreference` (@ManyToOne LAZY → User
    + user_id unique; 4 jsonb = JsonNode; @PrePersist/@PreUpdate)
  - `recipe/Recipe` (tags jsonb, instructions text — ขั้นตอนจริงอยู่ RecipeStep), `recipe/RecipeStep`
    + `recipe/RecipeIngredient` (@ManyToOne LAZY → Recipe / IngredientMaster; position, quantity_text)
  - `ingredient/IngredientMaster` (name unique 150)
  - `nutrition/FoodItem` (**PK = `@Id String foodSlug`** ไม่ generate), `nutrition/FoodNutritionServing`
    (@ManyToOne → FoodItem; 21 คอลัมน์โภชนาการ BigDecimal precision 8,2 / 6,2 dv / 10,3 serving_value),
    `nutrition/IngredientFoodMapping` (@ManyToOne → IngredientMaster + FoodItem)
  - `product/Product` — `ingredient_id` = **raw UUID nullable** (ตาม design เจ้าของ ไม่ใช่ @ManyToOne)
  - `activity/UserActivityLog` + `activity/UserMealLog` — `user_id`/`menu_id` = **raw UUID** (write-heavy)
  - pattern: `@GeneratedValue` UUID PK · Lombok `@Getter @Setter @NoArgsConstructor` · timestamps
    DB-default = `@Column(insertable=false, updatable=false)` · jsonb = `@Type(JsonType.class)` + JsonNode
- [backend/.../repository/] — 12 `JpaRepository` (+ UserRepository เดิม); finder: `findByName`,
  `findByIngredientId`, `findByUserId`, `findByTokenHash`, `findByRecipeMenuIdOrderByPosition/StepNumber`,
  `findByFoodItemFoodSlugOrderByServingIndex`, `findByUserIdOrderByCreatedAtDesc/ConsumedDateDesc`
- **verify** `./mvnw spring-boot:run` (JDK 21): compile 27 files OK → **`ddl-auto=validate` ผ่านทั้ง 12 entity**
  (ไม่มี Schema-validation error), Spring Data derive query method ครบ (ไม่มี PropertyReferenceException),
  Flyway 3 migrations validated ไม่มีค้าง, `Started BackendApplication in 3.8s` → stop
  → **ไม่เจอ mismatch เพิ่มนอกจาก User.preferences ที่แก้ไปแล้ว 4.3**

### Phase 4.5 + 4.6 — JWT infra + Auth API (2026-09-02)

- [backend/pom.xml] — +jjwt 0.12.6 (jjwt-api compile, jjwt-impl/jjwt-jackson runtime)
- [backend/.../application.yml] — `jwt.access-token-ttl: 900` / `jwt.refresh-token-ttl: 1209600` (วินาที);
  exclude `UserDetailsServiceAutoConfiguration` (ไม่งั้น log "generated security password" ทุก start)
- **4.5 JWT infra**:
  - `config/JwtProperties` (@ConfigurationProperties record `jwt.*`)
  - `security/JwtService` — access token = JWT HS-signed (`Keys.hmacShaKeyFor(base64-decode(secret))`,
    jjwt เลือก HS384 จาก key 48 bytes), claim `sub`/`email`/`typ=access`; `parseAccessToken` verify + เช็ค typ
  - `security/AuthPrincipal` (record userId+email) — principal ใน SecurityContext, สร้างจาก claim ล้วน
  - `security/JwtAuthenticationFilter` (OncePerRequestFilter, **ไม่มี @Component**) — Bearer → parse →
    `SecurityContextHolder.createEmptyContext()`+`setContext()`; parse fail = anonymous
  - `service/auth/RefreshTokenService` — issue (random 32B → SHA-256 hash ลง `refresh_tokens`),
    rotate (revoke เก่า + คืน userId), revoke (logout, idempotent)
  - `config/SecurityConfig` — stateless, csrf off, permitAll `/api/auth/**` + `/actuator/health` + `/error`,
    JSON 401/403 handler, BCrypt(12), `@EnableMethodSecurity`, สร้าง JwtAuthenticationFilter เอง
  - **gotcha ที่ debug เจอ**: filter authenticate สำเร็จ (เห็นใน log) แต่ request ยัง 401 → สาเหตุ:
    (a) `@Component` filter โดน auto-register เป็น servlet filter รันก่อน `SecurityContextHolderFilter`
    (b) SS6 ต้องใช้ `createEmptyContext()+setContext()` ไม่ใช่ `getContext().setAuthentication()`
    (c) 404 บน path ที่ต้อง auth → forward `/error` ซึ่งไม่ permit → กลายเป็น 401 บัง 404 จริง
- **4.6 Auth API** (`api/auth/AuthController` + dto records + `service/auth/AuthService` + `exception/`):
  - `POST /api/auth/register` — email (lowercase+trim), bcrypt, **auto-login** → 201 + TokenResponse
  - `POST /api/auth/login` — findByEmail + `passwordEncoder.matches` (ไม่ผ่าน AuthenticationManager)
  - `POST /api/auth/refresh` — `refreshTokenService.rotate` → access+refresh ใหม่
  - `POST /api/auth/logout` — revoke → 204
  - `exception/GlobalExceptionHandler` (@RestControllerAdvice) — `{error, message, timestamp}`:
    validation 400 / EmailAlreadyExists 409 / InvalidCredentials 401 / InvalidRefreshToken 401
  - **verify loop จริง (curl, ไม่ใช่แค่ compile)**: register 201 → whoami+token 404 (auth ผ่าน) /
    whoami no-token 401 → login 200 → refresh 200 (rotate) → old-refresh 401 → new-access 404 →
    logout 204 → refresh-after-logout 401 → dup-register 409 → wrong-pw 401 → validation 400 — **ผ่านหมด**
  - DB: `refresh_tokens` — register/login/rotate สร้าง row ใหม่, rotate+logout ตั้ง `revoked=t` ถูกต้อง
- **หมายเหตุ**: DB dev มี test user ~8 คน (จาก debug run) — เป็น dev instance, เคลียร์ทีหลังได้

### PLAN เพิ่ม scope ใหม่ (ตัดสินใจ 2026-09-02 — ยังไม่เขียนโค้ด, รอ confirm design)

- **4.10 API docs (springdoc/Swagger)** — dep `springdoc-openapi-starter-webmvc-ui:2.8.9`; permitAll
  `/swagger-ui/**` + `/v3/api-docs/**`; `@SecurityScheme bearerAuth` global + `@Operation(security={})`
  บน endpoint public; **dev-only** ผ่าน profile `dev` (`application-dev.yml` + `SPRING_PROFILES_ACTIVE`).
  **ทำก่อน** endpoint อื่นเพื่อใช้ verify
- **4.11 Profile API + BMI** — ⚠️ **ไม่ต้อง V4**: `users` มี `height_cm`/`weight_kg` แล้ว (V1).
  BMI คำนวณ on-the-fly, เกณฑ์เอเชีย (<18.5/18.5-22.9/23-24.9/≥25), disclaimer 1 บรรทัด.
  `GET/PATCH /api/profile/me` (bmi ฝังใน response). open question: เอา BMI ปรับ recommendation ไหม
  (A display-only เสนอ / B feed-in — รอ nutrition data)
- **5.1 budget filter** — spec เพิ่ม open question: ~50% ingredient ไม่มี exact match → คิดราคาเมนูไม่ครบ;
  ตัวเลือก (a) partial+disclosure / (b) coverage threshold / (c) bucket-proxy price / (d) hybrid — ยังไม่ตัดสิน
- **5.5** — `GET /api/categories` ย้ายนิยามไป 5.6 (endpoint เดียว), fix 7→6 buckets
- **5.6 Browse/Search API (public)** — recipes/ingredients/tags/categories; pagination `PageResponse<T>`
  (page/size, max 100); search = ILIKE; tags filter = jsonb `@>` native query; summary vs detail DTO
- **3.7** (prerequisite ของ 5.6) — `db_loader.py --update-categories` backfill `ingredient_master.category`
  จาก `ingredient_resolution.csv` bucket (ตอนนี้ blank ทั้ง 1769)

### Phase 3.7 — backfill ingredient_master.category (2026-09-02)

- [scraper/processing/load/db_loader.py] — เพิ่ม `--update-categories` mode (แยกจาก load ปกติ):
  `execute_batch UPDATE ingredient_master SET category=%s WHERE id=%s::uuid` จาก
  `ingredient_resolution.csv` (match ด้วย `name` UNIQUE — csv มีทั้ง hash และ name); bucket ว่าง → NULL
- `--commit`: **1769 rows** (1371 มี bucket / 398 NULL = quality=review + uncategorized / 0 unmatched);
  idempotent (re-run = ผลเดิม). distribution: PRODUCE 487 / MEAT 315 / SEASONING 253 / DRY_STAPLE 193 /
  DAIRY_EGG 112 / OIL 11 / null 398
- prerequisite ของ 5.6 `GET /api/ingredients?category=MEAT` เสร็จแล้ว

### Phase 4.10 — Swagger / OpenAPI (2026-09-02)

- [backend/pom.xml] — +`springdoc-openapi-starter-webmvc-ui:2.8.9` (pin — Boot parent ไม่ manage)
- [backend/.../config/OpenApiConfig.java] — ใหม่: `@OpenAPIDefinition` (title "Meal Recommendation API" v1,
  `security = @SecurityRequirement("bearerAuth")` **global** → ทุก endpoint ขึ้นแม่กุญแจ default) +
  `@SecurityScheme(name="bearerAuth", HTTP bearer JWT)`
- [backend/.../config/SecurityConfig.java] — permitAll `/swagger-ui.html`, `/swagger-ui/**`, `/v3/api-docs/**`
- [backend/.../api/auth/AuthController.java] — `@Tag(name="Auth")` + **`@SecurityRequirements`** ที่ class
  (ล้าง global lock — `@Operation` วาง class ไม่ได้, class-level = `@SecurityRequirements` เท่านั้น)
- **verify (curl)**: `/v3/api-docs` 200 — `securitySchemes: [bearerAuth]`, global `security: [{bearerAuth:[]}]`,
  `/api/auth/*` → `security: []` (public, ไม่มี lock), tags `[Auth]`; `/swagger-ui/index.html` 200; auth loop ยัง OK
- **เปิดตลอด** (ไม่ทำ dev-profile — school project ตามที่เจ้าของเลือก)

### Phase 4.11 — Profile API + BMI (2026-09-02)

- **ไม่ทำ V4** — `users` (V1) มี `height_cm`/`weight_kg` NUMERIC(5,2) + `User.java` map แล้ว → ใช้ของเดิม
- [backend/.../service/profile/BmiCategory.java] — enum UNDERWEIGHT/NORMAL/OVERWEIGHT/OBESE + `classify()`
  เกณฑ์ **WHO Asia-Pacific** (`<18.5`/`<23`/`<25`/`≥25` — comment ชัดว่าไม่ใช่สากล) + `labelTh`
- [backend/.../api/profile/dto/BmiInfo.java] — `from(heightCm, weightKg)` คำนวณสด (BigDecimal HALF_UP
  ปัด 1 ตำแหน่ง), null ถ้าข้อมูลไม่ครบ/≤0; มี disclaimer 1 บรรทัด
- [backend/.../api/profile/dto/{ProfileResponse,UpdateProfileRequest}.java] — record; UpdateProfile
  ทุก field optional (`@DecimalMin/Max` h/w, `@Min/Max` age), ไม่มี email/password
- [backend/.../service/profile/ProfileService.java] — `get(userId)` / `update(userId, req)` (PATCH:
  non-null = set), คำนวณ BMI ใน `toResponse`
- [backend/.../api/profile/ProfileController.java] — `GET`/`PATCH /api/profile/me`, `@Tag(Profile)`,
  userId จาก `@AuthenticationPrincipal AuthPrincipal`; inherit global bearerAuth lock (ต้อง auth)
- **verify (curl)**: no-token 401 · GET (email set, อื่น null, bmi null) · PATCH h170/w65 → **bmi 22.5
  NORMAL**, displayName/age/allergies=["shrimp"] set · GET ซ้ำ = persist ใน `users` · w90 → **31.1 OBESE** ·
  w45 → **15.6 UNDERWEIGHT** · h10 → 400 · Thai UTF-8 ถูก (disclaimer/labelTh ตรง expected) · Swagger OK

### Phase 5.6 — Browse / Search API (public, read-only) (2026-09-02)

- [api/common/] — `PageResponse<T>` `{content,page,size,totalElements,totalPages,hasNext}` +
  `PageRequests.of()` (default 20, clamp ≤100)
- [api/browse/CategoryBucket.java] — 6 buckets (code/slug/labelTh) + `PRODUCT_CATEGORY` map
  (`product.category` ดิบ → bucket, port จาก match_products.py) + `fromCode/fromSlug`
- [repository/] — native `@Query` เพิ่มใน RecipeRepository (`browse` search+tags, `findDistinctTags`),
  IngredientMasterRepository (`browse` search+category, `countByCategory`), ProductRepository
  (`browseByIngredient` price filter, `countByCategory`); ทุก param `CAST(:x AS type)` กัน type-inference
- [service/browse/] — RecipeQueryService (tags CSV → `["a","b"]` jsonb + `{"a","b"}` text[]),
  IngredientQueryService (validate category → 400), MetadataService (tags + 6 CategoryDto)
- [api/browse/] — RecipeBrowseController / IngredientBrowseController / MetadataController — GET only,
  `@SecurityRequirements` (Swagger no lock) + `@Tag`
- [exception/] — `NotFoundException` → 404, `IllegalArgumentException` → 400
- [config/SecurityConfig] — permitAll GET `/api/recipes/**` `/api/ingredients/**` `/api/tags` `/api/categories/**`
- **`GET /api/categories` serve 2 use case จริง** (verify): browse filter (5.6) ใช้ code + counts;
  category-fallback link (5.5, `ingredient_resolution.fallback_category_slug`) ใช้ slug + labelTh
- **verify (curl, URL-encoded param)**: recipes 711 · clamp size 500→100 · page 9999→empty · search
  `กะเพรา` → 10 · **tags AND** `เมนูไก่`(76)+`อาหารจานเดียว`(103) → **AND 14 / OR 165** (พิสูจน์ AND ไม่ใช่ OR) ·
  recipe/{id} 15 ingredients + 9 steps, bad id 404 · `?category=MEAT` → 315 (= 3.7 backfill), BOGUS → 400 ·
  `หมูบด` → 3 products, `minPrice=50&maxPrice=100` → 1 (69฿), `maxPrice=50` → 1 (45฿), bad id 404 ·
  `/api/categories` 6 buckets ครบ (MEAT ing 315/prod 1402, PRODUCE 487/447, ...) · Swagger 5 tags,
  browse `security: []`
- **note**: ILIKE search ต้องส่ง param URL-encoded (Angular HttpClient ทำเอง); raw Thai bytes ใน URL =
  Tomcat decode เป็น latin1 → ไม่ match — ไม่ใช่ bug ของ endpoint

## 2026-10-02
- [backend startup / local env] — แก้ backend start ไม่ขึ้น (Flyway `28P01 password authentication failed for user "mealrec_user"`)
  - **สาเหตุ**: เครื่องนี้มี native Windows **PostgreSQL 18** (service `postgresql-x64-18`, Automatic) listen `0.0.0.0/[::]:5432`
    ซ้อนกับ docker `mealrec-postgres` ที่ map 5432 → Windows ส่ง connection `localhost:5432` ไปที่ PG18 ซึ่ง **ไม่มี role
    `mealrec_user`** (ยืนยันจาก log PG18: `Role "mealrec_user" does not exist`). config/password ถูกต้องทั้งหมด
    (src = target/classes, `.env` ตรงกับ docker-compose, ไม่มี env var/IDE config/DataSource bean override)
  - **แก้แบบ local-only (ไม่แตะไฟล์ที่ commit)**: สร้าง `docker-compose.override.yml` (`ports: !override "5433:5432"`,
    exclude ผ่าน `.git/info/exclude`) + `backend/.env` `DB_URL` → `localhost:5433`; recreate container (volume เดิม)
  - verify: `mvnw clean` + `spring-boot:run` → Flyway validate 3 migrations, up to date, Started BackendApplication
  - หมายเหตุ: `db_loader.py` default DSN ยังเป็น 5432 → บนเครื่องนี้ต้องตั้ง `MEALREC_DSN=...@localhost:5433/mealrec`;
    JDK 21 จริงอยู่ที่ `C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot` (= JAVA_HOME default แล้ว) ไม่ใช่ path ใน AGENTS.md §5

### Register (username) — backend + หน้า Register ตาม mockup (2026-10-02)

- **ตัดสินใจ (เจ้าของ)**: mockup ไม่มีช่อง email → V4 เพิ่ม `username` + ทำ `email` nullable (คง column + UNIQUE ไว้
  สำหรับ forgot-password อนาคต — ตอนนี้ยังไม่มี flow นี้ทั้ง backend/frontend, ลิงก์ `/forgot-password` ยังไม่มี route);
  login เปลี่ยนเป็น username ด้วย (ไม่งั้นสมัครแล้ว login ไม่ได้)
- [db/migration/V4__users_username.sql] — `users.username VARCHAR(50) NOT NULL` (backfill จากหน้า @ ของ email, ชนต่อ `_n`),
  `ux_users_username_lower` unique index บน `lower(username)`, `email DROP NOT NULL`. apply แล้ว (devtools restart)
- [domain/user/User, repository/UserRepository] — field `username`; `findByUsernameIgnoreCase` / `existsByUsernameIgnoreCase`
- [api/auth/dto/RegisterRequest] — `{username, password, confirmPassword}` + ข้อความไทย (@NotBlank, @Size 4–50 / ≥8, ห้ามช่องว่าง),
  `toString` mask password; [api/auth/validation/PasswordsMatch(+Validator)] — class-level ผูก violation กับ field `confirmPassword`
- [api/auth/dto/LoginRequest] — `username` (`@JsonAlias("email")`); มี "@" ลองหาเป็น email ด้วย (user เก่า)
- [api/auth/dto/TokenResponse] — + `user {id, username, email, displayName}` (register/login/refresh รูปแบบเดียวกัน, ไม่มี hash)
- [service/auth/AuthService] — register เช็คซ้ำแบบ ignore-case + `saveAndFlush` จับ `DataIntegrityViolationException` (race) → 409
- [exception/] — `UsernameAlreadyExistsException` → 409 `USERNAME_ALREADY_EXISTS`; `ErrorResponse` + `fieldErrors` (NON_NULL);
  handler 400 ส่ง error รายช่อง (NotBlank ชนะข้อความอื่นของช่องเดียวกัน)
- CORS: ไม่ต้องเพิ่ม — dev ใช้ `frontend/proxy.conf.json` (`/api` → :8080, same-origin); `/api/auth/**` permitAll อยู่แล้ว
- [frontend/auth.service.ts] — `register()`, `saveSession(res, remember)` (จำฉัน → localStorage, ไม่ติ๊ก → sessionStorage),
  `getToken/isLoggedIn` อ่านทั้งสองที่, `getUser()`, เก็บ refresh token; ลบ `saveToken` (เดิม)
- [frontend/login.component.ts] — 1 บรรทัด: `saveSession(res, this.remember)` (เดิมอ่าน `res.token` ซึ่ง backend ไม่มี)
- [frontend/pages/homes/register/*] — modal ตาม mockup (ซ้ายครีม + รูป `food-types/clean.jpg` + กรอบ Smart Pick, ขวา maroon),
  validate หลัง submit แรกแล้ว live (ไม่ validate ตอน blur → X/ลิงก์คลิกเดียว), error `@if` ไม่จองที่, loading+disable,
  สำเร็จ → /home; mobile ≤760px ซ่อนรูป
- **verify**: curl 201/409(case-insens)/400 รายช่อง/login 200/401 · DB hash `$2a$` len 60 · `ng build` ผ่าน (warning budget CSS)
  · Playwright 16/16 (error ดันช่องลง, คลิกเดียวออก X/เข้าสู่ระบบ, loading + กดซ้ำส่ง 1 request, 409 ใต้ช่อง,
  session vs local storage, navbar เป็น Profile, mobile ไม่มี horizontal scroll)
- note: test users ที่สร้างไว้ในDB: `testuser_*`, `uitest_*` (ลบได้); ยังไม่มี HTTP interceptor แนบ Bearer token

### Auth ครบชุด: Register / Login / Validation / Forgot Password (OTP) / Remember Me (2026-10-02)

- **Migrations ใหม่** (V4 apply ไปแล้วรอบก่อน → แก้ไม่ได้ จึงทำกฎ backfill ใหม่เป็น V5):
  - `V5__normalize_usernames.sql` — username ที่ไม่ตรง `^[A-Za-z0-9]{4,20}$`: ตัดอักขระอื่นทิ้ง, สั้นกว่า 4 เติม 0,
    ว่าง → `user`, ซ้ำ (ไม่สนตัวพิมพ์) ต่อเลข john→john2→john3 (เช็คชนทีละแถว ไม่ชน unique index); column → VARCHAR(20)
  - `V6__refresh_token_remember_me.sql` — `refresh_tokens.remember_me`
  - `V7__password_reset_otp.sql` — `password_reset_otp` (email, user_id nullable, otp_hash BCrypt, expires/attempts/consumed),
    `password_reset_token` (token_hash SHA-256 unique, used_at) + index, `idx_users_email_lower`
  - หมายเหตุ: VS Code Java auto-build + devtools ของ backend ที่รันค้างอยู่ apply migration ทันทีที่ save ไฟล์ —
    ต้องเขียน migration ให้เสร็จในครั้งเดียว
- **Validation (C)**: `api/auth/validation/CredentialRules` (นับตัวอักษร ไม่ใช้ regex ยาว) + `@ValidUsername(allowEmail)`,
  `@ValidPassword`, `@PasswordsMatch` (generic ผ่าน `PasswordConfirmation`); password 9 ตัว = เล็ก1/ใหญ่1/พิเศษ1/เลข6,
  ห้าม trim; username trim ใน compact constructor; Login ไม่บังคับกฎ 9 ตัว. frontend สำเนาที่ `auth.validators.ts` (ข้อความตรงกัน)
- **Login (B)**: username หรืออีเมล (มี @); ผิด = 401 "username หรือรหัสผ่านไม่ถูกต้อง" + เทียบ BCrypt กับ hash หลอกเมื่อไม่พบ user (timing)
- **Remember Me (E)**: `rememberMe` ใน Login/Register → refresh token 30 วัน (`jwt.refresh-token-ttl-remember`) vs 14 วันเดิม,
  rotate คงค่าเดิม; frontend localStorage vs sessionStorage, logout = revoke + ล้างทั้งสองที่
- **Forgot Password (D)**: `PasswordResetService` + `POST /api/auth/{forgot-password, verify-otp, reset-password}`;
  OTP SecureRandom 6 หลัก, หมดอายุ 5 นาที, ใช้ครั้งเดียว, ขอใหม่ = เก่าใช้ไม่ได้, ผิด 5 ครั้งต้องขอใหม่ (`noRollbackFor` นับครั้ง,
  PESSIMISTIC_WRITE), cooldown 60 วิ + 5 ครั้ง/ชม. ต่ออีเมล → 429 + Retry-After (ใช้กับอีเมลที่ไม่มีในระบบด้วย = เดาไม่ได้),
  advisory lock ต่ออีเมล; ตอบข้อความเดียวกันเสมอ; อีเมลส่ง async หลัง commit (`OtpMailService`, ไม่ log OTP);
  reset token 10 นาที ใช้ครั้งเดียว; reset สำเร็จ → token/OTP ทั้งหมดของ user ใช้ไม่ได้ + revoke refresh token ทุกเครื่อง;
  รหัสใหม่ซ้ำเดิม → 400 ช่อง newPassword
- **ErrorResponse** + `retryAfterSeconds`; handler ใหม่ OTP_*/RESET_TOKEN_INVALID/SAME_PASSWORD/TOO_MANY_REQUESTS
- **Config**: `spring-boot-starter-mail`; `spring.mail.*` จาก env (default localhost:1025 = Mailpit), `app.password-reset.*`,
  `app.mail.from`; `.env.example` + ตัวอย่าง Gmail App Password; **`spring.mvc.log-resolved-exception: false`**
  (devtools เปิดไว้ → เดิม log "rejected value [รหัสผ่าน]" ของ validation error)
- **Frontend**: `shared/auth-modal` (โครง modal + ปุ่ม X + Esc), `shared/auth-form.css` (global, import ใน styles.css),
  `auth.interceptor.ts` (Bearer + 401 → refresh 1 ครั้ง (share in-flight) → retry, refresh พัง → ล้าง session),
  `auth.service.ts` (forgot/verify/reset/refreshSession/logout revoke/toFormError), Login เปลี่ยนเป็นดีไซน์เดียวกับ Register
  (+ "ลืมรหัสผ่าน?", flash "เปลี่ยนรหัสผ่านสำเร็จ"), `pages/homes/forgot-password/` 3 ขั้น (OTP 6 ช่อง: auto-advance,
  backspace, paste, ตัวเลขเท่านั้น, countdown ส่งซ้ำ; ตาแสดง/ซ่อนรหัส) + route `/forgot-password`
- **verify**: `mvnw test` 55/55 (CredentialRulesTest 46, AuthRequestValidationTest 8, context 1) · API 49/49 บน :8081 + Mailpit
  (สมัคร/ซ้ำ/กฎ, login username/อีเมลบัญชีเก่า/ข้อความรวม, remember 30/14 วัน, OTP ถูก/ผิด×5/หมดอายุ/ใช้ซ้ำ/cooldown/โควตา/
  รหัสเก่าหลังขอใหม่, รหัสซ้ำเดิม, อีเมลไม่มีในระบบตอบเหมือนกัน, ไม่มี secret ใน log) · Playwright 30/30
  (รวม remember ปิด-เปิดเบราว์เซอร์จริง, interceptor refresh) · `ng build` ผ่าน
- test data ใน DB: users `testuser*`, `uitest*`, `John*`, `Ui*`, `fx*`, `fpui*` + แถว password_reset_* ของอีเมล `@example.com`

### Auth รอบ 3: Login/Register เต็มจอ, Register มีอีเมล, Forgot เป็น pop-up + แจ้งอีเมลไม่มีในระบบ (2026-10-02)

- **ก่อนเขียน V8**: query แล้วไม่มีอีเมลซ้ำแบบไม่สนตัวพิมพ์ (29 users, 14 ไม่มีอีเมล)
- [db/migration/V8__users_email_unique_lower.sql] — `ux_users_email_lower` UNIQUE บน `lower(email)` (NULL ได้หลายแถว),
  drop `idx_users_email_lower` (V7, ซ้ำซ้อน). apply แล้วผ่าน devtools ของ backend :8080
- **Backend**
  - `@ValidEmail` (CredentialRules.emailProblem, ≤254) ใช้ใน Register/Forgot/VerifyOtp แทน `@Email` — กฎเดียวกับ frontend
  - `RegisterRequest.email` (required, trim+lowercase); AuthService เช็ค username/email ซ้ำ (ignore-case) →
    `DuplicateAccountException` 409 รายช่อง ("Username นี้ถูกใช้แล้ว" / "อีเมลนี้ถูกใช้แล้ว"), race → แยกช่องจากชื่อ index;
    ลบ `UsernameAlreadyExistsException`, `EmailAlreadyExistsException`
  - forgot-password: **ไม่พบอีเมล → 404 `EMAIL_NOT_FOUND` + fieldErrors.email** (ไม่สร้างแถว/ไม่ส่งเมล/ไม่นับ cooldown)
    — เปลี่ยนจากเดิมที่ตอบเหมือนกันทุกกรณี ตามที่เจ้าของเลือก; cooldown/โควตานับเฉพาะแถว user not null
  - ส่งเมลแบบ synchronous ใน transaction: SMTP ล้ม → `MailDeliveryFailedException` → rollback (OTP ใหม่หาย, รหัสเก่ายังใช้ได้,
    ไม่ติด cooldown) → 503 `MAIL_DELIVERY_FAILED`; log สาเหตุ (เช่น `ConnectException: Connection refused`) ไม่มี OTP;
    ลบ @Async/@EnableAsync (`AsyncConfig` → `PasswordResetConfig`)
  - `IpRateLimiter` (sliding window ในหน่วยความจำ, `getRemoteAddr()` เท่านั้น) 10 ครั้ง/10 นาที (`app.password-reset.ip-*`)
    → 429 `IP_RATE_LIMITED`; 429 อื่นแยก code `OTP_COOLDOWN` / `OTP_HOURLY_LIMIT`
- **Frontend**
  - `shared/auth-modal` → `shared/auth-layout` (เต็มจอ 2 ฝั่ง, form ≤440px, โลโก้ KinRai → /home, <900px ซ่อนรูป, เลื่อนได้)
  - Register: ช่อง Email (type=email, autocomplete=email) ระหว่าง Username กับ Password; route หลัก `/register`
    (`/signup` redirect)
  - Forgot: `pages/homes/login/forgot-password-dialog/` pop-up บน Login (ตัวบอกขั้น 1-2-3, ย้อนกลับขั้น 2/3, X/Esc/backdrop,
    ถามยืนยันขั้น 2-3, focus trap + คืน focus + ล็อก scroll, สร้างใหม่ทุกครั้งที่เปิด); 404 ใต้ช่องอีเมล, 503 ข้อความรวม,
    429 IP → "ลองใหม่อีกครั้งในอีกสักครู่"; ลบ `pages/homes/forgot-password/`; `/forgot-password` → `/login?forgot=1`
- **verify**: `mvnw test` 59/59 · API 49/49 (+ IP limit 2/2 บน config จริง) · Playwright 48/48 (รวม flow เต็มผ่าน Mailpit,
  remember ปิด-เปิดเบราว์เซอร์) · `ng build` ผ่าน · screenshot 1440/390 ทุกหน้า/ทุกขั้น

### ปุ่ม X หน้า Login / Register (2026-10-02)

- [frontend/src/app/auth-return.service.ts] — ใหม่: จำ URL ล่าสุดที่ไม่ใช่หน้า auth (`/login`, `/register`, `/signup`,
  `/forgot-password`) จาก NavigationEnd; ไม่มี (ลิงก์ตรง/แท็บใหม่/reload) → `/home`. สร้างตอนเริ่มแอปผ่าน
  `provideAppInitializer` ใน `app.config.ts`
- [shared/auth-layout] — แถบบน fixed: โลโก้ KinRai ซ้าย + ปุ่ม X (`<button aria-label="ปิด">` 44px เทาอ่อน, hover/focus ring)
  ขวาห่าง 24px; กด = `navigateByUrl(returnUrl, { replaceUrl: true })` ไม่ถามยืนยัน; < 900px แถบมีพื้นแดงทึบ 72px
  ฟอร์ม padding-top 96px → X ไม่ทับหัวข้อ/ช่องกรอกแม้เลื่อน; z-index 20 < pop-up (1000) → ไม่ซ้อนกับ X ของ pop-up
- verify: Playwright 18/18 (home/history/analysis → auth → X กลับหน้าเดิม, สลับ Login↔Register ×3 แล้ว X คลิกเดียวออก,
  ลิงก์ตรง → home, Tab + Enter, pop-up บังปุ่ม X ของหน้า, 1440/390 ตำแหน่ง/ไม่ทับ/ไม่มี h-scroll) · `ng build` ผ่าน

### สุ่มเมนู ส่วนแรก: pop-up ความชอบ, หน้าโหมดสุ่ม, โควตาต่อวัน, โครงสร้าง like/โปรไฟล์ (2026-10-02)

- **สำรวจ**: ปุ่ม "เริ่มสุ่มเมนู" เดิมไป `/random-menu` (stub ว่าง); recipe.image_url มีครบ 711 (URL aroifin.com);
  navbar "แนะนำ" → `/recommend` (ไม่มี route); frontend เรียกผ่าน proxy (same-origin); tag รสชาติไม่มีตรงๆ;
  onboarding เดิม (`/onboarding/step1-3` + PreferenceService เก็บ sessionStorage + sync `/api/preferences` ที่ไม่มีอยู่)
- **ตัดสินใจ (เจ้าของ)**: mapping รสชาติแบบใกล้เคียง + tag "รสเผ็ด/รสเปรี้ยว/รสหวาน/รสเค็ม" (เติมในข้อมูลภายหลัง),
  spicy ไม่รวม "เมนูแกง", **salty ยังไม่มีเมนูไหนมี tag "รสเค็ม"**; ลบ onboarding เดิมทั้งหมด
- [db/migration/V9__random_spin_and_food_preferences.sql] — `users.food_preferences` jsonb, `random_spin_usage`
  (subject_type USER/GUEST/IP, subject_key, usage_date ไทย, count, unique), `user_recipe_likes` (unique user+recipe),
  `random_spin_history`, index (user_id, created_at), CASCADE ทุก FK
- **Backend**: `domain/preference/FoodPreference` (key → tags), `RandomSpinProperties` / `PreferenceProfileProperties`
  (`app.random.*`, `app.preference-profile.*`), `RandomSpinConfig` (Clock bean + @EnableScheduling),
  `SpinUsageRepository` (JDBC UPSERT `... WHERE count < limit RETURNING count`), `SpinQuotaService` (user 5 / guest 1 +
  IP 10 ต่อวันไทย, guest ทั้ง 2 ข้อใน transaction เดียว), `AnonymousIdService` (cookie `kr_anon` = uuid.HMAC,
  HttpOnly/Lax/Secure เมื่อ HTTPS/1 ปี), `IpHasher` (HMAC hex), `SpinUsageCleanupJob` (ลบ > 7 วัน 04:15 ไทย),
  `PreferenceProfileService` (pop-up 3/tag + like 1 × 0.5^(วัน/30), `rank()`), `RandomBannerService`,
  `FoodPreferenceService`, `RecipeLikeService`; controllers: `GET/PUT /api/users/me/food-preferences`,
  `POST/DELETE /api/recipes/{id}/like`, `GET /api/users/me/liked-recipes`, `GET /api/recommend/random/{quota,banner}`,
  `POST /api/recommend/random/spin` (recipe = null, TODO รอบถัดไป); 429 `DAILY_SPIN_LIMIT`;
  Bearer เสียบน endpoint สาธารณะ → 401 (ไม่นับเป็น guest ผิดคน); permitAll `/api/recommend/random/**`
- **.env**: `ANON_ID_SECRET`, `IP_HASH_SECRET` (สุ่มแล้ว) + placeholder ใน `.env.example`
- **Frontend**: ลบ `pages/preference/*`, `preference.service.ts`, `pages/homes/random/*`; `shared/navbar` (แยกจาก home),
  `shared/food-preference-dialog`, `food-preference.service.ts` (guest = หน่วยความจำเท่านั้น), `random-spin.service.ts`,
  `pages/recommend/random-mode` (`/recommend/random`, `/random-menu` redirect); home "เริ่มสุ่มเมนู" ตาม flow;
  login รองรับ `?returnUrl=` (path ภายในเท่านั้น)
- **verify**: `mvnw test` 76/76 · API 44/44 + restart 2/2 (โควตา, 10 พร้อมกันผ่าน 1, IP cap + rollback, cookie ปลอม,
  ข้ามวัน, like/pref) · Playwright 44/44 · `ng build` ผ่าน (warning budget CSS)
- **รูปที่ต้องเตรียม**: `frontend/public/images/preferences/{spicy,sour,sweet,salty}.png` (ตอนนี้ emoji),
  `frontend/public/images/preferences/banner.jpg` (ตอนนี้ collage รูป food-types)

### สุ่มเมนู ส่วนที่ 2 + หน้ารายละเอียดเมนู (2026-10-02)

- **สำรวจ**: recipe มีรูป 711/711, คำอธิบาย 711/711; **ไม่มีแคลอรี่/โภชนาการรายเมนู** (ingredient_food_mapping = 0 แถว);
  ชื่อเมนูเป็นชื่อบทความยาว; วัตถุดิบ 6,338 แถว/690 เมนู (quantity_text 4,641) — รูป+ลิงก์มาจาก product (Lotus/Big C)
  ที่ผูก ingredient_id ได้ 3,509 แถว (55%); วิธีทำ 4,311 ขั้น/683 เมนู ไม่มีหัวข้อแยก (instruction มีเลขข้อซ้ำนำหน้า)
- **ตัดสินใจ (เจ้าของ)**: ซ่อนแคลอรี่ (null) + highlights จาก tag (config); ชื่อสั้น (ตัด "วิธีทำ/แจกสูตร/สูตร" + วลีแรก);
  สร้างหน้า `/menu/:id` ตาม mockup; ถูกใจ → ไปหน้ารายละเอียด (ยกเลิก F1.4 unlike ในหน้าโหมดสุ่ม)
- [db/migration/V10__spin_history_guest_and_like_context.sql] — random_spin_history: user_id nullable + anon_key
  (HMAC hex) + CHECK num_nonnulls = 1 + index; user_recipe_likes: spin_history_id (FK SET NULL + index),
  preference_snapshot jsonb, source
- **Backend**: `RandomMenuPicker` (มีรูปเท่านั้น, ตัดของหวานถ้าไม่เลือก sweet, ตัดเมนู 7 วัน/ผ่อนกฎ, explore 20%,
  ถ่วงน้ำหนักตามคะแนน, `Random` bean inject ได้), `RandomSpinService` (ตัดโควตา + เลือก + history ใน tx เดียว,
  เลือกไม่ได้ → 503 + rollback), `SpinHistoryRepository` (JDBC), `RecipePresentation` (ชื่อสั้น, highlights,
  ตัดเลขข้อ, safeHttpUrl), `RecipeCard`; config `app.random-pick.*`, `app.recipe-display.*`;
  `POST /spin` คืน {remaining, spinId, recipe, liked}; `GET /api/recommend/random/latest` (วันนี้เวลาไทย, 204);
  like รับ {spinId, source} — spinId ต้องเป็นของตัวเอง+เมนูเดียวกัน (403), บันทึก snapshot/source;
  `GET /api/recipes/{id}` เพิ่ม displayName/highlights/calories(null)/nutrition(null)/ingredient imageUrl+linkUrl
  (สินค้าถูกสุดที่มีรูป+ลิงก์ http(s))/step text+heading(null); cleanup ลบ history guest > 7 วัน
- **Frontend**: random-mode — ตู้สุ่ม (80ms ≥1.5s แล้วชะลอ, preload รูปผล, pool อัปเดตทุกเฟรม), reduced-motion = fade,
  หน้าผล (bubble, chips, คำอธิบาย, ถูกใจ/สุ่มใหม่, aria-live), 429 ตอนสุ่มใหม่ = ไม่หมุน คงเมนูเดิม + ข้อความ,
  latest ตอนเข้า/รีเฟรช, ถูกใจ → /menu/:id + toast, guest → pop-up login → `?like=` ถูกใจอัตโนมัติ → รายละเอียด;
  แยก CSS `random-result.css`; หน้าใหม่ `pages/menu/menu-detail` + `recipe.service.ts`; navbar "แนะนำ" active บน /menu
- **verify**: `mvnw test` 88/88 · API 27/27 · Playwright 42/42 + guest 429 2/2 · ชุดรอบก่อน API 43/44
  (ข้อที่ต่างคือ recipe=null ซึ่งรอบนี้เปลี่ยนตามสเปก) · `ng build` ผ่าน

### ตรวจคุณภาพข้อมูลเมนู (ชื่อ ↔ คำอธิบาย/รูป/วัตถุดิบ/วิธีทำ) (2026-10-03)

- **ไม่แก้ข้อมูลใน DB** — รายงานให้เจ้าของตัดสินใจ. ผลตรวจ 711 เมนู: ตรง 655 · ไม่ครบ 52 · บอกไม่ได้ 3 · **ไม่ตรง 1**
  - ไม่ตรง: ลาบเป็ด — คำอธิบายเป็นของไข่เจียวหมูสับ (ซ้ำคำต่อคำ); ชื่อ/URL/รูป/วัตถุดิบ/วิธีทำของลาบเป็ดถูก;
    raw `aroifin_raw.xlsx` ผิดอยู่แล้ว (เกิดตอน scrape/ที่เว็บต้นทาง)
  - ไม่ครบ: วัตถุดิบไม่มีเลย 21, ได้แค่กลุ่มแรก ≥24 (เช่น พริกแกง/แป้ง/หมักไก่), วิธีทำไม่มี 28 —
    สาเหตุ `scrapers/recipe/aroifin.py::section_list()` หยุดหลัง `<ul>` แรก (`if items: break`) และหยุดที่ heading ถัดไป
  - ชื่อไฟล์รูป/slug ผิดแต่ภาพ+เนื้อหาตรง (ตรวจด้วยตา): หอยแครงลวก (slug fried-pork-crackling), ทอดมันกุ้ง (รูป Saladrolls)
  - ไม่พบการเลื่อนแถว/สลับกัน; recipe.source_url มีครบ 711 (unique) ใช้ดึงใหม่ได้
- [scraper/data/audit/recipe_data_audit.csv] — ใหม่: รายการที่ไม่ใช่ "ตรง" + category/ส่วนที่สงสัย/รายละเอียด
- [backend/src/main/resources/recipe-quality/suspect-recipes.txt] — ใหม่: menu_id ที่ "น่าจะไม่ตรง" (1 รายการ)
- [config/RecipeQualityProperties, service/recipe/SuspectRecipes] — `app.recipe-quality.exclude-suspects` (default true)
  ตัดเมนูในรายการออกจากการสุ่ม + แบนเนอร์; หน้า /menu/:id เปิดได้ปกติ
- [service/recipe/RecipePresentation] — `description()` ตัด "วิธีทำ" ต้นคำอธิบาย (`app.recipe-display.description-prefixes`);
  normalize "ํา"→"ำ" (บางบทความพิมพ์ "วิธีทํา" ทำให้ชื่อสั้นผิด); ใช้ในการ์ดผลสุ่ม + หน้ารายละเอียด
- verify: `mvnw test` 92/92 · API จริง: ลาบเป็ดไม่โผล่ในแบนเนอร์ 40/40 รอบ, หน้า detail เปิดได้และคำอธิบายไม่มี "วิธีทำ"

### แก้ข้อมูลเมนูที่ไม่ครบ: ซ่อน → แก้ scraper → ดึงใหม่ 53 เมนู (2026-10-03) — **ยังไม่โหลดเข้า DB (รอเจ้าของอนุมัติ)**

- [backend/src/main/resources/recipe-quality/suspect-recipes.txt] — เพิ่ม 52 เมนู "ไม่ครบ" → ซ่อน 53 รายการ (ต้อง restart backend)
- [scraper/scrapers/recipe/aroifin.py] — แก้บั๊กที่ทำให้วัตถุดิบ/วิธีทำไม่ครบ:
  `section_groups()` เก็บทุกกลุ่มต่อเนื่อง (เดิมหยุดหลัง `<ul>` แรก); `content_root()` ข้าม `<article>` ว่างของ widget
  (เดิมบางหน้าได้ 0 ทั้งหมด); หัวข้อวิธีทำ `วิธีการทำ`/`วิธีชง`/"วิธีทํา" (นิคหิต+สระอา); list ที่เป็นขั้นตอนมีเลขข้อ
  แต่ต้นทางตั้งหัวข้อว่า "วัตถุดิบ..." → ย้ายไปวิธีทำ; `rescrape(urls)` + `python -m scraper.main --rescrape-aroifin FILE`
- [scraper/tests/] — ใหม่ (unittest, ไม่ต้องลง pytest): test_aroifin_sections (11), test_aroifin_overrides (4) — 15/15
- [scraper/processing/profiling/recipe_consistency.py] — ย้ายสคริปต์ตรวจจาก scratchpad ให้รันซ้ำได้ (อ่าน DB หรือ `--from-csv`,
  `--suspects-out`); ปรับ lexicon (ทูน่า, ส่วนของเนื้อวัว, สามชั้น/สันคอ, ตัด "ไข่มุก"/"น้ำเต้าหู้"/fish-sauce ใน slug)
- [scraper/data/overrides/aroifin_recipe_overrides.csv + aroifin_clean.py] — override เฉพาะ field ที่อนุญาต (description);
  ลาบเป็ด: เว็บต้นทางเองผิด (meta description = ไข่เจียวหมูสับ, og:description = ตำเส้นเล็ก) → ใช้ย่อหน้าเปิดของบทความเอง
- [scraper/processing/load/recipe_refresh.py] — ใหม่: refresh เมนูที่ระบุโดย **UPDATE recipe คง menu_id**, แทนที่
  step/ingredient ทั้งชุดเฉพาะเมนูนั้น, insert ingredient_master ใหม่เท่านั้น, ผูก product กับวัตถุดิบใหม่เฉพาะ product
  ที่ยังไม่ผูก; checksum เมนูอื่น + นับตารางผู้ใช้ก่อน/หลัง ไม่ตรง = rollback; dry-run เป็นค่าเริ่มต้น
- **backup**: `scraper/data/raw/recipe/backup/aroifin_raw_2026-10-03.xlsx`; `database/backup/` (local, exclude จาก git):
  pg_dump data-only ของ recipe/recipe_step/recipe_ingredient/ingredient_master/product + clean/match CSV เดิม
- **ผลดึงใหม่ 53/53** (clean+match แล้ว, เมนูอื่น 658 รายการ byte-identical): วัตถุดิบ 288 → 671 แถว, วิธีทำ 174 → 366 ขั้น;
  ยังว่าง 1 เมนู = "5 สูตรพิซซ่า" (บทความรวมลิงก์ ไม่มีสูตรในหน้า); ingredient_master +65, product ผูกใหม่ 12
  (7 รายการที่ matcher อยากย้ายจากวัตถุดิบเดิม → ไม่ย้าย)
- **dry-run โหลด**: ผ่านทุก safety check (recipe 711 คงเดิม, ตารางผู้ใช้เท่าเดิม, เมนูอื่น UNCHANGED) — rollback แล้ว
- เทสต์เก่าอัปเดตตามสเปกปัจจุบัน: API part1 (spin คืน recipe card, ไม่ซ้ำ 7 วัน, ไม่สุ่มเจอเมนูในรายการซ่อน) 47/47,
  Playwright part1 (หลังสุ่มเป็นหน้าผล, ปรับความชอบอยู่การ์ดก่อนสุ่ม, รอ routerLinkActive) 47/47, API part2 27/27,
  Playwright part2 42/42, `mvnw test` 92/92
- หมายเหตุ AGENTS.md: path JDK 21 จริงคือ `C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot` (JAVA_HOME ตั้งไว้แล้ว);
  โฟลเดอร์ใหม่ scraper/tests, scraper/data/{audit,overrides}, data/raw/recipe/backup — รอเสนอแก้ reference structure

### โหลด 53 เมนูที่ดึงใหม่เข้า DB + ทำความสะอาดรายการซ่อน (2026-10-03) — เจ้าของอนุมัติ `--commit`

- `recipe_refresh --commit`: recipe 53 แถว UPDATE (menu_id เดิม), recipe_step 174 → 366, recipe_ingredient 288 → 671,
  ingredient_master +65 (1769 → 1834), product ผูกใหม่ 12; user_recipe_likes 21 → 21, random_spin_history 112 → 112
  (ไม่มี like ที่ชี้ recipe หาย), เมนูอื่น UNCHANGED (checksum)
- ตรวจซ้ำ (`recipe_data_audit_after_refresh.csv`; ไฟล์เดิมถูกเปิดค้างใน Excel เลยเขียนไม่ได้): ก่อน ok 655 / ไม่ครบ 52 /
  ไม่ตรง 1 / บอกไม่ได้ 3 → หลัง ok 702 / ไม่ครบ 6 / ไม่ตรง 0 / บอกไม่ได้ 3
  - ใน 53 เมนู เหลือ flag 4: "5 สูตรพิซซ่า" (ไม่มีสูตรในหน้าจริง), ขนมไข่หงส์ / ขนมปลากริมไข่เต่า (ชื่อขนม ไม่มีไข่/ปลาจริง —
    heuristic ผิด), เป็ดย่างเกลือ (หน้าต้นทางไม่ได้ระบุตัวเป็ดในรายการวัตถุดิบ — ข้อมูลตรงต้นทาง)
  - นอก 53: ต้มจืดเต้าหู้หมูสับ, ก๋วยเตี๋ยวคั่วไก่ใส่ไข่อบ — รอผลตรวจทั้ง 711 หน้า
- [suspect-recipes.txt] — เหลือ 1 รายการ ("5 สูตรพิซซ่า") — ต้อง restart backend
- ลาบเป็ดผ่าน API 8080: คำอธิบายเป็นของลาบเป็ดแล้ว, วัตถุดิบ 14, วิธีทำ 5
- [docs/AGENTS.md] — reference structure ตรงของจริง (scraper/tests, data/audit, data/overrides, raw/recipe/backup,
  processing/load/recipe_refresh, profiling/{recipe_consistency, aroifin_source_check}, backend packages, migration V1–V10,
  frontend pages ปัจจุบัน, override 5433, database/backup local), path JDK 21 = Eclipse Adoptium, คำสั่งใหม่,
  สถานะ §3 (18 ตาราง/ฟีเจอร์ที่มีแล้ว). ยังไม่แตะกติกา §4.5 (".xlsx เท่านั้น ห้าม insert DB") ซึ่งล้าสมัย — รอเจ้าของตัดสิน
- [scraper/processing/profiling/aroifin_source_check.py] — ใหม่: เทียบจำนวนวัตถุดิบ/วิธีทำบนเว็บ (parser ปัจจุบัน) กับ raw
  ทั้ง 711 URL, อ่านอย่างเดียว, resume ได้ → `scraper/data/audit/aroifin_source_check.csv` (กำลังรัน)
- ผลตรวจทั้ง 711 หน้า (`aroifin_source_check.csv`): same 538 · **web_has_more 173** · web_has_less 0
  (ไม่ทับกับ 53 เมนูที่โหลดแล้ว) — เพิ่มวัตถุดิบ 140 เมนู, วิธีทำ 3, ทั้งสองอย่าง 30; รวมวัตถุดิบที่หายไป ~1,470 รายการ,
  วิธีทำ ~175 ขั้น. รายการ URL: `scraper/data/audit/rescrape_urls_2026-10-03_full_check.txt` — รอเจ้าของอนุมัติก่อนดึงใหม่+โหลด

### รอบ 2: ดึงใหม่ 173 เมนูจากผลตรวจทั้ง 711 หน้า (2026-10-03) — เจ้าของอนุมัติดึงใหม่, รออนุมัติ `--commit`

- [docs/AGENTS.md §4.5] — แก้กติกาตามเจ้าของ: scraper ส่งออกเป็นไฟล์ (.xlsx/.csv) เท่านั้น ห้ามเขียน DB จากโค้ด scraper;
  เขียน DB ผ่าน db_loader (โหลดครั้งแรก) / recipe_refresh (อัปเดตเมนูเดิม) เท่านั้น; ก่อนเขียนทุกครั้ง สำรอง + dry-run +
  ห้ามเปลี่ยน recipe.menu_id + เจ้าของอนุมัติก่อน `--commit`
- backup: `raw/recipe/backup/aroifin_raw_2026-10-03_round2.xlsx`, `database/backup/2026-10-03_pre_rescrape_round2/`
  (clean+match CSV), `database/backup/2026-10-03_recipe_tables_before_round2.sql`; ก่อนรอบนี้ likes 21, history 112
- ดึงใหม่ 173/173 (หม่าล่าเสียบไม้ timeout รอบแรก → retry ผ่าน); clean + match แล้ว; เมนูอื่น 538 รายการ byte-identical;
  จำนวนใน raw ตรงกับที่นับจากเว็บ (aroifin_source_check) ครบ 173/173
- clean: วัตถุดิบ 1,487 → 2,957 แถว (เพิ่มใน 170 เมนู), วิธีทำ 1,245 → 1,420 ขั้น (เพิ่มใน 33 เมนู), ไม่มีเมนูไหนลดลง,
  ไม่มีประโยควิธีทำปนในวัตถุดิบ; matcher: ingredient_master 1834 → 2119 (+285, ไม่มีชื่อเดิมเปลี่ยน/หาย)
- **dry-run** recipe_refresh: recipe 173 UPDATE (menu_id เดิม), step 1245 → 1420, ingredient 1487 → 2957, master +285,
  product ผูกใหม่ 91 (36 ที่ matcher อยากย้ายจากวัตถุดิบเดิม → ไม่ย้าย); likes 21/history 112 เท่าเดิม; เมนูอื่น UNCHANGED
  — rollback แล้ว, รออนุมัติ `--commit`
- **`--commit` รอบ 2 (เจ้าของอนุมัติ)**: recipe 173 UPDATE (menu_id เดิม), recipe_step 4503 → 4678, recipe_ingredient
  6721 → 8191, ingredient_master 1834 → 2119, product ผูกใหม่ 91; likes 21 → 21, history 112 → 112, ไม่มี like/history
  ที่ชี้ recipe หาย; เมนูอื่น UNCHANGED
- ตรวจหลังโหลด: raw เทียบเว็บทั้ง 711 → ไม่มีเมนูที่เรามีน้อยกว่าเว็บแล้ว (0); จำนวนวัตถุดิบ/วิธีทำใน DB = clean ทุกเมนู;
  recipe_consistency (`recipe_data_audit_after_round2.csv`): ok 704 · ไม่ครบ 4 · บอกไม่ได้ 3 — ที่เหลือเป็นกรณีรู้แล้วทั้งหมด
  ("5 สูตรพิซซ่า" ซ่อนอยู่, ขนมไข่หงส์/ปลากริมไข่เต่า = heuristic ผิด, เป็ดย่างเกลือ = ตรงต้นทาง, บอกไม่ได้ 3 = อ่านแล้วตรง)
- สรุปทั้งวัน (ก่อน → หลัง): recipe_ingredient 6,338 → 8,191 แถว, recipe_step 4,311 → 4,678 ขั้น, เมนูที่ข้อมูลไม่ครบ
  226 (53 + 173) แก้แล้ว 225, ไม่ตรง 1 (ลาบเป็ด) แก้ด้วย override

### หน้าโปรไฟล์ "บัญชีของฉัน" (/profile) + Cloudinary (2026-10-03)

- **สำรวจ**: users มี username/email/display_name/age/gender(VARCHAR 20)/weight_kg/height_cm (NUMERIC 5,2) อยู่แล้ว;
  gender ไม่มีค่าเดิมใน DB เลย (92 แถวเป็น NULL) → ใช้ `male`/`female`; Profile API เดิม `/api/profile/me` (แก้อีเมลไม่ได้,
  ไม่มีรหัสผ่าน/รูป) คงไว้; navbar เดิม = ปุ่ม "Profile" + dropdown, ไม่มี route /profile, /history เป็นหน้า placeholder
- [db/migration/V11__users_avatar.sql] — users.avatar_url, avatar_public_id (nullable)
- **Backend** `api/account/AccountController` (`/api/users/me`): GET, PATCH (username/อายุ/เพศ/น้ำหนัก/ส่วนสูง, null = ล้าง,
  username ซ้ำไม่สนตัวพิมพ์ → 409), PUT /email (email + currentPassword + profile ใน transaction เดียว, แจ้งอีเมลเดิมหลัง commit
  ส่งไม่ได้แค่ log), PUT /password (revoke refresh token ทุก session ยกเว้นตัวที่ส่งมา), POST/DELETE /avatar
  (JPEG/PNG/WebP ≤ 5MB ตรวจ content-type + magic bytes, Cloudinary folder kinrai/avatars public_id user_{id} ทับรูปเดิม,
  ครอป 400x400 g_face, แสดง f_auto/q_auto, ลบรูปเดิมถ้า public_id เปลี่ยน); `PasswordAttemptLimiter` ผิด 5 ครั้ง/15 นาที →
  429 (ใช้ร่วม email + password); CLOUDINARY_URL ไม่ตั้ง/ผิดรูปแบบ → แอปเปิดได้ อัปโหลด 503 + log (ไม่ log URL/secret);
  TokenResponse.user + avatarUrl; TokenHashing → public
- **Frontend**: `pages/profile/{profile-layout, account/, profile-history}` (sidebar, โหมดดู/แก้ไข, ปุ่ม ยกเลิก↔บันทึก,
  Esc/ออกจากหน้า → ถามทิ้งการแก้ไข, pop-up ยืนยันรหัสผ่าน + ลืมรหัสผ่าน (component เดิม), ฟอร์มรหัสผ่าน, รูปโปรไฟล์ +
  ตัวอย่างก่อนอัปโหลด, ออกจากระบบ + ยืนยัน), `shared/{user-avatar, confirm-dialog}`, `auth.guard.ts` (authGuard +
  unsavedChangesGuard), `account.service.ts`, `profile.validators.ts`; AuthService.currentUser (signal) → navbar อัปเดตทันที;
  navbar = ปุ่มชื่อผู้ใช้ + รูป → /profile (เลิก dropdown), แท็บ "ประวัติ" → /profile/history, /history redirect
- **เจอระหว่างทาง**: backend/.env มี CLOUDINARY_URL ที่ยังเป็นค่าตัวอย่าง `<your_api_key>` → SDK throw ตอน start (แอปล่ม +
  URL ทั้งเส้นลง log) → แก้ให้ถือว่ายังไม่ตั้งค่าและ log แบบไม่มี URL (+ เทสต์)
- **verify**: `mvnw test` 110/110 (ใหม่ 18: AccountControllerTest 14, AccountUnitTest 4; แก้ SuspectRecipesTest ตามรายการซ่อนใหม่)
  · `ng build` ผ่าน (warning budget 4kB เดิม + profile-layout 4.8kB) · Playwright หน้าโปรไฟล์ 51/51 (+ capture 1440/390)
  · ชุดเดิม: api_test3 49/49, api_random 47/47, api_spin2 27/27, ui_test3 48/48, ui_close 20/20, ui_random 47/47,
  ui_spin2 42/42, ui_guest429 2/2 (ปรับ: logout ผ่าน sidebar, /history → /ask-ai, fixture เมนูว่าง, stub รูป aroifin ที่ช้า ~12 วิ/รูป)
  · api_test/ui_test/ui_test2 = ชุดรอบแรกที่สเปกถูกแทนแล้ว (modal/สมัครไม่มีอีเมล) ไม่นับ

### คืน dropdown เมนูผู้ใช้ใน navbar (2026-10-03)

- เจ้าของแก้สเปก: ปุ่มชื่อผู้ใช้ + รูป → dropdown (ไม่ใช่ไป /profile ตรง ๆ). ฐานดีไซน์จาก dropdown เดิมใน
  `home.component` (git b296bf1: พื้นขาว, radius 14, เงา, dropIn) + ไอคอนตามภาพ
- [logout.service.ts] — ใหม่: flow ออกจากระบบที่เดียว (ถามทิ้งการแก้ไขค้าง → pop-up ยืนยัน → revoke + ล้าง token → /home);
  pop-up แสดงครั้งเดียวที่ `app.component`; sidebar หน้าโปรไฟล์ย้ายมาใช้ service นี้ (ลบ logic ซ้ำใน profile-layout)
- [shared/navbar] — ปุ่ม `aria-haspopup="menu"` + `aria-expanded`, `role="menu"/"menuitem"`, "โปรไฟล์ผู้ใช้" → /profile,
  "ออกจากระบบ" → LogoutService; ปิดเมื่อกดปุ่มซ้ำ / คลิกข้างนอก / Esc (focus กลับปุ่ม) / เลือกเมนู / NavigationStart;
  ลูกศรขึ้นลง (วน) + Home/End, Enter/Space/ArrowDown เปิดแล้ว focus เมนูแรก; มือถือ `max-width: calc(100vw - 24px)`
- [account.component] — Esc ตอน dropdown เปิดอยู่ = แค่ปิดเมนู (ไม่ถามทิ้งการแก้ไข)
- verify: `ng build` ผ่าน · Playwright dropdown 27/27 (+ capture 1440/390) · ui_profile 51/51 · ui_random 47/47 · ui_close 20/20
- หมายเหตุ: backend/.env ตั้ง CLOUDINARY_URL จริงแล้ว — ui_profile รอบหนึ่งอัปโหลดรูปทดสอบ 1x1 ไป Cloudinary จริง 2 ไฟล์
  (ผู้ใช้ทดสอบ) → ลบผ่าน DELETE /api/users/me/avatar แล้ว และแก้เทสต์ให้จำลอง 503 ด้วย route (ไม่ยิง Cloudinary จริงอีก)

### เปลี่ยนรหัสผ่านด้วย OTP ทางอีเมลในหน้าโปรไฟล์ (2026-10-03) — แทนฟอร์มรหัสผ่านปัจจุบัน (ส่วน D เดิม)

- **Backend** — `PasswordResetService` แยกส่วนร่วม (issueOtp / verify / applyNewPassword) ใช้ทั้งลืมรหัสผ่านและหน้าโปรไฟล์
  (ไม่มี logic OTP ซ้ำ): `requestOtpForUser` (อีเมลจากบัญชีใน token เท่านั้น, ไม่มีอีเมล → 400 ที่ช่อง email),
  `verifyOtpForUser` (OTP ต้องออกให้ผู้ใช้คนนี้), `resetPasswordForUser` (reset token ต้องเป็นของผู้ใช้คนนี้, revoke ทุก session
  ยกเว้น refresh token ที่ส่งมา); cooldown 60 วิ / 5 ครั้งต่อชม. / ผิด 5 ครั้ง / หมดอายุ / ใช้ครั้งเดียว ใช้แถวเดียวกันในตาราง
  password_reset_otp ผูกด้วยอีเมล → โควตาร่วมกับ forgot-password; `OtpMailService.Purpose` (หัวเรื่อง
  "รหัสยืนยันสำหรับเปลี่ยนรหัสผ่าน KinRai" + เตือนให้รีบเปลี่ยนรหัสถ้าไม่ได้ขอ)
- **Endpoint**: เพิ่ม `POST /api/users/me/password/{otp, verify-otp, reset}`; **ลบ** `PUT /api/users/me/password`
  (+ `ChangePasswordRequest`, `AccountService.changePassword`); ยืนยันรหัสผ่านตอนเปลี่ยนอีเมลเหมือนเดิม
- **Frontend**: `shared/otp-input` (ช่อง OTP ใช้ร่วมกับ pop-up ลืมรหัสผ่าน — refactor ไม่เปลี่ยนพฤติกรรม; pop-up ลืมรหัสผ่าน
  แสดงอายุรหัสจาก backend แทน "5 นาที" ตายตัว), `pages/profile/account/change-password-dialog` (3 ขั้นตาม mockup, ปิดขั้น 2-3
  ถามก่อน, 429 แสดงเวลารอ, 503 อยู่ขั้น 1, focus trap/ล็อก scroll/คืน focus ปุ่ม "แก้ไข"), หน้าบัญชี: ลบฟอร์ม 3 ช่อง,
  ไม่มีอีเมล → ข้อความ + ปุ่ม "เพิ่มอีเมล", มีการแก้ข้อมูลส่วนตัวค้าง → ถามทิ้งก่อน
- verify: `mvnw test` 117/117 (ใหม่ PasswordOtpControllerTest 9; AccountControllerTest ปรับเหลือ 12) · `ng build` ผ่าน ·
  Playwright OTP 33/33 (Mailpit, capture 3 ขั้น 1440/390) · ui_profile 48/48 (ส่วนรหัสผ่านใช้ flow ใหม่) · ui_usermenu 27/27 ·
  ui_test3 48/48 · api_test3 49/49 · api_random 47/47 · api_spin2 27/27 · ui_close 20/20 · ui_random 47/47 · ui_spin2 42/42 ·
  ui_guest429 2/2

### เปลี่ยน / เพิ่มอีเมลแบบยืนยัน 2 ชั้นในหน้าโปรไฟล์ (2026-10-03) — **โค้ดเสร็จ, Playwright ยังไม่ได้รัน (DB ไม่พร้อม)**

- [db/migration/V12__otp_purpose_and_email_change_ticket.sql] — `password_reset_otp.purpose` (PASSWORD_RESET /
  PASSWORD_CHANGE / EMAIL_CHANGE, แถวเดิม = PASSWORD_RESET) + index; ตาราง `email_change_ticket` (SHA-256, ผูก user, ใช้ครั้งเดียว)
- **Backend**: `OtpCodes` (กฎ OTP ที่เดียว: cooldown / โควตา / สร้าง / ตรวจ + ข้อความ) ใช้ทั้ง PasswordResetService และ
  `EmailChangeService` ใหม่; repository ทุกคิวรีระบุ purpose — โควตากลุ่มรหัสผ่าน (ลืม + เปลี่ยนรหัส) นับร่วมกันต่ออีเมล
  ตามสเปกรอบก่อน, EMAIL_CHANGE แยก (cooldown ต่อผู้ใช้, 5 ครั้ง/ชม. ต่อผู้ใช้และต่ออีเมลปลายทาง);
  endpoint ใหม่ `POST /api/users/me/email/{verify-password, otp, confirm}`; **ลบ** `PUT /api/users/me/email` +
  `ChangeEmailRequest` + `AccountService.changeEmail`; PATCH /me เพิกเฉยอีเมล; `EmailTicketInvalidException` (400
  EMAIL_TICKET_INVALID); OtpMailService ใช้ `OtpPurpose` (หัวเรื่อง "รหัสยืนยันสำหรับเปลี่ยนอีเมล KinRai"); เมลแจ้งอีเมลเดิม
  "อีเมลของบัญชี KinRai ถูกเปลี่ยน"; ticket TTL `app.account.email-change-ticket-ttl: 900`
- **Frontend**: `change-email-dialog` (ขั้น 0 รหัสผ่าน → อีเมลใหม่ → OTP → เสร็จสิ้น + stepper + "ย้อนกลับ"),
  pop-up ลืมรหัสผ่านเดิมเพิ่ม `theme="light-blue"` + `accountEmail` (โหมดบัญชีใช้ /api/users/me/password/*) +
  output `backToStart` (สไตล์ธีมฟ้าใน `forgot-password-dialog.light.css`); หน้าบัญชี: อีเมลในโหมดแก้ไขเป็นข้อความ +
  ปุ่ม "เปลี่ยนอีเมล"/"เพิ่มอีเมล", ลบ verify-password-dialog และ logic เปิด pop-up ตอนบันทึก
- verify ถึงตอนนี้: `ng build` ผ่าน · backend EmailChangeControllerTest 10/10, AccountControllerTest 8/8,
  PasswordOtpControllerTest 9/9 (รันก่อน DB หาย) · ยังไม่ได้รัน: `mvnw test` ทั้งชุด, Playwright ui_email_change และชุดเดิม
- **ติดอยู่**: container `mealrec-postgres`/`mealrec-pgadmin` หายไป (volume `special_problem_mealrec_pgdata` ยังอยู่)
  และพอร์ต 5433 / 8081 ถูก container ของโปรเจกต์อื่น (`itproject_db`, `itproject_pgadmin` จาก D:\IT Project\Auoyoo-Project)
  ใช้อยู่ — ไม่ได้แตะ container ของโปรเจกต์อื่นและไม่ได้เปลี่ยนพอร์ต รอเจ้าของตัดสินใจ

### ย้าย DB ไปพอร์ต 5434 (แยกจาก IT Project) + รันเทสต์ที่ค้าง (2026-10-03) — เจ้าของอนุมัติ

- [docker-compose.override.yml (local)] — postgres `5434:5432` (5432 = PostgreSQL native, 5433 = IT Project);
  [backend/.env] `DB_URL` → `localhost:5434`; [backend/.env.example] ตัวอย่าง 5434 + หมายเหตุ (ไม่มีค่าจริง)
- `docker compose up -d postgres pgadmin` จาก D:\Special_Problem → project `special_problem`, volume เดิม
  `special_problem_mealrec_pgdata` (ไม่ได้สร้าง volume ใหม่ / ไม่ได้ down -v / ไม่แตะ container ของ IT Project)
- ข้อมูลหลังย้ายครบ: recipe 711, users 176, user_recipe_likes 40, random_spin_history 240, recipe_ingredient 8,191,
  recipe_step 4,678, flyway V12
- พอร์ต: ชนแค่ DB (5433) และ backend เทสต์ (8081 ชน itproject_pgadmin) → backend เทสต์ย้ายเป็น 8082 (สคริปต์เทสต์ทุกตัว +
  proxy8082.json); pgAdmin 5050, 8080, 4200, 4300, Mailpit 1025/8025 ไม่ชน; scraper ไม่มีพอร์ตตายตัว (ใช้ $MEALREC_DSN)
- [docs/AGENTS.md] — หัวข้อ "5.1 พอร์ตของโปรเจกต์" (ตาราง + คำเตือน IT Project 5433/8081), แก้จุดที่อ้าง 5433, migration V1–V12
- เทสต์: `mvnw test` 123/123 · `ng build` ผ่าน · ui_email_change 47/47 (ใหม่) · ui_profile 45/45 · ui_password_otp 33/33 ·
  ui_usermenu 27/27 · ui_test3 48/48 · api_test3 49/49 · api_random 47/47 · api_spin2 27/27 · ui_close 20/20 ·
  ui_random 47/47 · ui_spin2 42/42 · ui_guest429 2/2
- แก้ระหว่างเทสต์: [change-email-dialog] ล็อกโหมด "เพิ่มอีเมล" ตั้งแต่เปิด pop-up (เดิมเพิ่มสำเร็จแล้วข้อความขั้นเสร็จสิ้นกลายเป็น
  "เปลี่ยนอีเมล") · เทสต์ปรับตามสเปก: ปุ่มส่งรหัสล็อกระหว่าง cooldown, "เพิ่มอีเมล" เปิด pop-up, log ส่งเมลใช้ชื่อ purpose,
  ui_profile ใช้ flow อีเมลใหม่
- หลังเทสต์: ปิด backend เทสต์ (8082), frontend เทสต์ (4300), Mailpit — DB + pgAdmin เปิดค้างไว้

## 2026-10-03 (เมนู Dashboard ในหน้าโปรไฟล์)
- [frontend pages/profile/profile-dashboard.component.ts] — หน้าใหม่ `/profile/dashboard` (ใต้ /profile → มี authGuard อยู่แล้ว):
  การ์ดหัวแดงเข้ม "Dashboard" + ไอคอน, เนื้อหา "เร็ว ๆ นี้" กลางการ์ด (เนื้อหาจริงทำรอบถัดไป)
- [app.routes.ts] — เพิ่ม child `dashboard` ก่อน `history`; ออกจากหน้าบัญชีที่แก้ค้าง → unsavedChangesGuard ถามยืนยันเหมือนเดิม
- [profile-layout.component.{html,ts,css}] — เมนู sidebar เรียง บัญชีของฉัน → Dashboard → ประวัติ → ออกจากระบบ (ไอคอนกราฟเส้นแดงในวงกลมขาว,
  active = แถบซ้าย navy + วงกลม navy + ตัวหนา, aria-current) · จอ ≤900px: แท็บไม่บีบ/ไม่ล้นหน้า (`width:auto; flex:1 0 auto; nowrap`),
  ถ้าแคบจนล้นจะเลื่อนแนวนอนเฉพาะแถบเมนู (ซ่อน scrollbar) และเลื่อนแท็บ active ให้อยู่ในจอเมื่อเปลี่ยนหน้า/ปรับขนาดจอ
  (แก้บั๊ก: เดิม `.menu-item{width:100%}` ทำให้จอแคบเห็นแท็บเดียว)
- เทสต์: ui_dashboard 13/13 (ใหม่: guard+returnUrl, ลำดับ/active, คลิกจากหน้าบัญชี, แก้ค้าง→ถามยืนยัน/แก้ไขต่อ/ทิ้ง, 390px 4 แท็บพอดีแถว,
  320px แถบเลื่อนเองแต่หน้าไม่ล้น, capture 1440/390) · ui_profile 45/45 · ui_usermenu 27/27 · ui_password_otp 33/33 ·
  ui_email_change 47/47 · `ng build` ผ่าน (มีแค่ warning CSS budget 4kB เดิม ๆ, ไม่ถึง 8kB error)
- หลังเทสต์: ปิด backend 8082, frontend 4300, Mailpit — DB + pgAdmin เปิดค้างไว้

## 2026-10-04 (หน้า "ประวัติการใช้งาน" /history)
- สำรวจก่อนทำ: `user_meal_log` มีตารางแต่ 0 แถว (ไม่มีคอลัมน์คะแนน/หมู่อาหาร/สถานะ), `user_activity_log` 0 แถว, ไม่มีตาราง
  ผลวิเคราะห์ใด ๆ, หน้า /analysis ยังเป็น stub ("analysis works!"), navbar "ประวัติ" เดิมชี้ /profile/history (หน้า "เร็ว ๆ นี้")
  → ทำ A/B/D ครบ; ส่วน C ทำ UI + empty state + API คืนรายการว่าง (ไม่คิดสูตรคะแนน/ไม่สร้างตารางวิเคราะห์ — รอ LLM รอบถัดไป)
- [backend api/history/HistoryController + dto/HistoryDtos, service/history/{HistoryService, HistoryRange}] —
  `GET /api/users/me/history/summary?range=today|7d|30d|all` → {range, rangeLabel, from, to, avgMealsPerDay, avgScore, maxScore}
  (avgMealsPerDay = มื้อใน user_meal_log ÷ จำนวนวันที่มีบันทึก ทศนิยม 1 ตำแหน่ง, ไม่มี → null; avgScore = null จนกว่าจะมีผลวิเคราะห์);
  `GET /api/users/me/history/analyses?range=&page=` → PageResponse<AnalysisEntry> ครั้งละ 10 (ตอนนี้ว่างเสมอ) — AnalysisEntry มี
  foodGroups[{key,label,present}], status{code,label,tone}, score/maxScore, note ให้ LLM เติมได้โดยไม่แก้หน้าเว็บ;
  ช่วงวันตาม Asia/Bangkok จาก Clock (inject), range ผิด → 400, ไม่ login → 401
- [repository/UserMealLogRepository] — countBetween / countAll (จำนวนมื้อ + จำนวนวัน)
- [service/like/RecipeLikeService] — LikedRecipe ต่อท้าย `displayName` (ชื่อสั้นจาก RecipePresentation) + `calories` (null) — shape เดิมไม่เปลี่ยน
- [test api/history/HistoryControllerTest] 6 เทสต์: 401, summary ทุกช่วง + A ไม่เห็นข้อมูล B, ตัดวันที่เที่ยงคืนเวลาไทย, ไม่มีข้อมูล → null, range ผิด → 400,
  liked-recipes ฟิลด์ใหม่
- [frontend pages/homes/history/{history.component.*, history-sections.css, liked-card.component.ts, liked/liked-recipes.component.*},
  history.service.ts] — /history ทุกคนเข้าได้: ไม่ login → หน้าชวนเข้าสู่ระบบ (ไม่เรียก API, ปุ่ม → /login?returnUrl=/history);
  login → การ์ดสรุป 3 กล่อง ("-" + "ยังไม่มีข้อมูล" เมื่อ null), เมนูที่ถูกใจ 5 ล่าสุด (desktop 5/แถว, tablet 3, มือถือเลื่อนเฉพาะแถบ),
  ประวัติการวิเคราะห์ + dropdown ช่วงเวลา (ค่าเริ่มต้น 7 วัน ใช้กับกล่องสถิติด้วย), ตาราง → การ์ดบนมือถือ, แบ่งหน้า 10;
  /history/liked (ต้อง login) grid 20/หน้า + "ยกเลิกถูกใจ" (ถามยืนยัน → DELETE like)
- [app.routes.ts] — /history, /history/liked (authGuard), /profile/history → redirect /history; [navbar] + [sidebar โปรไฟล์] "ประวัติ" → /history;
  ลบ pages/profile/profile-history.component.ts (placeholder เดิม)
- รูปประกอบยังไม่มีไฟล์ → แสดงกรอบ placeholder พร้อม path: `frontend/public/images/history/{hotpot.png, veggies.png, brain.png}`
- เทสต์: `mvnw test` 129/129 · `ng build` ผ่าน (warning CSS budget 4kB ของ history-sections.css 4.34kB — ไม่ถึง 8kB) ·
  ui_history 49/49 (ใหม่; ตารางวิเคราะห์ตรวจการ render ด้วย mock API ในเทสต์เท่านั้น) · ui_dashboard 13/13 · ui_profile 45/45 ·
  ui_usermenu 27/27 · ui_password_otp 33/33 · ui_email_change 47/47 · ui_close 20/20 · ui_test3 48/48 · api_test3 49/49 ·
  api_random 47/47 · api_spin2 27/27 · ui_random 47/47 · ui_spin2 42/42 · ui_guest429 2/2
  (ปรับเทสต์เดิมตามสเปกใหม่: ui_profile/ui_close/ui_dashboard ไม่ใช้ /profile/history แล้ว; api_spin2/ui_random ต้องล้างโควตา guest/IP ของวันนี้
  ก่อนรัน เพราะ api_random ใช้เพดาน IP 10 ครั้ง/วันหมด)
- แก้ระหว่างเทสต์: ป้ายช่วง "7 วันล่าสุด" แยกบรรทัดไม่ได้ (regex), ปุ่ม "รายละเอียด" ล้นการ์ด (box-sizing), หัวส่วนวิเคราะห์บนมือถือ
- หลังเทสต์: ปิด backend 8082, frontend 4300, Mailpit — DB + pgAdmin เปิดค้างไว้

## 2026-10-04 (ฟีเจอร์วิเคราะห์พฤติกรรมการกิน — ระยะที่ 1: เตรียมหมู่อาหาร, รออนุมัติ)
- สำรวจ: `experiments/llm_qwen_poc` = Qwen ผ่าน Ollama 0.35.1 บนเครื่องนี้ (localhost:11434, ไม่มี key; GPU RTX 5060 8GB),
  โมเดลที่ pull ไว้ `qwen3.5:9b` (ตั้งใน .env ของ PoC) และ `qwen2.5:7b`; client เป็น Python requests → `/api/chat`
  (ยังไม่มีโค้ดฝั่ง backend). วัดจริง (JSON คำแนะนำภาษาไทย ~70–110 token): อุ่นแล้ว ~3.5 วิ/คำขอ, โหลดโมเดลครั้งแรก 20–33 วิ,
  qwen3.5:9b ตอบว่าง 1/3 ครั้งตอนโหลดโมเดล. `user_meal_log` ยังว่าง (API /api/users/me/history/* อ่านจากตารางนี้ + ยังไม่มีผลวิเคราะห์).
  ingredient_master 2,119 ตัว (category มีแค่ 250 และไม่ใช่หมู่อาหาร), recipe_ingredient 8,191 แถว / 710 เมนู, tag เช่น เมนูทอด 121,
  เมนูของหวาน 116; ingredient_food_mapping ว่าง
- [scraper/processing/match/build_food_groups.py] — จัด 5 หมู่ (protein/carb/mineral/vitamin/fat) ให้ ingredient_master ทุกตัว:
  กฎ stop (ข้อยกเว้น → เครื่องปรุง/สมุนไพร/น้ำ/ไม่ใช่อาหาร ไม่นับหมู่) + กฎสะสม (หลายหมู่ได้), คำอาหารที่ขึ้นก่อนคำเครื่องปรุงในชื่อ
  ชนะ; ที่เหลือถาม LLM (Ollama, ทีละ 25, temperature 0, cache `food_group_llm_cache.json` → รันซ้ำได้ไฟล์เดิมทุกไบต์)
  → `data/match/ingredient_food_group.csv` (ingredient_master_id, name, food_groups, kind, source rule/llm, confidence, matched, needs_review)
- ผล: กฎ 2,022 ตัว (food 1,153 / seasoning 438 / herb 326 / water 56 / non_food 49), LLM 97 ตัว (qwen3.5:9b: food 18 / unknown 52 / อื่น 27);
  วัตถุดิบต่อหมู่ protein 535, carb 194, mineral 276, vitamin 82, fat 163; needs_review 99 แถว.
  เทียบ qwen2.5:7b กับ qwen3.5:9b บน 95 ชื่อเดียวกัน ตรงกันแค่ 43 — LLM เล็กจัดหมู่วัตถุดิบเฉพาะทางไม่น่าเชื่อถือ (ต้องตรวจ)
- [scraper/processing/profiling/food_group_preview.py] — คำนวณหมู่ของทุกเมนู (อ่าน DB อย่างเดียว) → `data/audit/recipe_food_groups_preview.csv`:
  protein 83%, carb 48%, mineral 41%, vitamin 12%, fat 59%; ไม่มีหมู่ไหนเลย 21 เมนู (ค็อกเทล/เครื่องดื่ม/ผลไม้อบแห้ง + ข้อมูลวัตถุดิบไม่ครบ
  เช่น เป็ดย่างเกลือ ไม่มีเป็ดในรายการ); มีเมนูเดียวที่ได้หมู่จาก LLM อย่างเดียว
- [scraper/processing/load/db_loader.py] — `--food-groups` (แทนที่ทั้งตาราง, dry-run default, `--exclude-llm`, `--ddl-file` ทดลองตอนยังไม่มีตาราง);
  ทดลองแบบ rollback: 1,250 แถว / 1,171 วัตถุดิบ (18 แถวจาก LLM), DB ไม่เปลี่ยน
- ร่าง migration `V13__ingredient_food_group.sql` (ingredient_id, food_group, source, confidence, PK คู่, CHECK) — ยังไม่วางใน db/migration
  (devtools จะ apply ทันที) รออนุมัติ
- [scraper/tests/test_food_groups.py] 7 เทสต์ (รวมคำซ้อน กบ/ปลาย/หมึกกล้วย/หั่นเส้น/เนื้อทุเรียน/ดูรัม) — scraper tests 22/22
- หยุดรออนุมัติก่อนระยะที่ 2

## 2026-10-04 (วิเคราะห์พฤติกรรมการกิน — ระยะที่ 1 โหลดข้อมูล + ระยะที่ 2 ฟีเจอร์ เจ้าของอนุมัติ)
- ระยะที่ 1 ปิดงาน: pg_dump ทั้งฐาน → `database/backup/2026-10-04_before_V13_food_groups.dump`; วาง
  `V13__ingredient_food_group.sql`; `db_loader --food-groups --exclude-llm` dry-run แล้ว `--commit` = 1,232 แถว / 1,153 วัตถุดิบ
  (มาจากกฎทั้งหมด; 18 แถวจาก LLM ไม่โหลด — เจ้าของจะตรวจ 99 แถว needs_review ใน CSV เอง)
- LLM: ใช้ qwen3.5:9b ผ่าน Ollama (think=false + ตรวจช่อง thinking, keep_alive 30m, warm-up เบื้องหลังตอน backend เริ่ม,
  JSON schema) — ทดสอบ 10 ครั้งรวม cold load: JSON ถูก 10/10, เฉลี่ย 4.1 วิ (cold 10.2 / warm 3.4)
- [V14__eating_analysis.sql] — eating_analysis, eating_analysis_meal (snapshot), eating_analysis_recommendation (ทดลองใน txn + rollback ก่อนวาง)
- [backend/src/main/resources/analysis-rules.yml] — กฎทั้งหมดไฟล์เดียว: หมู่อาหาร, มื้อ (เวลาไทย), BMI เกณฑ์เอเชีย, คะแนน 4 ด้าน,
  ระดับ, คำถาม 6 ข้อ + คะแนนต่อคำตอบ, template คำแนะนำ, โควตา 10/วัน; application.yml `app.llm.*` (ค่าจาก .env, default qwen3.5:9b)
- [backend config/{AnalysisProperties, LlmProperties, AnalysisConfig}, domain/analysis/*, repository/EatingAnalysis*,
  service/analysis/{AnalysisRules, MenuFacts, AdviceService, RecommendationService, AnalysisRunner, AnalysisService, llm/*},
  api/analysis/{AnalysisController, dto/AnalysisDtos}] — POST /api/analyses (async: FOOD_GROUPS → RISK → SUMMARY → DONE/FAILED,
  แต่ละขั้น commit แยก), GET /{id}/status, GET /{id}, POST /{id}/retry, GET /review?date=, GET /latest-summary, GET /config;
  ของคนอื่น 404, เกินโควตา 429 ANALYSIS_DAILY_LIMIT; LLM ว่าง/JSON ผิด/ล่ม → ลองใหม่ 1 ครั้งในงบ 45 วิ → template (งานไม่ล้ม);
  ส่ง LLM เฉพาะ อายุ เพศ BMI หมู่ คะแนน เมนู คำตอบ (ไม่มีชื่อ/อีเมล); log แค่โมเดล + เวลา; งานค้างตอน restart → FAILED;
  วิเคราะห์สำเร็จ → บันทึกน้ำหนัก/ส่วนสูง/อายุ/เพศกลับโปรไฟล์ถ้าต่าง
- [service/history/HistoryService] — สรุป/ตารางประวัติอ่านจาก eating_analysis (ล่าสุดของแต่ละวัน, สถานะตาม level); ลบ query user_meal_log เดิม
- [ProfileFields + frontend account] — เพศ "อื่นๆ" (other) บันทึก/แสดงได้ (DB ไม่มี CHECK เดิม ไม่ต้องแก้ schema)
- [frontend] — analysis.service.ts, shared/art-image (รูปที่ยังไม่มีไฟล์ → กรอบ path), /analysis (หน้าแรก + การ์ดสรุป donut/ผลต่าง),
  pages/analysis/{review (+ analysis-dialog 2 ขั้น), processing (poll 1.5 วิ, 60 วิ → ลองใหม่/กลับ), result}, routes (authGuard ยกเว้นหน้าแรก),
  หน้าประวัติ: วันที่ในตารางลิงก์ไป /analysis/result/:id
- เทสต์: `mvnw test` 155/155 (ใหม่: AnalysisRulesTest 7, AdviceServiceTest 8, AnalysisControllerTest 9; HistoryControllerTest เขียนใหม่ 8
  ใช้ MutableClock แทน mock Clock; AccountControllerTest เปลี่ยนค่าเพศผิดจาก "other" เป็น "x") · `ng build` ผ่าน (warning CSS 4kB) ·
  scraper 22/22 · Playwright ui_analysis 55/55 (ใหม่, LLM = mock_ollama 11501) · ui_history 50/50 (ปรับมาใช้ eating_analysis) ·
  ui_dashboard 13 · ui_profile 45 · ui_usermenu 27 · ui_password_otp 33 · ui_email_change 47 · ui_close 20 · ui_test3 48 · api_test3 49 ·
  api_random 47 · api_spin2 27 · ui_random 47 · ui_spin2 42 · ui_guest429 2 — ทุกชุดผ่าน
- แยกโควตาเทสต์: `quota_reset.py` (scratchpad) ทุกชุดที่ใช้การสุ่มแบบ guest ล้างโควตา GUEST/IP ของวันนี้เองตอนเริ่ม → รันต่อกันได้ไม่ต้องล้างด้วยมือ
- บั๊กที่เจอระหว่างเทสต์: radio ในแบบสอบถามไม่มี attribute name/value (ngModel กินไป) → กลุ่ม radio/คีย์บอร์ดไม่ทำงาน แก้ด้วย attr.name/attr.value
- เวลาจริงกับ qwen3.5:9b (โมเดลอุ่นแล้ว): เฉลี่ย 2.4 วิ/การวิเคราะห์ (1.9–3.1), LLM ตอบ 1.7–3.0 วิ, llm 5/5
- หลังเทสต์: ปิด backend 8082, frontend 4300, mock LLM 11501, Mailpit; ลบผู้ใช้ทดสอบที่ค้าง — DB + pgAdmin เปิดค้างไว้

## 2026-10-04 (ตรวจคำแนะนำจาก LLM + หน้า Dashboard)
- ยืนยัน V14: ไฟล์อยู่ใน db/migration และ flyway_schema_history มี version 14 success=t (installed 2026-10-04 02:55) — ตาราง eating_analysis* มีครบ
- [analysis-rules.yml `advice-check`] — คำที่ใช้ตรวจ: วลี "ครบ 5 หมู่" / "ไม่ครบ", คำว่า "ขาด", คำต่อหมู่ (ชื่อหมู่ + คำที่คนใช้จริง เช่น ผัก ผลไม้ ข้าว),
  ignore-words ("ขนม", "ไม่ขาด")
- [service/analysis/AdviceChecker] — REJECT (อ้างครบทั้งที่ขาด / อ้างไม่ครบทั้งที่ครบ → template ทันที), RETRY (บอกว่าขาดหมู่ที่มี /
  ไม่พูดถึงหมู่ที่ขาดเลย → ลองใหม่ 1 ครั้งในงบ 45 วิ แล้ว template); [AdviceService] prompt ระบุหมู่ที่มี/ขาดชัดเจน + ห้ามสรุปต่าง;
  log "LLM advice rejected: reason=... totalRejected=N" (ไม่มีข้อความ/ข้อมูลส่วนตัว)
- แก้บั๊กเดิม: template คำแนะนำได้ชื่อหมู่แทน key จึงไม่เคยใส่ประโยคตามหมู่ที่ขาด → Context มี presentKeys/missingKeys
- [service/history/DailyAnalyses] — "ผลวิเคราะห์ล่าสุดของแต่ละวัน" ใช้ร่วมกัน HistoryService + DashboardService (repo: findLatestIdPerDay)
- [api/dashboard + service/dashboard] — GET /api/users/me/dashboard?range=1d|7d → score/level, foodGroups (count, dots), groupStatus,
  mealCount, nutrients[{key,label,percent,detailText,status}] + nutrientBasis/nutrientNote, latestAnalysisId, advice; 400 range ผิด, 401
- ผลสำรวจ: ingredient_food_mapping = 0 แถว (ไม่มีปริมาณสารอาหารจริงต่อเมนู) → การ์ดสารอาหารใช้ "สัดส่วนหมู่อาหาร" (มื้อที่มีหมู่ ÷ มื้อทั้งหมด)
  ไม่มีหน่วยกรัม + หมายเหตุใต้หัวข้อ; config `dashboard` ใน analysis-rules.yml (ป้ายจำนวนหมู่, ลำดับ/ชื่อ/เกณฑ์ 60%)
- [frontend pages/profile/profile-dashboard.*, dashboard.service.ts] — แบนเนอร์ + สลับ 1 วัน / 7 วัน (เก็บใน ?range=7d), การ์ด 3 ใบ, donut 5 หมู่,
  การ์ดคำแนะนำ ("ดูผลวิเคราะห์" / "ไปวิเคราะห์"), empty state ทั้งหน้า; หน้าประวัติอ่าน ?range= จาก URL
- เทสต์: `mvnw test` 171/171 (ใหม่ AdviceCheckerTest 6, AdviceServiceTest +5 = 13, DashboardControllerTest 5) · `ng build` ผ่าน ·
  ui_dashboard_data 31/31 (ใหม่) · ui_analysis 55 · ui_history 50 · ui_dashboard 13 (ปรับ: หน้า "เร็ว ๆ นี้" แทนด้วยหน้าจริง) · ui_profile 45 ·
  ui_usermenu 27 · ui_password_otp 33 · ui_email_change 47 · ui_close 20 · ui_test3 48 · api_test3 49 · api_random 47 · api_spin2 27 ·
  ui_random 47 · ui_spin2 42 (รอบแรกในชุดใหญ่ timeout ครั้งเดียว รันซ้ำ 3 รอบผ่านทุกรอบ — น่าจะเป็นจังหวะเวลา) · ui_guest429 2
- qwen3.5:9b จริง 10 ครั้ง (ผ่านตัวตรวจใหม่): llm 10/10, ถูกตีกลับ 0, เฉลี่ย 4.2 วิ (ครั้งแรกโหลดโมเดล 14.6 วิ, ที่เหลือ ~3 วิ)
- แก้ระหว่างเทสต์: ตัวเลขกับหน่วยในการ์ดติดกัน ("3รายการ" — Angular ตัดช่องว่างระหว่าง element), การ์ดคำแนะนำบนมือถือถูกบีบ
- หลังเทสต์: ปิด backend 8082, frontend 4300, mock LLM, Mailpit — DB + pgAdmin เปิดค้างไว้; ผลวิเคราะห์ของบัญชี baba (ใช้งานจริง) ไม่แตะ

## 2026-10-04 (แนะนำเมนูด้วย AI แบบแชต /recommend/ai)
- สำรวจ: ปุ่ม "เริ่มการแนะนำ" หน้าหลักไป /ask-ai (หน้าเปล่า "reccommend works!"), /recommend ไม่มี route (แท็บ "แนะนำ" กดแล้วไม่ไปไหน);
  users.allergies = jsonb array (ว่างทั้งหมด, ยังไม่มี UI), diet_type = null ทั้งหมด; ราคา: มีแค่ราคาสินค้าวัตถุดิบ (product) ไม่มีราคาต่อเมนู
  → ไม่แนะนำตามงบ (บอกผู้ใช้ตรงๆ)
- [V15__ai_recommend.sql] — ai_recommend_history (user_id | anon_key, recipe_id, created_at, CHECK อย่างใดอย่างหนึ่ง, index 2 ตัว) +
  ai_chat_usage (โควตาแชต atomic แยกจากโควตาสุ่ม); ทดลองใน txn + rollback ก่อนวาง
- [ai-recommend-rules.yml] — โควตา (login 30 / guest 5 / IP 30), จำนวน (ค่าเริ่มต้น 1, กว้าง 3, สูงสุด 5), หน่วย, เลขไทย/คำ (list —
  Spring bind คีย์ไทยใน map ไม่ได้), คำปฏิเสธ, มื้อ, คำพ้องความชอบ, วัตถุดิบ, unsupported (งบ/แคลอรี่/แพลน), chip, เกณฑ์ pool, ช่วงพัก
- [service/airecommend] — ConditionParser (จำนวนเฉพาะคู่กับหน่วย/"ขออีก", คำปฏิเสธเป็นข้อห้ามแล้วลบออกก่อนหาเงื่อนไขบวก, history:
  ข้อห้ามสะสม เงื่อนไขบวกใช้ของข้อความล่าสุด), PoolBuilder (ข้อห้ามเด็ดขาด — "ไม่กิน X" เทียบวัตถุดิบที่เป็นอาหาร + วัตถุดิบที่ขึ้นต้นด้วย X,
  สิ่งที่แพ้เทียบทุกวัตถุดิบรวมเครื่องปรุง; ใกล้เคียงพอ = ตรง ≥ 1 เงื่อนไข และ ≥ 40% ของคะแนนสูงสุด; ผ่อนเงื่อนไขบวกทีละข้อ),
  RotationPicker (ยังไม่เคยแนะนำก่อนเสมอ → วนรอบ: ตัดช่วงพัก K = min(10, pool/2) + คำตอบก่อนหน้า, สุ่มจากครึ่งที่เห็นนานที่สุดก่อน,
  notice เริ่มวนรอบ / หัวข้อมีน้อยกว่าที่ขอ), เมนูชื่อเดียวกันหลายสูตรนับเป็นจานเดียว, AiAnswerWriter (prompt กัน injection,
  schema {offTopic, recipeIds, reply}, ตรวจ C5 + ตัด "(id: N)" + template + บอกเรื่องที่ทำไม่ได้), AiChatService (lock ต่อผู้ใช้,
  บันทึกเมนูที่แสดงจริง, log ไม่มีข้อความผู้ใช้), ConditionsToken (HMAC + หมดอายุ 24 ชม.), AiRecommendCleanupJob (guest > 30 วัน)
- [api/airecommend] — GET /api/recommend/ai/config, POST /api/recommend/ai/chat (login + guest cookie kr_anon, 429 AI_CHAT_LIMIT);
  like source "AI" (user_recipe_likes → ไปโผล่หน้าตรวจสอบของวิเคราะห์)
- [frontend pages/recommend/ai-chat, ai-recommend.service.ts] — แชต 4 สถานะ, chip, ช่องพิมพ์ติดล่าง (Enter/Shift+Enter, 300 ตัว, ตัวนับ),
  การ์ด 1 เมนู/หลายเมนู (grid 3 / มือถือเรียงลง), ขอเมนูอื่น, ถูกใจหลายเมนู, pop-up guest, aria-live; routes /recommend/ai,
  /recommend และ /ask-ai redirect; ปุ่มหน้าหลักชี้มาที่นี่
- เทสต์: `mvnw test` 206/206 (ใหม่: ConditionParserTest 7 (> 40 กรณี), RotationPickerTest 5, PoolBuilderTest 4, AiAnswerWriterTest 10,
  AiRecommendControllerTest 9) · `ng build` ผ่าน · ui_ai_chat 26/26 (ใหม่) · ชุดเดิม 16 ชุดผ่านทั้งหมด (ui_close ปรับ /ask-ai → /recommend/ai)
- qwen3.5:9b จริง 24 คำตอบ: เฉลี่ย 3.6 วิ (2.1–15.1 — ครั้งช้าคือโหลดโมเดล), llm 19/24, fallback 5/24 (ชื่อเมนูอื่นในคำตอบ 3,
  ราคา 1, พูดถึงสิ่งที่ไม่เอา 1); ถามคำเดิม 18 ครั้ง: 14 จานไม่ซ้ำ แล้ววนรอบคละ ไม่ติดกัน
- แก้หลังทดสอบจริง: เมนูต่างสูตรชื่อเดียวกันดูเหมือนซ้ำ → นับเป็นจานเดียว; LLM ใส่ "(id: 3)" ในคำตอบ → ตัดออก
- หลังเทสต์: ปิด backend 8082, frontend 4300, mock LLM, Mailpit; ลบข้อมูลเทสต์ (ผู้ใช้, ประวัติ guest, ตัวนับโควตา) — DB + pgAdmin เปิดค้างไว้

## 2026-10-04 (แนะนำเมนู AI: ระดับความตรงของวัตถุดิบ + ตัดประเภทเมนูที่ไม่ใช่มื้ออาหาร)
- [PoolBuilder, ai-recommend-rules.yml] — วัตถุดิบ/เมนูที่พูดถึงแยก 2 ระดับ: ตรงมาก = ชื่อสั้น / tag / วัตถุดิบลำดับ 1–2 ของสูตร
  (`main-ingredient-positions`), ตรงน้อย = วัตถุดิบลำดับหลัง / ชื่อยาว; คำที่เป็นส่วนของวัตถุดิบอื่นไม่นับ (`include-exceptions`
  ต่อคำ เช่น ฟักทอง ← เมล็ดฟักทอง, มะพร้าว ← น้ำมันมะพร้าว/น้ำตาลมะพร้าว, ปลา ← น้ำปลา, ไก่ ← ซุปก้อนรสไก่);
  มีเมนูตรงมาก >= 3 ชื่อ (`strong-match-min`) → pool มีเฉพาะกลุ่มตรงมาก
  (เหตุ: "อยากกินฟักทอง" เคยได้คุกกี้ธัญพืช/คอนเฟลกคาราเมล (เมล็ดฟักทอง) และบัวลอย/แกงป่า (ฟักทองเป็นวัตถุดิบรอง))
- [ai-recommend-rules.yml menu-categories, ConditionParser, Conditions] — ตัดเครื่องดื่ม 40, ค็อกเทล 16, ซอส/น้ำจิ้ม 5,
  เนย/ของทาขนมปัง 2, ผลไม้อบแห้ง 5, ขนมขบเคี้ยว 9 = 60 จาก 710 เมนู (บางเมนูอยู่ 2 ประเภท) ยกเว้นผู้ใช้พูดถึงเอง:
  words = ขอประเภทนั้น ("ขอเครื่องดื่ม"), allow-words = ปลดล็อกอย่างเดียว ("ของหวาน"/"ของว่าง" → ผลไม้อบแห้ง+ขนมขบเคี้ยว;
  "ค็อกเทล" ปลดล็อกเครื่องดื่มด้วยเพราะมี tag เครื่องดื่ม); "ไม่เอาเครื่องดื่ม" ไม่ปลดล็อก.
  ระบุจาก tag ก่อน (เครื่องดื่ม/ค็อกเทล/คุกกี้) — ซอส ของทาขนมปัง ผลไม้อบแห้ง ขนมขบเคี้ยวไม่มี tag เลยใช้ regex กับชื่อเมนู (config)
- [RotationPicker] — ตอนวนรอบส่งให้ LLM เลือกเฉพาะครึ่งที่เห็นนานที่สุด (ถ้าพอ): รอบทดสอบจริงพบว่า LLM เลือกเมนูที่ชอบซ้ำ
  และ "แกงเลียงใส่ฟักทอง" ไม่ถูกวนกลับมาเลยใน 11 ครั้ง
- เทสต์: `mvnw test` 212/212 (ใหม่: ConditionParserTest ประเภทเมนู, PoolBuilderTest 3, RotationPickerTest ตัวเลือกลำเอียง,
  AiRecommendControllerTest ข้อมูลจริง: ไม่มีเมนูในประเภทที่ตัดหลุดมา, pool ฟักทองเป็นกลุ่มตรงมาก, ขอเครื่องดื่มได้แต่เครื่องดื่ม)
- qwen3.5:9b จริง: "อยากกินฟักทอง" 18 ครั้ง → pool 9 สูตร / 7 จาน ทุกจานมีฟักทองเป็นวัตถุดิบหลัก; ครบ 7 แล้ววนรอบ แต่ละจาน 2–3 ครั้ง
  ไม่ติดกัน; 23 คำตอบ เฉลี่ย 2.8 วิ, llm 23/23
- ⚠️ ยังไม่มีผล: การกรองอาหารที่แพ้ (PoolBuilder ตัดเมนูที่มีสิ่งที่แพ้จาก users.allergies) — users.allergies ว่างทุกแถว
  และยังไม่มี UI ให้กรอก จึงยังไม่เคยตัดอะไรจริง (ต้องทำ UI/endpoint กรอกสิ่งที่แพ้ก่อน)
- พบระหว่างทาง (ยังไม่แก้): ชื่อสั้นของเมนูที่ขึ้นต้นด้วย "วิธีชง"/"แกะสูตร" กลายเป็น "วิธีชง"/"แกะสูตร" (name-prefixes ใน
  application.yml ไม่มีคำนี้) → แสดงชื่อผิด และการกันชื่อซ้ำนับเมนูเหล่านี้เป็นจานเดียวกัน; ผู้ใช้เทสต์ @example.com จากชุดเทสต์ auth/
  random/OTP เดิมค้างใน DB (283 คน, วันนี้ 22) — ไม่ได้ลบ

## 2026-10-04 (ชื่อเมนู, ของหวานที่ติด tag เครื่องดื่ม, ล้างบัญชีทดสอบ)
- [RecipePresentation, application.yml name-prefixes] — ตัดคำนำหน้าซ้ำจนหมด + ตัดตัวเลขนำเมื่อตามด้วยคำนำหน้า; เพิ่ม สูตรวิธีทำ แจกวิธีทำ
  แกะสูตร วิธีชง แจก. ชื่อที่แก้: วิธีชง×3 (คาปูชิโน่, โอเลี้ยงยกล้อ, โอเลี้ยง), แกะสูตร×2 (ซอสเคลือบไก่, ไก่ทอดสไตล์อเมริกัน),
  สูตรวิธีทำ×2 (ชาบูหม่าล่า, โรตีกรอบ), แจกวิธีทำ×2 (ปลาส้ม, หมูเค็มรสเด็ด), "แจก สูตร…" (บาร์บีคิวเสียบไม้),
  "แจกสูตร วิธีทำ…" (ไก่ทอดหาดใหญ่), "5 สูตรพิซซ่า" (พิซซ่า) = 12 เมนู. RecipeShortNameDataTest ตรวจทุกเมนูใน DB จริง
  (ไม่มีชื่อสั้นที่ขึ้นต้นด้วยคำนำหน้า/วิธี/แกะ/แจก หรือเป็นตัวเลขล้วน). ยังเหลือแบบอื่น (ไม่ใช่คำนำหน้า): "Butter Tteok" → "Butter"
  (ชื่ออังกฤษ 2 คำ), ชื่อที่มีเครื่องหมายคำพูด “…” ติดมา
- [ai-recommend-rules.yml drink_dessert, PoolBuilder] — ของหวานที่ติด tag เครื่องดื่ม 6 เมนู (ปังชา, ปังเย็นนมชมพู, เฉาก๊วยนมสด,
  ไข่มุกบราวน์ชูการ์, สตรอเบอร์รี่โยเกิร์ต, อาซาอิ) ปลดล็อกเมื่อขอ "ของหวาน"/"ขนมหวาน" ด้วย (field `releases: [drink]` —
  ประเภทที่ไม่ล็อกเอง แต่ปลดประเภทที่ระบุ); "ขอเครื่องดื่ม" ยังได้เมนูเหล่านี้ตามเดิม. นมเหนียวโกโก้/โอเลี้ยงยกล้อ (tag ของหวาน) ยังนับเป็นเครื่องดื่ม
- [AiRecommendControllerTest] — เทสต์วนรอบเทียบด้วยชื่อจาน (รอบใหม่อาจได้อีกสูตรของจานเดิม ซึ่งถูกต้อง)
- [backend tests: support/TestUsers + 7 controller tests + RandomSpinRollbackTest] — @AfterEach ลบผู้ใช้พร้อมตัวนับโควตา USER
  (random_spin_usage, ai_chat_usage ไม่มี FK — เดิมค้าง) + OTP ตามอีเมล และ sweep ชื่อ prefix+6 หลักที่ค้างจากรอบที่ถูก kill;
  แชต AI ลบตัวนับ GUEST ของ cookie ที่ได้; RandomSpinRollbackTest ลบแถวใน finally
- [ชุดเทสต์ API/Playwright 26 สคริปต์ ใน scratchpad + test_cleanup.py] — track(R): ลบบัญชี (ชื่อมี R, สร้างหลังเริ่มรอบ, อีเมล
  example.com/.org หรือไม่มี) + ตัวนับโควตา + OTP + ประวัติ guest ที่เกิดในรอบ ตอนจบทุกกรณี (exception/assert/Ctrl+C/SIGTERM);
  ถูก kill แบบ hard → รอบถัดไปลบให้จาก ledger. ทดสอบตัวเอง 5/5 (exception, kill, ไม่แตะบัญชีอีเมลอื่น)
  (ต้นเหตุบัญชีค้าง: ชุด api_random, api_spin2, api_test3, ui_test3, ui_random, ui_spin2, ui_guest429 ไม่ลบเลย และชุดอื่นลบตอนท้ายสคริปต์เท่านั้น)
- รันครบ 1 รอบ: `mvnw test` 213/213; Playwright/API 17 ชุดผ่านทั้งหมด (ui_analysis 1 ข้อ timing flake รอบแรก → รันซ้ำ 55/55;
  api_test3 ต้องเปิด Mailpit แบบไม่ใช้ --rm เพราะชุดนี้ stop/start Mailpit เอง และต้องตั้ง ip-max-requests=100 ให้ backend เทสต์ → 49/49);
  บัญชี @example.com ก่อน 283 → หลัง 283 (ไม่เพิ่ม), ledger ว่าง
- บัญชี @example.com ที่ค้าง 283 บัญชี: pg_dump แล้ว (database/backup/mealrec_before_example_cleanup_2026-10-04_0745.dump),
  ทดลองลบใน transaction + ROLLBACK แล้ว — รออนุมัติ (ยังไม่ลบ)
- [test_cleanup.py] — เพิ่ม: ตัวนับโควตา USER ที่ไม่มีเจ้าของและถูกใช้ในรอบนี้ก็ลบด้วย (สคริปต์ที่ลบผู้ใช้เองก่อนจบทำให้ตัวนับค้าง — พบ 1 แถวจากรอบรัน)
  ทดสอบตัวเองเพิ่ม 2/2; การทดลองลบบัญชีค้างรวมตัวนับ USER ที่ไม่มีเจ้าของ (ai_chat_usage 29 แถว) ด้วย — รออนุมัติ

## 2026-10-04 (ลบบัญชี @example.com, ชื่อสั้นอังกฤษ/เครื่องหมายคำพูด)
- [DB] — ลบบัญชี @example.com 283 บัญชีตามที่อนุมัติ (pg_dump ก่อน: database/backup/mealrec_before_example_delete_2026-10-04_0818.dump):
  users 283, refresh_tokens 381, random_spin_history 367, password_reset_otp 141, random_spin_usage 104, user_recipe_likes 77,
  password_reset_token 38, ai_chat_usage 29 (ตัวนับ USER ไม่มีเจ้าของ); ข้อมูลเมนู/eating_analysis ไม่เปลี่ยน (ตรงกับที่ทดลอง).
  เหลือ 26 บัญชี (example.com = 0); baba, kumo, nana, test888 ยังอยู่
- บัญชีทดสอบไม่มีอีเมล 22 บัญชี (noemail×9, uitest×6, John4751/John01x4751/John3477/John01x3477, Ui3094, Ui5567, testuser3672):
  pg_dump แล้ว (database/backup/mealrec_before_noemail_cleanup_2026-10-04_0819.dump), ทดลอง + ROLLBACK → users 22, refresh_tokens 37
  ตารางอื่น 0 — รออนุมัติ
- [RecipePresentation] — ชื่อสั้น: ชื่อในเครื่องหมายคำพูดใช้ข้อความข้างใน (“สังขยาฟักทอง” → สังขยาฟักทอง, 14 เมนู) และตัดเครื่องหมาย
  ที่ขอบชื่อเสมอ; ชื่ออังกฤษหลายคำใช้คำอังกฤษที่ติดกันจนถึงคำไทย (Butter Tteok, Blue Margarita, Jalapeno Grapefruit Margarita,
  Margarita Basic, Watermelon Margarita; B-52, Ratatouille เหมือนเดิม). RecipeShortNameDataTest ตรวจทุกเมนูเพิ่ม 2 กรณีนี้
  (ไม่มีเครื่องหมายคำพูดที่ขอบชื่อ, ไม่ตัดกลางชื่ออังกฤษ). `mvnw test` 213/213
- [DB] — ลบบัญชีทดสอบไม่มีอีเมล 22 บัญชีตามที่อนุมัติ (pg_dump ก่อน: database/backup/mealrec_before_noemail_delete_2026-10-04_0826.dump):
  users 22, refresh_tokens 37, ตารางอื่น 0 (ตรงกับที่ทดลอง). เหลือ 4 บัญชี: baba, kumo, nana, test888; ข้อมูลเมนูไม่เปลี่ยน

## 2026-10-04 (หน้าวิเคราะห์ตอนไม่ login → หน้าชวนเข้าสู่ระบบ ร่วมกับหน้าประวัติ)
- [shared/guest-empty-state] — component ใหม่ (input: title, subtitle, returnUrl, breadcrumb, showRegister): ภาพสมอง
  images/history/brain.png (ไม่มีไฟล์ → กรอบบอก path), หัวข้อ, คำรอง, ปุ่ม "เข้าสู่ระบบ" (→ /login?returnUrl=…),
  ลิงก์ "ยังไม่มีบัญชี? สมัครสมาชิก" (→ /register?returnUrl=…); breadcrumb ใส่เมื่อเป็นเนื้อหาหลักของหน้า
- [pages/homes/analysis] — ไม่ login: แถบ "วิเคราะห์" + "ไม่สามารถวิเคราะห์ได้" แทนหน้าแรก (ไม่มีแถบ 5 หมู่/ปุ่มเริ่ม/การ์ดสรุป,
  ไม่เรียก /api/analyses); returnUrl รับเฉพาะ /analysis… ไม่งั้น /analysis. login แล้วเหมือนเดิม
- [auth.guard loginOrGuestPage, app.routes] — /analysis/review|processing/:id|result/:id ไม่ login → /analysis?returnUrl=<หน้าเดิม>
  (เดิม → /login)
- [pages/homes/history] — ใช้ guest-empty-state (+ ลิงก์สมัคร) ลบ template/CSS/goLogin เดิมที่ซ้ำ; หน้าตาเหมือนเดิม
- [auth-return.service safeReturnUrl, login, register] — ตรวจ returnUrl จุดเดียว (path ภายในเว็บเท่านั้น); register รับ ?returnUrl=
  (สมัครเสร็จกลับหน้าเดิม ไม่มี → หน้าหลักตามเดิม) และสลับ Login ↔ Register พา returnUrl ไปด้วย
- เทสต์: ui_analysis 68/68 (ส่วน guest เขียนใหม่ตามสเปก: หน้า A, สี/ขนาด, 390px ไม่ล้น, login/สมัครกลับ /analysis,
  /analysis/review|processing|result ตรง ๆ → หน้า A → login → กลับหน้าเดิม, ไม่มี request /api/analyses; แก้ flaky ที่รอ "กำลังโหลด...")
  ui_history 52/52 (+ ใช้ component ร่วม, ลิงก์สมัคร); ชุดเดิมทั้ง 17 ชุดผ่าน; ng build ผ่าน; บัญชีก่อน/หลังรัน 4 = 4

## 2026-10-08 (แชต AI: ขอหลายมื้อในข้อความเดียว — Bug #1)
- root cause: ConditionParser หยุดที่มื้อแรกที่เจอ (`break outer`) และ Conditions.mealTime เก็บได้มื้อเดียว + count = 1
  → "ขอเมนุ เช้า กลาง วันเย็น ไม่เอาของหวาน" ได้ meal=breakfast requested=1 (log จริง); "ไม่เอาของหวาน" กรองจริง (exclude sweet)
- ขั้น 1 [ConditionParser, Conditions, AiRecommendProperties, ai-recommend-rules.yml, PoolBuilder.with] — Conditions.meals
  (ทุกมื้อตามลำดับที่พิมพ์; mealTime คงไว้ = มื้อเดียว, token เก่าอ่านได้), คำมื้อเว้นวรรคแทรกได้ ("กลาง วัน"), "กลาง" นับเมื่อ
  ยืนเดี่ยว (meal-standalone-words — "อาหารภาคกลาง" ไม่ใช่มื้อ), ทั้งวัน/ทุกมื้อ/ครบ 3 มื้อ (meal-all-day-words, ไม่รวมมื้อดึก), ค่ำ = เย็น,
  typo-fixes (เมนุ→เมนู, มือเช้า→มื้อเช้า, เทียง→เที่ยง ...); หลายมื้อ → count ต่อมื้อ สูงสุด 3 (max-count-per-meal) + แจ้ง;
  มื้อเดียว/ไม่ระบุ = เหมือนเดิม. ConditionParserTest +7 (15 ข้อ) · mvnw test 220/220
- ขั้น 2 [PoolBuilder, AiChatService, AiAnswerWriter (multiTemplate/writeMulti), AiRecommendController] — หลายมื้อ: ต่อมื้อสร้าง pool
  แบบมื้อบังคับ (strictMeal: ต้องตรง tag ของมื้อ, ไม่ผ่อนเรื่องมื้อ; เงื่อนไขบวกอื่นยัง "ใกล้เคียงพอ" แบบเดิม) → RotationPicker →
  โค้ดเลือกเมนูเอง ไม่ซ้ำข้ามมื้อ (id + ชื่อจาน) → บันทึกทุกเมนูที่แสดง (เวลาเดียวกัน) → response.groups [{meal, label, recipes,
  notFound}] + recipes รวม (compatible); มื้อที่ไม่เหลือเมนู (ข้อห้าม/แพ้) → notFound + notice "ไม่พบเมนูสำหรับ…ตามเงื่อนไข"
  (ไม่เติมเมนูอื่น); ไม่พบทุกมื้อ → ตอบสุภาพ. "ขอเมนูอื่น" ของมื้อเดียว: request meal + excludeIds (เมนูที่กำลังแสดง) — ไม่นับโควตา,
  meal นอก token → 400. log: meals=[...] perMeal=[meal:shown/requested(pool n)]. ขั้นนี้ข้อความตอบเป็น template (LLM ในขั้น 3)
  เทสต์: AiChatServiceMultiMealTest 5 (ไม่พบบางมื้อ/ทุกมื้อ, ไม่ซ้ำข้ามมื้อ, ขอเมนูอื่นต่อมื้อ, มื้อเดียวทางเดิม), PoolBuilderTest +1,
  AiRecommendControllerTest +4 (DB จริง: 3 มื้อไม่มีของหวาน/1 โควตา/บันทึกครบ/log, มื้อเดียว-ไม่ระบุรูปแบบเดิม, ทั้งวัน/เที่ยงกับเย็น/
  จำนวน 2 และ cap 3, ไม่เอาหมูทุกมื้อ, ไม่พบทุกมื้อ) · mvnw test 230/230
- ขั้น 3 [AiAnswerWriter.writeMulti, AiChatService] — Option B: LLM ได้เมนูที่โค้ดเลือกแล้วตามมื้อ (ชื่อเท่านั้น ไม่มี id) +
  มื้อที่ไม่พบ + เงื่อนไข → เขียนข้อความรวม schema {reply}; ตรวจ: ไทย, ≤ 450 ตัว, ไม่มีราคา/แคลอรี่, ไม่เอ่ยชื่อเมนูอื่นในระบบ
  (ชื่อ ≥ 4 ตัว ที่ไม่ใช่ส่วนของเมนูที่เลือก), ไม่พูดถึงของที่ไม่เอาโดยไม่มีคำปฏิเสธ → ไม่ผ่าน/LLM ล่ม/ปิด = template;
  มื้อที่ไม่พบแต่คำตอบไม่บอก → เติมประโยค; ไม่พบทุกมื้อ → template ไม่เรียก LLM. เทสต์ AiAnswerWriterTest +5,
  AiRecommendControllerTest (mock LLM ตอบ {reply} → source=llm) · mvnw test 235/235
- ขั้น 4 [frontend ai-recommend.service.ts, pages/recommend/ai-chat (ts/html, ai-chat-meals.css ใหม่)] — response.groups →
  การ์ดแยกตามมื้อ (หัวข้อมื้อ, 1440 เรียงแนวนอน / 760 ลงไปเรียงลง), ปุ่ม "ขอเมนูอื่น" + "ถูกใจเมนูนี้" ต่อมื้อ; ขอเมนูอื่นแทนที่เฉพาะการ์ด
  มื้อนั้น (ส่ง meal + เมนูที่กำลังแสดง) ทีละมื้อ (ระหว่างโหลดปุ่มทุกมื้อกดไม่ได้); มื้อที่ไม่พบ → "ไม่พบเมนูสำหรับ…ตามเงื่อนไข" ในการ์ด
  (ไม่ซ้ำในรายการแจ้งเตือน); มื้อเดียว/ไม่ระบุ = หน้าตาเดิม (การ์ดใช้ ng-template ร่วมกัน). mock_ollama ตอบ schema {reply}
  เทสต์: ui_ai_chat 38/38 (+12), Playwright/API ครบ 17 ชุดผ่าน (ui_analysis/ui_history แก้เช็กรูปให้รับได้ทั้งไฟล์จริงและ placeholder
  เพราะเจ้าของวางรูปแล้ว), ng build ผ่าน, บัญชีก่อน/หลัง 4 = 4
- qwen3.5:9b จริง (8080) 10 คำขอ: source=llm ทั้งหมด 0.8–2.2 วิ — "ขอเมนุ เช้า กลาง วันเย็น ไม่เอาของหวาน" → ไข่ลูกเขย / พะแนงหมู /
  เคาหยก; ขอ 5 เมนูเช้ากับเย็น → มื้อละ 3 + แจ้ง; ขอเมนูอื่นมื้อกลางวัน → ไข่ตุ๋นมาม่า (ไม่นับโควตา)
- ขั้น 5.1 [PoolBuilder.matchesPreference, AiRecommendProperties, ai-recommend-rules.yml] — ความชอบของเมนูเทียบ tag หรือ "ชื่อเมนูสั้น"
  ด้วย preference-name-words (แยกจาก preference-words ที่อ่านข้อความผู้ใช้ — "อยากกินหวานๆ" ยังเป็น sweet) แทนชื่อบทความเต็ม
  (คำโปรย "เปรี้ยวหวาน/หวานมัน/แซ่บ" ทำให้ตัดผิด); sweet = ของหวาน ขนม เบเกอรี่ เค้ก + ยกเว้น ขนมจีน ขนมจีบ ขนมเบื้องญวน ขนมผักกาด;
  spicy เพิ่มชื่ออาหาร ต้มยำ กะเพรา แกงป่า คั่วกลิ้ง ฉู่ฉี่ ขี้เมา พริกแกง หม่าล่า ลุยสวน ต้มโคล้ง ต้มเล้ง โป๊ะแตก ลาบ;
  sour เพิ่ม ต้มยำ แกงส้ม แป๊ะซะ มะนาว ยำ. ก่อน → หลัง: spicy 165→146, sour 99→97, sweet 190→135, salty 21→8, clean 71→66,
  stir_fry 130→129, fried 126→124, soup_curry 151→144, noodle 64→60 (รายการเปลี่ยนสถานะครบ: PreferenceNameMatchDataTest เขียน
  target/preference-name-report.txt). เทสต์ข้อมูลจริง 5: ไม่เอาของหวานไม่ตัดแกงเขียวหวาน/ผัดเปรี้ยวหวาน/ขนมจีนน้ำยาปู/ต้มโคล้ง
  แต่ตัด tag ของหวานครบ, ไม่เผ็ดไม่ตัดเพราะคำโปรย, ไม่เผ็ดไม่คืนต้มยำ/กะเพรา/แกงป่า/คั่วกลิ้ง/ขี้เมา/หม่าล่า (มื้อเดียว+หลายมื้อ),
  ไม่เปรี้ยวไม่คืนต้มยำ/แกงส้ม · mvnw test 240/240
- ขั้น 5.2 [AiRecommendProperties.MealTime, PoolBuilder.inMeal, ai-recommend-rules.yml] — มื้อเช้าไม่รวม "อาหารจานเดียว" + exclude-tags
  (เมนูแกง, เมนูข้าวราดแกง, เมนูต้ม, เมนูกับข้าว); keep-tags [เมนูอาหารเช้า] และ keep-name-patterns [^ไข่, ^ข้าวไข่ข้น] ชนะ
  exclude-tags แต่ไม่ชนะข้อห้ามผู้ใช้ (ตรวจใน forbidden แยก). ใช้ทั้งแบบมื้อเดียว (คะแนน) และหลายมื้อ (มื้อบังคับ).
  keep ดึงกลับ 11: ข้าวไข่ข้น (3), ไข่ดาวน้ำ, ไข่พะโล้, ไข่ลูกเขย, ไข่เค็ม, ไข่เจียว (4). กองมื้อเช้า (ไม่มี/ไม่เอาหมู/ไม่เผ็ด/
  ไม่เอาของหวาน/ไม่เอาหมู+ไม่เผ็ด) 182/118/152/174/96 → 77/48/75/69/46; กลางวัน 196/123/150/196/92 และเย็น 241/159/169/239/110
  เท่าเดิม. MealTagDataTest 3 (กอง ≥ 15, แกงส้มชะอมกุ้งไม่ใช่มื้อเช้า, ข้าวต้ม/โจ๊ก/ไข่เจียว/ไข่ลูกเขย/ข้าวไข่ข้นอยู่, keep ไม่ชนะ
  ไม่เอาหมู/ไม่เผ็ด); AiChatServiceMultiMealTest ปรับเมนูสังเคราะห์ตามกฎใหม่ · mvnw test 243/243
- ขั้น 5.3 [ai-recommend-rules.yml preference-name-words.spicy] — เพิ่ม ผัดฉ่า ผัดพริกสด ราดพริก จัมปง สะตอผัด น้ำพริก (ไม่เพิ่มปลาสามรส):
  spicy 146 → 153 (เดิม 165 จากคำโปรย); ต่อคำ ผัดฉ่า 1, ผัดพริกสด 1, ราดพริก 2, จัมปง 1, สะตอผัด 1, น้ำพริก 12 (น้ำพริกทุกชนิด
  ส่วนใหญ่มี tag เมนูน้ำพริกอยู่แล้ว) ไม่ตรงเครื่องดื่ม/ซอส. ยังหลุด 16: กุ้งผัดพริกเกลือ กุ้งอบเกลือ ข้าวผัดเกาหลี ข้าวผัดแหนม ทาโก้
  น้ำจิ้มซีฟู้ด ปลาสามรส ปลาหมึกนึ่งมะนาว หมูย่างเกาหลี เป็ดย่างเกลือ เลมอนอบแห้ง แกงปูใบชะพลู แกงส้มยอดมะพร้าว ไก่นึ่งสมุนไพร
  ไก่น้ำแดง ไส้กรอกแดงทอด. เทสต์ "ไม่เผ็ด" ไม่คืนผัดฉ่า/ราดพริก/จัมปง/น้ำพริก (มื้อเดียว+หลายมื้อ) · mvnw test 243/243
- ขั้น 5.4 [ConditionParser, AiRecommendProperties, ai-recommend-rules.yml meal-repeat-ignore-words] — คำมื้อใน
  meal-repeat-ignore-words ([เย็น]) ที่มี ๆ ต่อท้าย (รวม "เย็น ๆ") ไม่นับเป็นมื้อ: "ขอเครื่องดื่มเย็นๆ" = เครื่องดื่ม ไม่ใช่มื้อเย็น;
  เย็น/วันเย็น/มื้อเย็น/เช้ากับเย็น/ค่ำๆ/เช้าๆ ยังเป็นมื้อตามเดิม (ค่ำๆ เช้าๆ = ช่วงเวลา) · mvnw test 244/244
- ขั้น 5.5 [AiAnswerWriter.foreignScript] — คำตอบ LLM ที่มีอักษร CJK (จีน Han, ญี่ปุ่น Hiragana/Katakana, เกาหลี Hangul) → ไม่ผ่าน
  (rejected=reply-foreign-script ใน log) แล้วใช้ template — ใช้ทั้งแบบมื้อเดียว, หลายมื้อ และตอบนอกเรื่อง; ยกเว้นตัวอักษรที่อยู่ในชื่อเมนู
  ที่โค้ดเลือกเอง (DB มี 4 เมนูที่ชื่อเต็มมีอักษรเกาหลี: โฮต๊อก 호떡, จิมดัก 찜닭, จัมปง 짬뽕, จับแช 잡채) หรือในข้อความผู้ใช้.
  ตรวจแล้ว template ทุกแบบไม่มี CJK. เทสต์ AiAnswerWriterTest +3, AiRecommendControllerTest +1 (log มีเหตุผล) · mvnw test 248/248
  (พบจากรอบยิงจริง: "อยากกินหวานๆ" → "...นุ่ม糯อร่อยมาก")
- ขั้น 5.6 [docs/AGENTS.md §3.1] — known limitations ของแชตแนะนำเมนู AI (ความชอบจากชื่อสั้น/tag, รสชาติเป็น "ใกล้เคียงพอ",
  กฎมื้อเช้า, โจ๊กเป็นมื้อเย็นได้, ของหวานติด tag เครื่องดื่ม, meal-repeat-ignore-words เฉพาะ "เย็น", ตัวกัน CJK, ui_spin2 flake)
- ui_spin2 / ui_guest429 flake: ตรวจด้วย worktree baseline ed9e6ff (ก่อน Bug #1) — รอบที่ใช้ได้ 3 รอบ: baseline ล้ม ui_spin2 1/1,
  current ผ่าน ui_spin2 2/2 แต่ล้ม ui_guest429 1/2 ด้วยสาเหตุเดียวกัน (สคริปต์เติมช่อง login ก่อนฟอร์มพร้อม → "กรุณากรอก Username")
  = ปัญหาเดิมในสคริปต์ ไม่ใช่จาก Bug #1 (รอบ 4–5 ใช้ไม่ได้: รันซ้อนตอนลบ worktree). แก้สคริปต์ (scratchpad login_helper.fill_login:
  รอช่อง visible/enabled + ตรวจค่า) → ui_spin2 5/5, ui_guest429 5/5; หลัง commit CJK ชุด Playwright/API ครบ 17/17 ผ่าน
  (สคริปต์อยู่ใน scratchpad ของ agent ไม่อยู่ใน repo จึงไม่มี commit)

## 2026-10-09 (สรุป Bug #1, เปรียบเทียบโมเดล, แก้บั๊ก CJK ในผลวิเคราะห์ และ "งบ"/"แคล")
- [Bug #1 แชต AI หลายมื้อ — สรุป commit] รายละเอียดแต่ละขั้นอยู่ในหัวข้อ 2026-10-08 ข้างบน. commit ของ Bug #1 10 ตัว:
  a6335b3 (1/5 แปลงหลายมื้อ), 31a2c24 (2/5 เลือกเมนูต่อมื้อ), 1949205 (3/5 LLM เขียนข้อความ โค้ดตรวจ), bf57e5b (4/5 หน้าเว็บแยกมื้อ),
  eaf0f3a (5.1 ความชอบจากชื่อสั้น), b883a82 (5.2 กฎมื้อเช้า), b9591d9 (5.3 ชื่อเมนูเผ็ด), 68dde6b (5.4 "เย็นๆ"), 0f3d63b (5.5 กัน CJK แชต),
  22544ab (5.6 docs) — รวมกับ ed9e6ff (guest empty state, ก่อน Bug #1) = 11 commit ที่ยังไม่ push. ตรวจ HEAD บน worktree สะอาด:
  backend test 248/248, ng build ผ่าน
- [compare/, Compare.md — เปรียบเทียบ qwen3.5:9b กับ qwen2.5:7b] ผ่าน backend จริง (8082 + proxy เปลี่ยน model/think/options) 18 บล็อก:
  C1 qwen2.5, C2 qwen3.5 ค่าเท่ากัน, C2b qwen3.5 ค่าจริงของระบบ (5 รอบ), C3a/C3b เปิดโหมดคิด (ชุดย่อย 2/1 รอบ); ต่อบล็อก แชต 40 +
  ขอเมนูอื่น 4 + ข้อความจริงจากเพื่อน 20 + วิเคราะห์ 16; คำขอ LLM 1,444. ตัวชี้วัดกำหนดล่วงหน้า (compare/PRIMARY_METRICS.md) และล็อก
  ตัววิเคราะห์ด้วย SHA-256. ผลหลัก: ละเมิดข้อห้ามไม่ต่างอย่างมีนัยสำคัญ; fallback แชตมื้อเดียว C2b 18.6% vs C1 12.9% ไม่ต่างอย่างมี
  นัยสำคัญ (C2 30.3% — เลือกเมนูเกินจำนวน); วิเคราะห์: template C2b 5% vs C1 21%; qwen2.5 หลุดอักษรจีน 9% ในข้อความดิบ;
  เปิดโหมดคิด = คำตอบว่าง 100%. สุ่มตรวจมือพบตัวตรวจอัตโนมัติหลายตัว (ข้อความเอ่ยของห้าม, ข้ออ้างไม่ตรง DB, วินิจฉัย) ธงผิดเกือบทั้งหมด
  → รายงานไว้ใน Compare.md 5.8 และแยกค่าที่แก้ภายหลัง (posthoc_fixes.py). ยังไม่ commit (รอเจ้าของเลือกไฟล์)
- [AdviceChecker, AdviceService] (182aea3) ผลวิเคราะห์พฤติกรรมการกินไม่มีตัวกัน CJK — การเปรียบเทียบพบอักษรจีนถึงผู้ใช้ 7/160
  ("…继续保持แบบนี้…"). เพิ่ม check(…, menuNames): มีอักษร CJK ที่ไม่อยู่ในชื่อเมนูที่ส่งให้ LLM → REJECT (reason=advice-foreign-script)
  ใช้ template ทันที. template ทุกแบบไม่มี CJK (มีเทสต์). เทสต์ +6
- [AiRecommendProperties.Unsupported, ConditionParser, AiAnswerWriter.withUnsupported, ai-recommend-rules.yml] (95e6eef) "งบ" ตรงข้างใน
  "ท้อง|บ้าง" ("มีอะไรที่กินแล้วไม่หนักท้องบ้าง" ได้ประโยคเรื่องงบ) และ "แคล" ตรง "แคลเซียม". เพิ่ม patterns (regex, ค่าเริ่มต้นว่าง)
  ให้หัวข้อที่ทำไม่ได้: budget "งบ" ต้องตามด้วยเว้นวรรค/จบข้อความ/ตัวเลข/,.!? หรือคำที่กำหนด; calories แคล(?!เซียม); parser และ
  withUnsupported ใช้ Unsupported.matches() ร่วมกัน; regex ผิด → แอปล้มตอนโหลด config พร้อมบอกหัวข้อ/pattern. สแกนชื่อเมนู ชื่อวัตถุดิบ
  และ compare/cases.json: ตรงถูก 4, เลิกตรงผิด 26, ไม่พบที่ควรตรงแต่ไม่ตรง. เทสต์ +5 · mvnw test 259/259 (worktree แยก ไม่แตะ 8080).
  ยิงจริง qwen3.5:9b (8082, บัญชีทดสอบ FixB4837 4 ข้อความ ลบแล้ว): "ไม่หนักท้องบ้าง" ไม่มีเรื่องงบ, "งบ 50 บาท" แจ้งงบ,
  "แคลเซียมสูง" ไม่มีเรื่องแคลอรี่, "แคลต่ำๆ" แจ้งไม่มีข้อมูลแคลอรี่
- [ai-recommend-rules.yml, ConditionParserTest, AiAnswerWriterTest] (a7cdc41) ขยายคำต่อท้าย "งบ" (ต่อ|เยอะ|สูง|พอ|นิด|ร้อย|ห้า|สิบ),
  "ประหยัด" นับเป็นงบยกเว้น ประหยัดเวลา/แก๊ส/ไฟ/พลังงาน/น้ำ/ต้นทุน, kcal ไม่สนตัวพิมพ์ (7 วัน/แพลน ไม่เปลี่ยน). สแกนซ้ำไม่พบ
  false positive ใหม่. mvnw test 259/259 (worktree แยก). ยิงจริง 8082 (บัญชีทดสอบ ลบแล้ว): "ขอเมนูเที่ยง ประหยัดเวลา" → llm
  ไม่มีเรื่องงบ; "ขอเมนูเที่ยง งบเยอะหน่อย" → แนะนำเมนู + "ตอนนี้ยังแนะนำตามงบประมาณไม่ได้".
  (bf715ca) เทสต์ AiRecommendControllerTest มื้อหลายมื้อ "ไม่เอาของหวาน" ใช้นิยามหวานแบบ step 5.1 (tag + ชื่อสั้น) แทนชื่อบทความ
  — แก้เทสต์ล้มเป็นบางครั้ง ("ซุปกระดูกหมู หอมหวาน"), ไม่แตะโค้ดหลัก
- [compare/, .gitignore] (a3f7fb3) commit ชุดเปรียบเทียบโมเดล: สคริปต์, ชุดทดสอบ/ตัวชี้วัดล่วงหน้า/ANALYSIS_LOCK/ENV/CHECKER_REVIEW,
  raw/derived/{metrics.json,tables.md,posthoc.json}, spot_check/, Compare_formal_backup.md (~0.8 MB). run.py รหัสผ่านบัญชีทดสอบ
  เปลี่ยนเป็นสุ่มตอนรัน (หรือ env CMP_TEST_PASSWORD) — บันทึก Amendment 3 ใน ANALYSIS_LOCK.txt ไม่ทับ hash เดิม.
  ไม่ commit: raw/ ส่วนที่เหลือ (log ดิบ ~33 MB, .gitignore), blind_eval.csv/blind_key.csv (ของเจ้าของ), Compare.md
- [Compare.md] เขียนใหม่ทั้งฉบับแบบอ่านง่ายจากมุมผู้ใช้ (ไม่ commit; ฉบับทางการเดิมอยู่ที่ compare/Compare_formal_backup.md):
  ข้อความจริง 20 ข้อ เทียบรายข้อ (รอบ 1) โดย Claude Code อ่านเอง — qwen3.5 ดีกว่า 10 (4 ข้อเล็กน้อย), qwen2.5 ดีกว่า 1, เท่ากัน 8,
  ตัดสินไม่ได้ 1 (R14). พบปัญหาของระบบ: "หลังข้าว" ถูกอ่านเป็นอยากได้ "ข้าว" ทำให้ไม่มีของหวานในตัวเลือก (R13)

## 2026-10-09 (งานสุดท้ายของ LLM: อ้างสารอาหาร, "หลังข้าว")
- [AiAnswerWriter, AiRecommendProperties, ai-recommend-rules.yml] (4a99321) LLM ฝั่งแชตอ้างข้อมูลที่ระบบไม่มี
  ("…มีแคลเซียมสูง"). แก้ 3 ชั้น: prompt (มื้อเดียว+หลายมื้อ) ห้ามพูดถึงสารอาหาร/แคลอรี่/สรรพคุณ; ตัวตรวจคำตอบ
  nutrition-claim-words → template (reply-unsupported-nutrition) ยกเว้นคำในชื่อเมนูที่เลือก, ชื่อวัตถุดิบทั้งชื่อ, และคำหลัง
  "ไม่มีข้อมูล/ยังไม่…"; หัวข้อทำไม่ได้ใหม่ nutrients (แคลเซียมย้ายจาก "ไม่นับ" มาเป็น nutrients). รันตัวตรวจกับคำตอบเดิม
  870 ข้อความใน compare/raw: ปฏิเสธเพิ่ม 31 (qwen3.5 19/568, qwen2.5 12/302) จับถูกทั้งหมด. AdviceChecker/ฟีเจอร์วิเคราะห์ไม่แตะ.
  ยิงจริง 8082 (บัญชีทดสอบ ลบแล้ว): แคลเซียมสูง/โปรตีนสูงๆ → ไม่อ้างสารอาหาร + แจ้ง "ตอนนี้ยังไม่มีข้อมูลสารอาหารของเมนู"
- [ConditionParser, ai-recommend-rules.yml timing-phrase-patterns] (210c080) "อยากกินหวานๆ หลังข้าว" ถูกอ่านเป็น include
  "ข้าว" → pool จำกัดเฉพาะเมนูที่ข้าวตรงมาก (254 เมนู หวานแค่ 11, เลือกแบบสุ่ม) จึงไม่ได้ของหวาน. ตัดวลี
  (หลัง|ก่อน)(กิน|ทาน)?(ข้าว|อาหาร) ก่อนหาเงื่อนไข → pool = ของหวาน 117 เมนู. เทียบ Conditions 524 ข้อความก่อน/หลัง:
  เปลี่ยนเฉพาะข้อความที่มีวลีนี้ (ใน cases.json มี R13 ข้อเดียว). ยังไม่แก้: "หลังมื้อเย็น" (ได้มื้อเย็น → pool ปนอาหารคาว),
  "เบื่อข้าวผัด" ไม่ใช่คำปฏิเสธ. mvnw test 266/266 (worktree แยก)
- [หมายเหตุ compare/ANALYSIS_LOCK.txt] hash ใน ANALYSIS_LOCK.txt คำนวณจากไฟล์ในเครื่อง Windows (บางไฟล์ CRLF)
  ถ้า clone ใหม่ต้องเทียบด้วยปลายบรรทัดแบบเดียวกัน (core.autocrlf=true จะเปลี่ยนไฟล์ LF เป็น CRLF)
- [ConditionParser, ai-recommend-rules.yml negation-prefixes/negation-not-after] (c0cc980) "เบื่อ" = คำปฏิเสธแบบเดียวกับ
  "ไม่เอา": "อยากกินข้าวแต่เบื่อข้าวผัดแล้ว" → อยากได้ [ข้าว] ไม่เอา [ข้าวผัด] (เดิมอ่านเป็นอยากได้ข้าวผัด). ข้อห้ามมาจาก
  คำวัตถุดิบ/เมนู/ความชอบที่ระบบรู้จักเท่านั้น ("เบื่อจัง", "เบื่ออะไรเดิมๆ", "เบื่ออาหาร" ไม่มีข้อห้าม); "ไม่เบื่อ"/"ไม่เคยเบื่อ"
  ไม่นับ. เทียบ Conditions 524 ข้อความ: เปลี่ยนเฉพาะ 2 ข้อความที่มี "เบื่อ". mvnw test 267/267 (worktree แยก)
- [AiAnswerWriter, ai-recommend-rules.yml reply-negation-words] (18d3d64) หลังข้อบน LLM ทวน "เบื่อข้าวผัด" ในคำตอบ →
  ตัวตรวจถือว่าเสนอของที่ไม่เอา → template ทุกครั้ง (ยิงจริง 2/2). "เบื่อ" ก่อนคำที่ไม่เอานับเป็นการปฏิเสธ — คำตอบที่เสนอ
  ของที่ไม่เอายังไม่ผ่าน. mvnw test 268/268; ยิงจริง 8082 qwen3.5 (บัญชีทดสอบ ลบแล้ว): "อยากกินข้าวแต่เบื่อข้าวผัดแล้ว" →
  ข้าวห่อใบบัว (llm), "เบื่อหมูแล้ว ขอเมนูเย็น" → ยำปลาสลิด (llm)

### ข้อจำกัดที่ยอมรับ (ไม่แก้)
- ไม่ค้นหาตามชื่อเมนูตรงตัว — "ข้าวหมูกรอบ" ถูกแยกเป็น ข้าว + หมู (ยิงจริงได้ข้าวผัดหมู)
- "หลังมื้อเย็น" ยังถูกนับเป็นมื้อเย็น — "อยากกินของหวานหลังมื้อเย็น" ตัวเลือก 371 เมนู เป็นของหวาน 132
- "ข้าว" ตรงกับ tag "เมนูกับข้าว" — ขอข้าวแล้วอาจได้เมนูกับข้าว (เช่น ต้มยำกุ้ง)
- ตัวตรวจข้ออ้างสารอาหารยอมให้คำที่มีวลี "ไม่มีข้อมูล/ยังไม่…" นำหน้าไม่เกิน 20 ตัวอักษร
- หลังแก้ข้อ nutrition อัตรา template คาดว่าสูงขึ้นราว 3–4 จุด (ตัวตรวจใหม่กับคำตอบเดิม 870 ข้อความ: qwen3.5 3.3%,
  qwen2.5 4.0%)

## 2026-10-10 (หน้ารายละเอียดเมนู: จัดวาง "ส่วนประกอบ" ใหม่)
- [frontend pages/menu/menu-detail (ts, html, menu-detail-sections.css)] — แบ่งส่วนประกอบเป็น 2 กลุ่ม (เปลี่ยนแค่การแสดงผล;
  ลำดับใน API/DB ไม่แตะ เพราะแชต AI ใช้ลำดับในสูตรบอกวัตถุดิบหลัก): กลุ่มหน้า = มีทั้งรูปและลิงก์ → การ์ดรูป grid 6/4/3 คอลัมน์
  ชิดบน (align-items:start, ไม่ใช้ grid-auto-rows:1fr แล้ว), รูปวงกลมขนาดเท่ากัน object-fit:contain พื้นขาว, ชื่อ clamp 2 บรรทัด
  + title ชื่อเต็ม; กลุ่มหลัง = ขาดรูปหรือลิงก์ หรือรูปโหลดไม่ได้ (onerror ย้ายกลุ่มทันที) → ป้าย "ชื่อ · ปริมาณ" ใต้เส้นคั่น +
  หัวข้อ "วัตถุดิบอื่น ๆ" (มีลิงก์ = เปิดแท็บใหม่ + ไอคอน, ไม่มี = ข้อความ). กลุ่มว่างซ่อน และซ่อนหัวข้อ/เส้นคั่นถ้ากลุ่มใดว่าง.
  รูปที่เสียจำด้วยลำดับในสูตร (เดิมใช้ ingredientId — ซ้ำได้ในบางเมนู เช่น เก๋ากี้ 2 ครั้งในเย็นตาโฟ)
- หมายเหตุ: CDN รูป Big C (st.bigc-cs.com) ปฏิเสธ UA "HeadlessChrome" → ใน Playwright headless รูป Big C จะกลายเป็นป้าย;
  ชุดเทสต์ใหม่ใช้ UA Chrome ปกติ (ต้มยำไก่ได้การ์ด 11 / ป้าย 5 ตรงกับภาพที่เจ้าของแนบ)
- เทสต์: `ng build` ผ่าน · `mvnw test` 268/268 · ui_menu_ingredients 69/69 (ใหม่: ลำดับ API = position ใน DB, ลำดับในกลุ่ม,
  top รูป/ชื่อตรงกันทุกแถว ที่ 1440/800/390, จำลองรูป 404 → ย้ายเป็นป้าย, เมนูไม่มีรูป/รูปครบ ไม่มีหัวข้อ/เส้นคั่นเกิน) ·
  ชุดเดิม 17 ชุดผ่าน — ปรับ ui_spin2 (เช็กหน้าเมนูให้ตรง layout ใหม่: ลิงก์ = a.ing-link + a.ing-chip-link, ไม่มีลิงก์ = ป้าย,
  "ความสูงเท่ากัน" → "ชิดบนต่อแถว") และ ui_ai_chat (เช็ก "ไม่เอาของหวาน" ใช้นิยามขั้น 5.1 เหมือน bf715ca — เดิมล้มสุ่มเพราะนับ
  ต้มจืด "หวานเค็มกำลังดี"/ไก่หวาน/ขนมจีนซาวน้ำเป็นของหวาน; ผ่าน 3/3 รอบ)

## 2026-10-10 (หน้ารายละเอียดเมนู: กล่องเปรียบเทียบสินค้า Big C / Lotus's)
- สำรวจข้อมูลสินค้า: product มี ร้าน (source BigC/Lotus), ชื่อ, ราคา (ครบทุกแถว), รูป, ลิงก์ — **ไม่มี** ขนาด/หน่วยขาย แยกคอลัมน์
  (raw/clean CSV ก็ไม่มี) และ scraped_at เป็น null ทุกแถว. BigC 1,378 ชิ้น (จับคู่วัตถุดิบ 199), Lotus 5,813 (จับคู่ 965);
  ต่อวัตถุดิบ: BigC สูงสุด 3 เฉลี่ย 1.24, Lotus สูงสุด 3 เฉลี่ย 1.89. วัตถุดิบที่ใช้ในสูตร 2,119 ตัว (นับเฉพาะสินค้าที่มีรูป+ลิงก์ http):
  2 ร้าน 109 · BigC อย่างเดียว 52 · Lotus อย่างเดียว 402 · ไม่มีเลย 1,556
- [A: ProductRepository.findOffersForIngredients, service/browse/ProductOffers, RecipeDetail.Ingredient.products/ProductOffer,
  RecipeQueryService] GET /api/recipes/{id} เพิ่ม `products` ท้าย ingredient (ฟิลด์เดิม/imageUrl/linkUrl ไม่เปลี่ยน):
  ร้านละ ≤1 = ถูกสุดที่มีรูป+ลิงก์ http(s), เรียง BIGC → LOTUS. size อ่านจากท้ายชื่อสินค้า ("10 แผ่น 200 กรัม"), unit มีเฉพาะ
  "…กก.ละ" → "กก." (นอกนั้น null), collectedAt = scraped_at (ตอนนี้ null ทั้งหมด → หน้าเว็บแสดง "ราคาอาจเปลี่ยนแปลงได้").
  เทสต์ ProductOffersTest 4 + RecipeDetailProductsTest 2 ผ่าน
- [B: menu-detail.component.{ts,html}, menu-detail-sections.css, recipe.service.ts] กลุ่มการ์ดรูป = วัตถุดิบที่มีสินค้า ≥1 ร้าน
  (รูปการ์ด = imageUrl เดิม; โหลดไม่ได้ → ลองรูปสินค้าแต่ละร้าน; ไม่เหลือรูปเลย → ไปเป็นป้าย), กลุ่มป้าย = ไม่มีสินค้า → ข้อความธรรมดา
  ไม่มีลิงก์. ไอคอนลิงก์ภายนอกข้างชื่อ → ไอคอนตะกร้า. (ขั้นนี้การ์ดยังเปิดลิงก์เดิม — กล่องเปรียบเทียบอยู่ในข้อ C) · ng build ผ่าน
- [C: menu-detail/ingredient-shop.component.{ts,html,css} (ใหม่), menu-detail.component.{ts,html}, menu-detail-sections.css]
  กดวัตถุดิบ = เปิดกล่องเปรียบเทียบสินค้า (ไม่เปิดลิงก์ทันที): desktop ชี้ค้าง 200ms เปิด, เข้าไปในกล่องได้, ออกจากการ์ด+กล่อง
  300ms ปิด (เฉพาะกล่องที่เปิดด้วย hover — เปิดด้วยการกดค้างไว้จนคลิกนอก/Esc), กด/Enter/Space เปิด-ปิด, Esc ปิด+คืน focus,
  ทีละกล่อง, คลิกนอกปิด. popover อยู่ใน li ของการ์ด (Tab จากการ์ดเข้าปุ่ม "สนใจซื้อ" ได้ทันที), อยู่เหนือการ์ด+ลูกศร
  (ไม่พอ → ใต้การ์ด, เผื่อ navbar), จำกัดไม่ล้นจอ. <600px = bottom sheet (aria-modal, ปุ่ม X ได้ focus, แตะพื้นหลังปิด).
  การ์ดสินค้า: รูป contain + โลโก้ร้าน images/stores/{bigc,lotus}.png (โหลดไม่ได้ → ป้ายชื่อร้าน), ชื่อ/ขนาด clamp 2 บรรทัด,
  ราคา "฿87" + "/ กก.", "ถูกกว่า" เฉพาะ 2 ร้านราคาต่างกัน, ราคา null → ซ่อนราคา, url ไม่ใช่ http(s) → การ์ดยังแสดงแต่ไม่มีปุ่ม.
  ท้ายกล่อง "ราคาอาจเปลี่ยนแปลงได้" (collectedAt ยังเป็น null ทั้งหมด). ป้ายที่มีสินค้าแต่รูปเสียทุกรูปยังเปิดกล่องได้
- [ProductOffers] unit อ่าน "…แพ็คละ"/"…ชิ้นละ" ฯลฯ ได้ด้วย ("หอมแดง แพ็คละ" → แพ็ค), ขนาดติดชื่อ "…ไทยดำ320กรัม" แยกได้
- เทสต์: ng build ผ่าน · ProductOffersTest 4 + RecipeDetailProductsTest 2 ผ่าน · ui_menu_shop 71/71 (ใหม่: hover/กด/ทีละกล่อง/
  คลิกนอก/คีย์บอร์ด/ตำแหน่งบน-ล่าง/ขอบซ้าย-ขวา 1440+800/ถูกกว่า/1 ร้าน/ป้ายไม่มีสินค้า/รูป 404 fallback/bottom sheet 390) ·
  ui_spin2 42/42 (ปรับ: กดวัตถุดิบต้องเปิดกล่องแทนแท็บใหม่, ลิงก์ javascript: ในสินค้า → ไม่มีปุ่ม). ไม่ได้รันชุดอื่น (ตามที่สั่ง)

## 2026-10-10 (รูปเมนูไม่ขึ้น: aroifin.com บล็อก IP นี้ด้วย SiteGround SG-Captcha)
- สาเหตุ: ทุกคำขอไป aroifin.com (รวมไฟล์รูป) ได้ 202 text/html `SG-Captcha: challenge` แทนรูป (บล็อกตาม IP — `y=ipc:`);
  `<img>` รันหน้าตรวจไม่ได้ → รูปเสีย + ข้อความ alt. Edge ขึ้นบางรูปน่าจะเพราะ cache. ยังไม่ย้ายรูป (เจ้าของสั่ง)
- [1: shared/menu-image (ใหม่) + home, random-mode (รูปผลสุ่ม), menu-detail (รูปหลัก), history/liked-card, analysis review/result,
  ai-chat] รูปเมนูทุกจุดใช้ `app-menu-image`: url ไม่ใช่ http(s)/โหลดไม่ได้ → ภาพสำรอง พื้นครีม + ไอคอนจาน (aria-label
  "{ชื่อ} (ไม่มีรูป)") แทนไอคอนรูปเสีย/ข้อความ alt; ลบ brokenImages/heroBroken ที่ไม่ใช้แล้ว. หน้ารายละเอียด: ไม่มี imageUrl ยังซ่อน
  รูปหลักเหมือนเดิม (โหลดไม่ได้ → ภาพสำรอง). slide หมุนของโหมดสุ่มยังตัดรูปที่โหลดไม่ได้ออกเหมือนเดิม; Dashboard/kinrai
  ไม่มีรูปเมนู (มีแต่ภาพตกแต่ง). เทสต์: ng build ผ่าน · ui_menu_image 13/13 (ใหม่: จำลอง 202 HTML → ภาพสำรองทุกการ์ด
  ขนาดเท่าเดิม ไม่มี alt โผล่ ที่ 1440/390 + รูปหลักหน้ารายละเอียด) · ui_menu_shop 71/71
- [2: docs/AGENTS.md กติกาข้อ 9, scratchpad stub_images.py] ห้ามสคริปต์/เทสต์เรียก aroifin.com จนกว่าเจ้าของอนุญาต.
  stub_images ดักทุกคำขอไป *.aroifin.com (http/https, ทุก path) ในเครื่อง — รูป → PNG ทดสอบ, อื่น ๆ → 404 — และทำให้ requests
  ไป aroifin.com raise; ใส่ `import stub_images` ครบทุกชุด ui_*/api_*/dbg*/real_* (เดิมขาด ui_close, ui_profile, ui_test*, api_*,
  ชุดใหม่ ui_menu_*). ui_menu_image ตรวจว่ามีคำขอถูกดักและ requests ถูกห้าม
- [3: RecipeSummary (+displayName, calories ท้าย record), RecipeQueryService.browse, home.component.{ts,html}] การ์ด "เมนูแนะนำ
  น่าลอง" ใช้ชื่อสั้นแบบหน้าอื่น (RecipePresentation.shortName; ชื่อเต็มใน title) และซ่อนแคลอรี่เมื่อไม่มีข้อมูล (เดิมฮาร์ดโค้ด
  "0 กิโลแคลอรี่"). ตรวจหน้าอื่น: ai-chat/liked-card/random-mode/analysis result/menu-detail ซ่อนอยู่แล้วเมื่อไม่มีข้อมูล — ไม่มีที่อื่น
  แสดง 0. GET /api/likes ยังได้ displayName null (ไม่ได้ใช้). เทสต์: ng build ผ่าน · RecipeDetailProductsTest 3 (+list ชื่อสั้น/
  calories null) + ProductOffersTest 4 · ui_menu_image --home-text 15/15
- [frontend src/environments/environment.ts (ใหม่), shared/menu-image] สวิตช์ `loadExternalMenuImages` (ค่าเริ่มต้น false) +
  `externalMenuImageHosts: ['aroifin.com']`: false → app-menu-image ไม่ขอรูปจาก aroifin.com (รวม subdomain) เลย แสดงภาพสำรองทันที;
  รูปโดเมนอื่น (เช่น Cloudinary) โหลดตามปกติ. ไฟล์เดียวใช้ทั้ง serve/build (ยังไม่มี fileReplacements) — เปิดกลับ = แก้เป็น true.
  เทสต์: ng build ผ่าน · ui_menu_image 17/17 (สวิตช์ปิด: ภาพสำรองหน้าแรก+รูปหลัก, ไม่มีคำขอไป aroifin.com เลย; รูป Cloudinary
  ที่ใส่แทนใน /api/recipes ยังโหลดได้; จำลอง SG-Captcha ที่ 1440/390 ยังผ่าน)

## 2026-10-10 (อาหารที่แพ้ในโปรไฟล์ + กรองเมนูทุกจุด)
- สำรวจ: users.allergies = jsonb array (V1 คอมเมนต์ ["shrimp","peanut"]) ว่างทุกแถว (4/4). กรองมีแค่แชต AI (PoolBuilder.forbidden:
  เทียบสตริงดิบกับข้อความเมนู → key อังกฤษอย่าง "shrimp" ไม่มีวันตรงชื่อวัตถุดิบไทย = ใช้งานจริงไม่ได้); สุ่ม/แบนเนอร์/เมนูแนะนำผลวิเคราะห์/
  หน้าแรก ไม่มีการกรองเลย
- [A: resources/allergens.yml (ใหม่), config/AllergenProperties, service/allergy/{Allergies, AllergenMatcher, AllergyService},
  api/allergy/AllergenController (GET /api/allergens public), ProfileFields.allergies, AccountResponse.allergies, AccountService]
  key มาตรฐาน 10 ตัว + คำแฝง + คำยกเว้นต่อ key (ไม่ใช้ "นม" แบบ contains — ติด ขนม/แหนม/น้ำมันมะกอก; ปู ยกเว้นน้ำปูนใส; ปลา ยกเว้น
  ปลาหมึก/ปลายข้าว/ปีกปลาย; ไข่ ยกเว้นไข่มุก/ไข่ปลา ฯลฯ — รายการเต็มใน yml). เก็บ {keys, custom}; อ่าน array เดิมได้. PATCH /api/users/me
  รับ allergies (null = ไม่เปลี่ยน, key ผิด/เกิน 10 รายการ/ยาวเกิน 30 → 400 fieldErrors.allergies). เมนูที่ถูกตัดต่อ key (จาก 711):
  shrimp 134 · crab 21 · shellfish 149 · fish 256 (น้ำปลา) · peanut 43 · soy 214 · milk 124 · egg 193 · wheat 146 · sesame 61.
  เทสต์: AllergenMatcherTest 4 (คำแฝง/คำยกเว้น/custom/array เดิม/ทุก key ตัดบางเมนู) + AccountControllerTest 10 (+2 allergies) ผ่าน
- [B: frontend allergy.service.ts (ใหม่), pages/profile/account/allergy-field.component.* (ใหม่), account.component.{ts,html},
  account.service.ts] แถว "อาหารที่แพ้" ใต้ส่วนสูง: โหมดดู = ป้ายแดงอ่อน (ว่าง → "ไม่มี"); โหมดแก้ไข = ป้ายตัวเลือกมาตรฐาน 10 ตัว
  (จาก GET /api/allergens) กดเลือก/ยกเลิก + ช่องพิมพ์เพิ่มเอง (Enter เพิ่มเป็นป้าย ไม่ส่งฟอร์ม, ✕ ลบ, เตือนเกิน 30 ตัวอักษร/10 รายการ)
  + ข้อความเล็ก "ระบบกรองจากข้อมูลวัตถุดิบในสูตร…". ใช้ปุ่ม ยกเลิก/บันทึกการเปลี่ยนแปลง เดิม (dirty รวมอาหารที่แพ้), error
  fieldErrors.allergies แสดงในฟอร์ม. เทสต์: ng build ผ่าน · ui_allergy 15/15 (API validate 3 + โปรไฟล์ 12).
  หมายเหตุเทสต์: app ใช้ eventCoalescing → DOM อัปเดตเฟรมถัดไป ต้องรอสั้น ๆ หลังกดก่อนอ่านค่า
- [C: AllergyService.blockedMenus ใช้ใน RandomSpinService (สุ่ม), RandomBannerService + RandomSpinController (แบนเนอร์),
  AiChatService (แทน allergies() เดิมที่เทียบสตริงดิบ — ตัดเมนูก่อนสร้างกอง; ตัด UserRepository ออก), RecommendationService (เมนูแนะนำ
  ผลวิเคราะห์), RecipeRepository.browse (+excluded uuid[] ใน query → หน้าแรกจำนวนต่อหน้าครบ), RecipeBrowseController/RecipeQueryService
  (principal ไม่บังคับ); RecipeDetail.allergyMatches (login + ตรง → วัตถุดิบ/คำที่ตรง, ไม่งั้น null; คำจากชื่อเมนูเพิ่มเฉพาะเมื่อไม่ซ้ำกับ
  วัตถุดิบที่ตรงแล้ว); frontend menu-detail: แถบเตือน "เมนูนี้มี {…} ซึ่งคุณระบุว่าแพ้" ใต้ชื่อเมนู + ไฮไลต์วัตถุดิบ (การ์ด/ป้าย)]
  ทุกจุดตัดเมนูที่แพ้เสมอเมื่อ login (guest ไม่มีข้อมูลแพ้ → ไม่ตัด). แชต AI: ขอ "กุ้ง"/"ต้มยำ" ตอนแพ้กุ้ง → ไม่พบเมนู (เมนูที่ตรงถูกตัดหมด)
- เทสต์: ng build ผ่าน · mvnw (class ที่แตะ) 67/67: AllergenMatcherTest, AccountControllerTest, AiChatServiceMultiMealTest,
  AiRecommendControllerTest, RecipeDetailProductsTest, RandomSpinRollbackTest, RandomMenuPickerTest, AnalysisControllerTest,
  HistoryControllerTest, DashboardControllerTest · ui_allergy --c 27/27 (แพ้กุ้ง + เพิ่มเองผักชี: หน้าแรก login ไม่มีเมนูที่มี
  กุ้ง/กะปิ/น้ำพริกเผา/ผักชี และยังครบ 100 ต่อหน้า, สุ่ม 5 ครั้ง, แบนเนอร์, แชต AI 5 ข้อความ, แถบเตือน+ไฮไลต์ตรงกับ allergyMatches,
  ไม่ login ไม่มีแถบเตือน) · ui_menu_shop 71/71. ภาพ: scratchpad shots_allergy/{profile_edit_1440, detail_warning_1440, detail_highlight_1440}.png

## 2026-10-10 (หน้าตรวจสอบเมนู: แก้รายการมื้ออาหารก่อนวิเคราะห์)
- [สำรวจ] user_meal_log (V1) มี entity + repository แต่ไม่มีโค้ดใดใช้ (0 แถวใน DB; scraper recipe_refresh แค่อยู่ใน USER_TABLES);
  ค้นหาเมนูมีแค่ GET /api/recipes?search= (แบ่งหน้า, ILIKE ชื่อเต็ม, ตัดอาหารที่แพ้แต่ไม่ตัดรายการซ่อน, ไม่มีหมู่อาหาร) — ยังไม่มี /search.
  หน้าประวัติ/Dashboard อ่านจาก snapshot (eating_analysis_meal) อยู่แล้ว → ไม่ต้องแก้
- [A: db/migration/V16__user_meal_log_review_edits.sql, domain/activity/UserMealLog, repository/UserMealLogRepository,
  UserRecipeLikeRepository.findOwn, service/analysis/DayMeals (ใหม่), AnalysisRules.slots/isSlot/slotOrder,
  analysis-rules.yml manual-meals-per-day: 10] รายการของวัน = ถูกใจ (LIKE) + เพิ่มเอง (MANUAL) − ที่ลบ.
  V16: meal_type → meal_slot (ไม่เคยใช้), source NOT NULL ค่า LIKE/MANUAL/CHAT_SUGGESTED, + excluded, + like_id
  (FK user_recipe_likes ON DELETE CASCADE, unique) — LIKE 1 แถว = การแก้ของเมนูที่ถูกใจ (ลบ/เปลี่ยนมื้อ; ลบไม่ยกเลิกถูกใจ),
  MANUAL 1 แถว = เมนูที่เพิ่มเอง (ลบ = excluded เพื่อให้เลิกทำได้). เรียงตามมื้อ (เช้า→ดึก) แล้วเวลา.
  กฎ: เพิ่มเองไม่เกิน 10/วัน (นับที่ยังไม่ลบ), เมนูเดียวกันมื้อเดียวกันซ้ำ → 400 (ต่างมื้อได้), วันย้อนหลังไม่เกิน review-days,
  แก้ทีละคำขอต่อผู้ใช้ (SELECT users FOR UPDATE)
- [C: AnalysisController + AnalysisService + AnalysisDtos, AnalysisRunner, api/browse/RecipeBrowseController,
  service/browse/RecipeSearchService (ใหม่), api/browse/dto/RecipeSearchItem (ใหม่)]
  POST /api/analyses/review/meals {date, recipeId, mealSlot} (201) · PATCH /review/meals/{id} {mealSlot?, excluded?}
  (excluded=false = เลิกทำ) · DELETE /review/meals/{id} — ทุกตัวต้อง login, คืน Review ของวันนั้นหลังแก้; id ของคนอื่น → 404.
  GET /review: item + id, source; + currentSlot (มื้อตามเวลาตอนนี้), manualCount, manualLimit. GET /config + mealSlots, manualMealsPerDay.
  วิเคราะห์ (POST /api/analyses + ขั้น FOOD_GROUPS) ใช้รายการที่แก้แล้ว → snapshot ลง eating_analysis_meal เหมือนเดิม
  (liked_at = เวลาที่ถูกใจ/เพิ่ม, meal_slot = มื้อที่เลือก); latest-summary.todayCount = รายการหลังแก้.
  GET /api/recipes/search?q= (public; q < 2 ตัวอักษร → []) ไม่เกิน 20: ชื่อสั้น รูป หมู่อาหาร, ตัดรายการซ่อน + อาหารที่แพ้ (login),
  เรียงชื่อสั้นขึ้นต้นด้วยคำค้น → มีคำค้น → ตรงแค่คำโปรย
- เทสต์: ReviewMealsControllerTest 6 ใหม่ (401 ทั้ง 3 endpoint; ลบ/เลิกทำ/เปลี่ยนมื้อ/เพิ่ม + ถูกใจยังอยู่หลังลบ + ซ้ำมื้อ 400;
  A แก้ของ B → 404; เพิ่มเกิน 10 → 400 (คืนรายการที่ลบตอนเต็ม → 400); ค้นหาไม่คืนเมนูซ่อน/เมนูที่มีกุ้งเมื่อแพ้กุ้ง;
  วิเคราะห์หลังแก้ใช้รายการที่แก้ + ลบหมดวิเคราะห์ไม่ได้) · AnalysisControllerTest 9, HistoryControllerTest 8,
  DashboardControllerTest 5, AnalysisRulesTest 7 ผ่าน
- [D: service/allergy/{AllergenMatcher.causes, AllergyService.causes}, service/airecommend/{AiChatService, PoolBuilder.matchesAllIncludes}]
  แชต AI ไม่พบเมนูเพราะอาหารที่แพ้ → "เมนูที่ตรงกับที่ขอมี{กุ้ง}ซึ่งคุณระบุว่าแพ้ ลองบอกความต้องการแบบอื่นดูนะ" แทน "ยังไม่พบเมนู…"
  (อาหารที่แพ้ที่เป็นสาเหตุ = label ของ key / คำที่เพิ่มเอง เรียงตามจำนวนเมนูที่ตัด ไม่เกิน 3 — "กุ้งและปู", "กุ้ง, ปู และปลา").
  ตรวจโดยสร้างกองเดิมจากเมนูทั้งหมด (ไม่ตัดอาหารที่แพ้) แล้วดูว่ามีเมนูที่ถูกตัดหรือไม่. 2 กรณี: (1) กองว่าง; (2) กองไม่ว่างแต่ไม่มีเมนู
  ที่ตรง "ทุกคำที่ขอ" เหลือ (เช่น แพ้กุ้งถาม "ต้มยำกุ้ง" เดิมได้ ต้มยำปลาราด — คำที่ขอเป็นแค่ "ใกล้เคียงพอ") ขณะที่ถ้าไม่ตัดจะมี →
  ตอบเหตุผล ไม่แสดงเมนู. คำขอหลายมื้อ: ทุกมื้อไม่พบ + สาเหตุคืออาหารที่แพ้ → ข้อความเดียวกัน (มื้อยัง notFound).
  เทสต์: AiRecommendControllerTest 16 (+notFoundBecauseOfAllergyTellsTheReason: แพ้กุ้ง "ต้มยำกุ้ง" → ข้อความตรงตัว, ไม่แพ้ → มีเมนู;
  mealsWithoutMatches… เปลี่ยนคาดหวังเป็นข้อความอาหารที่แพ้), AiChatServiceMultiMealTest 5, AllergenMatcherTest 5 (+causes) ผ่าน
- [B: frontend pages/analysis/review/{analysis-review.component.*, add-meal-dialog.component.* (ใหม่)}, analysis.service.ts,
  pages/homes/analysis/analysis.component.html (sr-only "รายการมื้ออาหารวันนี้")] หน้าตรวจสอบเมนู:
  แต่ละรายการ = ลิงก์เมนู (รูป ชื่อสั้น ป้าย "เพิ่มเอง" สำหรับ MANUAL, หมู่อาหาร) + dropdown มื้อ (เช้า/กลางวัน/เย็น/ดึก จาก config)
  + ✕ "ไม่ได้กิน" → หายทันที + toast "ลบแล้ว · เลิกทำ" (role=status, 5 วินาที, เลิกทำ = PATCH excluded=false; focus ไปปุ่ม ✕ ถัดไป).
  "+ เพิ่มเมนูที่กิน" เหนือรายการและใน empty state (คู่กับ "ไปสุ่มเมนู"; ปิดเมื่อเพิ่มครบ 10). Pop-up: ค้นหา ≥ 2 ตัวอักษร หน่วง 300ms
  (switchMap ยกเลิกคำขอเก่า), ผล ≤ 20 แบบ radio (app-menu-image + ชื่อสั้น + หมู่อาหาร), "ไม่พบเมนูนี้ในระบบ", มื้อเริ่มต้น = currentSlot
  ของ backend, error 400 แสดงใน pop-up; role=dialog aria-modal, focus trap, Esc/X ปิด + คืน focus, ≤640px เกือบเต็มจอ.
  ทุกการแก้แทนรายการด้วย Review ที่ backend คืน (ภาพรวมหมวดหมู่/จำนวนอัปเดตตาม), เปลี่ยนมื้อไม่สำเร็จ → dropdown กลับค่าเดิม,
  ระหว่างคำขอแก้ยังไม่จบกด "วิเคราะห์พฤติกรรม" ไม่ได้
- เทสต์: ng build ผ่าน (มีแค่คำเตือน CSS budget แบบหน้าอื่น) · ui_review_edit 36/36 ใหม่ (ลบ → หาย + toast + ภาพรวมเปลี่ยน = API, เลิกทำ,
  toast หายหลัง 5 วิ, รีเฟรชยังถูกลบ + ยังถูกใจ 3 เมนู, เปลี่ยนมื้อแล้วรีเฟรชยังอยู่, pop-up a11y/focus trap/Esc/X, 1 ตัวอักษร,
  ไม่พบ, ยิงค้นหา 1 ครั้งต่อคำ, เพิ่ม → ป้าย "เพิ่มเอง", แพ้กุ้งค้น "กุ้ง" ไม่มีเมนูกุ้ง, วิเคราะห์หลังแก้ → snapshot/หมู่อาหาร/หมู่ที่ขาด
  ตามรายการที่แก้ + ประวัติ "3 รายการ", empty state เพิ่มได้, 390px ไม่ล้น + pop-up 374×828) · ui_analysis 68/68 (ปรับ selector:
  มื้ออยู่ใน dropdown, empty state มี 2 ปุ่ม) · ui_ai_chat 39/39 (ทุกมื้อไม่พบเพราะแพ้ → ข้อความเหตุผล; +แพ้กุ้ง "ต้มยำกุ้ง").
  ภาพ: scratchpad shots_review_edit/{review_with_manual_1440, review_with_manual_390, popup_search_1440, popup_search_390,
  review_removed_toast_1440, result_after_edit_1440}.png. หมายเหตุ: ชุด Playwright ยังอยู่ใน scratchpad ของ agent (ไม่ได้อยู่ใน repo)

## 2026-10-10 (แชต AI: แพ้อาหาร → เหตุผล + เมนูใกล้เคียงที่ปลอดภัย)
- [service/airecommend/{AiChatService, PoolBuilder.matchesAnyInclude}] เมนูที่ตรงทุกคำถูกตัดเพราะอาหารที่แพ้ (เช่น แพ้กุ้งขอ "ต้มยำกุ้ง")
  เดิมตอบแค่เหตุผล → ตอนนี้ตอบเหตุผล + เสนอเมนูใกล้เคียงในคำตอบเดียว: "เมนูที่ตรงกับที่ขอมีกุ้งซึ่งคุณระบุว่าแพ้ ลอง{เมนู}แทนไหม"
  (หลายเมนู "A หรือ B", "A, B หรือC"). เมนูใกล้เคียง = อยู่ในกองที่ผ่านข้อห้ามเด็ดขาดแล้ว (อาหารที่แพ้, ไม่เอา…, รายการซ่อนใน MenuIndex)
  และตรงอย่างน้อย 1 คำที่ขอ; เลือกด้วย RotationPicker + dedupe ชื่อเดิม และบันทึกประวัติ (กันซ้ำ/วนรอบเดิม). ข้อความทั้งประโยคเป็น
  template จากโค้ด (source=template, ไม่ผ่าน LLM — LLM ไม่ได้แต่งเรื่องอาหารที่แพ้). ไม่มีเมนูใกล้เคียง (กองว่าง หรือไม่มีเมนูที่ตรงคำใดเลย
  เช่น แพ้กุ้งขอ "กุ้ง") → แค่เหตุผล "…ลองบอกความต้องการแบบอื่นดูนะ" เหมือนเดิม. คำขอหลายมื้อไม่เปลี่ยน
- เทสต์: AiRecommendControllerTest 16 (allergyBlocksExactMatch_reasonThenSafeAlternative: "ต้มยำกุ้ง" 2 ครั้ง → เหตุผล + ต้มยำที่ไม่มี
  กุ้ง/กะปิ ชื่อเมนูอยู่ในคำตอบ ไม่ซ้ำกันระหว่าง 2 คำตอบ; "กุ้ง" → แค่เหตุผล) + AiChatServiceMultiMealTest 5 ผ่าน ·
  ui_ai_chat 40/40 (เช่น "…แพ้ ลองเกี๊ยวต้มยำแทนไหม" + การ์ด 1 ใบไม่มีกุ้ง/กะปิ; "กุ้ง" → แค่เหตุผล ไม่มีการ์ด)

## 2026-10-10 (Dashboard: ส่วน "แนวโน้มของคุณ")
- [สำรวจ] frontend ไม่มีไลบรารีกราฟ (dependencies มีแค่ Angular/rxjs) → กราฟเป็น SVG เขียนเอง ไม่เพิ่ม dependency.
  bundle เพิ่ม main 823.35 → 843.85 kB (+20.5 kB raw, +3.6 kB gzip) ทั้งหมดเป็นโค้ด/สไตล์ของส่วนนี้
- [backend: service/dashboard/TrendsService (ใหม่), api/dashboard/dto/TrendDtos (ใหม่), DashboardController]
  GET /api/users/me/dashboard/trends?days=7|30 (ไม่ส่ง = 7, ค่าอื่น 400, ต้อง login, เฉพาะข้อมูลตัวเอง) →
  {points[ทุกวันในช่วง: date, score|null, analysisId, level], recordedDays, enough (≥ 2 วัน), average, changeFromPrevious,
  bands, missingGroups[5 หมู่: missedDays/recordedDays], mostMissedGroup, recommendations[4]}.
  คะแนนรายวัน = ผลล่าสุดของแต่ละวัน (DailyAnalyses เดียวกับหน้าประวัติ, DONE เท่านั้น); วันไม่มีข้อมูล = null.
  average = เฉลี่ยวันที่มีผล ปัดจำนวนเต็ม; changeFromPrevious = average − ค่าเฉลี่ยที่ปัดแล้วของช่วงก่อนหน้าที่ยาวเท่ากัน
  (ตรงกับเลขที่ผู้ใช้เห็น; ช่วงก่อนไม่มีข้อมูล → null). bands จาก levels ใน analysis-rules.yml: ระดับ 1 (≥80) good, ระดับ 2 (60–79) fair, ที่เหลือ low.
  หมู่ที่ขาดบ่อย = นับ food_groups.missing ของวันที่มีผล (เท่ากัน → ลำดับ config). เมนูแนะนำ 4 เมนูที่มีหมู่นั้น: MenuIndex (มีรูป,
  ไม่อยู่ในรายการซ่อน) − อาหารที่แพ้ (AllergyService), เรียงตามโปรไฟล์ความชอบ (คะแนน tag) แล้วสุ่มคงที่ต่อผู้ใช้ต่อวัน, ชื่อสั้นไม่ซ้ำ
- [frontend: pages/profile/dashboard-trends.component.* (ใหม่), profile-dashboard.component.{ts,html}, dashboard.service.ts]
  การ์ดขาวใต้การ์ดสรุป 3 ใบ ก่อน "ปริมาณสารอาหาร", ปุ่ม 7 วัน / 30 วันของตัวเอง (ค่าเริ่มต้น 7, แยกจาก 1 วัน / 7 วัน).
  ข้อความ "เฉลี่ย N คะแนน · เพิ่มขึ้น/ลดลง N คะแนนจากช่วงก่อนหน้า" (ไม่มีช่วงก่อน → ไม่แสดงส่วนเทียบ).
  กราฟ: แกน X วันที่ dd/mm (7 วัน ทุกวัน, 30 วัน ทุก 5 วัน, จอแคบห่างขึ้น), Y 0–100, แถบสีพื้นหลัง + คำอธิบาย, เส้นแดงเข้มต่อเฉพาะวันที่ติดกัน
  (วันว่างทำให้เส้นขาด ไม่นับ 0), จุดชี้/โฟกัส → tooltip "dd/mm · 72 คะแนน (ดี)", กด/Enter → /analysis/result/:id.
  ความกว้าง SVG ตามกล่องจริง (ResizeObserver ผ่าน @ViewChild setter — setTimeout หลังโหลดเร็วกว่า CD เพราะ eventCoalescing)
  ตัวอักษรไม่ย่อบนมือถือ. screen reader: สรุป (เฉลี่ย/เทียบ/สูงสุด/ต่ำสุด) + ตารางข้อมูลซ่อน; จุดเป็น role=link มี aria-label.
  หมู่ที่ขาดบ่อย: "เกลือแร่ (ผัก) ขาด 5 จาก 7 วันที่บันทึก" + แถบ 5 หมู่ + เมนูแนะนำ 4 การ์ด (app-menu-image, ลิงก์ /menu/:id);
  ไม่มีหมู่ขาด → "เยี่ยมมาก! คุณกินครบทุกหมู่ในช่วงนี้". < 2 วัน → "วิเคราะห์อย่างน้อย 2 วันเพื่อดูแนวโน้ม" + "ไปวิเคราะห์" (/analysis/review)
- [ข้อมูลสาธิต: db/migration/V17__eating_analysis_demo_flag.sql (is_demo), scraper/processing/load/demo_analyses.py,
  scraper/tests/test_demo_analyses.py] สร้างผลวิเคราะห์ DONE ย้อนหลัง N วัน (ไม่รวมวันนี้) ให้บัญชีที่ระบุ: เมนูสุ่มจริงจาก DB วันละ 2–4
  (snapshot eating_analysis_meal + หมู่อาหารตามเมนู), คะแนนเดินสุ่มมีขึ้นลง, เว้น ~22% ของวัน, ข้ามวันที่มีผลจริง, คำแนะนำขึ้นต้น
  "[ข้อมูลสาธิต]", ระดับอ่านจาก analysis-rules.yml. dry-run default; มีข้อมูลสาธิตอยู่แล้ว → ปฏิเสธ; --delete ลบเฉพาะ is_demo ของบัญชีนั้น.
  ยังไม่ได้รันกับบัญชีจริง
- เทสต์: TrendsControllerTest 4 ใหม่ (401/400; จุด = ผลล่าสุดต่อวัน, FAILED ไม่นับ, วันว่าง null, เฉลี่ย 7/30 วัน + ผลต่าง, ผู้ใช้อื่นไม่เห็น,
  bands; หมู่ขาดบ่อยนับถูก + เมนูแนะนำมีหมู่นั้น/ไม่มีอาหารที่แพ้/ไม่ซ่อน/มีรูป/คงที่; < 2 วัน, ไม่มีหมู่ขาด) + DashboardControllerTest 5 ผ่าน ·
  test_demo_analyses 4 (unittest) · สคริปต์กับบัญชีทดสอบ 13/13 (dry-run ไม่บันทึก, สร้าง 20 วันจาก 30 มีช่องว่าง, ข้ามวันจริง, คะแนน 17 ค่า,
  trends API เห็น, รันซ้ำถูกปฏิเสธ, ลบครบทั้งเมนู, ผลจริงของตัวเอง/บัญชีอื่นไม่ถูกแตะ; ลบบัญชีทดสอบแล้ว) · ng build ผ่าน ·
  ui_trends 24/24 ใหม่ (ตำแหน่ง, ปุ่มแยก, ข้อความสรุป, จุด/เส้นขาด/แกน/แถบ/tooltip, กดจุด + Enter → ผลวันนั้น, ตาราง sr, 30 วันข้อมูลเปลี่ยน,
  empty state, ครบทุกหมู่, 390 ไม่ล้น + กราฟกว้าง 330) · ui_dashboard_data 31/31 · ui_ai_chat 40/40.
  ภาพ: scratchpad shots_trends/{trends_7d_1440, trends_30d_1440, trends_empty_1440, trends_7d_390, trends_empty_390}.png

## 2026-10-10 (pop-up ความชอบ: ขั้น "อาหารที่แพ้" — ส่วน backend)
- [service/allergy/AllergyService (effective, blockedMenus(Allergies), causes(Allergies,…)), api/random/RandomSpinController
  (SpinRequest + allergies), service/random/RandomSpinService.spin(…, guestAllergies), api/airecommend/AiRecommendController
  (ChatRequest + allergies), service/airecommend/AiChatService (Subject + guestAllergies, constructor 4 ตัวเดิมยังใช้ได้)]
  guest ส่งอาหารที่แพ้ {keys, custom} มากับ body ของ POST /api/recommend/random/spin และ /api/recommend/ai/chat →
  ตรวจด้วย AllergyService.validate เดียวกับ PATCH /api/users/me ก่อนตัดโควตา (ผิด → 400 fieldErrors.allergies, โควตาไม่หาย)
  แล้วกรองด้วย blockedMenus เดิม ในหน่วยความจำเท่านั้น (ไม่บันทึกที่ไหน). login → ใช้ users.allergies จาก DB เสมอ ไม่สนค่าใน body.
  แบนเนอร์ (GET) ไม่รับอาหารที่แพ้ของ guest — ไม่ใส่ข้อมูลสุขภาพใน URL/query (เข้า access log)
- เทสต์: GuestAllergyControllerTest 4 ใหม่ (guest สุ่ม 6 ครั้งแพ้กุ้ง+ผักชี ไม่ได้เมนูที่ถูกตัด + แพ้ทุกอย่าง → 503; ค่าผิด/ยาวเกิน 30 → 400
  และโควตายัง 1; login ส่งค่าปลอม → ใช้ DB ทั้งสองทาง; แชต guest แพ้กุ้ง "ต้มยำกุ้ง" → เหตุผล + ไม่มีเมนูที่ถูกตัด, ค่าผิด 400,
  login ส่งแพ้กุ้งปลอม → ได้ต้มยำกุ้งปกติ) · AiRecommendControllerTest 16, AiChatServiceMultiMealTest 5, RandomSpinRollbackTest 1,
  RandomMenuPickerTest 7, AllergenMatcherTest 5, AccountControllerTest 10 ผ่าน

## 2026-10-10 (pop-up ความชอบ: ขั้น "อาหารที่แพ้" — ส่วน frontend)
- [shared/food-preference-dialog/{food-preference-dialog.component.{ts,html}, food-preference-allergy.css (ใหม่)},
  food-preference.service.ts, random-spin.service.ts, ai-recommend.service.ts, pages/homes/home/home.component.{ts,html},
  pages/recommend/random-mode/random-mode.component.{ts,html}] pop-up 2 ขั้น + ตัวบอกขั้น (จุด 2 จุด + "1/2", sr "ขั้นที่ 1 จาก 2"):
  ขั้นที่ 1 ความชอบเหมือนเดิม "ไปกันต่อ" → ขั้นที่ 2 "มีอาหารที่แพ้ไหม?" / "เราจะไม่แนะนำเมนูที่มีอาหารเหล่านี้ให้คุณ":
  ป้าย 10 ตัวเลือกจาก GET /api/allergens + emoji, "ไม่มีอาหารที่แพ้" (ล้างทั้งหมด, เลือก/เพิ่มอย่างอื่นแล้วหลุดเอง), ช่องพิมพ์เพิ่มเอง
  (Enter = ป้าย, ✕ ลบ, ≤10 รายการ ≤30 ตัวอักษร), ข้อความเตือนเดียวกับหน้าโปรไฟล์, "ย้อนกลับ" (ค่าทั้งสองขั้นคงอยู่), "เริ่มสุ่มเมนู"
  (ไม่บังคับเลือก) → confirmed {preferences, allergies}. เปลี่ยนขั้น → focus หัวข้อ; ปิด X/Esc/backdrop ขั้นไหนก็ไม่บันทึก.
  ช่องพิมพ์ใช้ ngModel (ไม่ใช่ [value]) — ด้วย eventCoalescing พิมพ์แล้วกด Enter เร็ว ๆ ช่องไม่ล้าง (ค่า bind เดิมเท่ากัน)
  login: เปิด pop-up → ดึง allergies จาก GET /api/users/me มาติ๊กไว้ก่อน (หน้าแรก + "ปรับความชอบ"); บันทึก = GET /me → PATCH /me เดิม
  (ส่งข้อมูลส่วนตัวเดิมครบทุกช่อง เพราะ PATCH ล้างช่องที่เป็น null — เปลี่ยนแค่ allergies; 400 → แสดงข้อความ fieldErrors.allergies)
  → PUT ความชอบเดิม. guest: เก็บอาหารที่แพ้ใน FoodPreferenceService (หน่วยความจำ, clearGuest ล้างด้วย) แล้วส่งใน body ของ
  POST /spin และทุกคำขอแชต AI (guestAllergyBody — login ไม่ส่ง); "ปรับความชอบ" ของ guest ติ๊กค่าในหน่วยความจำไว้ให้
- เทสต์: ng build ผ่าน · ui_pref_allergy 33/33 ใหม่ (ตัวบอกขั้น, ไปกันต่อ → ขั้น 2, focus, 10 ตัวเลือก + emoji, ข้อความเตือน, ย้อนกลับแล้ว
  ความชอบอยู่, ไม่มีอาหารที่แพ้ล้าง/หลุด, >30 ตัวอักษร, ≤10 รายการ, ✕, Enter แล้วช่องว่าง, focus trap, guest: body สุ่ม/แชตมี allergies,
  ผลสุ่มไม่มีกุ้ง/กะปิ/ผักชี, ไม่มีอะไรใน localStorage/sessionStorage/cookie, รีเฟรชแล้วหาย; login: ติ๊กจากโปรไฟล์, ปิดกลางทางไม่บันทึก,
  บันทึก users.allergies + ความชอบ, ข้อมูลส่วนตัวอื่นไม่เปลี่ยน, "ปรับความชอบ" ติ๊กค่าเดิม, หน้าโปรไฟล์ตรงกัน, ผลสุ่มไม่มีอาหารที่แพ้,
  "ไม่มีอาหารที่แพ้" บันทึกว่าง, body ปลอมของ login → 200 จาก DB; 390 ไม่ล้น) · ui_random 47/47 · ui_guest429 ผ่าน · ui_ai_chat 40/40
  (ชุดเดิมปรับให้กด "เริ่มสุ่มเมนู" ในขั้นที่ 2 ด้วย) · ui_spin2 40/42 — 2 ข้อที่ล้มคาดหวังรูปจริงจาก aroifin.com (img src / .hero-img img)
  ซึ่งไม่แสดงตั้งแต่ commit e8df99c (loadExternalMenuImages: false) ไม่เกี่ยวกับงานนี้ — ชุดนี้ต้องปรับให้รองรับภาพสำรอง.
  ภาพ: scratchpad shots_pref_allergy/{step2_1440, step2_390, step2_390_full}.png

## 2026-10-10 (เก็บงาน: PATCH /me partial, แบนเนอร์ guest, ช่องพิมพ์อาหารที่แพ้, ui_spin2)
- [1: api/account/AccountController, service/account/AccountService, exception/FieldValidationException(Map),
  frontend food-preference.service.ts, account.service.ts (คอมเมนต์)] PATCH /api/users/me เป็น partial update จริง: รับ JSON object,
  ช่องที่ไม่ได้ส่ง = ไม่เปลี่ยน, null ชัดเจน = ล้าง (allergies: null = ล้างเป็นว่าง — เดิม null = ไม่เปลี่ยน; username null → 400).
  ตรวจเฉพาะช่องที่ส่งด้วย annotation เดิมของ ProfileFields (Validator.validateValue, NotBlank ชนะ) — ค่าเดิมใน DB ไม่ถูกตรวจซ้ำ
  (เช่น น้ำหนัก 60.50 scale 2); ชนิดผิด → 400 ช่องนั้น; body ไม่ใช่ object → 400. หน้าโปรไฟล์ยังส่งครบทุกช่องเหมือนเดิม;
  pop-up ความชอบส่งแค่ {allergies} (เลิก GET /me ก่อน PATCH). เทสต์: AccountControllerTest 11
  (+partialPatch_omittedFieldsKept_explicitNullClears) · ui_profile 45/45 · ui_allergy 15/15 · ui_pref_allergy 33/33.
  หมายเหตุ: ไม่มี container Mailpit ในเครื่องแล้ว — รัน `docker run -d --rm --name kinrai-mailpit-test -p 1025:1025 -p 8025:8025 axllent/mailpit`
  ก่อนชุดที่ใช้ OTP (ui_profile)
- [2: api/random/RandomSpinController (POST /api/recommend/random/banner), frontend random-spin.service.ts]
  แบนเนอร์หน้าสุ่มของ guest กรองอาหารที่แพ้: POST /banner body {preferences, allergies} (ตรวจแบบ PATCH /me, ไม่บันทึก, ไม่อยู่ใน URL);
  login ไม่สน body ใช้โปรไฟล์ + users.allergies. GET /banner เดิมยังอยู่ (ไม่กรองอาหารที่แพ้ของ guest) — หน้าเว็บเปลี่ยนไปใช้ POST.
  เทสต์: GuestAllergyControllerTest 5 (+banner: guest ไม่มีเมนูที่ถูกตัด, ไม่ส่ง → มี, ค่าผิด 400, login ไม่สน body / ใช้ DB) ·
  ui_pref_allergy 34/34 (+แบนเนอร์ guest เป็น POST มี allergies ใน body ไม่มีอะไรใน URL; รอคำขอแชตแทน sleep) · ui_random 47/47
- [3: shared/allergy-picker/allergy-picker.component.* (ใหม่), pages/profile/account/allergy-field.component.*,
  shared/food-preference-dialog/{food-preference-dialog.component.{ts,html}, food-preference-allergy.css}] ตัวเลือกอาหารที่แพ้
  ใช้ component เดียวกันทั้งหน้าโปรไฟล์ (โหมดแก้ไข, idPrefix pf-allergy — id เดิม) และขั้นที่ 2 ของ pop-up (variant popup + emoji +
  "ไม่มีอาหารที่แพ้"); ลบตรรกะ/สไตล์ซ้ำในสองที่. บั๊ก Enter เร็ว: ด้วย eventCoalescing พิมพ์แล้วกด Enter ก่อน CD รัน → binding
  ([value] หรือ ngModel) เห็น '' → '' จึงไม่เขียนค่าว่างกลับ ข้อความค้างในช่อง — แก้ที่ ngModel ในรอบก่อนไม่พอ (390 ยังค้าง)
  → ล้าง input ที่ DOM โดยตรงหลังเพิ่ม. เทสต์: ng build ผ่าน · ui_allergy 16/16 (+Enter เร็วแล้วช่องว่าง) · ui_pref_allergy 35/35
  (+390 fill+Enter ทันทีแล้วช่องว่าง) · ui_profile 45/45
- [4: scratchpad ui_spin2.py (ไม่ได้อยู่ใน repo), docs/AGENTS.md (+shared/allergy-picker)] ui_spin2 รองรับภาพสำรอง: อ่าน
  loadExternalMenuImages จาก frontend/src/environments/environment.ts — true → ตรวจ <img src> = imageUrl เหมือนเดิม,
  false → ตรวจ app-menu-image แสดง .fallback[role=img] ที่ aria-label มีชื่อเมนูและไม่มี <img> (ผลสุ่ม + hero หน้ารายละเอียด).
  ผล ui_spin2 42/42 (เดิม 40/42)

## 2026-10-10 (ย้ายชุดเทสต์ e2e เข้า repo: tests/e2e/)
- [tests/e2e/ (ใหม่), .gitignore (+tests/e2e/shots/), docs/AGENTS.md] ย้ายชุดเทสต์ API + Playwright จาก scratchpad ของ agent
  (หลาย session — เลือกเวอร์ชันล่าสุดของแต่ละไฟล์) เข้า repo: api_test3, api_random, api_spin2, ui_test3, ui_close, ui_usermenu, ui_profile,
  ui_password_otp, ui_email_change, ui_random, ui_spin2, ui_guest429, ui_pref_allergy, ui_allergy (+ui_allergy_c), ui_menu_image,
  ui_menu_ingredients, ui_menu_shop, ui_ai_chat, ui_analysis, ui_review_edit, ui_history, ui_dashboard, ui_dashboard_data, ui_trends,
  test_demo_script + helper stub_images, test_cleanup, quota_reset, login_helper, mock_ollama + run_suites.sh, proxy.e2e.json.
  ไม่ย้าย: สคริปต์แก้โค้ดครั้งเดียว (edit_*), สำเนาเก่า (*_v1, *_before_*, *_backup), dbg, งานทดลอง LLM จริง (real_*, live_*, judg ฯลฯ),
  ui_test/ui_test2/api_test รุ่นเก่า (แทนด้วยรุ่น 3)
- e2e_config.py (ใหม่): URL/พอร์ตจาก env (E2E_FRONTEND 4300, E2E_API 8082, E2E_MOCK_LLM 11501, E2E_MAILPIT 8025, E2E_PG_CONTAINER),
  รหัสผ่านบัญชีทดสอบสุ่มใหม่ทุกรอบตามกฎ backend (หรือ E2E_TEST_PASSWORD), DSN จาก $MEALREC_DSN หรือ backend/.env (test_demo_script),
  path ทั้งหมดสัมพันธ์กับ repo (ไม่มี path ของ scratchpad/เครื่อง), ผลการรัน + ledger ของ test_cleanup อยู่ที่ tests/e2e/shots/ (.gitignore).
  แปลงทุกไฟล์ด้วยสคริปต์ (URL, PW/NEW_PW, "Ab1234!57" → other_password(PW), ชื่อ container, path ไฟล์ใน repo); ตรวจแล้วไม่มี secret
  (มีแค่ตัวอย่างรหัสผ่านที่ผิดกฎในชุดตรวจกฎ เช่น "Ab1234!5")
- README.md: ติดตั้ง (venv ของ scraper + playwright install chromium), เปิด mock LLM 11501 / Mailpit 1025+8025 / backend 8082 / frontend 4300,
  env, ตารางชุดเทสต์ + สิ่งที่ต้องใช้ + อาร์กิวเมนต์พิเศษ (api_random restart, api_test3 iplimit, ui_allergy --c, ui_menu_image --home-text)
- ยืนยันจากตำแหน่งใหม่ (bash tests/e2e/run_suites.sh ui_random ui_pref_allergy api_spin2 test_demo_script): 47/47, 35/35, 27/27, 13/13,
  บัญชีทดสอบไม่ค้าง, ledger ว่าง

## 2026-10-10 (บั๊ก: แชต AI เปิดหน้ารายละเอียดเมนูในแท็บใหม่แล้วหลุด login)
- [frontend ai-chat-state.service.ts (ใหม่), pages/recommend/ai-chat/ai-chat.component.{ts,html}] สาเหตุ: ลิงก์รูป/ชื่อเมนูและ
  "ถูกใจแล้ว · ดูรายละเอียด" ใช้ target="_blank" — ผู้ใช้ที่ไม่ติ๊ก "จำฉัน" มี session ใน sessionStorage ซึ่งแยกตามแท็บ → แท็บใหม่ไม่ได้ login.
  แก้: ลิงก์ไป /menu/:id ใช้ routerLink ในแท็บเดิม; แชต (ข้อความ, conditionsToken, สถานะถูกใจในการ์ด, ข้อความที่พิมพ์ค้าง, ตำแหน่ง scroll)
  ย้ายไป AiChatStateService ระดับ root (หน่วยความจำเท่านั้น) → กดย้อนกลับแล้วแชตครบและเลื่อนไปตำแหน่งเดิม (requestAnimationFrame หลัง render).
  รีเฟรช = ว่างเหมือนเดิม; service ดู auth.currentUser() ด้วย effect — id ผู้ใช้เปลี่ยน (logout, login, สลับบัญชี, guest → login) → ล้างแชตทันที.
  ออกจากหน้าระหว่างรอคำตอบ → คำขอถูกยกเลิก ข้อความโหลดถูกแทนด้วย "ยังไม่ได้คำตอบเพราะออกจากหน้านี้ ลองถามใหม่อีกครั้งนะ" (ไม่ค้างตอนกลับมา)
- ตรวจลิงก์เปิดแท็บใหม่ทั้ง frontend: เหลือแค่ปุ่ม "สนใจซื้อ" ในกล่องเปรียบเทียบสินค้า (menu-detail/ingredient-shop → เว็บร้านค้าภายนอก) — คงแท็บใหม่ไว้;
  ไม่มีลิงก์ภายในเว็บที่เปิดแท็บใหม่แล้ว
- [tests/e2e/ui_ai_chat.py, tests/e2e/quota_reset.py (+reset_ai_chat)] เทสต์: login ไม่ติ๊ก "จำฉัน" (session ใน sessionStorage เท่านั้น) → แชต →
  ถูกใจ 2 เมนู → ลิงก์ไม่มี target → "ถูกใจแล้ว · ดูรายละเอียด" เปิด /menu/:id แท็บเดิม ยัง login → ย้อนกลับ: ข้อความครบ ไม่รีโหลด, ปุ่มยังถูกใจแล้ว,
  scroll กลับตำแหน่งกลางหน้า (หน้ารายละเอียดเลื่อนไปบนสุดก่อน) → "ขอเมนูอื่น" ใช้ token เดิมได้; รีเฟรช → ว่าง; logout แล้วเข้า /recommend/ai
  ในแอป → ว่าง; guest แชตแล้ว login → ว่าง. ui_ai_chat ใช้ login_helper.fill_login และล้างโควตาแชต guest/IP ของวันนี้ตอนเริ่ม
  (เพดาน IP 30/วัน ชนหลังรันหลายรอบ — ui_pref_allergy ด้วย). ผล ui_ai_chat 51/51 · ng build ผ่าน

## 2026-10-10 (แชต AI ของผู้ใช้ที่ login อยู่รอดหลังรีเฟรช)
- [frontend ai-chat-state.service.ts, app.component.ts, pages/recommend/ai-chat/ai-chat.component.{ts,html}]
  ผู้ใช้ที่ login: บันทึกแชต (ข้อความ, conditionsToken, สถานะถูกใจ, ข้อความที่พิมพ์ค้าง) ลง sessionStorage key `kinrai_ai_chat:<user id>`
  (payload มี userId ด้วย) ทุกครั้งที่แชตเปลี่ยน — ไม่เก็บสถานะโหลด/ปุ่มกำลังทำงาน, เก็บไม่เกิน 50 ข้อความล่าสุด, ห่อ try/catch ทุกครั้ง
  (อ่าน/เขียนไม่ได้ → หน่วยความจำ; ข้อมูลเสีย → ลบทิ้ง). รีเฟรช → โหลดกลับ; ปิดแท็บ = หาย (sessionStorage แยกตามแท็บ).
  user id เปลี่ยน (logout, login, สลับบัญชี, guest → login) → ลบ key ของเจ้าของเดิม + key อื่นทั้งหมด และล้างหน่วยความจำ;
  key/payload ไม่ตรงกับผู้ใช้ปัจจุบัน → ลบ. AppComponent สร้าง service ตั้งแต่เปิดแอป → logout ล้างทันทีแม้ยังไม่เคยเข้าหน้าแชต.
  guest: หน่วยความจำอย่างเดียวเหมือนเดิม (ไม่เก็บข้อมูล guest). conditionsToken หมดอายุ (อ่าน exp จาก body ของ token — base64url JSON,
  ไม่ต้องใช้กุญแจ) หรือ backend ตอบ 400 → "ขอเมนูอื่น" ของข้อความนั้น (ทั้งปุ่มรวมและรายมื้อ) กดไม่ได้ + title บอกเหตุผล
- [tests/e2e/ui_ai_chat.py] login → แชต → key เดียวใน sessionStorage (ไม่มีใน localStorage) → รีเฟรช: ข้อความ + ปุ่มถูกใจแล้วครบ,
  "ขอเมนูอื่น" ใช้ได้ → แก้ exp ของ token ที่เก็บให้หมดอายุ → รีเฟรช: ปุ่มกดไม่ได้; คำตอบใหม่กดได้; login แบบ "จำฉัน" แชตในแท็บหนึ่ง →
  ปิดแท็บ เปิดแท็บใหม่ → ยัง login แต่แชตว่าง; logout → แชตว่าง + ไม่มี key; guest ไม่เก็บอะไร + รีเฟรช → ว่าง; ส่วนที่ต้องเริ่มแชตใหม่ล้าง key ก่อน.
  ผล ui_ai_chat 60/60 · ng build ผ่าน

## 2026-10-10 (BMI ในหน้าโปรไฟล์และ Dashboard)
- [backend analysis-rules.yml (bmi-categories + tone), config/AnalysisProperties.BmiCategory(+tone), service/analysis/AnalysisRules
  (Bmi + tone, bmiOrNull, bmiScale), api/account/dto/AccountResponse (+bmi, +bmiScale ต่อท้าย), AccountService, EmailChangeService]
  GET/PATCH /api/users/me ส่ง bmi {value, category, tone} (ไม่มีน้ำหนักหรือส่วนสูง → null) และ bmiScale (เกณฑ์ทั้งหมด) ต่อท้าย —
  คำนวณด้วย AnalysisRules.bmi ตัวเดียวกับผลวิเคราะห์ (ไม่เขียนสูตรใหม่); tone ของแต่ละระดับอยู่ใน yml (ปกติ good, น้ำหนักน้อย/เกิน warn, อ้วน bad)
- [frontend bmi.ts (ใหม่), shared/bmi-badge (ใหม่), account.service.ts, pages/profile/account/{account.component.{ts,html}, account-bmi.css (ใหม่)},
  pages/profile/{profile-dashboard.component.{ts,html}, profile-dashboard-bmi.css (ใหม่)}] หน้าโปรไฟล์: แถว "BMI" ใต้น้ำหนัก/ส่วนสูง
  เหนืออาหารที่แพ้ — ค่า 1 ตำแหน่ง + ป้ายสี + "เกณฑ์สำหรับคนเอเชีย"; ไม่มีค่า → "-" + "กรอกน้ำหนักและส่วนสูงเพื่อดูค่า BMI". โหมดแก้ไข:
  computeBmi (ฟังก์ชันเดียว) คำนวณขณะพิมพ์ — สูตรเดียวกับ backend แบบจำนวนเต็ม (ปัด HALF_UP ไม่มีปัญหา float ที่ขอบ .x5) และจัดระดับจาก
  bmiScale ของ backend (ไม่เขียนเกณฑ์ซ้ำ); ค่าที่ไม่ผ่าน validator → "-". Dashboard: การ์ด BMI ใบที่ 4 ข้างการ์ดสรุป (จากโปรไฟล์ที่ layout โหลด)
  ไม่มีค่า → "-" + ลิงก์ "กรอกข้อมูล" → /profile; สไตล์การ์ดอยู่ไฟล์แยก (โหลดหลัง CSS หลัก) ไม่แตะไฟล์ CSS ที่เจ้าของกำลังแก้
- หมายเหตุ: ยังมี BMI อีกชุดใน api/profile/dto/BmiInfo + service/profile/BmiCategory (Profile API เดิม ไม่มีหน้าเว็บเรียก) — ปัด 2 ขั้นและเกณฑ์
  ต่างกัน ("ท้วม"/"อ้วน" ≥ 25) ไม่ได้แก้ในงานนี้
- เทสต์: AccountControllerTest 12 (+bmiFromProfile_sameRulesAsAnalysis_atBoundaries: ไม่มีค่า/มีแค่น้ำหนัก → null, 73.7/73.8/74/91.7/91.9/92/
  99.7/100/119.7/120 กก. @200 ซม. = 18.4…30.0 + ระดับ + tone, ล้างส่วนสูง → null), EmailChangeControllerTest 10, AnalysisControllerTest 9,
  AnalysisRulesTest 7 ผ่าน · ng build ผ่าน · tests/e2e/ui_bmi 13/13 ใหม่ (แถว BMI ตำแหน่งถูก, ไม่มีค่า → "-" + ข้อความ, พิมพ์แล้วอัปเดตก่อนบันทึก,
  ค่าขอบเกณฑ์ขณะพิมพ์ = ที่คาด = backend ทุกค่า, ล้างส่วนสูง/ค่าผิด → "-", บันทึกแล้วโหมดดูตรง, การ์ด Dashboard ใบที่ 4 แถวเดียว + ไม่มีค่า → ลิงก์
  กรอกข้อมูล, 390 ไม่ล้น) · ui_profile 45/45 · ui_dashboard_data 31/31

## 2026-10-10 (ลบ BMI ชุดเก่าใน Profile API)
- [api/profile/dto/BmiInfo.java (ลบ), service/profile/BmiCategory.java (ลบ), api/profile/dto/ProfileResponse, service/profile/ProfileService]
  BMI ชุดเก่ามีที่ใช้ที่เดียว: GET/PATCH /api/profile/me (ไม่มีหน้าเว็บเรียก) — เปลี่ยนให้คำนวณด้วย AnalysisRules.bmiOrNull (สูตร/เกณฑ์
  analysis-rules.yml ตัวเดียวกับผลวิเคราะห์และ /api/users/me) แล้วลบ BmiInfo + BmiCategory. รูปแบบ bmi ของ /api/profile/me เปลี่ยนจาก
  {value, category (enum), categoryLabelTh, basis, disclaimer} เป็น {value, category, tone} เหมือน /api/users/me
  (ป้ายเปลี่ยน: "ท้วม" → "น้ำหนักเกิน", ≥ 25 "อ้วน" → "อ้วนระดับ 1/2"; ปัด HALF_UP ขั้นเดียวแทนปัด 2 ขั้น)
- เทสต์: ProfileControllerTest 1 ใหม่ (401, ไม่มีค่า → null, 73.8/92/100 กก. @200 ซม. = 18.5 ปกติ / 23.0 น้ำหนักเกิน / 25.0 อ้วนระดับ 1 และ
  เท่ากับ bmi ของ /api/users/me) · AccountControllerTest 12, AnalysisControllerTest 9, AnalysisRulesTest 7 ผ่าน

## 2026-10-10 (รูปที่ยังเกิน 300KB → WebP)
- [frontend/public/images/{analysis/groups/vitamin|carb|protein|fat|mineral, analysis/health-banner, dashboard/banner-left|right,
  main/bg, main/login, banner/b4|b11|b12}.webp (แทน .png), analysis-dialog.component.html, homes/analysis/analysis.component.html,
  homes/home/home.component.html, kinrai.component.ts, profile-dashboard.component.html, tests/e2e/ui_analysis.py, .gitignore]
  แปลงรูปที่ยังเกิน 300KB 13 รูปเป็น WebP quality 85 ขนาดพิกเซลเท่าเดิม (bg 1914×901 คงเดิม) รวม 7,347KB → 761KB (ทุกรูป ≤ 110KB).
  รูปโปร่งใสจริง (banner b4/b11/b12) คง alpha; อีก 10 รูปเป็น RGBA แต่ทึบทั้งรูป (min alpha 255) → WebP ไม่มี alpha (ไม่เสียอะไร).
  แก้ทุกจุดที่อ้างชื่อไฟล์ (รวม groups ที่ประกอบชื่อแบบ dynamic) และลบ .png เดิม; main/login.png ไม่มีโค้ดที่ไหนอ้าง (แปลงตามกฎแต่ไม่ได้ใช้).
  ต้นฉบับ (ก่อนย่อ/แปลง ทั้ง 37 รูป) ย้ายจาก scratchpad มาไว้ frontend/images_originals/ (.gitignore). สคริปต์แปลงเป็นงานครั้งเดียว
  (รายชื่อไฟล์ตายตัว) จึงไม่ commit และไม่เพิ่ม Pillow ใน requirements (Pillow อยู่ใน venv ของ scraper แล้ว)
- ตรวจ: ภาพหน้าจอก่อน/หลัง 1440 + 390 (หน้า /, /home, /analysis, pop-up วิเคราะห์, Dashboard) ไม่มีรูปเสีย; ต่างกันเฉลี่ย 0.2–0.4/255
  (ส่วนที่ต่างมากคือชื่อผู้ใช้ทดสอบใน navbar), หน้า / ต่าง 4/255 เพราะแบนเนอร์เลื่อนอยู่ (ภาพเหมือนกัน) · ng build ผ่าน · ui_analysis 68/68

## 2026-10-10 (ลบรูปที่ไม่ได้ใช้)
- [frontend/public/images/main/login.webp] ลบ — ไม่มีโค้ด frontend/backend/เทสต์ที่ไหนอ้าง (ต้นฉบับยังอยู่ใน frontend/images_originals/main/login.png ในเครื่อง)

## 2026-10-10 (ตรวจ responsive ทั้งเว็บ — ขั้น 1: ตรวจอย่างเดียว ยังไม่แก้)
- [tests/e2e/ui_responsive_audit.py (ใหม่), tests/e2e/README.md] สคริปต์ตรวจ responsive: ทุกหน้า + ทุก pop-up ที่ 360/390/768/1024/1440
  ทั้ง guest และ login (ผู้ใช้ทดสอบ 1 คนต่อขนาดจอ มีโปรไฟล์/ความชอบ/แพ้อาหาร/ถูกใจ/ผลวิเคราะห์ ลบตอนจบด้วย test_cleanup) วัดจาก DOM:
  scroll แนวนอน, element ล้นจอ, ข้อความล้น/ถูกตัด, ปุ่ม < 44px และตัวอักษร < 14px (เฉพาะ ≤ 390), รูปยืด, pop-up ล้นจอ → findings.json + ภาพเต็มหน้า
  (shots/ ไม่ commit). รอบ before: 190 หน้าจอ ไม่มี scroll แนวนอน/รูปยืด/pop-up ล้นจอ
- ผลที่พบ (รายงานให้เจ้าของแล้ว รออนุมัติก่อนแก้): พัง = navbar ≤ 640px ซ่อนแท็บทั้งหมดโดยไม่มีเมนูแทน (เสนอ ☰ ที่ ≤ 767px), ไม่มี route
  หน้าไม่พบ (หน้าขาว); ดูไม่ดี = navbar 768 ตัดบรรทัด, สุ่มเมนูหลังสุ่มที่ 1024 (จานเล็ก ป้ายตัด 4 บรรทัด), แท็บโปรไฟล์ 360/390 "ออกจากระบบ"
  ถูกตัด, images/analysis/waiting.png ไม่มีไฟล์, ปุ่มเล็ก ~30 ชนิด, ตัวอักษร 9.5–10.5px; เล็กน้อย = ตัวอักษร 11–13.5px, จานทับ breadcrumb ที่ 768.
  breakpoint ใน CSS มี 15 ค่า (380–1100) — เสนอรวมเป็น 479.98 / 767.98 / 1023.98 / 1199.98

## 2026-10-10 (responsive ขั้น 2 — breakpoint กลาง)
- [frontend/src/styles.css, frontend/scripts/check-breakpoints.mjs (ใหม่), frontend/package.json, CSS 40 ไฟล์] ประกาศ breakpoint กลาง
  `--bp-sm 479.98 / --bp-md 767.98 / --bp-lg 1023.98 / --bp-xl 1199.98` (max-width) ใน styles.css แล้วเปลี่ยน @media เดิม 15 ค่าให้เป็น 4 ค่านี้
  (380/420/480 → sm; 520/599.98/600/640/700/760 → md; 860/899.98/900 → lg; 1024/1100 → xl — 1024 ไป xl เพื่อให้หน้าประวัติที่ 1024px เหมือนเดิม).
  @media อ่าน custom property ไม่ได้ จึงเขียนค่าตรง ๆ และมี `npm run check:breakpoints` (อ่านค่าจาก --bp-* ใน styles.css) ล้มเมื่อเจอค่าอื่น/min-width.
  หน้าตาเปลี่ยนเฉพาะช่วงระหว่างค่าเดิมกับค่าใหม่ (เช่น 641–767px); ที่ 1440 ไม่เปลี่ยน · ng build ผ่าน (budget warning 12 ตัวเท่าเดิม)

## 2026-10-10 (responsive ขั้น 2 — navbar: เมนู ☰ บนมือถือ + แท็บไม่ตัดบรรทัดที่ 768)
- [shared/navbar/navbar.component.{html,ts,css}, tests/e2e/ui_navbar_mobile.py (ใหม่), README, run_suites.sh]
  เดิม ≤ 640px แท็บ หน้าหลัก/แนะนำ/วิเคราะห์/ประวัติ ถูกซ่อนโดยไม่มีเมนูแทน (พัง). ตอนนี้ ≤ 767.98px มีปุ่ม ☰ (44×44) ข้างโลโก้ → แผงเมนูลงจากใต้ navbar
  แถวละ ≥ 48px (แท็บปัจจุบันมีแถบซ้าย); ปิดเมื่อเลือกแท็บ (รวมแท็บของหน้าปัจจุบัน) / เปลี่ยนหน้า / Esc (focus กลับ ☰) / คลิกนอกแผง / กด ☰ ซ้ำ;
  aria-expanded + aria-controls; เปิดแผงแล้ว dropdown ผู้ใช้ปิด และกลับกัน. ชื่อผู้ใช้ยังแสดงที่ 360 (พอดี: โลโก้ 60 + ☰ 44 + ปุ่ม 170 ≤ 308px).
  768–1023.98px: ขอบ navbar 100+50 → 16+24px, ระยะแท็บ 60 → 28px, `white-space:nowrap` ที่แท็บ/ปุ่มเข้าสู่ระบบ → ไม่ตัด 2 บรรทัด ไม่ชิดกัน.
  1024 / 1440 ไม่เปลี่ยน · ui_navbar_mobile 48/48 · ui_usermenu 54/54 · ng build ผ่าน

## 2026-10-10 (responsive ขั้น 2 — หน้าไม่พบ)
- [pages/not-found/ (ใหม่), app.routes.ts] เดิม URL ที่ไม่มีอยู่จริงได้หน้าขาว (ไม่มี route `**`) → หน้าไม่พบ: navbar, "404",
  "ไม่พบหน้าที่คุณต้องการ", ปุ่มกลับหน้าหลัก (สูง 48px); URL คงเดิม ไม่ redirect · ทดสอบใน ui_navbar_mobile (360 / 1440)

## 2026-10-10 (responsive ขั้น 2 — หน้าสุ่มเมนู 768–1199px)
- [recommend/random-mode/random-mode.component.css, random-result.css] จานกับการ์ดเรียงบน-ล่างตั้งแต่ ≤ 1199.98px (เดิมสลับเป็นแนวนอนที่ ≥ 900px
  → ที่ 1024 จานเหลือ ~100px ข้างการ์ด); การ์ดกว้างไม่เกิน 740px กลางจอ. โหมดเรียงบน-ล่างไม่ยกจานขึ้น (margin-top −40px → 0) และเว้นที่บน
  44px ให้ป้าย → จานไม่ทับแถบ breadcrumb ที่ 768. ป้าย "เมนูแนะนำสำหรับคุณ" nowrap (2 บรรทัดตาม <br> เสมอ, เดิมที่ 1024 ตัด 4 บรรทัด).
  emoji จานว่างย่อตามขนาดจาน (container query `min(80px, 40cqi)`) ไม่ล้นกรอบ. ที่ 1440 ไม่เปลี่ยน · ui_random 47/47 · ui_spin2 42/42

## 2026-10-10 (responsive ขั้น 2 — แท็บโปรไฟล์/Dashboard บนมือถือ)
- [pages/profile/profile-layout.component.css, tests/e2e/ui_dashboard.py] ≤ 479.98px แท็บ บัญชีของฉัน/Dashboard/ประวัติ/ออกจากระบบ เป็นตาราง 2×2
  (เดิมแถวเดียวเลื่อนได้ "ออกจากระบบ" ถูกตัดที่ขอบขวาโดยไม่มีอะไรบอก); ช่องสูง ≥ 44px ตัวอักษร 14px (เดิม 12.5). 768+ ไม่เปลี่ยน.
  ui_dashboard ตรวจ 2 แถวแทน 1 แถว → 13/13 · ui_profile 45/45 · ui_dashboard_data 31/31

## 2026-10-10 (เทสต์ ui_history ที่ล้าสมัย)
- [tests/e2e/ui_history.py] ข้อ "hero art placeholders show paths" ล้มเพราะรูป images/history/hotpot.png, veggies.png ถูกเพิ่มแล้ว (6fbde06)
  → เปลี่ยนเป็นตรวจว่ารูปทั้งสองโหลดได้และไม่มี placeholder · ui_history 52/52

## 2026-10-10 (responsive ขั้น 2 — รูปหน้าประมวลผล)
- [frontend/public/images/analysis/waiting.png] รูปของเจ้าของ (720×502, 85KB) วางตรง path ที่ analysis-processing ใช้อยู่แล้ว
  (`images/analysis/waiting.png`) → ไม่มีกรอบ placeholder อีก ไม่ต้องแก้โค้ด (ตรวจในภาพ after ของ ui_responsive_audit)

## 2026-10-11 (responsive ขั้น 2 — พื้นที่กด 44×44 บนมือถือ)
- [frontend/src/styles.css, template 27 ไฟล์ (98 จุด), profile-dashboard.component.css, ai-chat-messages.css] ≤ 767.98px:
  `.hit44` (styles.css) = ::after โปร่งใสขยายพื้นที่กดเป็นอย่างน้อย 44×44 รอบปุ่ม/ลิงก์ — หน้าตาไม่เปลี่ยน (ปุ่มปิด pop-up, ส่งแชต, ลบแท็กแพ้อาหาร,
  breadcrumb, ลิงก์ข้อความ, chip, toggle, ปุ่มในฟอร์ม/ไดอะล็อก ฯลฯ); ตัวที่ position:absolute อยู่แล้วคงเดิม (selector ของ component ชนะ).
  `.min44` = input/select ที่มี ::after ไม่ได้ สูงขั้นต่ำ 44px (login/register/ลืมรหัสผ่าน, น้ำหนัก/ส่วนสูง/อายุ, เลือกวัน/ช่วง/มื้อ).
  .detail-btn บน Dashboard มือถือ static → relative (ไม่งั้นพื้นที่กดไปอ้างอิงการ์ด); ชื่อเมนูในแชต (ตัดด้วย … overflow:hidden ใช้ ::after ไม่ได้)
  ใช้ padding 10px + margin −10px + min-width 44px แทน. ที่ 768+ ไม่มีผล.
- ผล (ui_responsive_audit วัดพื้นที่กดรวม ::after): ปุ่ม/ลิงก์ < 44px ที่ 360/390 จาก ~80 ชนิด → 0 (label ไม่นับแล้ว — เป้าหมายจริงคือ input)

## 2026-10-11 (responsive ขั้น 2 — ขนาดตัวอักษรบนมือถือ)
- [CSS 30 ไฟล์ + liked-card.component.ts, frontend/scripts/check-breakpoints.mjs] ≤ 767.98px เพิ่มบล็อก @media ท้ายไฟล์ (selector เดิม → ชนะด้วยลำดับ):
  เนื้อหาหลัก → 14px (ย่อหน้า/คำอธิบาย pop-up, ข้อความแชต, คำแนะนำ, ป้ายฟอร์ม, ชื่อวัตถุดิบ/สินค้า, ปุ่ม/ลิงก์ข้อความ, ข้อความ error),
  ข้อความรอง (small/em, หน่วย, chip/pill, ตัวนับ, หมายเหตุ, kicker/ขั้นที่) → อย่างน้อย 12px (เดิมเล็กสุด 9.5px; 12–13.5px เดิมคงไว้).
  ไม่แตะ: ป้ายแกนกราฟ SVG (ย่อตามกราฟ), ไอคอนตัวอักษร (× ▶ BMI ในไอคอน), ข้อความ placeholder รูป. ที่ 768+ ไม่มีผล.
  check-breakpoints สแกน styles แบบ inline ใน *.component.ts ด้วย.
- ผลที่ 360/390: ตัวอักษร < 12px 0 จุด (เดิม 40+ จุด); ไม่มี scroll แนวนอน/ข้อความล้น.
  analysis-review.component.css 7.98kB (เดิม 7.86kB) ใกล้ budget error 8kB ของ angular.json — แก้ไฟล์นี้ต่อควรย้ายบางส่วนไปไฟล์ร่วม

## 2026-10-11 (ชุดเทสต์ e2e ที่รันไม่ได้หลังย้ายเข้า repo)
- [tests/e2e/{api_test3, ui_test3, ui_allergy, ui_menu_image, ui_menu_ingredients, ui_menu_shop}.py, menu_picks.py (ใหม่), e2e_config.py]
  6 ชุดล้มตั้งแต่บรรทัดแรก ๆ (ไม่เกี่ยวกับหน้าเว็บ): ขาด `import sys` (ui_allergy, ui_menu_image), ไม่ได้ประกาศ PW (api_test3, ui_test3),
  อ่านไฟล์ fixture ที่เคยอยู่ใน scratchpad (h_old/h_valid.txt = bcrypt hash, picks.json = เมนูตัวอย่าง).
  → `e2e_config.bcrypt_hash()` สร้าง hash ตอนรันด้วย pgcrypto ใน DB (SELECT อย่างเดียว; รหัสผ่านเทสต์สุ่มใหม่ทุกรอบจึงเก็บไฟล์ไม่ได้),
  `menu_picks.load()` หาเมนู "ไม่มีรูปสินค้าเลย"/"มีครบ" จาก DB + API แล้วเก็บ shots/picks.json.
  api_test3 ปิด Mailpit เพื่อจำลอง SMTP ล่ม แล้ว `docker start` — แต่ README เปิดด้วย --rm (stop = ลบ) → start ไม่ได้ ทำให้ชุดถัดไปล้ม;
  ตอนนี้ถ้า start ไม่ได้จะ `docker run` ใหม่.
- ผล: api_test3 49/49, ui_test3 48/48, ui_allergy 16/16, ui_menu_image 15/15, ui_menu_shop 71/71.
  ui_menu_ingredients 62/69 — 7 ข้อที่ล้มล้าสมัย: คาดว่าการ์ดวัตถุดิบเป็น <a target=_blank> แต่ตั้งแต่ ed94fb3 เป็นปุ่มเปิดกล่องเปรียบเทียบสินค้า
  (ui_menu_shop ตรวจพฤติกรรมใหม่แล้ว) + ข้อจำลองรูป 404 → ยังไม่ได้แก้ (รอเจ้าของตัดสินว่าจะเขียนชุดนี้ใหม่หรือรวมกับ ui_menu_shop)

## 2026-10-11 (responsive ขั้น 2 — ตรวจซ้ำหลังแก้)
- [tests/e2e/ui_responsive_audit.py] เพิ่มสถานะ navbar-menu-open (☰ ที่ ≤ 767px); พื้นที่กดวัดรวม ::before/::after ที่ position:absolute
  (ถ้าตัวเองไม่ overflow:hidden), ไม่นับ label; ข้อความล้นของตัวที่มี .hit44 วัดด้วย Range (::after ทำให้ scrollWidth เกินโดยข้อความไม่ล้น).
- รอบ after 192 หน้าจอ (5 ขนาด × guest/login): scroll แนวนอน 0, ข้อความล้น 2 → 0, ปุ่ม < 44px ที่ 360/390 72 ชนิด (412 จุด) → 0,
  ตัวอักษร < 12px 31 ชนิด (เล็กสุด 9.5) → 0 (เล็กสุด 12), รูปยืด/pop-up ล้นจอ 0. 1440: pixel ต่าง 0.00 ใน 23/38 หน้า ที่เหลือต่างเฉพาะข้อมูลทดสอบ
  (ชื่อผู้ใช้สุ่ม, เมนูที่สุ่มได้, รูปสินค้า) + หน้าไม่พบ/รูป waiting ที่เพิ่มใหม่; navbar guest ตรงกันทุก pixel · ng build ผ่าน

## 2026-10-11 (รวม ui_menu_ingredients เข้า ui_menu_shop)
- [tests/e2e/ui_menu_shop.py, ui_menu_ingredients.py (ลบ), menu_picks.py, README.md, run_suites.sh] ย้ายข้อตรวจการจัดวางที่ยังใช้ได้มาไว้ใน ui_menu_shop:
  ลำดับวัตถุดิบ = position (ต้มยำไก่ + เย็นตาโฟ), 6/4/3 คอลัมน์ที่ 1440/800/390 + ไม่มี scroll แนวนอน, รูปวงกลมขนาดเท่ากัน + contain พื้นขาว,
  ชื่อ clamp 2 บรรทัด + title, หัวข้อ "วัตถุดิบอื่น ๆ" + เส้นคั่นใต้การ์ด, ป้าย "ชื่อ · ปริมาณ", เมนูที่มีสินค้าครบไม่มีป้าย/หัวข้อ, ภาพส่วนประกอบ 4 เมนู.
  ลบข้อล้าสมัย: การ์ด/ป้ายเป็น <a target=_blank> + ไอคอนลิงก์ (ตั้งแต่ ed94fb3 เป็นปุ่มเปิดกล่องเปรียบเทียบสินค้า).
- ข้อ "รูป 404 → ย้ายเป็นป้าย" ที่ล้ม: ไม่ใช่บั๊ก — groupIngredients() ตั้งใจลองรูปสินค้าแต่ละร้านต่อเมื่อรูปเดิมโหลดไม่ได้ (ed94fb3)
  และจะเป็นป้ายก็ต่อเมื่อทุกรูปเสีย; เทสต์เดิมบล็อกแค่รูปแรก การ์ดจึงยังอยู่ด้วยรูปสินค้า. ui_menu_shop ตรวจทั้งสองกรณีอยู่แล้ว → ไม่ย้ายข้อนี้
- ui_menu_shop 113/113 (เดิม 71)

## 2026-10-11 (หน้าผลการวิเคราะห์: ไอคอนคะแนน, การ์ด 5 หมู่, กรอบคำแนะนำ)
- [frontend/public/images/analysis/score/{beneficial,limit,sweet-fat-salt,pattern}.webp, analysis.service.ts (SCORE_ICON_SRC),
  pages/analysis/result/*, pages/analysis/analysis-shared.css, tests/e2e/ui_analysis_result.py (ใหม่), README, run_suites.sh]
  ไอคอนคะแนน 4 ด้าน: emoji (🥗 🍟 🧂 🍽️) → รูปของเจ้าของ (ชื่อไฟล์ตรงกับ key ใน AnalysisProperties). รูปเดิม PNG 548–804px 655–1,085KB
  → crop กลางเป็นจัตุรัส 96×96 WebP q85 (2.7–4.7KB; แสดงในวงกลม 38px object-fit:cover อยู่แล้ว) ต้นฉบับอยู่ frontend/images_originals/analysis/score/.
  path กำหนดที่เดียว (SCORE_ICON_SRC) — หน้าผลเป็นจุดเดียวที่แสดงคะแนน 4 ด้าน; alt = ชื่อด้าน; โหลดไม่ได้ → emoji จาก backend (ScoreInfo.icon).
  การ์ด 5 หมู่: ครบ = หัวข้อ + ไอคอนเขียว, ไม่ครบ = หัวข้อแดง + ไซเรนแดงบนวงกลมชมพู — ใช้สี tone good/bad ชุดเดิมของป้ายระดับ/หน้าประวัติ
  (#2F4A10/#E6F4C8, #9b1c1c/#FCDADA) ย้ายเป็นตัวแปร --tone-* ใน analysis-shared.css ใช้ร่วมกับป้ายระดับ; contrast บนพื้นขาว ~10:1 / ~7.6:1.
  กรอบคำแนะนำ max-width 640 → 860 (เท่าการ์ดคะแนน) + ข้อความชิดซ้าย.
- ใช้ emoji เป็นไอคอนที่อื่น (ยังไม่เปลี่ยน — รอเจ้าของ): ตัวเลือกอาหารที่แพ้ (allergy-picker: 🦐🦀🦪🐟🥜🫘🥛🥚🌾🥯, ⚠️ รายการที่เพิ่มเอง, 🙂 "ไม่มีอาหารที่แพ้"),
  ภาพสำรองของการ์ดรส/ประเภทอาหารใน pop-up ความชอบ (🌶️🍋🍯🧂🥗🍳🍗🍲🍜 — ใช้เมื่อรูปโหลดไม่ได้), จานว่างหน้าสุ่ม 🍲,
  ไอคอนข้อมูลผู้ใช้ในหน้าผล (⚖ ⚥), ลูกศร ➜ การ์ดเมนูหน้าแรก, ✕ ลบแท็กแพ้อาหาร, ♡ ข้อความตกแต่งหน้าผล
- เทสต์: ui_analysis_result 50/50 (ครบ/ไม่ครบ ที่ 1440/1024/390: สีหัวข้อ+ไอคอน, contrast ≥ 4.5, ขอบกรอบคำแนะนำ = การ์ดคะแนน ±1px,
  ชิดซ้าย, ไอคอนรูปโหลดได้ + alt + 38×38; route รูป 404 → emoji ครบ 4 ด้าน) · ui_analysis 68/68 · ng build ผ่าน
  (analysis-result-sections.css 4.23kB ไกลจาก 8kB ไม่ต้องย้าย)

## 2026-10-11 (รูปเมนูของเรา — A+B: checklist + โฟลเดอร์)
- [scraper/processing/images/{__init__,common,build_checklist}.py (ใหม่), scraper/data/images/search_terms_cache.json,
  recipe_images/{checklist.xlsx, README.md}, .gitignore] เตรียมให้เจ้าของใส่รูปเมนูเองจาก Pexels/Unsplash/Pixabay แทนรูป aroifin.com
  - build_checklist: เมนู 710 รายการ (ไม่รวมรายการซ่อน suspect-recipes.txt 1 เมนู) เรียงความนิยม (ถูกใจ + สุ่มได้) มากไปน้อย; คอลัมน์ ลำดับ,
    id, ชื่อไฟล์ ({id}.jpg ให้คัดลอก — id เป็น UUID 36 ตัว), ชื่อสั้น (displayName จาก backend API — logic อยู่ที่ backend ที่เดียว),
    ชื่อเต็ม, ประเภท (tag เครื่องดื่ม/ของหวาน → คำขึ้นต้นชื่อสั้น → tag อื่น → คำในชื่อ; tag "เมนูข้าวราดแกง" ไม่นับเป็นแกง),
    คำค้นภาษาอังกฤษ (ร่างด้วย qwen3.5:9b ใน Ollama ทีละ 20 เมนู ~5 นาที, cache ใน scraper/data/images — รันซ้ำไม่ถามใหม่),
    ถูกใจ, สุ่มได้ + ช่องให้กรอก (พื้นเหลือง): แหล่งที่มา, เว็บ (dropdown Pexels/Unsplash/Pixabay), ชื่อช่างภาพ, หมายเหตุ.
    ตรึงแถวหัว, ฟิลเตอร์, ฟอนต์ Tahoma; สร้างซ้ำได้ — ค่าที่เจ้าของกรอก (รวมคำค้นที่แก้เอง) คงไว้ + สำรองไฟล์เดิมใน recipe_images/backup/
  - DB อ่าน/เขียนผ่าน `docker exec mealrec-postgres psql` (common.psql/query): psycopg2 ใช้ไม่ได้แล้วบนเครื่องนี้ —
    Windows Application Control บล็อก DLL ของ libpq ("An Application Control policy has blocked this file"); ชื่อ DB/ผู้ใช้อ่านจาก backend/.env
  - .gitignore: recipe_images/incoming/, backup/ และไฟล์รูปทุกไฟล์ใต้ recipe_images/ (checklist.xlsx, manifest.csv, README เข้า git)

## 2026-10-11 (รูปเมนูของเรา — C: สคริปต์ตรวจความคืบหน้า)
- [scraper/processing/images/check_images.py (ใหม่), scraper/tests/test_recipe_images_check.py (ใหม่)] ตรวจ recipe_images/incoming/
  เทียบ checklist.xlsx (อ่านไฟล์อย่างเดียว ไม่แตะ DB/Cloudinary): ทำแล้ว x/710 + ตามประเภท, ชื่อไฟล์ไม่ใช่ id ใน checklist, นามสกุลไม่รองรับ,
  id ซ้ำ (หลายไฟล์ต่อเมนู), ไม่ใช่รูป/ไฟล์เสีย (PIL verify), ด้านสั้น < 400px, ใหญ่ > 15MB, ยังไม่กรอกแหล่งที่มา/เว็บ/ช่างภาพ (บอกช่องที่ขาด),
  เตือนรูปเหมือนกันทุกพิกเซลแต่คนละเมนู. inspect() คืนผลให้สคริปต์อัปโหลดใช้ (เฉพาะรูปที่ผ่าน + เครดิตครบ) · unittest 6/6

## 2026-10-11 (รูปเมนูของเรา — E: DB + backend)
- [db/migration/V18__recipe_cdn_image.sql (ใหม่ — apply แล้วผ่าน backend เทสต์ 8082), domain/recipe/Recipe, service/recipe/RecipeImage (ใหม่),
  RecipeSummary, RecipeDetail (+ imageCredit ต่อท้าย), RecipeQueryService, RecipeSearchService, RandomSpinService, RandomBannerService,
  RecipeRepository.BannerCandidate (+ cdnImageUrl), MenuFacts.Facts (+ cdnImageUrl), MenuIndex, AnalysisService, DayMeals]
  recipe.cdn_image_url (varchar 500) + recipe.image_credit (jsonb {site, photographer, url}); image_url เดิมไม่แตะ.
  ทุก API ที่คืนรูปเมนูใช้ cdn_image_url ผ่าน RecipeImage: การ์ด/รายการ = c_limit,w_600,f_auto,q_auto, รูปหลักหน้ารายละเอียด/จานหน้าสุ่ม
  (ผลสุ่ม + แบนเนอร์) = c_limit,w_1200,f_auto,q_auto (แทรกหลัง /image/upload/); ไม่มีรูปของเรา → null (ไม่ส่งรูป aroifin แล้ว → หน้าเว็บภาพสำรอง).
  ตัวคัดเมนูที่เคยใช้ "มีรูป" (แบนเนอร์/สุ่ม/แชต AI/เมนูแนะนำ) ยังดู image_url เดิม — ไม่งั้นทุกฟีเจอร์ว่างจนกว่าจะมีรูปของเรา.
  GET /api/recipes/{id}: imageCredit = {site, photographer, url} เฉพาะเมนูที่มีรูปของเราและเครดิตครบ/ลิงก์ http(s), ไม่งั้น null.
- เทสต์: RecipeImageTest 3, RecipeCdnImageTest 3 (ใส่ค่าให้ 1 เมนูชั่วคราว: detail = w_1200 + เครดิต + sourceUrl, ไม่มีรูป = null ไม่มี wp-content,
  search/list = w_600 หรือ null) · AnalysisControllerTest / TrendsControllerTest ปรับข้อ "imageUrl ขึ้นต้น http" → null หรือ Cloudinary ·
  mvnw test ทั้งชุด 307 ผ่าน

## 2026-10-11 (รูปเมนูของเรา — D: สคริปต์อัปโหลด)
- [scraper/processing/load/recipe_images.py (ใหม่), scraper/tests/test_recipe_images_upload.py (ใหม่)]
  อ่านเฉพาะรูปที่ผ่าน check_images และกรอกเครดิตครบ → ครอปตรงกลาง 1:1 (สัดส่วนเดียวที่ใช้ได้ทุกจุด: รูปหลัก/จานเป็นวงกลม, การ์ด cover)
  → ด้านยาว ≤ 1200px → WebP q85 → Cloudinary Upload API แบบ signed (requests): folder kinrai/recipes, public_id recipe_{id}, overwrite +
  invalidate (เปลี่ยนรูป = ทับ). ไม่แตะ kinrai/avatars (ตรวจ public_id ที่ได้กลับ + destroy ปฏิเสธ path นอก kinrai/recipes/).
  แผนต่อเมนู: อัปโหลด (ใหม่ / sha256 เปลี่ยน / DB ยังไม่มี url) · แก้เครดิตอย่างเดียว · ข้าม — manifest.csv
  (id, source_file, public_id, secure_url, sha256, uploaded_at). ค่าเริ่มต้น dry-run (ไม่เรียก Cloudinary ไม่เขียน DB/manifest);
  --commit: usage API (แพ็กเกจ Free ใช้ credits: 1 credit = 1GB) ถ้าหลังอัปโหลดเกิน --max-usage 70% → หยุด → pg_dump -t recipe
  ไป database/backup/ → อัปโหลด (รูปที่ล้มข้ามไป) → UPDATE ใน transaction เดียว (รายงานแถวที่เปลี่ยน) → manifest. --limit N = ทีละชุด,
  --remove <id> = ลบออกจาก Cloudinary + DB + manifest. DB ผ่าน psql ใน container; ค่า Cloudinary จาก CLOUDINARY_URL ใน backend/.env.
- unittest 11/11 (Cloudinary/DB/pg_dump ปลอม): dry-run ไม่แตะอะไร, รันซ้ำไม่อัปโหลดซ้ำ, เปลี่ยนรูปแล้วอัปโหลดทับ public_id เดิม,
  แก้เครดิตอย่างเดียว, เกินโควตาแล้วหยุด, --limit, ครอป 1:1 ≤ 1200 WebP, ลบ, ห้ามลบนอก kinrai/recipes, ลายเซ็นตรงตัวอย่างในเอกสาร Cloudinary

## 2026-10-11 (รูปเมนูของเรา — F: เครดิตในหน้ารายละเอียดเมนู + หน้าเว็บรับรูป null)
- [recipe.service.ts (imageCredit, sourceUrl), menu-detail.component.{html,ts}, menu-detail-sections.css, random-spin.service.ts,
  home.component.ts, random-mode.component.ts] ใต้รูปหลัก: "ภาพโดย {ช่างภาพ} จาก {เว็บ}" ลิงก์หน้ารูป (แท็บใหม่, noopener) เฉพาะเมนูที่มี
  รูปของเรา; ใต้วิธีทำ: "สูตรอาหารจาก aroifin.com" ลิงก์ source_url (แท็บใหม่) ทุกเมนู — เป็นลิงก์อย่างเดียว ไม่โหลดอะไรจาก aroifin; ตัวอักษร 12px.
  ไม่มีเครดิตบนการ์ดเล็ก. รูปหลักแสดงเสมอ (เดิมซ่อนเมื่อไม่มี url) → ไม่มีรูปของเรา = ภาพสำรอง. type imageUrl ของ RecipeCard/BannerItem/
  การ์ดหน้าแรก = string | null; หน้าสุ่มกรอง null ออกจากชุดรูปหมุน และไม่ preload "null".
- [tests/e2e/ui_menu_cdn_image.py (ใหม่), stub_images.fake_cdn_banner, ui_random, ui_spin2, README, run_suites.sh]
  ui_menu_cdn_image 13/13 (1440 + 390: รูปหลัก Cloudinary w_1200 โหลดได้, เครดิตรูป/สูตรถูกและอยู่ถูกที่, ไม่มีรูป → ภาพสำรอง + ไม่มีเครดิตรูป,
  ค้นหา = w_600, ไม่มีคำขอไป aroifin.com). ui_random/ui_spin2: แบนเนอร์หน้าสุ่มยังไม่มีรูปของเรา (null ทั้งหมด → ไม่มีสไลด์) → fake_cdn_banner
  เติม URL Cloudinary ปลอมในคำตอบแบนเนอร์ + ตอบรูปทดสอบ (ไม่แก้ DB); ui_spin2 ข้อหน้ารายละเอียดไม่มีรูป: ซ่อนรูป → ภาพสำรอง.
  ผ่าน: ui_menu_image 15, ui_menu_shop 113, ui_random 47, ui_spin2 42, ui_guest429, ui_ai_chat 60, ui_analysis 68, ui_review_edit 36,
  ui_history 52, ui_dashboard_data 31, ui_trends 24, ui_navbar_mobile 48 · ng build ผ่าน

## 2026-10-11 (รูปเมนูของเรา — G: ทดลองจริงครบขั้น + เอกสาร)
- ทดลองจริงครั้งเดียวกับรูปทดสอบที่สร้างเอง 3 รูป (jpg 1600×1200, png 900×1400, webp 1000×1000) ของเมนู 3 อันดับแรกใน checklist
  (กรอกเครดิตทดสอบ Pexels/Unsplash/Pixabay): ตรวจ → พร้อม 3 · dry-run → แผน 3 รูป (1200²/900²/1000² WebP 41–104KB) ไม่แตะ DB/manifest ·
  --commit → usage 0.7% ของแพ็กเกจ Free → pg_dump database/backup/mealrec_before_recipe_images_upload_2026-10-11_172745.dump →
  อัปโหลด 3 (public_id kinrai/recipes/recipe_{id}) → DB แถวที่เปลี่ยน 3 → manifest · --commit ซ้ำ → ข้าม 3 ไม่อัปโหลด ·
  ui_menu_cdn_image --real 25/25 (รูปจริงจาก Cloudinary w_1200 โหลดได้, เครดิตสองแบบ, ไม่มีคำขอ aroifin) ·
  ลบ: --remove --commit (pg_dump ..._remove_2026-10-11_172835.dump) → Cloudinary destroy ok, Admin API 404 ทั้ง 3, kinrai/recipes ว่าง,
  kinrai/avatars ไม่ถูกแตะ (2 รูปเท่าเดิม), DB แถว cdn_image_url/image_credit = 0; คืน checklist.xlsx เดิม ลบรูปทดสอบ + manifest.csv
- [docs/AGENTS.md] โครงสร้าง (recipe_images/, processing/images/, load/recipe_images.py, V18), กติกาข้อ 5 เพิ่ม recipe_images.py /
  demo_analyses.py ในรายการที่เขียน DB ได้ + รูปเมนู = cdn_image_url เท่านั้น (image_url ห้ามทับ ใช้คัดเมนู) + psycopg2 ถูกบล็อก → psql ผ่าน docker,
  คำสั่งที่ใช้บ่อย · scraper unittest ทั้งหมด 43 ผ่าน

## 2026-10-11 (ต่อ DB ของสคริปต์ Python ผ่านโมดูลกลาง scraper/db.py แทน psycopg2)
- [scraper/db.py (ใหม่), scraper/tests/test_db.py (ใหม่), processing/load/{db_loader, recipe_refresh, demo_analyses}.py,
  processing/profiling/{recipe_consistency, food_group_preview}.py, processing/images/common.py, scraper/requirements.txt (− psycopg2-binary),
  tests/e2e/{e2e_config.py (− dsn()), test_demo_script.py, README.md}, .gitignore (recipe_images/~$* = ไฟล์ล็อกตอนเปิดใน Excel), docs/AGENTS.md]
  psycopg2 โหลดไม่ได้บนเครื่องนี้ (Windows Application Control บล็อก DLL ของ libpq) → scraper/db.py ให้ API แบบที่สคริปต์เดิมใช้
  (connect, cursor, execute %s/%(name)s, executemany, fetchone/fetchall/fetchmany, rowcount, commit/rollback, with-block,
  execute_values, execute_batch) บน `docker exec -i mealrec-postgres psql` 1 session ต่อ connection (AUTOCOMMIT off = transaction
  แบบ psycopg2; error อ่านจาก LAST_ERROR_MESSAGE ทีละคำสั่ง → DatabaseError; ROW_COUNT ทีละคำสั่ง). ผลลัพธ์อ่านผ่าน row_to_json
  (int/Decimal/bool/list/dict ตามชนิด, date/timestamp → date/datetime, คอลัมน์ชื่อซ้ำไม่หาย). ชื่อ DB/ผู้ใช้จาก backend/.env
  ($MEALREC_DSN เลิกใช้). สคริปต์เดิมเปลี่ยนแค่ import + connect; images/common ใช้ backend_env/psql/query/lit จาก db.py (ไม่มีโค้ดซ้ำ)
- ทดสอบ: unittest scraper 47 ผ่าน (+ test_db 4: ค่าคงที่ SQL, %s/%(name)s/%%, ห่อคำสั่งที่มีผล, ชนิดข้อมูลของแถว) ·
  ลองกับ DB จริง: transaction/rollback, execute_values (+ RETURNING), execute_batch rowcount, error ข้อความถูก ·
  tests/e2e/test_demo_script 13/13 (บัญชีทดสอบ DemoT/DemoO: dry-run ROLLBACK ไม่บันทึก, --commit 28 วัน, กันรันซ้ำ, --delete, ผลจริงไม่ถูกแตะ;
  ลบบัญชีแล้ว) · db_loader dry-run ต่อ DB ได้ (หยุดที่ "target tables not empty" ตามออกแบบ) · recipe_consistency / food_group_preview
  อ่าน DB ได้ (ไฟล์ audit ที่เปลี่ยนจากข้อมูลล่าสุดคืนค่าเดิม ไม่ commit) · recipe_refresh: compile ผ่าน (ต้องมีไฟล์ rescrape จาก aroifin จึงไม่ได้รันจริง)

## 2026-10-11 (รูปเมนูสร้างด้วย AI)
- [scraper/processing/images/{common, build_checklist}.py, scraper/tests/test_recipe_images_{check,upload}.py, recipe_images/README.md,
  RecipeDetail.ImageCredit (+ ai), RecipeQueryService, RecipeCdnImageTest, recipe.service.ts, menu-detail.component.{ts,html},
  tests/e2e/ui_menu_cdn_image.py] ช่อง "เว็บ / เครื่องมือ AI" ใน checklist: Pexels/Unsplash/Pixabay = รูปจากเว็บ (ต้องมีลิงก์หน้ารูป + ช่างภาพ
  เหมือนเดิม); ค่าอื่น = ชื่อเครื่องมือ AI (Microsoft Designer, Canva, Gemini, …) ไม่บังคับลิงก์/ช่างภาพ → เครดิต {site: เครื่องมือ, ai: true}.
  dropdown มีเว็บรูปฟรี + เครื่องมือ AI ที่ใช้บ่อย และพิมพ์ชื่ออื่นเองได้ (ไม่ขึ้น error). หัวตารางใหม่ "แหล่งที่มา (ลิงก์หน้ารูป — เฉพาะรูปจากเว็บ)",
  "เว็บ / เครื่องมือ AI", "ชื่อช่างภาพ (เฉพาะรูปจากเว็บ)" — read_checklist อ่านหัวตารางเดิมได้ (OLD_HEADERS) ค่าที่กรอกไว้ไม่หาย.
  API: imageCredit.ai (true = photographer/url null); หน้ารายละเอียดเมนูแสดง "ภาพสร้างด้วย AI ({เครื่องมือ})" ไม่มีลิงก์.
- เทสต์: scraper unittest 50 ผ่าน (+ รูป AI ใช้ชื่อเครื่องมืออย่างเดียว, อ่าน checklist หัวตารางเดิม, อัปโหลดเก็บเครดิต AI) · RecipeCdnImageTest 4
  (+ เครดิต AI) · ui_menu_cdn_image 15/15 (+ 1440/390 "ภาพสร้างด้วย AI (Canva)" ไม่มีลิงก์) · ng build ผ่าน
- container mealrec-postgres หายไประหว่างงาน (docker ps -a ว่างทั้งเครื่อง) → `docker compose up -d postgres` จาก D:\Special_Problem;
  volume special_problem_mealrec_pgdata อยู่ครบ (recipe 711, users 4, V18)

## 2026-10-11 (สร้าง checklist ใหม่ — หัวตารางรองรับรูป AI)
- [recipe_images/checklist.xlsx] สร้างใหม่จากไฟล์ที่เจ้าของบันทึก (สำรองเดิมที่ recipe_images/backup/checklist_20261011_210829.xlsx):
  710 แถว, ค่าที่กรอกไว้ 8 แถว (แหล่งที่มา/เว็บ/ช่างภาพ) คงอยู่ครบ — เทียบทีละช่องแล้วไม่ต่าง; หัวตารางใหม่ + dropdown เว็บ/เครื่องมือ AI พิมพ์เองได้
- check_images: ทำแล้ว 8/710 พร้อมอัปโหลด 8 (ผัด 2, ทอด 2, ก๋วยเตี๋ยว/เส้น 2, ยำ/ตำ 1, ของหวาน 1) ไม่พบปัญหา (ขนาด 1280–1920px ด้านยาว, 177KB–1.2MB)

## 2026-10-11 (เครื่องมือเลือกรูปเมนูจาก Unsplash + Pixabay)
- [scraper/processing/images/picker.{py,html} (ใหม่), scraper/tests/test_recipe_images_picker.py (ใหม่), backend/.env.example
  (UNSPLASH_ACCESS_KEY, PIXABAY_API_KEY ค่าว่าง), recipe_images/README.md, docs/AGENTS.md (พอร์ต 8770), .gitignore (recipe_images/.cache/)]
  `python -m scraper.processing.images.picker` → http://127.0.0.1:8770 (stdlib http.server, ไม่เพิ่ม dependency): ทีละเมนูตามลำดับ checklist
  ข้ามที่มีรูปใน incoming / หมายเหตุมี "ข้าม"; แสดงชื่อสั้น ประเภท วัตถุดิบหลัก (มีหมู่อาหารก่อน 3–5 อย่าง จาก DB) + 9 รูป (Unsplash 5 +
  Pixabay 4 ขาดเติมจากอีกฝั่ง) พร้อมเว็บ + ช่างภาพใต้รูป; คลิก/1–9 เลือก, S ข้าม (ต่อท้ายหมายเหตุ ไม่ลบข้อความเดิม), แก้คำค้น + Enter,
  ← ย้อน (เลือกใหม่ได้เฉพาะที่เครื่องมือเลือกเองในรอบนี้; S ที่เมนูนั้น = เอารูป + เครดิตที่ใส่ออก); ความคืบหน้าบนหัวหน้า.
  เลือก = ดาวน์โหลด (Unsplash raw + fm=jpg&fit=max&w=h=1920, เรียก download_location ก่อน; Pixabay largeImageURL 1280) → JPEG
  incoming/{id}.jpg (ไม่ใช่ JPEG/ใหญ่เกิน → แปลง/ย่อ, ด้านสั้น < 400 → ปฏิเสธ) → checklist: แหล่งที่มา = ลิงก์หน้ารูป, เว็บ = Unsplash/
  Pixabay, ช่างภาพ. กติกา API: Unsplash hotlink รูปตัวอย่างจาก images.unsplash.com, ตัด premium/plus/sponsorship/plus.unsplash.com,
  เครดิต "Photo by … on Unsplash" + utm; Pixabay ติดป้ายทุกผล, cache 24 ชม., ดาวน์โหลดมาเก็บเอง; cache ผลค้นต่อคำ (.cache/, Unsplash 7 วัน);
  rate limit จาก X-Ratelimit-Remaining (Unsplash เหลือ ≤ 5 → พัก 1 ชม. แจ้งบนหน้า แสดง Pixabay อย่างเดียว; Pixabay ≤ 3 → พัก 60 วิ);
  ดาวน์โหลดได้เฉพาะ URL ของเว็บนั้นจากผลค้นล่าสุด (ไม่รับ URL จากหน้าเว็บ). checklist: เขียนเฉพาะช่องว่าง/ช่องที่เครื่องมือเขียนเองในรอบนี้,
  สำรอง backup/checklist_*_picker.xlsx ก่อนเขียนครั้งแรก, เปิดใน Excel (~$ ไฟล์ล็อก / PermissionError) → 409 + ข้อความบนหน้า ไม่บันทึกอะไร
  (ลบรูปที่เพิ่งโหลดคืน); เขียนผ่านไฟล์ชั่วคราวแล้ว replace
- เทสต์: unittest 12 (HTTP ปลอมทั้งหมด): ลำดับ/ข้ามเมนูที่ทำแล้ว, 9 รูปไม่มีรูปเสียเงิน + cache, ไม่มี key → ข้ามเว็บ, ใกล้เพดาน Unsplash →
  Pixabay อย่างเดียว, เลือก Unsplash เรียก download endpoint ก่อน + ไฟล์ {id}.jpg + checklist, Pixabay PNG → JPEG ≤ 1920, ข้ามต่อท้ายหมายเหตุ,
  ย้อนแล้วเลือกใหม่/ข้าม, ไม่ทับค่า/รูปของเจ้าของ, Excel เปิดค้าง → แจ้ง + ไม่เขียน, รูปเล็กเกิน, endpoint HTTP + 409 · scraper unittest ทั้งหมด 62 ผ่าน
- ทดลอง API จริง 3 เมนูผ่านหน้าเว็บ (Playwright): กะเพรา ← Unsplash (1440×1920), เห็ดเข็มทองทอด ← Pixabay (1280×853), ส้มผัก ข้าม, ← กลับมาที่ส้มผัก;
  เบราว์เซอร์ขอรูปจาก images.unsplash.com / pixabay.com เท่านั้น; check_images ผ่าน. แล้วลบรูป 2 ไฟล์ + คืน checklist จากสำเนาก่อนทดลอง
  (md5 ตรงเดิม) + ลบ backup ของรอบทดลอง

## 2026-10-11 (ซ่อนสูตรที่ซ้ำ 2 สูตร)
- [backend/.../recipe-quality/suspect-recipes.txt, SuspectRecipesTest, scraper/processing/images/check_images.py,
  scraper/tests/test_recipe_images_check.py] กุ้งย่างเนย #99 (070ce2da) ซ้ำ #98 (5d97b26d) และกุ้งเต้น #104 (87d53b61) ซ้ำ #103 (5f6f40b9)
  — วัตถุดิบเหมือนกันทุกอย่าง ชื่อบทความเกือบตรงกัน; ความนิยมเท่ากัน (ถูกใจ 0 สุ่ม 0) → เหลือสูตรแรก ซ่อนสูตรหลัง (ซ่อนจากสุ่ม/แบนเนอร์/
  แชต AI/ค้นหา/เมนูแนะนำ ตามกลไกเดิม — backend ต้อง restart ถึงอ่านรายการใหม่). check_images ไม่นับเมนูในรายการซ่อน (708 เมนู) และรายงาน
  รูปของเมนูนั้นแยก "ไม่นับ/ไม่อัปโหลด" — รูป #99 ที่เจ้าของเลือกไว้ใน incoming ไม่ได้ลบ · SuspectRecipesTest 3, ReviewMeals 6, Analysis 9,
  Trends 4 ผ่าน

## 2026-10-11 (เครื่องมือเลือกรูป: ป้าย "ใช้แล้วกับ…" + ใช้รูปกับเมนูชื่อเดียวกัน)
- [scraper/processing/images/picker.{py,html}, scraper/tests/test_recipe_images_picker.py, recipe_images/README.md]
  ผลค้นที่ลิงก์หน้ารูปตรงกับแหล่งที่มาของเมนูอื่นใน checklist (เทียบแบบตัด query/www/ / ท้าย) → ป้าย "ใช้แล้วกับ {ชื่อสั้น}" + จางลง ยังเลือกได้.
  เมนูที่ชื่อสั้นซ้ำ (ยกเว้น SEPARATE_SHORT_NAMES: ขนมปังไส้ทะลัก, น้ำผักผลไม้, เมอแรงค์, น้ำเต้าหู้) มีปุ่มสลับ "ใช้รูปนี้กับเมนูชื่อเดียวกันด้วย"
  (เปิดเป็นค่าเริ่มต้น จำค่าใน localStorage) + รายชื่อสูตรในกลุ่ม; เลือกแล้วคัดลอก {id}.jpg + เครดิตเดียวกันให้เมนูในกลุ่มที่ยังว่างในการเขียน
  checklist ครั้งเดียว (Checklist.update_rows) — เมนูที่มีรูป/เครดิตของเจ้าของแล้วข้ามและแจ้งบนหน้า; เขียนล้ม → คืนไฟล์รูปทั้งหมด.
  ไม่แสดงเมนูในรายการซ่อนของ backend. แก้ CSS: [hidden] ไม่ถูก display:flex ทับ (กล่องปุ่มว่างโผล่ในเมนูที่ไม่มีกลุ่ม)
- เทสต์: scraper unittest 68 ผ่าน (+ ซ่อนเมนู, ป้ายใช้แล้ว, ใช้กับเมนูชื่อเดียวกัน/ไม่ทับของเจ้าของ, ปิดปุ่ม = เฉพาะเมนูนี้, กลุ่มที่แยกไม่มีปุ่ม,
  check_images ไม่นับรายการซ่อน) · ตรวจหน้าเว็บกับ checklist จริงแบบอ่านอย่างเดียว: กะเพรา #15 เห็น "ใช้แล้วกับ กะเพราหมูกรอบ/หมูสับ/ไก่",
  ก๋วยเตี๋ยวคั่วไก่ #50 มีปุ่ม + สูตร #110–112; checklist ไม่ถูกแก้ (md5 เดิม)

## 2026-10-17 (รูปเมนูจากเว็บอื่น + ใบอนุญาต)
- [scraper/processing/images/{common,check_images,build_checklist}.py, recipe_images/{README.md, checklist.xlsx}]
  รองรับรูปจากเว็บที่ไม่ใช่ Pexels/Unsplash/Pixabay และไม่ใช่ AI (PxHere, Flickr, Wikimedia Commons หรือพิมพ์ชื่อเว็บเอง):
  คอลัมน์ใหม่ "ใบอนุญาต" (dropdown CC0 / CC BY / CC BY-SA / Public Domain, พิมพ์เวอร์ชันเองได้). แยกชนิดด้วย site_kind:
  stock (3 เว็บเดิม — ใบอนุญาตโดยนัย ต้องมีลิงก์ + ช่างภาพ), ai (ชื่อขึ้นต้นด้วยรายชื่อ AI_TOOLS — กรอกแค่ชื่อเครื่องมือ),
  web (ชื่ออื่นทั้งหมด — ต้องมีลิงก์ + ใบอนุญาต; ช่างภาพบังคับเฉพาะใบอนุญาตที่มี BY). check_images เตือนรูปจากเว็บอื่นที่ไม่ได้กรอกใบอนุญาต
  (ยังไม่อัปโหลด) หรือมี NC/ND (อัปโหลดได้แต่ควรเปลี่ยน). recipe.image_credit ของเว็บอื่น = {site, url, license[, photographer]}
- [backend RecipeDetail.ImageCredit + RecipeQueryService, frontend menu-detail + recipe.service] ImageCredit เพิ่ม license, ช่างภาพไม่บังคับ;
  เครดิต "ภาพโดย {ชื่อ} จาก {เว็บ} ({ใบอนุญาต})" หรือ "ภาพจาก {เว็บ} ({ใบอนุญาต})" ถ้าไม่มีชื่อ (Pexels/Unsplash/Pixabay แสดงแบบเดิม)
- สร้าง checklist ใหม่ (สำรองที่ recipe_images/backup/ ก่อน): 708 แถว ค่าที่กรอกไว้ตรงกับเดิมทุกแถว ยกเว้น 2 แถวของเมนูซ่อน #99/#104 ที่หลุดตามกติกาเดิม
  (ค่ายังอยู่ในไฟล์สำรอง). check_images: พร้อมอัปโหลด 309/708 รูป; แถว magnific (#19 ตำข้าวโพด) ยังไม่มีใบอนุญาต แต่ยังไม่มีรูปจึงยังไม่เตือน
- เทสต์: scraper unittest 71 ผ่าน · RecipeCdnImageTest 5/5 · e2e ui_menu_cdn_image 19/19 (frontend เทสต์ใช้พอร์ต 4310 เพราะ 4300 มี ng serve ของ IT Project) · ng build ผ่าน

## 2026-10-17 (เครดิตรูปจาก Magnific / Freepik)
- [scraper/processing/images/{common,build_checklist}.py, backend RecipeDetail.ImageCredit + RecipeQueryService, frontend menu-detail + recipe.service]
  ใบอนุญาตฟรีของ Magnific/Freepik ("Free for commercial use WITH ATTRIBUTION") กำหนดข้อความเครดิตเอง → ชนิดเว็บใหม่ designed-by:
  checklist ต้องมีลิงก์หน้ารูป + ชื่อช่างภาพ ไม่ต้องกรอกใบอนุญาต; image_credit = {site: Magnific.com|Freepik.com, photographer,
  url: หน้าแรกของเว็บ, page: ลิงก์หน้ารูป, style: designed-by}; หน้ารายละเอียดเมนูแสดง "designed by {ชื่อ} - Magnific.com" ลิงก์ไป
  https://www.magnific.com (Freepik → https://www.freepik.com); backend ไม่แสดงเครดิต designed-by ที่ไม่มีชื่อ. ImageCredit เพิ่ม style.
  dropdown ช่องเว็บเพิ่ม Magnific, Freepik; หัวคอลัมน์ใบอนุญาตเปลี่ยนเป็น "ใบอนุญาต (เฉพาะเว็บอื่น เช่น PxHere, Flickr)" (หัวเดิมยังอ่านได้)
- [recipe_images/licenses/, README.md] เก็บ PDF ใบอนุญาตของรูปตำข้าวโพด (#19, jcomp, Magnific 10401102 — 102KB เข้า git)
  สร้าง checklist ใหม่: ค่าที่กรอกไว้ตรงกับเดิมทุกแถว; แถว #19 ตอนนี้เครดิตครบ (เดิมขาดใบอนุญาต)
- เทสต์: scraper unittest 73 ผ่าน · RecipeCdnImageTest 6/6 · e2e ui_menu_cdn_image 21/21 (frontend 4310) · ng build ผ่าน

## 2026-10-17 (เครดิตรูป CC BY / CC BY-SA ครบตามเงื่อนไขใบอนุญาต)
- [backend RecipeQueryService.licenseUrl + RecipeDetail.ImageCredit.licenseUrl, frontend menu-detail + recipe.service]
  ใบอนุญาต CC BY / CC BY-SA (ทุกเวอร์ชัน 1.0/2.0/2.5/3.0/4.0, รุ่นพอร์ตใส่รหัสประเทศได้, "Unported" = ไม่มีประเทศ) → backend คำนวณ
  licenseUrl เป็นหน้าใบอนุญาตบน creativecommons.org ตามเวอร์ชันที่กรอก. หน้ารายละเอียดเมนูแสดง
  "ภาพโดย {ชื่อ} จาก {เว็บ} ใบอนุญาต {ใบอนุญาต} (ครอปและย่อขนาด)" — ชื่อเว็บลิงก์ไปหน้ารูป, ชื่อใบอนุญาตลิงก์ไปหน้าใบอนุญาต
  (rel license), บอกการดัดแปลงเพราะระบบครอปจัตุรัส + ย่อรูป; CC0 / Public Domain แสดงแบบเดิมไม่มีลิงก์ใบอนุญาต
- [scraper/processing/images/common.py] check_images เตือนเมื่อ CC BY / CC BY-SA ไม่ได้ระบุเวอร์ชัน (ลิงก์ใบอนุญาตไม่ได้) — regex ตรงกับ backend
- เทสต์: scraper unittest 74 ผ่าน · backend RecipeCdnImageTest 7/7 + LicenseUrlTest 2/2 · e2e ui_menu_cdn_image 23/23
  (+ Wikimedia Commons CC BY-SA 4.0, Flickr CC BY 2.0: 2 ลิงก์ เปิดแท็บใหม่) · ng build ผ่าน · ตรวจภาพจอมือถือ 390px ตัดบรรทัดเรียบร้อย

## 2026-10-20
- [recipe_images/checklist.xlsx] commit ค่าที่เจ้าของกรอก — กรอกแหล่งรูปแล้ว 673/708 เมนู (Pixabay 222, Gemini 140, Pexels 133,
  Unsplash 129, ChatGPT 34, Wikimedia Commons 14, magnific 1). ตรวจข้อมูลส่วนตัวก่อน push: ในเซลล์ไม่มีอีเมล/เบอร์โทร/path/key
  (ชื่อช่างภาพเป็นเครดิตที่ต้องแสดงอยู่แล้ว) แต่ Excel ใส่ชื่อผู้แก้ไข (cp:lastModifiedBy) ใน docProps/core.xml → ลบออก
  (แก้ zip ตรง ไม่ resave ด้วย openpyxl — เซลล์ 709 แถวเหมือนเดิมทุกค่า)

## 2026-10-20 (ซ่อนของหวาน เครื่องดื่ม ค็อกเทล ขนมขบเคี้ยว จากการแนะนำทั้งระบบ — ไม่ลบข้อมูลใน DB)
- เหตุผล: ระบบช่วยตัดสินใจว่ามื้อนี้กินอาหารอะไร — แนะนำเครื่องดื่ม/ขนมไม่ช่วยลดตัวเลือก (เจ้าของยืนยันกฎ + ข้อยกเว้น 2026-10-20)
- [scraper/processing/profiling/non_meal_recipes.py → backend recipe-quality/non-meal-recipes.txt] รายการ 168 เมนู:
  ของหวาน 120 (tag เมนูของหวาน ขนมไทย เมนูเบเกอรี่ ของหวานไทยโบราณ เมนูเค้ก เมนูคุกกี้ ขนมมงคล ขนมแป้งข้าวเจ้า ขนมนึ่ง
  ขนมปังญี่ปุ่น ขนมฝั่งไทย), เครื่องดื่ม 26 (tag + ชื่อ น้ำเต้าหู้ 2 สูตรที่ไม่มี tag), ค็อกเทล 14, ขนมขบเคี้ยว 8 (ฉาบ ข้าวเกรียบ
  ข้าวตัง ถั่ว…ทอด ทองม้วน กล้วยอบธัญพืช อบแห้ง/ตากแห้ง มะม่วงแช่อิ่ม). ยกเว้นของคาวที่ติด tag ขนม 18 เมนู (KEEP ในสคริปต์);
  แคบหมู/แคปหมูไม่มี tag ขนมจึงยังแนะนำ. ยังแนะนำ (ไม่มี tag ของหวาน): โฮต๊อก ขนมโตเกียว. เหลือเมนูให้แนะนำ 540 (มีรูป aroifin)
- [backend app.non-meal.* + RecommendableRecipes] สวิตช์เดียว `exclude` — ตัวกรองชุดเดียว (suspect + non-meal) แทน SuspectRecipes ใน
  RandomSpinService, RandomBannerService, MenuIndex (แชต AI + แนวโน้ม Dashboard), RecommendationService (ผลวิเคราะห์),
  RecipeQueryService.browse (การ์ดหน้าแรก — ตัด suspect ด้วย). ค้นหาเพิ่มมื้อ (RecipeSearchService) ยังใช้ suspect อย่างเดียว,
  หน้า /menu/:id ถูกใจ/ประวัติ และคะแนนหวาน มัน เค็ม ไม่เปลี่ยน. RecipeIdList = ตัวอ่านไฟล์ id ร่วมกับ SuspectRecipes
- [AiChatService, ai-recommend-rules.yml non-meal-request, ConditionParser] ขอเครื่องดื่ม/ค็อกเทล/ขนมขบเคี้ยว/ผลไม้อบแห้ง (words)
  หรือของหวาน (allow-words ของ drink_dessert — เพิ่ม ขนมไทย เค้ก เบเกอรี่ ไอศกรีม ไอติม บิงซู พุดดิ้ง) หรือขอแค่ "หวานๆ"
  → ตอบ "ระบบแนะนำเฉพาะเมนูอาหาร ลองบอกว่าอยากกินอาหารแบบไหนดูนะ" ไม่แสดงเมนู ไม่นับโควตา; "ผัดหวานๆ" = ผัด (ตัดรสหวาน);
  "ของว่าง" / "ไม่เอาของหวาน" ไม่ปฏิเสธ. คำปฏิเสธ + allow-words ("ไม่เอาไอติม") ไม่ปลดล็อกแล้ว
- [hidden-preferences: sweet] GET /api/food-preferences/options (public) → pop-up ไม่แสดง "รสหวาน" (เหลือ 8 การ์ด 2 แถว);
  PUT ความชอบเก็บ sweet ที่บันทึกไว้ต่อ (pop-up ส่งมาไม่ได้); PreferenceProfileService ไม่นับ sweet
- [scraper/processing/images] common.non_meal_ids()/hidden_ids() อ่านไฟล์เดียวกัน + สวิตช์จาก application.yml; picker / check_images
  (แยกหัวข้อ "รูปของเมนูที่ไม่ใช่มื้ออาหาร — เก็บไว้ ไม่นับ/ไม่อัปโหลด") / สคริปต์อัปโหลด (ผ่าน check_images) ไม่นับ;
  build_checklist เขียนชีต "เมนูที่ไม่แนะนำ" (read_checklist อ่านทุกชีต). สร้าง checklist ใหม่แล้ว: สำรอง
  recipe_images/backup/checklist_20261020_203417.xlsx, ค่าที่กรอกไว้ 708 แถวไม่เปลี่ยนสักค่า; ชีตหลัก 540 แถว (ทำรูปแล้ว 535 →
  ยังต้องหา 5 รูป), ชีตที่ซ่อน 168 แถว (กรอกไว้ 137)
- เทสต์: backend 342/342 (+ RecommendableRecipesTest 3, NonMealRequestTest 19, NonMealRecommendationTest 7 — สุ่ม 50 ครั้ง,
  แบนเนอร์, หน้าแรก, แชต, เมนูแนะนำผลวิเคราะห์, ค้นหา ชาไทย, หน้ารายละเอียด, ความชอบ); AiRecommendControllerTest ปิดสวิตช์
  (ตรวจประเภทเมนูของแชตแบบเดิม) · scraper unittest 81/81 · ng build ผ่าน · e2e ui_non_meal 17/17 (ใหม่), ui_random 47/47
  (แก้ให้นับการ์ดตาม options), ui_pref_allergy 35, ui_ai_chat 60, ui_analysis 68, ui_review_edit 36, ui_trends 24, ui_menu_image 15.
  api_spin2 26/27 / api_random 46/47 ล้มข้อ imageUrl เดิม (DB ยังไม่มี cdn_image_url สักเมนู — ไม่เกี่ยวกับงานนี้);
  api_random เดิมรันไม่ได้ (ลืม import os) — แก้แล้ว

## 2026-10-20 (ซ่อนโฮต๊อก + ขนมโตเกียว เพิ่ม)
- [scraper/processing/profiling/non_meal_recipes.py → non-meal-recipes.txt] DESSERT_NAME (โฮต๊อก, ขนมโตเกียว — ไม่มี tag ของหวาน,
  เจ้าของสั่ง) → ซ่อน 170: ของหวาน 122, เครื่องดื่ม 26, ค็อกเทล 14, ขนมขบเคี้ยว 8; เหลือแนะนำ 538
- [recipe_images/checklist.xlsx] สร้างใหม่ (สำรอง backup/checklist_20261020_204505.xlsx): ค่าที่กรอกไว้ 708 แถวไม่เปลี่ยน;
  ชีตหลัก 538 แถว ทำรูปแล้ว 533 → ยังต้องหา 5 รูป; ชีตที่ซ่อน 170 แถว
- เทสต์: scraper 81/81 · backend NonMealRecommendationTest + RecommendableRecipesTest + NonMealRequestTest 29/29

## 2026-10-21 (แก้ issue จาก SonarQube — สแกนด้วย SonarQube Community 26.10 ตามคู่มือวิชา, ค่าตั้งอยู่นอก repo)
- สแกนครั้งแรก 64 issue (Bugs 44, Vulnerabilities 7, Code Smells 13; 30,312 บรรทัด) → ตรวจโค้ดจริงทุกข้อ: false positive 17 ข้อ
  (เจ้าของกด Mark as False Positive แล้ว — เช่น SHA-1 ลายเซ็น Cloudinary, MD5 ทำ id, "hard-coded password" ที่เป็นข้อความแจ้ง,
  NPE ใน AllergenMatcher ที่เกิดไม่ได้), regex ที่อาจช้า 12 ข้อ (ข้อความสั้นที่ไม่ได้มาจากผู้ใช้ — ไม่แก้)
- [frontend 17 ไฟล์] ใส่ `void` หน้า router.navigate / navigateByUrl / logout.request() / askDiscard() 31 จุด (typescript:S9383) — พฤติกรรมไม่เปลี่ยน
- [AllergyService] compare ใช้ Integer.compare แทนการลบ · [account.component] Number.isNaN · [picker.html] aria-label ช่องค้นหา
- [เทสต์] RecipeCdnImageTest ไม่ขึ้นกับว่าเมนูไหนมีรูป Cloudinary แล้ว (เจ้าของอัปโหลดแล้ว 533 เมนู — เดิมหาเมนูต้มยำที่ไม่มีรูป
  ไม่เจอ) — ตั้งค่า/คืนค่าทั้ง 2 เมนูเอง; PreferenceNameMatchDataTest: ขนมโตเกียวถูกซ่อน (app.non-meal) → ตรวจเฉพาะเมื่ออยู่ในชุดเมนู
- เทสต์: backend 342/342 · ng build ผ่าน · scraper 81/81 · e2e ui_random 47, ui_ai_chat 60 (ข้อ scroll หลังย้อนกลับล้ม 1 ครั้ง
  แล้วผ่าน 2 รอบติด — ไม่เสถียร), ui_analysis 68, ui_review_edit 36, ui_dashboard 13, ui_trends 24, ui_history 52,
  ui_navbar_mobile 48, ui_usermenu 27, ui_close 20, ui_non_meal 17

## 2026-10-21 (SonarQube รอบ 3 — coverage backend ด้วย JaCoCo, รายงานเก็บใน docs/sonarqube/)
- [backend/pom.xml] jacoco-maven-plugin 0.8.13 (prepare-agent + report ตอน test) → target/site/jacoco/jacoco.xml; line coverage 90% (JaCoCo) / 85.9% (Sonar)
- [docs/sonarqube/] ย้ายค่าตั้งสแกนเข้ามาใน repo (เดิมอยู่ใน scratchpad): sonar-project.properties + sonar.coverage.jacoco.xmlReportPaths,
  sonar.coverage.exclusions=frontend/**,scraper/** (เจ้าของเลือก — frontend ทดสอบด้วย e2e Playwright, scraper ด้วย unittest แยก);
  accepted-issues.csv = เหตุผลที่ไม่แก้ issue regex 12 ข้อ (ข้อความสั้นที่ไม่ได้มาจากผู้ใช้ / สคริปต์ offline / ไฟล์เทสต์);
  sonar_report.py ทำตารางเทียบรอบจาก rounds.json (token analysis อ่าน search_history ไม่ได้ — 403), หัวข้อ "ขอบเขตการวัด coverage",
  ตาราง issue ที่ยอมรับพร้อมสถานะ; README.md วิธีรัน
- ผลรอบ 3 (commit 5d39b77): Quality Gate ผ่าน — new_coverage 100% (บรรทัด Java ใหม่ 1 บรรทัด AllergyService:101 มีเทสต์แล้ว —
  ไม่ต้องเขียนเทสต์เพิ่ม), new issues 0, duplicated 0%; Bugs 1, Vulnerabilities 0, Code Smells 11, Reliability C, Security A.
  12 issue regex ยัง OPEN — รอเจ้าของกด Accept บน SonarQube (ใส่เหตุผลจาก accepted-issues.csv)
- รายงาน: docs/sonarqube/report-round1-2026-10-20.pdf, report-round2-2026-10-21.pdf, report-round3-2026-10-21.pdf

## 2026-10-21 (accepted-issues.csv เปิดใน Excel แล้วภาษาไทยเพี้ยน)
- [docs/sonarqube/accepted-issues.csv] บันทึกเป็น UTF-8 with BOM (ไฟล์นี้เขียนมือ ไม่มีสคริปต์สร้าง) · [sonar_report.py] อ่านด้วย utf-8-sig
  (มี/ไม่มี BOM ก็อ่านได้ — ตรวจแล้ว 12 แถว คอลัมน์ rule ถูก, ทำรายงานผ่าน) · [README.md] กำหนดให้บันทึกเป็น "CSV UTF-8" ทุกครั้ง

## 2026-10-21 (SonarQube รอบ 3 — หลังเจ้าของกด Accept 12 ข้อ)
- [docs/sonarqube/report-round3-2026-10-21.pdf, rounds.json, README.md] ทำรายงานรอบ 3 ใหม่: ทุก issue regex สถานะ ACCEPTED (12/12),
  issue ที่เปิดอยู่ 0, Bugs 0, Code Smells 0, Technical Debt 0, ทุก rating A, Quality Gate ผ่าน (new_coverage 100%), coverage backend 85.9%

## 2026-10-21 (commit manifest.csv ของการอัปโหลดรูปเมนู)
- [recipe_images/manifest.csv] ผลอัปโหลดรูปเมนูของเจ้าของ (2026-10-20, recipe_images upload) 533 เมนู — ตรวจก่อน commit: ไม่มีค่า
  secret จาก backend/.env (CLOUDINARY_URL key/secret, JWT, DB ฯลฯ) และไม่มี api_key/signature/token; มีแค่ id, ไฟล์, public_id,
  secure_url (res.cloudinary.com — URL สาธารณะเดียวกับที่หน้าเว็บแสดง), sha256, เวลา. checklist.xlsx ไม่เปลี่ยนหลัง 7967bd3

## 2026-10-21 (mealrec-postgres "หาย" จาก docker ps -a บ่อย — หาสาเหตุ + กันซ้ำ)
- สาเหตุ (log ของ Docker Desktop: %LOCALAPPDATA%\Docker\log\host\com.docker.backend.exe.log*): container ถูก **ลบด้วย Docker Compose**
  (`ContainerStopComposeLinux` + `ContainerDeleteComposeLinux` เป็นคู่ = `docker compose down`) เช่น 2026-10-20 21:17 (down แล้ว up ใหม่ —
  พอร์ต 5434 → รันจาก D:\Special_Problem) และ 21:39 (down → postgres + pgadmin ถูกลบ) แล้วสร้างใหม่ 2026-10-21 00:37;
  2026-10-19 15:01–20:55 มีวงสร้าง→หยุด→ลบด้วย compose ~12 รอบ (log ไม่บอกชื่อ project). ไม่ใช่ restart policy (มี unless-stopped อยู่แล้ว
  ทั้ง 2 service), ไม่พบ Docker Desktop reset / WSL crash / OOM. log ฝั่ง engine (vm/init.log) หมุนทับทุก ~20 นาที — ย้อนดูชื่อคำสั่งไม่ได้
- ปัจจัยร่วม: Docker Desktop `AutoStart = False` (ไม่เปิดเองหลัง login Windows → DB ไม่ขึ้นจนกว่าจะเปิด Docker); สำเนาเก่า 2 ที่
  (D:\OOAD\Special_Problem-Tatphong-Update, D:\SpecialProblem\Food Project) ใช้ container_name mealrec-postgres + พอร์ต 5432 เหมือนกัน
  และ volume foodproject_mealrec_pgdata (ข้อมูลเก่า 2026-08-26) — ถ้ารัน compose ที่นั่นจะชนชื่อ/ได้ข้อมูลเก่า
- [docker-compose.yml] `name: special_problem` (project/volume ตายตัว ไม่ขึ้นกับชื่อโฟลเดอร์), เอา `version` (obsolete) ออก, คอมเมนต์ห้าม down;
  dry-run: container เดิม 0475fe1a ไม่ถูกสร้างใหม่, volume special_problem_mealrec_pgdata, พอร์ต 5434 (override), restart unless-stopped
- [docs/AGENTS.md §5] ใช้ docker compose stop/start แทน down, เหตุผล, AutoStart ของ Docker Desktop, ห้ามรัน compose ในสำเนาเก่า
- ไม่แตะ itproject_db / container อื่น, ไม่แก้ค่าตั้ง Docker Desktop (ให้เจ้าของเปิด AutoStart เอง)

## 2026-10-21 (ค้นหาโค้ดที่ลบ container mealrec-postgres)
- ค้นทั้งโปรเจกต์ (tests/e2e, scraper, compare, experiments, backend, frontend/package.json, .github, run_suites.sh — ไม่มีไฟล์ .ps1/.bat
  ของเราเอง): **ไม่พบ** `docker compose down`, `docker rm`, `docker stop mealrec-postgres`, prune หรือ API ที่ลบ container.
  ที่ใช้ docker มีแค่ `docker exec <mealrec-postgres> psql` (เทสต์ e2e / scraper.db / run_suites.sh นับบัญชี), `docker exec ... pg_dump`
  (สำรองก่อน recipe_images --commit) และ `docker stop kinrai-mailpit-test` (Mailpit ของเทสต์ ไม่ใช่ DB) → ไม่มีอะไรต้องแก้;
  การลบใน log Docker จึงมาจากคำสั่ง compose ที่รันด้วยมือ/เครื่องมือนอกโปรเจกต์ (ดูหัวข้อก่อนหน้า)

## 2026-10-21 (ระบบแอดมิน ขั้น 1: พื้นฐานและความปลอดภัย)
- [V19__admin_role_and_audit.sql] users.role (USER/ADMIN ค่าเริ่มต้น USER, CHECK), users.suspended_at, ตาราง admin_audit_log
  (admin_id → users ON DELETE SET NULL, action, target_type, target_id, before/after jsonb, reason, created_at). สำรองก่อน apply:
  database/backup/mealrec_before_V19_admin_20261021_035954.dump
- [security/UserAccessService + JwtAuthenticationFilter + SecurityConfig] role และการระงับอ่านจาก DB ทุกคำขอ (cache 30 วิ, evict เมื่อแอดมินแก้) —
  ไม่เชื่อค่าใน JWT: เปลี่ยน role / ระงับมีผลทันทีแม้ token ยังไม่หมดอายุ. `/api/admin/**` hasRole ADMIN → ไม่ login 401, ผู้ใช้ทั่วไป 403;
  บัญชีที่ระงับ = anonymous (token เดิมได้ 401)
- [AuthService] login บัญชีที่ระงับ → 403 ACCOUNT_SUSPENDED (เฉพาะเมื่อรหัสผ่านถูก — รหัสผิดยังเป็น INVALID_CREDENTIALS), refresh → 401;
  TokenResponse.user และ /api/users/me มี role (navbar แสดงลิงก์ "จัดการระบบ")
- [service/admin] AdminAuditService (บันทึกใน transaction เดียวกับการแก้ — MANDATORY), AdminBootstrapRunner: ตั้งแอดมินคนแรกจาก username
  ที่มีอยู่ `./mvnw -q spring-boot:run -Dspring-boot.run.arguments="--app.admin.grant=<username>"` (ไม่เปิดเว็บเซิร์ฟเวอร์, audit admin_id=null,
  exit 1 = ไม่พบ/ถูกระงับ), AdminDataStatusService (สถานะข้อมูล + กระดิ่ง: เมนูที่แนะนำแต่ไม่มีรูป, ราคาสินค้าเกิน 30 วัน —
  product.scraped_at ว่างทั้งตารางจึงใช้ created_at, วัตถุดิบที่ไม่มีหมู่อาหาร)
- [api/admin] GET /api/admin/me, /api/admin/notifications, /api/admin/data-status
- [frontend] admin.guard (ถาม /api/admin/me ไม่เชื่อ role ในเบราว์เซอร์; ไม่ login → /login?returnUrl, ไม่ใช่แอดมิน → /home),
  admin.service, AuthUser.role + syncRole() (session เก่าที่ไม่มี role), เมนูผู้ใช้ "จัดการระบบ" เฉพาะแอดมิน;
  pages/admin: layout ตาม mockup (แถบด้านข้างแดงเข้ม + โลโก้, เมนู 6 รายการ, หัวหน้า = ชื่อหน้า / ช่วงวันที่ 7·30·90·กำหนดเอง /
  กระดิ่ง / ชื่อแอดมิน; ≤1023px ลิ้นชัก ☰, จอกว้าง ☰ ย่อแถบ), route lazy /admin/** (หน้าที่ยังไม่ทำ = placeholder)
- [tests] AdminAccessTest (ทุก endpoint ใต้ /api/admin อ่านจาก RequestMappingHandlerMapping: 401/403, role จาก DB, ระงับแล้ว login/refresh/token
  เดิมไม่ได้), AdminBootstrapRunnerTest; support/AdminFixtures; TestUsers + e2e test_cleanup ลบ admin_audit_log ของบัญชีทดสอบ;
  e2e ui_admin.py (ใหม่, frontend 4310)
- เทสต์: backend 349/349 · ng build ผ่าน · check:breakpoints ผ่าน · e2e ui_admin 51/51 (ภาพ 1440/390 ทุกหน้า), ui_usermenu 27/27,
  ui_navbar_mobile 48/48

## 2026-10-21 (ระบบแอดมิน ขั้น 2: หน้าหลัก /admin ตาม mockup)
- [service/admin/AdminPrivacy] กติกาเดียวของทุกตัวเลข: กลุ่ม < 5 คน (รวม 0) → {value:null, label:"น้อยกว่า 5"}; จำนวนครั้ง/ค่าเฉลี่ย
  แสดงเมื่อมาจากผู้ใช้ ≥ 5 คน; สัดส่วนที่ถูกซ่อนช่องเดียว → ซ่อนช่องที่เล็กที่สุดเพิ่ม (กันคำนวณย้อนจากยอดรวม); maskEmail;
  realUser = ไม่นับ @example.com. AdminRange: from/to (เวลาไทย, ≤ 366 วัน, ผิด → 400) + ช่วงก่อนหน้าที่ยาวเท่ากัน
- [AdminOverviewService + GET /api/admin/overview] การ์ด 4 ใบ + % เทียบช่วงก่อน (ผู้ใช้ทั้งหมด ณ สิ้นช่วง, การวิเคราะห์ DONE,
  จำนวนครั้งที่แนะนำ = สุ่ม + แชต AI รายเมนู, Behavior Score เฉลี่ย = ผลล่าสุดของแต่ละคนต่อวัน), แนวโน้มรายวัน 3 ชุด, เพศ/ช่วงอายุ
  (+ ไม่ระบุ), อาหารยอดนิยม 5 อันดับ (ถูกใจ + สุ่มได้, รูป Cloudinary), กิจกรรมล่าสุด (เหตุการณ์รายวันไม่ระบุตัวไม่บอกเวลา +
  audit log), สถานะข้อมูล; ไม่นับ is_demo. AdminAuditService.recent + ป้ายชื่อการกระทำ
- [frontend pages/admin/overview] การ์ด/กราฟ/donut/แท่ง/กิจกรรม/ยอดนิยม/สถานะข้อมูล (แทนตารางคะแนนสูงสุด) ตามช่วงวันที่บนหัวหน้า;
  กราฟ SVG เขียนเอง (crosshair + tooltip + ตาราง), ค่าที่ซ่อน = จุดกลวง/เส้นประในแถบ "น้อยกว่า 5", แท่งลาย; ?focus=data-status
  จากกระดิ่ง. สีเส้น: ชมพู/น้ำเงิน/เหลืองอำพัน (ผ่าน validator CVD) แทนเขียวใน mockup — ชมพูกับเขียวแยกไม่ออกสำหรับตาบอดสีแดง-เขียว.
  แถบด้านข้างยืดเต็มความสูงหน้า (เนื้อหา sticky ใน .side-inner)
- เทสต์: backend admin 17/17 (+ AdminPrivacyTest 5, AdminOverviewTest 5 — ข้อมูลในช่วง 2025-01 ตรวจตัวเลขตรง, @example.com / is_demo
  ไม่นับ, 4 คน = ซ่อน, ไม่มีข้อมูลรายคน, ช่วงผิด 400) · ng build ผ่าน · e2e ui_admin 72/72 (ส่วน overview สร้าง 14 บัญชี @example.org
  ชั่วคราวให้มีตัวเลข → shots/admin/overview_seeded_1440/390.png; ลบหมดตอนจบ)

## 2026-10-21 (ระบบแอดมิน ขั้น 3: ข้อมูลอาหาร /admin/menus — ชั้นทับ recipe_override)
- [V20__recipe_override.sql] ชั้นทับของแอดมินแยกจาก recipe (menu_id PK → recipe ON DELETE CASCADE): visibility HIDDEN/SHOWN + เหตุผล,
  short_name, tags, cdn_image_url + image_credit, image_backup (สำเนารูปต้นทาง + แถว manifest เดิม), updated_by/at.
  ห้ามแก้ตาราง recipe — entity Recipe เป็น @Immutable; rescrape (recipe_refresh UPDATE คง menu_id) แล้วค่าของแอดมินยังอยู่
- [service/recipe/RecipeOverrides] ชั้นทับในหน่วยความจำ โหลดใหม่หลัง commit + event Changed (ล้างดัชนีแชต AI / ดัชนีอาหารที่แพ้ / ตัวกรอง);
  RecipeOverrideListener (@PostLoad) ใส่ tag/รูป/เครดิตลง entity; RecipePresentation.shortName(id, title) ใช้ชื่อสั้นของแอดมินก่อน (ทุกจุด 15 ที่);
  SQL ตรงใช้ค่าที่ทับ: MenuFacts (แชต AI/เมนูแนะนำ/แนวโน้ม), ผู้สมัครสุ่ม/แบนเนอร์, tag ของเมนูที่ถูกใจ (โปรไฟล์ความชอบ), ค้นหาเพิ่มมื้อ
  (ชื่อสั้นของแอดมินค้นเจอ), browse หน้าแรก (tag/ชื่อ), /api/tags, อาหารยอดนิยม, สถานะข้อมูล
- [RecommendableRecipes] คำนวณสดตามชั้นทับ: ซ่อน = แอดมินซ่อน หรือ (ไม่ถูกแอดมินเปิดทับ และ (suspect หรือไม่ใช่มื้ออาหารในประเภทที่ซ่อน));
  ค้นหาเพิ่มมื้อ = suspect + แอดมินซ่อน; hiddenSources (ป้ายแหล่งที่ซ่อน); อ่านประเภทของ non-meal-recipes.txt (RecipeIdList.readCategories);
  NonMealPolicy (ขั้น 6 สลับเป็นค่าจากหน้าตั้งค่า); PreferenceProfileService อ่านตัวเลือกที่ซ่อนแบบสด
- [service/admin] AdminMenuQueryService (ตาราง: ค้นหา/ประเภท (DishType = กฎเดียวกับ build_checklist.dish_type)/สถานะ/รูป/เรียงความนิยม/แบ่งหน้า
  ≤ 100, ความนิยม = ถูกใจ + สุ่มได้ผ่านกติกา "น้อยกว่า 5"; รายละเอียด = ค่าต้นทาง/ที่ทับ/ที่ใช้จริง + ประวัติ), AdminMenuService (ซ่อน/เปิด ต้องมีเหตุผล,
  ชื่อสั้น ≤ 60 + tag ≤ 30, รูป + เครดิต, ย้อนทีละส่วน — ทุกอย่างบันทึก audit log ใน transaction เดียวกัน), ImageCredits (กติกาเดียวกับ checklist:
  Unsplash/Pexels/Pixabay, Magnific/Freepik designed-by, เครื่องมือ AI, เว็บ CC ต้องมีใบอนุญาต — NC/ND ไม่รับ, BY ต้องมีเวอร์ชัน),
  CloudinaryRecipeImageStorage (signed ผ่าน SDK ฝั่ง backend: kinrai/recipes/recipe_{id}, ครอป 1:1 ≤ 1200px WebP q85; อัปโหลดครั้งแรก rename
  รูปต้นทางเป็น recipe_{id}_source → ย้อนรูป = rename กลับ, เดิมไม่มีรูป = destroy), RecipeManifest (แทน/คืนแถวใน recipe_images/manifest.csv
  คงรูปแบบบรรทัด, app.recipe-images.manifest-path), ตรวจไฟล์ magic bytes + ≤ 5MB. ImageStorageException → 503
- [api/admin/AdminMenuController] GET /api/admin/menus, GET /{id}, PUT /{id}/visibility, PUT /{id}/display, POST /{id}/image (multipart),
  POST /{id}/revert
- [scraper/processing/images] common.admin_overrides() (อ่าน recipe_override ถ้ามีตาราง): hidden_ids = (suspect + non-meal − แอดมินเปิดทับ)
  + แอดมินซ่อน; build_checklist / check_images ใช้กฎเดียวกัน; check_images ไม่ส่งรูปของเมนูที่แอดมินเปลี่ยนรูปแล้วให้สคริปต์อัปโหลด
  (หัวข้อ "แอดมินเปลี่ยนรูปผ่านหน้าเว็บแล้ว"); tests/test_admin_overrides.py
- [frontend pages/admin/menus] ตาราง + ตัวกรองใน URL (กระดิ่ง ?status=recommended&image=none, ยอดนิยม ?sort=popular) + แผงแก้ไข
  (สถานะ+เหตุผล, ชื่อสั้น/tag chip, รูป + เครดิตตามชนิดเว็บ, ย้อนกลับด้วย confirm-dialog, ประวัติก่อน/หลัง); จอแคบแผงเต็มจอ
- [tests] AdminMenuTest 7 (ซ่อนเมนูที่สุ่ม/แชต/เมนูแนะนำได้จริง → ไม่ออกอีก + ค้นหาไม่เจอ, เปิดกลับแล้วกลับเข้าดัชนี, rescrape จำลอง,
  เปิดทับเมนูไม่ใช่มื้ออาหาร, รูป + manifest + ย้อน, ตรวจไฟล์/เครดิต — Cloudinary mock); e2e mock_cloudinary.py (11502) + ui_admin ส่วน menus;
  test config: Hikari minimum-idle=0 (context ที่ cache ไว้คืน connection — เดิม "too many clients" เมื่อรันพร้อม e2e);
  ui_menu_cdn_image: เลือกเมนูต้มยำโดยไม่สนว่ามีรูปแล้วหรือยัง (ทุกเมนูต้มยำมีรูปแล้ว — คืนค่าเดิมตอนจบอยู่แล้ว)
- เทสต์: backend 366/366 · scraper 84/84 · ng build ผ่าน · e2e ui_admin menus 22/22, ui_non_meal 17/17, ui_random 47/47,
  ui_ai_chat 60/60, ui_menu_cdn_image 23/23

## 2026-10-21 (ระบบแอดมิน ขั้น 4: ผู้ใช้ /admin/users)
- [service/admin/AdminUserService + api/admin/AdminUserController] GET /api/admin/users (ค้นหา username / อีเมลบางส่วน, กรองสถานะ / role,
  แบ่งหน้า ≤ 100): username, อีเมลปิดบางส่วน, วันที่สมัคร, ใช้งานล่าสุด (login/refresh, วิเคราะห์, สุ่ม, แชต AI, ถูกใจ — ล่าสุด), สถานะ, role,
  self — ไม่มีรหัสผ่าน / ข้อมูลสุขภาพ / ผลวิเคราะห์. PUT /{id}/status (suspend | unsuspend) และ PUT /{id}/role (USER | ADMIN) ต้องมีเหตุผล:
  ระงับ = suspended_at + revoke refresh token ทุกตัว + evict cache (token เดิม 401 ทันที); ห้ามระงับตัวเอง, ห้ามลด role / ระงับแอดมิน
  คนสุดท้ายที่ใช้งานได้, ห้ามตั้งบัญชีที่ถูกระงับเป็นแอดมิน → 409 ADMIN_RULE (AdminRuleException); ล็อกแถวแอดมินก่อนนับ (กันลด role กันเองพร้อมกัน);
  audit USER_SUSPEND / USER_UNSUSPEND / USER_ROLE_CHANGE (ค่าก่อน/หลัง)
- [frontend pages/admin/users] ตาราง + ค้นหา/กรอง + dialog ยืนยันพร้อมเหตุผล (Esc ปิด), แถวของตัวเองปุ่มระงับกดไม่ได้, ลด role ตัวเอง →
  กลับหน้าหลัก; จอแคบแถวเป็นการ์ด
- [tests] AdminUserTest 5 (รายชื่อไม่มีข้อมูลสุขภาพ + อีเมลปิด, ระงับ → login 403 / refresh 401 / token เดิม 401 แล้วเปิดกลับ, ห้ามระงับตัวเอง,
  role มีผลทันที, แอดมินคนสุดท้าย — ลด role แอดมินอื่นใน transaction ของเทสต์แล้ว rollback ไม่แตะบัญชีจริง); e2e ui_admin ส่วน users 13/13
- เทสต์: backend admin + access 9/9 (ทั้งชุด 366/366 รวมโค้ดขั้นนี้แล้ว) · ng build ผ่าน · e2e ui_admin users 13/13, shots 24/24

## 2026-10-21 (ระบบแอดมิน ขั้น 5: ภาพรวมการวิเคราะห์ /admin/analysis)
- [service/admin/AdminAnalysisService + GET /api/admin/analysis?from&to] สถิติรวมไม่ระบุตัวจากผลวิเคราะห์ล่าสุดของแต่ละคนต่อวัน (DONE,
  ไม่นับ is_demo / @example.com): จำนวนคน, จำนวนผล, คะแนนเฉลี่ยรวม + 4 ด้าน (ชื่อด้านจาก AnalysisService.CATEGORY_LABELS — ตรงกับหน้าผล),
  สัดส่วนระดับคะแนน (ระดับจาก analysis-rules.yml), หมู่อาหารที่ขาดบ่อยที่สุด (% ของคนที่ขาดอย่างน้อย 1 วัน เรียงมากไปน้อย),
  แนวโน้มคะแนนเฉลี่ยรายวัน. ทุกตัวเลขใช้กติกา "น้อยกว่า 5" ตามจำนวนคน — AdminPrivacy.RawSlice มี people แยกจาก count
  + breakdown(raw, คนทั้งหมดไม่ซ้ำ)
- [frontend pages/admin/analysis] การ์ดสรุป 3 ใบ, แถบคะแนน 4 ด้าน (/ 25), ระดับคะแนน (สี + ป้ายข้อความ, ที่ซ่อน = แถบลาย),
  หมู่ที่ขาด, กราฟเส้น SVG (วันที่ผู้ใช้ < 5 = เว้นว่าง) + ตาราง; ตามช่วงวันที่บนหัวหน้า
- [tests] AdminAnalysisTest 2 (ช่วง 2025-02: 4 คน = ซ่อนทุกตัวเลข, 5 คน = ค่าเฉลี่ยตรง, ระดับ/หมู่ที่มีคน < 5 ซ่อน, demo/@example.com
  ไม่นับ, ไม่มีข้อมูลรายคน, ช่วงผิด 400); e2e ui_admin ส่วน analysis 9/9 (seed ใส่ level + food_groups.missing แล้ว)
- เทสต์: backend admin (Analysis/Privacy/Overview) 12/12 · ng build ผ่าน · e2e ui_admin analysis 9/9

## 2026-10-21 (ระบบแอดมิน ขั้น 6: ตั้งค่า /admin/settings)
- [V21__app_setting.sql] key → value jsonb (+ updated_by/at); ไม่มีแถว = ค่าเริ่มต้นจาก application.yml / ai-recommend-rules.yml
- [service/admin/AppSettings] random.user/guest-daily-limit, ai.user/guest-daily-limit (จำนวนเต็ม 1–100), non-meal.exclude (เปิด/ปิด),
  non-meal.categories (ประเภทจาก non-meal-recipes.txt). ตรวจทุกค่าก่อนบันทึก (ผิดข้อใด → 400 รายช่อง ไม่บันทึกเลย), ค่าเท่าเดิม = 400,
  audit SETTING_UPDATE / SETTING_RESET (ค่าก่อน/หลัง); มีผลทันที: SpinQuotaService / AiChatService อ่านโควตาจาก AppSettings ทุกคำขอ
  (setter — เทสต์เดิมยังใช้ props), AppSettings เป็น NonMealPolicy ของ RecommendableRecipes + ประกาศ RecipeOverrides.Changed (ล้างดัชนีแชต AI /
  ตัวกรอง; ตัวเลือก "รสหวาน" ใน pop-up กลับมาเมื่อปิด)
- [api/admin/AdminSettingsController] GET /api/admin/settings (ค่าตั้ง + ค่าเริ่มต้น + ใครแก้ + analysis-rules.yml / allergens.yml แบบอ่านอย่างเดียว),
  PUT /api/admin/settings {values, reason}, POST /api/admin/settings/reset {keys (ว่าง = ทั้งหมด), reason}
- [scraper/processing/images/common] admin_settings() (อ่าน app_setting), non_meal_categories() (กฎเดียวกับ backend),
  non_meal_ids ใช้สวิตช์/ประเภทจากหน้าตั้งค่าก่อน application.yml (เฉพาะไฟล์ค่าเริ่มต้น — เทสต์ที่ส่ง path ไม่แตะ DB)
- [frontend pages/admin/settings] ค่าตั้งแยกกลุ่ม (ช่องตัวเลข / สวิตช์ / ประเภท), คืนค่าเริ่มต้นรายค่า + ทั้งหมด (confirm-dialog), เหตุผล,
  ไฟล์กฎแสดงใน details (อ่านอย่างเดียว)
- [tests] AdminSettingsTest 5 (โควตาสุ่ม 2 → ครั้งที่ 3 ได้ 429 ทันที แล้วคืนค่า, โควตาแชต AI, ค่าผิด 0/101/"abc"/1.5/-3 → 400 ไม่บันทึก,
  สวิตช์ + ประเภท ค็อกเทลอย่างเดียว → ของหวานแนะนำได้, คืนค่าเริ่มต้น); scraper test_admin_overrides + 2; e2e ui_admin ส่วน settings 6/6
- เทสต์: backend AdminSettingsTest 5/5 · scraper 86/86 · ng build ผ่าน · e2e ui_admin settings 6/6

## 2026-10-21 (ระบบแอดมิน ขั้น 7: ประวัติการแก้ไข /admin/audit + ปิดงาน)
- [AdminAuditService.search + GET /api/admin/audit] กรองแอดมิน (id / script) / ประเภท (USER, RECIPE, SETTING) / การกระทำ / ช่วงวันที่
  (AdminRange เดียวกับหน้าอื่น), แบ่งหน้า ≤ 100, ใหม่สุดก่อน; คืนรายชื่อแอดมิน + ป้ายการกระทำ/ประเภทสำหรับตัวกรอง; ค่าผิด → 400
- [frontend pages/admin/audit] รายการ + ตัวกรอง (ช่วงวันที่ใช้ตัวเลือกบนหัวหน้า), กดดูค่าก่อน/หลัง (ป้ายไทย), เหตุผล, ลิงก์ไปแผงแก้ไขเมนู;
  ลบ placeholder (ทุกหน้าแอดมินทำครบแล้ว)
- [tests] AdminAuditTest 2 (บันทึกครบ ผู้ใช้/เมนู/ค่าตั้ง + ก่อน/หลัง + เหตุผล, ตัวกรองทุกแบบ, ค่าผิด 400); e2e ui_admin ส่วน audit 6/6
- เทียบหน้าหลักกับ mockup (shots/admin/overview_seeded_1440.png): โครง/สี/การ์ด/กราฟ/donut/แท่ง/กิจกรรม/ยอดนิยมตรงตำแหน่งเดิม;
  ต่างตามที่สั่ง: การ์ด "จำนวนครั้งที่แนะนำ", การ์ดสถานะข้อมูลแทนตารางคะแนนสูงสุด, "ไม่ระบุ" ในเพศ/อายุ; ต่างโดยเจตนา: เส้นการวิเคราะห์
  สีน้ำเงินแทนเขียว (ผ่านเกณฑ์ตาบอดสี), กิจกรรมระบบบอกเป็นวัน (ไม่บอกเวลารายคน)
- เทสต์รวม: backend 380/380 · scraper 86/86 · ng build ผ่าน · e2e ui_admin 143/143 (ทุกหน้า 1440/390) + ชุดเดิม ui_usermenu 27,
  ui_navbar_mobile 48, ui_random 47, ui_ai_chat 60, ui_non_meal 17, ui_analysis 68, ui_review_edit 36, ui_history 52, ui_dashboard 13,
  ui_trends 24, ui_menu_cdn_image 23, ui_pref_allergy 35 — ผ่านทั้งหมด. หลังเทสต์ DB: users 4 (เท่าเดิม), admin_audit_log 0,
  recipe_override 0, app_setting 0
- ยังไม่มีแอดมินจริง — เจ้าของตั้งเองด้วย `cd backend && ./mvnw -q spring-boot:run -Dspring-boot.run.arguments="--app.admin.grant=<username>"`

## 2026-10-21 (ระบบแอดมิน: กฎ "น้อยกว่า 5" ใช้แคบลง — ตัวนับการใช้งานแสดงจริง)
- [AdminPrivacy] count(n) = ตัวนับการใช้งาน แสดงจริงเสมอ; change(): ช่วงก่อน 0 → null + isNew (ช่วงนี้มีค่า) / 0% (0 ทั้งคู่) — ไม่หารด้วย 0
- [AdminOverviewService] ตัวเลขจริงเสมอ: ผู้ใช้ทั้งหมด, ผู้ใช้ใหม่, การวิเคราะห์ทั้งหมด, จำนวนครั้งที่แนะนำ, เส้นแนวโน้มการใช้งาน, % เทียบช่วงก่อน,
  กิจกรรมล่าสุด (ผู้ใช้ใหม่ N คน / วิเคราะห์ N ครั้ง), อาหารยอดนิยม (ถูกใจ + สุ่มได้ — ตัวนับการใช้งานเช่นกัน); Card มี isNew.
  ยังใช้กฎ "น้อยกว่า 5" (นับจากคนในกลุ่ม): คะแนนเฉลี่ย Behavior Score, สัดส่วนเพศ, ช่วงอายุ, ทุกตัวเลขในภาพรวมการวิเคราะห์ (ไม่เปลี่ยน)
- [AdminMenuQueryService] ความนิยมของเมนูแสดงจริง (ตัวนับการใช้งาน)
- [frontend overview] ป้าย "ใหม่" + "ช่วงก่อนหน้าไม่มีข้อมูล" เมื่อช่วงก่อนเป็น 0, "เท่ากับช่วงก่อนหน้า" เมื่อ 0%; กราฟแนวโน้มแสดงแถบ "น้อยกว่า 5"
  เฉพาะเมื่อมีค่าที่ถูกซ่อน (ตอนนี้ไม่มีแล้ว), แกนเริ่มที่ 5
- [tests] AdminPrivacyTest + usageCountsAreAlwaysReal / change+isNew, AdminOverviewTest (4 คน = นับจริง 4, คะแนนยังซ่อน, ช่วงก่อน 0 → isNew,
  วันที่ไม่มีข้อมูล = 0); ui_admin: แนวโน้มไม่มีแถบ/จุดกลวง, % จริง, ช่วง 2026-08-20..วันนี้ (ช่วงก่อนไม่มีข้อมูลในระบบ) → "ใหม่",
  ช่วง 2025-03 → ผู้ใช้/วิเคราะห์/แนะนำ = 0 จริง แต่คะแนน + เพศ = น้อยกว่า 5
- เทสต์: backend admin 39/39 · ng build ผ่าน · e2e ui_admin 149/149. DB หลังเทสต์: users 4, recipe_override 0, app_setting 0

## 2026-10-21 (SonarQube รอบ 4 — หลังเพิ่มระบบแอดมิน)
- push Natcha-Update (b4d29b0..bc87506) ก่อนสแกน
- สแกนแรก (bc87506): Quality Gate ไม่ผ่านเพราะ new_violations 9 (new_coverage 84.9% ผ่านเกณฑ์ 80% แล้ว) — Bugs 2, Code Smells 7:
  java/python S8786 regex backtracking 5 ข้อ (RecipeIdList 2, RecipeManifest 1, scraper common.py 2), java S6218 record มี byte[]
  (AdminMenuService.Upload), typescript S2871 sort ไม่มี compare, S7773 isNaN, Web S6845 tabindex บน <pre> — แก้ทุกข้อ ไม่ Accept เพิ่ม
- [RecipeIdList.section/inlineCategory + scraper common._section_name/_inline_category] แยกหัวกลุ่ม/ประเภทของ non-meal-recipes.txt
  ด้วยสตริงแทน regex (ผลเท่าเดิม 122/26/14/8 ทั้ง Java และ Python), [RecipeManifest] เช็กอักขระที่ต้องใส่ quote ด้วย indexOf,
  [AdminMenuService.Upload] เป็น class เทียบ byte[] ตามเนื้อไฟล์ (+ คืนสำเนา), [admin-settings] localeCompare ('th') + เทียบรายการประเภท
  แบบไม่สนลำดับ (backend เรียงตาม code point), Number.isNaN, เอา tabindex ออกจาก <pre>
- [tests] RecipeIdListTest 2, CloudinaryRecipeImageStorageTest 3 (ไม่ตั้ง/ตั้ง CLOUDINARY_URL ผิด → 503, folder, Upload equals)
- สแกนซ้ำ (62680e4): Quality Gate ผ่าน — new_coverage 86.0% (backend, new lines 10,465), new issues 0, duplicated 0.21%;
  Bugs 0, Vulnerabilities 0, Code Smells 0, Technical Debt 0, ทุก rating A, coverage รวม 86.0%, LOC 36,682
- [docs/sonarqube] report-round4-2026-10-21.pdf (ตารางเทียบ 4 รอบ), rounds.json + รอบ 4, README ตารางสรุปรอบ 4, sonar_report.py
  ตัวเลขในหัวข้อขอบเขต coverage เป็นปัจจุบัน (JUnit 386, e2e 30 ชุด, scraper 86)
- เทสต์: backend 386/386 · scraper 86/86 · ng build ผ่าน · e2e ui_admin settings/layout/api 48/48

## 2026-10-21 (เอกสารทดสอบ docs/testing/)
- [docs/testing/manual-test-cases.xlsx + build_manual_test_cases.py] กรณีทดสอบ manual 122 ข้อ 22 ฟีเจอร์ (สมัคร, login/logout, ลืมรหัสผ่าน,
  โปรไฟล์, อาหารที่แพ้, สุ่มเมนู, แชต AI, รายละเอียดเมนู, วิเคราะห์/ตรวจสอบเมนู/ผลวิเคราะห์, ประวัติ, Dashboard, แอดมินทุกหน้า).
  ชีต วิธีใช้ (ช่องที่ต้องกรอก + ตัวอย่าง 1 แถว), กรณีทดสอบ (คอลัมน์ รหัส / ฟีเจอร์ / เงื่อนไขก่อนทดสอบ / ขั้นตอน / ผลที่คาดหวัง / ผลจริง (ว่าง) /
  ผ่าน/ไม่ผ่าน (ว่าง, dropdown) / หมายเหตุ), สรุป (COUNTIFS ต่อฟีเจอร์ + อัตราผ่าน); ฟอนต์ Tahoma ภาษาไทยไม่เพี้ยนใน Excel.
  สร้างใหม่ด้วยสคริปต์ (เขียนทับ — ผลที่กรอกไว้หาย)
- [docs/testing/automated-test-summary.md] backend 386 (56 คลาส แยกตามฟีเจอร์), e2e 30 ชุด 1,213 ข้อตรวจ (ผลล่าสุด + วันที่ + ขอบเขต),
  scraper 86, วิธีรัน, SonarQube รอบ 4 (เทียบ 4 รอบ)

## 2026-10-21 (e2e api_random / api_spin2 คาดรูป Cloudinary + กันเขียนทับผลทดสอบ manual)
- [tests/e2e/e2e_config.is_cdn_detail_image + api_random + api_spin2] ข้อตรวจรูปผลสุ่มเดิมคาดว่ามี imageUrl (สมัยรูป aroifin) — เปลี่ยนเป็นต้องเป็น
  รูปของเราบน Cloudinary ขนาดหน้ารายละเอียด (https://res.cloudinary.com/.../image/upload/c_limit,w_1200,f_auto,q_auto/..., ไม่มี aroifin);
  ผล api_random 47/47, api_spin2 27/27 (เดิม 46/47, 26/27)
- [docs/testing/build_manual_test_cases.py] ไฟล์เดิมมีผลที่กรอกแล้ว (ผลจริง / ผ่าน/ไม่ผ่าน มีค่า หรือหมายเหตุต่างจากที่สคริปต์ใส่) → ไม่เขียนทับ
  exit 1 พร้อมรายการรหัสที่กรอกแล้ว จนกว่าจะใส่ --force; มีไฟล์เดิม → สำรองไป docs/testing/backup/<ชื่อ>_<วันเวลา>.xlsx ก่อนเขียนทุกครั้ง
  (.gitignore — มีผลทดสอบส่วนตัว); ไฟล์เปิดอยู่ใน Excel → แจ้งให้ปิดแทน traceback; --output เลือกไฟล์ปลายทาง.
  ทดสอบ 5 กรณีกับไฟล์ชั่วคราว: สร้างใหม่ / ไม่กรอก = สำรอง+เขียน / กรอกผล = ไม่เขียน ไฟล์ไม่เปลี่ยน ไม่สำรอง / แก้หมายเหตุ = จับได้ /
  --force = สำรอง (ผลเดิมยังอยู่ในสำเนา) แล้วเขียนทับ
- [docs/testing/automated-test-summary.md] e2e ผ่านทุกชุด, ผล api_random / api_spin2 ใหม่, วิธีสร้างไฟล์ manual อย่างปลอดภัย

## 2026-10-21 (commit recipe_images/checklist.xlsx + manifest.csv ของเจ้าของ)
- [recipe_images/manifest.csv] +5 แถว (อัปโหลดรอบ 2026-10-20 20:32 UTC): id, ชื่อไฟล์, public_id, secure_url (res.cloudinary.com — URL สาธารณะ),
  sha256, เวลา. 2 เมนู (e707fc94, f7168a99) ใช้ไฟล์รูปเดียวกัน (sha256 ตรงกัน)
- [recipe_images/checklist.xlsx] ชีต เมนู / เมนูที่ไม่แนะนำ
- ตรวจก่อน commit: 8,634 เซลล์/บรรทัด ไม่พบค่าจาก backend/.env (CLOUDINARY_URL + key/secret แยกส่วน, JWT_SECRET, DB_PASSWORD, MAIL_PASSWORD,
  MAIL_USERNAME, ANON_ID_SECRET, IP_HASH_SECRET, PIXABAY_API_KEY, UNSPLASH_ACCESS_KEY) และไม่พบรูปแบบ api_key / secret / token / password /
  cloudinary:// / signature

## 2026-10-21
- [docs/testing/build_automated_test_report.py, test-descriptions.csv, automated-test-summary.csv, automated-test-cases.csv] — สรุปเทสต์อัตโนมัติเป็น CSV
  (UTF-8 with BOM) จากผลการรันจริงเท่านั้น: surefire (backend 386), unittest ของ scraper ที่สคริปต์รันเอง (86), log e2e + meta (30 ชุด 1,210 ข้อตรวจ);
  คำอธิบายภาษาไทยของเทสต์ backend/scraper อยู่ใน test-descriptions.csv (สคริปต์แจ้งรายการที่ขาด/เกิน); สร้างใหม่ด้วยคำสั่งเดียว — วิธีใช้ใน automated-test-summary.md.
  รันครบทุกชุดใหม่: backend 386/386, scraper 86/86, e2e 1,210/1,210
- [tests/e2e/run_suites.sh] — เขียน shots/suite_<ชุด>.meta.json (เวลาเริ่ม/จบ, exit code) ให้สคริปต์ CSV ใช้เป็นวันที่รัน
- [tests/e2e/ui_spin2.py, ui_menu_image.py, stub_images.py] — แก้ 2 ชุดที่ยังคาดรูปจาก aroifin (ตั้งแต่ V18 API ให้แต่รูป Cloudinary หรือ null):
  ui_spin2 ตัดสินจาก URL, ui_menu_image แก้คำตอบ API เป็น URL aroifin ก่อนทดสอบภาพสำรอง; stub_images ตอบ res.cloudinary.com ด้วยรูปทดสอบในเครื่องทุก context
- [tests/e2e/README.md] — คำสั่งเปิด backend 8082 ส่ง log ไป shots/boot8082.log (api_test3 อ่านหาสาเหตุ SMTP) + ip-max-requests=100
- [scraper/processing/load/admin_test_users.py] — ผู้ใช้ทดสอบสำหรับตรวจหน้าแอดมิน (manual test, เจ้าของขอ + อนุมัติ commit): KTest01..30 @kinrai-test.local
  (นับเป็นบัญชีจริงในหน้าแอดมิน ต่างจาก @example.com) สมัครย้อนหลัง ≤ 60 วัน เพศ/อายุคละ (บางกลุ่ม ≥ 5 บางกลุ่ม < 5), โปรไฟล์บางคนไม่ครบ +
  ถูกใจ/สุ่ม/แชต AI/ผลวิเคราะห์ DONE (is_demo=false, คำแนะนำ "[ข้อมูลทดสอบ]") + คำขอ guest (anon_key kinrai-test-guest-*); รหัสผ่านเดียวกันทุกบัญชี
  hash ด้วย BCrypt ของ spring-security-crypto ผ่าน java (bcrypt ของ Python เสี่ยงถูก Windows บล็อก). dry-run default, --delete --commit ลบทั้งชุด.
  สำรองก่อน: database/backup/mealrec_before_admin_test_users_20261021_2010.dump; commit seed 21 → บัญชี 30, ถูกใจ 155, สุ่ม 219, แชต AI 99,
  ผลวิเคราะห์ 68, guest 45

## 2026-10-22
- [manual test รอบ 1 — docs/testing/manual-test-cases.xlsx] — อ่านผลที่เจ้าของกรอก (122 ข้อ: ผ่าน 112, ไม่ผ่าน 6, ข้าม 4) แล้วแก้/ทดสอบซ้ำทุกข้อ
  ที่ไม่ผ่าน/ข้าม; เขียนผลทดสอบซ้ำ + สาเหตุ + สิ่งที่แก้ลงในไฟล์ (คงผลเดิมของผู้ทดสอบไว้, สำรองก่อนใน docs/testing/backup/) → ผ่านครบ 122 ข้อ
  - FPW-05: server ตรวจ OTP หมดอายุถูกอยู่แล้ว (DB ไม่มีรหัสที่ถูกใช้หลังหมดอายุ) แต่หน้าเว็บล้างช่องแล้วข้อความ "รหัสยืนยันหมดอายุแล้ว…"
    ถูกทับด้วย "กรุณากรอกรหัสยืนยัน" — แก้ forgot-password-dialog, change-password-dialog, change-email-dialog ให้คงข้อความจาก server
  - MNU-04/05: เพิ่มปุ่มถูกใจ/ยกเลิกในหน้ารายละเอียดเมนู (source DETAIL; guest → pop-up ชวน login แล้วกลับมาถูกใจให้ด้วย ?like=1)
    + GET /api/users/me/liked-recipes/{id} (สถานะ) — เจ้าของเลือกเพิ่มปุ่มแทนการแก้กรณีทดสอบ; สไตล์แยกไฟล์ menu-detail-like.css (งบ CSS)
  - ANA-03: เจ้าของตัดสินให้ค้นหาเพิ่มมื้อไม่เจอเมนูที่ไม่ใช่มื้ออาหาร — RecommendableRecipes.hiddenFromSearch = isHidden (กติกาเดียวกับการแนะนำ)
  - ADS-04: (1) frontend จำรายการตัวเลือกที่ซ่อนทั้ง session → ถามใหม่ทุกครั้งที่เปิด pop-up (2) "รสหวาน" ซ่อนเฉพาะเมื่อประเภท ของหวาน ถูกซ่อน
  - ADF-08: ช่องชื่อสั้นมี maxlength=60 ตัดทิ้งเงียบ ๆ → ตรวจในหน้าเว็บ + ตัวนับ n/60, n/30 + ข้อความใต้ช่อง (tag เกิน 30 / ยาวเกิน 50)
  - ADF-09: log "Maximum image size is 25 Megapixels. Requested 36.0" — Cloudinary แผนฟรีไม่รับรูปเกิน 25 ล้านพิกเซล →
    หน้าเว็บย่อรูปที่ด้านยาวเกิน 2400px ก่อนส่ง (createImageBitmap ตาม EXIF) + backend ImageDimensions ปฏิเสธรูปเกิน 25 ล้านพิกเซลพร้อมข้อความชัด
  - ADO-02 / DSH-02 / ADF-10 / ADF-11: ไม่ใช่ข้อบกพร่อง — ทดสอบแล้วผ่าน, ปรับขั้นตอนในกรณีทดสอบให้ชัดขึ้น (build_manual_test_cases.py)
- [tests/e2e/ui_manual_fixes.py] — ชุดใหม่ 46 ข้อตรวจ (ชื่อขึ้นต้นด้วยรหัสกรณีทดสอบ) ใน run_suites.sh
- [tests/e2e/settings_guard.py] — ชุดที่คาดค่าตั้งเริ่มต้นคืนค่าเริ่มต้นก่อนเทสต์และคืนแถว app_setting เดิมตอนจบ (เดิม ui_admin คืนค่าเริ่มต้นทั้งหมด
  ทับค่าที่แอดมินตั้งไว้); backend เทสต์ใช้ support/TestSettings แบบเดียวกัน (AdminSettingsTest, NonMealRecommendationTest)
- [tests/e2e/ui_non_meal.py, ui_admin.py] — คาดค้นหาเพิ่มมื้อไม่เจอเมนูที่ไม่ใช่มื้ออาหาร; ข้อ "กิจกรรมล่าสุด" เทียบกับ API (DB จริงมีการแก้ของแอดมินวันนี้)
- ผล: backend 391/391, e2e ที่เกี่ยวข้อง 18 ชุดผ่านครบ (รวม ui_admin 150/150, ui_manual_fixes 46/46), automated-test CSV สร้างใหม่ (1,258 ข้อตรวจ e2e)
- [docs/AGENTS.md] — โครงสร้าง (admin_test_users, settings_guard, ui_manual_fixes, ImageDimensions), รายการสคริปต์ที่เขียน DB ได้ (+admin_test_users),
  ค้นหาเพิ่มมื้อไม่เห็นเมนูที่ไม่ใช่มื้ออาหาร

## 2026-10-23 (deploy: Docker + GitHub Actions → VPS kinraidee.tech — branch deploy-setup, ยังไม่ commit)
- [backend/pom.xml, application.yml] — เพิ่ม spring-boot-starter-actuator: เปิดเฉพาะ health (show-details: never, ไม่นับ SMTP) ใช้เป็น healthcheck
  (SecurityConfig permitAll /actuator/health อยู่แล้ว) — เจ้าของอนุมัติ (Q5)
- [backend/Dockerfile, frontend/Dockerfile, frontend/nginx.conf, .dockerignore ×2] — multi-stage, non-root: JDK 21 + mvnw → JRE 21 alpine
  (MaxRAMPercentage=60, layer แยก dependency); Angular → nginx-unprivileged (SPA fallback, gzip, cache 1 ปีเฉพาะไฟล์มี hash, index.html no-cache,
  /api → service backend, client_max_body_size 8m เพราะ multipart สูงสุด 7MB)
- [deploy/docker-compose.yml] — production: image GHCR (IMAGE_PREFIX/IMAGE_TAG จาก .env), พอร์ต 127.0.0.1 เท่านั้น (backend 8080, frontend 8081),
  postgres ไม่เปิดพอร์ต + volume + healthcheck ทุก service, mem_limit 1200m/768m/128m, log จำกัดขนาด; env production: forward headers native
  (IP จริงหลัง Nginx), show-sql ปิด, log WARN (+ com.food.backend INFO), Swagger ปิด, LLM none (RAM 4GB รัน Ollama ไม่ได้), manifest ว่าง
- [deploy/make-env.sh, restore-seed.sh, backup-db.sh, nginx.conf, .env.example, README.md] — สร้าง .env (สุ่ม secret ตัวอักษร+ตัวเลข, ไม่เขียนทับ, chmod 600),
  โหลด seed (กันทับข้อมูลจริง, --reset เฉพาะ schema ว่าง), pg_dump -Fc เก็บ 7 วัน + cron, Nginx ของ VPS (Host/X-Real-IP/X-Forwarded-*), ขั้นตอนทั้งหมด
- [deploy/export-seed.sh → database/seed/reference.sql.gz (1.9MB)] — schema ทั้งหมด + flyway_schema_history (V21) + ข้อมูลอ้างอิงเท่านั้น
  (recipe 711, recipe_step, recipe_ingredient, ingredient_master, product, food_item, food_nutrition_serving, ingredient_food_group)
  + recipe_override / app_setting โดย updated_by = NULL; ตารางอื่น (ผู้ใช้ token OTP ประวัติ ถูกใจ ผลวิเคราะห์ audit) ไม่ export ข้อมูลเสมอ.
  ตรวจ app_setting ก่อน export: 2 แถว (random.guest-daily-limit, non-meal.categories) ไม่มี secret/ค่าเฉพาะเครื่อง; สแกน seed ไม่พบค่าจาก backend/.env
- [docker-compose.dev.yml] — ทั้งระบบแบบ container ในเครื่อง (project kinrai-dev แยกจาก docker-compose.yml เดิม, seed โหลดผ่าน initdb, เว็บ 8190 / backend 8180)
- [.github/workflows/ci.yml, deploy.yml] — CI เฉพาะ push/PR เข้า main: backend mvn test บน Postgres service + seed (+ Mailpit), frontend
  check:breakpoints + ng build + ng test (continue-on-error: spec เก่า 9/11 ล้ม NullInjectorError HttpClient — มีมาก่อน ไม่ได้แก้), scraper unittest,
  docker build ไม่ push; cache Maven/npm/pip/GHA. Deploy: workflow_run หลัง CI ผ่าน (push main) / dispatch จาก main → push latest + sha-<7>
  → (มี vars.APP_URL) copy deploy/docker-compose.yml → ~/app, docker login ด้วย GITHUB_TOKEN ทาง stdin → pull/up → logout → health ผ่าน $APP_URL.
  actionlint + shellcheck ผ่าน
- [.gitattributes] — *.sh / deploy/** / Dockerfile / compose / workflow เป็น LF
- [docs/AGENTS.md] — โครงสร้าง (deploy/, seed, Dockerfile, workflows, compose dev) + พอร์ต dev/prod
- ผลทดสอบในเครื่อง: image backend 428MB / frontend 85MB; docker-compose.dev.yml ขึ้น healthy ทุก service (Flyway validate 21 migration จาก seed,
  backend เริ่ม 5.5 วิ, RAM 336MiB/1.17GiB); เว็บ + SPA fallback + /api ผ่าน nginx, cache header (hash 1 ปี / index no-cache), gzip,
  multipart 7MB ไม่โดน 413, cookie kr_anon Secure เฉพาะ X-Forwarded-Proto https, ip_hash ตาม X-Forwarded-For;
  backend mvn test บน Postgres ใหม่ + seed (แบบ CI): 391/391 (ครั้งแรกล้ม 3 เพราะตั้ง LLM_PROVIDER=none ใน CI — เอาออกแล้ว);
  scraper 86/86; ng build ผ่าน, ng test 2/11 (spec เก่า); ซ้อมขั้นตอน VPS ด้วย deploy/docker-compose.yml จริง (พอร์ตเลื่อนผ่าน override ในโฟลเดอร์ซ้อม):
  make-env (ไม่ทับ/ตัวพิมพ์ใหญ่ถูกปฏิเสธ/secret ตัวอักษร+ตัวเลข), restore-seed (schema ว่างต้อง --reset, มีข้อมูล = ปฏิเสธ), Swagger 404,
  สมัคร/login, --app.admin.grant ผ่าน docker compose run, backup-db.sh

## 2026-10-23 (deploy รอบ 2: quality gate, smoke/rollback, LLM 2 โหมด — branch deploy-setup)
- [frontend/src/**/*.spec.ts ×9] — spec เดิมล้ม NullInjectorError HttpClient → provideHttpClient + provideHttpClientTesting + provideRouter([]) (แก้เฉพาะ spec);
  app.component.spec คาด <h1>Hello, frontend</h1> ของ template ng new ที่ไม่มีแล้ว → ตรวจ router-outlet แทน. ng test 11/11 (เดิม 2/11)
- [LLM none] — เทสต์ 3 ข้อที่ล้มเมื่อ CI ตั้ง LLM_PROVIDER=none (AiRecommendControllerTest ×2, AnalysisControllerTest ×1) mock LlmClient แล้วคาด
  source/adviceSource = "llm" แต่ AdviceService / AiAnswerWriter ตรวจ llmProps.enabled() ก่อนเรียก client → none ไม่เรียกเลย = template ตามออกแบบ
  (ไม่ใช่ข้อบกพร่อง). [tests/smoke/llm_none.py] + CI step: jar + LLM_PROVIDER=none → ผลวิเคราะห์ DONE adviceSource=template, แชต AI มื้อเดียว/หลายมื้อ 200 < 10 วิ
- [quality gate] backend: JaCoCo check ที่ verify (ค่าจริง line 91.05% / branch 78.38% / instruction 90.24% → gate 89 / 76 / 88),
  Checkstyle 3.6.0 + checkstyle 10.21.4 (checkstyle.xml: 23 กฎจับข้อผิดพลาด ไม่ใช่การจัดหน้า; โค้ดเดิมมี 29 จุดใน 4 กฎ → warning);
  frontend: angular-eslint 19.8.1 / eslint 9.39.5 / typescript-eslint 8.71.0 (โค้ดเดิม 43 error ใน 3 กฎ → warn: template/eqeqeq 30,
  no-unused-expressions 9, no-unused-vars 4), karma.conf.js coverage check (ค่าจริง statements 18.3 / branches 3.97 / functions 10.47 /
  lines 20.12 → gate 17 / 3 / 9 / 19), ChromeHeadlessCI (--no-sandbox); CI ใช้ mvn verify + npm run lint
- [deploy/deploy.sh + deploy/docker-compose.yml] — deploy ด้วย sha-<7> (image tag :deployed ในเครื่อง, pull_policy never), up --wait,
  mark-good → ~/app/.last_good_tag + เก็บ image 3 เวอร์ชัน, rollback (ไม่มี last_good = แสดง log + exit 1); compose ส่งค่า LLM ทั้งชุด
- [tests/smoke/smoke.sh] — health, หน้าแรก, SPA route, GET /api/tags, GET /api/recipes (ไม่แตะ LLM) ลองซ้ำ ≤ 120 วิ
- [.github/workflows/deploy.yml] — workflow_run: conclusion success + head_branch main + event push; environment production;
  VPS_KNOWN_HOSTS บังคับ (ไม่ keyscan); up → smoke → mark-good / rollback + fail; concurrency deploy-production
- [deploy/make-env.sh] — --llm none (ค่าเริ่มต้น) | ollama (http://<tailscale-ip>:11434, qwen3.5:9b); ไม่มี IMAGE_TAG แล้ว
- [deploy/README.md] — known_hosts + เทียบ fingerprint, branch protection / required reviewers (private repo ต้อง GitHub Pro — Student Pack),
  rollback ด้วยมือ, เข้า DB ผ่าน docker compose exec / SSH tunnel, restore จาก backup, สลับ LLM
- [frontend/nginx.conf] — /actuator/health ส่งต่อ backend เหมือน deploy/nginx.conf (smoke test ใช้ได้ทั้ง dev compose และ VPS)
- ผลทดสอบรอบ 2 (ในเครื่อง): backend mvn verify 391/391 + JaCoCo gate ผ่าน + Checkstyle 0 error; jar LLM none → llm_none.py ผ่าน;
  frontend lint 0 error / 43 warning, ng test 11/11 + coverage gate; scraper 86/86; actionlint + shellcheck ผ่าน; build 2 image
  (npm ci ด้วย lockfile ใหม่); dev compose healthy + smoke.sh ผ่าน. ซ้อม deploy/rollback ด้วย deploy/docker-compose.yml + deploy.sh จริง:
  deploy แรกพัง (ไม่มี last_good) = fail + log; ดี = mark-good; smoke ไม่ผ่าน → rollback; backend ไม่ healthy → rollback; up ด้วยมือ
- [Ollama ล่ม — วัดจริง] provider=ollama + โฮสต์ไม่ตอบ (timeout): แชต AI 200 fallback ใน ~10.3 วิ (connect timeout 5 วิ × 2 ครั้ง);
  connection refused: ~0.3 วิ; warm-up ไม่บล็อกการเริ่ม (healthy 11 วิ)

## 2026-10-23 (CI scraper ล้ม: ModuleNotFoundError PIL)
- [scraper/requirements.txt] — ตรวจ import ทุกไฟล์ใน scraper/ (รวม tests, ด้วย ast) เทียบ requirements: ขาด Pillow (PIL — เครื่องมือรูปเมนู + เทสต์ 5 ไฟล์);
  ตัวอื่นครบ (bs4 ใช้ html.parser ของ stdlib, pandas engine openpyxl มีแล้ว). ปักเวอร์ชันทุกตัวตาม pip freeze ของ .venv (pillow 12.3.0 ฯลฯ)
- [.github/workflows/ci.yml job scraper] — หลังมี Pillow ยังล้ม 23 ข้อบน Linux: เครื่องมือรูปเรียก common.admin_overrides()/admin_settings()
  → scraper/db.target() อ่าน DB_URL/DB_USERNAME จาก backend/.env; ไม่มีไฟล์ = SystemExit ซึ่ง `except Exception` (ตั้งใจให้ "ต่อ DB ไม่ได้ → {}")
  จับไม่ได้. แก้ที่ CI (ไม่แตะโค้ด): เขียน backend/.env จำลองแค่ DB_URL/DB_USERNAME + MEALREC_PG_CONTAINER ที่ไม่มีอยู่ → docker exec ล้ม
  → DatabaseError → ใช้รายการจากไฟล์ (เหมือนในเครื่องตอน DB ปิด). ข้อบกพร่องจริงในโค้ด (SystemExit) รายงานเจ้าของแล้ว ยังไม่แก้
- ทดสอบ: venv ใหม่ว่าง Python 3.14 (Windows) 86/86; python:3.13-slim (Linux, ไฟล์จาก git archive HEAD เหมือน CI checkout) ไม่มี .env = 23 error,
  มี .env จำลอง = 86/86

## 2026-10-24 (ชื่อแท็บ + ไอคอนเว็บ KinRaiDee)
- [frontend/public/{favicon.ico, favicon-32x32.png, apple-touch-icon.png, icon-192.png, icon-512.png}] — สร้างจากโลโก้ใน navbar
  public/images/main/logo.png (800×800 เส้นขาวบนพื้น #6E1E1E): favicon (16/32/48 ใน .ico) + 32px = วงกลมโปร่งใสรอบนอก ครอป 700px รอบกลางเนื้อโลโก้
  (640 ตัด K/ee) + MaxFilter ให้เส้นขาวหนาขึ้นตอนเล็ก; apple-touch/192/512 = สี่เหลี่ยมเต็มพื้นแดง (iOS/Android มนมุมเอง) เนื้อโลโก้ ~75% อยู่กลาง.
  16px เห็นเป็นวงกลมแดงมีเส้นขาวจาง ๆ (โลโก้รายละเอียดเยอะ) — 32/48 ยังเห็นจาน/ช้อนและคำ KinRaiDee
- [frontend/src/index.html] — lang="th", title "KinRaiDee — มื้อนี้กินไรดี", meta description, theme-color #6E1E1E (สีหลัก 68 จุดใน src),
  link icon / apple-touch-icon, og:* (og:image = https://kinraidee.tech/icon-512.png แบบ absolute — LINE/Facebook ต้องการ URL เต็ม)
- [frontend/src/app/app.routes.ts, pages/admin/admin.routes.ts] — เดิมไม่มี title ต่อหน้า → เพิ่ม title ทุก route ที่แสดงหน้า "<ชื่อหน้า> | KinRaiDee"
  ตามเมนู navbar (หน้าหลัก/แนะนำ/วิเคราะห์/ประวัติ) + sidebar โปรไฟล์ (บัญชีของฉัน/Dashboard) + data.title ของหน้าแอดมิน (+ "(ผู้ดูแลระบบ)")
- ทดสอบ: ng build ผ่าน (budget warning เดิม — initial +1.4 kB), npm run lint 0 error / 43 warning เท่าเดิม, ng test 11/11;
  Playwright บน docker-compose.dev.yml: ชื่อแท็บเปลี่ยนตาม route 9 หน้า, ไฟล์ไอคอนทั้ง 5 ตอบ 200

## 2026-10-24 (CI "backend LLM_PROVIDER=none" ล้มช่วง 17:00–24:00 UTC)
- สาเหตุ (ยืนยัน): backend Clock = systemUTC แต่ "วันนี้" = LocalDate.ofInstant(..., Asia/Bangkok) (DayMeals.today) และถูกใจจัดวันตามเวลาไทย;
  tests/smoke/llm_none.py ส่ง date = datetime.date.today() ของ runner (UTC) → 17:46 UTC = วันถัดไปของไทย, วันที่ส่ง (เมื่อวานของไทย) ยังอยู่ในช่วง
  review-days จึงไม่โดน "date" ผิดช่วง แต่ไม่มีถูกใจในวันนั้น → 400 "ไม่มีเมนูที่บันทึกในวันที่เลือก"
- [tests/smoke/llm_none.py] — อ่าน today จาก GET /api/analyses/config (AnalysisConfig.today ของ backend) แทนวันที่ของเครื่องที่รัน
- ทดสอบ (เวลาจริงอยู่ในช่วงปัญหา 00:49 ไทย): python:3.13-slim TZ=UTC + faketime "<วันก่อน> 17:46 UTC" → เวอร์ชันเดิมล้ม 400 แบบเดียวกับ CI,
  เวอร์ชันใหม่ผ่าน; เวอร์ชันใหม่ผ่านที่เวลา runner วันเดียวกัน (05:00 UTC) และวันถัดไป (03:00 UTC) ด้วย
- ตรวจเทสต์อื่น (รายงานอย่างเดียว): backend JUnit ใช้ LocalDate.now(TH) / เวลาไทยใน like() / HistoryControllerTest ตรึง 17:30Z ไว้ทดสอบขอบวันโดยตั้งใจ /
  SQL ใช้ AT TIME ZONE 'Asia/Bangkok' — รันครบ 391/391 ในช่วงปัญหา (00:51 ไทย, JVM -Duser.timezone=UTC); e2e ใช้ UTC+7 / AT TIME ZONE 'Asia/Bangkok'
  ทุกจุด (ไม่มี CURRENT_DATE เปล่า ๆ — DB ใน container เป็น UTC); scraper tests ไม่ใช้วันที่ปัจจุบัน

## 2026-10-24 (ทดสอบกับ AI ตัวจริง: เช็กหลัง deploy + ชุดประเมิน)
- [tests/smoke/ai_check.py + deploy.yml] — หลัง smoke + mark-good: แชต guest 1 ข้อ ("ขอเมนูอาหารเย็น 1 เมนู") → source=llm = ✅ ลง Step Summary
  พร้อมเวลา, อย่างอื่น/เรียกไม่ได้ = ::warning:: · continue-on-error, timeout 90 วิ (รอคำตอบ ≤ 85 วิ) — ไม่ทำให้ deploy fail
- [tests/ai-eval/{run.py, cases.json} + .github/workflows/ai-eval.yml (workflow_dispatch)] — 10 ข้อ ตรวจด้วยโค้ด (จำนวนเมนู, tag/ชื่อ/วัตถุดิบ,
  allergyMatches, offTopic, groups, ภาษาไทย/ไม่มี CJK) — เกณฑ์คัดลอกจาก FoodPreference / ai-recommend-rules.yml / allergens.yml;
  บัญชีทดสอบใหม่ทุกครั้ง (aieval…@example.com) ใช้โควตา 10/30; ทุกข้อ fallback = warning exit 0, มีข้อไม่ผ่าน = exit 1;
  ไม่มี API ลบบัญชี → SQL ลบใน deploy/README.md + ท้ายรายงาน
- ทดสอบกับ docker-compose.dev.yml + Ollama ในเครื่อง (qwen3.5:9b): ai_check ✅ llm 4.4 วิ; ai-eval llm 8/10 ข้อ ผ่าน 7/10 เฉลี่ย 4.5 วิ.
  Ollama ไม่ตอบ (10.255.255.1): ai_check ⚠️ warning exit 0 (12 วิ), ai-eval ทุกข้อ fallback → warning exit 0. actionlint ผ่าน
- ข้อค้นพบจาก ai-eval (ยังไม่แก้ — รายงานเจ้าของ): (1) "ขอเมนูที่ไม่เผ็ด กินเผ็ดไม่ได้" ได้ 0 เมนู (fallback) แต่ "ขอเมนูที่ไม่เผ็ด" ได้ —
  "กินเผ็ดไม่ได้" น่าจะถูกอ่านเป็นอยากได้เผ็ดชนกับข้อห้าม; (2) มังสวิรัติไม่มีกฎในแชต (ได้ ก๋วยเตี๋ยวเรือ / ยำมะม่วง);
  (3) พิมพ์ "แพ้กุ้ง" ตัดแค่คำ กุ้ง ไม่รวมวัตถุดิบแฝง (ได้ แกงรัญจวน มีน้ำพริกกะปิ) — ตั้งในโปรไฟล์ตัดครบ;
  โหมด fallback: "อยากกินไก่" ไม่บังคับ (ข้อจำกัด 3.1 ข้อ 2), ภาษาอังกฤษได้ 0 เมนู

## 2026-10-24 (แก้ข้อค้นพบ ai-eval ข้อ 1: พิมพ์ "แพ้X" ในแชต ตัดวัตถุดิบแฝงเหมือนโปรไฟล์)
- [allergens.yml + AllergenProperties] — chat-words / chat-except ต่อชนิด (กุ้ง ปู หอย/หมึก ปลา ถั่วลิสง ถั่วเหลือง นม ไข่ แป้งสาลี งา)
  + chat-groups: อาหารทะเล/ซีฟู้ด → 4 ชนิด, "ถั่ว" ไม่ระบุชนิด → ถั่วลิสง + ถั่วเหลือง พร้อม notice
  "ตัดทั้งถั่วลิสงและถั่วเหลืองให้แล้ว ถ้าแพ้แค่ชนิดเดียวพิมพ์ระบุได้" (เจ้าของตัดสิน: ตัดเกินดีกว่าตัดขาด); ระบุชนิดชัด = ตัดชนิดนั้น
- [AllergenMatcher.chatKeys / items, AllergyService.matcher, Allergies.withKeys] — วลีหลัง "แพ้" → key (ชนิดเฉพาะก่อน คำรวมเฉพาะส่วนที่เหลือ)
- [ai-recommend-rules.yml + AiRecommendProperties] — allergy-negations: [แพ้]; negation-not-after แพ้ ← ไม่/ไม่ได้;
  negation-not-before ไม่ → แพ้ ("ไม่แพ้กุ้ง" ไม่ใช่ข้อห้าม — เดิมตัดกุ้ง)
- [ConditionParser + Conditions.allergenKeys] — "แพ้X" → allergenKeys (สะสมตลอดบทสนทนา, token เก่า = ว่าง) + notices; "ไม่กิน/ไม่เอา" ยังตัดแค่คำ
- [AiChatService] — อาหารที่แพ้ที่ใช้ = โปรไฟล์/guest + allergenKeys → allowedMenus / allergyCauses / ทางเลือกใกล้เคียง (กฎเดียวกับโปรไฟล์ทุกโหมด)
- [AiAnswerWriter.AllergyGuard] — พบช่องโหว่: LLM เลือกได้แค่ตัวเลือกที่ผ่านแล้ว แต่ "ข้อความ" เอ่ยชื่อเมนู/วัตถุดิบที่ถูกตัดได้ (replyProblem
  ตรวจแค่ชื่อในตัวเลือก) → คำตอบที่เอ่ยเมนูที่ถูกตัด หรือคำของชนิดที่แพ้ (หลังลบ except, ไม่มีคำปฏิเสธนำหน้า) = template; ทั้งมื้อเดียวและหลายมื้อ
- เทสต์ +12 (403/403, coverage line 91.27 / branch 78.67, Checkstyle 0): ConditionParserTest +5, AiAnswerWriterTest +3 (guard + คำปฏิเสธ),
  AiRecommendControllerTest +4 (ข้อมูลจริง + LLM จำลอง: ทั้ง source=llm และ fallback ไม่มีเมนูที่แพ้, prompt ไม่มีตัวเลือกที่แพ้,
  LLM เอ่ยแกงรัญจวน/กะปิ → fallback, หลายมื้อ, history, แพ้ถั่ว + notice). ทดสอบว่าจับได้จริง: ปิดการรวม allergenKeys + guard → เทสต์ใหม่ล้ม 4/4
  (เทสต์ history เดิมผ่านแม้ปิด — เปลี่ยนเป็นหัวข้อ "แกง" ที่มีเมนูกะปิไม่มีคำกุ้ง 21/56 → ล้ม 3/3 รอบเมื่อปิด, ผ่าน 3/3 เมื่อเปิด)
- [tests/ai-eval] — +3 ข้อ (แพ้ถั่วลิสง, แพ้นมวัว, แพ้อาหารทะเล) + spec "except"; Ollama ในเครื่อง: ผ่าน 12/13 (รอบก่อน 7/10) — ข้อเดิม 10 ข้อผ่าน 9/10
  (เหลือ not_spicy = ข้อ 2); fallback 5 ข้อเป็นเหตุผลเดิมของการตรวจคำตอบ (mentions-other-menu, too-long, mentions-excluded) ไม่ใช่ guard ใหม่

## 2026-10-24 (แก้ข้อค้นพบ ai-eval ข้อ 2: คำปฏิเสธท้ายวลี "กินเผ็ดไม่ได้")
- สาเหตุ: parser รู้จักคำปฏิเสธนำหน้าเท่านั้น — "ขอเมนูที่ไม่เผ็ด กินเผ็ดไม่ได้": "ไม่เผ็ด" → ห้ามเผ็ด แต่ "กินเผ็ดไม่ได้" คำว่า ไม่ คลุมแค่ "ได้"
  → "เผ็ด" กลายเป็นอยากได้เผ็ด → ข้อความเดียวทั้งขอและห้าม → กองว่าง ("ยังไม่พบเมนู")
- [ai-recommend-rules.yml + AiRecommendProperties] — negation-suffixes [ไม่ได้, ไม่ไหว, ไม่เป็น, ไม่ค่อยได้, ไม่ค่อยไหว] +
  negation-suffix-ends (ครับ นะ เลย แล้ว ขอ แนะนำ ช่วย …); negation-not-before ไม่ → [แพ้, ได้กิน, ได้ทาน, ได้ลอง]
- [ConditionParser] — รอบคำปฏิเสธท้ายวลีก่อน prefix: ท้ายวลีเท่านั้น, ย้อนไม่เกินต้นวลี/24 ตัวอักษร, ไม่มีคำให้ปฏิเสธข้างหน้า → ไม่ใช้
  ("ไม่ได้อยากกินหมู" ยังเป็น prefix เดิม); แยก excludeIn() ใช้ร่วมกับ prefix; ในข้อความเดียว ห้ามชนะขอ (prefs/incl)
- เทสต์: ConditionParserTest +3 (30/30) — กินเผ็ดไม่ได้/ไม่ไหวครับ/ไม่ค่อยได้, กินหมูไม่ได้ ขอเมนูไก่ (มี/ไม่มีเว้นวรรค), ไม่เผ็ด+กินเผ็ดไม่ได้,
  ไม่ได้กินหมูมานาน / ทำอาหารไม่เป็น / ไม่เป็นไร / ไม่ได้อยากกินหมู. ปิดรอบท้ายวลี + กฎห้ามชนะ → 2 เทสต์พฤติกรรมล้ม (จับได้จริง).
  backend ทั้งหมด 406/406, coverage gate ผ่าน, Checkstyle 0
- [tests/ai-eval] +2 ข้อ (กินหมูไม่ได้ ขอกับข้าว 2 เมนู, ไม่ได้กินกุ้งมานาน ขอเมนูกุ้ง) → Ollama ในเครื่อง 15/15 (llm 12/15, เฉลี่ย 4.1 วิ);
  รอบข้อ 1: 12/13, รอบแรก: 7/10. มังสวิรัติผ่านรอบนี้แบบบังเอิญ (ยังไม่มีกฎ — ข้อ 3)

## 2026-10-24 (แก้ข้อค้นพบ ai-eval ข้อ 3: กฎมังสวิรัติ / เจ)
- [ai-recommend-rules.yml diets + AiRecommendProperties.Diet] — vegetarian (words: มังสวิรัติ, ไม่กินเนื้อสัตว์ …) / jay (กินเจ, อาหารเจ, เมนูเจ,
  pattern "เจ" ยืนเดี่ยว — ไม่ใช่ ไข่เจียว/เจ๊) + includes; exclude-words / except / exclude-names; diet-few-menus 20 + diet-few-notice;
  diet-data-notice "ข้อมูลวัตถุดิบอาจไม่ครบ ผงปรุงรสหรือน้ำซุปบางยี่ห้อมีส่วนผสมจากสัตว์ ควรตรวจสอบอีกครั้ง" ทุกคำตอบที่มี diet
- เจ้าของตัดสิน (2026-10-24): มังสวิรัติกินไข่/นมได้ — ไข่เค็ม/ไข่เยี่ยวม้า (ไข่เป็ด) ได้ ย้ายไปห้ามในเจ; ไข่ปลา/ไข่กุ้ง/ไข่ปู ห้าม;
  เจห้ามผักฉุน; มังสวิรัติห้ามน้ำปลา/ซอสหอยนางรม; ไส้สัตว์เฉพาะคำ (ไส้แห้ง ไส้หมู ไส้ไก่ ไส้เป็ด ไส้อ่อน ไส้ตัน ไส้คอลลาเจน — ชื่อเมนูมี
  ไส้ทะลัก/ไส้แน่น/ยัดไส้ … except จะยาวไม่จบ); แมลง (รถด่วน หนอน ดักแด้ จิ้งหรีด ตั๊กแตน แมลง ไข่มด); ห้ามทั้งสองแบบ: พริกแกง (ข้อมูลใช้
  "พริกแกงเผ็ด" 17 สูตร vs "น้ำพริกแกง…" 4 → ใช้คำ พริกแกง, except พริกแกงเจ/น้ำพริกแกงเจ), ซอสยากิโซบะ, วิงซ์แซ่บ (ผงปรุงรสวิงซ์แซ่บ/ผงวิงซ์แซ่บ),
  ซอสเวอร์เชสเตอร์; ผงปรุงรส/น้ำซุป/ซุปก้อนไม่ระบุชนิด ไม่ห้าม (แจ้งแทน; ซุปก้อนรสไก่/หมู ยังตัดด้วยคำ ไก่/หมู); มันเทศไข่ = except ของเจ
- ปัญหาข้อมูล: "ขนมช่อม่วง" สูตรใน DB ไม่มีไส้เนื้อสัตว์ (สูตรดั้งเดิมใช้หมู/ไก่สับ) → ตัดด้วยชื่อเมนู (exclude-names); "ขนมไข่เต่า" (ทรงไข่เต่า ไม่มีไข่)
  ยังถูกตัดด้วยชื่อสำหรับเจ (รอเจ้าของตัดสินว่าจะยกเว้นชื่อนี้ไหม); พิซซ่าเปปเปอโรนี สูตรไม่มีเปปเปอโรนีในวัตถุดิบ → ตัดด้วยคำในชื่อเมนูสั้น
- [service/recipe/TextRule] — กฎคำ words/exact/except ใช้ร่วม AllergenMatcher (พฤติกรรมเดิม — AllergenMatcherTest ผ่าน) กับ diet ใน PoolBuilder;
  ตรวจชื่อเมนูสั้นและวัตถุดิบ ไม่ใช้ชื่อบทความ ("เนื้อละมุน" ในคำโปรย)
- [ConditionParser, Conditions.diets, PoolBuilder.violatesDiet + notices] — diet จากข้อความเต็ม สะสมตลอดบทสนทนา; ไม่ให้คะแนนเพิ่มกับ tag
  มังสวิรัติ/เจ (มี 6 เมนู + เกณฑ์ pool-min-score-ratio → กองจะเหลือแค่นั้น — เบี่ยงจากแผน รายงานเจ้าของแล้ว)
- จำนวนเมนู (DietDataTest → target/diet-report.txt พร้อมวัตถุดิบรายเมนู): dev (ไม่ซ่อนของหวาน) มังสวิรัติ 138 / เจ 54;
  production (ซ่อน ขนมขบเคี้ยว ของหวาน ค็อกเทล เครื่องดื่ม) มังสวิรัติ 40 / เจ 15 (เจส่วนใหญ่เครื่องเคียง/ของดอง → แจ้งเมนูมีน้อยบน production)
- เทสต์: ConditionParserTest +3 (33), DietDataTest ใหม่ 5 (กองไม่มีเนื้อสัตว์ตามรายการตรวจอิสระ, เจ ⊂ มังสวิรัติ, ชื่อบทความ, ไข่เค็ม/ไข่ปู,
  คำตัดสินของเจ้าของทุกข้อ, ข้อความแจ้งด้วยเมนูจำลอง), AiRecommendControllerTest +1 (ผ่านแชตจริง + history). ปิดการตรวจ diet → 3 เทสต์ล้ม.
  backend 415/415, coverage gate ผ่าน, Checkstyle 0
- [tests/ai-eval] +2 ข้อ (กินเจ ขออาหารเจ 2 เมนู, ไม่กินเนื้อสัตว์ ขอกับข้าว 2 เมนู) + except ของมังสวิรัติ → Ollama ในเครื่อง 17/17 (llm 15/17)

## 2026-10-24 (แก้ข้อค้นพบ ai-eval ข้อ 4: ภาษาอังกฤษ — แบบเล็กตามที่เจ้าของเลือก)
- [ai-recommend-rules.yml latin-notice + AiChatService.mostlyLatin + Conditions.broadFoodRequest] — อักษรละติน ≥ 3 ตัวและมากกว่าอักษรไทย 2 เท่า
  + กฎแปลงเงื่อนไขไม่ได้ → ขอกว้าง ๆ 1 เมนู + แจ้ง "ตอนนี้รองรับคำขอภาษาไทยเป็นหลัก ลองพิมพ์ภาษาไทยดูนะ" (เดิมโหมด fallback = นอกเรื่อง 0 เมนู).
  ไม่ได้ทำกฎภาษาอังกฤษเต็มรูป (ต้องเพิ่มคำทุกหมวด + ไวยากรณ์ปฏิเสธคนละแบบ — ข้ามตามที่ตกลง)
- เทสต์: MostlyLatinTest 2, AiRecommendControllerTest +1 (LLM ตอบ / LLM ล่ม → 1 เมนู + แจ้ง, ข้อความไทยไม่แจ้ง); ปิดการจัดการ → เทสต์ล้ม.
  backend 418/418, coverage gate ผ่าน, Checkstyle 0; ai-eval: english ตรวจ notice_contains (run.py รองรับ expect ใหม่)
- คะแนน ai-eval (Ollama qwen3.5:9b ในเครื่อง, dev compose):
  | รอบ | ผ่าน | llm | โหมด fallback (Ollama ปิด) |
  | ก่อนแก้ (10 ข้อ) | 7/10 | 8/10 | 6/10 |
  | ข้อ 1 (13 ข้อ) | 12/13 | 8/13 | - |
  | ข้อ 2 (15 ข้อ) | 15/15 | 12/15 | - |
  | ข้อ 3 (17 ข้อ) | 17/17 | 15/17 | - |
  | ข้อ 4 (17 ข้อ) | 17/17 | 15/17 | 17/17 |

## 2026-10-24 (แท็บหน้าแรก: เมนูต่างชาติในแท็บ "เมนูอาหารไทย" + เมนูที่ไม่เข้ากลุ่ม)
- พบ: แท็บหน้าแรกใช้ tag คนละชื่อกับป้าย — อาหารตามสั่ง = `อาหารตามสั่ง`, เมนูอาหารเย็น = `เมนูกับข้าว`, เมนูอาหารไทย = `เมนูผัด`
  (tag "เมนูอาหารไทย"/"เมนูอาหารเย็น" ไม่มีในข้อมูล) — ข้าวผัดกิมจิอยู่ในแท็บไทยเพราะเป็นเมนูผัดจริง; เมนูต่างชาติในแท็บไทย 14 (มี tag สัญชาติ 11)
- เจ้าของเลือก: ติด tag สัญชาติผ่าน override + แท็บไทยตัด tag อาหารเกาหลี/ญี่ปุ่น/ฝรั่ง/เม็กซิกัน (ไม่เอา tag เมนูผัดออก — แชต AI/ค้นหายังเจอ);
  ฟิวชันไทย 4 เมนูคงไว้ (ผัดขี้เมาสปาเก็ตตี้, พิซซ่ากะเพรา, ข้าวผัดอเมริกัน, ไก่น้ำแดง); เอา tag ออก: อาหารตามสั่ง 5 (สปาเก็ตตี้ซอสมะเขือเทศ,
  แกงกะหรี่ทงคัตสึ, เส้นก๋วยจั๊บ, ไข่ดาวน้ำ, ซุปหางวัว), เมนูกับข้าว 4 (ไข่คน, ไข่ดาวน้ำ, ไข่เค็ม, แคปหมู); ก้ำกึ่งคงไว้ทั้งหมด
- [backend RecipeRepository / RecipeQueryService / RecipeBrowseController] — GET /api/recipes?excludeTags=a,b (ตัดเมนูที่มี tag ใด tag หนึ่ง
  อ่าน tag หลังชั้นทับ); [frontend home.component] แท็บ thai ส่ง excludeTags
- [database/fixes/2026-10-24_home_tab_tags.sql] — 11 เมนู: ติด tag อาหารฝรั่ง (คาโบนาร่า), อาหารเม็กซิกัน (ทาโก้), อาหารจีน (หมี่ซั่วฮ่องกง —
  ไม่อยู่ในรายการตัด จึงยังแสดงในแท็บไทย) + เอา tag ออก 9 รายการ (ไข่ดาวน้ำ 2 tag); override + audit RECIPE_EDIT (admin_id NULL = script, เหตุผล);
  ตรวจชื่อเมนูก่อนแก้; ทดลอง ROLLBACK / -v apply=1; ทดสอบบน DB seed: รอบ 1 แก้ 11 + audit 11, รอบ 2 = 0 (รันซ้ำไม่ซ้ำ)
- DB ในเครื่อง: สำรอง database/backup/mealrec_before_home_tab_tags_20261024_2031.dump → ทดลอง 11 แถว (ROLLBACK, override ยัง 0) → รอเจ้าของอนุมัติ apply
- เทสต์: HomeTabTagsTest 3 (แท็บไทยไม่มีเมนูที่มี tag ต่างชาติ + ทาโก้ถูกตัดหลังติด tag ผ่าน override, เอา tag อาหารตามสั่งออกแล้ว
  ค้นหา /api/recipes?search + /api/recipes/search ยังเจอ, กองแชต AI "ขอเมนูผัด" ยังมีข้าวผัดกิมจิ); ปิด excludeTags → เทสต์ล้ม.
  backend 421/421, coverage gate ผ่าน, Checkstyle 0; frontend lint 0 error, ng test 11/11, build ผ่าน

## 2026-10-24 (apply แท็บหน้าแรกกับ DB ในเครื่อง + รูป hero ใหม่ของเจ้าของ)
- [DB ในเครื่อง] database/fixes/2026-10-24_home_tab_tags.sql -v apply=1 (เจ้าของอนุมัติ): override 11 + audit 11 (script); รันซ้ำ = 0
  (สำรองก่อนทดลอง: database/backup/mealrec_before_home_tab_tags_20261024_2031.dump); ผัดหมี่ซั่วฮ่องกงอยู่ในแท็บไทยต่อ (เจ้าของตัดสิน)
- [frontend/public/images/main/bg.webp] — รูปใหม่ของเจ้าของ (bg.png 341×179 RGBA ใช้ความโปร่งใส) → WebP quality 85 ขนาดเดิม 16.5 KB
  (จาก 105 KB); home.component.html อ้าง bg.webp เหมือนเดิม; ต้นฉบับ images_originals/main/bg.png (ไม่เข้า git) — ต้นฉบับเดิม
  1914×901 เปลี่ยนชื่อเป็น bg_2026-10-10.png (ไม่ทับ). รูปใหม่เล็กกว่าเดิม (1914×901) → ภาพ hero กว้าง 60% ของจออาจถูกขยายจนไม่คม
- [frontend/src/app/pages/homes/history/history.component.html] — ข้อความหน้าประวัติตอนไม่ login (เจ้าของแก้)

## 2026-10-24 (hero หน้าแรก: รูปไม่ถูกครอป + หัวข้อ/คำโปรยบนมือถือ)
- [frontend/public/images/main/bg.webp] — รูปใหม่ของเจ้าของ bg.png (880×480 RGBA พื้นใส — เล็กกว่า 1600px ที่ตั้งใจ; ตัวชามอยู่ช่วง
  x125–755 y80–399 ขอบใส ~28% ซ้ายขวา) → WebP q85 คงความโปร่งใส 44.5 KB (จาก 452 KB); ต้นฉบับ images_originals/main/bg.png,
  ต้นฉบับก่อนหน้าเปลี่ยนชื่อเป็น bg_2026-10-24_341px.png (ไม่ทับ)
- [home.component.css] — .hero-img object-fit: contain + center ทุกขนาด (เดิม cover ครอป); มือถือ ≤ 767.98px: hero สูงตามเนื้อหา รูปกว้างเต็ม
  (≤ 480px, height auto), หัวข้อ/คำโปรยอยู่ใต้รูป (ห่าง 16px) ไม่ทับรูป; คำโปรย padding 16px + text-wrap: balance; หัวข้อสีเดิม #A9C6F0
  (contrast 6.44:1 บน #6E1E1E, คำโปรยขาว 11.25:1); จอ ≥ 768px layout เดิม (ข้อความทับขอบล่างกล่องรูป) เปลี่ยนแค่ไม่ครอป
- ตรวจ (Playwright 360/390/768/1024/1440, tests/e2e/shots/hero/ — .gitignore): ก่อน = ครอปทุกขนาด, มือถือหัวข้อทับรูป, คำโปรยชิดขอบ 0px;
  หลัง = ไม่ครอปทุกขนาด, มือถือหัวข้อต่ำกว่ารูป 16px, คำโปรยห่างขอบ 16px. จอใหญ่ตัวชามดูเล็กลงเพราะขอบใสในรูป.
  build ผ่าน (home.component.css เกิน budget 4kB อยู่แล้วก่อนแก้ — ตอนนี้ 4.28kB เตือน ไม่ error)
- [frontend/public/images/main/bg.webp] — ตัดขอบโปร่งใสจากต้นฉบับ images_originals/main/bg.png: เนื้อหา (alpha) 630×319 ที่ (125,80)–(755,399)
  + ขอบ 4% (25/13 px) → 680×345 WebP q85 คงความโปร่งใส 46.5 KB; เนื้อหากว้าง 93% ของรูป (เดิม 72%) → ชามใหญ่ขึ้นทุกขนาดจอ ไม่ถูกตัด
  (Playwright 390 / 1440: ไม่ครอป, มือถือหัวข้อยังอยู่ใต้รูป, คำโปรยห่างขอบ 16px; tests/e2e/shots/hero/compare_trim.png)

## 2026-10-24
- [frontend/src/app/pages/homes/home/home.component.css] — hero หน้าแรกเรียง รูป → หัวข้อ → คำโปรย ทุกขนาดจอ (หัวข้อไม่ทับภาพวาดอีก):
  รูป max 640px กว้าง / 40vh สูง กึ่งกลาง, object-fit contain (ไม่ครอปทุกขนาด); ระยะภาพวาด→หัวข้อ 7–9px, หัวข้อ→คำโปรย 8px
  (≥768 ชดเชยขอบใสของรูปด้วย margin-top -4px). วัดด้วย Playwright 7 ขนาด (360×740 … 1920×1080): ไม่ครอป, หัวข้อไม่ทับภาพวาด,
  การ์ดทั้ง 2 ใบเห็นอย่างน้อยครึ่งใบในจอแรกทุกขนาด (1280×720: การ์ดเริ่ม y=494, 1366×768: y=514). ภาพก่อน/หลังใน tests/e2e/shots/hero2/ (ไม่เข้า git)
- [frontend/src/app/shared/auth-layout (+ auth-form.css)] — หน้า Login / Register บนมือถือ (≤ 767px) ตาม mockup: แถบบนครีม 64px (โลโก้วงกลม
  images/main/logo.png + ปุ่ม X, fixed) → แบนเนอร์รูปอาหาร clean.jpg เต็มกว้าง 25dvh (จอเตี้ย < 780px = 20dvh) object cover ไม่มีกรอบ Smart Pick
  → ฟอร์มพื้นแดงไม่ min-height ทั้งจอ (ไม่มีพื้นที่ว่างท้ายหน้า; Register เลื่อนได้ ท้ายหน้าเหลือ 24px). ปุ่มหลักบนมือถือ margin-top 28px
  (เฉพาะใน app-auth-layout — pop-up ไม่เปลี่ยน). Login พอดีจอ 390×844 และ 360×740; ช่องกรอก 56px, ตัวอักษร ≥ 14px ตามเดิม.
  768 / 1440 ภาพก่อน-หลังตรงกันทุกพิกเซล. ui_test3 48/48, ui_close 20/20, ng test, lint (0 error), ng build ผ่าน
- [frontend/src/styles.css + 47 ไฟล์ CSS/TS ใน src/app] — สีแดงหลักของทั้งเว็บเป็นตัวแปรเดียว --color-primary #6E1E1E
  (+ -hover #842424, -active #541717, -soft #F9ECEC, -accent #A13636, -rgb สำหรับ rgba) แทนเฉดเดิม 10 ค่า
  (#6E1E1E, #6B1C1C, #7A1D1D, #8B1A1A, #8B0F0F, #930400, #8A1F1F, #7A1414, #5E0F0F, แอดมิน #6f1e20) + hover/เข้ม (#A01515, #7a0300, #8c2a2e, #670300, #4f1216)
  + เงา rgba ของเฉดเหล่านั้น; ตัวแปรเดิมในไฟล์ (--maroon*, --adm-red-*) ชี้มาที่ตัวแปรกลาง. สีสถานะแยก: --color-danger #C62828,
  --color-danger-text #9B2C2C, --color-danger-bg #FDE8E6 (ค่าเดิม); สีสถานะอื่น (#b3261e แอดมิน, #A12A2A/#D64545 ผลไม่ดี, #A3262E แนวโน้มลง,
  #B42318 วัตถุดิบที่แพ้, จุดหมู่อาหาร #7A0F1F, ระดับ IMPROVE) และโทนหมึกเข้ม #3a0c0c / #2B1616 ไม่เปลี่ยน. ไม่แตะไฟล์รูป/โลโก้; อีเมล OTP เป็นข้อความล้วน.
  contrast (Playwright 15 หน้า × 390/1440, ข้อความที่ตัวอักษรหรือพื้นเป็นโทนแดง): ต่ำสุด 6.44:1 (หัวข้อฟ้าบนแดง), ไม่มีคู่ไหนต่ำกว่า 4.5.
  analysis-review.component.css เกิน budget error 8kB หลังใช้ var() → แยกส่วน "แก้รายการมื้อ" เป็น analysis-review-edit.css.
  เทสต์ที่ตรวจค่าสี: ui_email_change (pop-up ลืมรหัสผ่าน rgb(110, 30, 30)), ui_admin (แถบด้านข้าง 110,30,30 → 84,23,23).
  ผ่าน: ng build, ng test, lint 0 error, ui_test3 48/48, ui_close 20/20, ui_email_change 47/47, ui_random 47/47, ui_admin 150/150,
  ui_review_edit 36/36, ui_analysis 68/68
- [shared/food-preference-dialog (+ food-preference-mobile.css)] — pop-up ความชอบบนมือถือ (≤ 767px): ขอบรอบ 16px เห็นพื้นหลังจาง, แบนเนอร์แถวเดียว
  96px (ขั้น 2 = 64px), การ์ด 3 คอลัมน์ ไอคอน 36px, ปุ่ม ✕ พื้นขาวทึบ 36px. 390×844: ขั้น 1 สูง 543px / ขั้น 2 517px ไม่ต้องเลื่อน (เดิมขั้น 1 สูง 950px);
  จอเตี้ย (360×560) เนื้อหาเลื่อนในตัว pop-up ปุ่มล่าง sticky (ปุ่มที่กดไม่ได้ใช้สีจางแทน opacity เพื่อให้เงาบังเนื้อหาทึบ). 1440 ไม่เปลี่ยน
- [pages/recommend/random-mode (+ random-spin.css)] — หน้าสุ่มเมนู: มือถือหลังสุ่มเห็นจาน + ชื่อเมนู + ถูกใจ/สุ่มใหม่ในจอเดียว (390×844 และ 360×740;
  จาน clamp(150px, 25vh, 210px), ป้าย/ระยะเล็กลง, คำอธิบาย 2 บรรทัด). กดสุ่มตอนจานนอกจอ → เลื่อนให้จานอยู่กลางจอ; หลังเผยผลเลื่อนให้ปุ่มอยู่ในจอ.
  Animation สล็อตแมชชีน: รูปจากชุดแบนเนอร์ (เมนูที่แนะนำได้ ไม่มีอาหารที่แพ้, preload) สลับทุก 70ms ≥ 1.4 วิ แล้วชะลอ; จานหมุน 0.8°/ms
  แล้ว ease-out ไปหยุดตั้งตรงที่รอบเต็ม (เวลารวม ~2.3–3.2 วิ), จานเด้งตอนหยุด, การ์ดผลไล่ปรากฏ, confetti 26 ชิ้น 1.3 วิ.
  prefers-reduced-motion: ไม่หมุน/เด้ง/confetti แสดงผลทันที (เลื่อนจอทันทีให้เห็นจาน + ปุ่ม). ui_random ตรวจคอลัมน์มือถือ 2 → 3.
  ผ่าน: ui_random 47/47, ui_pref_allergy 35/35, ui_spin2 42/42, ui_guest429, ng test, lint 0 error, ng build

## 2026-10-25
- [docs/images-needed.md] — ตรวจรูปทุกไฟล์ที่หน้าเว็บอ้างถึง (HTML/TS/CSS/index.html + path ที่สร้างจากโค้ด; ไม่นับ Cloudinary) เทียบกับ frontend/public:
  ขาด 5 (images/preferences/spicy|sour|sweet|salty.png → emoji, banner.jpg → ภาพปะติด food-types), ไม่มีใครใช้ 0, มีแล้ว 46;
  ตารางแยกตามหน้า + ของที่แสดงแทนเมื่อขาด + ขนาด/พื้นใส/นามสกุลที่แนะนำ. ยังไม่แก้โค้ด/ไฟล์รูป
- [frontend/public/images/preferences/*.webp, food-preference.service.ts, shared/food-preference-dialog] — รูป pop-up ความชอบที่เจ้าของวาง:
  รสชาติ 4 รูป ครอปจัตุรัสกลางภาพ 128×128 WebP (2–5 KB), banner 1120×520 WebP (148 KB); ต้นฉบับ JPG ย้ายไป frontend/images_originals/preferences/.
  path ในโค้ดชี้ .webp; โหลดไม่ได้ → emoji / ภาพต่อกันเหมือนเดิม (ตรวจโดยตอบ 404 ทุกไฟล์ใน images/preferences). ภาพต่อกันเหลือ 5 รูปแถวเดียว
  (มือถือ 3) → images/food-types/single.jpg ไม่มีใครใช้ ย้ายไป images_originals/food-types/ (+ สำเนาก่อน re-encode จาก git b296bf1).
  เปิด pop-up ทั้ง 2 ขั้นที่ 390 / 1440: ไม่มี HTTP ≥ 400 / console error. docs/images-needed.md อัปเดต (ขาด 0, ไม่มีใครใช้ 0, มี 50)
- [random-mode.component.html, profile-dashboard.component.html] — ข้อความที่อ้างข้อมูลที่ระบบไม่มี: กล่อง "สุขภาพดี: ปริมาณแคลอรี่ที่เหมาะสม" →
  "ปลอดภัยสำหรับคุณ: ไม่แนะนำเมนูที่มีอาหารที่คุณแพ้" (ไอคอนโล่); หัวข้อ Dashboard "ปริมาณสารอาหารที่ได้รับ…" → "สัดส่วนหมู่อาหารที่ได้รับ…"
  (ตัวเลขคือ % มื้อที่มีหมู่นั้น). ค้นทั้งเว็บแล้ว: ช่อง calories / nutrition ทุกจุด backend ส่ง null → ซ่อน; แชต AI กันคำอ้างแคลอรี่/สารอาหารอยู่แล้ว;
  "ขาดสารอาหารในหมวด…" และ "โภชนาการเบื้องต้น" อิงหมู่อาหารจริง — คงไว้. ui_dashboard_data / ui_trends ปรับข้อความหัวข้อ.
  ผ่าน: ui_random 47/47, ui_pref_allergy 35/35, ui_spin2 42/42, ui_dashboard_data 31/31, ui_trends 24/24, ui_non_meal 18/18, ng test, lint 0 error, ng build
- [shared/food-preference-dialog/food-preference-mobile.css] — pop-up ความชอบบนมือถือ: แบนเนอร์สูง clamp(88px, 17dvh, 140px) ทั้งขั้น 1 และ 2
  (เดิม 96 / 64): 390×844 = 140px (pop-up 587 / 593px ไม่ต้องเลื่อน), 360×640 = 109px (573 / 608px ไม่ต้องเลื่อน), 360×560 = 95px เนื้อหาเลื่อนในตัว
  ปุ่มล่าง sticky ตามเดิม. 1440 ภาพก่อน-หลังตรงกันทุกพิกเซล. ui_pref_allergy 35/35, ui_random 47/47, ng build ผ่าน
- [pages/homes/analysis (+ analysis-mobile.css)] — หน้า /analysis บนมือถือ (≤ 767px) ตาม mockup: รูป 5 หมู่ 2 แถว (บน 3, ล่าง 2 กึ่งกลาง; 101px
  ที่ 390 — เดิม 5 รูปแถวเดียว 67px), หัวข้อ/คำโปรย/ปุ่มระยะใหม่, การ์ดคะแนนเป็นแถวเดียว (วงแหวน | เส้นคั่น | หน้ายิ้ม + ระดับ + ผลต่าง — สูง 139px
  เดิมเรียงลง 249px; สี/ระดับจาก analysis-rules.yml ตามเดิม), ยังไม่มีผล → ไอคอน + "ยังไม่มีผลการวิเคราะห์" + คำแนะนำกดเริ่มต้นตรวจสอบ
  (ไอคอน/คำแนะนำแสดงเฉพาะมือถือ), การ์ดมื้อที่บันทึกกว้าง 250px กึ่งกลาง. guest เหมือนเดิม (ภาพเท่ากันทุกพิกเซล), 1440 เหมือนเดิม
  (ต่างเฉพาะชื่อผู้ใช้ทดสอบใน navbar). ui_analysis 68/68, ng test, lint 0 error, ng build ผ่าน
- [pages/analysis/review/analysis-dialog (+ analysis-dialog-mobile.css)] — pop-up กรอกข้อมูลก่อนวิเคราะห์บนมือถือ (≤ 767px) กะทัดรัดแบบ pop-up ความชอบ:
  ขอบรอบ 16px, แบนเนอร์ clamp(72px, 12dvh, 100px) คงที่ด้านบน, เนื้อหาเลื่อนในตัว pop-up + ปุ่มล่าง sticky. ขั้น 1: น้ำหนัก | ส่วนสูง แถวเดียว
  (หน่วยย่อ กก./ซม. บนมือถือ), อายุ/เพศแถวละช่อง, ซ่อนคำอธิบายรอง, ปุ่มเพศแนวนอนสูง 44px, คำโปรยฉบับสั้น 2 วลี (ตัดบรรทัดระหว่างวลีเท่านั้น
  — ช่องว่างระหว่าง span ใช้ &ngsp; เพราะ Angular ตัด whitespace ระหว่าง element). ขั้น 2: การ์ดคำถามแน่นขึ้น, ตัวเลือกสูง 34px + พื้นที่กด 44px (::after).
  390×844: ขั้น 1 สูง 562 / ขั้น 2 779 ไม่ต้องเลื่อน (เดิม 828 + เลื่อน, ปุ่มล่างอยู่นอกจอ); 360×640 ขั้น 2 เลื่อนในตัว ปุ่มติดล่าง.
  ปุ่ม "เริ่มทำงาน" → "เริ่มวิเคราะห์" ทุกขนาดจอ. 1440 เหมือนเดิม (ต่างเฉพาะข้อความปุ่ม + anti-alias ≤ 40/255 ตรงคำโปรยขั้น 2).
  ui_analysis ปรับข้อตรวจความกว้าง pop-up 390 (≥ 370 → ขอบ 16px = 358) — ผ่าน 68/68, ui_review_edit 36/36, ng test, lint 0 error, ng build
- [ai-chat (frontend) + AiAnswerWriter / ConditionParser / PoolBuilder / Conditions / ai-recommend-rules.yml] — แชต AI 3 เรื่อง:
  1) ช่องพิมพ์ไม่ติดขอบล่าง: สาเหตุ .page มี overflow-x:hidden (กลายเป็น scroll container → sticky อิง .page ที่ไม่เลื่อน) → overflow-x:clip;
     bottom = 12px + env(safe-area-inset-bottom) + --kb (ความสูงคีย์บอร์ดจาก visualViewport), thread เว้นท้ายเท่ากัน. แชตยาวเลื่อนขึ้นบนสุด:
     เดิมช่องพิมพ์อยู่ y=1878 (นอกจอ) → ตอนนี้ 764–836 / 844. ส่งแล้วเลื่อนไปข้อความล่าสุด + คืนตำแหน่ง scroll ทำงานเหมือนเดิม
  2) "รับรองว่าแซ่บสุดๆ ตามที่อยากได้แน่นอน" ทุกคำตอบ: ไม่ได้มาจาก template — LLM ลอกจากคำตอบก่อนหน้าที่อยู่ใน "ข้อความก่อนหน้า" ของ prompt →
     กติกา NO_REPEAT_RULE ใน prompt ทั้งสองโหมด + dropRepeatedEnding ตัดท้ายที่ซ้ำกับคำตอบก่อนหน้า (≥ 12 ตัวอักษร, เหลือ ≥ 20) ก่อนเติมข้อความแจ้ง
  3) "ขอเมนูแกง แซ่บๆ เผ็ดสุดๆ" ได้ต้มเล้ง/ต้มกระดูกหมู: สาเหตุ "แกง" แปลงเป็นความชอบ soup_curry (ต้ม/แกง/ซุป) และต้มเล้งติด tag เมนูแกงด้วย →
     preference-subtypes (curry): คัดจากชื่อเมนูที่เป็นแกงก่อน ไม่มีที่ตรง → ต้ม + แจ้ง. Conditions เพิ่ม subtypes (token เก่า → ว่าง)
  เทสต์: CurrySubtypeTest, CurryRequestDataTest (ข้อมูลจริง), AiAnswerWriterTest +3; HomeTabTagsTest รองรับ DB ที่รันไฟล์แก้ tag แล้ว;
  ui_ai_chat +3 ข้อ (แกง / ช่องพิมพ์ในจอ) และปรับข้อคืนตำแหน่ง scroll ให้ปุ่มที่กดไม่อยู่ใต้ช่องพิมพ์ — 63/63; mvn verify 430 ผ่าน, ng build/test/lint ผ่าน
- [pages/profile/profile-layout, account] — หน้าโปรไฟล์/Dashboard: (1) มือถือ ≤ 767px แท็บแถวเดียวเลื่อนแนวนอน (เดิม 2×2) — แถบยืดถึงขอบจอ แท็บกว้างตามข้อความ
  จึงเห็นแท็บถัดไปโผล่ที่ขอบ, ไม่มี scrollbar, แท็บที่เลือกเส้นใต้ + ตัวหนา และเลื่อนให้อยู่ในจอเสมอ (revealActiveTab เดิม), สูง 46px.
  (2) "ออกจากระบบ" ไม่เป็นแท็บแล้วทุกขนาดจอ → ปุ่มเล็ก .logout-btn ในแถบชื่อ (มือถือ/แท็บเล็ตมุมขวา 44px, จอกว้างใต้ชื่อ) — ยืนยันผ่าน LogoutService เดิม.
  (3) ไอคอนช่องเพศตามค่า: หญิง ♀ / ชาย ♂ / อื่นๆ หรือไม่ระบุ = รูปคน (ทั้งโหมดดูและฟอร์มแก้ไข). ui_dashboard ปรับข้อตรวจเมนู (3 แท็บ + ปุ่มแยก)
  และข้อ 390 (แถวเดียว เลื่อนได้ เห็นแท็บถัดไป ไม่มี scrollbar ≥ 44px); ui_profile / ui_usermenu ใช้ .logout-btn. ui_profile 45/45, ui_dashboard 13/13,
  ui_usermenu 27/27, ng test, lint 0 error, ng build ผ่าน
- [pages/profile/account (html/ts, account-edit.css, account.component.css)] — โหมดแก้ไขข้อมูลส่วนตัว: ทุกช่องข้อความชิดซ้าย (เดิมกึ่งกลาง), หน่วย/ตัวนับอยู่ขวาในช่อง;
  อีเมลเป็นช่องอ่านอย่างเดียวกว้างเท่าช่องอื่น + ปุ่มเล็ก "เปลี่ยน"/"เพิ่ม" ในช่อง (aria-label เต็ม) และตัดบรรทัดได้หลัง @ (<wbr>);
  เพศเป็นปุ่มเลือก 4 ปุ่ม หญิง/ชาย/อื่นๆ/ไม่ระบุ แบ่งเท่ากัน 46px (เดิม radio + ลิงก์ไม่ระบุ; จอกว้างป้ายแคบลงให้ปุ่มมีที่, ≤ 379px ซ่อนไอคอน).
  ปุ่ม "ยกเลิก" + "บันทึก" ท้ายฟอร์มแทนปุ่มมุมขวาที่เปลี่ยนข้อความ — บันทึกกดไม่ได้จนกว่าจะแก้/มี error, ยกเลิกตอนแก้ค้างถามทิ้งเหมือน Esc,
  มือถือ ≤ 767px ติดด้านล่างจอขณะแก้ไข (.card overflow:hidden → clip ให้ sticky ทำงาน). ไอคอนเพศตามค่า (งานก่อนหน้า) ใช้ในปุ่มด้วย.
  เทสต์ปรับจาก .state-btn → .form-save/.form-cancel, radio → .gender-opt, ข้อความปุ่มอีเมล → aria-label; ui_profile +2 ข้อ (ยกเลิกถามทิ้ง, ปุ่มติดล่างที่ 390).
  ui_profile 47/47, ui_allergy 16/16, ui_email_change 47/47, ui_bmi 13/13, ng test, lint 0 error, ng build ผ่าน (account-edit.css 4.37kB เกิน 4kB เตือน)
- [forgot-password-dialog, change-password-dialog, change-email-dialog (+ steps), styles.css] — pop-up OTP ทั้งระบบดีไซน์เดียว (ตาม mockup):
  การ์ดครีม มุมโค้ง 16px เงาเบา กว้าง 680px (จอคอม), มือถือขอบ 16px สูงพอดีเนื้อหา (เดิมลืมรหัสผ่านพื้นแดงสูงเต็มจอ); ✕ วงกลมแดง; หัวข้อแดงชิดซ้าย
  + คำอธิบายเล็ก; ป้ายเหนือช่อง ช่องกรอบโค้ง 10px; ปุ่มหลักสีแดง (--color-primary) เต็มกว้าง 50px (เดิมโปรไฟล์ปุ่มน้ำเงินเข้ม); ตัวบอกขั้น/ปุ่มย้อนกลับเล็ก ชิดซ้าย.
  ค่ากลาง --dialog-* ใน styles.css ใช้ร่วมกัน 3 component (logic เดิมไม่แตะ — ไม่รวมเป็น component เดียว), ธีม light-blue ของลืมรหัสผ่านลบแล้ว (ดีไซน์เดียว),
  ช่อง OTP ใช้แบบ light ทุกที่. ลืมรหัสผ่าน: ป้าย "ที่อยู่อีเมล" / "รหัสยืนยัน", placeholder "ใส่รหัสผ่าน" / "ใส่รหัสผ่านอีกครั้ง". contrast: ข้อความรอง 5.7:1,
  placeholder 4.8:1, ปุ่ม 11:1. เทสต์: ui_email_change / ui_password_otp ปรับข้อตรวจ (การ์ดครีม ปุ่มแดง ขอบ 16px แทน "เกือบเต็มจอ");
  ui_test3 / ui_random ยังกด "ออกจากระบบ" แบบแท็บเดิม → .logout-btn (หลงจากงานแท็บโปรไฟล์).
  ui_test3 48/48, ui_email_change 47/47, ui_profile 47/47, ui_close 20/20, ui_password_otp 33/33, ui_random 47/47, ng test, lint 0 error, ng build ผ่าน
- [change-password-dialog / change-email-dialog (+ steps) CSS, forgot-password-dialog] — เจ้าของสั่งคืนหน้าตาเดิมของ pop-up เปลี่ยนรหัสผ่าน
  และเปลี่ยนอีเมลในหน้าโปรไฟล์ (ก่อน 86b8f6d: พื้นขาว/ฟ้าอ่อน ปุ่มน้ำเงินเข้ม หัวข้อน้ำเงิน) — CSS 3 ไฟล์คืนจาก 86b8f6d^ ตรงตัว.
  pop-up ลืมรหัสผ่านใช้ร่วม 2 ที่: หน้า Login คงแบบใหม่ (selector ขึ้นต้น .fp-v2 = class ของ backdrop เมื่อไม่ใช่ธีม light-blue),
  ธีม light-blue ("ลืมรหัสผ่าน?" ใน pop-up เปลี่ยนอีเมล) คืนแบบเดิม — light-base.css (CSS เดิมของ component ที่ selector ขึ้นต้น
  .fp-backdrop.theme-light-blue) + light.css (ไฟล์เดิม) และข้อความเดิม (ป้าย "อีเมล", ขึ้นบรรทัด, ไม่มีป้ายรหัสยืนยัน/placeholder) เฉพาะธีมนั้น.
  เทียบกับโค้ดก่อน 86b8f6d (git worktree เสิร์ฟพอร์ต 4320) ที่ 390/1440: กล่อง สีพื้น สีปุ่ม สีหัวข้อ ตรงกันทุก pop-up ในหน้าโปรไฟล์ — ภาพต่างเฉพาะ
  บรรทัดอีเมล/ชื่อผู้ใช้ทดสอบ. ui_email_change / ui_password_otp คืนข้อตรวจความกว้างเดิม. ui_email_change 47/47, ui_profile 47/47,
  ui_password_otp 33/33, ui_test3 48/48, ng test, lint 0 error, ng build ผ่าน
- [styles.css + 16 backdrop/scrim + navbar] — พื้นหลังด้านหลัง pop-up ทุกตัวเปลี่ยนจากเทาดำ (rgba(20–30,…,.4–.66)) เป็นครีมโปร่งแสง + เบลอ:
  ตัวแปร --overlay-bg (ค่าเริ่มต้น rgba(255,250,240,.85) = fallback; @supports backdrop-filter → .6) + --overlay-blur 4px ใน styles.css ที่เดียว.
  ครอบคลุม: ความชอบ, วิเคราะห์ (กรอกข้อมูล), เพิ่มเมนู, ลืมรหัสผ่าน (หน้า Login + ธีม light-blue), เปลี่ยนรหัสผ่าน, เปลี่ยนอีเมล, กล่องยืนยัน (confirm-dialog),
  pop-up เล็ก (ถูกใจ guest ในหน้าเมนู/สุ่ม/แชต AI), กล่องเปรียบเทียบสินค้า (sheet มือถือ), แอดมิน (drawer มือถือ, แผงแก้ไขเมนู, modal ผู้ใช้);
  เมนู ☰ มือถือเดิมไม่มีพื้นหลัง → เพิ่ม .nav-scrim ตกแต่งอย่างเดียว (pointer-events:none — คลิกนอกแผงปิดเหมือนเดิม).
  pop-up ให้เด่น: --popup-ring (ขอบบางสีแดงจาง) ต่อท้ายเงาเดิมของ pop-up ที่ไม่มีขอบ; การ์ดครีมหน้า Login เงาชัดขึ้น. วัดด้วย Playwright เทียบ commit ก่อนหน้า
  (worktree พอร์ต 4320) ที่ 390/1440: ทุกตัว rgba(255, 250, 240, 0.6) + blur(4px). ui_random +1 ข้อ (สี/เบลอพื้นหลัง). ผ่าน: ui_random 48/48,
  ui_pref_allergy 35/35, ui_test3 48/48, ui_close 20/20, ui_profile 47/47, ui_password_otp 33/33, ui_email_change 47/47, ui_analysis 68/68,
  ui_review_edit 36/36, ui_usermenu 27/27, ui_navbar_mobile 48/48, ui_menu_shop 113/113, ui_admin 150/150, ng test, lint 0 error, ng build
- [styles.css + backdrop ทุกตัว, navbar] — เจ้าของไม่ชอบพื้นครีมเบลอ → พื้นหลัง pop-up ใส: --overlay-bg transparent, --overlay-blur none
  (ใช้เป็นค่า backdrop-filter ตรง ๆ), ลบ fallback .85 (@supports). backdrop ยังเป็นชั้นเต็มจอรับคลิก → กดพื้นหลังปิด / Esc เหมือนเดิม.
  pop-up เด่นด้วย --popup-shadow (0 12px 40px rgba(0,0,0,.25) + ขอบแดงจาง --popup-ring) — ความชอบ วิเคราะห์ เพิ่มเมนู กล่องยืนยัน pop-up เล็ก
  modal แอดมิน การ์ดลืมรหัสผ่านหน้า Login (แผงแอดมินด้านข้างเงาซ้าย -12px 0 40px .25 + ขอบ); เปลี่ยนรหัสผ่าน/อีเมลคงหน้าตาเดิม (มีขอบอยู่แล้ว).
  .nav-scrim ของเมนู ☰ ลบ (ใสแล้วไม่มีประโยชน์ — navbar กลับเหมือนก่อน 8cf36f4). ui_random ข้อพื้นหลัง → rgba(0, 0, 0, 0) + none.
  ผ่าน: ui_random 48/48, ui_test3 48/48, ui_close 20/20, ui_pref_allergy 35/35, ui_profile 47/47, ui_password_otp 33/33, ui_analysis 68/68,
  ui_usermenu 27/27, ui_navbar_mobile 48/48, ui_menu_shop 113/113, ng test, lint 0 error, ng build
- [shared/allergy-picker/allergy-picker.component.html] — commit การจัดรูปแบบของเจ้าของ (ย่อหน้า/ตัดบรรทัดอย่างเดียว ไม่เปลี่ยน markup/ข้อความ —
  ข้อความหมายเหตุที่ตัดบรรทัดยังแสดงเป็นช่องว่างเดียว). ng build ผ่าน, lint 0 error
- [frontend/scripts/check-breakpoints.mjs, account-edit.css, styles.css, docs/AGENTS.md] — CI ล้มที่ `check:breakpoints` (Deploy ไม่ทำงาน):
  min-width:768px (home.component.css) / 1024px (account-edit.css) = ขอบเดียวกับชุดกลางจากอีกด้าน → สคริปต์ยอมรับ min-width ที่ได้จาก --bp-* (480/768/1024/1200px;
  767.98 → 768) แทนการเขียน CSS ใหม่; max-width:379.98px (ซ่อนไอคอนในปุ่มเพศ) → 479.98px. capture เทียบด้วย Playwright (360/375/390/414/430/479/480):
  360–375 เหมือนเดิม (ไอคอนซ่อนอยู่แล้ว), 380–479 ไอคอนหาย — ปุ่มขนาดเดิม 46px ข้อความไม่ล้น ไม่มี scroll แนวนอน. AGENTS.md เพิ่มกติกาข้อ 4.10
  (ก่อน push main ต้องรันทุกขั้นที่ CI รันในเครื่อง) + คำสั่ง CI ฝั่ง frontend ในหัวข้อ 5. mealrec-postgres ถูกลบอีกครั้ง → `docker compose up -d postgres`
  บน volume เดิม (ข้อมูลครบ: recipe 711, users 37). ผ่าน: lint 0 error, check:breakpoints (119 ใน 118 ไฟล์), ng build --configuration production,
  ng test + coverage, mvn verify 430 เทสต์ + JaCoCo + Checkstyle 0, scraper unittest 86 (ไม่ได้รัน: docker build, LLM none smoke)
- [VPS production — database/fixes/2026-10-24_home_tab_tags.sql] — รันบน VPS ตาม deploy/README.md (เจ้าของอนุมัติ 2026-10-25):
  สำรอง ~/backups/mealrec_20261025_072937.dump (2.0M) → ทดลอง (ROLLBACK): 11 เมนูตรงชื่อทั้งหมด, สร้าง override ใหม่ 11 + audit 11 → apply=1 COMMIT
  → docker compose restart backend (healthy, health 200, ไม่มี ERROR ใน log). ตรวจเว็บจริง: GET /api/recipes ด้วยพารามิเตอร์ของแท็บ "เมนูอาหารไทย"
  ครบ 115 รายการไม่มีข้าวผัดกิมจิ (ไม่ใส่ excludeTags มี — ตัดด้วย tag อาหารเกาหลี). admin_audit_log: 11 แถว RECIPE_EDIT/RECIPE admin_id NULL
  (หน้า /admin/audit แสดงเป็น "สคริปต์ของระบบ" — LEFT JOIN users; ไม่ได้เปิดหน้าเว็บเพราะไม่มีบัญชีแอดมิน production)
- [docs/testing/manual-test-cases.xlsx + build_manual_test_cases.py] — ตรวจกรณีทดสอบ manual กับหน้าตาใหม่ (แท็บโปรไฟล์, ปุ่มออกจากระบบ,
  ฟอร์มแก้ไขโปรไฟล์, pop-up ลืมรหัสผ่าน, พื้นหลัง pop-up, หน้าวิเคราะห์มือถือ, แชต AI) แล้วแก้เฉพาะ "ขั้นตอน" / "ผลที่คาดหวัง" 13 ข้อ:
  FPW-01 (ช่อง ที่อยู่อีเมล / ส่งรหัสผ่าน), PRO-02 / ALG-01 / ALG-02 (บันทึกท้ายฟอร์ม แทนปุ่มมุมขวา, ปุ่มเพศ 4 ปุ่ม), PRO-07 / PRO-08 (ปุ่ม "เปลี่ยน"
  ในช่องอีเมลโหมดแก้ไข), ANA-02 / 05 / 06 / 07 (เริ่มต้นตรวจสอบ → วิเคราะห์พฤติกรรม → pop-up 2 ขั้น → "เริ่มวิเคราะห์" แทน "เริ่มทำงาน");
  ไม่ตรงมาก่อนรอบนี้: PRO-01 / PRO-02 ("ชื่อที่แสดง" ไม่มีในหน้า), PRO-06 (pop-up เปลี่ยนรหัสผ่านไม่มีขั้นยืนยันรหัสผ่านปัจจุบัน — ส่ง OTP ไปอีเมลบัญชีเลย),
  ANA-03 (ปุ่ม "+ เพิ่มเมนูที่กิน"). ผลจริง / ผ่าน/ไม่ผ่าน / หมายเหตุ ไม่แตะ (ตรวจเทียบไฟล์สำรองทุกแถว), ชีต วิธีใช้ / สรุป เหมือนเดิม,
  generator สร้างไฟล์ได้ตรงกับ xlsx ทุกแถว (B–E). สำรองเดิม docs/testing/backup/manual-test-cases_20261025_144458.xlsx. แชต AI / แท็บ / พื้นหลัง pop-up:
  ขั้นตอนเดิมยังตรง (ไม่แก้). ปุ่ม "ออกจากระบบ" ใหม่ในหน้าโปรไฟล์ยังไม่มีกรณีทดสอบ (LOG-07 ทดสอบจากเมนูผู้ใช้ใน navbar)
- [docs/testing/manual-test-cases.xlsx + build_manual_test_cases.py] — เพิ่มกรณีทดสอบปุ่ม "ออกจากระบบ" ในหน้าโปรไฟล์ (ฟีเจอร์ ออกจากระบบ ต่อจาก LOG-08):
  LOG-09 จอคอม ≥ 1024px (ปุ่มใต้ "สวัสดี <ชื่อ>" ในแถบซ้าย), LOG-10 มือถือ 360–430px (มุมขวาของแถบชื่อ ≥ 44px ไม่อยู่ในแถวแท็บ) — กดแล้วถามยืนยัน
  "ต้องการออกจากระบบใช่ไหม", ยกเลิก = ยังอยู่ /profile และยัง login, ยืนยัน = ไปหน้าหลัก navbar แสดงปุ่ม เข้าสู่ระบบ, เปิด /profile อีกครั้งถูกพาไป /login.
  แทรกแถว 18–19 ในไฟล์ที่กรอกผลแล้ว: ผลที่กรอกทุกแถวเดิมไม่เปลี่ยน, dropdown / สีผ่าน-ไม่ผ่าน / ตัวกรอง ขยายเป็น G2:G125, สูตรชีต สรุป 88 ช่อง
  ชี้ถึงแถว 125 (คำนวณใหม่ตอนเปิด), generator สร้างได้ตรงกับ xlsx ทุกแถวตามลำดับ. สำรอง docs/testing/backup/manual-test-cases_20261025_144840.xlsx
- [docs/testing/manual-test-cases.xlsx + build_manual_test_cases.py] — แก้ Freeze Panes ชีต กรณีทดสอบ (ตรึง 68 แถวจนเลื่อนไม่ได้):
  สาเหตุจากสคริปต์เพิ่ม LOG-09/10 (c60c92f) — openpyxl อ่าน freeze_panes จาก topLeftCell (E67 = ตำแหน่งเลื่อนดู ไม่ใช่จุดตรึง C2) แล้ว "เลื่อน" เป็น E69
  → xSplit 4 / ySplit 68. แก้: ตรึงเฉพาะแถวหัวตาราง (A2) โดยแก้แค่ <pane>/<selection> ใน xl/worksheets/sheet2.xml ส่วนอื่นของไฟล์ไบต์เดิม
  (ค่าทุกช่องเหมือนเดิม), generator ตั้ง A2 เสมอ (เดิม C2). สำรอง docs/testing/backup/manual-test-cases_20261025_150537.xlsx
- [docs/testing/manual-test-cases.xlsx] — ผลทดสอบของเจ้าของ (2026-10-25): LOG-09 / LOG-10 ผ่าน. ตรวจก่อน commit: เปลี่ยนเฉพาะ ผลจริง / ผ่าน/ไม่ผ่าน
  ของ 2 ข้อนี้ (ช่องอื่นทุกชีตเหมือนเดิม), Freeze Panes ยังตรึงแค่หัวตาราง (ySplit 1), dropdown / สี ยังครอบ G2:G125
- [EmailChangeService, PasswordAttemptLimiter, EmailChangeControllerTest, tests/e2e/ui_manual_fixes.py, manual-test-cases.xlsx (PRO-08), .gitignore]
  — manual test รอบ 2026-10-25: PRO-08 ไม่ผ่าน (ผลจริง: ไม่ถูกจำกัด แต่ขึ้น "ไม่พบรหัสยืนยันที่ใช้งานได้ กรุณากด ส่งรหัสอีกครั้ง"; ไม่มีภาพหน้าจอ —
  ไม่พบโฟลเดอร์ docs/testing/screenshots/). จำลองในหน้าเว็บจริง: ข้อความนี้มาจากขั้น OTP เท่านั้น (ใส่ OTP ผิดครั้งที่ 6+ ทั้ง pop-up เปลี่ยนอีเมลและ
  เปลี่ยนรหัสผ่าน — พฤติกรรมตามแบบ FPW-03); ขั้นรหัสผ่านปัจจุบันผิดครั้งที่ 1–5 ได้ "รหัสผ่านไม่ถูกต้อง" ทั้งหมด จำกัดเห็นตอนครั้งที่ 6.
  สาเหตุ: (1) ขั้นตอน PRO-08 ที่แก้รอบก่อน ("ขั้นยืนยันตัวตน… กด ยืนยัน") กำกวมกับปุ่ม "ยืนยันตัวตน" ของขั้น OTP (2) ผิดครบ 5 ครั้งตามขั้นตอนแล้วยังไม่เห็นว่าถูกจำกัด.
  แก้: verify-password ผิดครั้งที่ครบเกณฑ์ (5) ตอบ 429 "ลองใหม่อีกครั้งในอีกสักครู่" + retryAfterSeconds ทันที (หน้าเว็บแสดง "(รออีก 15 นาที)" อยู่แล้ว);
  ขั้นตอน/ผลที่คาดหวัง PRO-08 ระบุหน้าแรกของ pop-up + ข้อความครั้งที่ 1–4 / 5 และแยกจาก FPW-03 (ผลที่กรอกไม่แตะ — ต่างจากไฟล์ที่เจ้าของบันทึกเฉพาะ D34/E34).
  เทสต์: EmailChangeControllerTest.wrongPasswordThen429 (ผิด 4 = 400, ครั้งที่ 5 = 429 + retryAfterSeconds, รหัสถูกระหว่างจำกัด = 429), ui_manual_fixes PRO-08 5/5,
  ui_email_change 47/47, ui_profile 47/47, ui_password_otp 33/33. CI ในเครื่อง: mvn verify 430 + JaCoCo + Checkstyle 0, lint 0 error, check:breakpoints,
  ng build production, ng test + coverage, scraper 86 OK. .gitignore: docs/testing/screenshots/
- [OtpCodes, PasswordOtpControllerTest, tests/e2e/api_test3.py] — ข้อความหลังใส่ OTP ผิดครั้งที่ 5: "ใส่รหัสผิดเกิน 5 ครั้ง" → "ใส่รหัสผิดครบ 5 ครั้ง กรุณาขอรหัสใหม่"
  (ครั้งที่ 5 = ครบ ไม่ใช่เกิน). ข้อความสร้างที่เดียว (OtpCodes.tooManyAttempts) ใช้ทุกจุดที่ตรวจ OTP: ลืมรหัสผ่าน, เปลี่ยนรหัสผ่าน, เปลี่ยนอีเมล;
  หน้าเว็บแยกกรณีด้วย code OTP_TOO_MANY_ATTEMPTS ไม่ได้อ่านข้อความ. เดิมไม่มีเทสต์ตรวจข้อความนี้ → เพิ่มใน PasswordOtpControllerTest และ api_test3.
  ผ่าน: mvn verify 430 + JaCoCo + Checkstyle 0, api_test3 50/50, lint 0 error, check:breakpoints, ng build production, ng test + coverage, scraper OK
- [docs/testing/manual-test-cases.xlsx] — ผลทดสอบซ้ำ PRO-08 ของเจ้าของ (หลังแก้ล็อกครั้งที่ 5): ผ่าน. ตรวจก่อน commit: เปลี่ยนเฉพาะ F34/G34, Freeze Panes ตรึงแค่หัวตาราง
- [docs/sonarqube/ (report-round5-2026-10-25.pdf, rounds.json, README.md, accepted-issues.csv, sonar_report.py) + โค้ดที่แก้ใน 89393fb]
  — SonarQube รอบ 5 (หลังแก้ hero, Login/Register มือถือ, สีหลัก, แท็บเมนูอาหารไทย, pop-up ความชอบ, animation สุ่ม, วิเคราะห์มือถือ, แชต AI,
  โปรไฟล์, ลืมรหัสผ่าน, พื้นหลัง pop-up, PRO-08). สแกนแรก: Gate FAILED (new_violations 25), new_coverage backend 87.4%.
  issue ใหม่ 25: Web:S6853 1 (label "รหัสยืนยัน" ใน pop-up ลืมรหัสผ่านไม่ผูกช่อง → label for= ช่องแรก, app-otp-input รับ firstId),
  typescript:S2245 4 (confetti Math.random → crypto.getRandomValues), python:S2245 20 (admin_test_users.py ข้อมูลทดสอบแบบ seed —
  เจ้าของอนุมัติ Accept, เจ้าของกด Accept ที่หน้าเว็บเพราะ Global Analysis Token กดไม่ได้). password() ของบัญชีทดสอบเดิมใช้ rng ที่มี seed
  (เดาได้) → secrets ทุกตัว (Fisher–Yates ด้วย secrets.randbelow — SystemRandom ก็ยังโดน S2245). accepted-issues.csv: +20 แถว และเลื่อน
  AiAnswerWriter.java 50/54 → 58/62 (โค้ดเลื่อนจากงานแชต AI — รายงานเคยขึ้น "ไม่พบ (แก้แล้ว?)"). sonar_report.py: ขอบเขต coverage ตามจริง
  (JUnit 430, frontend มี ng test + threshold, e2e 31 ชุด). ผลสุดท้าย: Gate PASSED, open 0, new_violations 0, new_coverage 87.4%, coverage 86.7%,
  Accept รวม 32, false positive 15. CI ในเครื่องครบทุกขั้น: mvn verify 430 + JaCoCo + Checkstyle 0, LLM none smoke, lint 0 error,
  check:breakpoints, ng build production, ng test + coverage, scraper 86 OK, docker build backend/frontend; e2e ui_password_otp 33/33, ui_random 48/48
- [docs/testing/manual-test-cases.xlsx + build_manual_test_cases.py] — เจ้าของทดสอบซ้ำ 21 ข้อหลังปรับ UI (PRO-06/07, ALG-01/02, ANA-02/03/05/06/07
  ที่ขั้นตอนเขียนใหม่ + FPW-02–07, PRO-03, PRO-09, AI-01, AI-05, DSH-01, MNU-05) ผลเหมือนเดิม → ต่อท้าย หมายเหตุ "ทดสอบซ้ำ 25/10/2026
  (หลังปรับ UI): ผลเหมือนเดิม" (ไม่มีช่องวันที่ — ตามแบบเดิมในไฟล์; ผลจริง / ผ่าน/ไม่ผ่าน ไม่แตะ). ตรวจขั้นตอน 9 ข้อกับ UI ปัจจุบันอีกครั้ง
  (ป้าย/ข้อความทุกตัวในขั้นตอนมีในเทมเพลตจริง): ตรงทั้งหมด ยกเว้น ANA-07 ผลที่คาดหวังเขียนขั้นตอนหน้า กำลังวิเคราะห์ แบบสรุป → ใช้ป้ายจริง
  (ตรวจสอบอาหาร 5 หมู่ → ตรวจสอบความเสี่ยง → สรุปผลและคำแนะนำ). สถานะทั้งไฟล์: ผ่าน 124/124, ไม่ผ่าน 0. production = sha-2d9b627 (VPS last_good)
- [pages/homes/login, register (html/ts), shared/auth-form.css, shared/auth-layout, tests/e2e/ui_test3.py] — ปุ่มตาดู/ซ่อนรหัสผ่าน
  ในช่อง Password (Login) และ Password / Confirm Password (Register): ไอคอนเดียวกับขั้นที่ 3 ของ pop-up ลืมรหัสผ่าน (ตา / ตาขีดฆ่า, @if ตามสถานะ),
  สลับแยกแต่ละช่อง, aria-label แสดงรหัสผ่าน/ซ่อนรหัสผ่าน + aria-pressed, type="button" (ไม่ submit). .auth-icon-btn.pw-toggle: พื้นที่กด 44×44
  (margin ติดลบ → ช่องสูงเท่าเดิม 56px มือถือ / 33px จอคอม), ไอคอนขาว 20px (hover ครีม) — input flex:1 เว้น 4px ก่อนปุ่ม ตัวอักษรไม่ชนไอคอน.
  autocomplete / name / id เดิม, Enter ยัง login, ตรวจรหัสผ่านตอนสมัครเหมือนเดิม. มือถือ ≤ 767px: .form-panel ข้างละ 24px (เดิม 16 —
  ภาพที่เจ้าของส่งถูกครอปซ้าย ~12px จึงดูชิดกว่าจริง). capture 360/390/1440 ทั้งสองหน้า: ไม่มี scroll แนวนอน. ui_test3 +9 ข้อ (A2) 57/57,
  ui_password_otp 33/33, ui_close 20/20; CI ในเครื่องครบ: mvn verify 430 + JaCoCo + Checkstyle 0, LLM none smoke, lint 0 error,
  check:breakpoints, ng build production, ng test + coverage, scraper OK, docker build backend/frontend

## 2026-10-27
- [V22__reviewer_role, Role, SecurityConfig, AdminUserService, AdminAuditService, ReviewerAccountRunner, BackendApplication,
  frontend admin (guard/service/layout/menus/users/settings, navbar, auth.service), tests (ReviewerAccessTest, ReviewerAccountRunnerTest,
  tests/e2e/ui_reviewer.py), deploy/README.md 3.7.1, AGENTS.md] — บัญชีผู้ประเมินระบบ (เจ้าของเลือก role ดูอย่างเดียว):
  role REVIEWER (V22 ขยาย chk_users_role). SecurityConfig: GET /api/admin/** = ADMIN หรือ REVIEWER, method อื่นทั้งหมด = ADMIN →
  REVIEWER เห็นทุกหน้า (กติกาความเป็นส่วนตัวเดิม: อีเมลปิดบางส่วน, ไม่มีข้อมูลสุขภาพรายคน) แก้อะไรไม่ได้ (403). หน้าแอดมิน: AdminService.readOnly
  (จาก /api/admin/me) → <fieldset class="ro-lock" [disabled]> (display:contents) ครอบส่วนแก้ไขของเมนู (ซ่อน/ชื่อ/tag/รูป/ย้อนกลับ),
  ปุ่มระงับ/เปลี่ยน role, ค่าตั้ง + ป้าย "บัญชีดูอย่างเดียว" ที่หัวทุกหน้า + "ผู้ประเมินระบบ"; navbar แสดง "จัดการระบบ" ให้ REVIEWER;
  guard เก็บ role จริง (เดิมตั้ง ADMIN เสมอ). หน้าผู้ใช้: ตัวกรอง/dialog มี REVIEWER (ค่าเริ่มต้น = สิทธิ์น้อยกว่าเดิม), badge สีส้ม.
  แก้ข้อผิดเดิมใน setRole: กันลดแอดมินคนสุดท้ายดูจาก role ปัจจุบัน (เดิมดูแค่ target == USER → ADMIN→REVIEWER ข้ามได้, REVIEWER→USER ถูกบล็อกผิด).
  คำสั่ง --app.reviewer.create=<u> (อีเมล <u>@example.com ไม่นับในสถิติ, รหัสผ่าน SecureRandom ตามกฎ 9 ตัว พิมพ์ stdout ครั้งเดียว ไม่ลง log)
  / --app.reviewer.delete=<u> (ลบได้เฉพาะ REVIEWER) — audit USER_CREATE / USER_DELETE, ไม่เปิดเว็บเซิร์ฟเวอร์.
  เทสต์: ReviewerAccessTest อ่าน endpoint จาก RequestMappingHandlerMapping — ทุกคำขอแก้ไขของ /api/admin/** 403 + audit/app_setting/ผู้ใช้ไม่เปลี่ยน,
  ทุก GET 200 ไม่มีค่ารายคน (password/weight/height/allergies/age/gender/bmi) อีเมลเหมือนที่แอดมินเห็น, แอดมินตั้ง/ถอน REVIEWER;
  ReviewerAccountRunnerTest 5; ui_reviewer 28/28 (ทุกหน้า, ปุ่ม/ช่องปิด, 390px, แอดมินตั้ง REVIEWER ผ่าน UI), ui_admin 150/150.
  CI ในเครื่องครบ: mvn verify 438 + JaCoCo + Checkstyle 0, LLM none smoke, lint 0 error, check:breakpoints, ng build production,
  ng test + coverage, scraper OK, docker build backend/frontend. mealrec-postgres ปิดอยู่ (เครื่อง restart) → docker compose start postgres
- [VPS production] — deploy 923da95 (V22) ผ่าน (last_good = sha-923da95) แล้วสร้างบัญชีผู้ประเมิน expert01–expert03 (role REVIEWER, อีเมล
  @example.com) ด้วย `docker compose run --rm --no-deps backend --app.reviewer.create=<u>` — รหัสผ่านสุ่มแจ้งเจ้าของทางแชตครั้งเดียว (ไม่บันทึกที่ไหน).
  ตรวจบนเว็บจริงทั้ง 3 บัญชี: login ได้ role REVIEWER, GET overview/users/menus/settings 200, PUT settings / ระงับบัญชี 403.
  ลบหลังประเมิน: `--app.reviewer.delete=<u>` (deploy/README.md 3.7.1)

## 2026-11-19
- [README.md, deploy/.env.example] — เขียน README ภาษาไทย (ข้อเท็จจริงตรวจจากโค้ด/DB จริง; ลองรันทั้งแบบ dev และ
  docker-compose.dev.yml ผ่าน); เปลี่ยน OLLAMA_BASE_URL ใน .env.example เป็น placeholder
