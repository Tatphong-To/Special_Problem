"""ส่งออกผลวิเคราะห์ของ SonarQube Community Edition เป็น PDF ผ่าน Web API (คู่มือ SonarQube ข้อ 7).

    python docs/sonarqube/sonar_report.py --project special-problem --round 3 --label "..." --commit <sha>

- token อ่านจาก --token หรือ env SONAR_TOKEN (ไม่พิมพ์ลง log / ไม่เขียนลงไฟล์)
- --round: เก็บค่าตัวชี้วัดของรอบนี้ลง rounds.json (token แบบ Global Analysis อ่านประวัติจาก API ไม่ได้) แล้วทำตารางเทียบทุกรอบ
- accepted-issues.csv: เหตุผลที่ไม่แก้ issue แต่ละข้อ (แสดงในรายงานพร้อมสถานะปัจจุบันบน SonarQube)
- ต้องใช้ requests + reportlab (venv แยก — ไม่ติดตั้งลง venv ของ scraper) และฟอนต์ Tahoma ของ Windows
"""
from __future__ import annotations

import argparse
import csv
import json
import os
import sys
from datetime import datetime
from pathlib import Path
from xml.sax.saxutils import escape

import requests
from reportlab.lib import colors
from reportlab.lib.pagesizes import A4
from reportlab.lib.styles import ParagraphStyle
from reportlab.lib.units import mm
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.platypus import Paragraph, SimpleDocTemplate, Spacer, Table, TableStyle

HERE = Path(__file__).resolve().parent
FONT_DIR = Path(os.environ.get("WINDIR", r"C:\Windows")) / "Fonts"
pdfmetrics.registerFont(TTFont("Tahoma", str(FONT_DIR / "tahoma.ttf")))
pdfmetrics.registerFont(TTFont("Tahoma-Bold", str(FONT_DIR / "tahomabd.ttf")))

METRICS = [
    ("bugs", "Bugs (Reliability)"), ("vulnerabilities", "Vulnerabilities (Security)"),
    ("security_hotspots", "Security Hotspots"), ("code_smells", "Code Smells (Maintainability)"),
    ("coverage", "Coverage (%) — backend"), ("duplicated_lines_density", "Duplicated Lines (%)"),
    ("ncloc", "Lines of Code"), ("sqale_index", "Technical Debt"),
]
RATINGS = [("reliability_rating", "Reliability"), ("security_rating", "Security"),
           ("security_review_rating", "Security Review"), ("sqale_rating", "Maintainability")]
NEW_CODE = [("new_lines", "New lines"), ("new_coverage", "New code coverage (%)"), ("new_violations", "New issues")]
SEVERITIES = ["BLOCKER", "CRITICAL", "MAJOR", "MINOR", "INFO"]
TYPES = ["BUG", "VULNERABILITY", "CODE_SMELL"]
RATING_COLOR = {"A": "#00aa00", "B": "#b0d513", "C": "#eabe06", "D": "#ed7d20", "E": "#d4333f"}

# หัวข้อ "ขอบเขตการวัด coverage" — ตรงกับ sonar.coverage.exclusions ใน sonar-project.properties
COVERAGE_SCOPE = [
    ("backend (Java / Spring Boot)", "วัด", "JUnit 430 เทสต์ (unit + integration กับ PostgreSQL จริง) — JaCoCo ส่ง "
     "backend/target/site/jacoco/jacoco.xml ให้ SonarQube (./mvnw verify ใน CI มี JaCoCo gate ด้วย)"),
    ("frontend (Angular)", "ยกเว้น", "unit test ระดับ \"สร้างได้\" (ng test 11 เทสต์ใน 9 ไฟล์ spec + coverage threshold ของ Karma ใน CI — "
     "ไม่ได้ส่งให้ SonarQube); การทำงานจริงทดสอบด้วย e2e Playwright (tests/e2e/, 31 ชุดใน run_suites.sh รวม ui_admin, "
     "ui_manual_fixes) กับ backend เทสต์ 8082 + frontend 4300 / 4310 — coverage ของ e2e ส่งให้ SonarQube ไม่ได้"),
    ("scraper (Python)", "ยกเว้น", "สคริปต์ประมวลผลข้อมูล offline (scrape → clean → match → load) ทดสอบด้วย unittest แยก "
     "(scraper/tests/, 86 เทสต์) ไม่ได้เป็นส่วนของระบบที่ผู้ใช้เรียก"),
]

BODY = ParagraphStyle("body", fontName="Tahoma", fontSize=8.5, leading=11)
SMALL = ParagraphStyle("small", parent=BODY, fontSize=7.5, leading=9.5, textColor=colors.HexColor("#555555"))
H1 = ParagraphStyle("h1", fontName="Tahoma-Bold", fontSize=17, leading=22, textColor=colors.HexColor("#2e3192"))
H2 = ParagraphStyle("h2", fontName="Tahoma-Bold", fontSize=12, leading=16, spaceBefore=10, spaceAfter=4,
                    textColor=colors.HexColor("#2e3192"))


class Sonar:
    def __init__(self, host: str, token: str):
        self.host = host.rstrip("/")
        self.s = requests.Session()
        self.s.auth = (token, "")

    def get(self, path: str, **params) -> dict:
        r = self.s.get(f"{self.host}/{path}", params=params, timeout=60)
        if r.status_code == 401:
            sys.exit("HTTP 401 Unauthorized — ตรวจ token (คู่มือข้อ 8.2)")
        r.raise_for_status()
        return r.json()

    def issues(self, **params) -> list[dict]:
        out, page = [], 1
        while True:
            d = self.get("api/issues/search", ps=500, p=page, **params)
            out += d["issues"]
            if len(out) >= d["total"] or not d["issues"]:
                return out
            page += 1


def rating(v: str | None) -> str:
    return "-" if not v else "ABCDE"[max(0, min(4, int(float(v)) - 1))]


def debt(minutes: str | None) -> str:
    if not minutes:
        return "-"
    m = int(minutes)
    d, rest = divmod(m, 480)          # SonarQube: 1 วัน = 8 ชม.
    h, mi = divmod(rest, 60)
    return " ".join(p for p in (f"{d}d" if d else "", f"{h}h" if h else "", f"{mi}min" if mi or not m else "") if p)


def fmt(key: str, v) -> str:
    if v is None:
        return "-"
    if key.endswith("_rating"):
        return rating(v)
    if key == "sqale_index":
        return debt(v)
    return str(v)


def table(rows, widths, header_bg="#3a3a8c"):
    t = Table(rows, colWidths=widths, repeatRows=1)
    t.setStyle(TableStyle([
        ("FONT", (0, 0), (-1, -1), "Tahoma", 8.5), ("FONT", (0, 0), (-1, 0), "Tahoma-Bold", 8.5),
        ("BACKGROUND", (0, 0), (-1, 0), colors.HexColor(header_bg)), ("TEXTCOLOR", (0, 0), (-1, 0), colors.white),
        ("GRID", (0, 0), (-1, -1), 0.4, colors.HexColor("#999999")), ("VALIGN", (0, 0), (-1, -1), "TOP"),
        ("ROWBACKGROUNDS", (0, 1), (-1, -1), [colors.white, colors.HexColor("#f4f4fb")]),
    ]))
    return t


def p(text: str, style=BODY) -> Paragraph:
    return Paragraph(escape(str(text)), style)


def snapshot(api: Sonar, project: str, gate: dict, measures: dict, args) -> dict:
    total_open = api.get("api/issues/search", componentKeys=project, resolved="false", ps=1)["total"]
    fp = api.get("api/issues/search", componentKeys=project, resolutions="FALSE-POSITIVE", ps=1)["total"]
    return {"round": args.round, "label": args.label or f"รอบที่ {args.round}", "date": f"{datetime.now():%Y-%m-%d}",
            "commit": args.commit or "", "gate": gate["status"],
            "gate_note": ", ".join(f"{c['metricKey']} {c.get('actualValue')} ({c['status']})" for c in gate.get("conditions", []))
            or "ไม่มีเงื่อนไขให้วัด", "measures": measures, "open_issues": total_open, "false_positive": fp}


def build(api: Sonar, project: str, output: str, top: int, args) -> None:
    gate = api.get("api/qualitygates/project_status", projectKey=project)["projectStatus"]
    keys = [k for k, _ in METRICS] + [k for k, _ in RATINGS] + [k for k, _ in NEW_CODE] + ["ncloc_language_distribution"]
    comp = api.get("api/measures/component", component=project, metricKeys=",".join(keys))["component"]
    measures = {m["metric"]: m.get("value", (m.get("period") or {}).get("value")) for m in comp["measures"]}

    history: list[dict] = []
    hist_path = Path(args.history)
    if hist_path.exists():
        history = json.loads(hist_path.read_text(encoding="utf-8"))
    if args.round:
        history = [r for r in history if r["round"] != args.round]
        history.append(snapshot(api, project, gate, {k: v for k, v in measures.items() if k != "ncloc_language_distribution"}, args))
        history.sort(key=lambda r: r["round"])
        hist_path.write_text(json.dumps(history, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")

    facets = api.get("api/issues/search", componentKeys=project, ps=1, resolved="false", facets="severities,types")
    total = facets["total"]
    fc = {f["property"]: {v["val"]: v["count"] for v in f["values"]} for f in facets["facets"]}
    by_sev_type = {}
    for t in TYPES:
        d = api.get("api/issues/search", componentKeys=project, ps=1, resolved="false", types=t, facets="severities")
        by_sev_type[t] = {v["val"]: v["count"] for v in d["facets"][0]["values"]}

    accepted_rows: list[dict] = []
    accepted_path = Path(args.accepted)
    if accepted_path.exists():
        with accepted_path.open(encoding="utf-8-sig") as f:   # UTF-8 with BOM (เปิดใน Excel ได้) — ไม่มี BOM ก็อ่านได้
            accepted_rows = list(csv.DictReader(f))
    accepted_keys = {(r["rule"], r["file"], int(r["line"])) for r in accepted_rows}
    all_issues = api.issues(componentKeys=project, rules=",".join(sorted({r["rule"] for r in accepted_rows}))) if accepted_rows else []
    status_of: dict[tuple, list[str]] = {}
    for i in all_issues:
        k = (i["rule"], i["component"].split(":", 1)[1], i.get("line"))
        status_of.setdefault(k, []).append(i.get("issueStatus") or i.get("resolution") or i["status"])
    open_issues = [i for i in api.issues(componentKeys=project, resolved="false", s="SEVERITY", asc="false")
                   if (i["rule"], i["component"].split(":", 1)[1], i.get("line")) not in accepted_keys][:top]

    doc = SimpleDocTemplate(output, pagesize=A4, leftMargin=15 * mm, rightMargin=15 * mm, topMargin=15 * mm,
                            bottomMargin=15 * mm, title=f"SonarQube report — {comp['name']}")
    title = "SonarQube Analysis Report" + (f" — รอบที่ {args.round}" if args.round else "")
    el = [Paragraph(title, H1),
          Paragraph(f"<b>Project:</b> {escape(comp['name'])} ({escape(project)})", BODY),
          Paragraph(f"<b>Server:</b> {escape(api.host)} · <b>Commit:</b> {escape(args.commit or '-')} · "
                    f"<b>Generated:</b> {datetime.now():%Y-%m-%d %H:%M}", BODY),
          Spacer(1, 8)]

    ok = gate["status"] == "OK"
    band = Table([[f"Quality Gate: {'PASSED' if ok else 'FAILED'}"]], colWidths=[180 * mm], rowHeights=[11 * mm])
    band.setStyle(TableStyle([("BACKGROUND", (0, 0), (-1, -1), colors.HexColor("#2e8b3e" if ok else "#c62828")),
                              ("TEXTCOLOR", (0, 0), (-1, -1), colors.white), ("FONT", (0, 0), (-1, -1), "Tahoma-Bold", 14),
                              ("ALIGN", (0, 0), (-1, -1), "CENTER"), ("VALIGN", (0, 0), (-1, -1), "MIDDLE")]))
    el.append(band)
    if gate.get("conditions"):
        rows = [["Condition (New Code)", "Comparator", "Threshold", "Actual", "Status"]]
        rows += [[c["metricKey"], c.get("comparator", ""), c.get("errorThreshold", ""), c.get("actualValue", ""), c["status"]]
                 for c in gate["conditions"]]
        el += [Spacer(1, 4), table(rows, [60 * mm, 25 * mm, 30 * mm, 35 * mm, 30 * mm])]
    else:
        el.append(p("ไม่มีเงื่อนไขที่ประเมิน — Quality Gate \"Sonar way\" วัดเฉพาะ New Code", SMALL))

    if history:
        el.append(Paragraph("เทียบผลแต่ละรอบ", H2))
        head = ["Metric"] + [f"รอบ {r['round']}\n{r['date']}\n{r.get('commit', '')}" for r in history]
        rows = [head, ["Quality Gate"] + [("PASSED" if r["gate"] == "OK" else "FAILED") for r in history]]
        for k, label in METRICS + RATINGS + NEW_CODE:
            rows.append([label] + [fmt(k, r["measures"].get(k)) for r in history])
        rows.append(["Open issues"] + [str(r["open_issues"]) for r in history])
        rows.append(["Marked false positive"] + [str(r["false_positive"]) for r in history])
        w = (180 - 55) / len(history)
        el.append(table(rows, [55 * mm] + [w * mm] * len(history)))
        for r in history:
            el.append(p(f"รอบ {r['round']}: {r['label']} — Quality Gate: {r['gate_note']}", SMALL))

    el.append(Paragraph("ตัวชี้วัดหลัก (Overall Code)", H2))
    rows = [["Metric", "Value"]] + [[label, fmt(k, measures.get(k))] for k, label in METRICS]
    rows += [[f"{label} (New Code)", fmt(k, measures.get(k))] for k, label in NEW_CODE]
    el.append(table(rows, [90 * mm, 50 * mm]))
    rrows = [["Rating", "Grade"]] + [[label, rating(measures.get(k))] for k, label in RATINGS]
    rt = table(rrows, [90 * mm, 50 * mm])
    for i, (k, _) in enumerate(RATINGS, 1):
        g = rating(measures.get(k))
        if g in RATING_COLOR:
            rt.setStyle(TableStyle([("BACKGROUND", (1, i), (1, i), colors.HexColor(RATING_COLOR[g])),
                                    ("TEXTCOLOR", (1, i), (1, i), colors.white), ("FONT", (1, i), (1, i), "Tahoma-Bold", 9)]))
    el += [Spacer(1, 5), rt]
    if measures.get("ncloc_language_distribution"):
        langs = ", ".join(f"{x.split('=')[0]} {int(x.split('=')[1]):,}" for x in measures["ncloc_language_distribution"].split(";"))
        el.append(p(f"Lines of code ตามภาษา: {langs}", SMALL))

    el.append(Paragraph("ขอบเขตการวัด coverage", H2))
    el.append(p("Coverage ใน SonarQube วัดจากรายงานของเครื่องมือทดสอบที่ส่งเข้าไป — โปรเจกต์นี้ส่งเฉพาะ JaCoCo ของ backend "
                "ส่วนอื่นตั้ง sonar.coverage.exclusions=frontend/**,scraper/** (ยังวิเคราะห์ bug / vulnerability / code smell ตามปกติ "
                "แค่ไม่นับเข้าเปอร์เซ็นต์ coverage และเงื่อนไข coverage ของ Quality Gate)"))
    rows = [["ส่วนของระบบ", "Coverage", "วิธีทดสอบ"]] + [[p(a), p(b), p(c)] for a, b, c in COVERAGE_SCOPE]
    el += [Spacer(1, 4), table(rows, [42 * mm, 20 * mm, 118 * mm])]

    el.append(Paragraph(f"Issues ที่ยังเปิดอยู่ แยกตาม Severity (ทั้งหมด {total})", H2))
    rows = [["Severity", "Bug", "Vulnerability", "Code Smell", "Total"]]
    for sev in SEVERITIES:
        rows.append([sev] + [by_sev_type[t].get(sev, 0) for t in TYPES] + [fc.get("severities", {}).get(sev, 0)])
    rows.append(["Total"] + [fc.get("types", {}).get(t, 0) for t in TYPES] + [total])
    el.append(table(rows, [40 * mm, 30 * mm, 35 * mm, 35 * mm, 30 * mm]))

    if accepted_rows:
        el.append(Paragraph(f"Issues ที่ยอมรับ (Accept) โดยไม่แก้ — {len(accepted_rows)} ข้อ พร้อมเหตุผล", H2))
        rows = [["Rule / Status", "File:Line", "เหตุผลที่ไม่แก้"]]
        seen: dict[tuple, int] = {}
        for r in accepted_rows:
            k = (r["rule"], r["file"], int(r["line"]))
            n = seen.get(k, 0)
            seen[k] = n + 1
            sts = status_of.get(k, [])
            st = sts[n] if n < len(sts) else "ไม่พบ (แก้แล้ว?)"
            rows.append([p(f"{r['rule']}\n{st}", SMALL), p(f"{r['file']}:{r['line']}", SMALL), p(r["reason"])])
        el.append(table(rows, [32 * mm, 62 * mm, 86 * mm]))
        el.append(p("สถานะ OPEN = รอกด Accept บน SonarQube (ใส่เหตุผลในช่อง comment ตามตารางนี้); ACCEPTED = ยอมรับแล้ว", SMALL))

    if open_issues:
        el.append(Paragraph(f"Issues อื่นที่ยังเปิดอยู่ ({len(open_issues)} รายการแรก)", H2))
        rows = [["Severity / Type", "File:Line", "Message"]]
        for i in open_issues:
            path = i["component"].split(":", 1)[-1]
            rows.append([Paragraph(f"<b>{i['severity']}</b><br/>{i['type']}<br/><font size=6.5>{escape(i['rule'])}</font>", SMALL),
                         p(f"{path}:{i.get('line', '-')}", SMALL), p(i["message"])])
        el.append(table(rows, [30 * mm, 62 * mm, 88 * mm]))
    doc.build(el)


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--host", default="http://localhost:9000")
    ap.add_argument("--project", required=True)
    ap.add_argument("--token", default=os.environ.get("SONAR_TOKEN"))
    ap.add_argument("--output")
    ap.add_argument("--top", type=int, default=15)
    ap.add_argument("--round", type=int, help="เลขรอบ — เก็บค่าลง --history แล้วทำตารางเทียบ")
    ap.add_argument("--label", help="คำอธิบายรอบ")
    ap.add_argument("--commit", help="commit ที่สแกน")
    ap.add_argument("--history", default=str(HERE / "rounds.json"))
    ap.add_argument("--accepted", default=str(HERE / "accepted-issues.csv"))
    a = ap.parse_args()
    if not a.token:
        sys.exit("ต้องระบุ --token หรือ SONAR_TOKEN")
    out = a.output or f"{a.project}_report.pdf"
    build(Sonar(a.host, a.token), a.project, out, a.top, a)
    print(f"เขียน {out}")


if __name__ == "__main__":
    main()
