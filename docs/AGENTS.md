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

```
Food Project/
  scraper/            # Python — เก็บ/ประมวลผลข้อมูลดิบ
    scrapers/
      base_scraper.py
      recipe_site_a.py
      nutrition_db.py
    processing/
      clean_data.py
      ingredient_matcher.py
      nutrition_lookup.py
      profiling.py
    data/
      raw/{recipe,ingredient,nutrition}
      cleaned/
      profiling/
    config.py
    main.py
  backend/            # Java Spring Boot (Maven) + PostgreSQL (Flyway migrations)
  frontend/           # (รายละเอียดเพิ่มทีหลัง)
  database/
    schema.sql
    migrations/
  docs/
    AGENTS.md         # ไฟล์นี้
    PLAN.md           # แผนงานละเอียด
    PROGRESS.md       # log ความคืบหน้า — ต้องอัปเดตทุกครั้งที่ทำงานเสร็จ
```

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
- **Frontend**: ยังไม่เริ่ม/รายละเอียดยังไม่ระบุ

## 4. กติกาการทำงาน (สำคัญ — agent ต้องทำตามทุกครั้ง)

1. **ก่อนเริ่มงานทุกครั้ง**: อ่าน `docs/PROGRESS.md` ก่อน เพื่อรู้ว่าทำอะไรไปแล้ว ค้างอะไรอยู่
2. **ทำงานเสร็จแต่ละ task**: ต้อง append บันทึกลง `docs/PROGRESS.md` ทันที — ห้ามรอสะสมหลาย task แล้วค่อยจด
   รูปแบบบันทึก:
   ```
   ## YYYY-MM-DD
   - [ไฟล์/โมดูลที่แก้] — สรุปสั้นๆ ว่าทำอะไร ทำไม
   ```
3. **ห้ามแก้ `database/schema.sql` หรือ migration ที่ apply ไปแล้ว** โดยไม่แจ้งเจ้าของโปรเจกต์ก่อน
   ถ้าต้องเปลี่ยน schema ให้สร้าง migration ใหม่แทนการแก้ของเดิม
4. **Python ทั้งหมดต้องรันผ่าน venv** ของโปรเจกต์ ห้ามติดตั้ง package แบบ global
5. **Scraper output ปัจจุบันคือ .xlsx เท่านั้น** — ห้ามเขียนโค้ด insert เข้า DB จริงในตอนนี้
   เว้นแต่จะได้รับคำสั่งชัดเจนว่าถึงเวลาทำ DB loading แล้ว
6. **ห้ามลบ/เขียนทับข้อมูลใน `data/raw/`** โดยไม่ backup — ข้อมูลดิบมีค่า ใช้เวลา scrape นาน
7. **ก่อนเริ่ม task ใหญ่หรือ refactor ใหญ่**: สรุปแผนสั้นๆ ให้เจ้าของโปรเจกต์ confirm ก่อนลงมือจริง
8. **เขียนโค้ดแบบ modular** ตามโครงสร้างที่มีอยู่แล้ว (scrapers/, processing/) อย่าสร้างไฟล์ลอยนอกโครงสร้าง

## 5. คำสั่งที่ใช้บ่อย (เติมรายละเอียดจริงเมื่อ agent สำรวจโปรเจกต์แล้ว)

```bash
# activate venv
source scraper/venv/bin/activate   # ปรับ path ตามจริง

# รัน scraper
python scraper/main.py

# backend (Maven)
cd backend && ./mvnw spring-boot:run
```

## 6. สิ่งที่ยังไม่ตัดสินใจ / ต้องคุยกับเจ้าของโปรเจกต์ก่อน

- รายละเอียด frontend framework/stack
- ตอน DB loading จริง จะ map ข้อมูลจาก .xlsx เข้า schema ยังไง (ingredient matching ระหว่าง 3 แหล่งข้อมูล)
- รูปแบบ/ขอบเขตของ LLM integration (โมเดลไหน, prompt design, จะเก็บ user activity log ยังไง)