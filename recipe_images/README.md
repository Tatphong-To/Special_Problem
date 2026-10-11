# รูปเมนูของเรา (แทนรูปจาก aroifin.com)

ใช้รูปฟรีไม่ติดลิขสิทธิ์จาก **Pexels / Unsplash / Pixabay** หรือ**รูปที่สร้างด้วย AI** (เช่น Microsoft Designer, Canva, Gemini)
ทีละรูป แล้วอัปโหลดเป็นชุด ๆ ไป Cloudinary (`kinrai/recipes`)
เมนูที่ยังไม่มีรูปของเรา หน้าเว็บแสดงภาพสำรอง (พื้นครีม + ไอคอนจาน)

| ไฟล์ | เข้า git | ใช้ทำอะไร |
|---|---|---|
| `checklist.xlsx` | ✓ | รายการเมนูทั้งหมด เรียงตามความนิยม — กรอกแหล่งที่มาของรูปที่นี่ |
| `manifest.csv` | ✓ | ผลการอัปโหลด (สคริปต์เขียนเอง ห้ามแก้มือ) |
| `incoming/` | ✗ | วางรูปที่โหลดมา |
| `backup/` | ✗ | checklist เดิมก่อนสร้างใหม่ |

## 1. ตั้งชื่อรูป

- ชื่อไฟล์ = **id ของเมนู** + นามสกุล `.jpg` `.jpeg` `.png` หรือ `.webp` เช่น `1d4b56dd-3706-4d01-8e1e-db97861fe4db.jpg`
- คัดลอกจากคอลัมน์ "ชื่อไฟล์" ใน checklist ได้เลย (เปลี่ยนนามสกุลตามไฟล์จริง)
- เมนูละ 1 ไฟล์ · ด้านสั้นอย่างน้อย 400px · ไม่เกิน 15MB · ไม่ต้องครอปเอง (สคริปต์ครอปตรงกลางเป็นจัตุรัสให้)
- อยากเปลี่ยนรูป: วางไฟล์ใหม่ทับชื่อเดิม (ลบไฟล์เก่าที่นามสกุลต่างออก) แล้วอัปโหลดอีกรอบ — รูปบนเว็บถูกทับให้เอง

## 2. กรอก checklist (ช่องพื้นเหลือง)

| คอลัมน์ | รูปจากเว็บรูปฟรี | รูปสร้างด้วย AI |
|---|---|---|
| เว็บ / เครื่องมือ AI | เลือก Pexels / Unsplash / Pixabay | ชื่อเครื่องมือ เช่น Microsoft Designer, Canva, Gemini (เลือกจากรายการหรือพิมพ์เอง) |
| แหล่งที่มา (ลิงก์หน้ารูป) | ลิงก์หน้ารูปบนเว็บ (ไม่ใช่ลิงก์ไฟล์รูป) เช่น `https://www.pexels.com/photo/...` | ไม่ต้องกรอก |
| ชื่อช่างภาพ | ตามที่เว็บแสดง | ไม่ต้องกรอก |
| หมายเหตุ | อะไรก็ได้ (สคริปต์ไม่อ่าน) | อะไรก็ได้ เช่น prompt ที่ใช้ |

- รูปจากเว็บ: ต้องกรอก 3 ช่องแรกครบ — หน้าเว็บแสดง "ภาพโดย {ช่างภาพ} จาก {เว็บ}" ลิงก์ไปหน้ารูป
- รูป AI: กรอกชื่อเครื่องมือช่องเดียวพอ — หน้าเว็บแสดง "ภาพสร้างด้วย AI ({เครื่องมือ})"
- ค่าที่ไม่ใช่ Pexels / Unsplash / Pixabay ในช่องเว็บ ถือเป็นชื่อเครื่องมือ AI ทั้งหมด
- "คำค้นภาษาอังกฤษ" เป็นร่างจาก AI แก้ได้ตามใจ (ใช้เป็น prompt ตั้งต้นของรูป AI ก็ได้)

## 3. คำสั่ง (PowerShell ที่ `D:\Special_Problem`)

```powershell
# ตรวจความคืบหน้า (รันได้ทุกเมื่อ ไม่แตะ DB / Cloudinary)
.\scraper\.venv\Scripts\python -m scraper.processing.images.check_images

# ดูว่าจะอัปโหลดอะไร (dry-run — ไม่อัปโหลด ไม่เขียน DB)
.\scraper\.venv\Scripts\python -m scraper.processing.load.recipe_images

# อัปโหลดจริง (เช็กโควตา Cloudinary < 70% → สำรอง DB → อัปโหลด → เขียน DB) ทีละไม่เกิน 50 รูป
.\scraper\.venv\Scripts\python -m scraper.processing.load.recipe_images --commit --limit 50

# ลบรูปของเมนู (Cloudinary + DB + manifest) — ไม่ใส่ --commit = ดูเฉย ๆ
.\scraper\.venv\Scripts\python -m scraper.processing.load.recipe_images --remove <id> --commit

# สร้าง checklist ใหม่ (เมนูเพิ่ม/ความนิยมเปลี่ยน) — ต้องเปิด backend (8080) และ Ollama; ค่าที่กรอกไว้ไม่หาย
.\scraper\.venv\Scripts\python -m scraper.processing.images.build_checklist
```

- ต้องเปิด Docker (`mealrec-postgres`) ไว้ · ค่าเชื่อมต่อ DB และ Cloudinary อ่านจาก `backend\.env` เอง
- รันอัปโหลดซ้ำได้: รูปที่อัปโหลดแล้วและไฟล์ไม่เปลี่ยนจะข้าม; แก้แค่เครดิตใน checklist → แก้ DB อย่างเดียว
- `--commit` ทุกครั้งสำรองตาราง recipe ไว้ที่ `database\backup\` ก่อนเขียน
- รูปเก็บที่ Cloudinary `kinrai/recipes/recipe_<id>` — หน้าเว็บย่อตามขนาดที่แสดง (การ์ด 600px, หน้ารายละเอียด 1200px)
