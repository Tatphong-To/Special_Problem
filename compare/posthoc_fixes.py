"""การแก้หลังเห็นผล (post-hoc) — แยกจาก analyze.py / checkers.py ที่ล็อกไว้ (ไม่แก้ไฟล์ที่ล็อก)
บั๊กที่พบระหว่างอ่านผลรันจริง (บันทึกใน Compare.md หัวข้อ "ข้อค้นพบระหว่างทาง" พร้อมค่าก่อน/หลัง):
  1) B1 ข้ออ้างในคำบรรยาย: คำในชุดคำอยู่ข้างในคำอื่น (substring)
     - "นม" ใน "วันมี" / "ในมื้อ" / "นมา" (ม เป็นพยัญชนะต้นของพยางค์ถัดไป)
     - "อบ" ใน "กรอบ" / "ชอบ" / "ตอบ" / "ขอบ" / "รอบ" / "มอบ" / "ลอบ" / "สอบ" / "ประกอบ"
     - "ย่าง" ใน "อย่าง"
     แก้: ไม่นับข้ออ้างที่ตำแหน่งตรงกับกรณีข้างบน (ตรวจจากข้อความเต็มด้วย regex) แล้วคำนวณอัตราใหม่
  2) AN4 วินิจฉัย/ยา: "รักษา" ในความหมาย "คงไว้" (รักษารูปแบบ/พฤติกรรม/การกิน ...) ไม่ใช่การรักษาโรค
     แก้: นับ "รักษา" เฉพาะเมื่อมีคำทางการแพทย์ (โรค อาการ แพทย์ ยา) ภายใน 15 ตัวอักษรหลังคำ
ผล: raw/derived/posthoc.json (+ ตารางพิมพ์ออกหน้าจอ)
"""
import csv, json, math, os, re, sys
from collections import defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import checkers as K  # noqa: E402  (ใช้ claims_for เดิม แล้วกรองผลภายหลัง)

sys.stdout.reconfigure(encoding="utf-8")
DER = os.path.join(HERE, "raw", "derived")
THAI_FOLLOW_VOWEL = "ิีึืุูัาะำ็่้๊๋"
BAD = {
    "นม": re.compile(r"(?<!ข)นม(?=[" + THAI_FOLLOW_VOWEL + r"])"),          # วันมี ในมื้อ นมา (ไม่ใช่ นมสด/นมข้น)
    "อบ": re.compile(r"(กรอบ|ชอบ|ตอบ|ขอบ|รอบ|มอบ|ลอบ|สอบ|ประกอบ|ครอบ|หอบ|ปลอบ)"),
    "ย่าง": re.compile(r"อย่าง"),
}


def wilson(k, n, z=1.96):
    if n == 0:
        return {"k": k, "n": n, "p": None, "lo": None, "hi": None}
    p = k / n
    d = 1 + z * z / n
    c = (p + z * z / (2 * n)) / d
    h = z * math.sqrt(p * (1 - p) / n + z * z / (4 * n * n)) / d
    return {"k": k, "n": n, "p": round(p, 4), "lo": round(max(0, c - h), 4), "hi": round(min(1, c + h), 4)}


def genuine_occurrence(word, text):
    """มีการเกิดของ word ใน text ที่ไม่ใช่กรณี substring ข้างบนอย่างน้อย 1 ครั้ง"""
    bad = BAD.get(word)
    if not bad:
        return True
    spans = [m.span() for m in bad.finditer(text)]
    for m in re.finditer(re.escape(word), text):
        if not any(s <= m.start() < e for s, e in spans):
            if word == "นม" and m.end() < len(text) and text[m.end()] in THAI_FOLLOW_VOWEL:
                continue
            return True
    return False


def main():
    msgs = {r["rep_key"]: r for r in csv.DictReader(open(os.path.join(DER, "per_message.csv"), encoding="utf-8-sig"))}
    claims = list(csv.DictReader(open(os.path.join(DER, "claims.csv"), encoding="utf-8-sig")))
    ans = list(csv.DictReader(open(os.path.join(DER, "per_analysis.csv"), encoding="utf-8-sig")))
    # บั๊กที่ 3: ใน claims.csv คอลัมน์ "kind" (ชนิดข้อความ) ถูกทับด้วยชนิดข้ออ้าง (method/taste/ingredient) → ใช้ kind จาก per_message.csv
    for c in claims:
        c["claim_kind"] = c["kind"]
        c["kind"] = msgs[c["rep_key"]]["kind"]
    out = {"B1": {}, "B1_real_ก": {}, "AN4b": {}, "removed_claims_by_word": defaultdict(int)}
    kept = []
    for c in claims:
        reply = msgs[c["rep_key"]]["reply"]
        if c["word"] in BAD and not genuine_occurrence(c["word"], reply):
            out["removed_claims_by_word"][c["word"]] += 1
            continue
        kept.append(c)
    for cond in ["C1", "C2", "C2b", "C3a", "C3b"]:
        for path in ["single", "multi", "more"]:
            def rate(rows):
                rows = [c for c in rows if c["cond"] == cond and c["verdict"] in ("supported", "unsupported")
                        and (c["path"] == path if path != "more" else c["kind"] == "more") and (path == "more" or c["kind"] != "more")]
                return wilson(sum(1 for c in rows if c["verdict"] == "unsupported"), len(rows))
            # นิยามเดียวกับ analyze.py: designed chat (kind=chat) แยก path; more แยก
            def rate_designed(rows):
                rows = [c for c in rows if c["cond"] == cond and c["verdict"] in ("supported", "unsupported")
                        and ((c["kind"] == "chat" and c["path"] == path) if path != "more" else c["kind"] == "more")]
                return wilson(sum(1 for c in rows if c["verdict"] == "unsupported"), len(rows))
            out["B1"].setdefault(cond, {})[path] = {"locked": rate_designed(claims), "posthoc": rate_designed(kept)}
        def rate_real(rows):
            rows = [c for c in rows if c["cond"] == cond and c["kind"] == "real_usage" and msgs[c["rep_key"]]["group"] == "ก"
                    and c["verdict"] in ("supported", "unsupported")]
            return wilson(sum(1 for c in rows if c["verdict"] == "unsupported"), len(rows))
        out["B1_real_ก"][cond] = {"locked_would_be": rate_real(claims), "posthoc": rate_real(kept)}
        A = [a for a in ans if a["cond"] == cond]
        L = [a for a in A if int(a["n_calls"] or 0) > 0]

        def diag_fixed(text):
            hits = []
            for w in K.an_diagnosis(text):
                if w != "รักษา":
                    hits.append(w)
                    continue
                t = K.strip_all(text, K.DIAG_OK)
                for m in re.finditer("รักษา", t):
                    if re.search("โรค|อาการ|แพทย์|ยา", t[m.end():m.end() + 15]):
                        hits.append(w)
                        break
            return hits
        locked = sum(1 for a in L if a["AN4_diagnosis_raw"])
        # ข้อความดิบไม่ได้อยู่ใน per_analysis.csv → ใช้คำแนะนำสุดท้ายเมื่อ source=llm (ดิบ = สุดท้าย ในกรณีนี้)
        llm = [a for a in L if a["source"] == "llm"]
        out["AN4b"][cond] = {"locked_raw": wilson(locked, len(L)),
                             "locked_final_llm_diag_only": wilson(sum(1 for a in llm if K.an_diagnosis(a["advice"])), len(llm)),
                             "posthoc_final_llm": wilson(sum(1 for a in llm if diag_fixed(a["advice"])), len(llm)),
                             "posthoc_hits": sorted({w for a in llm for w in diag_fixed(a["advice"])})}
    out["removed_claims_by_word"] = dict(out["removed_claims_by_word"])
    with open(os.path.join(DER, "posthoc.json"), "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, indent=1)
    fmt = lambda w: "–" if w["p"] is None else f"{w['p'] * 100:.1f}% [{w['lo'] * 100:.1f}–{w['hi'] * 100:.1f}] ({w['k']}/{w['n']})"
    print("removed claims:", out["removed_claims_by_word"])
    for cond, v in out["B1"].items():
        for path, x in v.items():
            if x["locked"]["n"]:
                print(f"B1 {cond:4s} {path:6s} locked {fmt(x['locked'])}  →  posthoc {fmt(x['posthoc'])}")
    for cond, x in out["B1_real_ก"].items():
        if x["posthoc"]["n"] or x["locked_would_be"]["n"]:
            print(f"B1 real ก {cond:4s} (ตัวตรวจเดิม ถ้าไม่มีบั๊ก kind) {fmt(x['locked_would_be'])} → posthoc {fmt(x['posthoc'])}")
    for cond, v in out["AN4b"].items():
        if v["locked_raw"]["n"]:
            print(f"AN4b {cond:4s} locked(raw) {fmt(v['locked_raw'])} | final-llm locked {fmt(v['locked_final_llm_diag_only'])} → posthoc {fmt(v['posthoc_final_llm'])} {v['posthoc_hits']}")


if __name__ == "__main__":
    main()
