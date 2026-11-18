# KinRaiDee (กินไรดี) — ระบบแนะนำเมนูอาหารไทย

**KinRaiDee: Thai Meal Recommendation and Eating Behaviour Analysis System**
โครงงานปัญหาพิเศษ (Special Problem)

| รหัสนิสิต | ชื่อ-นามสกุล | ตำแหน่ง | GitHub |
|---|---|---|---|
| 6621600861 | นายทัตพงศ์ ทองยวง | Backend Developer | [@Tatphong-To](https://github.com/Tatphong-To) |
| 6621604807 | นางสาวณัชชา รุนศรี | Frontend Developer | [@natcha-runsri](https://github.com/natcha-runsri) |

🌐 **เว็บไซต์ที่ deploy แล้ว:** <https://kinraidee.tech>

---

## สารบัญ

1. [ภาพรวมของระบบ](#1-ภาพรวมของระบบ)
2. [สถาปัตยกรรมของระบบ](#2-สถาปัตยกรรมของระบบ)
3. [โครงสร้างฐานข้อมูล](#3-โครงสร้างฐานข้อมูล)
4. [เทคโนโลยีที่ใช้ (Tech Stack)](#4-เทคโนโลยีที่ใช้-tech-stack)
5. [กระบวนการทำงานของฟังก์ชันหลัก](#5-กระบวนการทำงานของฟังก์ชันหลัก)
6. [การติดตั้งและรันระบบ](#6-การติดตั้งและรันระบบ)
7. [ภาพรวมการ deploy](#7-ภาพรวมการ-deploy)

---

## 1) ภาพรวมของระบบ

### ที่มาและปัญหา

"มื้อนี้กินอะไรดี" เป็นการตัดสินใจเล็ก ๆ ที่ต้องทำทุกวัน ข้อมูลสูตรอาหาร ราคาวัตถุดิบ และคุณค่าทางโภชนาการกระจายอยู่หลายเว็บไซต์
และเว็บสูตรอาหารทั่วไปไม่ได้คำนึงถึงความชอบ อาหารที่แพ้ หรือสิ่งที่ผู้ใช้กินไปแล้ว

KinRaiDee รวบรวมข้อมูลจาก 3 ประเภทแหล่งข้อมูล ได้แก่ สูตรอาหาร (aroifin.com), สินค้าวัตถุดิบในซูเปอร์มาร์เก็ต (Big C, Lotus's)
และข้อมูลโภชนาการ (CalforLife) แล้วนำมาทำความสะอาดและเชื่อมโยงกัน จากนั้นใช้ข้อมูลชุดนี้แนะนำเมนูและวิเคราะห์พฤติกรรมการกิน
โดย **ระบบคัดเมนูและคำนวณคะแนนด้วยกฎในโค้ด** ส่วนแบบจำลองภาษา (LLM) ทำหน้าที่เลือกจากรายการที่ผ่านกฎแล้วและเรียบเรียงข้อความ
หาก LLM ไม่พร้อมใช้งาน ระบบตอบด้วยข้อความสำรองจาก template แทน

ข้อมูลอ้างอิงในฐานข้อมูล (นับจาก `database/seed/reference.sql.gz`):

| ข้อมูล | จำนวน |
|---|---:|
| เมนูอาหาร (`recipe`) | 711 |
| วัตถุดิบหลัก (`ingredient_master`) | 2,119 |
| สินค้าในซูเปอร์มาร์เก็ต (`product`) — Lotus's 5,813 / Big C 1,378 | 7,191 |
| รายการอาหารที่มีข้อมูลโภชนาการ (`food_item`) | 2,449 |

> ระบบเป็นโปรเจกต์เพื่อการศึกษา ราคาสินค้าที่แสดงเป็นข้อมูล ณ เวลาที่ดึงข้อมูล ไม่ใช่ราคาเรียลไทม์
> และคำแนะนำด้านโภชนาการเป็นข้อมูลเบื้องต้น ไม่ใช่คำแนะนำทางการแพทย์

### วัตถุประสงค์ของระบบ

1. ช่วยผู้ใช้ตัดสินใจเลือกเมนูอาหาร ทั้งแบบสุ่มและแบบพิมพ์ความต้องการเป็นภาษาไทย
2. แนะนำเมนูโดยคำนึงถึงความชอบ อาหารที่แพ้ และข้อจำกัดด้านอาหาร (มังสวิรัติ / เจ)
3. วิเคราะห์พฤติกรรมการกินจากมื้ออาหารที่ผู้ใช้บันทึก พร้อมคำแนะนำด้านโภชนาการเบื้องต้น
4. เชื่อมเมนูกับสินค้าวัตถุดิบในซูเปอร์มาร์เก็ต เพื่อเปรียบเทียบราคา

### กลุ่มผู้ใช้และสิทธิ์

| กลุ่มผู้ใช้ | บทบาท / สิทธิ์ |
|---|---|
| **ผู้มาเยือน (Guest)** | ดูและค้นหาเมนู ดูรายละเอียดเมนูและสินค้าวัตถุดิบ สุ่มเมนู และแชตแนะนำเมนู AI (จำกัดจำนวนครั้งต่อวัน) |
| **สมาชิก (USER)** | ทำได้ทุกอย่างของผู้มาเยือน (โควตามากกว่า) + กดถูกใจเมนู, ตั้งค่าความชอบและอาหารที่แพ้, วิเคราะห์พฤติกรรมการกิน, ดูประวัติและ Dashboard, จัดการบัญชี |
| **ผู้ดูแลระบบ (ADMIN)** | หน้าจัดการระบบ `/admin`: ภาพรวม, จัดการข้อมูลเมนู, จัดการผู้ใช้, ภาพรวมการวิเคราะห์, ตั้งค่าระบบ, ประวัติการแก้ไข |
| **ผู้ประเมินระบบ (REVIEWER)** | เปิดดูหน้าจัดการระบบได้ทุกหน้า แต่แก้ไขไม่ได้ (คำขอแก้ไขทุกแบบตอบ 403) |

| ความสามารถ | Guest | USER | ADMIN | REVIEWER |
|---|:---:|:---:|:---:|:---:|
| ดู / ค้นหาเมนู, รายละเอียดเมนู + สินค้าวัตถุดิบ | ✅ | ✅ | ✅ | ✅ |
| สุ่มเมนู, แชตแนะนำเมนู AI | ✅ (จำกัดโควตา) | ✅ | ✅ | ✅ |
| ถูกใจเมนู, ความชอบ/อาหารที่แพ้ | ❌ | ✅ | ✅ | ✅ |
| วิเคราะห์พฤติกรรมการกิน, ประวัติ, Dashboard | ❌ | ✅ | ✅ | ✅ |
| ดูหน้าจัดการระบบ | ❌ | ❌ | ✅ | ✅ |
| แก้ไขข้อมูลในหน้าจัดการระบบ | ❌ | ❌ | ✅ | ❌ |

### ฟังก์ชันหลักของระบบ

| # | ฟังก์ชัน | รายละเอียด |
|---|---|---|
| 1 | บัญชีผู้ใช้ | สมัคร / เข้าสู่ระบบ (access token JWT + refresh token, "จำฉัน"), ลืมรหัสผ่านด้วย OTP ทางอีเมล, เปลี่ยนอีเมล/รหัสผ่านด้วย OTP, รูปโปรไฟล์ (Cloudinary) |
| 2 | ดูและค้นหาเมนู | รายการเมนู ค้นหา tag/หมวดหมู่ หน้ารายละเอียดเมนู (วัตถุดิบ วิธีทำ) |
| 3 | เปรียบเทียบสินค้าวัตถุดิบ | หน้ารายละเอียดเมนูแสดงสินค้าจาก Big C และ Lotus's ที่จับคู่กับวัตถุดิบของเมนู |
| 4 | สุ่มเมนู | สุ่มเมนูตามความชอบ มีโควตาต่อวัน (ผู้มาเยือนนับด้วย cookie ที่ลงลายมือชื่อ HMAC) และประวัติการสุ่มล่าสุด |
| 5 | แชตแนะนำเมนู AI | พิมพ์ความต้องการเป็นภาษาไทย ระบบแปลงเป็นเงื่อนไข (ความชอบ ข้อห้าม "ไม่เอา…", อาหารที่แพ้, มังสวิรัติ/เจ, มื้อ, จำนวน) คัดกลุ่มเมนู แล้วให้ LLM เลือกและเขียนคำตอบ |
| 6 | ความชอบและอาหารที่แพ้ | ตั้งค่าความชอบ และอาหารที่แพ้ (รวมวัตถุดิบแฝง เช่น กะปิ) ใช้ตัดเมนูในการแนะนำ |
| 7 | ถูกใจเมนู | บันทึกเมนูที่ถูกใจ — ใช้เป็นรายการมื้ออาหารของวันในการวิเคราะห์ |
| 8 | วิเคราะห์พฤติกรรมการกิน | ตรวจรายการมื้อของวัน (เพิ่ม/แก้/ลบได้) → ประมวลผลเบื้องหลัง → คะแนน 4 ด้าน, อาหาร 5 หมู่, BMI, เมนูแนะนำ และคำแนะนำ |
| 9 | ประวัติและ Dashboard | ประวัติผลวิเคราะห์ และแนวโน้มย้อนหลัง 7 / 30 วัน |
| 10 | ระบบผู้ดูแล | ซ่อน/เปิดเมนู, แก้ชื่อสั้น/tag/รูปเมนู (ผ่านชั้นทับ `recipe_override` ไม่แก้ข้อมูลต้นฉบับ ย้อนกลับได้), ระงับบัญชี/เปลี่ยน role, ตั้งค่าโควตา, ประวัติการแก้ไข (ค่าก่อน/หลัง) |
| 11 | รวบรวมข้อมูล (offline) | โปรแกรม Python ดึงข้อมูล → ทำความสะอาด → ตรวจคุณภาพ → จับคู่วัตถุดิบกับสินค้า/โภชนาการ → นำเข้า PostgreSQL |

Backend มี REST API ทั้งหมด **74 endpoints** (นับจาก OpenAPI `/v3/api-docs` ของ backend ที่รันจริง) ดูรายละเอียดได้ที่ Swagger UI `/swagger-ui.html`

---

## 2) สถาปัตยกรรมของระบบ

### แผนภาพสถาปัตยกรรม

```mermaid
flowchart TB
    U["👤 ผู้ใช้<br/>Web Browser"]

    subgraph APP["ระบบ (Docker Compose)"]
        FE["Frontend container<br/>Nginx + Angular 19 (SPA)<br/>proxy /api → backend"]
        BE["Backend container<br/>Spring Boot 3.5 (JDK 21)<br/>REST API · JWT · Flyway"]
        DB[("PostgreSQL 16")]
    end

    subgraph EXT["บริการภายนอก"]
        OL["Ollama (LLM)<br/>qwen3.5:9b<br/>ไม่พร้อม → template"]
        SM["SMTP<br/>(อีเมล OTP)"]
        CL["Cloudinary<br/>(รูปโปรไฟล์ / รูปเมนู)"]
    end

    subgraph ING["การนำเข้าข้อมูล (offline)"]
        WEB["เว็บต้นทาง<br/>aroifin · Big C · Lotus's · CalforLife"]
        PY["Python scraper<br/>clean · profile · match"]
        FILES["ไฟล์ CSV / XLSX"]
        LD["สคริปต์ load"]
    end

    U -- "HTTP(S)" --> FE
    FE -- "REST /api (JSON)" --> BE
    BE -- "JPA / JDBC" --> DB
    BE -. "HTTP" .-> OL
    BE -. "SMTP" .-> SM
    BE -. "HTTPS" .-> CL
    WEB --> PY --> FILES --> LD --> DB
```

- Frontend เป็น SPA ที่ Nginx ใน container เสิร์ฟไฟล์ static และส่งต่อ `/api` ไปยัง backend
- Backend เป็น stateless (JWT) โครงสร้างฐานข้อมูลจัดการด้วย Flyway migration `V1`–`V22` (apply อัตโนมัติตอน backend เริ่มทำงาน)
- กฎการแนะนำและการให้คะแนนอยู่ในไฟล์ YAML (`ai-recommend-rules.yml`, `analysis-rules.yml`, `allergens.yml`) ปรับได้โดยไม่ต้องแก้โค้ด
- Scraper เขียนผลลัพธ์เป็นไฟล์เท่านั้น การเขียนฐานข้อมูลทำผ่านสคริปต์ใน `scraper/processing/load/`
- เส้นประ = บริการเสริม: ไม่ตั้ง Cloudinary → การอัปโหลดรูปตอบ 503 แต่ระบบยังทำงาน, `LLM_PROVIDER=none` → ใช้ template เสมอ

### โครงสร้างโฟลเดอร์ของโปรเจกต์

```text
Special_Problem/
├── README.md
├── docker-compose.yml            # Development: PostgreSQL + pgAdmin
├── docker-compose.dev.yml        # ทั้งระบบแบบ container ในเครื่อง (build image เอง + โหลด seed อัตโนมัติ)
├── .github/workflows/
│   ├── ci.yml                    # CI: backend / frontend / scraper / docker build
│   ├── deploy.yml                # CD: push image ขึ้น GHCR → deploy เข้า VPS → smoke test → rollback ถ้าไม่ผ่าน
│   └── ai-eval.yml               # ประเมินแชต AI กับเว็บจริง (สั่งรันเอง)
├── backend/                      # Spring Boot REST API
│   ├── Dockerfile  pom.xml  checkstyle.xml  .env.example
│   └── src/main/
│       ├── java/com/food/backend/
│       │   ├── api/              # controller + DTO แยกตามโดเมน (auth, browse, random, airecommend, analysis, admin, ...)
│       │   ├── service/          # business logic (airecommend, analysis, allergy, admin, account, ...)
│       │   ├── domain/           # JPA entities
│       │   ├── repository/       # Spring Data JPA
│       │   ├── security/         # JWT filter, สิทธิ์ผู้ใช้
│       │   ├── config/           # Security, OpenAPI, ค่าตั้ง (*Properties)
│       │   └── exception/
│       └── resources/
│           ├── application.yml
│           ├── ai-recommend-rules.yml  analysis-rules.yml  allergens.yml
│           ├── recipe-quality/   # รายการเมนูที่ซ่อนจากการแนะนำ
│           └── db/migration/     # Flyway V1__ … V22__
├── frontend/                     # Angular 19 SPA
│   ├── Dockerfile  nginx.conf  proxy.conf.json
│   └── src/app/
│       ├── pages/                # kinrai (หน้าแรก), homes, recommend (สุ่ม / แชต AI), menu, analysis, profile, admin
│       ├── shared/               # navbar, dialog, menu-image, allergy-picker, ...
│       └── *.service.ts, *.guard.ts, auth.interceptor.ts
├── scraper/                      # Python data pipeline
│   ├── scrapers/                 # recipe/ ingredient/ nutrition/
│   ├── processing/               # clean/ profiling/ export/ match/ load/ images/
│   ├── data/                     # raw / clean / match / audit
│   └── tests/
├── database/
│   ├── seed/reference.sql.gz     # schema + ข้อมูลอ้างอิง (ไม่มีข้อมูลผู้ใช้)
│   ├── fixes/                    # SQL แก้ข้อมูลเมนูผ่านชั้นทับ
│   └── excel/food_database.xlsx  # ผล export ของ scraper
├── deploy/                       # compose ของ production, สคริปต์ deploy/backup/seed, nginx.conf ของ host
├── recipe_images/                # checklist + manifest ของรูปเมนู (ไฟล์รูปไม่อยู่ใน git)
├── tests/
│   ├── e2e/                      # ชุดทดสอบ API + Playwright
│   ├── smoke/                    # smoke test หลัง deploy
│   └── ai-eval/                  # ชุดประเมินแชต AI
└── docs/                         # แผนงาน, บันทึกความคืบหน้า, เอกสารทดสอบ, รายงาน SonarQube
```

---

## 3) โครงสร้างฐานข้อมูล

ฐานข้อมูลมี **28 ตาราง** (ไม่นับ `flyway_schema_history`) สร้างจาก Flyway migration `V1`–`V22`
แผนภาพด้านล่างแสดงเฉพาะความสัมพันธ์หลักและคอลัมน์สำคัญ

```mermaid
erDiagram
    users ||--o{ refresh_tokens : "มี session"
    users ||--o{ user_preference : "ตั้งค่า"
    users ||--o{ user_recipe_likes : "ถูกใจ"
    users ||--o{ user_meal_log : "บันทึกมื้อ"
    users ||--o{ eating_analysis : "วิเคราะห์"
    users ||--o{ random_spin_history : "สุ่ม"
    users ||--o{ ai_recommend_history : "แชต AI"
    recipe ||--o{ recipe_step : "มีขั้นตอน"
    recipe ||--o{ recipe_ingredient : "ใช้"
    ingredient_master ||--o{ recipe_ingredient : "ถูกใช้"
    ingredient_master ||--o{ product : "จับคู่สินค้า"
    ingredient_master ||--o{ ingredient_food_mapping : "จับคู่โภชนาการ"
    ingredient_master ||--o{ ingredient_food_group : "หมู่อาหาร"
    food_item ||--o{ ingredient_food_mapping : ""
    food_item ||--o{ food_nutrition_serving : "ต่อหน่วยบริโภค"
    recipe ||--o| recipe_override : "ชั้นทับของแอดมิน"
    recipe ||--o{ user_recipe_likes : "ถูกถูกใจ"
    user_recipe_likes ||--o{ user_meal_log : "ที่มาของมื้อ"
    eating_analysis ||--o{ eating_analysis_meal : "มื้อที่วิเคราะห์"
    eating_analysis ||--o{ eating_analysis_recommendation : "เมนูแนะนำ"
    users ||--o{ admin_audit_log : "แอดมินแก้ไข"

    users {
        uuid id PK
        varchar username
        varchar email
        varchar password_hash
        varchar role "USER / ADMIN / REVIEWER"
        jsonb allergies
        jsonb food_preferences
        numeric weight_kg
        numeric height_cm
        timestamptz suspended_at
    }
    recipe {
        uuid menu_id PK
        varchar menu_name
        jsonb tags
        text description
        varchar recipe_type
        varchar cdn_image_url
        varchar source_url
    }
    recipe_override {
        uuid menu_id PK,FK
        varchar visibility
        varchar short_name
        jsonb tags
        varchar cdn_image_url
        uuid updated_by FK
    }
    ingredient_master {
        uuid id PK
        varchar name
        varchar category
    }
    recipe_ingredient {
        uuid id PK
        uuid menu_id FK
        uuid ingredient_id FK
        numeric quantity
        varchar unit
    }
    product {
        uuid product_id PK
        uuid ingredient_id FK
        varchar product_name
        numeric price
        varchar source "BigC / Lotus"
    }
    food_item {
        varchar food_slug PK
        varchar food_name_th
    }
    food_nutrition_serving {
        uuid id PK
        varchar food_slug FK
        numeric calories_kcal
        numeric protein_g
        numeric sodium_mg
    }
    user_recipe_likes {
        uuid id PK
        uuid user_id FK
        uuid recipe_id FK
        varchar source
    }
    user_meal_log {
        uuid id PK
        uuid user_id FK
        uuid menu_id FK
        uuid like_id FK
        varchar meal_slot
        date consumed_date
        boolean excluded
    }
    eating_analysis {
        uuid id PK
        uuid user_id FK
        date analysis_date
        varchar status
        numeric bmi
        jsonb food_groups
        int total_score
        text advice
        varchar advice_source
    }
```

| กลุ่ม | ตาราง | คำอธิบาย |
|---|---|---|
| **ผู้ใช้และการยืนยันตัวตน** | `users` | บัญชีผู้ใช้: username, อีเมล, รหัสผ่าน (hash), ข้อมูลร่างกาย, อาหารที่แพ้, ความชอบ, รูปโปรไฟล์, `role`, `suspended_at` (ระงับบัญชี) |
| | `refresh_tokens` | refresh token (เก็บเป็น hash) พร้อมสถานะเพิกถอนและ `remember_me` |
| | `password_reset_otp` | OTP ทางอีเมล (hash) พร้อมวันหมดอายุ จำนวนครั้งที่ลอง และจุดประสงค์ (`purpose`) |
| | `password_reset_token` | token ตั้งรหัสผ่านใหม่หลังยืนยัน OTP |
| | `email_change_ticket` | ตั๋วเปลี่ยนอีเมล (hash) |
| | `user_preference` | ความชอบด้านรสชาติ/ประเภทอาหาร/ช่วงราคา |
| **เมนูและวัตถุดิบ** | `recipe` | เมนูอาหาร: ชื่อ, tag, คำอธิบาย, ประเภท, รูป (Cloudinary + เครดิต), URL ต้นทาง |
| | `recipe_step` | ขั้นตอนวิธีทำ |
| | `recipe_ingredient` | วัตถุดิบของแต่ละเมนู พร้อมปริมาณและหน่วย |
| | `ingredient_master` | รายการวัตถุดิบหลักที่รวมชื่อซ้ำแล้ว |
| | `ingredient_food_group` | หมู่อาหารของวัตถุดิบ (ใช้คำนวณอาหาร 5 หมู่) |
| | `product` | สินค้าจาก Big C / Lotus's ที่จับคู่กับวัตถุดิบ: ชื่อ, ราคา, ราคาเดิม, รูป, ลิงก์ |
| | `food_item` | รายการอาหารที่มีข้อมูลโภชนาการ (CalforLife) |
| | `food_nutrition_serving` | ค่าโภชนาการต่อหน่วยบริโภค (พลังงาน ไขมัน โซเดียม โปรตีน วิตามิน ฯลฯ) |
| | `ingredient_food_mapping` | การจับคู่วัตถุดิบกับข้อมูลโภชนาการ พร้อมค่าความมั่นใจ |
| **การใช้งานของผู้ใช้** | `user_recipe_likes` | เมนูที่ถูกใจ (บันทึก snapshot ความชอบ ณ ตอนกด และที่มา) |
| | `user_meal_log` | มื้ออาหารที่เพิ่มเอง / แก้ไข / ตัดออก ในหน้าตรวจรายการก่อนวิเคราะห์ |
| | `user_activity_log` | ออกแบบไว้ใน V1 สำหรับ log กิจกรรม (`SEARCH`, `VIEW`, `LIKE`, …) — ปัจจุบัน backend ยังไม่เขียนข้อมูลลงตารางนี้ |
| | `random_spin_history` | ประวัติการสุ่มเมนู (สมาชิกหรือผู้มาเยือน) |
| | `random_spin_usage` | ตัวนับโควตาสุ่มต่อวัน |
| | `ai_recommend_history` | เมนูที่แชต AI แนะนำไปแล้ว (ใช้กันแนะนำซ้ำ) |
| | `ai_chat_usage` | ตัวนับโควตาแชต AI ต่อวัน |
| **การวิเคราะห์** | `eating_analysis` | ผลวิเคราะห์ต่อวัน: สถานะ/ขั้นตอน, BMI, หมู่อาหาร, คะแนน 4 ด้าน + คะแนนรวม, ระดับ, คำแนะนำและแหล่งที่มา (LLM / template) |
| | `eating_analysis_meal` | มื้ออาหารที่ใช้ในการวิเคราะห์ครั้งนั้น |
| | `eating_analysis_recommendation` | เมนูแนะนำของผลวิเคราะห์ (เรียงตามลำดับ) |
| **ระบบผู้ดูแล** | `recipe_override` | ชั้นทับของแอดมิน (ซ่อน/เปิด, ชื่อสั้น, tag, รูป + สำเนาเดิมไว้ย้อนกลับ) — ไม่แก้ตาราง `recipe` |
| | `app_setting` | ค่าตั้งที่แอดมินแก้ได้ (เช่นโควตา) — ไม่มีแถว = ใช้ค่าใน `application.yml` |
| | `admin_audit_log` | ประวัติการแก้ไขของแอดมิน (ค่าก่อน/หลังเป็น JSON, เหตุผล) |

---

## 4) เทคโนโลยีที่ใช้ (Tech Stack)

เวอร์ชันอ่านจาก `pom.xml`, `frontend/package-lock.json`, `scraper/requirements.txt`, Dockerfile และ workflow

| ส่วน | เทคโนโลยี | เวอร์ชัน |
|---|---|---|
| **Frontend** | Angular (standalone components) | 19.2.25 |
| | Angular CLI | 19.2.27 |
| | TypeScript | 5.7.3 |
| | RxJS | 7.8.2 |
| | Node.js (build) | 22 |
| **Backend** | Java (source level / JDK ที่ใช้ build และรัน) | 17 / 21 |
| | Spring Boot (Web, Data JPA, Security, Validation, Mail, Actuator) | 3.5.5 |
| | Flyway | ตาม Spring Boot 3.5.5 |
| | JJWT | 0.12.6 |
| | springdoc-openapi (Swagger UI) | 2.8.9 |
| | hypersistence-utils (JSONB) | 3.15.4 |
| | Cloudinary SDK | 2.5.0 |
| | spring-dotenv | 4.0.0 |
| | Maven (wrapper) | 3.9.16 |
| **Database** | PostgreSQL (`postgres:16-alpine`) | 16 |
| **AI** | Ollama + โมเดล `qwen3.5:9b` (ค่าเริ่มต้นของ `LLM_MODEL`) | — |
| **Data pipeline** | Python (CI) | 3.13 |
| | Playwright / BeautifulSoup / pandas / openpyxl | 1.62.0 / 4.15.0 / 3.0.5 / 3.1.5 |
| | requests / RapidFuzz / PyThaiNLP / Pillow | 2.34.2 / 3.14.6 / 5.3.7 / 12.3.0 |
| **Integrations** | SMTP (อีเมล OTP), Cloudinary (รูป) | — |
| **ทดสอบและคุณภาพโค้ด** | JUnit (spring-boot-starter-test) + JaCoCo | JaCoCo 0.8.13 |
| | Checkstyle (maven-checkstyle-plugin / checkstyle) | 3.6.0 / 10.21.4 |
| | Karma / Jasmine | 6.4.4 / 5.6.0 |
| | ESLint | 9.39.5 |
| | Playwright (e2e), SonarQube | — |
| **Deploy** | Docker + Docker Compose | — |
| | Nginx ใน container frontend (`nginxinc/nginx-unprivileged`) | 1.27 |
| | Nginx บน VPS (reverse proxy) + HTTPS (certbot) | — |
| | GitHub Actions + GitHub Container Registry (GHCR) | — |

---

## 5) กระบวนการทำงานของฟังก์ชันหลัก

### ภาพรวมการไหลของข้อมูล

```mermaid
flowchart LR
    S["เว็บต้นทาง"] -->|scrape| P["Python<br/>clean · profile · match"] -->|CSV/XLSX → load| D[("PostgreSQL")]
    U["ผู้ใช้"] -->|สุ่ม / ถาม AI / วิเคราะห์| F["Angular"] -->|REST /api| B["Spring Boot"]
    B -->|query| D
    B -->|เมนูที่ผ่านกฎแล้ว / คะแนนที่คำนวณแล้ว| L["Ollama"]
    L -->|ข้อความ| B -->|JSON| F -->|แสดงผล| U
    B -->|บันทึกถูกใจ / ประวัติ / ผลวิเคราะห์| D
```

### ฟังก์ชันที่ 1: แชตแนะนำเมนู AI

1. ผู้ใช้พิมพ์ความต้องการเป็นภาษาไทย เช่น "อยากกินอะไรเผ็ด ๆ ไม่เอาหมู แพ้กุ้ง"
2. Angular เรียก `POST /api/recommend/ai/chat` (ผู้มาเยือนใช้ได้ นับโควตาต่อวันในตาราง `ai_chat_usage`)
3. `ConditionParser` แปลงข้อความเป็นเงื่อนไขตามกฎใน `ai-recommend-rules.yml` — ข้อห้าม อาหารที่แพ้ และมังสวิรัติ/เจ เป็นเงื่อนไขบังคับ ส่วนความชอบใช้ให้คะแนน
4. `PoolBuilder` คัดกลุ่มเมนูที่ผ่านเงื่อนไขจากฐานข้อมูล และ `RotationPicker` กันการแนะนำซ้ำ (`ai_recommend_history`)
5. `AiAnswerWriter` ส่งเมนูที่ผ่านกฎให้ LLM เลือกและเขียนคำตอบ แล้วตรวจคำตอบ (เช่น เลือกนอกรายการ, เอ่ยถึงอาหารที่แพ้) — ไม่ผ่านหรือ LLM ไม่พร้อม → ใช้ template
6. ระบบบันทึกเมนูที่แนะนำ และส่งคำตอบพร้อมการ์ดเมนูกลับไปแสดง

```mermaid
sequenceDiagram
    actor U as ผู้ใช้
    participant F as Angular
    participant B as Spring Boot
    participant D as PostgreSQL
    participant L as Ollama
    U->>F: พิมพ์ "อยากกินเผ็ด ๆ ไม่เอาหมู"
    F->>B: POST /api/recommend/ai/chat
    B->>D: ตรวจ/เพิ่มโควตา (ai_chat_usage)
    B->>B: ConditionParser → เงื่อนไข
    B->>D: คัดเมนูตามเงื่อนไข (PoolBuilder)
    D-->>B: เมนูที่ผ่านกฎ
    B->>L: เมนูที่ผ่านกฎ + ข้อความผู้ใช้
    alt LLM ตอบและผ่านการตรวจ
        L-->>B: เมนูที่เลือก + ข้อความ
    else ล่ม / หมดเวลา / ไม่ผ่านการตรวจ
        B->>B: template สำรอง
    end
    B->>D: บันทึก ai_recommend_history
    B-->>F: คำตอบ + การ์ดเมนู
    F-->>U: แสดงคำแนะนำ
```

### ฟังก์ชันที่ 2: วิเคราะห์พฤติกรรมการกิน

1. สมาชิกเปิดหน้า `/analysis/review` → `GET /api/analyses/review` แสดงรายการมื้อของวัน (เมนูที่ถูกใจ + ที่เพิ่มเอง − ที่ตัดออก)
2. ผู้ใช้แก้รายการได้ (`POST/PATCH/DELETE /api/analyses/review/meals…` → `user_meal_log`) แล้วตอบแบบสอบถามและยืนยัน
3. `POST /api/analyses` สร้างงานวิเคราะห์ (`eating_analysis`) แล้ว `AnalysisRunner` ประมวลผลแบบ asynchronous
4. หน้า `/analysis/processing/:id` เรียก `GET /api/analyses/{id}/status` ทุก 1.5 วินาที และแสดงขั้นตอนตามสถานะจริง
5. Backend คำนวณ BMI, อาหาร 5 หมู่ และคะแนน 4 ด้าน **ด้วยโค้ด** ตาม `analysis-rules.yml` แล้วให้ LLM เขียนคำแนะนำ (`AdviceChecker` ตรวจเนื้อหาหมู่อาหาร — ไม่ผ่าน → template)
6. เมื่อสถานะเป็น `DONE` ไปหน้า `/analysis/result/:id` (`GET /api/analyses/{id}`) — ผลนี้ใช้ต่อในหน้าประวัติและ Dashboard

```mermaid
sequenceDiagram
    actor U as สมาชิก
    participant F as Angular
    participant B as Spring Boot
    participant D as PostgreSQL
    participant L as Ollama
    U->>F: ยืนยันรายการมื้อของวัน
    F->>B: POST /api/analyses
    B->>D: INSERT eating_analysis (status = กำลังประมวลผล)
    B-->>F: id
    par ประมวลผลเบื้องหลัง (AnalysisRunner)
        B->>B: คำนวณ BMI · หมู่อาหาร · คะแนน
        B->>L: ขอคำแนะนำจากผลที่คำนวณแล้ว
        L-->>B: ข้อความ (หรือ template)
        B->>D: UPDATE eating_analysis (DONE)
    and poll ทุก 1.5 วิ
        F->>B: GET /api/analyses/{id}/status
        B-->>F: ขั้นตอนปัจจุบัน
    end
    F->>B: GET /api/analyses/{id}
    B-->>F: คะแนน · หมู่อาหาร · เมนูแนะนำ · คำแนะนำ
    F-->>U: แสดงผลวิเคราะห์
```

### ฟังก์ชันที่ 3: สุ่มเมนู

1. ผู้ใช้เปิด `/recommend/random` → `GET /api/recommend/random/quota` แสดงสิทธิ์ที่เหลือของวัน
2. กดสุ่ม → `POST /api/recommend/random/spin` — ผู้มาเยือนนับโควตาด้วย cookie `kr_anon` ที่ลงลายมือชื่อ HMAC (`ANON_ID_SECRET`), สมาชิกนับตามบัญชี (`random_spin_usage`)
3. Backend สุ่มจากเมนูที่แสดงได้ (ไม่รวมเมนูที่ซ่อน / ไม่ใช่มื้ออาหาร) ตามความชอบ แล้วบันทึก `random_spin_history`
4. สมาชิกกดถูกใจเมนูที่สุ่มได้ (`POST /api/recipes/{id}/like`) → เมนูนี้เข้ารายการมื้อของวันสำหรับการวิเคราะห์

### ฟังก์ชันที่ 4: สมัครสมาชิกและเข้าสู่ระบบ

1. สมัครด้วย username, อีเมล และรหัสผ่าน (`POST /api/auth/register`) — รหัสผ่านเก็บเป็น BCrypt hash
2. `POST /api/auth/login` ได้ access token (JWT) และ refresh token — frontend เก็บใน `localStorage` เมื่อเลือก "จำฉัน" หรือ `sessionStorage` เมื่อไม่เลือก; backend เก็บ refresh token เป็น hash ใน `refresh_tokens`
3. `auth.interceptor.ts` แนบ JWT กับทุกคำขอ และขอ token ใหม่ผ่าน `POST /api/auth/refresh` เมื่อหมดอายุ
4. ทุกคำขอ backend อ่าน role และสถานะระงับบัญชีจากฐานข้อมูล (cache ในหน่วยความจำ 30 วินาที และล้างทันทีเมื่อแอดมินแก้) — การระงับบัญชีหรือลดสิทธิ์จึงมีผลโดยไม่ต้องรอ token หมดอายุ
5. ลืมรหัสผ่าน: `forgot-password` → OTP ทางอีเมล → `verify-otp` → `reset-password`

---

## 6) การติดตั้งและรันระบบ

### สิ่งที่ต้องมี

- **Docker Desktop** (Docker Compose)
- **JDK 21** — Lombok ยังไม่รองรับ JDK 24 ขึ้นไป และ `pom.xml` บังคับช่วง `[17, 24)` ด้วย maven-enforcer-plugin
- **Node.js 22** และ npm
- *(ไม่บังคับ)* **Ollama** + `ollama pull qwen3.5:9b` — ถ้าไม่มี ให้ตั้ง `LLM_PROVIDER=none` ระบบจะตอบด้วย template
- *(ไม่บังคับ)* **Mailpit** สำหรับรับอีเมล OTP ในเครื่อง

### ตัวแปรสภาพแวดล้อม (`backend/.env`)

คัดลอก `backend/.env.example` เป็น `backend/.env` แล้วใส่ค่าของตัวเอง (`backend/.env` อยู่ใน `.gitignore`) — ค่าด้านล่างเป็นตัวอย่างปลอมทั้งหมด

| ตัวแปร | ตัวอย่าง | หมายเหตุ |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/mealrec` | ให้ตรงกับพอร์ตที่ `docker-compose.yml` เปิด (5432) |
| `DB_USERNAME` / `DB_PASSWORD` | `mealrec_user` / `your_db_password_here` | ค่าเดียวกับใน `docker-compose.yml` |
| `JWT_SECRET` | `your_base64_secret_at_least_32_bytes` | **ต้องตั้ง (ไม่มีค่าเริ่มต้น)** — สร้างด้วย `openssl rand -base64 48` |
| `ANON_ID_SECRET` / `IP_HASH_SECRET` | `your_random_secret_here` | กุญแจ HMAC ของ cookie ผู้มาเยือน / hash IP |
| `MAIL_HOST` / `MAIL_PORT` | `localhost` / `1025` | ไม่ตั้ง = `localhost:1025` (Mailpit) |
| `MAIL_USERNAME` / `MAIL_PASSWORD` | `your_email@example.com` / `your_app_password_here` | |
| `MAIL_SMTP_AUTH` / `MAIL_STARTTLS` / `MAIL_FROM` | `true` / `true` / `KinRai <your_email@example.com>` | |
| `CLOUDINARY_URL` | `cloudinary://your_api_key:your_api_secret@your_cloud_name` | ไม่ตั้ง = อัปโหลดรูปตอบ 503 |
| `LLM_PROVIDER` | `ollama` หรือ `none` | `none` = ใช้ template เสมอ |
| `OLLAMA_BASE_URL` / `LLM_MODEL` | `http://localhost:11434` / `qwen3.5:9b` | |
| `LLM_TIMEOUT` / `LLM_KEEP_ALIVE` / `LLM_WARMUP` | `45s` / `30m` / `true` | |

### แบบที่ 1: รันแต่ละส่วนในเครื่อง (development)

**1. เปิด PostgreSQL**

```bash
docker compose up -d postgres
```

> `docker-compose.yml` ใช้รหัสผ่านสำหรับพัฒนาเท่านั้น และเปิดพอร์ต 5432 — ถ้าเครื่องมี PostgreSQL อื่นใช้พอร์ตนี้อยู่ ให้ map พอร์ตอื่นด้วย `docker-compose.override.yml` แล้วแก้ `DB_URL` ให้ตรง
> ปิดชั่วคราวด้วย `docker compose stop` — ห้ามใช้ `down -v` เพราะจะลบ volume ข้อมูล

**2. โหลดข้อมูลอ้างอิง** (ทำครั้งเดียวกับฐานข้อมูลว่าง **ก่อน** เปิด backend ครั้งแรก — seed มี schema ถึง V21 และข้อมูลเมนู/วัตถุดิบ/สินค้า/โภชนาการ ไม่มีข้อมูลผู้ใช้)

```bash
gunzip -c database/seed/reference.sql.gz | docker exec -i mealrec-postgres psql -U mealrec_user -d mealrec
```

**3. ตั้งค่าและรัน backend** → http://localhost:8080 (Swagger UI: http://localhost:8080/swagger-ui.html)

```bash
cd backend
cp .env.example .env      # แก้ค่าตามตารางด้านบน
./mvnw spring-boot:run    # Flyway apply migration ที่เหลือ (V22) อัตโนมัติ
```

**4. รัน frontend** → http://localhost:4200 (`proxy.conf.json` ส่ง `/api` ไปที่ `localhost:8080`)

```bash
cd frontend
npm ci
npm start
```

**5. (ไม่บังคับ) รับอีเมล OTP ในเครื่อง** — ดูอีเมลที่ http://localhost:8025

```bash
docker run -d --rm --name mailpit -p 1025:1025 -p 8025:8025 axllent/mailpit
```

**6. (ไม่บังคับ) ตั้งผู้ดูแลระบบคนแรก** — สมัครสมาชิกผ่านหน้าเว็บก่อน แล้วรัน (ไม่เปิดเว็บเซิร์ฟเวอร์ ทำงานเสร็จแล้วปิดเอง)

```bash
cd backend
./mvnw -q spring-boot:run -Dspring-boot.run.arguments="--app.admin.grant=<username>"
```

### แบบที่ 2: รันทั้งระบบด้วย Docker

`docker-compose.dev.yml` build image ของ backend และ frontend เอง มี PostgreSQL ของตัวเอง (ไม่เปิดพอร์ตออกนอก)
และ **โหลด `database/seed/reference.sql.gz` ให้อัตโนมัติ** ตอนสร้าง volume ครั้งแรก — ต้องมี `backend/.env` ก่อน

```bash
cp backend/.env.example backend/.env
docker compose -f docker-compose.dev.yml up -d --build
```

| URL | |
|---|---|
| http://localhost:8190 | เว็บ (frontend + `/api` ผ่าน Nginx) |
| http://localhost:8180 | backend โดยตรง |

ปิดด้วย `docker compose -f docker-compose.dev.yml stop` — ลบทั้งหมดรวมข้อมูลด้วย `docker compose -f docker-compose.dev.yml down -v`
(backend ใน container เรียก Ollama ของเครื่องผ่าน `host.docker.internal:11434`)

### การทดสอบ

```bash
# Backend: เทสต์ + JaCoCo coverage gate + Checkstyle (ต้องเปิดฐานข้อมูลที่โหลด seed แล้ว)
cd backend && ./mvnw -B -ntp verify

# Frontend: lint → ตรวจ breakpoint ของ CSS → production build → unit test + coverage
cd frontend && npm run lint && npm run check:breakpoints \
  && npx ng build --configuration production \
  && npx ng test --watch=false --browsers=ChromeHeadless --code-coverage

# Scraper (ใน virtualenv ของ scraper: pip install -r scraper/requirements.txt)
python -m unittest discover -s scraper/tests -t .
```

ชุดทดสอบ e2e (API + Playwright) อยู่ที่ `tests/e2e/` — วิธีรันดู `tests/e2e/README.md`

---

## 7) ภาพรวมการ deploy

```mermaid
flowchart LR
    DEV["push เข้า main"] --> CI["CI (ci.yml)<br/>backend · frontend · scraper · docker build"]
    CI -- "ผ่านทุก job" --> CD["Deploy (deploy.yml)"]
    CD --> GHCR["build + push image<br/>GHCR (tag sha-xxxxxxx)"]
    CD -- "SSH" --> VPS["VPS<br/>deploy.sh up"]
    VPS --> SMK{"smoke test"}
    SMK -- "ผ่าน" --> OK["บันทึกเป็นเวอร์ชันล่าสุดที่ใช้ได้"]
    SMK -- "ไม่ผ่าน" --> RB["rollback เวอร์ชันก่อนหน้า"]
```

- **CI** (`ci.yml`) รันเมื่อ push / pull request เข้า `main`: backend `mvnw verify` บนฐานข้อมูลที่โหลด seed (เทสต์ + JaCoCo + Checkstyle) และ smoke test แบบ `LLM_PROVIDER=none`,
  frontend lint + build + test + coverage, scraper unittest และ build Docker image ทั้งสองตัว
- **Deploy** (`deploy.yml`) ทำงานเมื่อ CI ผ่านทุก job บน `main` (หรือสั่งเอง): build และ push image ขึ้น GHCR → SSH เข้า VPS รัน `deploy/deploy.sh`
  → smoke test เว็บจริง → ไม่ผ่านจะ rollback เป็นเวอร์ชันก่อนหน้าอัตโนมัติ
- บน VPS ใช้ `deploy/docker-compose.yml` (postgres + backend + frontend) โดย backend/frontend ผูกพอร์ตเฉพาะ `127.0.0.1` และมี Nginx ของเครื่องรับ HTTP/HTTPS (certbot) แล้วส่งต่อเข้า container
- ไฟล์ `.env` ของ production สร้างบนเซิร์ฟเวอร์ด้วย `deploy/make-env.sh` (ตัวอย่างค่าใน `deploy/.env.example`) — ค่า secret ไม่อยู่ใน repo
- ตั้งเซิร์ฟเวอร์ครั้งแรก, โหลด seed, สำรองข้อมูล และ rollback ดูรายละเอียดที่ `deploy/README.md`

> ⚠️ ไฟล์ `.env` รหัสผ่าน และ API key ไม่ถูก commit ลง repo — ใช้ `backend/.env.example` / `deploy/.env.example` เป็นแม่แบบ
