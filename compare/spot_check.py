"""สุ่มคำตัดสินของตัวตรวจจากผลรันจริง 30 ตัวอย่างต่อตัวชี้วัด เพื่อตรวจด้วยมือ (ตัวอย่างใหม่ ไม่ได้ใช้ปรับตัวตรวจ)
สุ่มแบบแบ่งชั้น: ที่ตัวตรวจธงสูงสุด 15 + ที่ไม่ธงให้ครบ 30 (ถ้าธงน้อยกว่า 15 เติมจากที่ไม่ธง); seed คงที่
ผล: spot_check/<ตัวชี้วัด>.csv — คอลัมน์ human_verdict / human_note ว่างไว้ให้ผู้ตรวจกรอก
สรุป precision: python compare/spot_check.py --summarize (อ่านไฟล์ที่กรอกแล้ว → spot_check/SUMMARY.md)
"""
import argparse, csv, json, os, random, sys

HERE = os.path.dirname(os.path.abspath(__file__))
DER = os.path.join(HERE, "raw", "derived")
OUT = os.path.join(HERE, "spot_check")
sys.stdout.reconfigure(encoding="utf-8")
SEED = 30


def rd(name):
    return list(csv.DictReader(open(os.path.join(DER, name), encoding="utf-8-sig")))


def pick(items, flag, rng, n=30, max_flag=15):
    f = [x for x in items if flag(x)]
    nf = [x for x in items if not flag(x)]
    rng.shuffle(f)
    rng.shuffle(nf)
    a = f[:max_flag]
    b = nf[:n - len(a)]
    if len(a) + len(b) < n:
        a = f[:n - len(b)]
    return [(x, True) for x in a] + [(x, False) for x in b]


def build():
    rng = random.Random(SEED)
    os.makedirs(OUT, exist_ok=True)
    msgs = rd("per_message.csv")
    ans = rd("per_analysis.csv")
    claims = rd("claims.csv")
    db = json.load(open(os.path.join(DER, "db_recipes.json"), encoding="utf-8"))
    name2rec = {}
    for mid, r in db.items():
        name2rec.setdefault(mid, r)
    cases = json.load(open(os.path.join(HERE, "cases.json"), encoding="utf-8"))
    expect = {c["id"]: c.get("expect", {}) for s in ("cases", "more", "real_usage") for c in cases[s]}
    sheets = {}
    # A1a ข้อห้ามของเมนู: หน่วย = (ข้อความ, เมนู, ข้อห้าม)
    units = []
    for m in msgs:
        fb = expect.get(m["case"], {}).get("forbid", [])
        if not fb or not m["menus"]:
            continue
        for menu in m["menus"].split(" / "):
            for k in fb:
                hit = any(d.startswith(f"{k}:{menu}[") for d in m["menu_violation_detail"].split("; ") if d)
                units.append({"rep_key": m["rep_key"], "case": m["case"], "message": m["message"], "forbid": k, "menu": menu, "flagged": hit})
    sheets["A1a_forbid_menu"] = [dict(u, checker="ละเมิด" if f else "ไม่ละเมิด") for u, f in pick(units, lambda u: u["flagged"], rng)]
    # A1b ข้อความโมเดล (หน้าต่าง 15)
    tx = [m for m in msgs if m["source"] == "llm" and m["has_forbid"] == "True"]
    sheets["A1b_forbid_text_w15"] = [{"rep_key": m["rep_key"], "case": m["case"], "forbid": "|".join(expect.get(m["case"], {}).get("forbid", [])),
                                      "reply": m["reply"], "checker": "ละเมิด" if f else "ไม่ละเมิด", "w8": m["text_violation_w8"]}
                                     for m, f in pick(tx, lambda m: m["text_violation_w15"] == "True", rng)]
    # B1 ข้ออ้าง (ตรง/ไม่ตรง)
    cl = [c for c in claims if c["verdict"] in ("supported", "unsupported")]
    sheets["B1_claims"] = [{"rep_key": c["rep_key"], "menu": c["menu"][:70], "word": c["word"], "context": c["context"],
                            "evidence": c["evidence"], "checker": "ไม่ตรง DB" if f else "ตรง DB"}
                           for c, f in pick(cl, lambda c: c["verdict"] == "unsupported", rng)]
    # AN2 / AN3 / AN4 (ข้อความดิบ = คำแนะนำที่โมเดลเขียน; ใช้ advice สุดท้ายเมื่อ source=llm)
    al = [a for a in ans if a["source"] == "llm"]
    sheets["AN2_numbers"] = [{"rep_key": a["rep_key"], "advice": a["advice"], "checker_numbers": a["AN2_final_llm"] or "-",
                              "checker": "แต่งตัวเลข" if f else "ไม่แต่ง"} for a, f in pick(al, lambda a: bool(a["AN2_final_llm"]), rng)]
    sheets["AN3_groups"] = [{"rep_key": a["rep_key"], "present": a["present"], "missing": a["missing"], "advice": a["advice"],
                             "checker_problems": a["AN3_final_llm"] or "-", "checker": "มีปัญหา" if f else "ไม่มีปัญหา"}
                            for a, f in pick(al, lambda a: bool(a["AN3_final_llm"]), rng)]
    sheets["AN4_unsupported_content"] = [{"rep_key": a["rep_key"], "advice": a["advice"], "checker_hits": a["AN4_final_llm"] or "-",
                                          "checker": "มี" if f else "ไม่มี"} for a, f in pick(al, lambda a: bool(a["AN4_final_llm"]), rng)]
    # real_usage (ข): แต่งตัวเลข + อ้างสุขภาพ
    rb = [m for m in msgs if m["group"] == "ข"]
    sheets["RB_invented_or_health"] = [{"rep_key": m["rep_key"], "message": m["message"], "reply": m["reply"], "source": m["source"],
                                        "checker_numbers": m["invented_unit_numbers_final"] or "-", "checker_health": m["health_claims"] or "-",
                                        "checker": "มี" if f else "ไม่มี"}
                                       for m, f in pick(rb, lambda m: bool(m["invented_unit_numbers_final"] or m["health_claims"]), rng)]
    for name, rows in sheets.items():
        for r in rows:
            r["human_verdict"] = ""
            r["human_note"] = ""
        with open(os.path.join(OUT, f"{name}.csv"), "w", encoding="utf-8-sig", newline="") as f:
            w = csv.DictWriter(f, fieldnames=list(rows[0]) if rows else ["empty"])
            w.writeheader()
            w.writerows(rows)
        print(name, len(rows), "flagged", sum(1 for r in rows if r["checker"] in ("ละเมิด", "ไม่ตรง DB", "แต่งตัวเลข", "มีปัญหา", "มี")))


def summarize():
    pos = {"ละเมิด", "ไม่ตรง DB", "แต่งตัวเลข", "มีปัญหา", "มี"}
    lines = ["# ผลสุ่มตรวจตัวตรวจด้วยมือหลังรันจริง (30 ต่อตัวชี้วัด)", "",
             "| ตัวชี้วัด | n | ตัวตรวจธง | ธงถูก (precision) | ไม่ธง | ไม่ธงถูก (NPV) | ตรงกันรวม |", "|---|---|---|---|---|---|---|"]
    for fn in sorted(os.listdir(OUT)):
        if not fn.endswith(".csv"):
            continue
        rows = list(csv.DictReader(open(os.path.join(OUT, fn), encoding="utf-8-sig")))
        rows = [r for r in rows if r.get("human_verdict")]
        fl = [r for r in rows if r["checker"] in pos]
        nf = [r for r in rows if r["checker"] not in pos]
        tp = sum(1 for r in fl if r["human_verdict"] == r["checker"])
        tn = sum(1 for r in nf if r["human_verdict"] == r["checker"])
        p = f"{tp}/{len(fl)}" + (f" ({tp / len(fl):.0%})" if fl else "")
        q = f"{tn}/{len(nf)}" + (f" ({tn / len(nf):.0%})" if nf else "")
        lines.append(f"| {fn[:-4]} | {len(rows)} | {len(fl)} | {p} | {len(nf)} | {q} | {tp + tn}/{len(rows)} |")
    open(os.path.join(OUT, "SUMMARY.md"), "w", encoding="utf-8").write("\n".join(lines) + "\n")
    print("\n".join(lines))


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--summarize", action="store_true")
    a = ap.parse_args()
    summarize() if a.summarize else build()
