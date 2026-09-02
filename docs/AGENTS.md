# AGENTS.md — คู่มือสำหรับ AI Agent ที่ทำงานในโปรเจกต์นี้

> ไฟล์นี้เป็น "source of truth" หลักสำหรับ agent ทุกตัว (Claude Code, Codex, Cursor, ฯลฯ)
> `CLAUDE.md` ที่ root เป็นแค่ไฟล์ชี้มาอ่านไฟล์นี้ ไม่ต้องแก้ 2 ที่

---

## 1. เป้าหมายโปรเจกต์

ระบบแนะนำเมนูอาหาร (ปัญหาพิเศษ/senior project) ที่ใช้ LLM ช่วยแนะนำเมนู/วัตถุดิบให้ผู้ใช้ที่ตัดสินใจไม่ถูก
โดยมีการ scrape ข้อมูลเมนู วัตถุดิบ และโภชนาการจากเว็บภายนอก มาประมวลผลและเชื่อมโยงกัน แล้วให้ LLM
ใช้ข้อมูลนี้ตอบคำถามผู้ใช้ วิเคราะห์ประวัติการกิน/ค้นหา และให้คำแนะนำด้านโภชนาการเบื้องต้น
(ไม่ใช่ RAG แบบเต็มรูปแบบ แต่ทำงานในลักษณะใกล้เคียงกัน)

## 2. โครงสร้างโปรเจกต์

> **สำคัญ**: โครงสร้างด้านล่างนี้คือ "โครงสร้างที่ควรจะเป็น" (reference structure) ไม่ใช่สิ่งที่การันตีว่าตรงกับของจริงในโปรเจกต์เสมอไป
> **ก่อนเริ่มงานทุกครั้งที่เกี่ยวกับไฟล์/โฟลเดอร์ ให้ agent ทำตามลำดับนี้เสมอ:**
> 1. **อ่าน** โครงสร้างจริงในโปรเจกต์ (เช่น `find`, `tree`, หรือ list directory) ก่อนแก้ไขหรือสร้างไฟล์ใดๆ
> 2. **ตรวจสอบ** ว่าตรงกับโครงสร้างอ้างอิงด้านล่างหรือไม่ — ไฟล์อยู่ผิดที่, โฟลเดอร์ซ้ำซ้อน, ไฟล์ลอยนอกโครงสร้าง, ชื่อไม่ตรง convention ฯลฯ
> 3. **ถ้าตรงกันอยู่แล้ว** ทำงานต่อได้ตามปกติ
> 4. **ถ้าไม่ตรงกัน** ให้สรุปสิ่งที่พบ + แผนการแก้ไข/ย้ายไฟล์ ให้เจ้าของโปรเจกต์ confirm ก่อน (ตามกติกาข้อ 7) แล้วจึงลงมือย้าย/แก้จริง
> 5. **ห้าม** สร้างไฟล์ใหม่ทับซ้อนกับของเดิมโดยไม่ตรวจสอบก่อนว่ามีอยู่แล้วหรือยัง

### โครงสร้างอ้างอิง (reference structure)

อัปเดตล่าสุดให้ตรงกับของจริงในโปรเจกต์ (ณ ตอนที่เขียน) — ถ้า agent สำรวจแล้วพบว่าเบี่ยงเบนไปอีก ให้ทำตามข้อ 4 ด้านบน

```
Special_Problem-add-agent-planning/   # working dir (branch: Tatphong-Update)
  docker-compose.yml   # postgres + pgadmin — อยู่ที่ root (orchestrate ทุก service)
  README.md            # ยังว่าง (PLAN 8.3)
  .gitignore
  CLAUDE.md            # ไฟล์สั้นๆ ชี้มาอ่าน docs/AGENTS.md (@docs/AGENTS.md) — อยู่ที่ root
  database/
    excel/food_database.xlsx   # ปลายทาง export ของ build_database.py (multi-sheet: recipes/products/nutrition)
  scraper/             # Python — เก็บ/ประมวลผลข้อมูลดิบ
    scrapers/
      base_scraper.py
      ingredient/{bigc.py, lotus.py}   # makro.py = stub ว่าง (รอลบ Phase 0.5)
      nutrition/{calforlife.py}        # ไฟล์ว่างใน branch นี้ — โค้ดจริง 1249 บรรทัดอยู่ origin/main (PLAN 1.8)
      recipe/{aroifin.py}              # wongnai.py = dead code, import พัง (รอลบ Phase 0.5)
    processing/         # แยกตามขั้นตอน (clean → profile → export → match)
      clean/{aroifin_clean.py, lotus_clean.py, bigc_clean.py, calforlife_clean.py, product_common.py}
      profiling/{profile_clean.py}   # data-quality gate: clean CSV vs schema (READY/NOT READY)
      export/{build_database.py, _workbook.py}   # รวมทุก clean CSV → food_database.xlsx (โมดูลเดียว)
      match/{build_ingredient_master.py, match_products.py, build_resolution.py}   # Phase 2: master + product match + resolution (offline)
      load/{db_loader.py, quantity.py}   # Phase 3: โหลด clean+match CSV → Postgres (dry-run default)
    data/
      raw/
        ingredient/{bigc_raw.xlsx, lotus_raw.xlsx}
        nutrition/{calforlife_raw.xlsx, calforlife_checkpoint.json}
        recipe/{aroifin_raw.xlsx}
      clean/
        recipe/aroifin/{recipes.csv, recipe_ingredients.csv, recipe_steps.csv, ingredients.csv}
        ingredient/{lotus, bigc}/products.csv
        nutrition/calforlife/{food_items.csv, food_nutrition_servings.csv}
      match/{ingredient_master.csv, ingredient_alias.csv,        # Phase 2.1
             ingredient_product_map.csv, ingredient_product_candidates.csv,
             ingredient_product_gated.csv,                        # Phase 2.2
             ingredient_resolution.csv, ingredient_product_review.csv}   # Phase 2.4
    config.py
    main.py
    requirements.txt   # deps ของ scraper (ย้ายมาจาก root — P2, 2026-09-02)
    __init__.py
    # ไม่มี scraper/docker-compose.yml, scraper/.venv (ยังไม่ได้สร้าง — PLAN 1.1)
  backend/             # Java Spring Boot 3.5.5 (Maven, Java 17) + PostgreSQL (Flyway migrations)
    pom.xml, mvnw, mvnw.cmd
    src/main/java/com/food/backend/
      BackendApplication.java
      domain/user/User.java            # มีแค่ domain นี้ (ยังไม่ตรง schema, ไม่มี getter/setter)
      repository/UserRepository.java
      api/                             # ว่าง (ไฟล์ 0-byte 'controller' ลบแล้ว Phase 0.4)
      # planned ยังไม่มีจริง: batch/ config/ context/ dto/ exception/ llm/ service/
    src/main/resources/
      db/migration/{V1__init_meal_recommendation_schema.sql,
                    V2__recipe_ingredient_allow_repeat_per_position.sql,
                    V3__recipe_step_and_quantity_text.sql}   # apply แล้วถึง v3 (Flyway CLI ผ่าน docker)
      application.properties, application.yml   # ค่าชนกัน — PLAN 4.1 จะยุบเหลือ yml + .env
  frontend/            # Angular 19 (standalone components)
    src/app/pages/
      homes/{analysis, history, home, login, random, reccommend, register}/
      kinrai/
      preference/{step1-taste, step2-foodtype, step3-budget}/
    src/app/{auth.service.ts, preference.service.ts, app.component.ts, app.routes.ts, app.config.ts}
    public/images/{banner, food-types, main}/
  docs/
    AGENTS.md         # ไฟล์นี้ (source of truth)
    PLAN.md           # แผนงานละเอียด (Phase 0–8)
    PROGRESS.md       # log ความคืบหน้า — ต้องอัปเดตทุกครั้งที่ทำงานเสร็จ
```

> หมายเหตุ: `database/schema.sql` แยกต่างหากที่เคยระบุไว้ก่อนหน้านี้ไม่มีอยู่จริงแล้ว —
> schema ปัจจุบันจัดการผ่าน Flyway migration ใน `backend/src/main/resources/db/migration/` เท่านั้น
> โฟลเดอร์ `database/` ตอนนี้ใช้เก็บ `excel/food_database.xlsx` (ผลลัพธ์ export จาก scraper) เท่านั้น

> หากพบว่าโครงสร้างจริงเบี่ยงเบนไปจากนี้อย่างมีเหตุผล (เช่น มีการปรับปรุงระหว่างทาง) ให้เสนอ **แก้ไข reference structure ในไฟล์นี้ด้วย** พร้อมแจ้งเหตุผล ไม่ใช่ปล่อยให้เอกสารกับของจริงไม่ตรงกันเรื่อยๆ

## 3. สถานะปัจจุบัน (อัปเดตล่าสุด: ดู PROGRESS.md)

- **Scraper**: กำลังทำ 3 แหล่งข้อมูลคู่ขนานกัน
  - **Aroifin** (aroifin.com) → เมนู/สูตรอาหาร (recipe) — ดึงตาม tag/category
  - **Lotus's** (lotuss.com) และ **Big C** (bigc.co.th) → วัตถุดิบ (ingredient) — สองแหล่งคู่กัน
  - **CalforLife** (calforlife.com/th/calories/food) → โภชนาการ (nutrition) — ~337 หน้า
  - (ก่อนหน้านี้เคยพิจารณา Wongnai Cooking เป็นแหล่ง recipe และเจอ backend API
    `wongnai.com/_api/v1.6/cooking/recipes` — ปัจจุบันแหล่งหลักคือ Aroifin แทน)
- **Output**: ตอนนี้ scraper export เป็น **.xlsx** ก่อน ยังไม่โหลดเข้า database
  (การโหลดเข้า DB เลื่อนไปทำท้ายสุดของโปรเจกต์)
- **Backend**: มี schema PostgreSQL ผ่าน Flyway migration (`V1`) แล้ว — **12 ตาราง**:
  `users, refresh_tokens, user_preference, recipe, ingredient_master, recipe_ingredient,
  food_item, food_nutrition_serving, ingredient_food_mapping, product, user_activity_log,
  user_meal_log`
  domain layer มีจริงแค่ `domain/user` (`User.java` — ยังไม่ตรง schema, ไม่มี getter/setter) +
  `repository/UserRepository.java`; package `api/` ว่าง (มีไฟล์ `controller` ขนาด 0 byte ผิดปกติ);
  package `batch, config, context, dto, exception, llm, service` **ยังไม่ได้สร้าง** (planned ใน PLAN Phase 4–6)
  ยังไม่มี controller/service/DTO/security config/LLM code; ไม่มี library JWT ใน `pom.xml`
- **Frontend**: เริ่มแล้ว (Angular) — มีหน้า/feature: `home, login, register, history, analysis, random,
  reccommend` (หมายเหตุ: สะกดขาด c — "reccommend" ควรเป็น "recommend", แก้ตอนไหนก็ได้ที่สะดวก),
  `kinrai` (feature ถามว่ากินอะไรดี), และ flow ตั้งค่าความชอบ `preference/{step1-taste, step2-foodtype, step3-budget}`
  มี `auth.service.ts` และ `preference.service.ts` แล้ว

## 4. กติกาการทำงาน (สำคัญ — agent ต้องทำตามทุกครั้ง)

1. **ก่อนเริ่มงานทุกครั้ง**: อ่าน `docs/PROGRESS.md` ก่อน เพื่อรู้ว่าทำอะไรไปแล้ว ค้างอะไรอยู่
2. **ทำงานเสร็จแต่ละ task**: ต้อง append บันทึกลง `docs/PROGRESS.md` ทันที — ห้ามรอสะสมหลาย task แล้วค่อยจด
   รูปแบบบันทึก:
   ```
   ## YYYY-MM-DD
   - [ไฟล์/โมดูลที่แก้] — สรุปสั้นๆ ว่าทำอะไร ทำไม
   ```
3. **ห้ามแก้ไฟล์ migration ที่ apply ไปแล้วใน `backend/src/main/resources/db/migration/`** โดยไม่แจ้งเจ้าของโปรเจกต์ก่อน
   ถ้าต้องเปลี่ยน schema ให้สร้าง migration ใหม่ (เช่น `V2__...sql`) แทนการแก้ของเดิม
4. **Python ทั้งหมดต้องรันผ่าน venv** ของโปรเจกต์ ห้ามติดตั้ง package แบบ global
5. **Scraper output ปัจจุบันคือ .xlsx เท่านั้น** — ห้ามเขียนโค้ด insert เข้า DB จริงในตอนนี้
   เว้นแต่จะได้รับคำสั่งชัดเจนว่าถึงเวลาทำ DB loading แล้ว
6. **ห้ามลบ/เขียนทับข้อมูลใน `data/raw/`** โดยไม่ backup — ข้อมูลดิบมีค่า ใช้เวลา scrape นาน
7. **ก่อนเริ่ม task ใหญ่หรือ refactor ใหญ่**: สรุปแผนสั้นๆ ให้เจ้าของโปรเจกต์ confirm ก่อนลงมือจริง
8. **เขียนโค้ดแบบ modular** ตามโครงสร้างที่มีอยู่แล้ว (scrapers/, processing/) อย่าสร้างไฟล์ลอยนอกโครงสร้าง

## 5. คำสั่งที่ใช้บ่อย (เติมรายละเอียดจริงเมื่อ agent สำรวจโปรเจกต์แล้ว)

> ⚠️ **Backend / Maven ต้องรันด้วย JDK 21 เท่านั้น** — เครื่องนี้ตั้ง `JAVA_HOME` เป็น JDK 26 เป็น default
> ซึ่ง **Lombok (annotation processor) ยังไม่รองรับ** (พึ่ง `com.sun.tools.javac` internals ที่เปลี่ยนใน JDK 24+)
> ทุกคำสั่ง `./mvnw ...` ให้ prefix: `JAVA_HOME="C:/Program Files/Java/jdk-21" ./mvnw ...`
> (มี jdk-21 ติดตั้งที่ `C:\Program Files\Java\jdk-21`). `pom.xml` มี `maven-enforcer-plugin`
> `requireJavaVersion [17,24)` กันไว้ — ถ้า build ด้วย JDK ผิดจะ fail ทันทีพร้อมข้อความบอก

```bash
# activate venv (scraper)
source scraper/.venv/Scripts/activate    # Windows Git Bash

# รัน scraper / matching / DB load
python -m scraper.main --clean --export
python -m scraper.main --match
python -m scraper.processing.load.db_loader          # dry-run
python -m scraper.processing.load.db_loader --commit

# backend (Maven) — ต้องใส่ JAVA_HOME=JDK 21
cd backend && JAVA_HOME="C:/Program Files/Java/jdk-21" ./mvnw -B -ntp compile
cd backend && JAVA_HOME="C:/Program Files/Java/jdk-21" ./mvnw -B -ntp spring-boot:run

# postgres (docker) — DB mealrec / user mealrec_user / pass mealrec_pass @ localhost:5432
docker compose up -d postgres
docker exec -it mealrec-postgres psql -U mealrec_user -d mealrec
# Flyway CLI (apply migration โดยไม่ผ่าน backend):
#   docker run --rm --network special_problem-add-agent-planning_default \
#     -v "<abs>/backend/src/main/resources/db/migration:/flyway/sql:ro" flyway/flyway:10 \
#     -url=jdbc:postgresql://mealrec-postgres:5432/mealrec -user=mealrec_user -password=mealrec_pass migrate
```

## 6. สิ่งที่ยังไม่ตัดสินใจ / ต้องคุยกับเจ้าของโปรเจกต์ก่อน

- ตอน DB loading จริง จะ map ข้อมูลจาก .xlsx เข้า schema ยังไง (ingredient matching ระหว่าง 3 แหล่งข้อมูล)
- รูปแบบ/ขอบเขตของ LLM integration (โมเดลไหน, prompt design, จะเก็บ user activity log ยังไง)
- การเชื่อม frontend (Angular) กับ backend API จริง (auth flow, endpoint ที่ต้องมี)

## 7. สิ่งที่ต้องตรวจสอบก่อนดำเนินการต่อ

- **`docker-compose.yml` และ `requirements.txt`**: ตรวจแล้ว (2026-09-02) — ไม่ซ้ำกัน
  `docker-compose.yml` อยู่ที่ root (orchestrate ทุก service); `requirements.txt` ย้ายจาก root
  มาไว้ `scraper/requirements.txt` แล้ว (P2, 2026-09-02) — จบประเด็นนี้
- ชื่อโฟลเดอร์ frontend `reccommend` สะกดขาด c (ควรเป็น `recommend`) — ปล่อยไว้ก็ได้ถ้ายังไม่อยากรื้อ routing/import ที่อ้างชื่อนี้อยู่ แต่ควรรู้ไว้ก่อนขยายฟีเจอร์ต่อ