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
