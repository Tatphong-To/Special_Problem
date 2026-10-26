# Deploy — KinRai บน VPS (Docker + GitHub Actions)

```
ผู้ใช้ ─http(s)→ Nginx บน VPS (80/443 ทั้ง IPv4/IPv6, certbot)
                  ├─ /api/*, /actuator/health → 127.0.0.1:8080  backend  (Spring Boot)
                  └─ ที่เหลือ                  → 127.0.0.1:8081  frontend (nginx + ไฟล์ Angular)
                                                  postgres (ไม่เปิดพอร์ต, volume kinrai_pgdata)
                  backend ─(LLM_PROVIDER=ollama)→ Ollama บนโน้ตบุ๊กผ่าน Tailscale 100.75.70.33:11434 (ปิดอยู่ → template)

PR เข้า main → CI ·  merge/push main → CI ผ่านทุก job → Deploy:
  build + push ghcr.io/tatphong-to/special_problem-{backend,frontend}:sha-<7> (+ latest)
  → SSH → ~/app/deploy.sh up sha-<7> (รอ healthy) → smoke test ผ่าน APP_URL
  → ผ่าน: ~/app/.last_good_tag = sha-<7>   ·   ไม่ผ่าน: deploy.sh rollback → workflow fail
```

| ไฟล์ | ใช้ที่ไหน | ทำอะไร |
|---|---|---|
| `deploy/docker-compose.yml` | VPS `~/app/docker-compose.yml` | production — Deploy workflow copy ทับทุกครั้ง (แก้ที่ repo เท่านั้น) |
| `deploy/deploy.sh` | VPS `~/app/deploy.sh` | เปลี่ยนเวอร์ชัน / บันทึกเวอร์ชันดี / rollback — Deploy workflow copy ทับทุกครั้ง |
| `deploy/make-env.sh` | VPS ครั้งเดียว | สร้าง `~/app/.env` + สุ่ม secret, chmod 600, ไม่เขียนทับ, `--llm none\|ollama` |
| `deploy/restore-seed.sh` | VPS ครั้งเดียว | โหลด `seed/reference.sql.gz` (schema + เมนู/วัตถุดิบ/สินค้า/โภชนาการ ไม่มีผู้ใช้) |
| `deploy/backup-db.sh` | VPS (cron) | `pg_dump -Fc` → `~/backups` เก็บ 7 วัน |
| `deploy/nginx.conf` | VPS `/etc/nginx/sites-available/kinraidee.tech` | reverse proxy (`listen 80;` + `listen [::]:80;`), proxy headers, `client_max_body_size 8m` |
| `deploy/.env.example` | อ้างอิง | ความหมายของทุกค่าใน `.env` (ไม่มีค่าจริง) |
| `deploy/export-seed.sh` | เครื่องเจ้าของ | สร้าง `database/seed/reference.sql.gz` ใหม่จาก DB ในเครื่อง |
| `tests/smoke/smoke.sh` | Deploy workflow / เครื่องไหนก็ได้ | health + หน้าแรก + SPA route + `GET /api/tags` + `GET /api/recipes` (ไม่แตะ LLM) |
| `tests/smoke/llm_none.py` | CI | backend `LLM_PROVIDER=none` ตอบผลวิเคราะห์ / แชต AI ด้วย template |
| `tests/smoke/ai_check.py` | Deploy workflow | แชต guest 1 ข้อหลัง deploy — AI ตอบจริง (llm) ✅ / fallback ⚠️ warning (ไม่ทำให้ deploy fail) |
| `tests/ai-eval/{run.py, cases.json}` + `.github/workflows/ai-eval.yml` | สั่งเอง | ประเมินแชต AI 10 ข้อกับเว็บจริง (ดู "ประเมิน AI") |
| `docker-compose.dev.yml` | เครื่องเจ้าของ | ทดลองทั้งระบบแบบ container (build เอง) — ไม่ยุ่งกับ `docker-compose.yml` เดิม |

---

## 1. ในเครื่อง — ก่อน merge

1. (ถ้าข้อมูลเมนูใน DB ในเครื่องเปลี่ยนตั้งแต่สร้าง seed) `bash deploy/export-seed.sh` แล้ว commit `database/seed/reference.sql.gz`
   — สคริปต์พิมพ์ `app_setting` ให้ตรวจว่าไม่มี secret/ค่าเฉพาะเครื่อง และ export เฉพาะตารางอ้างอิง (`updated_by` = NULL)
2. ทดลองแบบ container (ไม่บังคับ):
   ```bash
   docker compose -f docker-compose.dev.yml up -d --build    # ครั้งแรก postgres โหลด seed เอง
   bash tests/smoke/smoke.sh http://localhost:8190            # เว็บ + /api ผ่าน nginx ใน container
   docker compose -f docker-compose.dev.yml down -v          # ลบทิ้งทั้งหมด (เฉพาะ project kinrai-dev)
   ```
3. merge: `git switch main && git merge --ff-only Natcha-Update && git push origin main`
   (เมื่อเปิด branch protection แล้ว — ข้อ 2.3 — ให้เปิด PR แทนการ push ตรง)

## 2. GitHub — ตั้งค่าครั้งเดียว

### 2.1 Secrets / variables (Settings → Secrets and variables → Actions)

| ชนิด | ชื่อ | ค่า |
|---|---|---|
| secret | `VPS_HOST` | `179.197.241.36` |
| secret | `VPS_USER` | `deploy` |
| secret | `VPS_SSH_KEY` | private key ที่สร้างไว้ใช้ deploy โดยเฉพาะ (2.2) |
| secret | `VPS_KNOWN_HOSTS` | **บังคับ** — host key ที่ตรวจ fingerprint แล้ว (2.2); ไม่มี = job deploy fail (ไม่ keyscan เอง ไม่ปิด StrictHostKeyChecking) |
| variable | `APP_URL` | ตั้ง **หลัง** ตั้ง VPS เสร็จ (3.5): `http://kinraidee.tech` → หลัง certbot เปลี่ยนเป็น `https://kinraidee.tech` |

`APP_URL` ยังไม่ตั้ง → Deploy workflow build + push image อย่างเดียว (ข้าม job deploy)

### 2.2 คีย์ SSH สำหรับ deploy + VPS_KNOWN_HOSTS

```bash
# (เครื่องเจ้าของ) คีย์แยกจากคีย์ส่วนตัว
ssh-keygen -t ed25519 -f kinrai_deploy -N "" -C "github-actions-deploy"
ssh-copy-id -i kinrai_deploy.pub deploy@179.197.241.36
# เนื้อหาไฟล์ kinrai_deploy (private) → secret VPS_SSH_KEY แล้วลบไฟล์ในเครื่องทิ้ง

# host key ของ VPS
ssh-keyscan -t ed25519 179.197.241.36 > vps_known_hosts      # ← ค่าที่จะใส่ secret
ssh-keygen -lf vps_known_hosts                                # fingerprint ที่ได้จากเครือข่าย
ssh deploy@179.197.241.36 'ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub'   # fingerprint จริงบนเครื่อง
```
fingerprint (`SHA256:...`) ทั้งสองบรรทัด **ต้องตรงกัน** — ตรงแล้วจึงใส่เนื้อหา `vps_known_hosts` เป็น secret `VPS_KNOWN_HOSTS`
(ถ้าไม่ตรง = อาจมีคนดักกลางทาง/คนละเครื่อง ห้ามใช้). ปลอดภัยที่สุดคือดู fingerprint บนเครื่องผ่าน console ของผู้ให้บริการ VPS

### 2.3 Branch protection ของ main + required reviewers ของ production

> **private repo ต้องเป็น GitHub Pro / Team ขึ้นไป** ถึงจะใช้ branch protection (rulesets) และ required reviewers ของ environment ได้ —
> นักศึกษาได้ GitHub Pro ฟรีผ่าน [GitHub Student Developer Pack](https://education.github.com/pack) (ต้องเป็นของเจ้าของ repo `Tatphong-To`)

Branch protection — Settings → Rules → Rulesets → New branch ruleset:
1. Enforcement status: **Active**, Target branches: **Include default branch** (main)
2. ติ๊ก **Restrict deletions**, **Block force pushes**
3. ติ๊ก **Require a pull request before merging** (Required approvals ตามจำนวนคนในทีม — ทำคนเดียวตั้ง 0)
4. ติ๊ก **Require status checks to pass** → Add checks (ต้องเคยรัน CI สักครั้งก่อนถึงจะเลือกได้):
   `Backend (test + coverage + checkstyle + LLM none)`, `Frontend (lint + build + test + coverage)`, `Scraper (unittest)`,
   `Docker build (backend)`, `Docker build (frontend)` + ติ๊ก **Require branches to be up to date before merging**
5. Create

(แบบเก่า: Settings → Branches → Add branch protection rule → `main` → ติ๊กข้อเดียวกัน)

Required reviewers ของ production — Settings → Environments → `production` (สร้างเองหลัง Deploy รันครั้งแรก หรือกด New environment):
1. ติ๊ก **Required reviewers** → เพิ่มชื่อคนที่ต้องกดอนุมัติ (สูงสุด 6) → Save protection rules
2. (แนะนำ) **Deployment branches and tags** → Selected branches → `main`
3. หลังจากนี้ job "Deploy to VPS" จะรอที่หน้า Actions จนผู้มีสิทธิ์กด **Review deployments → Approve**

## 3. VPS — ตั้งครั้งแรก (user `deploy`)

### 3.1 copy ไฟล์ (จากเครื่องเจ้าของ ที่ root ของ repo)
```bash
ssh deploy@179.197.241.36 'mkdir -p ~/app/seed'
scp deploy/docker-compose.yml deploy/deploy.sh deploy/make-env.sh deploy/restore-seed.sh deploy/backup-db.sh \
    deploy@179.197.241.36:~/app/
scp database/seed/reference.sql.gz deploy@179.197.241.36:~/app/seed/
scp deploy/nginx.conf deploy@179.197.241.36:~/kinraidee.tech.nginx.conf
ssh deploy@179.197.241.36 'chmod +x ~/app/*.sh'
```

### 3.2 สร้าง .env
```bash
cd ~/app
./make-env.sh ghcr.io/tatphong-to/special_problem                 # LLM ปิด (template) — หรือ
./make-env.sh ghcr.io/tatphong-to/special_problem --llm ollama    # Ollama บนโน้ตบุ๊กผ่าน Tailscale
nano .env      # MAIL_USERNAME / MAIL_PASSWORD (Gmail App Password) / MAIL_FROM, CLOUDINARY_URL
```
ห้ามรัน make-env.sh ซ้ำหรือลบ `.env` หลังมีข้อมูล — `DB_PASSWORD` ผูกกับ volume ตั้งแต่ postgres เริ่มครั้งแรก, เปลี่ยน `JWT_SECRET` = ผู้ใช้ทุกคนหลุด login

### 3.3 โหลดข้อมูลตั้งต้น
```bash
cd ~/app
./restore-seed.sh        # postgres ขึ้น → โหลด seed (เมนู 711, Flyway V21) → บอกให้รัน Deploy (ยังไม่มี image)
# ถ้า Deploy เคยรันก่อน (backend สร้าง schema ว่างไว้แล้ว) สคริปต์จะบอกให้ใช้:  ./restore-seed.sh --reset
# (--reset ทำได้เฉพาะเมื่อยังไม่มีผู้ใช้และเมนู — มีข้อมูลแล้วสคริปต์ไม่ทำอะไร)
```

### 3.4 Nginx
```bash
sudo apt update && sudo apt install -y nginx
sudo mv ~/kinraidee.tech.nginx.conf /etc/nginx/sites-available/kinraidee.tech
sudo ln -s /etc/nginx/sites-available/kinraidee.tech /etc/nginx/sites-enabled/
sudo rm -f /etc/nginx/sites-enabled/default
sudo nginx -t && sudo systemctl reload nginx
```
config มีทั้ง `listen 80;` และ `listen [::]:80;` (VPS มี IPv6 + โดเมนมี AAAA) — ตรวจ: `curl -4 -I http://kinraidee.tech` และ `curl -6 -I http://kinraidee.tech`

### 3.5 deploy ครั้งแรก
1. GitHub: ตั้ง variable `APP_URL=http://kinraidee.tech`
2. Actions → **Deploy** → Run workflow (branch `main`)
   — ครั้งแรกยังไม่มี `.last_good_tag`: ถ้า smoke test ไม่ผ่าน workflow จะ fail พร้อม log ของ container (ไม่มีเวอร์ชันให้ย้อน)
3. ตรวจบน VPS: `cd ~/app && ./deploy.sh status` (ทุก service `healthy`, last good = sha ที่เพิ่ง deploy)

### 3.6 HTTPS
```bash
sudo apt install -y certbot python3-certbot-nginx
sudo certbot --nginx -d kinraidee.tech -d www.kinraidee.tech --redirect
sudo certbot renew --dry-run
```
แล้วเปลี่ยน variable `APP_URL` เป็น `https://kinraidee.tech`

### 3.7 แอดมินคนแรก
สมัครบัญชีผ่านหน้าเว็บก่อน แล้ว:
```bash
cd ~/app
docker compose run --rm --no-deps backend --app.admin.grant=<username>
# ไม่เปิดเว็บเซิร์ฟเวอร์ — บันทึก audit log แล้วปิดเอง (exit 1 = ไม่พบ username / ถูกระงับ)
```

### 3.7.1 บัญชีผู้ประเมินระบบ (REVIEWER — ดูหน้าแอดมินได้ทุกหน้า แก้อะไรไม่ได้)
```bash
cd ~/app
# สร้าง: อีเมล <username>@example.com (ไม่นับในสถิติ) + รหัสผ่านสุ่มตามกฎ พิมพ์ทางหน้าจอครั้งเดียว (ไม่ลง log)
docker compose run --rm --no-deps backend --app.reviewer.create=<username>
# หลังประเมินเสร็จ — ลบ (ทำได้เฉพาะบัญชี REVIEWER; exit 1 = ไม่พบ / ไม่ใช่ REVIEWER)
docker compose run --rm --no-deps backend --app.reviewer.delete=<username>
```
หรือระงับชั่วคราวในหน้า /admin/users (ปุ่ม "ระงับ") / แอดมินเปลี่ยน role ผู้ใช้เดิมเป็น REVIEWER ได้จากหน้าเดียวกัน.
ผู้ประเมิน: GET /api/admin/** ได้, คำขอแก้ไขทุกแบบ 403 (SecurityConfig) — ปุ่ม/ช่องแก้ไขในหน้าแอดมินกดไม่ได้ + ป้าย "บัญชีดูอย่างเดียว"

### 3.8 สำรอง DB อัตโนมัติ
```bash
~/app/backup-db.sh                # ทดสอบ 1 ครั้ง → ~/backups/mealrec_*.dump
crontab -e
# เพิ่มบรรทัด (ทุกวัน 03:15 เวลาเครื่อง):
15 3 * * * /home/deploy/app/backup-db.sh >> /home/deploy/backups/backup.log 2>&1
```
ควรดึงไฟล์สำรองออกนอก VPS เป็นระยะ: `scp 'deploy@179.197.241.36:backups/*.dump' .`

---

## งานประจำ

### deploy / rollback
- **deploy**: PR → merge เข้า `main` → CI ผ่านทุก job → Deploy อัตโนมัติ (หรือ Actions → Deploy → Run workflow บน main)
- **ดูเวอร์ชัน**: `cd ~/app && ./deploy.sh status` (current / last good / container)
- **rollback ด้วยมือ** (ระบุ tag เอง — ดู tag ได้จาก Actions หรือ `docker images | grep sha-`):
  ```bash
  cd ~/app
  ./deploy.sh up sha-1a2b3c4          # tag อยู่ในเครื่อง (เก็บ 3 เวอร์ชันล่าสุด) → เปลี่ยนทันที รอ healthy
  ./deploy.sh mark-good sha-1a2b3c4   # ให้เป็นเวอร์ชันที่ rollback อัตโนมัติจะกลับมา
  ./deploy.sh rollback                # หรือกลับไป .last_good_tag
  ```
  tag ที่ไม่อยู่ในเครื่อง: `docker login ghcr.io -u <github-user>` (PAT แบบ classic สิทธิ์ `read:packages` วางที่ prompt) →
  `./deploy.sh up sha-...` → `docker logout ghcr.io`
- **ห้าม** `docker compose pull` และห้ามแก้ `image:` เป็น `latest` — เวอร์ชันที่รันคือ tag `:deployed` ที่ deploy.sh ตั้ง
- deploy ถัดไปจะทับ rollback ด้วยมือ (Deploy workflow deploy commit ล่าสุดของ main เสมอ)

### เข้า DB บน VPS อย่างปลอดภัย
postgres ไม่เปิดพอร์ตออกนอก container — เข้าได้ทางเดียวคือ `docker compose exec` บน VPS (ไม่ต้องเปิด ufw / ไม่ต้อง bind 5432):
```bash
cd ~/app
docker compose exec postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"'                  # psql แบบโต้ตอบ
docker compose exec -T postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "select count(*) from users"'
```
ใช้ GUI จากเครื่องตัวเอง: เปิดอุโมงค์ SSH ไปที่ container (ไม่เปิดพอร์ตบน VPS)
```bash
ssh -L 15432:$(ssh deploy@179.197.241.36 "docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' kinrai-postgres-1"):5432 deploy@179.197.241.36
# แล้วต่อ localhost:15432 user mealrec_user รหัส DB_PASSWORD ใน ~/app/.env
```
แก้ข้อมูลจริง: สำรองก่อนทุกครั้ง (`./backup-db.sh`)

### restore จาก backup
```bash
cd ~/app
./backup-db.sh                                                    # สำรองสถานะปัจจุบันก่อน
docker compose stop backend frontend
docker compose exec -T postgres sh -c \
  'pg_restore --clean --if-exists --no-owner --single-transaction -U "$POSTGRES_USER" -d "$POSTGRES_DB"' \
  < ~/backups/mealrec_YYYYmmdd_HHMMSS.dump
docker compose up -d --wait                                       # backend โหลดเมนู/ค่าตั้งเข้าหน่วยความจำใหม่ตอนเริ่ม
```
ไฟล์ dump มาจากเวอร์ชัน schema ที่เก่ากว่า → backend (Flyway) migrate ให้เองตอนเริ่ม

### สลับ LLM ระหว่าง none กับ ollama
แก้ `~/app/.env` แล้วเปิด backend ใหม่ (เวอร์ชันเดิม):
```bash
cd ~/app && nano .env
#   none:    LLM_PROVIDER=none
#   ollama:  LLM_PROVIDER=ollama
#            OLLAMA_BASE_URL=http://100.75.70.33:11434
#            LLM_MODEL=qwen3.5:9b          (หรือ qwen2.5:7b)
docker compose up -d backend
docker compose exec backend wget -qO- http://100.75.70.33:11434/api/tags | head -c 200   # ollama: ตรวจว่าเห็นโมเดล
```
โหมด ollama: โน้ตบุ๊กปิด/Ollama ล่ม → คำแนะนำและแชต AI ใช้ template อัตโนมัติ (ไม่ error) — เปิดกลับมาก็ใช้ LLM ได้เองไม่ต้องรีสตาร์ท

### ประเมิน AI (Ollama บนโน้ตบุ๊ก)
- **หลัง deploy ทุกครั้ง**: Deploy workflow ส่งแชต guest 1 ข้อ — Summary ของ run บอก ✅ AI ตอบจริง + เวลา หรือ ⚠️ warning ว่าใช้คำตอบสำรอง
  (โน้ตบุ๊กปิด / `LLM_PROVIDER=none`) — ไม่ทำให้ deploy fail
- **ประเมินเต็มชุด**: Actions → **AI eval** → Run workflow (ว่าง = `vars.APP_URL`) หรือในเครื่อง `python tests/ai-eval/run.py https://kinraidee.tech`
  - 10 ข้อใน `tests/ai-eval/cases.json` (เผ็ด, ไม่เผ็ด, มังสวิรัติ, แพ้กุ้ง ทั้งพิมพ์บอกและตั้งในโปรไฟล์, ขอ 2/3 เมนู, เช้า+เย็น, นอกเรื่อง, อังกฤษ)
    ตรวจด้วยโค้ด: จำนวนเมนู, tag/ชื่อ/วัตถุดิบ (จาก `GET /api/recipes/{id}`), `allergyMatches`, `offTopic`, มื้อใน `groups`, reply เป็นภาษาไทย
  - Summary = ตาราง คำถาม | source | ผ่าน | เหตุผล | เวลา + จำนวนที่ AI ตอบจริง / ผ่านเกณฑ์ / เวลาเฉลี่ย
  - ทุกข้อเป็น fallback = warning (ประเมิน AI ไม่ได้รอบนั้น) · มีข้อไม่ผ่าน = run ล้ม
  - สมัครบัญชีทดสอบใหม่ทุกครั้ง `aieval<สุ่ม>` / `aieval_<สุ่ม>@example.com` (@example.com ไม่นับในหน้าแอดมิน) ใช้โควตาแชตของบัญชีนั้น 10 จาก 30/วัน
- **ลบบัญชีทดสอบ** (ไม่มี API ลบบัญชี — likes/ประวัติแชต/ผลวิเคราะห์ลบตาม ON DELETE CASCADE; ตัวนับโควตาไม่มี FK จึงลบเอง):
  ```bash
  cd ~/app && docker compose exec -T postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"' <<'SQL'
  DELETE FROM ai_chat_usage WHERE subject_type = 'USER' AND subject_key IN (SELECT id::text FROM users WHERE username LIKE 'aieval%' AND email LIKE 'aieval\_%@example.com');
  DELETE FROM users WHERE username LIKE 'aieval%' AND email LIKE 'aieval\_%@example.com';
  SQL
  ```
  (ท้ายรายงานของแต่ละรอบมีคำสั่งลบเฉพาะบัญชีของรอบนั้นด้วย)

### แก้ข้อมูลเมนูด้วยไฟล์ SQL (`database/fixes/*.sql`)
ไฟล์แก้ผ่านชั้นทับ `recipe_override` + audit log (ผู้แก้ = script) — มีโหมดทดลอง (ROLLBACK) / จริง (`-v apply=1`), รันซ้ำได้ไม่ซ้ำ
```bash
# (เครื่องเจ้าของ) copy ไฟล์ขึ้น VPS
ssh deploy@179.197.241.36 'mkdir -p ~/app/fixes'
scp database/fixes/2026-10-24_home_tab_tags.sql deploy@179.197.241.36:~/app/fixes/

# (VPS) สำรอง → ทดลอง → ดูจำนวนแถว/รายการ → จริง → เปิด backend ใหม่
cd ~/app
./backup-db.sh
docker compose exec -T postgres sh -c 'psql -X -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < fixes/2026-10-24_home_tab_tags.sql
docker compose exec -T postgres sh -c 'psql -X -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v apply=1' < fixes/2026-10-24_home_tab_tags.sql
docker compose restart backend          # RecipeOverrides โหลดชั้นทับตอนเริ่ม
```
ย้อนกลับ: แอดมินกด "คืนค่าต้นฉบับ" ของเมนูนั้นในหน้า /admin/menus หรือกู้จากไฟล์สำรอง (หัวข้อ restore จาก backup)

### อื่น ๆ
- **log**: `docker compose logs -f --tail=200 backend` (จำกัด 10MB × 3 ไฟล์ต่อ service)
- **schema ใหม่**: เพิ่ม migration `V22__...` ตามปกติ — backend apply เองตอนเริ่ม (seed ใช้แค่ตั้งเครื่องครั้งแรก)

## ข้อจำกัดบน production

- **LLM** — VPS RAM 4GB รัน Ollama เองไม่ได้: `none` = template เสมอ; `ollama` = พึ่งโน้ตบุ๊ก (ปิดอยู่ → template; แชต AI รอ ~10 วิ ก่อนได้ template เมื่อโน้ตบุ๊กไม่ตอบ)
- **ข้อมูลเมนู** บน VPS มาจาก seed ครั้งเดียว — แก้เมนูในเครื่อง (`recipe_refresh`, รูปเมนูผ่าน `recipe_images`) ไม่ตามไปเอง; แก้บน production ผ่านหน้าแอดมิน (`recipe_override`)
- **manifest.csv** ของเครื่องมือรูปเมนูไม่มีบน VPS (`RECIPE_IMAGES_MANIFEST=""`) — รูปที่แอดมินอัปโหลดบน production ไม่ถูกบันทึกลง `recipe_images/manifest.csv`
- **Swagger** ปิด (`SPRINGDOC_*_ENABLED=false`); `/actuator` เปิดแค่ `health` แบบไม่มีรายละเอียด
- **CLOUDINARY_URL ว่าง** = อัปโหลดรูปโปรไฟล์/รูปเมนูตอบ 503 (รูปเมนูเดิมยังแสดง — เป็น URL สาธารณะใน DB)
- **MAIL_* ยังเป็น CHANGE_ME** = ส่ง OTP ไม่ได้ (ลืมรหัสผ่าน / เปลี่ยนอีเมล / เปลี่ยนรหัสผ่าน)
