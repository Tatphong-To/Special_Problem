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
Food Project/
  scraper/            # Python — เก็บ/ประมวลผลข้อมูลดิบ
    scrapers/
      base_scraper.py
      ingredient/{bigc.py, lotus.py}
      nutrition/{calforlife.py}
      recipe/{aroifin.py}
    processing/        # แยกตามขั้นตอน × ตามแหล่งข้อมูล
      clean/{aroifin_clean.py, ...}
      export/{aroifin_export.py, ...}
      profiling/
    data/
      raw/{ingredient/{bigc_raw.xlsx, lotus_raw.xlsx}, nutrition/, recipe/{aroifin_raw.xlsx}}
      clean/{recipe/aroifin/{recipes.csv, recipe_ingredients.csv, recipe_steps.csv, ingredients.csv}, ...}
    config.py
    main.py
    docker-compose.yml  # ตรวจสอบว่าซ้ำกับตัวที่ root หรือไม่ (ดูข้อ 7)
    requirements.txt    # ตรวจสอบว่าซ้ำกับตัวที่ root หรือไม่ (ดูข้อ 7)
  backend/            # Java Spring Boot (Maven) + PostgreSQL (Flyway migrations)
    src/main/java/com/food/backend/
      api/ batch/ config/ context/ dto/ exception/ llm/ repository/ service/
      domain/user/User.java
      repository/UserRepository.java
      BackendApplication.java
    src/main/resources/
      db/migration/V1__init_meal_recommendation_schema.sql
      application.properties, application.yml
  frontend/           # Angular
    src/app/pages/
      homes/{analysis, history, home, login, random, reccommend, register}/
      kinrai/
      preference/{step1-taste, step2-foodtype, step3-budget}/
    src/app/{auth.service.ts, preference.service.ts, app.component.ts, app.routes.ts, app.config.ts}
  docs/
    AGENTS.md         # ไฟล์นี้ (source of truth)
    CLAUDE.md         # ไฟล์สั้นๆ ที่ import AGENTS.md เข้ามา (ใช้ @docs/AGENTS.md syntax)
    PLAN.md           # แผนงานละเอียด
    PROGRESS.md       # log ความคืบหน้า — ต้องอัปเดตทุกครั้งที่ทำงานเสร็จ
```

> หมายเหตุ: `database/schema.sql` แยกต่างหากที่เคยระบุไว้ก่อนหน้านี้ไม่มีอยู่จริงแล้ว —
> schema ปัจจุบันจัดการผ่าน Flyway migration ใน `backend/src/main/resources/db/migration/` เท่านั้น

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
- **Backend**: มี schema PostgreSQL ผ่าน Flyway migration แล้ว มีตาราง
  `users, refresh_tokens, recipe, ingredient_master, recipe_ingredient, food_item,
  food_nutrition_serving, ingredient_food_mapping, product, user_activity_log, user_meal_log`
  โครงสร้าง package เริ่มวางแล้ว: `api, batch, config, context, dto, exception, llm, repository, service`
  domain layer เริ่มที่ `domain/user` (มี `User.java`, `UserRepository.java`) — domain อื่น (recipe, ingredient ฯลฯ) ยังไม่สร้าง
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

```bash
# activate venv
source scraper/.venv/bin/activate   # Windows: scraper\.venv\Scripts\activate

# รัน scraper
python scraper/main.py

# backend (Maven)
cd backend && ./mvnw spring-boot:run
```

## 6. สิ่งที่ยังไม่ตัดสินใจ / ต้องคุยกับเจ้าของโปรเจกต์ก่อน

- ตอน DB loading จริง จะ map ข้อมูลจาก .xlsx เข้า schema ยังไง (ingredient matching ระหว่าง 3 แหล่งข้อมูล)
- รูปแบบ/ขอบเขตของ LLM integration (โมเดลไหน, prompt design, จะเก็บ user activity log ยังไง)
- การเชื่อม frontend (Angular) กับ backend API จริง (auth flow, endpoint ที่ต้องมี)

## 7. สิ่งที่ต้องตรวจสอบก่อนดำเนินการต่อ

- **`docker-compose.yml` และ `requirements.txt` ดูเหมือนมีอยู่ทั้งที่ root ของโปรเจกต์และใน `scraper/`**
  — ก่อนแก้ไขไฟล์ใดไฟล์หนึ่ง ให้ตรวจสอบก่อนว่าเป็นไฟล์ซ้ำจริงหรือมีเนื้อหาต่างกันโดยตั้งใจ
  ถ้าซ้ำจริง แนวทางคือ: `docker-compose.yml` ควรอยู่ที่ root (orchestrate ทุก service),
  `requirements.txt` ควรอยู่ใน `scraper/` เท่านั้น — แต่ห้ามลบ/รวมไฟล์เองโดยไม่แจ้งเจ้าของโปรเจกต์ก่อน
- ชื่อโฟลเดอร์ frontend `reccommend` สะกดขาด c (ควรเป็น `recommend`) — ปล่อยไว้ก็ได้ถ้ายังไม่อยากรื้อ routing/import ที่อ้างชื่อนี้อยู่ แต่ควรรู้ไว้ก่อนขยายฟีเจอร์ต่อ