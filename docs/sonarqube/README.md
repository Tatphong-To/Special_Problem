# SonarQube — วิเคราะห์คุณภาพและความปลอดภัยของโค้ด

ทำตามคู่มือ SonarQube ของวิชา (ระบบตัวอย่างในคู่มือคือ OWASP Juice Shop — ที่นี่ใช้โปรเจกต์นี้แทน)

| ไฟล์ | ใช้ทำอะไร |
|---|---|
| `sonar-project.properties` | ค่าตั้งการสแกน (ขอบเขตโค้ด, JaCoCo, `sonar.coverage.exclusions`) — scanner อ่านผ่าน `-Dproject.settings` |
| `accepted-issues.csv` | issue ที่ยอมรับโดยไม่แก้ พร้อมเหตุผล (ใช้เป็น comment ตอนกด Accept บน SonarQube และแสดงในรายงาน) — แก้มือได้ บันทึกเป็น **UTF-8 with BOM** (Excel: Save As → "CSV UTF-8") ไม่งั้นภาษาไทยเพี้ยนใน Excel; สคริปต์อ่านได้ทั้งมี/ไม่มี BOM |
| `sonar_report.py` | ส่งออกรายงาน PDF ผ่าน Web API (Community Edition ไม่มีปุ่ม Export PDF) |
| `rounds.json` | ค่าตัวชี้วัดของแต่ละรอบ (token แบบ Global Analysis อ่านประวัติจาก API ไม่ได้ จึงเก็บเอง) |
| `report-round{1,2,3,4}-*.pdf` | รายงานแต่ละรอบ — รอบ 4 มีตารางเทียบ 4 รอบ + ขอบเขตการวัด coverage |

## รัน

```bash
# 1) SonarQube (ครั้งแรก — login แล้วเปลี่ยนรหัส admin, สร้าง Global Analysis Token ที่ My Account → Security)
docker run -d --name sonarqube -p 9000:9000 sonarqube:community

# 2) เทสต์ backend + รายงาน coverage (JaCoCo → backend/target/site/jacoco/jacoco.xml) — ต้องเปิด mealrec-postgres
cd backend && ./mvnw -B -ntp test && cd ..

# 3) สแกน (PowerShell จาก root ของ repo; token ใส่ใน env ไม่เขียนลงไฟล์)
docker run --rm --memory=8g -e SONAR_HOST_URL="http://host.docker.internal:9000" -e SONAR_TOKEN="<token>" `
  -v "${PWD}:/usr/src" sonarsource/sonar-scanner-cli "-Dproject.settings=/usr/src/docs/sonarqube/sonar-project.properties"

# 4) รายงาน PDF — requests + reportlab ใน venv แยก (ไม่ติดตั้งลง venv ของ scraper), ฟอนต์ Tahoma ของ Windows
python -m venv %TEMP%\sonar-venv && %TEMP%\sonar-venv\Scripts\pip install requests reportlab
SONAR_TOKEN=<token> %TEMP%\sonar-venv\Scripts\python docs/sonarqube/sonar_report.py --project special-problem \
  --round 4 --label "..." --commit <sha> --output docs/sonarqube/report-round4-<date>.pdf
```

- scanner เขียนไฟล์ทำงานใน container (`sonar.working.directory=/tmp/scannerwork`) — ไม่เกิด `.scannerwork` ใน repo
- สแกนใช้เวลา ~7–8 นาที (Python + TypeScript นานสุด)

## ขอบเขตการวัด coverage

วัดเฉพาะ **backend** (JUnit 386 เทสต์ + JaCoCo). `sonar.coverage.exclusions=frontend/**,scraper/**` — ยังวิเคราะห์ bug /
vulnerability / code smell ตามปกติ แค่ไม่นับ coverage:

- **frontend** ไม่มี unit test — ทดสอบด้วย e2e Playwright (`tests/e2e/`) ซึ่ง coverage ส่งให้ SonarQube ไม่ได้
- **scraper** เป็นสคริปต์ offline ทดสอบด้วย unittest แยก (`scraper/tests/`)

## ผลแต่ละรอบ (สรุป)

| รอบ | commit | Quality Gate | Bugs | Vulnerabilities | Code Smells | Coverage (backend) | Open issues |
|---|---|---|---|---|---|---|---|
| 1 | 7967bd3 | ผ่าน (ไม่มีเงื่อนไขให้วัด) | 44 | 7 | 13 | 0% (ยังไม่ส่ง) | 64 |
| 2 | 6bf17c2 | ไม่ผ่าน (new_coverage 0%) | 1 | 0 | 11 | 0% (ยังไม่ส่ง) | 12 (+ false positive 17) |
| 3 | 5d39b77 | ผ่าน (new_coverage 100%) | 0 | 0 | 0 | 85.9% | 0 (Accept 12 ข้อตาม `accepted-issues.csv`, false positive 17) |
| 4 | 62680e4 | ผ่าน (new_coverage 86.0%, new issues 0) | 0 | 0 | 0 | 86.0% | 0 — หลังเพิ่มระบบแอดมิน: สแกนแรกพบ issue ใหม่ 9 ข้อ (Bugs 2, Code Smells 7) แก้ครบ ไม่ Accept เพิ่ม |
