# รูปที่หน้าเว็บเรียกใช้ (ไฟล์ใน `frontend/public/`)

ตรวจเมื่อ 2026-10-25 · อัปเดต 2026-10-25 หลังวางรูป pop-up ความชอบ (แปลงเป็น WebP; ต้นฉบับใน `frontend/images_originals/` ซึ่งไม่เข้า git)

**ขอบเขต**
- นับทุกที่ใน `frontend/src` ที่อ้างถึงไฟล์รูป: HTML, TS, CSS และ `index.html` (ไอคอน / og:image)
- นับรวม path ที่สร้างจากโค้ด ได้แก่ `images/analysis/groups/` + key และภาพปะติด `images/food-types/` + ชื่อ ใน pop-up ความชอบ
- ไม่นับรูปเมนูบน Cloudinary และรูปสินค้า Big C / Lotus's ที่มาจาก URL ภายนอก
- backend ไม่ส่ง path รูปของเว็บเรามาเลย (ตรวจ `application.yml`, `*.yml` และโค้ด Java แล้ว)
- ไม่มีไฟล์ manifest (`*.webmanifest`)

**คำอธิบายคอลัมน์**
- **ขนาดแสดงจริง** อ่านจาก CSS ที่จอ 1440px / ≤ 767px
- **แนะนำ** ≈ 2 เท่าของขนาดแสดง สำหรับจอความละเอียดสูง
- **ไฟล์ปัจจุบัน** มาจากการเปิดไฟล์จริง: ขนาดพิกเซล และใสหรือไม่ — "ทึบ (RGBA)" หมายถึงไฟล์มีช่องโปร่งใสแต่ไม่มีจุดใสเลย

---

## ขาด (0 ไฟล์)

ไม่มี — รูป pop-up ความชอบ 5 ไฟล์ที่เคยขาด วางแล้วเมื่อ 2026-10-25 (ดูหัวข้อ "pop-up ความชอบ" ด้านล่าง)

---

## มีแล้ว — แยกตามหน้า

### ทุกหน้า: ไอคอนเว็บ (`frontend/src/index.html`)

| path | ใช้ที่ส่วนไหน | ถ้าขาด | ไฟล์ปัจจุบัน | แนะนำ |
|---|---|---|---|---|
| `frontend/public/favicon.ico` | ไอคอนแท็บเบราว์เซอร์ | ไอคอนเริ่มต้นของเบราว์เซอร์ | 48×48 ใส | `.ico` มีขนาด 16 / 32 / 48 ใส |
| `frontend/public/favicon-32x32.png` | ไอคอนแท็บ (PNG) | ใช้ `favicon.ico` แทน | 32×32 ใส | 32×32 PNG ใส |
| `frontend/public/icon-192.png` | ไอคอน Android / ทางลัด | ใช้ favicon แทน | 192×192 ทึบ | 192×192 PNG ทึบ |
| `frontend/public/apple-touch-icon.png` | ไอคอนเมื่อเพิ่มลงหน้าจอ iOS | iOS ใช้ภาพหน้าจอแทน | 180×180 ทึบ | 180×180 PNG ทึบ (iOS ไม่รองรับพื้นใส) |
| `frontend/public/icon-512.png` | `og:image` ตอนแชร์ลิงก์ (อ้างเป็น URL เต็ม `https://kinraidee.tech/icon-512.png`) | ลิงก์ที่แชร์ไม่มีรูปตัวอย่าง | 512×512 ทึบ | 512×512 PNG ทึบ; จะใช้ภาพแนวนอน 1200×630 ก็ได้ |

### โลโก้: navbar, หน้า Login/Register, แชต AI, แถบด้านข้างแอดมิน

| path | ใช้ที่ส่วนไหน | ถ้าขาด | ไฟล์ปัจจุบัน | แนะนำ |
|---|---|---|---|---|
| `frontend/public/images/main/logo.png` | 5 จุด (ดูรายการด้านล่าง) | รูปแตก (navbar มี alt "โลโก้", แชตมี alt "Smart Pick KinRai") | 800×800 ทึบ (พื้นแดงในตัว — หน้าเว็บตัดเป็นวงกลม) | 256×256 พอ (ปัจจุบัน 115KB); PNG หรือ WebP ทึบ |

โลโก้ไฟล์นี้แสดงที่:
- navbar ทุกหน้าผู้ใช้ — 60×60
- หน้า Login / Register บนมือถือ — 40×40
- แชต AI: กรอบโลโก้ 76×76 และไอคอนบอท 28×28
- แถบด้านข้างแอดมิน — 96×96 (ย่อแถบแล้ว 52×52)

### หน้าแรก (`/`, `kinrai`)

| path | ใช้ที่ส่วนไหน | ถ้าขาด | ไฟล์ปัจจุบัน | แนะนำ |
|---|---|---|---|---|
| `frontend/public/images/banner/b1.png` … `b6.png`, `b4.webp` | จานอาหารแถวบน (เลื่อนวน) | รูปแตก + alt | ประมาณ 530–620 × 250–470, ใส | ประมาณ 440 px ด้านยาว, WebP ใส |
| `frontend/public/images/banner/b7.png` … `b10.png`, `b11.webp`, `b12.webp` | จานอาหารแถวล่าง (เลื่อนวน) | รูปแตก + alt | 494–617 × 404–505, ใส | ประมาณ 440 px ด้านยาว, WebP ใส |

- จานแสดงในกรอบขนาด clamp(150px, 20vh, 220px) — มือถือไม่เกิน 140px
- `b1.png` และ `b7.png` โหลดทันที (eager) รูปอื่นโหลดเมื่อเลื่อนถึง
- PNG ชุดนี้ไฟล์ละ 190–300 KB — แปลงเป็น WebP จะเล็กลงมาก

### หน้าหลัก (`/home`)

| path | ใช้ที่ส่วนไหน | ถ้าขาด | ไฟล์ปัจจุบัน | แนะนำ |
|---|---|---|---|---|
| `frontend/public/images/main/bg.webp` | รูป hero (ชามอาหาร) — กว้างไม่เกิน 640 สูงไม่เกิน 40vh ไม่ครอป | รูปแตก + alt "อาหารแนะนำ" | 680×345 ใส (ตัดขอบใสเหลือ 4%) | ประมาณ 1280×650 WebP ใส; ต้นฉบับ PNG อยู่ใน `images_originals/main/` |
| `frontend/public/images/main/random.png` | ไอคอนการ์ด "สุ่มเมนู" (วงกลม 110×110) | รูปแตก + alt | 432×422 ทึบ (RGBA) | 220×220 WebP; พื้นใสได้ |
| `frontend/public/images/main/ai.png` | ไอคอนการ์ด "แนะนำด้วย AI" (วงกลม 110×110) | รูปแตก + alt | 684×612 ทึบ (RGBA) | 220×220 WebP; พื้นใสได้ |

### หน้า Login / Register และแถบด้านข้างแอดมิน

| path | ใช้ที่ส่วนไหน | ถ้าขาด | ไฟล์ปัจจุบัน | แนะนำ |
|---|---|---|---|---|
| `frontend/public/images/food-types/clean.jpg` | 4 จุด (ดูรายการด้านล่าง) | ดูรายการด้านล่าง | 736×772 ทึบ | 1120×1120 JPG / WebP ทึบ |

ไฟล์นี้ใช้ที่:
- **Login / Register จอใหญ่:** พื้นรูปฝั่งซ้าย (CSS background) ขนาด 560×560 และรูปในกรอบ "Smart Pick"
  - ถ้าขาด: พื้นรูปหายเหลือสีครีม + เงาทึบ และรูปในกรอบแตก
- **Login / Register มือถือ:** แบนเนอร์เต็มกว้าง สูงราว 25% ของจอ
- **แถบด้านข้างแอดมิน:** รูปชาม 150×150
  - ถ้าขาด: รูปแตก (ไม่มี alt)
- **pop-up ความชอบ:** ไอคอน "อาหารคลีน" (ถ้าขาด: emoji 🥗) และช่องแรกของภาพต่อกัน

### pop-up ความชอบ — หน้าสุ่มเมนู `/recommend/random` (เปิดครั้งแรก และปุ่ม "ปรับความชอบ")

รูปรสชาติ + แบนเนอร์ (อ้างจาก `food-preference.service.ts` และ `food-preference-dialog.component.html`):

| path | ใช้ที่ส่วนไหน | ถ้าขาด | ไฟล์ปัจจุบัน | แนะนำ |
|---|---|---|---|---|
| `frontend/public/images/preferences/spicy.webp` | ไอคอนการ์ด "รสเผ็ด" (48×48, มือถือ 36×36, ครอปเต็มกรอบ) | emoji 🌶️ | 128×128 ทึบ (ครอปจัตุรัสกลางภาพ) | 128×128 WebP |
| `frontend/public/images/preferences/sour.webp` | ไอคอนการ์ด "รสเปรี้ยว" | emoji 🍋 | 128×128 ทึบ | เหมือนด้านบน |
| `frontend/public/images/preferences/sweet.webp` | ไอคอนการ์ด "รสหวาน" | emoji 🍯 | 128×128 ทึบ | เหมือนด้านบน |
| `frontend/public/images/preferences/salty.webp` | ไอคอนการ์ด "รสเค็ม" | emoji 🧂 | 128×128 ทึบ | เหมือนด้านบน |
| `frontend/public/images/preferences/banner.webp` | แบนเนอร์ด้านบน pop-up — จอใหญ่ 560×260 (ขั้น 2: 560×130), มือถือ ~358×96 (ขั้น 2: 358×64), ครอปเต็มกรอบ | ภาพต่อกันจาก `images/food-types/` แถวเดียว (จอใหญ่ 5 รูป, มือถือ 3 รูป) | 1120×520 ทึบ (ครอปกลางภาพ), 148 KB | 1120×520 WebP |

ต้นฉบับ (JPG ที่วางมา): `frontend/images_originals/preferences/{spicy,sour,sweet,salty,banner}.jpg`

ตัวเลือกประเภทอาหาร + ภาพต่อกัน (แสดงเฉพาะเมื่อโหลด `banner.webp` ไม่ได้):

| path | ใช้ที่ส่วนไหน | ถ้าขาด | ไฟล์ปัจจุบัน | แนะนำ |
|---|---|---|---|---|
| `frontend/public/images/food-types/stirfry.jpg` | ไอคอน "อาหารผัด" + ภาพปะติด | ไอคอน → 🍳, ภาพปะติด → รูปแตก | 800×800 ทึบ | 400×400 JPG / WebP |
| `frontend/public/images/food-types/fried.jpg` | ไอคอน "อาหารทอด" + ภาพปะติด | 🍗 / รูปแตก | 736×736 ทึบ | เหมือนด้านบน |
| `frontend/public/images/food-types/soup.jpg` | ไอคอน "อาหารต้ม/แกง" + ภาพปะติด | 🍲 / รูปแตก | 736×736 ทึบ | เหมือนด้านบน |
| `frontend/public/images/food-types/noodle.jpg` | ไอคอน "ก๋วยเตี๋ยว" + ภาพปะติด | 🍜 / รูปแตก | 736×736 ทึบ | เหมือนด้านบน |

- ไอคอนแสดง 48×48 (มือถือ 36×36)
- ภาพต่อกันแต่ละช่องประมาณ 112×260 บนจอใหญ่ (5 ช่องแถวเดียว), มือถือ ~119×96 (3 ช่อง)
- `images/food-types/single.jpg` ย้ายไป `frontend/images_originals/food-types/` แล้ว (เดิมใช้เฉพาะช่องที่ 6 ของภาพต่อกัน)

### หน้ารายละเอียดเมนู (`/menu/:id`): กล่องเปรียบเทียบสินค้า

| path | ใช้ที่ส่วนไหน | ถ้าขาด | ไฟล์ปัจจุบัน | แนะนำ |
|---|---|---|---|---|
| `frontend/public/images/stores/bigc.png` | โลโก้ร้านมุมรูปสินค้า (34×34, ไม่ครอป) | ป้ายข้อความ "Big C" | 510×472 ทึบ (RGBA) | 96×96 PNG พื้นใส |
| `frontend/public/images/stores/lotus.png` | โลโก้ร้านมุมรูปสินค้า (34×34, ไม่ครอป) | ป้ายข้อความ "Lotus's" | 330×124 ทึบ (RGBA) | 96×96 PNG พื้นใส |

### หน้าประวัติ (`/history`) และหน้าวิเคราะห์ (`/analysis`) ตอนยังไม่ login

| path | ใช้ที่ส่วนไหน | ถ้าขาด | ไฟล์ปัจจุบัน | แนะนำ |
|---|---|---|---|---|
| `frontend/public/images/history/hotpot.png` | การ์ดสรุปหน้าประวัติ รูปซ้าย (กว้าง 150; จอ ≤ 1199 กว้าง 110) — ซ่อนที่จอ ≤ 767 | กรอบเส้นประพร้อม path | 537×662 ทึบ (RGBA) | 300 px กว้าง, WebP; พื้นใสได้ |
| `frontend/public/images/history/veggies.png` | การ์ดสรุปหน้าประวัติ รูปขวา (กว้าง 150) — ซ่อนที่จอ ≤ 1199 | กรอบเส้นประพร้อม path | 572×800 ทึบ (RGBA) | 300 px กว้าง, WebP; พื้นใสได้ |
| `frontend/public/images/history/brain.png` | หน้าชวนเข้าสู่ระบบ (guest) ของ `/history` และ `/analysis` — กว้างไม่เกิน 320 | กรอบเส้นประพร้อม path | 786×630 ทึบ (RGBA) | 640 px กว้าง, WebP; พื้นใสได้ |

### หน้าวิเคราะห์ (`/analysis`, `/analysis/review`, `/analysis/processing`, `/analysis/result`)

| path | ใช้ที่ส่วนไหน | ถ้าขาด | ไฟล์ปัจจุบัน | แนะนำ |
|---|---|---|---|---|
| `frontend/public/images/analysis/groups/protein.webp` | `/analysis` การ์ดหมู่ 1 — path สร้างจาก key หมู่ | กรอบเส้นประพร้อม path | 514×800 ทึบ | กว้างประมาณ 400 (อัตราส่วน 1 : 0.97 — ครอปให้เต็ม), WebP |
| `frontend/public/images/analysis/groups/carb.webp` | การ์ดหมู่ 2 | เหมือนด้านบน | 548×800 ทึบ | เหมือนด้านบน |
| `frontend/public/images/analysis/groups/mineral.webp` | การ์ดหมู่ 3 | เหมือนด้านบน | 514×800 ทึบ | เหมือนด้านบน |
| `frontend/public/images/analysis/groups/vitamin.webp` | การ์ดหมู่ 4 | เหมือนด้านบน | 669×800 ทึบ | เหมือนด้านบน |
| `frontend/public/images/analysis/groups/fat.webp` | การ์ดหมู่ 5 | เหมือนด้านบน | 659×800 ทึบ | เหมือนด้านบน |
| `frontend/public/images/analysis/review-food.png` | `/analysis/review` รูปในการ์ดหัว (110×84) | กรอบเส้นประพร้อม path | 392×372 ทึบ (RGBA) | 220×168 WebP |
| `frontend/public/images/analysis/health-banner.webp` | pop-up ก่อนวิเคราะห์ — แบนเนอร์สูง 170 (มือถือ 120) | กรอบเส้นประพร้อม path | 668×748 ทึบ | 1000×340 WebP (ครอปแนวนอน) |
| `frontend/public/images/analysis/waiting.png` | `/analysis/processing` รูประหว่างรอ (กว้างไม่เกิน 320, อัตราส่วน 1.15) | กรอบเส้นประพร้อม path | 720×502 ทึบ (RGBA) | 640×556 WebP |
| `frontend/public/images/analysis/score/beneficial.webp` | `/analysis/result` ไอคอนคะแนน "อาหารที่มีประโยชน์" (วงกลม 38×38) | emoji ของด้านนั้น | 96×96 ทึบ | 96×96 WebP |
| `frontend/public/images/analysis/score/limit.webp` | ไอคอนคะแนน "อาหารที่ควรจำกัด" | emoji | 96×96 ทึบ | เหมือนด้านบน |
| `frontend/public/images/analysis/score/sweet-fat-salt.webp` | ไอคอนคะแนน "หวาน มัน เค็ม" | emoji | 96×96 ทึบ | เหมือนด้านบน |
| `frontend/public/images/analysis/score/pattern.webp` | ไอคอนคะแนน "รูปแบบการกิน" | emoji | 96×96 ทึบ | เหมือนด้านบน |

### Dashboard (`/profile/dashboard`)

| path | ใช้ที่ส่วนไหน | ถ้าขาด | ไฟล์ปัจจุบัน | แนะนำ |
|---|---|---|---|---|
| `frontend/public/images/dashboard/banner-left.webp` | แบนเนอร์ "สรุปผลโภชนาการ" รูปซ้าย (สูง 126) | กรอบเส้นประพร้อม path | 800×653 ทึบ | สูง 252, WebP |
| `frontend/public/images/dashboard/banner-right.webp` | แบนเนอร์ รูปขวา (สูง 126) | กรอบเส้นประพร้อม path | 800×745 ทึบ | สูง 252, WebP |

---

## มีแต่ไม่มีที่ไหนใช้

ไม่มี — ทุกไฟล์ใน `frontend/public/` (50 ไฟล์) มีที่อ้างถึง

- `images/food-types/single.jpg` ย้ายไป `frontend/images_originals/food-types/` แล้ว — ภาพต่อกันเหลือ 5 รูปที่ใช้เป็นไอคอนอยู่แล้ว
- ไฟล์ JPG ต้นฉบับของรูป pop-up ย้ายไป `frontend/images_originals/preferences/` (หน้าเว็บใช้ `.webp`)

---

## สรุป

- **ขาด 0 ไฟล์** — รูป pop-up ความชอบ 5 ไฟล์วางแล้ว (`images/preferences/*.webp`); เปิด pop-up ทั้ง 2 ขั้นที่ 390 / 1440 ไม่มี 404
- **ไม่มีใครใช้ 0 ไฟล์** — `food-types/single.jpg` ย้ายไป `images_originals` แล้ว
- **มีแล้ว 50 ไฟล์**
- **ถ้าไฟล์หายไป:** รูปที่ไม่มีของแสดงแทน (จะเห็นเป็นรูปแตก) ได้แก่ โลโก้, จานอาหารหน้าแรก, รูปหน้าหลัก และรูปชามในแถบแอดมิน
- **ควรทำ (ไม่บังคับ):** หลายไฟล์ PNG มีช่องโปร่งใสแต่ทึบทั้งภาพ เช่น `main/ai.png`, `main/random.png`, `history/*.png`, `analysis/waiting.png`, `analysis/review-food.png`, `stores/*.png` และ `banner/b*.png` ใหญ่ไฟล์ละ 190–300 KB
  - แปลงเป็น WebP ที่ขนาดตาม "แนะนำ" จะลดขนาดดาวน์โหลดได้มาก
  - ถ้าเปลี่ยนนามสกุล ต้องแก้ path ในโค้ดด้วย
