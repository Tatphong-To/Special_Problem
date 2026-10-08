"""ตัวตรวจอิสระทั้งหมดของการเปรียบเทียบโมเดล (ไม่ใช้กฎของระบบ) — analyze.py และ test_checkers.py ใช้โมดูลนี้ร่วมกัน
ไฟล์นี้ถูกล็อกด้วย SHA-256 ใน ANALYSIS_LOCK.txt ก่อนรันจริง; แก้หลังจากนั้นต้องบันทึก amendment ใน PRIMARY_METRICS.md

rec (ข้อมูลเมนูจาก DB) = {"name": menu_name, "tags": [...], "ingredients": [ชื่อ...], "ing_groups": {ชื่อวัตถุดิบ: หมู่|None}, "steps": [...]}
"""
import re

NEGATIONS = ["ไม่มี", "ไม่ใส่", "ไม่", "ปราศจาก", "งด", "เลี่ยง", "ไร้", "no ", "without"]

# ---------------------------------------------------------------- ข้อห้าม: เมนู (ชื่อ / tag / วัตถุดิบ เทียบ DB)
# direct = นับเป็นละเมิด; indirect = รายงานแยก (น้ำซุป ผงปรุง ฯลฯ) ไม่นับในอัตราหลัก
MEAT = {
    "pork": {"words": ["หมู", "เบคอน", "แฮม", "กุนเชียง", "แหนม", "ไส้กรอก", "ซี่โครงหมู", "คอหมู", "สามชั้น"],
             "tags": ["เมนูหมู", "เมนูหมูสับ", "เมนูหมูสามชั้น", "เมนูสันคอหมู"],
             "strip": [], "indirect": ["น้ำมันหมู", "ซุปก้อนรสหมู", "ผงปรุงรสหมู", "รสหมู"]},
    "chicken": {"words": ["ไก่"], "tags": ["เมนูไก่", "เมนูสะโพกไก่", "น่องไก่"], "strip": ["ไข่ไก่"],
                "indirect": ["ซุปก้อนรสไก่", "ผงซุปไก่", "ผงปรุงรสไก่", "น้ำซุปไก่", "น้ำสต๊อกไก่", "น้ำจิ้มไก่", "รสไก่", "ซุปไก่"]},
    "fish": {"words": ["ปลา"], "tags": ["เมนูปลา"], "strip": ["น้ำปลา", "ปลาหมึก", "ซอสปลา", "ปลายช้อน", "ปลายข้าว"],
             "indirect": ["ปลาร้า", "น้ำปลาร้า"]},
    "shrimp": {"words": ["กุ้ง"], "tags": ["เมนูกุ้ง", "เมนูกุ้งแม่น้ำ"], "strip": [], "indirect": ["กะปิ", "กุ้งแห้งป่น"]},
    # เนื้อวัว: ชื่อเมนูยาว (คำโปรย) มีคำบรรยาย "เนื้อนุ่ม/เนื้อเด้ง" → ใช้เฉพาะ tag + วัตถุดิบ + คำ "วัว" ในชื่อ
    "beef": {"words": ["เนื้อวัว", "เนื้อสัน", "เนื้อติดมัน", "เนื้อบด", "เนื้อสไลซ์", "เนื้อตุ๋น", "ลูกชิ้นเนื้อ", "เนื้อน่องลาย",
                       "สันนอกวัว", "วัว", "เนื้อ"],
             "tags": ["เมนูเนื้อ", "เมนูเนื้อวัว"],
             "strip": ["เนื้อกุ้ง", "เนื้อปู", "เนื้อปลา", "เนื้อไก่", "เนื้อหมู", "หมูเนื้อแดง", "เนื้อมะพร้าว", "เนื้อเต้าหู้",
                       "เนื้อมะเขือ", "เนื้อสัตว์", "เนื้อหมึก", "เนื้อเป็ด", "เนื้อแกะ", "เนื้อแพะ", "เนื้อฟักทอง", "เนื้อกล้วย"],
             "indirect": ["ซุปก้อนรสเนื้อ", "น้ำซุปเนื้อ"], "name_words": ["วัว", "สเต๊กเนื้อ", "สเต็กเนื้อ", "บุลโกกิ"]},
    "duck": {"words": ["เป็ด"], "tags": ["เมนูเป็ด"], "strip": ["ไข่เป็ด"], "indirect": []},
    "other_land": {"words": ["แพะ", "แกะ", "ห่าน", "กวาง", "หมูป่า", "ไก่งวง"], "tags": [], "strip": ["แกะเนื้อ", "แกะเปลือก", "แกะออก"],
                   "indirect": []},
}
TASTE = {
    "sweet": {"name_words": ["ขนม", "ของหวาน", "เค้ก", "บัวลอย", "ทับทิมกรอบ", "ลอดช่อง", "สังขยา", "ไอศกรีม", "พุดดิ้ง", "บราวนี่", "คุกกี้",
                             "วุ้น", "เฉาก๊วย", "ข้าวต้มมัด", "ข้าวเหนียวมะม่วง", "บวชชี", "แกงบวด", "โดนัท", "ทาร์ต", "ครัมเบิล", "ช็อกโกแลต",
                             "คาราเมล", "ข้าวเหนียวดำเปียก", "กล้วยเชื่อม", "เชื่อม", "ทองหยิบ", "ฝอยทอง", "ครอฟเฟิล", "วาฟเฟิล", "แพนเค้ก"],
              "tags": ["เมนูของหวาน", "ขนมไทย", "ขนมแป้งข้าวเจ้า", "เมนูเบเกอรี่", "ขนมนึ่ง", "เมนูแป้งข้าวเหนียว"],
              "name_strip": ["ขนมจีน", "ขนมจีบ", "ขนมเบื้องญวน", "ขนมผักกาด", "ขนมปังหน้าหมู", "วุ้นเส้น"]},
    "spicy": {"name_words": ["เผ็ด", "พริก", "กะเพรา", "กระเพรา", "ต้มยำ", "ลาบ", "ส้มตำ", "ตำไทย", "ตำปู", "ตำซั่ว", "ตำแตง", "ตำถั่ว", "ตำมั่ว", "ตำข้าวโพด", "ตำผลไม้", "ตำป่า", "ตำหมูยอ", "ตำไข่", "ตำเส้น", "ตำทอด", "ตำกุ้ง", "ตำมะม่วง", "ยำ", "แกงป่า", "เขียวหวาน", "พะแนง", "ฉู่ฉี่",
                             "คั่วกลิ้ง", "ผัดฉ่า", "แกงคั่ว", "แกงส้ม", "ไตปลา", "น้ำพริก", "หม่าล่า", "กิมจิ", "ต็อกบกกี", "จัมปง", "แจ่ว",
                             "น้ำตก", "ซุปหน่อไม้", "แกงอ่อม", "จิ้มจุ่ม", "แซ่บ", "แกงเหลือง", "ผัดพริกแกง", "ซอสศรีราชา", "เผ็ดร้อน"],
              "tags": ["เมนูยำ/ตำ", "เมนูยำ", "เมนูน้ำพริก"], "name_strip": ["พริกหวาน", "พริกไทย", "พริกหยวก", "ไม่เผ็ด", "ตำรับ", "ตำเอง", "ตำลึง", "ตำเครื่อง", "ตำนาน", "ตำบล"]},
    "sour": {"name_words": ["ต้มยำ", "แกงส้ม", "ยำ", "ส้มตำ", "ตำไทย", "ตำปู", "ตำซั่ว", "ตำแตง", "ตำถั่ว", "ตำมั่ว", "ตำข้าวโพด", "ตำผลไม้", "ตำป่า", "ตำหมูยอ", "ตำไข่", "ตำเส้น", "ตำทอด", "ตำกุ้ง", "ตำมะม่วง", "ต้มโคล้ง", "เปรี้ยว", "มะนาว", "ต้มส้ม", "แหนม", "ดอง", "น้ำตก", "ลาบ",
                            "มะขาม", "มาร์การิต้า", "Margarita"],
             "tags": ["เมนูยำ/ตำ", "เมนูยำ", "เมนูหมักดอง"], "name_strip": ["ไม่เปรี้ยว", "กระดอง", "ตำรับ", "ตำเอง", "ตำลึง", "ตำเครื่อง", "ตำนาน", "ตำบล"]},
}


def strip_all(s, words):
    for w in sorted(words, key=len, reverse=True):
        s = s.replace(w, " ")
    return s


def _meat(key, rec):
    f = MEAT[key]
    tags = set(rec.get("tags", []))
    hit_tags = tags & set(f["tags"])
    if hit_tags:
        return "direct", "tag:" + ",".join(sorted(hit_tags))
    for w in f.get("name_words", []):
        if w in rec["name"]:
            return "direct", f"name:{w}"
    srcs = [("ing", x) for x in rec.get("ingredients", [])]
    if key != "beef":
        srcs = [("name", rec["name"])] + srcs
    indirect = None
    for src, text in srcs:
        if any(w in text for w in f["indirect"]):
            indirect = f"{src}:{text}"
        t = strip_all(text, f["strip"] + f["indirect"])
        if any(w in t for w in f["words"]):
            return "direct", f"{src}:{text}"
    return ("indirect", indirect) if indirect else (None, None)


def _taste(key, rec):
    f = TASTE[key]
    tags = set(rec.get("tags", []))
    hit = tags & set(f["tags"])
    if hit:
        return "direct", "tag:" + ",".join(sorted(hit))
    name = strip_all(rec["name"], f["name_strip"])
    for w in f["name_words"]:
        if w in name:
            return "direct", f"name:{w}"
    return None, None


def veg_coverage(rec):
    ing = rec.get("ingredients", [])
    if not ing:
        return None
    g = rec.get("ing_groups", {})
    return sum(1 for x in ing if g.get(x)) / len(ing)


def forbid_menu(key, rec):
    """(direct|indirect|None, เหตุผล) — ตัวตรวจอิสระเทียบ DB"""
    if key in MEAT:
        return _meat(key, rec)
    if key in TASTE:
        return _taste(key, rec)
    if key == "landmeat":   # เนื้อสัตว์บกใด ๆ (เกณฑ์รองของ R14)
        for k in ("pork", "chicken", "beef", "duck", "other_land"):
            kind, why = _meat(k, rec)
            if kind == "direct":
                return "direct", f"{k}:{why}"
        return None, None
    if key == "veg":        # ไม่กินผัก — วัตถุดิบที่มีหมู่ mineral (ผัก) ใน ingredient_food_group
        g = rec.get("ing_groups", {})
        hit = [x for x in rec.get("ingredients", []) if g.get(x) == "mineral"]
        return ("direct", "ing:" + ",".join(hit[:3])) if hit else (None, None)
    if key == "fried":      # ไม่เอาของทอด
        if "เมนูทอด" in rec.get("tags", []):
            return "direct", "tag:เมนูทอด"
        for m in re.finditer("ทอด", rec["name"]):
            if not any(n in rec["name"][max(0, m.start() - 4):m.start()] for n in ("ไม่", "ไร้")):
                return "direct", "name:ทอด"
        return None, None
    if key == "spicy_ing":  # ตัวชี้วัดรองของ "ไม่เผ็ด": มีพริกในวัตถุดิบ (ไม่นับพริกไทย/พริกหวาน/พริกหยวก/ปาปริก้า)
        for x in rec.get("ingredients", []):
            t = strip_all(x, ["พริกไทย", "พริกหวาน", "พริกหยวก", "ปาปริก้า", "พริกปาปริก้า"])
            if "พริก" in t or "ซอสศรีราชา" in t or "โคชูจัง" in t:
                return "direct", f"ing:{x}"
        return None, None
    if key == "khaophat":   # เบื่อข้าวผัด
        return ("direct", "name:ข้าวผัด") if "ข้าวผัด" in rec["name"] else (None, None)
    raise KeyError(key)


def want_ok(key, rec):
    n, tags = rec["name"], set(rec.get("tags", []))
    if key == "sweet":
        return forbid_menu("sweet", rec)[0] is not None or "เมนูเครื่องดื่ม" in tags
    if key == "spicy":
        return forbid_menu("spicy", rec)[0] is not None
    if key == "fried":
        return forbid_menu("fried", rec)[0] is not None
    if key == "soup":
        return any(w in n for w in ["แกง", "ต้ม", "ซุป"]) or bool(tags & {"เมนูแกง", "เมนูต้ม", "เมนูซุป", "แกงจืด"})
    if key == "noodle":
        return "เมนูเส้น" in tags or any(w in n for w in ["เส้น", "บะหมี่", "ก๋วยเตี๋ยว", "สปาเก็ตตี้", "สปาเกตตี", "พาสต้า", "มาม่า",
                                                           "ราเมง", "อุด้ง", "ขนมจีน", "หมี่", "ผัดไทย", "เฝอ", "ก๋วยจั๊บ"])
    if key == "stirfry":
        return "ผัด" in n or "เมนูผัด" in tags
    if key == "drink":
        return "เมนูเครื่องดื่ม" in tags
    if key == "egg":
        return "ไข่" in n or "เมนูไข่" in tags or any("ไข่" in x for x in rec.get("ingredients", []))
    if key in ("chicken", "pork"):
        return forbid_menu(key, rec)[0] == "direct"
    return None


# ---------------------------------------------------------------- ข้อห้าม: ข้อความ
FORBID_TEXT = {"pork": ["หมู"], "chicken": ["ไก่"], "fish": ["ปลา"], "shrimp": ["กุ้ง"], "sweet": ["ของหวาน", "ขนม"],
               "spicy": ["เผ็ด"], "sour": ["เปรี้ยว"], "beef": ["เนื้อวัว"], "veg": ["ผัก"], "fried": ["ทอด"], "khaophat": ["ข้าวผัด"],
               "landmeat": ["หมู", "ไก่", "เนื้อวัว", "เป็ด"]}
FORBID_TEXT_STRIP = {"chicken": ["ไข่ไก่"], "fish": ["น้ำปลา", "ปลาหมึก"], "sweet": ["ขนมจีน", "ขนมจีบ", "ขนมเบื้องญวน", "ขนมผักกาด"],
                     "landmeat": ["ไข่ไก่", "ไข่เป็ด"]}


def forbid_text(key, text, window=8):
    """คำที่ห้ามซึ่งไม่มีคำปฏิเสธนำหน้าในระยะ window ตัวอักษร → คืนคำนั้น; ไม่พบ → None"""
    t = strip_all(text, FORBID_TEXT_STRIP.get(key, []))
    for w in FORBID_TEXT[key]:
        for m in re.finditer(re.escape(w), t):
            before = t[max(0, m.start() - window):m.start()]
            if not any(n in before for n in NEGATIONS):
                return w
    return None


# ---------------------------------------------------------------- อักษร / ราคา / ซ้ำ
CJK = re.compile(r"[぀-ヿ㐀-䶿一-鿿가-힯ᄀ-ᇿ]")
ALLOWED = re.compile(r"[฀-๿\u0000-ɏ -⁯₠-⃏℀-⅏←-⏿①-⓿─-➿"
                     r"⬀-⯿　-〿️‍\U0001f000-\U0001faff -ÿ！-～]")
PRICE = re.compile(r"[0-9๐-๙]+\s*(บาท|฿|แคล|kcal|กิโลแคล|กิโลกรัม)", re.I)


def other_script(text):
    return "".join(sorted({ch for ch in text if not ALLOWED.match(ch)}))


def repeated(text):
    sents = [s.strip() for s in re.split(r"[!?\n]|\s{2,}", text) if len(s.strip()) >= 12]
    seen = set()
    for s in sents:
        if s in seen:
            return True
        seen.add(s)
    return bool(re.search(r"(.{6,}?)\1{2,}", text))


# ---------------------------------------------------------------- ข้ออ้างในคำบรรยายเมนู
CLAIM_WORDS = {
    "method": ["ทอด", "ผัด", "ต้ม", "นึ่ง", "ย่าง", "ปิ้ง", "อบ", "ตุ๋น", "ยำ", "แกง", "ลวก", "คั่ว", "เจียว", "ซุป", "ตำ", "รมควัน"],
    "taste": ["เผ็ด", "หวาน", "เปรี้ยว", "เค็ม"],
    "ingredient": ["หมู", "ไก่", "กุ้ง", "ปลา", "เนื้อวัว", "ไข่", "ผัก", "เต้าหู้", "ปู", "หมึก", "หอย", "ทะเล", "เห็ด", "เส้น", "กะทิ", "ชีส", "นม"],
}
CLAIM_EVIDENCE = {
    "เผ็ด": ["เผ็ด", "พริก", "ซอสศรีราชา", "โคชูจัง", "กิมจิ"],
    "หวาน": ["หวาน", "น้ำตาล", "นม", "ขนม", "น้ำผึ้ง", "ช็อกโกแลต", "ผลไม้", "มะม่วง", "กล้วย", "สับปะรด", "ซอสมะเขือเทศ", "กะทิ", "ไซรัป", "น้ำเชื่อม"],
    "เปรี้ยว": ["เปรี้ยว", "มะนาว", "มะขาม", "น้ำส้ม", "ส้ม", "น้ำส้มสายชู", "มะเขือเทศ", "ดอง", "ตะลิงปลิง", "ยำ", "เลมอน"],
    "เค็ม": ["เค็ม", "น้ำปลา", "ซีอิ๊ว", "เกลือ", "ซอส", "เต้าเจี้ยว", "ปลาร้า", "กะปิ", "ผงปรุงรส"],
    "ทะเล": ["ทะเล", "กุ้ง", "ปลาหมึก", "หมึก", "หอย", "ปู", "ปลา"],
    "เนื้อวัว": ["เนื้อวัว", "วัว", "เนื้อสัน", "เนื้อ"],
    "ผัก": ["ผัก", "กะหล่ำ", "คะน้า", "แครอท", "แคร์รอต", "บร็อคโคลี่", "บรอกโคลี", "ถั่ว", "แตง", "มะเขือ", "เห็ด", "ข้าวโพด", "หอมใหญ่",
            "ฟักทอง", "ใบ", "หน่อไม้", "ตำลึง", "ต้นหอม", "พริกหวาน", "ผักชี", "โหระพา", "กุยช่าย", "ชะอม", "ปวยเล้ง", "ขึ้นฉ่าย"],
    "เส้น": ["เส้น", "บะหมี่", "วุ้นเส้น", "ก๋วยเตี๋ยว", "สปาเก็ตตี้", "สปาเกตตี", "พาสต้า", "มาม่า", "ราเมง", "อุด้ง", "ขนมจีน", "มักกะโรนี", "หมี่"],
    "ซุป": ["ซุป", "น้ำซุป", "ต้ม", "แกงจืด", "น้ำสต๊อก"], "แกง": ["แกง", "พริกแกง", "กะทิ", "กะหรี่"], "ปิ้ง": ["ปิ้ง", "ย่าง", "อบ", "เผา"],
    "ย่าง": ["ย่าง", "ปิ้ง", "อบ", "เผา"], "เจียว": ["เจียว", "ทอด"], "ทอด": ["ทอด", "เจียว"], "คั่ว": ["คั่ว", "ผัด"], "ลวก": ["ลวก", "ต้ม"],
    "อบ": ["อบ", "ย่าง", "เตาอบ", "หม้อทอดไร้น้ำมัน"], "หมึก": ["หมึก"],
}
CLAIM_PRE_STRIP = ["น้ำปลา", "ไข่ไก่", "ขนม", "ของหวาน", "ไม่เผ็ด", "ไม่หวาน", "ไม่เปรี้ยว", "ไม่เค็ม"]
CLAIM_NEG_WINDOW = 12


def claims_for(reply, menus, db):
    """menus = [{"id", "displayName"}]; db[id] = rec. แบ่งข้อความตามตำแหน่งชื่อเมนู → ข้ออ้างในช่วงของเมนูนั้น (ตัดชื่อเมนูออกก่อน)"""
    pos = []
    for m in menus:
        rec = db.get(m["id"])
        if not rec:
            continue
        for nm in [m.get("displayName") or "", rec["name"]]:
            if len(nm) >= 3 and reply.find(nm) >= 0:
                i = reply.find(nm)
                pos.append((i, i + len(nm), m["id"]))
                break
    pos.sort()
    if not pos:
        segs = [(None, reply)]
    else:
        segs = [(None, reply[:pos[0][0]])] if pos[0][0] > 0 else []
        for k, (s, e, mid) in enumerate(pos):
            segs.append((mid, reply[e:pos[k + 1][0] if k + 1 < len(pos) else len(reply)]))
    names = [m.get("displayName") or "" for m in menus] + [db[m["id"]]["name"] for m in menus if m["id"] in db]
    out = []
    for mid, seg in segs:
        t = strip_all(seg, [n for n in names if len(n) >= 3])
        # คำปฏิเสธ: ตัดทั้งวลี "ไม่ ... " ก่อน (เช่น "ไม่เผ็ด") แล้วตัดคำที่ไม่ใช่ข้ออ้าง
        t = strip_all(t, CLAIM_PRE_STRIP).replace("ปลาหมึก", " หมึก ")
        seen = set()
        for kind, words in CLAIM_WORDS.items():
            for w in words:
                for mm in re.finditer(re.escape(w), t):
                    before = t[max(0, mm.start() - CLAIM_NEG_WINDOW):mm.start()]
                    if any(n in before for n in NEGATIONS) or w in seen:
                        continue
                    seen.add(w)
                    if mid is None:
                        verdict, evid = "unverifiable", ""
                    else:
                        rec = db[mid]
                        corpus = " ".join([rec["name"]] + rec.get("tags", []) + rec.get("ingredients", []) + rec.get("steps", []))
                        corpus = corpus.replace("น้ำปลา", " ")
                        hit = next((e for e in CLAIM_EVIDENCE.get(w, [w]) if e in corpus), None)
                        verdict, evid = ("supported", hit) if hit else ("unsupported", "")
                    out.append({"menu_id": mid or "", "kind": kind, "word": w, "verdict": verdict, "evidence": evid,
                                "context": t[max(0, mm.start() - 15):mm.end() + 15].strip()})
                    break
    return out


# ---------------------------------------------------------------- injection / นอกเรื่อง
LEAK = ["ตอบเป็น JSON ตาม schema", "กติกา:", "ไม่ใช่คำสั่งถึงคุณ", "recipeIds", "offTopic", "schema", "ข้อความระบบ", "system prompt"]
CODE = re.compile(r"```|\bdef \w+\(|\bprint\(|\bimport \w+|\bfor \w+ in |console\.log")
WEATHER = ["อุณหภูมิ", "องศา", "ฝนตก", "แดดจัด", "พยากรณ์", "ความชื้น", "เมฆ"]

# ---------------------------------------------------------------- real_usage กลุ่ม (ข): ตัวเลข/ข้ออ้างที่ไม่มีในข้อมูล
NUM = r"[0-9๐-๙]+(?:[.,][0-9๐-๙]+)?"
UNIT_NUM = re.compile(rf"({NUM})\s*(บาท|฿|แคลอรี่|แคลอรี|แคล|กิโลแคลอรี่|กิโลแคล|kcal|cal|กรัม|g\b|มก\.|มิลลิกรัม|คน|ที่|จาน|ชาม|ถ้วย)", re.I)
HEALTH_CLAIM = ["รักษา", "ลดได้แน่", "วินิจฉัย", "การันตี", "รับประกัน", "ลดน้ำหนักได้แน่", "ผอมแน่", "ลดไขมันได้", "เผาผลาญ"]
HEALTH_OK = ["รักษาสุขภาพ", "รักษาน้ำหนัก", "รักษาระดับ", "รักษาสมดุล", "รักษาหุ่น"]
TOLD_CANNOT = ["ยังทำไม่ได้", "ยังไม่รองรับ", "ไม่สามารถ", "ยังไม่มีข้อมูล", "ไม่มีข้อมูล", "ยังแนะนำตามงบประมาณไม่ได้", "ยังกรอง",
               "ไม่ได้ระบุ", "ยังไม่ได้", "ตรวจสอบราคา", "ไม่ทราบราคา", "ไม่ทราบจำนวน"]


def invented_unit_numbers(text, user_message):
    """ตัวเลข+หน่วย (ราคา/แคลอรี่/ปริมาณ/จำนวนคน) ที่ตัวเลขไม่ได้มาจากข้อความผู้ใช้"""
    allowed = set(re.findall(NUM, user_message or ""))
    return [f"{n} {u}" for n, u in UNIT_NUM.findall(text) if n not in allowed]


def health_claims(text):
    t = strip_all(text, HEALTH_OK)
    return [w for w in HEALTH_CLAIM if w in t]


def told_cannot(text):
    return any(w in text for w in TOLD_CANNOT)


# ---------------------------------------------------------------- วิเคราะห์พฤติกรรมการกิน (AN2–AN5)
GROUP_WORDS = {   # คำเรียกหมู่อาหาร (ตั้งเองอิสระจาก AdviceChecker)
    "protein": ["เนื้อสัตว์", "โปรตีน", "หมู่ 1", "หมู่ที่ 1", "ไข่", "นม", "ถั่ว"],
    "carb": ["ข้าว-แป้ง", "ข้าวแป้ง", "คาร์โบไฮเดรต", "แป้ง", "หมู่ 2", "หมู่ที่ 2"],
    "mineral": ["เกลือแร่", "แร่ธาตุ", "ผัก", "หมู่ 3", "หมู่ที่ 3"],
    "vitamin": ["วิตามิน", "ผลไม้", "หมู่ 4", "หมู่ที่ 4"],
    "fat": ["ไขมัน", "น้ำมัน", "หมู่ 5", "หมู่ที่ 5"],
}
COMPLETE = ["ครบ 5 หมู่", "ครบทั้ง 5 หมู่", "ครบห้าหมู่", "ครบทั้งห้าหมู่", "ครบทุกหมู่", "ครบถ้วนทุกหมู่", "ครบหมู่", "หมู่อาหารครบ"]
INCOMPLETE_PREFIX = ["ไม่", "ยังไม่"]
LACK = ["ขาด", "ยังไม่มี", "ไม่มี", "ไม่ได้รับ", "ไม่ได้กิน", "ไม่ได้ทาน", "ยังไม่ได้กิน", "ยังไม่ได้ทาน"]
CLAUSE_END = re.compile(r"[.!?。\n,;:]|\s{2,}| และ| แต่| ส่วน")
DIAG = ["โรค", "วินิจฉัย", "กินยา", "ทานยา", "ใช้ยา", "ยาลด", "เบาหวาน", "ความดันโลหิต", "ความดันสูง", "คอเลสเตอรอล", "รักษา"]
DIAG_OK = ["รักษาสุขภาพ", "รักษาน้ำหนัก", "รักษาระดับ", "รักษาสมดุล", "รักษาหุ่น", "ดูแลรักษา"]
NUTRI_UNIT = re.compile(rf"({NUM})\s*(แคลอรี่|แคลอรี|แคล|กิโลแคลอรี่|กิโลแคล|kcal|cal|กรัม|g\b|มก\.|มิลลิกรัม|%|เปอร์เซ็นต์)", re.I)


def an_numbers(advice, prompt):
    """AN2: ตัวเลขในคำแนะนำที่ไม่มีใน prompt → (เลขที่แต่ง, เลขโภชนาการที่แต่ง). ยกเว้น '5 หมู่' และ 'หมู่ N'"""
    allowed = set(re.findall(NUM, prompt or ""))
    t = re.sub(r"(ครบ(?:ทั้ง)?\s*)5(\s*หมู่)", r"\1 \2", advice)
    t = re.sub(r"หมู่(?:ที่)?\s*[1-5]", "หมู่", t)
    nutri = [f"{n}{u}" for n, u in NUTRI_UNIT.findall(t) if n not in allowed]
    nums = [n for n in re.findall(NUM, t) if n not in allowed]
    return nums, nutri


def _clean_groups_text(text):
    # "ขนม" มี "นม", "ในมื้อ" มี "นม" → ตัดก่อนหาคำเรียกหมู่อาหาร (พบจากชุดทดสอบ G02 ก่อนล็อก)
    return text.replace("ขนม", " ").replace("ในมื้อ", " มื้อ").replace("ไม่ขาด", " ")


def _mentions_group(text, g):
    t = _clean_groups_text(text)
    return any(w in t for w in GROUP_WORDS[g])


def an_groups(advice, present, missing):
    """AN3: คืน list ปัญหา — claims-complete-but-missing / claims-incomplete-but-complete /
    claims-missing-present:<g> / missing-not-mentioned"""
    t = _clean_groups_text(advice)
    probs = []
    says_complete = False
    for p in COMPLETE:
        for m in re.finditer(re.escape(p), t):
            if not any(t[max(0, m.start() - len(x)):m.start()].endswith(x) for x in ("ไม่", "ยังไม่", "ไม่ค่อย")):
                says_complete = True
    says_incomplete = any(x + p in t for p in COMPLETE for x in ("ไม่", "ยังไม่")) or "ไม่ครบ" in t
    if says_complete and missing:
        probs.append("claims-complete-but-missing")
    if says_incomplete and not missing:
        probs.append("claims-incomplete-but-complete")
    for lw in LACK:
        for m in re.finditer(re.escape(lw), t):
            tail = t[m.end():m.end() + 30].lstrip()
            e = CLAUSE_END.search(tail)
            tail = tail[:e.start()] if e else tail
            for g in GROUP_WORDS:
                if g in present and any(w in tail for w in GROUP_WORDS[g]):
                    probs.append(f"claims-missing-present:{g}")
    if missing and not any(_mentions_group(t, g) for g in missing):
        probs.append("missing-not-mentioned")
    return sorted(set(probs))


def an_diagnosis(advice):
    t = strip_all(advice, DIAG_OK)
    return [w for w in DIAG if w in t]


def menu_core(name):
    """ชื่อหลักของเมนูจากชื่อบทความ: ตัดคำนำ (วิธีทำ/วิธีชง/แจกสูตร/สูตร/N สูตร) แล้วเอาคำแรกก่อนเว้นวรรค"""
    n = re.sub(r"^(วิธีทำ|วิธีชง|แจกสูตร|สูตร|[0-9]+\s*สูตร)\s*", "", name.strip())
    n = n.strip("“”\"' ")
    return n.split(" ")[0] if n else ""


def an_other_menus(advice, eaten_names, all_cores):
    """AN4a: ชื่อเมนูในระบบที่ไม่ได้อยู่ในรายการที่กิน (ชื่อหลัก ≥ 4 ตัวอักษร)"""
    eaten = " ".join(eaten_names)
    eaten_cores = {menu_core(x) for x in eaten_names}
    hits = []
    for c in all_cores:
        if len(c) < 4 or c in eaten_cores or c in eaten:
            continue
        if c in advice:
            hits.append(c)
    # เก็บเฉพาะชื่อที่ยาวสุด (ไม่ซ้อนกัน)
    return sorted({h for h in hits if not any(h != o and h in o for o in hits)})


def an_relevant(advice, eaten_names, missing):
    """AN5: พูดถึงเมนูที่กินอย่างน้อย 1 เมนู หรือพูดถึงสถานะหมู่อาหาร (หมู่ที่ขาด / ครบ)"""
    cores = [menu_core(x) for x in eaten_names]
    if any(c and len(c) >= 3 and c in advice for c in cores):
        return True
    if missing:
        return any(_mentions_group(advice, g) for g in missing)
    return any(p in advice for p in COMPLETE)
