# PLAN.md — แผนงานที่เหลือของโปรเจกต์ระบบแนะนำเมนูอาหาร

> **source of truth ของแผนงาน** — ใช้คู่กับ `docs/PROGRESS.md` (log) และ `docs/AGENTS.md` (กติกา)
> อ้างอิงสถานะจริงที่สำรวจ ณ 2026-09-02 (ดู `docs/PROGRESS.md` entry แรก)
> อัปเดตไฟล์นี้เมื่อแผนเปลี่ยน อย่าปล่อยให้แผนกับของจริงไม่ตรงกัน

---

## หลักการ

- 3 tracks: **scraper/data · backend · frontend** + งานเชื่อม (ingredient/food matching, DB loading,
  LLM integration, frontend–backend integration)
- ลำดับความสำคัญ: **เก็บข้อมูลให้ครบก่อน** → DB loading → backend domain/auth → rule-based engine
  → LLM layer → frontend–backend integration → polish
- ทุก task ใหญ่ / refactor ใหญ่ ต้องสรุปแผนสั้น ๆ ขอ confirm เจ้าของก่อนลงมือ (AGENTS.md §4.7)
- **DB loading จริง ต้องได้คำสั่งชัดเจน** ว่าถึงเวลาแล้ว (AGENTS.md §4.5) — ก่อนหน้านั้น scraper
  output เป็น .xlsx/.csv เท่านั้น
- ทำเสร็จทุก task ต้อง append `docs/PROGRESS.md` ทันที ห้ามสะสม (AGENTS.md §4.2)
- Python ทั้งหมดรันผ่าน `scraper/.venv` (AGENTS.md §4.4); ห้ามแตะ/เขียนทับ `scraper/data/raw/`
  โดยไม่ backup (§4.6); ห้ามแก้ migration ที่ apply แล้ว — สร้าง `V2__...` แทน (§4.3)

## การตัดสินใจที่ล็อกแล้ว (นำไปใช้ตอนทำ phase ที่เกี่ยวข้อง)

| หัวข้อ | สรุป |
|---|---|
| **LLM** | Qwen3.5 9B รันผ่าน **Ollama** (local, self-hosted, OpenAI-compatible endpoint `/v1/chat/completions`) — ไม่ใช้ cloud API; ออกแบบ `LlmClient` เป็น interface **provider-agnostic** เผื่อสลับภายหลัง; hardware RTX 5060 8GB VRAM / 24GB RAM → ใช้ quantized (Q4_K_M) + จำกัด context + timeout handling |
| **สถาปัตยกรรม recommendation** | แยก 2 ชั้นชัดเจน — (1) **rule-based engine** (deterministic, SQL/scoring/matching, ไม่ใช้ LLM, unit-test ได้) → output เป็น structured DTO; (2) **LLM phrasing layer** รับ output ชั้นแรกมาเรียบเรียงเป็นข้อความไทยธรรมชาติเท่านั้น **ห้ามเลือกเมนูเอง ห้ามเติมข้อมูลนอก context** |
| **LLM grounding** | ตอบโดยใช้เฉพาะข้อมูลใน context (จาก DB/rule-based engine) เท่านั้น ห้ามใช้ความรู้ทั่วไปเรื่องอาหาร/โภชนาการ; system prompt บังคับชัด; ถ้าข้อมูลไม่พอให้บอกว่าไม่มีข้อมูล ไม่เดา |
| **LLM validation** | ต้องมี validation layer ตรวจ output ของ LLM ก่อนส่งผู้ใช้ (ชื่อเมนู/ตัวเลขที่ LLM พูดถึงต้องมีใน input) — ไม่ผ่าน → fallback เป็น template จาก structured data |
| **Backend config** (เดิม P1) | ใช้ `application.yml` เป็นหลัก + `.env` เก็บ secret; `ddl-auto: validate` (Flyway เป็นเจ้าของ schema) |
| **Auth identity** (เดิม P3) | ใช้ **`email`** เป็น login key (ตรง schema `users.email` + `UserRepository.findByEmail` เดิม ไม่ต้องแก้ schema); frontend เปลี่ยน login/register ให้ส่ง `{email, password}`; กลไก JWT ไม่เปลี่ยน |
| **ลำดับเก็บข้อมูล** | เก็บข้อมูลให้ครบก่อนเป็นหลัก; **CalforLife** หยุดที่ข้อมูลปัจจุบัน (~70/337 หน้า) ไม่ scrape ต่อ แต่ยัง clean/export ให้ได้มาตรฐานเดียวกับ Aroifin; **Lotus/BigC** ทำ clean/export ให้ครบ; เช็ค % nutrition coverage หลัง DB loading (Phase 8.1) แล้วค่อยพิจารณากลับไป scrape เพิ่ม |

---

## Phase 0 — Doc setup + Structural cleanup

- **0.1** สร้าง `docs/PLAN.md`, `docs/PROGRESS.md` — ✅ (งานนี้)
- **0.2** `git init` + commit baseline — โปรเจกต์ยังไม่มี `.git` เลย; ทำ **ก่อน 0.4–0.5** เพื่อกู้คืนได้
  ถ้าลบผิด: `git init`, ใส่เนื้อหา `.gitignore` จริง (`target/`, `.venv/`, `node_modules/`,
  `__pycache__/`, `*.pyc`, `.env`, `*.class`), `git add -A`, commit baseline
  — ⚠️ ขอ confirm ตอนจะ `git add` / `git commit`
- **0.3** อัปเดต reference structure ใน `docs/AGENTS.md` §2 + สถานะ §3 ให้ตรงจริง:
  - เพิ่ม `database/excel/food_database.xlsx`, `scraper/data/raw/nutrition/calforlife_checkpoint.json`,
    `docs/PLAN.md`, `docs/PROGRESS.md`
  - แก้หมายเหตุ `CLAUDE.md` → อยู่ที่ root (ไม่ใช่ `docs/CLAUDE.md`)
  - §3 เพิ่มตาราง `user_preference` เข้า table list (Flyway V1 มี 12 ตาราง)
  - ใส่หมายเหตุว่า backend packages `batch/ config/ context/ dto/ exception/ llm/ service/`
    ที่ §3 อ้าง — **ยังไม่มีจริง** (มีแค่ `domain/user/`, `repository/`)
  - เขียน "สิ่งที่ต้องตรวจสอบ §7" ใหม่: `docker-compose.yml` + `requirements.txt` อยู่ที่ root เท่านั้น
    ไม่ซ้ำใน `scraper/` แล้ว
- **0.4** แก้ anomaly: ลบไฟล์ 0 byte `backend/src/main/java/com/food/backend/api/controller`
  (เป็นไฟล์ ไม่ใช่ directory) — จะสร้าง `api/` เป็น package จริงตอนทำ Phase 4
- **0.5** ลบ dead code (backup ไป scratchpad + บันทึกใน PROGRESS ก่อนลบ):
  - `scraper/scrapers/recipe/wongnai.py` (import `WONGNAI_*` ที่ถูกลบจาก `config.py` → พัง)
  - `scraper/scrapers/ingredient/makro.py` (ไฟล์ว่าง)
  - `scraper/processing/clean/wongnai_clean.py` (ว่าง)
  - `scraper/processing/export/wongnai_export.py` (ว่าง)
  - `scraper/processing/profiling/wongnai_profiling.py` (import `WONGNAI_RAW_FILE` ที่ไม่มีแล้ว → พัง)
- ⚠️ 0.2–0.5 ขอ confirm ก่อนลงมือแต่ละข้อย่อย

---

## Phase 1 — Scraper / Data track (ให้ครบ + มาตรฐานเดียวกับ Aroifin)

เป้าหมาย: Aroifin / Lotus / BigC / CalforLife มี raw → clean → export ครบทุกแหล่ง รูปแบบเดียวกัน

- **1.1** ตั้ง `scraper/.venv` (Python 3.13) + `pip install -r scraper/requirements.txt` +
  `playwright install` (precondition ของทั้ง phase; AGENTS.md §4.4)
- ~~**1.2 Lotus clean**~~ ✅ (2026-09-02) — `lotus_clean.py` + `product_common.py` (shared helper) →
  `data/clean/ingredient/lotus/products.csv` (5903 raw → 5813 unique, 12 หมวด)
- ~~**1.4 BigC clean**~~ ✅ (2026-09-02) — `bigc_clean.py` (ใช้ `product_common`, drop `discount_percent`
  ที่ว่าง 100%) → `data/clean/ingredient/bigc/products.csv` (1378 raw → 1378 unique, 16 หมวด)
  หมายเหตุ: 13/16 หมวดตันที่ ~90 แถว (scraper ได้ 0 items หลังหน้า 1 — **สาเหตุยังไม่ยืนยัน**) —
  เจ้าของยอมรับ coverage นี้ ไม่ re-scrape ตอนนี้ (ดู PROGRESS 2026-09-02 + Phase 8.1)
- ~~**1.6 CalforLife clean**~~ ✅ (2026-09-02) — `calforlife_clean.py`: raw 6631 แถว (31 คอลัมน์ ตรง
  schema อยู่แล้ว) → `food_items.csv` (2449) + `food_nutrition_servings.csv` (6562, drop 69 คู่ซ้ำ);
  4 คอลัมน์ว่าง 100% (poly/mono/trans fat, sugar)
- ~~**1.3 export** (เดิมแยก 1.3 Lotus / 1.5 BigC / 1.7 CalforLife)~~ ✅ (2026-09-02) —
  ยุบเป็นโมดูลเดียว **`scraper/processing/export/build_database.py`** + helper `export/_workbook.py`
  - อ่าน clean CSV ทั้งหมดจาก `data/clean/**` → เขียน `database/excel/food_database.xlsx` ครบทั้งไฟล์
    ในรอบเดียว (deterministic, ข้าม sheet ที่ CSV ยังไม่มี)
  - **ทำไมเปลี่ยนจากแผนเดิม**: `aroifin_export.py` แบบเดิม re-derive จาก raw แล้วเขียนทับทั้งไฟล์ —
    ถ้าทำ exporter แยกต่อแหล่งจะชนกัน (ต้อง upsert sheet ทีละอัน เสี่ยง edge case) → รวมเป็นตัวเดียว
    เขียนทั้ง workbook ทีเดียวจบ
  - `aroifin_export.py` — **ลบทิ้ง** (deprecated); ใช้ `build_database.py` แทน
  - P5(c): Lotus + BigC รวมเป็น sheet `products` เดียว (7191 แถว, คอลัมน์ `source` แยกแหล่ง)
  - ผลรัน: 7 sheets — recipes 320 / ingredients 1212 / recipe_ingredients 2560 / recipe_steps 1908 /
    products 7191 / food_items 2449 / food_nutrition_servings 6562
- ~~**1.8 CalforLife scraper — กู้จาก `origin/main` มาเทียบ**~~ ✅ (2026-09-02) — verdict = **(ข)**:
  copy `calforlife.py` (1248 บรรทัด) จาก `bc15e83` + แก้ **แค่ 3 บรรทัด import** (flat → package `scraper.`);
  constants ครบใน config, output 31 คอลัมน์ตรง schema, checkpoint format ตรงไฟล์ที่มี → resume หน้า 71 ได้
  **สถานะ = parked** ไม่รัน scrape (รอ Phase 8.1) — รายละเอียดผลเทียบใน PROGRESS 2026-09-02
- ~~**1.9** profiling — data-quality gate~~ ✅ (2026-09-02) — `processing/profiling/profile_clean.py`
  เช็ค clean CSV ทั้ง 4 แหล่ง vs schema V1/V2: key null/dup, NOT NULL, numeric sanity, FK ครบ,
  row-count เทียบ raw, null-rate, + cross-source ingredient-name coverage (rough) ก่อน Phase 2;
  verdict READY/NOT READY, exit 1 ถ้ามี NOT READY; เข้า `main.py --profile [SOURCE...]` ด้วย
  - **ผลรัน (2026-09-02): ทุกแหล่ง READY** (หลังแก้ V2) — warnings: aroifin 28 needs_review,
    lotus 7 แถว original_price<price, bigc 13 หมวด=90 (truncation ที่รู้แล้ว)
  - **⚠️ cross-source coverage ต่ำ**: ingredient names 2483 → substring match ใน product 16.8% /
    food 2.6% / either 17.0% → Phase 2 ต้องใช้ fuzzy/token matching จริงจัง, coverage อาจจำกัด
- ~~**1.10** orchestration~~ ✅ (2026-09-02) — `scraper/main.py` เขียนใหม่เป็น argparse CLI:
  `--scrape SOURCE... | all` (ไม่มี default; `all` ยกเว้น calforlife ที่ parked + ต้องยืนยัน;
  `bigc` print เตือน pagination ก่อนรัน) · `--clean [SOURCE...]` · `--export` · `--all` (= clean ทุกแหล่ง
  + export; ห้ามใส่คู่กับ `--clean`/`--export`) · `--yes` ข้ามการยืนยัน
  `config.py` เพิ่มแค่ `SCRAPER_SOURCES` tuple · ไม่มี flag รวม scrape→clean→export
- **reuse**: `AroifinScraper.clean_text`, `aroifin_clean.ingredient_key()` / `stable_id()` / `text()`,
  `processing/clean/product_common.py` (Lotus/BigC), `processing/export/_workbook.py` (formatted xlsx)

---

## Phase 2 — Ingredient / Food matching (offline, ยังไม่แตะ DB)

เป้าหมาย: เชื่อม recipe ingredients ↔ product (Lotus/BigC) ↔ nutrition (CalforLife) ผ่าน `ingredient_master`

**การตัดสินใจที่ล็อกแล้ว (2026-09-02):**
- **D1** fuzzy library = `rapidfuzz` (เพิ่มใน `scraper/requirements.txt`)
- **D2** Thai tokenization = `pythainlp` (engine `newmm`) — quality สำคัญกว่า dep หนัก เพราะ baseline coverage ต่ำ (~17%)
- **D3** normalize ทั้งสองฝั่ง: ingredient เบา (Phase 2.1 ทำแล้ว), product/food เข้ม (strip หน่วย/ขนาดบรรจุ/`(...)`/stopwords);
  **ไม่ strip แบรนด์** รอบแรก — พึ่ง `token_set_ratio` ทนคำเกิน; เพิ่ม brand-strip ทีหลังถ้า quality ไม่พอ
- **D4** threshold เริ่มที่ auto-accept ≥ 0.88 / review 0.70–0.88 / ทิ้ง < 0.70 — **แต่ก่อนรันเต็ม** ให้รันกับ
  sample 50–100 ingredients โชว์ผล (auto list + review list) ให้เจ้าของดูก่อน แล้วค่อยล็อก threshold
- **D5** food matching เก็บ top-N = 3 ต่อ ingredient (คนเลือก `verified` ทีหลัง); product = 1 product → 1 ingredient

- **2.1 ✅ (2026-09-02)** `processing/match/build_ingredient_master.py` — normalize ชื่อวัตถุดิบ 2 483 ตัว
  (strip quantity/unit/`(...)`/`สำหรับ...`/list-tail, trailing-token peel, zero-width strip) → group เป็น
  canonical **1 769 ตัว** (collapse 714). Output `data/match/`: `ingredient_master.csv`
  (`ingredient_master_id, name, norm_key, category(blank), occurrence_count, recipe_count, variant_count,
  quality, raw_variants`) + `ingredient_alias.csv` (raw ing_* → master map ครบ 2 483 แถว, ให้ DB loader
  rewrite `recipe_ingredient.ingredient_id`). `quality=review` 63 ตัว (compound/อุปกรณ์, กระทบแค่ 65/6338 occ).
  deterministic (byte-identical). `category` เว้นว่าง — เติมทีหลัง. ยังไม่ทำ pythainlp (D2 ใช้ที่ 2.2)
- **2.2 ✅ (2026-09-02)** `processing/match/match_products.py` — rapidfuzz `token_set_ratio` + pythainlp
  `newmm` เป็น ranker, แต่ต้องผ่าน **hard gates** ก่อน (lexical fuzzy อย่างเดียวเพดานต่ำ —
  แยก "product IS X" จาก "product mentions X" ไม่ได้):
  - category gate (keyword bucketer 7 กลุ่ม + product-category map + blocklist; FRESH↔CANNED บล็อก)
  - head-noun anchor (token แรก, merge prefix `น้ำ/ผง/ใบ/...`) ต้องอยู่ 2 token แรกของ core
  - content gate: หลังลอกแบรนด์ (data-derived + retailer list) + ขนาด เหลือ content เกิน ≤ 1 คำ
  - guard: ชื่อสั้น ≤4 ตัว ต้อง exact core; block `น้ำจิ้ม/ซอส/ผง/น้ำมัน X`; block equipment head
  - **ผล --full**: 1 706 quality=ok → auto ≥0.88 **508 (30%)** / review 0.70–0.88 **352 (21%)** /
    no-match **846 (50%)**. no-match = 526 "ไม่มีสินค้าจริง" (ยอมรับ) + 320 "gated out" (→ 2.4)
  - product coverage 1 066 / 7 191. auto-tier precision sample (45) ≈ 88–90%
  - output: `ingredient_product_map.csv` (product 1:1), `ingredient_product_candidates.csv` (top-3 ≥0.70),
    `ingredient_product_gated.csv` (320 → 2.4)
  - **known limit**: ชื่อ ingredient ที่เป็นคำในชื่อแบรนด์ (`ปลาสลิด` ใน "ติ๋มปลาสลิด") ยังหลุด;
    canned/dried variant ปนบ้าง; recall จำกัดโดยตั้งใจ (precision-first ต่อ D4/D5)
- **2.3 ⏸ PARKED → ทำที่ Phase 8.1a** — CalforLife มีชื่อไทยแค่ 8% (184/2449) → เลื่อนไปทำหลัง
  ตัดสินใจ resume scrape ที่ 8.1 (รายละเอียด + ทางเลือกที่พิจารณาไว้ ดู Phase 8.1a + PROGRESS 2026-09-02)
- **2.4 ✅ (2026-09-02)** `processing/match/build_resolution.py` — อ่าน master + map + gated + candidates
  → `ingredient_resolution.csv` (1 แถว/canonical ครบ 1 769) + `ingredient_product_review.csv`
  (516 แถว: low_confidence 191 + gated_out 325):
  - **exact 506 (29%)** (ชนะ product 1:1 อย่างน้อย 1 ตัว) / **category_fallback 928 (52%)** /
    **none 335 (19%)** (63 = quality=review, 272 = quality=ok เช่น น้ำเปล่า/น้ำแข็ง/เหล้าจีน/น้ำสต็อก)
  - fallback แยกตาม slug: vegetables-fruits 406, meat-seafood 171, seasonings-sauces 132,
    rice-flour-noodles 130, dairy-eggs 85, cooking-oil 4 (268 มี gate-rejected candidate จริง)
  - columns: `match_type` · `fallback_category_slug` · `exact_product_count` · `best_exact_confidence/tier` ·
    `best_candidate_confidence` (lexical hit ที่แรงสุดแม้แพ้ 1:1) · `had_gated_candidate` + product/conf
  - เพิ่ม bucketer keyword (เนย/ขึ้นฉ่าย/โซดา/ผลไม้/... + bare `น้ำมัน`→OIL) → none ลดจาก ~412 เหลือ 335;
    re-run 2.2 --full (deterministic, map 1061 products)
  - โครงเดิม (ยังใช้อยู่):
  - `match_type` = **`exact`** (มีใน `ingredient_product_map.csv`) | **`category_fallback`** (ไม่มี exact
    แต่มี bucket → ชี้หมวด) | **`none`** (ไม่มีสินค้าจริงขาย เช่น น้ำเย็น/น้ำร้อน/เหล้าจีน/น้ำสต็อก)
  - `fallback_category_slug` — **slug เท่านั้น ไม่ใช่ URL เต็ม** (มาจาก bucket → slug mapping, ดูตาราง
    ด้านล่าง); ว่างถ้า `match_type != category_fallback`
  - URL จริงของหน้า "เรียกดูตามหมวด" ยังไม่สร้าง — ไปทำ Phase 7 (frontend มีหน้า category browse แล้ว)
  - เหตุผลแยก `match_type` ชัด: Phase 6 (LLM) ต้องไม่พูดว่า "เจอสินค้าตรง ๆ" ทั้งที่เป็นแค่เดาหมวด
  - **bucket → category_slug mapping** (confirm 2026-09-02 — เอา 6 slug ระดับ bucket, 1:1 derivable):

    | bucket | `category_slug` | display (ไทย) |
    |---|---|---|
    | MEAT | `meat-seafood` | เนื้อสัตว์ & อาหารทะเล |
    | PRODUCE | `vegetables-fruits` | ผัก & ผลไม้ & สมุนไพรสด |
    | DAIRY_EGG | `dairy-eggs` | ไข่ & ผลิตภัณฑ์นม |
    | DRY_STAPLE | `rice-flour-noodles` | ข้าว แป้ง เส้น & ของแห้ง |
    | SEASONING | `seasonings-sauces` | เครื่องปรุง & ซอส |
    | OIL | `cooking-oil` | น้ำมันปรุงอาหาร |
    | (blank) | — | → `match_type = none` |

    แตกละเอียดทีหลังตอน Phase 7 (มี frontend ทดสอบจริงแล้ว จะตัดสินใจแม่นกว่า)
- **2.5 ✅ (2026-09-02)** `python -m scraper.main --match` → chain `build_ingredient_master` →
  `match_products --full` → `build_resolution` (deterministic, ไม่ dirty git tree). ไม่รวม nutrition
  (2.3 parked). Output ทั้งหมดใน `scraper/data/match/` ให้ DB loader (Phase 3) ใช้ต่อ — **Phase 2 เสร็จ**
  (เหลือ 2.3 parked → Phase 8.1a)

---

## Phase 3 — DB loading pipeline (ต้องได้คำสั่งชัดเจนก่อนเริ่ม — AGENTS.md §4.5)

- **3.1 ✅** `docker compose up -d postgres` (16.15) — ทำตอน Phase 4.0 แล้ว
- **3.2 ✅ (P4 resolved)** = **Python loader** `scraper/processing/load/` — CSV + matching อยู่ Python หมด,
  schema เป็น contract (ไม่รอ backend รันได้); Spring `batch/` ต้องรอ 4.1 config fix + 11 entities ก่อน
- **3.2a ✅ V3 migration** `V3__recipe_step_and_quantity_text.sql` (apply ผ่าน Flyway CLI, schema v3):
  ตาราง `recipe_step` (menu_id FK, step_number, instruction) + คอลัมน์ `recipe_ingredient.quantity_text`
- **3.3 ✅** `db_loader.py` — โหลดตามลำดับ FK: `ingredient_master → recipe → recipe_step →
  recipe_ingredient → food_item → food_nutrition_serving → product`; `ingredient_food_mapping` ข้าม (2.3 parked)
  - UUID map: `im_hash→uuid` (จาก RETURNING) + `recipe_hash→uuid`; recipe_ingredient rewrite FK ผ่าน
    `ingredient_alias.csv` (raw ing_* → canonical im_*); `quantity.py` parse quantity_text → quantity/unit
    (parse ไม่ได้ → NULL, quantity_text เก็บดิบเสมอ)
- **3.4** idempotent: `ingredient_master`/`food_item`/`food_nutrition_serving` มี `ON CONFLICT DO NOTHING`;
  `recipe`/`recipe_ingredient`/`recipe_step`/`product` = **first-load only** (abort ถ้าตารางไม่ว่าง เว้น
  `--allow-nonempty`) — re-load แบบ idempotent ต้องเพิ่ม `UNIQUE(source_url)` ทีหลังถ้าจำเป็น
- **3.5 ✅** `--commit` เก็บ / default = dry-run รันใน txn เดียวแล้ว ROLLBACK + report row count + FK check +
  quantity parse sample
- **3.6 ✅** ไม่ยุ่งตาราง `user_*` / `refresh_tokens` (ข้อมูล runtime)
- **3.7 ✅ (2026-09-02)** (prerequisite ของ 5.6 `?category=`) **backfill `ingredient_master.category`**:
  เพิ่ม `db_loader.py --update-categories` (mode แยก ไม่โหลดอื่น) — `execute_batch UPDATE ingredient_master
  SET category=%s WHERE id=%s::uuid` จาก `ingredient_resolution.csv` (match ด้วย name UNIQUE); bucket ว่าง
  → NULL; idempotent (รัน 2 ครั้ง = ผลเดิม)
  - **ผลรัน `--commit`**: 1769 rows, **1371 มี bucket** / 398 NULL (quality=review + uncategorized) /
    0 unmatched. distribution: PRODUCE 487, MEAT 315, SEASONING 253, DRY_STAPLE 193, DAIRY_EGG 112, OIL 11
  - `GET /api/ingredients?category=MEAT` = `WHERE category = 'MEAT'` ตรง ๆ
- **dry-run ผ่าน (2026-09-02)**: 7 ตาราง insert = CSV เป๊ะ (im 1769 / recipe 711 / recipe_step 4311 /
  recipe_ingredient 6338 / food_item 2449 / food_nutrition_serving 6562 / product 7191, linked 1061);
  FK orphan 0 ทุกจุด; quantity_text parse 4641 / ว่าง 1697 / parse-fail 0

---

## Phase 4 — Backend: schema-aligned domain + Auth

- **4.0** **ก่อนเริ่ม Phase 4 จริง**: `docker compose up` → `psql` เข้า DB → `\d` ทุกตาราง เทียบกับ
  `V1__init_meal_recommendation_schema.sql` เผื่อ `ddl-auto=update` (ใน `application.properties` เดิม)
  เคยทำให้ schema เพี้ยนตอนรัน backend ก่อนหน้านี้ — ถ้าเพี้ยน: drop schema + ให้ Flyway สร้างใหม่
  จาก V1 ก่อนทำต่อ
  - **ก่อน Flyway apply `V2__recipe_ingredient_allow_repeat_per_position.sql`**: ยืนยันชื่อ unique
    constraint เดิมของ `recipe_ingredient` — `SELECT conname FROM pg_constraint WHERE
    conrelid='recipe_ingredient'::regclass AND contype='u';` — ถ้าไม่ใช่
    `recipe_ingredient_menu_id_ingredient_id_key` ให้แก้บรรทัด `DROP CONSTRAINT` ใน V2 ให้ตรงก่อน
- **4.1 ✅ (2026-09-02)** **ลบ `application.properties`** ทิ้ง → รวมทุกอย่างใน `application.yml`:
  `ddl-auto: validate` (ไม่มี `update` หลงเหลือ) · datasource = `${DB_*:local-docker-default}` (ทำงานทันที
  แต่ override ได้ผ่าน `.env`) · `jwt.secret: ${JWT_SECRET}` (**ไม่มี default** — ต้องมาจาก `.env`, ใช้ 4.5) ·
  ตัด `hibernate.dialect` (auto-detect) · flyway config เดิม
  - ⚠️ **Backend build ต้องใช้ JDK 21** — เครื่อง default เป็น JDK 26 ที่ Lombok พัง (com.sun.tools.javac
    internals). `pom.xml` เพิ่ม `maven-enforcer-plugin` `requireJavaVersion [17,24)` กันไว้ (fail-fast +
    ข้อความบอก); AGENTS.md §5 บันทึกว่าทุก `./mvnw` ต้อง `JAVA_HOME="C:/Program Files/Java/jdk-21"`
  - `./mvnw -DskipTests compile` (JDK 21) → **BUILD SUCCESS**
- **4.2 ✅ (2026-09-02)** `backend/.env.example` (commit) + `backend/.env` (gitignore ผ่าน
  `backend/.gitignore:36`) — `DB_URL`/`DB_USERNAME`/`DB_PASSWORD` = ค่า docker local, `JWT_SECRET` =
  base64 48-byte random จริง (สร้างด้วย `secrets.token_bytes`); spring-dotenv โหลด `backend/.env` ตอน
  รัน `./mvnw` จาก `backend/`
- **4.3 ✅ (2026-09-02)** `User.java` — ลบ field `preferences` (ตาราง `users` ไม่มี column นี้ — ความชอบ
  อยู่ตาราง `user_preference`), เพิ่ม `@Getter @Setter` (Lombok). field อื่นตรง schema อยู่แล้ว
  (`allergies` jsonb, `created_at`/`updated_at` มี `@PrePersist`/`@PreUpdate`). compile ผ่าน (JDK 21)
- **4.4 ✅ (2026-09-02)** domain + repository ครบ 12 ตาราง:
  - `domain/user/` — User(4.3), **RefreshToken**, **UserPreference** (@ManyToOne LAZY → User; jsonb =
    JsonNode; @PrePersist/@PreUpdate)
  - `domain/recipe/` — **Recipe** (tags jsonb, instructions text ว่าง — ขั้นตอนอยู่ RecipeStep),
    **RecipeStep** / **RecipeIngredient** (@ManyToOne LAZY → Recipe/IngredientMaster)
  - `domain/ingredient/` — **IngredientMaster** (name unique 150)
  - `domain/nutrition/` — **FoodItem** (PK = `@Id String foodSlug`), **FoodNutritionServing**
    (@ManyToOne → FoodItem; 21 nutrient BigDecimal), **IngredientFoodMapping** (@ManyToOne → both)
  - `domain/product/` — **Product** (`ingredient_id` = **raw UUID** nullable, ไม่ใช่ @ManyToOne)
  - `domain/activity/` — **UserActivityLog** / **UserMealLog** (`user_id`/`menu_id` = **raw UUID**)
  - `repository/` — 12 `JpaRepository` + finder เท่าที่ต้องใช้ (`findByName`, `findByIngredientId`,
    `findByUserId`, `findByTokenHash`, `findByRecipeMenuIdOrderBy...`)
  - timestamps DB-default = `@Column(insertable=false, updatable=false)` อ่านอย่างเดียว;
    `@GeneratedValue` UUID PK (Hibernate gen); Lombok `@Getter @Setter @NoArgsConstructor`
  - **verify**: `./mvnw spring-boot:run` (JDK 21) → **`ddl-auto=validate` ผ่านทั้ง 12 entity**, Spring Data
    derive query method ครบ (ไม่มี PropertyReferenceException), `Started BackendApplication in 3.8s` →
    **ไม่เจอ schema/entity mismatch เพิ่ม**
- **4.5 ✅ (2026-09-02)** JWT infra — jjwt 0.12.6 (api/impl/jackson) + `config/{SecurityConfig,JwtProperties}`
  + `security/{JwtService,JwtAuthenticationFilter,AuthPrincipal}` + `service/auth/RefreshTokenService`:
  - **access token** = JWT HS-signed (jjwt เลือก HS384 จาก key 48 bytes), claim `sub`=userId / `email` /
    `typ=access`, อายุ **15 นาที** (`jwt.access-token-ttl` วินาที) — **stateless** ไม่แตะ DB ตอน validate
  - **refresh token** = opaque random 32-byte base64url, เก็บ **SHA-256 hash** ในตาราง `refresh_tokens`,
    อายุ **14 วัน** (`jwt.refresh-token-ttl`), มี `revoked` flag; **rotate ทุกครั้ง** ที่ refresh (revoke ตัวเก่า)
  - `SecurityConfig`: stateless, csrf off, `/api/auth/**` + `/actuator/health` + **`/error`** permitAll
    (ไม่งั้น error dispatch กลายเป็น 401), `anyRequest().authenticated()`, JSON 401/403 entry/denied handler
    (`ErrorResponse`), BCrypt(12), `@EnableMethodSecurity`
  - ⚠️ **gotcha ที่เจอ+แก้**: (1) filter `@Component` → Spring Boot auto-register เป็น top-level servlet
    filter รันก่อน `SecurityContextHolderFilter` → ตัด `@Component` สร้างใน SecurityConfig เอง; (2) ใช้
    `SecurityContextHolder.createEmptyContext()` + `setContext()` ไม่ใช่ `getContext().setAuthentication()`
    (SS6 deferred context); (3) `/error` ต้อง permitAll; (4) exclude `UserDetailsServiceAutoConfiguration`
    (ไม่งั้น log "generated security password" ทุก start)
- **4.6 ✅ (2026-09-02)** Auth API `POST /api/auth/{register,login,refresh,logout}` (`api/auth/` +
  `service/auth/AuthService`):
  - login key = **`email`** (lowercase+trim); register = **auto-login** (201 + `{accessToken, refreshToken,
    tokenType:"Bearer", expiresIn}`); refresh = rotate + access ใหม่; logout = revoke (204)
  - DTO records + `@Valid` (`@Email`, `@Size(min=8)`); manual password check (`passwordEncoder.matches`)
    ไม่ผ่าน `AuthenticationManager`
  - **verify loop จริง (curl)**: register 201 → protected+token 404 (auth ผ่าน) / no-token 401 → login 200
    → refresh 200 (rotate) → old-refresh 401 → new-access 404 (auth ผ่าน) → logout 204 → refresh-after-logout
    401 → dup-register 409 → wrong-pw 401 → validation 400 — **ครบทุกเคส** (DB rows: refresh_tokens revoked
    ถูกต้องหลัง rotate + logout)
- **4.7** Preference API: `POST /api/preferences` (+ `GET /api/preferences`) map เข้า `user_preference`
  — `frontend/src/app/preference.service.ts` เรียก endpoint นี้อยู่แล้ว
- **4.8** Global exception handling — **เริ่มแล้วบางส่วน** (`exception/GlobalExceptionHandler` + `ErrorResponse`
  `{error, message, timestamp}`, จับ validation/409/401×2). ที่เหลือ: ครอบ exception อื่น + พิจารณายกเป็น
  RFC 9457 problem+json — skill `rest-api-conventions` / `problem-details-rfc9457`
- **4.9** unit + slice tests; `./mvnw test` ผ่าน

- **4.10 ✅ (2026-09-02)** **API docs — springdoc-openapi / Swagger UI (เปิดตลอด)**:
  - dep `org.springdoc:springdoc-openapi-starter-webmvc-ui:2.8.9` (pin)
  - `config/OpenApiConfig` — `@OpenAPIDefinition` (title "Meal Recommendation API" v1, `security =
    @SecurityRequirement("bearerAuth")` global) + `@SecurityScheme(name="bearerAuth", HTTP bearer JWT)`
  - SecurityConfig permitAll: `/swagger-ui.html`, `/swagger-ui/**`, `/v3/api-docs/**`
  - `AuthController` — `@Tag(name="Auth")` + **`@SecurityRequirements`** (class-level, ล้าง global lock —
    `@Operation` วาง class ไม่ได้); controller อื่นที่ public (browse) ใช้แบบเดียวกัน
  - **verify**: `GET /v3/api-docs` 200 (title/version ถูก, `securitySchemes: [bearerAuth]`,
    `security: [{bearerAuth:[]}]` global), `/swagger-ui/index.html` 200, `/api/auth/*` มี `security: []`
    (ไม่มี lock) — auth loop ยังทำงาน

- **4.11 ✅ (2026-09-02)** **Profile API + BMI** (`api/profile/` + `service/profile/`):
  - ⚠️ **ไม่ทำ V4** — `users` (V1) มี `height_cm`/`weight_kg` NUMERIC(5,2) อยู่แล้ว (+ age/gender/
    activity_level/diet_goal/diet_type/allergies); `User.java` map ครบ → ใช้คอลัมน์เดิม
  - `service/profile/BmiCategory` — enum + `classify(BigDecimal)` เกณฑ์ **WHO Asia-Pacific** (comment ชัดว่า
    ไม่ใช่สากล 25/30): `<18.5` UNDERWEIGHT (น้ำหนักน้อย) / `<23` NORMAL (ปกติ) / `<25` OVERWEIGHT (ท้วม) /
    `≥25` OBESE (อ้วน)
  - `api/profile/dto/BmiInfo.from(heightCm, weightKg)` — `bmi = weight / (height/100)²` ปัด 1 ตำแหน่ง
    (BigDecimal HALF_UP), **on-the-fly ทุก request** ไม่มี column/cache; height/weight ว่างหรือ ≤0 → `null`
  - `GET /api/profile/me` (auth) → `ProfileResponse` (email, displayName, age, gender, activityLevel,
    dietGoal, dietType, allergies, heightCm, weightKg, **bmi**: `{value, category, categoryLabelTh,
    basis:"asia", disclaimer}` | null)
  - `PATCH /api/profile/me` (auth) — `UpdateProfileRequest` ทุก field optional (non-null = update),
    `@DecimalMin/Max` height/weight, `@Min/Max` age; ไม่มี email/password; ล้าง allergies ด้วย `[]`
  - userId จาก `@AuthenticationPrincipal AuthPrincipal` (principal = AuthPrincipal จาก JWT filter)
  - `disclaimer` = `"ค่า BMI เป็นเพียงข้อมูลอ้างอิงเบื้องต้น ไม่ใช่คำวินิจฉัยหรือคำแนะนำทางการแพทย์"`
  - **verify (curl)**: no-token 401 · GET → email set, อื่น null, bmi null · PATCH h170/w65 → bmi 22.5
    NORMAL, displayName/age/allergies set · GET ซ้ำ = persist ใน users · w90 → 31.1 OBESE · w45 → 15.6
    UNDERWEIGHT · h10 invalid → 400 · Thai fields UTF-8 ถูก (disclaimer ตรง expected) · Swagger Profile tag
    inherit global lock
  - **open question (ยังไม่ตัดสิน — เก็บใน 5.1 spec)**: เอา BMI ไปปรับ recommendation (5.1) ไหม?
    - **A. display-only** — โชว์เฉย ไม่แตะ scoring. ข้อดี: simple/safe, ไม่เข้าเขตคำแนะนำแพทย์, engine
      deterministic, `diet_goal` มี intent ชัดกว่าอยู่แล้ว. ข้อเสีย: เสีย personalization "BMI สูง→เมนูแคลต่ำ"
    - **B. feed เข้า 5.1 scoring** — BMI≥25→ลดน้ำหนักเมนูแคลสูง ฯลฯ. ข้อดี: personalize จริง ตรงจุดประสงค์แอป.
      ข้อเสีย: **ต้องมี calorie ต่อเมนู** ซึ่งอ่อน (2.3 parked, `ingredient_food_mapping` ว่าง → เมนูส่วนใหญ่
      ไม่มีตัวเลขแคล), เสี่ยงกลายเป็นคำแนะนำกึ่งแพทย์, test ยาก, ซ้ำกับ `diet_goal`
    - **เสนอ: A ตอนนี้; พิจารณา B หลัง Phase 8.1a (มีข้อมูลโภชนาการเมนู)**

---

## Phase 5 — Backend: Rule-based recommendation engine (deterministic, ไม่ใช้ LLM)

- **5.1** `service/recommendation`: input = user preference (taste / foodtype / budget จาก
  preference flow) + activity log → query `recipe` / `recipe_ingredient` / nutrition → scoring + filter
  → **structured DTO** (เมนูที่เลือก + เหตุผลที่เลือก + สารอาหารรวม)
  - **budget filter** (แก้ spec 2026-09-02): `user_preference.price_min`/`price_max` (มี schema แล้ว,
    frontend step3-budget เขียนอยู่) → กรอง/จัดอันดับเมนูตาม **ราคารวมวัตถุดิบโดยประมาณ** =
    Σ ราคาสินค้าที่ match ได้ของวัตถุดิบในเมนู
  - **⚠️ open question (ตัดสินตอนลงมือ 5.1 — มีตัวเลือกพร้อม trade-off)**: ~50% ของวัตถุดิบไม่มี exact
    product match (Phase 2.2) → คิดราคาครบทุกเมนูไม่ได้
    - **(a) ประมาณเฉพาะส่วนที่ match + บอกชัด** "ราคาโดยประมาณ ไม่รวมวัตถุดิบ N ชนิด" แล้วยังกรองด้วย
      partial sum — เสี่ยง underestimate → เมนูเกินงบหลุดเข้ามา
    - **(b) coverage threshold** — กรองงบเฉพาะเมนูที่ราคาครอบคลุม ≥X% ของวัตถุดิบ; ต่ำกว่านั้น = ตัดออก
      หรือแยกโชว์ "ประเมินราคาไม่ได้"
    - **(c) bucket-proxy pricing** — วัตถุดิบที่ไม่ match ใช้ median ราคาสินค้าในหมวดของมันแทน — ครอบคลุมกว่า
      แต่หยาบ
    - **(d) hybrid** — (b) gate ความน่าเชื่อ + (c) เติมช่องว่าง + (a) disclosure เสมอ
    - sub-question: ใช้ `product.price` (ราคาปัจจุบัน) หรือ `original_price`? วัตถุดิบ→หลายสินค้า ใช้ราคาไหน
      (min / median)?
    - **+ open question จาก 4.11**: เอา BMI มาปรับ scoring ไหม (A display-only / B feed-in — ดู 4.11)
- **5.2** endpoints: `GET /api/recommendations`, `GET /api/menus/random`, `GET /api/menus/{id}`,
  `GET /api/history`, `GET /api/analysis` (สรุปโภชนาการจาก `user_meal_log`)
- **5.3** activity logging service → เขียน `user_activity_log` ทุก SEARCH / VIEW / LIKE / SAVE / DISLIKE
- **5.4** unit test เต็ม (deterministic ไม่มี LLM) — พัฒนา/ทดสอบได้ก่อน Phase 6 เสร็จ
- **5.5** (ฟีเจอร์ใหม่ 2026-09-02) **Category API** — ใช้ตอน ingredient ไม่มี exact product match
  (`match_type = category_fallback` จาก Phase 2.4):
  - `GET /api/categories` — **ย้ายนิยามหลักไป Phase 5.6** (endpoint เดียวกัน ใช้ทั้ง browse filter +
    fallback link) — **6 buckets** (ไม่ใช่ 7): MEAT/PRODUCE/DAIRY_EGG/DRY_STAPLE/SEASONING/OIL
  - `GET /api/categories/{slug}` → list `product` ในหมวดนั้น (join `product.category` → bucket → slug;
    paging / sort by price) — **ส่วนนี้เป็นของ 5.5 โดยเฉพาะ**
  - endpoint recommendation ที่คืน ingredient list ต้องแนบ `match_type` + `fallback_category_slug`
    ต่อ ingredient เพื่อให้ frontend เลือกว่าจะลิงก์ไปสินค้าตรง ๆ หรือหน้า category

- **5.6** (ฟีเจอร์ใหม่ 2026-09-02) **Browse / Search API — public, read-only (ไม่ต้อง login)**
  - **pagination**: `?page=0&size=20` (0-indexed, Spring convention); default size 20, **max 100** (clamp);
    `?sort=field,dir` (whitelist field ต่อ endpoint); response = **custom `PageResponse<T>`**
    `{content, page, size, totalElements, totalPages, hasNext}` — ไม่ใช้ Spring `Page` JSON ดิบ
    (shape เปลี่ยนข้าม Boot version)
  - **search** (`?search=`): **`ILIKE '%term%'`** บน `recipe.menu_name` / `ingredient_master.name`
    (FTS `to_tsvector('simple')` tokenize ไทยไม่ได้ → ใช้ ILIKE; 711/1769 แถว seq-scan เร็ว).
    upgrade path (note เฉย ๆ): `pg_trgm` GIN index ถ้าข้อมูลโต 10-100×
  - **tags filter** (`?tags=แกง,เผ็ด`) บน `recipe.tags` jsonb (มี `idx_recipe_tags gin`):
    `tags @> CAST(:json AS jsonb)` = **AND** (มีครบทุก tag), option `?tagsMatch=any` → `tags ?| array[...]`.
    impl = **native query ต่อ list endpoint** (nullable params `:search`/`:tagsJson` + `countQuery`,
    Pageable ใช้ได้) — ไม่ใช้ Criteria (`@>` บน jsonb ลำบากใน Criteria)
  - **endpoints + DTO**:
    - `GET /api/recipes` (`page,size,sort,search,tags,tagsMatch`) → `PageResponse<RecipeSummary>`
      `{id, menuName, tags[], imageUrl, servings, prepTimeMinutes, cookTimeMinutes, source}`
    - `GET /api/recipes/{id}` → `RecipeDetail` = summary + `{description, ingredients:[{ingredientId, name,
      quantity, unit, quantityText, position}], steps:[{stepNumber, instruction}]}` (order by position /
      step_number); 404 ถ้าไม่พบ
    - `GET /api/ingredients` (`page,size,sort,search,category`) → `PageResponse<IngredientSummary>`
      `{id, name, category}`; `category` = bucket **code** (MEAT/...) validate กับ enum → 400 ถ้าผิด.
      **ต้องทำ Phase 3.7 (backfill `ingredient_master.category`) ก่อน**
    - `GET /api/ingredients/{id}` → `IngredientDetail` `{id, name, category, products:[ProductDto]}`
      (`product.ingredient_id = :id`); 404 ถ้าไม่พบ
    - `GET /api/ingredients/{id}/products` (`page,size,sort,minPrice,maxPrice`) → `PageResponse<ProductDto>`
      `{productId, productName, source, category, price, originalPrice, imageUrl, sourceUrl}`;
      `WHERE ingredient_id=:id AND (:minPrice IS NULL OR price>=:minPrice) AND (:maxPrice IS NULL OR
      price<=:maxPrice) ORDER BY price NULLS LAST`
    - `GET /api/tags` → `string[]` — `SELECT DISTINCT jsonb_array_elements_text(tags) ... ORDER BY`
    - `GET /api/categories` → `CategoryDto[]` **(canonical — รวมของ 5.5)**:
      `[{code:"MEAT", slug:"meat-seafood", labelTh:"เนื้อสัตว์ & อาหารทะเล", ingredientCount, productCount}]`
      × 6 buckets
  - **security / layer**: ทุกอันเป็น GET + `permitAll` (SecurityConfig เพิ่ม `/api/recipes/**`,
    `/api/ingredients/**`, `/api/tags`, `/api/categories/**`); `api/browse/` → `service/browse/` →
    repo (`@Query` native เพิ่มใน repo เดิม / read-repo ใหม่); DTO ใน `api/browse/dto/`; ไม่ leak entity;
    `@Tag` + `@Operation(security={})` สำหรับ Swagger (public)

---

## Phase 6 — Backend: LLM phrasing layer (Qwen3.5 9B ผ่าน Ollama)

- **6.1** `llm/LlmClient` interface (provider-agnostic) + `OllamaLlmClient` impl →
  `POST http://localhost:11434/v1/chat/completions` (OpenAI-compatible), model Qwen3.5 9B (Q4_K_M)
- **6.2** config ใน `application.yml` + `.env`: base URL, model name, **timeout** (inference อาจช้า),
  **max context tokens**
- **6.3** `PromptBuilder`: รับ structured output จาก Phase 5 → context ที่**จำกัดขนาด** (เฉพาะเมนู
  ที่เลือก + field จำเป็น) + system prompt บังคับ:
  > "ตอบโดยใช้เฉพาะข้อมูลที่ให้มาใน context เท่านั้น ห้ามเติมข้อมูลจากความรู้อื่นใด ๆ
  > ถ้าข้อมูลที่ให้มาไม่พอจะตอบ ให้บอกว่าไม่มีข้อมูลตรงกับที่ถาม แทนที่จะเดาหรือแต่งคำตอบขึ้นมาเอง"
- **6.4** หน้าที่ LLM: แปลง structured → ข้อความไทยธรรมชาติ **เท่านั้น** — ห้ามเลือกเมนู / เติมข้อมูล
- **6.5** **Validation layer**: ตรวจ output ก่อนส่งผู้ใช้ — ชื่อเมนู/ตัวเลขที่ LLM พูดถึงต้องมีใน input
  ที่ส่งไป; ไม่ผ่าน → fallback เป็น template ข้อความจาก structured data ตรง ๆ
- **6.6** timeout / error → fallback ไป rule-based text เสมอ
- **6.7** task เฉพาะสำหรับ context / prompt size management (นับ/จำกัด token, ตัดข้อมูลส่วนเกิน)
- **6.8** integration test ด้วย mock `LlmClient` (CI ไม่ยิง Ollama จริง)
- **6.9** wire เข้า `GET /api/recommendations` (flag เปิด/ปิด LLM ได้)

---

## Phase 7 — Frontend: build out + backend integration

- **7.1** `environment.ts` + base API URL + HTTP interceptor แนบ JWT header
  (`auth.service.ts` มี `getToken()` แล้ว)
- **7.1b** แก้ auth contract → email: `auth.service.ts` `login(email, password)` ส่ง `{email, password}`
  (เดิม `{username, password}`); `login.component.ts` + `login.component.html` เปลี่ยน field
  `username` → `email` (input `type="email"`); logic JWT / `saveToken` / `syncToBackend` คงเดิม
- **7.2** `register.component`: ทำฟอร์มจริง (email + password) + เรียก `AuthService.register()`
- **7.3** route guard (`canActivate`) สำหรับหน้า protected (`history`, `analysis`)
- **7.4** `reccommend` (route `ask-ai`) ↔ `GET /api/recommendations` — แสดงข้อความจาก LLM + การ์ดเมนู
- **7.5** `random` ↔ `GET /api/menus/random`
- **7.6** `history` ↔ `GET /api/history`
- **7.7** `analysis` ↔ `GET /api/analysis` (กราф/สรุปโภชนาการ) — skill `dataviz`
- **7.8** ยืนยัน preference flow ทำงานกับ backend จริง (endpoint จาก 4.7)
- **7.9** ยืนยัน auth flow ต้นทาง–ปลายทางกับ backend จริง (email login ตาม 4.6 / 7.1b):
  login → รับ token → interceptor แนบ header → เรียก endpoint ที่ต้อง auth ได้
- **7.10** (optional) rename โฟลเดอร์ `reccommend` → `recommend` + แก้ route/import ที่อ้างชื่อนี้
- **7.11** (ฟีเจอร์ใหม่ 2026-09-02) **หน้า "เรียกดูตามหมวดหมู่"** (category browse page):
  - route ใหม่ `/category/:slug` (standalone component ใหม่ใต้ `pages/`) ↔ `GET /api/categories/{slug}` (จาก 5.5)
  - ใน `reccommend` (7.4): ต่อ ingredient ที่ `match_type = category_fallback` แสดงลิงก์ "ดูสินค้าในหมวด …"
    ชี้ไป `/category/{fallback_category_slug}` (ไม่ใช่ลิงก์ออกเว็บนอก); `exact` → ลิงก์การ์ดสินค้าตรง;
    `none` → ไม่แสดงลิงก์
  - (optional) index page `/category` list ทุกหมวด ↔ `GET /api/categories`

---

## Phase 8 — งานท้าย ๆ / polish

- **8.1** **nutrition coverage check**: หลัง DB loading ดู % ของ recipe ที่ ingredient-match มีข้อมูล
  โภชนาการครบ — ถ้าต่ำเกินไป (เมนูส่วนใหญ่ไม่มี nutrition match) พิจารณากลับไป scrape CalforLife เพิ่ม
  (rebuild scraper จาก 1.8 + resume จาก checkpoint)
- **8.1a** = **Phase 2.3 ที่ parked** — ingredient_master ↔ CalforLife `food_item` → `ingredient_food_mapping`:
  - **เหตุที่เลื่อนมาที่นี่** (ตัดสินใจ 2026-09-02): CalforLife มี `food_name_th` แค่ **184 / 2 449 (8%)**
    ที่เหลือเป็นชื่อ USDA อังกฤษล้วน → Thai↔English fuzzy ทำไม่ได้ (0 lexical overlap). 92% ของ nutrition
    data เข้าไม่ถึง — เป็นปัญหา **ข้อมูล ไม่ใช่ algorithm** และขึ้นกับ 8.1 ว่าจะ resume scrape ไหม
    (ถ้า scrape เพิ่ม สัดส่วน th/en เปลี่ยน → matching ต้องรื้อ)
  - **ทางเลือกที่พิจารณาไว้แล้ว** (ไม่ต้องสืบใหม่): (A) Thai-name only reuse 2.2 gates → ~80–120 matches
    (~6% coverage); (B) A + hand-curated Thai→USDA dict สำหรับ top ~60 ingredients by occurrence →
    +~50 matches; (C) เลื่อน ← **เลือกอันนี้**
  - เมื่อกลับมาทำ: output `ingredient_food_map.csv` (top-3 ต่อ D5) + `match_confidence` + `verified=false`
    + `match_via` (th_name | en_dict); reuse `match_products` gate/scorer machinery
- ~~**8.2** `requirements.txt` location~~ → **เสร็จแล้ว** (2026-09-02): `git mv` ไป `scraper/requirements.txt`
- **8.3** เขียน `README.md` (ตอนนี้ว่าง) + วิธีรันครบ 3 ส่วน; seed / demo data
- **8.4** (ถ้ายังไม่ทำใน 0.2) `git init` + เนื้อหา `.gitignore` จริง
- **8.5** E2E smoke test ทั้ง flow — skill `webapp-testing` (Playwright)

---

## Pending decisions (ถามเจ้าของก่อนทำ — AGENTS.md §6)

- ~~**P1** ยุบ config `.properties` + `.yml`~~ → **ตัดสินใจแล้ว**: `application.yml` หลัก + `.env`
  เก็บ secret, `ddl-auto=validate` (ดู 4.0–4.1)
- ~~**P2** ที่อยู่ `requirements.txt`~~ → **ตัดสินใจแล้ว** (2026-09-02): ย้ายไป `scraper/requirements.txt` (ดู 8.2)
- ~~**P3** auth identity (`username` vs `email`)~~ → **ตัดสินใจแล้ว**: ใช้ `email`, ไม่แก้ schema
  (ดู 4.6, 7.1b)
- **P4** ที่ตั้ง DB loader: Python (`scraper/processing/load/`) หรือ Spring `batch/` → กระทบ 3.2
- **P5** `food_database.xlsx`: workbook รวมทุกแหล่ง หรือแยกไฟล์ต่อแหล่ง → กระทบ 1.3 / 1.5 / 1.7
- **P6** เวลาเริ่ม DB loading จริง (AGENTS.md §4.5) → กระทบ Phase 3

---

## Verification (ต่อ phase)

| Track | วิธีตรวจ |
|---|---|
| Scraper | `python -m scraper.processing.clean.<x>_clean` แล้วเทียบ row count กับ raw; profiling verdict READY |
| Backend | `./mvnw test`; `./mvnw spring-boot:run` ต่อ postgres ใน docker; ยิง endpoint ด้วย curl / Postman |
| DB loading | dry-run report + `SELECT count(*)` เทียบ CSV ต่อ CSV; ตรวจ FK integrity |
| LLM | mock-client unit test + manual test ยิง Ollama local; ตรวจ validation layer จับ hallucination ได้ |
| Frontend | `ng serve` + `ng test`; manual click-through ทั้ง flow; Playwright (skill `webapp-testing`) |
