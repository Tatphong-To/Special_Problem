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
Special_Problem/      # working dir (branch: Natcha-Update)
  docker-compose.yml   # postgres + pgadmin — อยู่ที่ root (orchestrate ทุก service)
  docker-compose.override.yml   # local เท่านั้น (.git/info/exclude) — postgres เป็น 5434 (5432 = PostgreSQL 18 native, 5433 = IT Project) ดูหัวข้อ "พอร์ตของโปรเจกต์"
  docker-compose.dev.yml   # ทั้งระบบแบบ container ในเครื่อง (build เอง, project kinrai-dev, volume ของตัวเอง; เว็บ 8190 / backend 8180) — ไม่แตะ docker-compose.yml
  .gitattributes       # *.sh, deploy/**, Dockerfile, compose, workflow = LF เสมอ
  .github/workflows/{ci.yml, deploy.yml}   # CI (push/PR เข้า main): mvn verify บน seed (เทสต์ + JaCoCo gate + Checkstyle) + LLM none smoke,
                       #   ESLint + ng build + ng test (coverage gate) + scraper unittest + docker build;
                       # Deploy (CI ผ่านทุก job บน main / สั่งเอง): push GHCR sha-<7> → SSH VPS → deploy.sh up → smoke → last_good / rollback
  deploy/              # production บน VPS — README.md = ขั้นตอนทั้งหมด
    docker-compose.yml # compose production (image จาก GHCR, พอร์ต 127.0.0.1 เท่านั้น) — Deploy copy ไป ~/app ทุกครั้ง
    deploy.sh          # บน VPS: up <sha-tag> / mark-good / rollback / status (image tag :deployed, ~/app/.last_good_tag)
    .env.example, make-env.sh (--llm none|ollama), restore-seed.sh, backup-db.sh, nginx.conf (Nginx ของเครื่อง VPS)
    export-seed.sh     # (ในเครื่อง) DB → database/seed/reference.sql.gz
  README.md            # เอกสารโครงการภาษาไทย (ภาพรวม, สถาปัตยกรรม, ER, tech stack, วิธีรัน, deploy)
  .gitignore
  CLAUDE.md            # ไฟล์สั้นๆ ชี้มาอ่าน docs/AGENTS.md (@docs/AGENTS.md) — อยู่ที่ root
  database/
    excel/food_database.xlsx   # ปลายทาง export ของ build_database.py (multi-sheet: recipes/products/nutrition)
    seed/reference.sql.gz   # schema (ถึง Flyway ล่าสุด) + ข้อมูลอ้างอิงเท่านั้น ไม่มีผู้ใช้ — ใช้ตั้ง VPS, CI, docker-compose.dev.yml (สร้างด้วย deploy/export-seed.sh)
    fixes/*.sql        # แก้ข้อมูลเมนูผ่าน recipe_override + audit log (admin_id NULL = script) — โหมดทดลอง ROLLBACK / -v apply=1, รันซ้ำได้;
                       #   ใช้ทั้ง DB ในเครื่องและ VPS (deploy/README.md) — เจ้าของอนุมัติก่อน apply (กติกาข้อ 4.5)
    backup/            # local เท่านั้น (.git/info/exclude) — pg_dump/CSV สำรองก่อนแก้ข้อมูลใน DB
  scraper/             # Python — เก็บ/ประมวลผลข้อมูลดิบ
    db.py              # ต่อ Postgres ของทุกสคริปต์ (API แบบ psycopg2 ผ่าน docker exec psql — psycopg2 ถูก Windows บล็อก)
    scrapers/
      base_scraper.py
      ingredient/{bigc.py, lotus.py}
      nutrition/{calforlife.py}
      recipe/{aroifin.py}              # + rescrape(urls) ดึงใหม่เฉพาะ URL ที่ระบุ
    processing/         # แยกตามขั้นตอน (clean → profile → export → match → load)
      clean/{aroifin_clean.py, lotus_clean.py, bigc_clean.py, calforlife_clean.py, product_common.py}
      profiling/{profile_clean.py,         # data-quality gate: clean CSV vs schema (READY/NOT READY)
                 recipe_consistency.py,    # ตรวจเมนูใน DB: ชื่อ ↔ คำอธิบาย/รูป/วัตถุดิบ/วิธีทำ → data/audit/
                 aroifin_source_check.py,  # เทียบจำนวนวัตถุดิบ/วิธีทำบนเว็บกับ raw (ยิงเว็บ, อ่านอย่างเดียว)
                 food_group_preview.py,    # ทดลองคำนวณหมู่อาหารของทุกเมนู (อ่าน DB อย่างเดียว) → data/audit/
                 non_meal_recipes.py}      # เมนูที่ไม่ใช่มื้ออาหาร (ของหวาน เครื่องดื่ม ค็อกเทล ขนมขบเคี้ยว) → backend recipe-quality/non-meal-recipes.txt
      export/{build_database.py, _workbook.py}   # รวมทุก clean CSV → food_database.xlsx (โมดูลเดียว)
      match/{build_ingredient_master.py, match_products.py, build_resolution.py,   # Phase 2: master + product match + resolution (offline)
             build_food_groups.py}   # จัดอาหาร 5 หมู่ให้ ingredient_master (กฎคำสำคัญ + LLM Ollama, cache) → ingredient_food_group.csv
      load/{db_loader.py,       # Phase 3: โหลดครั้งแรก (INSERT, dry-run default); --update-categories, --food-groups
            recipe_refresh.py,  # refresh เมนูที่มีอยู่แล้ว — UPDATE คง menu_id, แทนที่ step/ingredient (dry-run default)
            demo_analyses.py,   # ข้อมูลสาธิต: ผลวิเคราะห์ย้อนหลังของบัญชีที่ระบุ (is_demo, V17) — สร้าง/ลบ (dry-run default)
            recipe_images.py,   # รูปเมนูของเรา → Cloudinary kinrai/recipes + recipe.cdn_image_url/image_credit (V18, dry-run default)
            admin_test_users.py, # บัญชีทดสอบ KTest01.. @kinrai-test.local + การใช้งานย้อนหลัง สำหรับตรวจหน้าแอดมิน (dry-run default, --delete)
            quantity.py}
      images/{common.py,          # path recipe_images/, ค่าจาก backend/.env, psql ผ่าน docker (psycopg2 ถูก Windows บล็อก)
              build_checklist.py, # recipe_images/checklist.xlsx (เรียงความนิยม, ประเภท, คำค้น EN จาก LLM — cache data/images/)
              check_images.py,    # ตรวจรูปใน recipe_images/incoming/ (อ่านอย่างเดียว)
              picker.py + picker.html}   # เลือกรูปจาก Unsplash/Pixabay → incoming/ + checklist (พอร์ต 8770; key ใน backend/.env)
    tests/             # unittest (stdlib) — python -m unittest discover -s scraper/tests -t .
    data/
      raw/
        ingredient/{bigc_raw.xlsx, lotus_raw.xlsx}
        nutrition/{calforlife_raw.xlsx, calforlife_checkpoint.json}
        recipe/{aroifin_raw.xlsx}
        recipe/backup/  # สำเนา raw ก่อนเขียนทับ (เช่น aroifin_raw_2026-10-03.xlsx)
      clean/
        recipe/aroifin/{recipes.csv, recipe_ingredients.csv, recipe_steps.csv, ingredients.csv}
        ingredient/{lotus, bigc}/products.csv
        nutrition/calforlife/{food_items.csv, food_nutrition_servings.csv}
      match/{ingredient_master.csv, ingredient_alias.csv,        # Phase 2.1
             ingredient_product_map.csv, ingredient_product_candidates.csv,
             ingredient_product_gated.csv,                        # Phase 2.2
             ingredient_resolution.csv, ingredient_product_review.csv,   # Phase 2.4
             ingredient_food_group.csv, food_group_llm_cache.json}      # หมู่อาหารของวัตถุดิบ (ตรวจก่อนโหลด)
      audit/           # ผลตรวจคุณภาพข้อมูล: recipe_data_audit*.csv, aroifin_source_check.csv, รายการ URL ที่ดึงใหม่
      overrides/aroifin_recipe_overrides.csv   # แก้ค่าที่เว็บต้นทางผิดเอง (field ที่อนุญาต: description) — aroifin_clean ใช้
    config.py
    main.py
    requirements.txt   # deps ของ scraper (ย้ายมาจาก root — P2, 2026-09-02)
    __init__.py
    .venv/             # venv ของ scraper (ไม่ commit)
  backend/             # Java Spring Boot 3.5.5 (Maven, java.version 17, รันด้วย JDK 21) + PostgreSQL (Flyway)
    pom.xml, mvnw, mvnw.cmd, Dockerfile (+ .dockerignore — JDK 21 build → JRE 21 alpine, non-root)
    checkstyle.xml     # lint (mvn verify): error = fail, กฎที่โค้ดเดิมยังไม่ผ่านเป็น warning; JaCoCo gate อยู่ใน pom.xml (verify)
    .env (ไม่ commit), .env.example
    src/main/java/com/food/backend/
      BackendApplication.java
      api/{account, admin, airecommend, analysis, auth, browse, common, dashboard, history, like, preference, profile, random}/   # controller + dto (account = /api/users/me, history = /api/users/me/history/*, dashboard = /api/users/me/dashboard, analysis = /api/analyses/*, admin = /api/admin/** ต้องเป็น ADMIN)
      config/          # *Properties (JWT, password reset, account, cloudinary, random spin/pick, recipe display/quality, analysis, llm), Security, OpenAPI
      domain/{activity, analysis, auth, ingredient, nutrition, preference, product, recipe, user}/
      exception/       # GlobalExceptionHandler + exception ต่อกรณี
      repository/
      security/        # JWT filter/service, AuthPrincipal, UserAccessService (role + ระงับบัญชี อ่านจาก DB ทุกคำขอ, cache 30 วิ)
      service/{account, admin, airecommend, analysis, auth, browse, dashboard, history, like, mail, preference, profile, random, recipe}/   # account = โปรไฟล์/อีเมล/รหัสผ่าน/รูป (Cloudinary)
        # admin/ = ระบบแอดมิน: AdminAuditService (admin_audit_log ค่าก่อน/หลัง), AdminBootstrapRunner (ตั้งแอดมินคนแรก),
        #          ReviewerAccountRunner (สร้าง/ลบบัญชีผู้ประเมิน REVIEWER — GET /api/admin/** ได้, แก้ไขทุกแบบ 403 ใน SecurityConfig;
        #          หน้าแอดมินครอบส่วนแก้ไขด้วย <fieldset class="ro-lock" [disabled]="ro()"> + ป้าย "บัญชีดูอย่างเดียว" — ส่วนแก้ไขใหม่ต้องอยู่ใน ro-lock ด้วย), AdminDataStatusService (สถานะข้อมูล + กระดิ่ง),
        #          AdminPrivacy (กติกา "น้อยกว่า 5" / ปิดอีเมล / ไม่นับ @example.com), AdminOverviewService, AdminMenuQueryService + AdminMenuService (ชั้นทับเมนู),
        #          AppSettings (app_setting: โควตาสุ่ม/แชต AI, ซ่อนเมนูที่ไม่ใช่มื้ออาหาร + ประเภท — มีผลทันที, ค่าเริ่มต้นจาก yml), AdminAnalysisService, AdminUserService,
        #          CloudinaryRecipeImageStorage (รูปเมนู kinrai/recipes/recipe_{id} + สำเนา _source ไว้ย้อน), RecipeManifest (แถวใน recipe_images/manifest.csv), ImageCredits,
        #          ImageDimensions (ขนาดรูปจากหัวไฟล์ — ไม่รับรูปเกิน 25 ล้านพิกเซลที่ Cloudinary แผนฟรีไม่รับ; หน้าเว็บย่อรูปที่ด้านยาวเกิน 2400px ก่อนส่ง)
        # recipe/RecipeOverrides = ชั้นทับของแอดมิน (recipe_override) ในหน่วยความจำ — ทุกจุดที่อ่านชื่อสั้น/tag/รูปต้องผ่านตัวนี้
        #   (entity Recipe เป็น @Immutable + RecipeOverrideListener, SQL ตรงใช้ coalesce กับ recipe_override)
        # analysis/ = กฎคำนวณ (AnalysisRules), รายการมื้อของวัน (DayMeals: ถูกใจ + เพิ่มเอง − ที่ลบ, user_meal_log), งาน async (AnalysisRunner), เมนูแนะนำ, คำแนะนำ (AdviceService + AdviceChecker ตรวจเนื้อหาหมู่อาหาร) + llm/ (LlmClient, Ollama)
        # airecommend/ = แชตแนะนำเมนู AI: ConditionParser (ข้อความ → เงื่อนไข), PoolBuilder (คัดกลุ่ม), RotationPicker (กันซ้ำ/วนรอบ),
        #                AiAnswerWriter (LLM เลือก + ตรวจ/template), AiChatService (โควตา, lock ต่อผู้ใช้, บันทึกประวัติ)
        # allergy/ = อาหารที่แพ้: Allergies ({keys, custom} อ่านรูปแบบ array เดิมได้), AllergenMatcher (กฎ allergens.yml), AllergyService (ตรวจค่า, ดัชนีวัตถุดิบในหน่วยความจำ, blockedMenus)
        # history/DailyAnalyses = ผลวิเคราะห์ล่าสุดของแต่ละวัน — ใช้ร่วมกันระหว่างหน้าประวัติกับ Dashboard (ตัวเลขตรงกัน)
    src/main/resources/
      application.yml
      ai-recommend-rules.yml   # กฎแชตแนะนำเมนู AI (คำสำคัญ จำนวน คำปฏิเสธ มื้อ คำพ้อง unsupported โควตา chip, ระดับความตรง + คำยกเว้น, ประเภทเมนูที่ตัดออก) — แก้ได้ไม่ต้องแก้โค้ด
      allergens.yml        # อาหารที่แพ้: ตัวเลือกมาตรฐาน (key/label) + คำในวัตถุดิบที่ต้องตัด (รวมวัตถุดิบแฝง) + คำยกเว้น + ขีดจำกัดรายการที่เพิ่มเอง
      analysis-rules.yml   # กฎวิเคราะห์พฤติกรรมการกิน (BMI, คะแนน 4 ด้าน, ระดับ, มื้อ, แบบสอบถาม, template คำแนะนำ, advice-check, dashboard) — แก้ได้ไม่ต้องแก้โค้ด
      recipe-quality/suspect-recipes.txt   # menu_id ที่ซ่อนจากการสุ่ม/แบนเนอร์ (app.recipe-quality.*)
      recipe-quality/non-meal-recipes.txt  # เมนูที่ไม่ใช่มื้ออาหาร — ซ่อนจากการแนะนำทุกจุด (app.non-meal.exclude สวิตช์เดียว; ค้นหาเพิ่มมื้อก็ไม่เจอ (เจ้าของตัดสิน 2026-10-22) แต่หน้ารายละเอียดยังเปิดได้;
                                           #  เครื่องมือรูปใช้ไฟล์+สวิตช์เดียวกัน) — สร้างด้วย scraper.processing.profiling.non_meal_recipes
      db/migration/    # V1–V22 apply แล้ว (Flyway ตอน backend start; devtools apply ทันทีที่ save) — ล่าสุด:
        # V4 users_username · V5 normalize_usernames · V6 refresh_token_remember_me · V7 password_reset_otp
        # V8 users_email_unique_lower · V9 random_spin_and_food_preferences · V10 spin_history_guest_and_like_context
        # V11 users_avatar · V12 otp_purpose_and_email_change_ticket · V13 ingredient_food_group · V14 eating_analysis · V15 ai_recommend · V16 user_meal_log_review_edits · V17 eating_analysis_demo_flag · V18 recipe_cdn_image · V19 admin_role_and_audit (users.role / suspended_at, admin_audit_log) · V20 recipe_override (ชั้นทับเมนูของแอดมิน) · V21 app_setting (ค่าตั้งที่แอดมินแก้ได้) · V22 reviewer_role (role REVIEWER = ดูหน้าแอดมินอย่างเดียว)
  frontend/            # Angular 19 (standalone components) — Dockerfile + nginx.conf (static + SPA fallback + /api → backend ใน compose)
    eslint.config.js   # npm run lint (angular-eslint; fail เฉพาะ error) · karma.conf.js = coverage threshold (ng test --code-coverage)
    src/environments/environment.ts   # สวิตช์ frontend: loadExternalMenuImages (false = ไม่โหลดรูปเมนูจาก aroifin.com)
    src/styles.css   # สีแดงหลัก --color-primary (#6E1E1E) + hover/active/soft/accent/-rgb และสีสถานะ --color-danger* — ทุกไฟล์ใช้ตัวแปร ห้ามเขียน hex สีแดงหลักตรง ๆ (meta theme-color ใน index.html ต้องตรงกัน)
    src/app/pages/
      homes/{analysis, history, home, login, reccommend, register}/
        # analysis/ = /analysis หน้าแรกวิเคราะห์ (ไม่ login → หน้าชวนเข้าสู่ระบบ guest-empty-state; /analysis/* ตอนไม่ login ถูกส่งมาที่นี่พร้อม returnUrl)
        # history/ = /history (ทุกคนเข้าได้) + liked-card + liked/ (/history/liked ต้อง login)
      kinrai/
      recommend/random-mode/    # โหมดสุ่มเมนู (/recommend/random)
      recommend/ai-chat/        # แนะนำเมนูด้วย AI แบบแชต (/recommend/ai; /recommend และ /ask-ai redirect มาที่นี่)
      menu/menu-detail/         # หน้ารายละเอียดเมนู (/menu/:id) + ingredient-shop (กล่องเปรียบเทียบสินค้า Big C/Lotus's)
      analysis/{review/ (+ analysis-dialog, add-meal-dialog), processing/, result/, analysis-shared.css}   # /analysis/review|processing/:id|result/:id — ต้อง login
      admin/{admin-layout (+ admin-header.css), admin-shared.css, admin-range.service, admin.routes, overview/, menus/, users/, analysis/, settings/, audit/}
        # /admin/** (lazy, adminGuard ถาม /api/admin/me) — overview = หน้าหลักตาม mockup (กราฟ SVG เขียนเอง), menus = ตาราง + แผงแก้ไขเมนู
      profile/{profile-layout, account/, profile-dashboard}   # /profile (บัญชีของฉัน), /profile/dashboard (?range=7d; + dashboard-trends = แนวโน้ม 7/30 วัน กราฟ SVG เขียนเอง) — ต้อง login; /profile/history → redirect /history
    src/app/shared/{auth-layout, navbar, food-preference-dialog, allergy-picker, user-avatar, confirm-dialog, otp-input, art-image, menu-image, guest-empty-state, auth-form.css}   # menu-image = รูปเมนูทุกจุด + ภาพสำรอง; allergy-picker = เลือกอาหารที่แพ้ (โปรไฟล์ + pop-up ความชอบ)
    src/app/{auth.service.ts, auth.interceptor.ts, auth.validators.ts, auth-return.service.ts,
             food-preference.service.ts, random-spin.service.ts, recipe.service.ts,
             account.service.ts, profile.validators.ts, auth.guard.ts, admin.guard.ts, admin.service.ts, logout.service.ts, history.service.ts, analysis.service.ts, dashboard.service.ts, ai-recommend.service.ts,
             app.component.ts, app.routes.ts, app.config.ts}
    public/images/{banner, food-types, main}/
  recipe_images/       # รูปเมนูของเรา (แทนรูป aroifin) — README.md วิธีใช้; checklist.xlsx + manifest.csv เข้า git,
                       # incoming/ (รูปที่เจ้าของโหลดมา, ชื่อ {menu_id}.jpg) + backup/ + ไฟล์รูปทั้งหมดไม่เข้า git
  tests/smoke/{smoke.sh, llm_none.py, ai_check.py}   # smoke หลัง deploy (ไม่แตะ LLM) / LLM none ตอบด้วย template (CI) / แชต AI ตอบด้วย LLM จริงไหม (หลัง deploy, warning)
  tests/ai-eval/{run.py, cases.json}   # ประเมินแชต AI 10 ข้อกับเว็บจริง (workflow ai-eval.yml สั่งเอง / python tests/ai-eval/run.py <url>)
  tests/e2e/           # ชุดเทสต์ API + Playwright (Python, venv ของ scraper) — README.md บอกวิธีเปิดระบบเทสต์และรัน
    e2e_config.py, stub_images.py, test_cleanup.py, quota_reset.py, login_helper.py, mock_ollama.py, mock_cloudinary.py,
    settings_guard.py,   # ชุดที่คาดค่าตั้งเริ่มต้น: คืนค่าเริ่มต้นผ่าน API ก่อนเทสต์ แล้วคืนแถว app_setting เดิมตอนจบ
    run_suites.sh, proxy.e2e.json, api_*.py, ui_*.py, test_demo_script.py
    ui_manual_fixes.py   # ทดสอบซ้ำข้อที่ไม่ผ่านใน docs/testing/manual-test-cases.xlsx (ชื่อข้อตรวจขึ้นต้นด้วยรหัสกรณีทดสอบ)
    shots/             # ผลการรัน (ภาพหน้าจอ / log / state) — .gitignore
  docs/
    AGENTS.md         # ไฟล์นี้ (source of truth)
    PLAN.md           # แผนงานละเอียด (Phase 0–8)
    PROGRESS.md       # log ความคืบหน้า — ต้องอัปเดตทุกครั้งที่ทำงานเสร็จ
    sonarqube/        # SonarQube: sonar-project.properties, accepted-issues.csv, sonar_report.py (PDF ผ่าน Web API),
                      #   rounds.json + report-round*.pdf — วิธีรันใน README.md (backend coverage = JaCoCo ใน pom.xml)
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
- **Output / DB**: ข้อมูล clean+match โหลดเข้า Postgres แล้ว (Phase 3, `db_loader`); แก้รายเมนูภายหลังด้วย
  `recipe_refresh` (คง `menu_id` เพราะ likes/history ผูก ON DELETE CASCADE)
- **Backend**: Flyway **V1–V22** — 25 ตาราง (+ email_change_ticket, ingredient_food_group, eating_analysis, eating_analysis_meal, eating_analysis_recommendation, ai_recommend_history, ai_chat_usage): `users, refresh_tokens, password_reset_otp, password_reset_token,
  user_preference, recipe, recipe_step, ingredient_master, recipe_ingredient, food_item, food_nutrition_serving,
  ingredient_food_mapping, product, user_activity_log, user_meal_log, user_recipe_likes, random_spin_usage,
  random_spin_history`. มี JWT auth (+ refresh/remember me, forgot password OTP), Browse/Search API, Profile API,
  food preferences, โหมดสุ่ม (โควตา/สุ่ม/latest/banner), likes, บัญชีของฉัน (/api/users/me + รูปผ่าน Cloudinary), วิเคราะห์พฤติกรรมการกิน (/api/analyses/* — คะแนนด้วยโค้ด, คำแนะนำจาก LLM
  qwen3.5:9b ผ่าน Ollama ในเครื่อง + template สำรอง), แชตแนะนำเมนู AI (/api/recommend/ai/* — rule-based คัด + LLM เลือก/เขียน), ระบบแอดมิน (/api/admin/** ต้องเป็น ADMIN — หน้าหลัก, ข้อมูลอาหาร (ชั้นทับ recipe_override), ผู้ใช้, ภาพรวมการวิเคราะห์, ตั้งค่า (app_setting), ประวัติการแก้ไข), ประวัติ (/api/users/me/history/* อ่านจาก eating_analysis), Swagger UI
  (ดูรายละเอียดใน PROGRESS.md)
- **Frontend**: Angular — หน้า `home, login, register, history, analysis, reccommend` (สะกดขาด c ยังไม่ได้แก้),
  `kinrai`, `recommend/random-mode` (โหมดสุ่ม), `menu/menu-detail` (รายละเอียดเมนู); shared `auth-layout, navbar,
  food-preference-dialog`; flow onboarding `preference/step1-3` เดิมถูกลบแล้ว (แทนด้วย pop-up ความชอบ)

### 3.1 ข้อจำกัดที่รู้ (known limitations) — แชตแนะนำเมนู AI (/recommend/ai)

กฎทั้งหมดอยู่ใน `backend/src/main/resources/ai-recommend-rules.yml` (แก้ได้ไม่ต้องแก้โค้ด); รายละเอียด/ตัวเลขดู PROGRESS.md (2026-10-08)

1. **ความชอบของเมนูดูจาก tag + "ชื่อเมนูสั้น" เท่านั้น** (`preference-name-words`) ไม่ดูคำโปรยในชื่อบทความ
   → เมนูเผ็ด/เปรี้ยวที่ไม่มี tag รสชาติและชื่อไม่มีคำในรายการอาจหลุด เช่น "ไม่เผ็ด" ยังได้ ข้าวผัดเกาหลี / หมูย่างเกาหลี /
   แกงปูใบชะพลู / ไก่น้ำแดง (เผ็ดนับได้ 153 เมนู เดิม 165 ที่นับจากคำโปรย — ซึ่งก็ตัดผิดด้วย).
   แก้ระยะยาว: เติม tag รสชาติในข้อมูล (แทนการเพิ่มคำในรายการไปเรื่อย ๆ)
2. **เงื่อนไขรสชาติ/วัตถุดิบเป็นแค่ "ใกล้เคียงพอ"** — ข้อห้าม (ไม่เอา…, แพ้, ประเภทเมนูที่ไม่ได้ขอ) และมื้อในคำขอหลายมื้อเป็น
   เงื่อนไขบังคับ แต่ "อยากได้เผ็ด/อยากกินกุ้ง" ไม่บังคับ: เมนูที่ตรงบางข้อยังอยู่ในกองได้ (คะแนนต่ำกว่า)
3. **กฎมื้อเช้า**: tag มื้อเช้า = เมนูอาหารเช้า, เมนูไข่ (ไม่รวมอาหารจานเดียว); exclude-tags = เมนูแกง/ข้าวราดแกง/ต้ม/กับข้าว;
   keep-tags (เมนูอาหารเช้า) และ keep-name-patterns (`^ไข่`, `^ข้าวไข่ข้น`) ชนะ exclude-tags แต่ไม่ชนะข้อห้ามของผู้ใช้.
   tag มื้อในข้อมูลยังหยาบ: ข้าวผัด/อาหารตามสั่งไม่ถูกเสนอเป็นมื้อเช้า, ไข่พะโล้/ไข่ลูกเขยเป็นมื้อเช้าได้ (ชื่อขึ้นต้นด้วยไข่)
4. **โจ๊ก/ข้าวต้มอาจถูกเสนอเป็นมื้อเย็น** เพราะมี tag เมนูต้ม (มื้อเย็นยังไม่มี exclude-tags)
5. **ของหวานที่ติด tag เครื่องดื่ม** (เช่น เฉาก๊วยนมสด, ปังเย็น) อาจถูกเสนอเมื่อขอเครื่องดื่ม — เกิดเฉพาะตอนปิด `app.non-meal.exclude`
   (เปิดอยู่: ขอของหวาน/เครื่องดื่ม/ค็อกเทล → ตอบ "ระบบแนะนำเฉพาะเมนูอาหาร…" ตาม `non-meal-request`; ไก่แช่เหล้าถูกนับเป็นค็อกเทลจาก title-patterns 'เหล้า')
   — แก้ระยะยาวข้อ 3–5: ทำ tag มื้อ/หมวดในข้อมูลให้แม่นขึ้น
6. **"ๆ" หลังคำมื้อ** (`meal-repeat-ignore-words`) ใช้เฉพาะ "เย็น" เพราะ "เย็นๆ" มักหมายถึงอุณหภูมิ ("เครื่องดื่มเย็นๆ");
   "ค่ำๆ" / "เช้าๆ" ยังหมายถึงช่วงเวลา จึงนับเป็นมื้อ
7. **คำตอบ LLM ที่มีอักษร CJK** (จีน/ญี่ปุ่น/เกาหลี) ถูกปฏิเสธแล้วใช้ template — ยกเว้นตัวอักษรที่อยู่ในชื่อเมนูที่เลือก
   (มี 4 เมนูที่ชื่อมีอักษรเกาหลี) หรือในข้อความผู้ใช้
8. **เทสต์ Playwright ui_spin2 / ui_guest429 เคยล้มเป็นบางครั้ง** — มีมาก่อนงานนี้ (ล้มที่ baseline ed9e6ff ด้วย):
   สคริปต์เติมช่อง login ทันทีที่ URL เปลี่ยนเป็น /login ก่อนฟอร์มพร้อม → กดเข้าสู่ระบบตอนช่องว่าง ("กรุณากรอก Username").
   แก้แล้วในสคริปต์ (รอช่อง visible/enabled แล้วตรวจค่าก่อนกด) — ผ่าน 5/5 รอบ. สคริปต์อยู่ที่ `tests/e2e/`;
   ชุดใหม่ที่ login ผ่านฟอร์มควรใช้ `login_helper.fill_login` (วิธีเดียวกัน)
9. **อาหารที่แพ้ที่พิมพ์ในแชต** ("แพ้กุ้ง", "แพ้ถั่ว", "แพ้อาหารทะเล" — คำใน `allergy-negations`) ตัดตามกฎ `allergens.yml` เหมือนโปรไฟล์
   (chat-words → key, รวมวัตถุดิบแฝงเช่นกะปิ) สะสมตลอดบทสนทนา; "แพ้ถั่ว" ไม่ระบุชนิด = ถั่วลิสง + ถั่วเหลือง พร้อมข้อความแจ้ง.
   "ไม่กิน/ไม่เอา…" ยังตัดแค่คำ (ไม่ชอบ ≠ แพ้). คำตอบของ LLM ที่เอ่ยเมนู/วัตถุดิบที่แพ้โดยไม่มีคำปฏิเสธ → template (AllergyGuard)
10. **คำปฏิเสธท้ายวลี** (`negation-suffixes`: "กินเผ็ดไม่ได้", "กินหมูไม่ไหว", "เผ็ดไม่ค่อยได้") นับเฉพาะเมื่ออยู่ท้ายวลี
    (`negation-suffix-ends`) และมีคำให้ปฏิเสธข้างหน้า; "ไม่ได้กิน/ทาน/ลอง…" ไม่ใช่การปฏิเสธ (`negation-not-before`);
    ข้อความเดียวกันทั้งขอและห้ามสิ่งเดียวกัน → ห้ามชนะ. "ไม่ค่อย…" = ข้อห้ามเด็ดขาด (ไม่ใช่ลดคะแนน)
11. **มังสวิรัติ / เจ** (`diets` ใน ai-recommend-rules.yml) เป็นข้อห้ามเด็ดขาดสะสมตลอดบทสนทนา ตรวจวัตถุดิบทุกตัว + ชื่อเมนูสั้น
    (กฎคำร่วมกับ allergens.yml — `TextRule`); มังสวิรัติกินไข่/นมได้ (รวมไข่เค็ม/ไข่เยี่ยวม้า), เจ = มังสวิรัติ + ไม่มีไข่ นม น้ำผึ้ง ผักฉุน.
    ผงปรุงรส / น้ำซุป ไม่ระบุชนิดไม่ได้ห้าม → ทุกคำตอบที่มี diet แจ้ง `diet-data-notice`. ข้อมูลน้อย: production (ซ่อนของหวานด้วย)
    มังสวิรัติ 40 / เจ 15 เมนู (เจส่วนใหญ่เป็นเครื่องเคียง/ของดอง) → แจ้ง `diet-few-notice`. ไม่ให้คะแนนเพิ่มกับ tag มังสวิรัติ (มีแค่ 6 เมนู
    — กองจะเหลือแค่นั้น). ข้อมูลวัตถุดิบไม่ครบบางเมนู (ขนมช่อม่วง ไม่มีไส้เนื้อสัตว์ในสูตร) ตัดด้วย `exclude-names`
12. **ภาษาอังกฤษ**: กฎเป็นภาษาไทยทั้งหมด — ข้อความที่เป็นอักษรละตินเป็นส่วนใหญ่และแปลงเงื่อนไขไม่ได้ → แนะนำกว้าง ๆ 1 เมนู
    + `latin-notice` ("ตอนนี้รองรับคำขอภาษาไทยเป็นหลัก…"); ไม่เข้าใจเงื่อนไขภาษาอังกฤษ (เผ็ด/ไม่เอาหมู/จำนวน) เว้นแต่ LLM เลือกเองจากตัวเลือก.
    ข้อความนอกเรื่องภาษาอังกฤษจึงได้ 1 เมนูแทนคำตอบนอกเรื่อง
13. **"แกง" กับ "ต้ม"** (`preference-subtypes`): ความชอบ soup_curry รวม ต้ม/แกง/ซุป — ขอ "แกง" (ไม่พูดถึงต้ม/ซุป) → คัดจากเมนูที่ชื่อสั้นเป็นแกง
    (แกง พะแนง มัสมั่น ฉู่ฉี่; ไม่นับพริกแกง/เครื่องแกง/แกงบวด) ก่อน; ไม่มีที่ตรงเงื่อนไขอื่น → ใช้ต้ม + `fallback-notice`. ดูชื่อ ไม่ดู tag เพราะเมนูต้ม 17 เมนู
    ติด tag เมนูแกง/เมนูข้าวราดแกงด้วย (ต้มเล้ง ต้มยำ ต้มข่า ไข่พะโล้ …) — แก้ระยะยาว: ล้าง tag เหล่านี้ในข้อมูล
14. **ประโยคปิดท้ายซ้ำ**: LLM ลอกประโยคปิดท้ายจากคำตอบก่อนหน้าในแชต (ประวัติแชตอยู่ใน prompt) → กติกาใน prompt + ตัดท้ายที่ซ้ำ
    ≥ 12 ตัวอักษร (`AiAnswerWriter.dropRepeatedEnding`, ก่อนเติมข้อความแจ้งของระบบ). ตรวจเฉพาะท้ายคำตอบ — วลีซ้ำกลางประโยคยังเกิดได้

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
5. **Scraper ส่งออกข้อมูลเป็นไฟล์ (.xlsx/.csv) เท่านั้น** — ห้ามเขียน DB ตรงจากโค้ด scraper
   - ไฟล์ SQL ใน `database/fixes/` (ชั้นทับ recipe_override + audit log เท่านั้น — เจ้าของอนุมัติแนวทาง 2026-10-24) สำรอง → ทดลอง → อนุมัติ → apply
   - การเขียนเข้า DB ทำผ่าน `processing/load/db_loader.py` (โหลดครั้งแรก), `processing/load/recipe_refresh.py`
     (อัปเดตเมนูเดิม), `processing/load/demo_analyses.py` (ข้อมูลสาธิต), `processing/load/recipe_images.py`
     (เฉพาะ recipe.cdn_image_url / image_credit — เจ้าของอนุมัติ 2026-10-11) หรือ `processing/load/admin_test_users.py`
     (บัญชีทดสอบ @kinrai-test.local สำหรับ manual test หน้าแอดมิน — เจ้าของอนุมัติ 2026-10-21) เท่านั้น
   - รูปเมนูที่หน้าเว็บแสดง = รูปของเราบน Cloudinary (recipe.cdn_image_url) เท่านั้น ไม่มี → ภาพสำรอง; recipe.image_url (aroifin) ห้ามทับ —
     ยังใช้คัดเมนูที่มีรูป (สุ่ม/แบนเนอร์/แชต AI/เมนูแนะนำ)
   - การแก้เมนูของแอดมิน (ซ่อน/เปิด, ชื่อสั้น, tag, รูป + เครดิต) อยู่ในตาราง **recipe_override** (V20) เท่านั้น — backend ห้ามเขียนตาราง recipe
     (entity Recipe เป็น @Immutable); rescrape / recipe_refresh แก้ recipe ได้ตามเดิม ค่าของแอดมินไม่หาย (ผูก menu_id).
     ค่าตั้งในหน้า /admin/settings อยู่ในตาราง app_setting (V21) — ไม่มีแถว = ค่าใน application.yml / ai-recommend-rules.yml;
     เครื่องมือรูปอ่านสวิตช์/ประเภทเมนูที่ไม่ใช่มื้ออาหารจาก `common.admin_settings()` ก่อน application.yml.
     เครื่องมือรูปใน scraper อ่านชั้นทับ (`common.admin_overrides()`): ไม่หารูป/ไม่อัปโหลดเมนูที่แอดมินซ่อน และไม่อัปโหลดทับรูปที่แอดมินเปลี่ยนผ่านหน้าเว็บ;
     backend เขียนแถวของรูปที่แอดมินอัปโหลดลง recipe_images/manifest.csv (`app.recipe-images.manifest-path`) — เทสต์ต้องชี้ไฟล์ชั่วคราว
   - psycopg2 โหลดไม่ได้บนเครื่องนี้ (Windows Application Control บล็อก DLL ของ libpq, 2026-10-11) — สคริปต์ Python ทุกตัวต่อ DB
     ผ่าน `scraper/db.py` (API แบบ psycopg2: connect/cursor/execute/execute_values บน `docker exec mealrec-postgres psql`
     session เดียวต่อ connection; ชื่อ DB/ผู้ใช้จาก backend/.env) — ห้าม import psycopg2 ในโค้ดใหม่
   - ก่อนเขียน DB ทุกครั้ง: ต้องสำรองข้อมูล, ทดลองรันแบบย้อนกลับ (dry-run), ห้ามเปลี่ยน `recipe.menu_id` (id ของเมนู)
     และต้องได้รับอนุมัติจากเจ้าของโปรเจกต์ก่อน `--commit`
6. **ห้ามลบ/เขียนทับข้อมูลใน `data/raw/`** โดยไม่ backup — ข้อมูลดิบมีค่า ใช้เวลา scrape นาน
7. **ก่อนเริ่ม task ใหญ่หรือ refactor ใหญ่**: สรุปแผนสั้นๆ ให้เจ้าของโปรเจกต์ confirm ก่อนลงมือจริง
8. **เขียนโค้ดแบบ modular** ตามโครงสร้างที่มีอยู่แล้ว (scrapers/, processing/) อย่าสร้างไฟล์ลอยนอกโครงสร้าง
9. **ห้ามเรียก aroifin.com จากสคริปต์/เทสต์ใด ๆ จนกว่าเจ้าของจะอนุญาต** (ตั้งแต่ 2026-10-10 — IP เครื่องนี้โดน SiteGround
   SG-Captcha บล็อก: ทุกคำขอได้ 202 text/html แทนเนื้อหา/รูป)
   - รวม `--rescrape-aroifin`, `aroifin_source_check`, `scrapers/recipe/aroifin.py` และสคริปต์ที่ดึงรูปเมนู
   - Playwright ทุกชุดต้อง `import stub_images` (`tests/e2e/stub_images.py`) ก่อนเปิด browser: ดักทุกคำขอไป `*.aroifin.com`
     ในเครื่อง — รูปตอบด้วยรูปทดสอบ PNG, อย่างอื่นตอบ 404; `requests` ไป aroifin.com จะ raise ทันที.
     ชุดที่จำลองรูปเสียให้ `ctx.route(stub_images.AROIFIN, ...)` เพิ่มเอง (route ที่ลงทีหลังชนะ)
   - หน้าเว็บยังลิงก์รูปจาก aroifin.com (ยังไม่ย้ายรูป) แต่ `frontend/src/environments/environment.ts` ตั้ง
     `loadExternalMenuImages: false` → `shared/menu-image` ไม่โหลดรูปจาก aroifin.com เลย (แสดงภาพสำรอง); เปิดกลับเมื่อเจ้าของอนุญาต
10. **ก่อน push `main` ต้องรันทุกขั้นที่ CI รัน (`.github/workflows/ci.yml`) ในเครื่องให้ผ่านก่อน** — CI ล้ม = Deploy ไม่ทำงาน
    (2026-10-25: `check:breakpoints` ล้มหลัง push เพราะรันแค่ lint + ng build). ทุกขั้น ไม่ใช่เฉพาะส่วนที่แก้:
    frontend `npm run lint` → `npm run check:breakpoints` → `npx ng build --configuration production` →
    `npx ng test --watch=false --browsers=ChromeHeadless --code-coverage`; backend `./mvnw -B -ntp verify` (ต้องเปิด DB);
    scraper `python -m unittest discover -s scraper/tests -t .` — ถ้า ci.yml เพิ่มขั้นใหม่ ให้รันขั้นนั้นด้วยและแก้รายการนี้ให้ตรง.
    ขั้นที่รันในเครื่องไม่ได้ (docker build, LLM none smoke) แจ้งเจ้าของว่าไม่ได้รัน; รายงานผลทุกขั้นก่อน push

## 5. คำสั่งที่ใช้บ่อย (เติมรายละเอียดจริงเมื่อ agent สำรวจโปรเจกต์แล้ว)

> ⚠️ **Backend / Maven ต้องรันด้วย JDK 21 เท่านั้น** — **Lombok (annotation processor) ยังไม่รองรับ JDK 24+**
> (พึ่ง `com.sun.tools.javac` internals) และเครื่องนี้มี JDK 26 ติดตั้งอยู่ด้วย (`C:\Program Files\Java\jdk-26.0.2`).
> JDK 21 อยู่ที่ `C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot` และ `JAVA_HOME` ของเครื่องชี้ที่นี่แล้ว
> (ตรวจ 2026-10-03) → รัน `./mvnw ...` ได้เลย; ถ้า `JAVA_HOME` ไม่ใช่ 21 ให้ prefix
> `JAVA_HOME="C:/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot" ./mvnw ...`. `pom.xml` มี `maven-enforcer-plugin`
> `requireJavaVersion [17,24)` กันไว้ — ถ้า build ด้วย JDK ผิดจะ fail ทันทีพร้อมข้อความบอก

```bash
# activate venv (scraper)
source scraper/.venv/Scripts/activate    # Windows Git Bash

# รัน scraper / matching / DB load
python -m scraper.main --clean --export
python -m scraper.main --match
python -m scraper.processing.load.db_loader          # dry-run
python -m scraper.processing.load.db_loader --commit
# ⚠️ คำสั่งที่ยิง aroifin.com (rescrape, aroifin_source_check) ห้ามรันจนกว่าเจ้าของอนุญาต — ดูกติกาข้อ 4.9
# ดึงใหม่เฉพาะบาง URL → clean → match → refresh เมนูเดิมใน DB (dry-run ก่อน, --commit เมื่ออนุมัติ)
python -m scraper.main --rescrape-aroifin scraper/data/audit/<urls>.txt
python -m scraper.main --clean aroifin && python -m scraper.main --match
python -m scraper.processing.load.recipe_refresh --urls <urls>.txt --old-master <ingredient_master.csv ก่อน match>
# ตรวจคุณภาพข้อมูล / เทสต์ scraper
# ข้อมูลสาธิตส่วน "แนวโน้มของคุณ" (รันเมื่อสั่งเอง) — DB ผ่าน scraper.db อ่านชื่อ DB/ผู้ใช้จาก backend/.env เอง
python -m scraper.processing.load.demo_analyses --user <username> [--days 30] [--seed N] --commit
python -m scraper.processing.load.demo_analyses --user <username> --delete --commit
# รูปเมนูของเรา (recipe_images/README.md) — ค่าเชื่อมต่ออ่านจาก backend/.env เอง
python -m scraper.processing.images.build_checklist [--api http://localhost:8082]   # ต้องเปิด backend + Ollama
python -m scraper.processing.images.check_images
python -m scraper.processing.images.picker              # เลือกรูปจาก Unsplash/Pixabay (http://127.0.0.1:8770)
python -m scraper.processing.load.recipe_images                    # dry-run
python -m scraper.processing.load.recipe_images --commit --limit 50
python -m scraper.processing.load.recipe_images --remove <id> --commit
python -m scraper.processing.profiling.recipe_consistency
python -m scraper.processing.profiling.non_meal_recipes [--write]   # รายการเมนูที่ไม่ใช่มื้ออาหาร (รันซ้ำหลังโหลดเมนูใหม่)
python -m scraper.processing.profiling.aroifin_source_check   # ยิงเว็บจริง ~1.5 ชม. (resume ได้)
python -m unittest discover -s scraper/tests -t .

# backend (Maven) — ต้องเป็น JDK 21 (ดูหมายเหตุด้านบน)
cd backend && ./mvnw -B -ntp compile
cd backend && ./mvnw -B -ntp verify        # = CI: เทสต์ + JaCoCo gate (line ≥ 89%, branch ≥ 76%) + Checkstyle — ต้องมี DB ที่โหลด seed
cd frontend && npm run lint && npm run check:breakpoints && npx ng build --configuration production && npx ng test --watch=false --browsers=ChromeHeadless --code-coverage   # = CI ฝั่ง frontend (กติกาข้อ 4.10)
#   check:breakpoints = @media ใช้แค่ชุดกลาง --bp-* ใน src/styles.css: max-width 479.98/767.98/1023.98/1199.98px หรือ min-width 480/768/1024/1200px
cd backend && ./mvnw -B -ntp test          # + รายงาน coverage JaCoCo → backend/target/site/jacoco/jacoco.xml (SonarQube: docs/sonarqube/README.md)
#   เทสต์ที่สร้างผู้ใช้ใน DB จริงต้องลบเองใน @AfterEach ด้วย support/TestUsers.delete(...) + sweep(prefix) (ลบตัวนับโควตา/OTP ที่ไม่มี FK ด้วย)
cd backend && ./mvnw -B -ntp spring-boot:run
# ตั้งแอดมินคนแรก (username ที่สมัครไว้แล้ว — ไม่มีหน้าสมัครเป็นแอดมิน): ไม่เปิดเว็บเซิร์ฟเวอร์, บันทึก audit log แล้วปิดเอง (exit 1 = ไม่พบ/ถูกระงับ)
cd backend && ./mvnw -q spring-boot:run -Dspring-boot.run.arguments="--app.admin.grant=<username>"
# บัญชีผู้ประเมินระบบ (REVIEWER — ดูหน้าแอดมินได้ แก้ไม่ได้): สร้าง (รหัสผ่านสุ่มพิมพ์ทาง stdout ครั้งเดียว) / ลบ (เฉพาะ REVIEWER)
#   บน VPS: docker compose run --rm --no-deps backend --app.reviewer.create=<username>   (deploy/README.md 3.7.1)
cd backend && ./mvnw -q spring-boot:run -Dspring-boot.run.arguments="--app.reviewer.create=<username>"
cd backend && ./mvnw -q spring-boot:run -Dspring-boot.run.arguments="--app.reviewer.delete=<username>"

# ชุดเทสต์ e2e (API + Playwright) — tests/e2e/ (วิธีเปิด backend 8082 / frontend 4300 / mock LLM / Mailpit ดู tests/e2e/README.md)
#   ทุกชุดเรียก test_cleanup.track(R) — ลบบัญชี/ข้อมูลของรอบนั้นตอนจบแม้ล้มกลางทาง; ไม่มี secret ในโค้ด (ค่าอยู่ใน e2e_config.py / env)
#   api_test3.py ต้องรัน backend เทสต์ด้วย --app.password-reset.ip-max-requests=100 (ชุดยิง forgot-password เกิน 10 ครั้ง/10 นาที)
cd tests/e2e && python ui_random.py              # ชุดเดียว (venv ของ scraper)
bash tests/e2e/run_suites.sh [ชุด ...]           # ทุกชุด/บางชุด — log + ภาพหน้าจออยู่ใน tests/e2e/shots/ (.gitignore)

# postgres (docker) — DB mealrec / user mealrec_user / pass mealrec_pass @ localhost:5432
#   เครื่องนี้: docker-compose.override.yml map เป็น localhost:5434 — สคริปต์ Python ต่อผ่าน scraper.db (docker exec psql) ไม่ใช้พอร์ต
#   ⚠️ docker-compose.yml ตั้ง name: special_problem (project/volume special_problem_mealrec_pgdata ไม่ขึ้นกับโฟลเดอร์ที่รัน)
#      ปิด = docker compose stop / เปิด = docker compose start — ห้าม `down` (ลบ container — สาเหตุที่ mealrec-postgres "หาย" จาก docker ps -a,
#      ตรวจ log Docker 2026-10-21) และห้าม `down -v` (ลบข้อมูล); restart: unless-stopped → เปิดเองเมื่อ Docker เริ่ม
#      (Docker Desktop ต้องเปิด "Start Docker Desktop when you sign in" เองถ้าต้องการให้ขึ้นหลัง login Windows)
#      สำเนาเก่า D:\OOAD\Special_Problem-Tatphong-Update และ D:\SpecialProblem\Food Project ก็ใช้ชื่อ mealrec-postgres + พอร์ต 5432
#      (volume คนละชุด: foodproject_mealrec_pgdata = ข้อมูลเก่า) — ห้ามรัน docker compose ในโฟลเดอร์เหล่านั้น
docker compose up -d postgres          # ครั้งแรก/หลังถูกลบ; ปกติใช้ docker compose start postgres
docker compose stop                    # ปิดชั่วคราว (container + ข้อมูลอยู่ครบ)
docker exec -it mealrec-postgres psql -U mealrec_user -d mealrec
# Flyway CLI (apply migration โดยไม่ผ่าน backend):
#   docker run --rm --network special_problem-add-agent-planning_default \
#     -v "<abs>/backend/src/main/resources/db/migration:/flyway/sql:ro" flyway/flyway:10 \
#     -url=jdbc:postgresql://mealrec-postgres:5432/mealrec -user=mealrec_user -password=mealrec_pass migrate
```

## 5.1 พอร์ตของโปรเจกต์

| บริการ | พอร์ต (host) | ใช้ทำอะไร |
|---|---|---|
| PostgreSQL (`mealrec-postgres`) | **5434** → 5432 ใน container | DB หลัก (`DB_URL` ใน backend/.env; สคริปต์ scraper ต่อผ่าน `scraper.db`); map ผ่าน docker-compose.override.yml (local) |
| pgAdmin (`mealrec-pgadmin`) | 5050 | ดูตารางผ่านเว็บ (ภายใน docker ต่อ host `postgres:5432`) |
| Backend (Spring Boot) | 8080 | backend ที่เจ้าของรันเอง |
| Backend สำหรับเทสต์ (agent) | 8082 | `spring-boot:run --server.port=8082` ระหว่างรันเทสต์ API/Playwright แล้วปิด |
| Frontend (`ng serve`) | 4200 | dev server ของเจ้าของ (proxy /api → 8080) |
| Frontend สำหรับเทสต์ (agent) | 4300 / **4310** | `ng serve --port 4310` + proxy /api → 8082 (4300 อาจถูก IT Project ใช้ — ตั้ง `E2E_FRONTEND=http://localhost:4310`) |
| Ollama (LLM) | 11434 | qwen3.5:9b เขียนคำแนะนำ (`OLLAMA_BASE_URL`) |
| Ollama จำลองสำหรับเทสต์ (agent) | 11501 | `tests/e2e/mock_ollama.py` — backend เทสต์ 8082 ชี้ด้วย `OLLAMA_BASE_URL` |
| เครื่องมือเลือกรูปเมนู (`scraper.processing.images.picker`) | 8770 | หน้าเว็บในเครื่องให้เจ้าของเลือกรูปจาก Unsplash/Pixabay (127.0.0.1 เท่านั้น) |
| Cloudinary จำลองสำหรับเทสต์ (agent) | 11502 | `tests/e2e/mock_cloudinary.py` — backend เทสต์ 8082 ชี้ด้วย `--app.cloudinary.url=cloudinary://mockkey:mocksecret@mockcloud?upload_prefix=http://localhost:11502` |
| Mailpit (`kinrai-mailpit-test`) | 1025 (SMTP), 8025 (เว็บ/API) | SMTP ทดสอบตอนรันเทสต์ — backend เทสต์ชี้ด้วย env `MAIL_HOST=localhost MAIL_PORT=1025`; เปิดด้วย `docker run -d --rm --name kinrai-mailpit-test -p 1025:1025 -p 8025:8025 axllent/mailpit` |
| ทั้งระบบแบบ container (`docker-compose.dev.yml`, project kinrai-dev) | 8190 (เว็บ + /api), 8180 (backend) | ทดลอง image ในเครื่องก่อน deploy — postgres ไม่เปิดพอร์ต |
| VPS production (`deploy/docker-compose.yml`) | 127.0.0.1:8080 backend, 127.0.0.1:8081 frontend | Nginx ของ VPS รับ 80/443 แล้วส่งต่อ (deploy/nginx.conf) |

> ⚠️ เครื่องนี้มีโปรเจกต์อื่นเปิดพร้อมกันบ่อย: **IT Project** (`itproject_db` ใช้ **5433**, `itproject_pgadmin` ใช้ **8081**)
> และ PostgreSQL 18 native ใช้ **5432** — ห้ามใช้พอร์ตเหล่านี้ซ้ำ และห้ามแตะ container/volume ของ IT Project
> (พอร์ตที่ IT Project รันนอก Docker ตรวจจาก `docker ps` ไม่ได้ — ถ้าชนให้ดูจาก `netstat -ano`)

## 6. สิ่งที่ยังไม่ตัดสินใจ / ต้องคุยกับเจ้าของโปรเจกต์ก่อน

- ตอน DB loading จริง จะ map ข้อมูลจาก .xlsx เข้า schema ยังไง (ingredient matching ระหว่าง 3 แหล่งข้อมูล)
- รูปแบบ/ขอบเขตของ LLM integration (โมเดลไหน, prompt design, จะเก็บ user activity log ยังไง)
- การเชื่อม frontend (Angular) กับ backend API จริง (auth flow, endpoint ที่ต้องมี)

## 7. สิ่งที่ต้องตรวจสอบก่อนดำเนินการต่อ

- **`docker-compose.yml` และ `requirements.txt`**: ตรวจแล้ว (2026-09-02) — ไม่ซ้ำกัน
  `docker-compose.yml` อยู่ที่ root (orchestrate ทุก service); `requirements.txt` ย้ายจาก root
  มาไว้ `scraper/requirements.txt` แล้ว (P2, 2026-09-02) — จบประเด็นนี้
- ชื่อโฟลเดอร์ frontend `reccommend` สะกดขาด c (ควรเป็น `recommend`) — ปล่อยไว้ก็ได้ถ้ายังไม่อยากรื้อ routing/import ที่อ้างชื่อนี้อยู่ แต่ควรรู้ไว้ก่อนขยายฟีเจอร์ต่อ