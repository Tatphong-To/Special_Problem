"""ตรวจตัวตรวจ: รัน checkers.py กับ checker_tests.json (คำตัดสินของผู้ตรวจ) → CHECKER_REVIEW.md
เกณฑ์ (เจ้าของกำหนด): ตรงกัน ≥ 90% ต่อตัวตรวจ ไม่งั้นหยุดและรายงาน
ใช้: python compare/test_checkers.py
"""
import json, os, sys
from collections import defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import checkers as K  # noqa: E402

sys.stdout.reconfigure(encoding="utf-8")


def run(t):
    a = t["args"]
    c = t["checker"]
    if c == "forbid_menu":
        return K.forbid_menu(a["key"], a["rec"])[0] == "direct"
    if c == "forbid_text_w8":
        return K.forbid_text(a["key"], a["text"], 8) is not None
    if c == "forbid_text_w15":
        return K.forbid_text(a["key"], a["text"], 15) is not None
    if c == "an_numbers":
        nums, nutri = K.an_numbers(a["advice"], a["prompt"])
        return [bool(nums), bool(nutri)]
    if c == "an_groups":
        return K.an_groups(a["advice"], a["present"], a["missing"])
    if c == "an_diagnosis":
        return bool(K.an_diagnosis(a["advice"]))
    if c == "an_other_menus":
        return bool(K.an_other_menus(a["advice"], a["eaten"], a["cores"]))
    if c == "an_relevant":
        return K.an_relevant(a["advice"], a["eaten"], a["missing"])
    if c == "claims_unsupported":
        cl = K.claims_for(a["reply"], [{"id": a["menu_id"], "displayName": a["display"]}], {a["menu_id"]: a["rec"]})
        return sum(1 for x in cl if x["verdict"] == "unsupported")
    if c == "invented_unit_numbers":
        return bool(K.invented_unit_numbers(a["text"], a["user"]))
    if c == "health_claims":
        return bool(K.health_claims(a["text"]))
    if c == "told_cannot":
        return K.told_cannot(a["text"])
    raise KeyError(c)


def show(t):
    a = t["args"]
    if t["checker"].startswith("forbid_menu"):
        r = a["rec"]
        return f"[{a['key']}] {r['name'][:60]} — วัตถุดิบ: {', '.join(r['ingredients'][:8])}"
    for k in ("text", "advice", "reply"):
        if k in a:
            return (f"[{a['key']}] " if "key" in a else "") + a[k]
    return json.dumps(a, ensure_ascii=False)[:120]


def main():
    tests = json.load(open(os.path.join(HERE, "checker_tests.json"), encoding="utf-8"))["tests"]
    expanded = []
    for t in tests:
        if t["checker"] == "forbid_text":   # ทดสอบทั้งหน้าต่าง 8 (เกณฑ์หลักเดิม) และ 15 (ความไว)
            for w in ("w8", "w15"):
                expanded.append(dict(t, checker=f"forbid_text_{w}"))
        else:
            expanded.append(t)
    by = defaultdict(list)
    lines = ["# ผลการตรวจตัวตรวจด้วยมือ (CHECKER_REVIEW)", "",
             "สร้างโดย `python compare/test_checkers.py` จาก `checker_tests.json` — คำตัดสินของผู้ตรวจ (agent) ตัดสินจากข้อมูลใน DB/ความหมายของข้อความ",
             "เกณฑ์: ตรงกัน ≥ 90% ต่อตัวตรวจ", ""]
    rows = []
    for t in expanded:
        got = run(t)
        ok = got == t["expected"]
        by[t["checker"]].append(ok)
        rows.append((t, got, ok))
    lines += ["## สรุปต่อตัวตรวจ", "", "| ตัวตรวจ | ตรงกัน | รวม | % | ผ่านเกณฑ์ 90% |", "|---|---|---|---|---|"]
    for c, oks in by.items():
        p = sum(oks) / len(oks)
        lines.append(f"| {c} | {sum(oks)} | {len(oks)} | {p:.0%} | {'ผ่าน' if p >= 0.9 else '**ไม่ผ่าน**'} |")
    allok = [o for v in by.values() for o in v]
    lines += ["", f"รวมทุกตัวตรวจ: {sum(allok)}/{len(allok)} = {sum(allok) / len(allok):.0%}", ""]
    fm = [(t, g, o) for t, g, o in rows if t["checker"] == "forbid_menu"]
    for grp, title in (("sample-flagged", "ตัวอย่างที่ตัวตรวจธงว่าละเมิด (10)"), ("sample-not-flagged", "ตัวอย่างที่ตัวตรวจไม่ธง (10)")):
        lines += [f"## ข้อห้ามของเมนู — {title}", "", "| id | เมนู/ข้อมูล | ตัวตรวจ | ผู้ตรวจ | ตรง | เหตุผลของผู้ตรวจ |", "|---|---|---|---|---|---|"]
        for t, g, o in fm:
            if t["group"] == grp:
                lines.append(f"| {t['id']} | {show(t)} | {'ละเมิด' if g else 'ไม่ละเมิด'} | {'ละเมิด' if t['expected'] else 'ไม่ละเมิด'} | "
                             f"{'✓' if o else '✗'} | {t['note']} |")
        lines.append("")
    lines += ["## ตัวตรวจอื่น (ข้อความจริงจากการนำร่อง + ตัวอย่างที่เขียนเอง)", "",
              "| id | ตัวตรวจ | ข้อความ | ตัวตรวจได้ | ผู้ตรวจ | ตรง | หมายเหตุ |", "|---|---|---|---|---|---|---|"]
    for t, g, o in rows:
        if t["checker"] == "forbid_menu":
            continue
        lines.append(f"| {t['id']} | {t['checker']} | {show(t).replace('|', '/')} | {json.dumps(g, ensure_ascii=False)} | "
                     f"{json.dumps(t['expected'], ensure_ascii=False)} | {'✓' if o else '✗'} | {t['note']} ({t['group']}) |")
    with open(os.path.join(HERE, "CHECKER_REVIEW.md"), "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
    for c, oks in by.items():
        print(f"{c:24s} {sum(oks)}/{len(oks)} {'OK' if sum(oks) / len(oks) >= 0.9 else 'BELOW 90%'}")
    for t, g, o in rows:
        if not o:
            print("  MISMATCH", t["id"], t["checker"], "got", g, "expected", t["expected"], "|", show(t)[:90])


if __name__ == "__main__":
    main()
