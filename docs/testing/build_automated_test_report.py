"""สร้างสรุปเทสต์อัตโนมัติเป็น CSV (UTF-8 with BOM — เปิดใน Excel แล้วภาษาไทยไม่เพี้ยน) จากผลการรันจริงเท่านั้น

  automated-test-summary.csv  1 แถวต่อชุดเทสต์ (คลาส JUnit / ชุด e2e / ไฟล์ unittest ของ scraper)
  automated-test-cases.csv    1 แถวต่อเทสต์แต่ละข้อ

แหล่งผล:
  Backend  backend/target/surefire-reports/TEST-*.xml  (ผลของ ./mvnw test ครั้งล่าสุด; --run-backend = รันให้ก่อน)
  Scraper  รัน unittest ของ scraper/tests ในสคริปต์นี้เลย (ไม่แตะ DB / เน็ต, ~10 วินาที)
  E2E      tests/e2e/shots/suite_<ชุด>.log + suite_<ชุด>.meta.json ที่ run_suites.sh เขียน (ต้องรัน run_suites.sh เอง — ต้องเปิดระบบเทสต์)

คำอธิบายภาษาไทยของเทสต์ backend / scraper อยู่ใน test-descriptions.csv (key = Backend:<คลาส>.<เมธอด>, Scraper:<ไฟล์>.<เทสต์>);
เทสต์ที่ยังไม่มีคำอธิบายถูกแจ้งตอนจบ. e2e ใช้ข้อความของข้อตรวจใน log เป็นคำอธิบาย (เวลาต่อข้อของ e2e ไม่มี — มีแค่เวลาทั้งชุด)

  python docs/testing/build_automated_test_report.py                 # ใช้ venv ของ scraper, รันจาก root ของโปรเจกต์
  python docs/testing/build_automated_test_report.py --run-backend   # รัน ./mvnw -B -ntp test ก่อน (JDK 21, ~5 นาที)
"""
import argparse
import csv
import datetime as dt
import glob
import io
import json
import os
import re
import subprocess
import sys
import time
import unittest
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
SUREFIRE = os.path.join(ROOT, "backend", "target", "surefire-reports")
SHOTS = os.path.join(ROOT, "tests", "e2e", "shots")
RUN_SUITES = os.path.join(ROOT, "tests", "e2e", "run_suites.sh")
DESCRIPTIONS = os.path.join(HERE, "test-descriptions.csv")
OUT_SUMMARY = os.path.join(HERE, "automated-test-summary.csv")
OUT_CASES = os.path.join(HERE, "automated-test-cases.csv")
TZ = dt.timezone(dt.timedelta(hours=7))   # เวลาไทย

PASS, FAIL, SKIP = "ผ่าน", "ไม่ผ่าน", "ข้าม"
SEEN = set()   # key ของเทสต์ที่เจอจริง — ไว้แจ้งคำอธิบายที่ไม่มีเทสต์แล้ว

# ฟีเจอร์ของแต่ละชุด — ลำดับในไฟล์ CSV ตามลำดับนี้
BACKEND_FEATURES = {
    "สมัคร / login / ตรวจรูปแบบข้อมูล": ["CredentialRulesTest", "AuthRequestValidationTest", "IpRateLimiterTest"],
    "บัญชีของฉัน / ลืมรหัสผ่าน / เปลี่ยนอีเมล": ["AccountControllerTest", "EmailChangeControllerTest", "PasswordOtpControllerTest",
                                             "AccountUnitTest", "ProfileControllerTest"],
    "แชตแนะนำเมนู AI": ["AiAnswerWriterTest", "ConditionParserTest", "NonMealRequestTest", "AiRecommendControllerTest", "PoolBuilderTest",
                        "RotationPickerTest", "AiChatServiceMultiMealTest", "PreferenceNameMatchDataTest", "MealTagDataTest",
                        "AiRecommendPropertiesTest"],
    "วิเคราะห์พฤติกรรมการกิน / ตรวจสอบเมนู": ["AdviceServiceTest", "AdviceCheckerTest", "AnalysisControllerTest", "AnalysisRulesTest",
                                            "ReviewMealsControllerTest"],
    "ประวัติ / Dashboard / แนวโน้ม": ["HistoryControllerTest", "DashboardControllerTest", "TrendsControllerTest"],
    "สุ่มเมนู / ความชอบ / อาหารที่แพ้": ["RandomMenuPickerTest", "NonMealRecommendationTest", "PreferenceProfileServiceTest",
                                      "FoodPreferenceTest", "GuestAllergyControllerTest", "AllergenMatcherTest", "SpinQuotaServiceTest",
                                      "AnonymousIdServiceTest", "RandomSpinRollbackTest"],
    "รายละเอียดเมนู / รูปเมนู / ราคาสินค้า": ["RecipeCdnImageTest", "RecipePresentationTest", "ProductOffersTest", "RecipeImageTest",
                                           "RecipeDetailProductsTest", "RecommendableRecipesTest", "SuspectRecipesTest", "RecipeIdListTest",
                                           "LicenseUrlTest", "RecipeShortNameDataTest"],
    "ระบบแอดมิน": ["AdminMenuTest", "AdminPrivacyTest", "AdminOverviewTest", "AdminSettingsTest", "AdminUserTest", "AdminAccessTest",
                   "AdminBootstrapRunnerTest", "CloudinaryRecipeImageStorageTest", "AdminAnalysisTest", "AdminAuditTest",
                   "ImageDimensionsTest"],
    "เริ่มระบบ": ["BackendApplicationTests"],
}

# ลำดับเดียวกับ ALL ใน tests/e2e/run_suites.sh
E2E_FEATURES = {
    "api_test3": "API สมัคร / อีเมล / login / ลืมรหัสผ่าน (OTP ผ่าน Mailpit)",
    "api_random": "API ความชอบ / ถูกใจ / โควตาสุ่ม",
    "api_spin2": "API สุ่มจริง / ผลล่าสุด / ถูกใจ / รายละเอียดเมนู",
    "ui_test3": "หน้า Login / Register / ลืมรหัสผ่าน",
    "ui_close": "ปุ่มปิด (X) ของหน้า auth",
    "ui_navbar_mobile": "navbar ตามขนาดจอ / เมนู ☰ / หน้าไม่พบ",
    "ui_usermenu": "เมนูผู้ใช้ (dropdown, keyboard, a11y)",
    "ui_profile": "หน้าโปรไฟล์ / รูปโปรไฟล์ / อาหารที่แพ้",
    "ui_password_otp": "เปลี่ยนรหัสผ่านด้วย OTP",
    "ui_email_change": "เปลี่ยนอีเมลด้วย OTP",
    "ui_random": "pop-up ความชอบ / โหมดสุ่ม / โควตา",
    "ui_spin2": "สุ่มจริง / ผลล่าสุด / ถูกใจจากผลสุ่ม / หน้ารายละเอียดเมนู",
    "ui_guest429": "โควตาสุ่มของ guest หมด",
    "ui_pref_allergy": "อาหารที่แพ้ใน pop-up ความชอบ (guest / login)",
    "ui_allergy": "อาหารที่แพ้ในโปรไฟล์",
    "ui_menu_image": "ภาพสำรองเมื่อไม่โหลดรูปจาก aroifin.com",
    "ui_menu_cdn_image": "รูปเมนูจาก Cloudinary + เครดิต + ภาพสำรอง",
    "ui_menu_shop": "หน้ารายละเอียดเมนู + กล่องเปรียบเทียบสินค้า Big C / Lotus's",
    "ui_ai_chat": "แชตแนะนำเมนู AI",
    "ui_analysis": "วิเคราะห์พฤติกรรมการกิน (ตรวจสอบเมนู → ผล)",
    "ui_analysis_result": "หน้าผลวิเคราะห์",
    "ui_review_edit": "แก้รายการมื้อก่อนวิเคราะห์",
    "ui_history": "ประวัติผลวิเคราะห์ + เมนูที่ถูกใจ",
    "ui_dashboard": "หน้า Dashboard",
    "ui_dashboard_data": "ตัวเลขใน Dashboard ตรงกับข้อมูล",
    "ui_trends": "แนวโน้มของคุณ 7 / 30 วัน",
    "ui_bmi": "BMI ในโปรไฟล์และ Dashboard",
    "ui_non_meal": "ซ่อนเมนูที่ไม่ใช่มื้ออาหาร",
    "ui_admin": "ระบบแอดมิน (ทุกหน้า + สิทธิ์ API)",
    "ui_manual_fixes": "ทดสอบซ้ำข้อที่ไม่ผ่านใน manual test (OTP หมดอายุ, ปุ่มถูกใจ, ค้นหาเพิ่มมื้อ, แอดมิน)",
    "test_demo_script": "สคริปต์ข้อมูลสาธิต demo_analyses",
}

SCRAPER_FEATURES = {
    "test_recipe_images_picker": "เครื่องมือเลือกรูปเมนู (Unsplash / Pixabay)",
    "test_recipe_images_upload": "อัปโหลดรูปเมนูขึ้น Cloudinary (dry-run, manifest, เครดิต)",
    "test_recipe_images_check": "ตรวจไฟล์รูปเมนูใน incoming/",
    "test_aroifin_sections": "แยกวัตถุดิบ / วิธีทำจากหน้าเว็บสูตร",
    "test_food_groups": "จัดหมู่อาหารของวัตถุดิบ",
    "test_non_meal": "รายการเมนูที่ไม่ใช่มื้ออาหาร",
    "test_admin_overrides": "เครื่องมือรูปอ่านชั้นทับและค่าตั้งของแอดมิน",
    "test_aroifin_overrides": "แก้ค่าที่ต้นทางผิดด้วยไฟล์ overrides",
    "test_db": "ตัวเชื่อม DB ผ่าน docker exec psql",
    "test_demo_analyses": "ข้อมูลสาธิตผลวิเคราะห์",
}

SUMMARY_COLS = ["ชนิด", "ชุดเทสต์", "ฟีเจอร์ที่ทดสอบ", "จำนวนข้อ", "ผ่าน", "ไม่ผ่าน", "ข้าม", "วันที่รันล่าสุด"]
CASE_COLS = ["รหัส", "ชนิด", "ชุดเทสต์", "ชื่อเทสต์", "คำอธิบาย", "ฟีเจอร์", "ผล", "เวลาที่ใช้ (วินาที)", "วันที่รัน"]


def stamp(ts: float) -> str:
    return dt.datetime.fromtimestamp(ts, TZ).strftime("%Y-%m-%d %H:%M")


def load_descriptions() -> dict:
    with open(DESCRIPTIONS, encoding="utf-8-sig", newline="") as f:
        return {r["key"]: r["คำอธิบาย"] for r in csv.DictReader(f)}


# ---------- Backend (surefire) ----------

def backend(desc: dict, missing: list):
    feature_of = {c: f for f, cs in BACKEND_FEATURES.items() for c in cs}
    order = [c for cs in BACKEND_FEATURES.values() for c in cs]
    files = glob.glob(os.path.join(SUREFIRE, "TEST-*.xml"))
    if not files:
        sys.exit(f"ไม่พบรายงาน surefire ใน {SUREFIRE} — รัน ./mvnw -B -ntp test ก่อน หรือใส่ --run-backend")
    suites = {}
    for path in files:
        root = ET.parse(path).getroot()
        cls = root.get("name").rsplit(".", 1)[-1]
        when = stamp(os.path.getmtime(path))
        cases = []
        for tc in root.iter("testcase"):
            name = tc.get("name")
            method = re.sub(r"[(\[].*$", "", name)   # usernameInvalid(String)[3] → usernameInvalid
            index = re.search(r"\[(\d+)\]$", name)
            if tc.find("skipped") is not None:
                result = SKIP
            elif tc.find("failure") is not None or tc.find("error") is not None:
                result = FAIL
            else:
                result = PASS
            key = f"Backend:{cls}.{method}"
            SEEN.add(key)
            if key not in desc:
                missing.append(key)
            text = desc.get(key, "")
            if index:
                text += f" (ชุดข้อมูลที่ {index.group(1)})"
            cases.append({"ชื่อเทสต์": f"{method} [{index.group(1)}]" if index else method, "คำอธิบาย": text,
                          "ผล": result, "เวลา": f"{float(tc.get('time') or 0):.3f}", "วันที่รัน": when})
        if cls not in feature_of:
            print(f"! คลาส {cls} ยังไม่อยู่ใน BACKEND_FEATURES — ใส่ในกลุ่ม 'อื่น ๆ'")
        suites[cls] = (feature_of.get(cls, "อื่น ๆ"), when, cases)
    names = sorted(suites, key=lambda c: (order.index(c) if c in order else len(order), c))
    return [("Backend", c, *suites[c]) for c in names]


# ---------- Scraper (unittest ในสคริปต์นี้) ----------

class _Timed(unittest.TestResult):
    def __init__(self):
        super().__init__()
        self.rows = []
        self._t0 = {}

    def startTest(self, test):
        super().startTest(test)
        self._t0[test.id()] = time.perf_counter()

    def _add(self, test, result):
        took = time.perf_counter() - self._t0.get(test.id(), time.perf_counter())
        self.rows.append((test.id(), result, took))

    def addSuccess(self, test):
        super().addSuccess(test); self._add(test, PASS)

    def addFailure(self, test, err):
        super().addFailure(test, err); self._add(test, FAIL)

    def addError(self, test, err):
        super().addError(test, err)
        if test.id().startswith("unittest.loader"):   # import ล้ม = ทั้งไฟล์ไม่ผ่าน
            print(f"! scraper: โหลด {test.id()} ไม่ได้\n{self._exc_info_to_string(err, test)}")
        self._add(test, FAIL)

    def addSkip(self, test, reason):
        super().addSkip(test, reason); self._add(test, SKIP)

    def addExpectedFailure(self, test, err):
        super().addExpectedFailure(test, err); self._add(test, PASS)

    def addUnexpectedSuccess(self, test):
        super().addUnexpectedSuccess(test); self._add(test, FAIL)


def scraper(desc: dict, missing: list):
    if ROOT not in sys.path:
        sys.path.insert(0, ROOT)
    cwd = os.getcwd()
    os.chdir(ROOT)
    out, err = sys.stdout, sys.stderr
    try:
        suite = unittest.TestLoader().discover(os.path.join("scraper", "tests"), top_level_dir=ROOT)
        result = _Timed()
        sys.stdout = sys.stderr = io.StringIO()   # ข้อความที่เทสต์พิมพ์เอง
        suite.run(result)
    finally:
        sys.stdout, sys.stderr = out, err
        os.chdir(cwd)
    when = stamp(time.time())
    files = {}
    for tid, res, took in result.rows:
        parts = tid.split(".")
        file, method = (parts[-3], parts[-1]) if len(parts) >= 3 else (parts[0], parts[-1])
        key = f"Scraper:{file}.{method}"
        SEEN.add(key)
        if key not in desc:
            missing.append(key)
        files.setdefault(file, []).append({"ชื่อเทสต์": method, "คำอธิบาย": desc.get(key, ""), "ผล": res,
                                           "เวลา": f"{took:.3f}", "วันที่รัน": when})
    order = list(SCRAPER_FEATURES)
    names = sorted(files, key=lambda f: (order.index(f) if f in order else len(order), f))
    return [("Scraper", f, SCRAPER_FEATURES.get(f, "อื่น ๆ"), when, files[f]) for f in names]


# ---------- E2E (log ของ run_suites.sh) ----------

SUMMARY_LINE = re.compile(r"^(DONE\s+)?(\d+)/(\d+) passed")
CHECK_LINE = re.compile(r"^(PASS|FAIL|SKIP)\s{2,}(.*)$")


def e2e_suites() -> list:
    with open(RUN_SUITES, encoding="utf-8") as f:
        m = re.search(r'ALL="([^"]*)"', f.read())
    return m.group(1).split()


def e2e():
    rows = []
    for s in e2e_suites():
        log = os.path.join(SHOTS, f"suite_{s}.log")
        if not os.path.exists(log):
            print(f"! e2e: ยังไม่มีผลของ {s} (รัน bash tests/e2e/run_suites.sh {s})")
            continue
        meta_path = os.path.join(SHOTS, f"suite_{s}.meta.json")
        meta = json.load(open(meta_path, encoding="utf-8")) if os.path.exists(meta_path) else None
        when = stamp(meta["start"] if meta else os.path.getmtime(log))
        checks, expected = [], None
        with open(log, encoding="utf-8", errors="replace") as f:
            for line in f:
                line = line.rstrip("\n")
                sm = SUMMARY_LINE.match(line.strip())
                if sm:   # บางชุดพิมพ์ผลซ้ำหลังบรรทัดสรุป — นับเฉพาะก่อนบรรทัดสรุปแรก
                    expected = int(sm.group(3))
                    break
                cm = CHECK_LINE.match(line)
                if cm:
                    label = re.split(r"\s{2,}", cm.group(2).strip(), maxsplit=1)[0]
                    checks.append((cm.group(1), label))
        if expected is not None and expected != len(checks):
            print(f"! e2e {s}: บรรทัดสรุปบอก {expected} ข้อ แต่อ่านได้ {len(checks)} ข้อ")
        if meta and meta.get("exit") not in (0, None) and all(r == "PASS" for r, _ in checks):
            print(f"! e2e {s}: exit {meta['exit']} แต่ไม่มีข้อที่ล้ม — ดู {log}")
        res = {"PASS": PASS, "FAIL": FAIL, "SKIP": SKIP}
        cases = [{"ชื่อเทสต์": f"ข้อตรวจที่ {i}", "คำอธิบาย": label, "ผล": res[r], "เวลา": "", "วันที่รัน": when}
                 for i, (r, label) in enumerate(checks, 1)]
        rows.append(("E2E", s, E2E_FEATURES.get(s, ""), when, cases))
    return rows


def write_csv(path, cols, rows):
    with open(path, "w", encoding="utf-8-sig", newline="") as f:   # BOM → Excel อ่านเป็น UTF-8
        w = csv.writer(f)
        w.writerow(cols)
        w.writerows(rows)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--run-backend", action="store_true", help="รัน ./mvnw -B -ntp test ก่อนอ่านรายงาน surefire")
    args = ap.parse_args()

    if args.run_backend:
        mvnw = "mvnw.cmd" if os.name == "nt" else "./mvnw"
        print("รัน backend test ...")
        subprocess.run([mvnw, "-B", "-ntp", "test"], cwd=os.path.join(ROOT, "backend"), shell=os.name == "nt")
        # เทสต์ล้มก็ยังสร้างไฟล์ — ผลที่ล้มอยู่ในรายงาน surefire

    desc, missing = load_descriptions(), []
    groups = backend(desc, missing) + e2e() + scraper(desc, missing)

    summary, cases, seq = [], [], {"Backend": 0, "Scraper": 0}
    prefix = {"Backend": "BE", "Scraper": "SC"}
    for kind, suite, feature, when, items in groups:
        count = {r: sum(c["ผล"] == r for c in items) for r in (PASS, FAIL, SKIP)}
        summary.append([kind, suite, feature, len(items), count[PASS], count[FAIL], count[SKIP], when])
        for i, c in enumerate(items, 1):
            if kind == "E2E":
                code = f"E2E-{suite}-{i:03d}"
            else:
                seq[kind] += 1
                code = f"{prefix[kind]}-{seq[kind]:03d}"
            cases.append([code, kind, suite, c["ชื่อเทสต์"], c["คำอธิบาย"], feature, c["ผล"], c["เวลา"], c["วันที่รัน"]])

    write_csv(OUT_SUMMARY, SUMMARY_COLS, summary)
    write_csv(OUT_CASES, CASE_COLS, cases)

    for kind in ("Backend", "E2E", "Scraper"):
        rows = [r for r in summary if r[0] == kind]
        print(f"{kind:8} {len(rows):3} ชุด  {sum(r[3] for r in rows):5} ข้อ  ผ่าน {sum(r[4] for r in rows)}  "
              f"ไม่ผ่าน {sum(r[5] for r in rows)}  ข้าม {sum(r[6] for r in rows)}")
    for r in summary:
        if r[5]:
            print(f"  ไม่ผ่าน: {r[0]} {r[1]} ({r[5]} ข้อ)")
    unused = sorted(set(desc) - SEEN)
    if unused:
        print(f"! คำอธิบายใน test-descriptions.csv ที่ไม่มีเทสต์แล้ว {len(unused)} รายการ: {', '.join(unused)}")
    if missing:
        print(f"! ยังไม่มีคำอธิบายใน test-descriptions.csv {len(set(missing))} รายการ:")
        for k in sorted(set(missing)):
            print("   ", k)
    print(f"เขียน {os.path.relpath(OUT_SUMMARY, ROOT)} ({len(summary)} แถว), {os.path.relpath(OUT_CASES, ROOT)} ({len(cases)} แถว)")


if __name__ == "__main__":
    main()
