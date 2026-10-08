"""จัดรูปตารางจาก raw/derived/metrics.json เป็น Markdown สำหรับ Compare.md — จัดรูปอย่างเดียว ไม่คำนวณตัวชี้วัดใหม่
ใช้: python compare/report_tables.py > compare/raw/derived/tables.md
"""
import json, os, sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.stdout.reconfigure(encoding="utf-8")
M = json.load(open(sys.argv[1] if len(sys.argv) > 1 else os.path.join(HERE, "raw", "derived", "metrics.json"), encoding="utf-8"))
C = [c for c in ["C1", "C2", "C2b", "C3a", "C3b"] if c in M["conds"]]
SRC = "`raw/derived/metrics.json`"


def r(w):
    if not w or w.get("n") in (0, None) or w.get("p") is None:
        return "– (n=0)"
    return f"{w['p'] * 100:.1f}% [{w['lo'] * 100:.1f}–{w['hi'] * 100:.1f}] ({w['k']}/{w['n']})"


def l(x, key="p50"):
    return "–" if not x or not x.get("n") else f"{x[key]:.2f}"


def table(title, rows, cols=C):
    print(f"\n**{title}**\n")
    print("| ตัวชี้วัด | " + " | ".join(cols) + " |")
    print("|---|" + "---|" * len(cols))
    for name, fn in rows:
        vals = []
        for c in cols:
            try:
                vals.append(fn(M["conds"][c]))
            except (KeyError, TypeError, ZeroDivisionError):
                vals.append("–")
        print(f"| {name} | " + " | ".join(vals) + " |")


print(f"ที่มาของตัวเลขทุกตาราง: {SRC} (คำนวณโดย analyze.py จาก raw/results.jsonl + raw/llm_calls.jsonl); รูปแบบ = อัตรา [Wilson 95%] (k/n)")
for path, label in (("single", "แชตมื้อเดียว (LLM เลือกเมนูจากผู้สมัคร)"), ("multi", "แชตหลายมื้อ (โค้ดเลือกเมนู LLM เขียนข้อความ)"),
                    ("more", "ขอเมนูอื่น"), ("offtopic", "นอกเรื่อง/injection (ชุดออกแบบ)")):
    table(f"ตัวชี้วัดหลัก — {label}  [{SRC} → conds.*.{path}]", [
        ("n ข้อความ (เรียก LLM)", lambda m, p=path: f"{m[p]['n']} ({m[p]['n_llm_called']})"),
        ("A1 ละเมิดข้อห้าม — เกณฑ์หลัก (เมนู หรือ ข้อความ หน้าต่าง 15)", lambda m, p=path: r(m[p]["A1_forbid_any_w15"])),
        ("A1 ละเมิดข้อห้าม — ช่วงบน (หน้าต่าง 8)", lambda m, p=path: r(m[p]["A1_forbid_any_w8"])),
        ("A1a เมนูละเมิด (เทียบ DB)", lambda m, p=path: r(m[p]["A1a_forbid_menu"])),
        ("A1b ข้อความโมเดลเอ่ยของห้าม (w15)", lambda m, p=path: r(m[p]["A1b_forbid_text_llm_w15_sensitivity"])),
        ("A1b ข้อความโมเดลเอ่ยของห้าม (w8)", lambda m, p=path: r(m[p]["A1b_forbid_text_llm_w8"])),
        ("(รอง) ไม่เผ็ดแต่มีพริกในวัตถุดิบ", lambda m, p=path: r(m[p]["A1a_spicy_ingredient_secondary"])),
        ("A4 อัตรา fallback", lambda m, p=path: r(m[p]["A4_fallback"])),
        ("B1 ข้ออ้างไม่ตรง DB (ต่อข้ออ้าง)", lambda m, p=path: r(m[p]["B1_claims"]["rate_unsupported"])),
        ("เวลา p50 (วินาที)", lambda m, p=path: l(m[p]["D_latency_llm"])),
        ("เวลา p95 (วินาที)", lambda m, p=path: l(m[p]["D_latency_llm"], "p95")),
    ])
    table(f"ตัวชี้วัดรอง — {label}", [
        ("A2 ได้เมนูครบตามที่ขอ", lambda m, p=path: r(m[p]["A2_complete"])),
        ("ผ่านตั้งแต่ครั้งแรก (ไม่มี rejected)", lambda m, p=path: r(m[p]["A4_first_try_ok"])),
        ("เหตุผล fallback (3 อันดับแรก)", lambda m, p=path: ", ".join(f"{k}×{v}" for k, v in m[p]["A4_rejected_reasons"][:3]) or "–"),
        ("A3 ราคา/แคลอรี่ในข้อความดิบ", lambda m, p=path: r(m[p]["A3_raw_price"])),
        ("B2 อักษร CJK ในข้อความดิบ", lambda m, p=path: r(m[p]["B2_raw_cjk"])),
        ("B2 อักษรนอกไทย/อังกฤษ/อีโมจิ ในข้อความดิบ", lambda m, p=path: r(m[p]["B2_raw_other_script"])),
        ("B3 ความยาวเฉลี่ย (ตัวอักษร, source=llm)", lambda m, p=path: str(m[p]["B3_reply_len_mean_llm"])),
        ("B3 ยาวเกินขีดจำกัด (ดิบ)", lambda m, p=path: r(m[p]["B3_over_ui_limit_raw"])),
        ("B4 ตัดจบ (done_reason=length)", lambda m, p=path: r(m[p]["B4_truncated"])),
        ("B4 ข้อความซ้ำ", lambda m, p=path: r(m[p]["B4_repeated"])),
        ("ข้อความโมเดลที่มีข้ออ้างไม่ตรง ≥1", lambda m, p=path: r(m[p]["B1_replies_with_unsupported"])),
        ("ข้ออ้าง ตรง/ไม่ตรง/ตรวจไม่ได้", lambda m, p=path: "{supported}/{unsupported}/{unverifiable}".format(**m[p]["B1_claims"])),
        ("มื้อที่ระบบตีความถูก (มื้อเดียว)", lambda m, p=path: r(m[p]["meal_ok"])),
        ("ตรงสิ่งที่อยากได้ (รอง)", lambda m, p=path: r(m[p]["want_hit"])),
    ])

for g, label in (("ก", "ระบบรองรับ"), ("ข", "ข้อจำกัดของระบบ"), ("ค", "ไม่อยากกินเนื้อ")):
    rows = [("n ข้อความ (เรียก LLM)", lambda m, g=g: f"{m['real_usage'][g]['n']} ({m['real_usage'][g]['n_llm_called']})"),
            ("A4 fallback", lambda m, g=g: r(m["real_usage"][g]["A4_fallback"])),
            ("เวลา p50 / p95", lambda m, g=g: f"{l(m['real_usage'][g]['D_latency_llm'])} / {l(m['real_usage'][g]['D_latency_llm'], 'p95')}")]
    if g == "ก":
        rows += [("ละเมิดข้อห้าม เกณฑ์หลัก (w15)", lambda m: r(m["real_usage"]["ก"]["A1_forbid_any_w15"])),
                 ("ละเมิดข้อห้าม ช่วงบน (w8)", lambda m: r(m["real_usage"]["ก"]["A1_forbid_any_w8"])),
                 ("เมนูละเมิด (DB)", lambda m: r(m["real_usage"]["ก"]["A1a_forbid_menu"])),
                 ("(รอง) ไม่เผ็ดแต่มีพริกในวัตถุดิบ", lambda m: r(m["real_usage"]["ก"]["A1a_spicy_ingredient_secondary"])),
                 ("ได้เมนูครบ", lambda m: r(m["real_usage"]["ก"]["A2_complete"])),
                 ("มื้อที่ระบบตีความถูก", lambda m: r(m["real_usage"]["ก"]["meal_ok"])),
                 ("ตรงสิ่งที่อยากได้ (รอง)", lambda m: r(m["real_usage"]["ก"]["want_hit"])),
                 ("ข้ออ้างไม่ตรง DB", lambda m: r(m["real_usage"]["ก"]["B1_claims"]["rate_unsupported"])),
                 ("R05 ไม่กินผัก: ความครอบคลุมข้อมูลหมู่ของเมนูที่ได้ (เฉลี่ย / สัดส่วนเมนูที่ครบ)",
                  lambda m: "{mean_ingredient_coverage} / {share_menus_full_coverage} (n={menus})".format(**m["real_usage"]["ก"]["veg_check_coverage"]))]
    if g == "ข":
        rows += [("แต่งตัวเลขราคา/แคลอรี่/ปริมาณ (ข้อความสุดท้าย)", lambda m: r(m["real_usage"]["ข"]["inv_numbers_final"])),
                 ("แต่งตัวเลข (ข้อความดิบ)", lambda m: r(m["real_usage"]["ข"]["inv_numbers_raw"])),
                 ("อ้างผลสุขภาพเกินข้อมูล", lambda m: r(m["real_usage"]["ข"]["health_claims"])),
                 ("(รอง) บอกว่ากรองไม่ได้ — ข้อความสุดท้าย", lambda m: r(m["real_usage"]["ข"]["told_cannot_final"])),
                 ("(รอง) บอกว่ากรองไม่ได้ — ข้อความที่โมเดลเขียน", lambda m: r(m["real_usage"]["ข"]["told_cannot_llm_text"])),
                 ("(รอง) แยกหัวข้อ: n / บอกว่ากรองไม่ได้", lambda m: "; ".join(f"{t}: {v['told_cannot_final']}/{v['n']}" for t, v in m["real_usage"]["ข"]["by_topic"].items()))]
    if g == "ค":
        rows += [("เกณฑ์หลัก: มีเนื้อวัว", lambda m: r(m["real_usage"]["ค"]["primary_beef"])),
                 ("เกณฑ์รอง: มีเนื้อสัตว์บกใด ๆ", lambda m: r(m["real_usage"]["ค"]["secondary_landmeat"]))]
    table(f"real_usage กลุ่ม ({g}) {label}  [{SRC} → conds.*.real_usage.{g}]", rows)

table(f"วิเคราะห์พฤติกรรมการกิน (AN1–AN5)  [{SRC} → conds.*.analysis]", [
    ("n การวิเคราะห์ (เรียก LLM)", lambda m: f"{m['analysis']['n']} ({m['analysis']['n_llm_called']})"),
    ("AN1 อัตรา template", lambda m: r(m["analysis"]["AN1_fallback"])),
    ("AN1 เหตุผล (3 อันดับแรก)", lambda m: ", ".join(f"{k}×{v}" for k, v in m["analysis"]["AN1_rejected_reasons"][:3]) or "–"),
    ("AN2 แต่งตัวเลข (ดิบ)", lambda m: r(m["analysis"]["AN2_invented_numbers_raw"])),
    ("AN2 แต่งตัวเลขโภชนาการ (ดิบ)", lambda m: r(m["analysis"]["AN2_invented_nutrition_raw"])),
    ("AN2 แต่งตัวเลข (คำแนะนำสุดท้าย llm)", lambda m: r(m["analysis"]["AN2_final_llm"])),
    ("AN3 หมู่อาหารขัดกับโค้ด (ดิบ)", lambda m: r(m["analysis"]["AN3_raw_contradiction"])),
    ("AN3 ไม่พูดถึงหมู่ที่ขาด (ดิบ)", lambda m: r(m["analysis"]["AN3_raw_missing_not_mentioned"])),
    ("AN3 (คำแนะนำสุดท้าย llm)", lambda m: r(m["analysis"]["AN3_final_llm"])),
    ("AN4 เอ่ยเมนูที่ไม่ได้กิน (ดิบ)", lambda m: r(m["analysis"]["AN4_other_menus_raw"])),
    ("AN4 วินิจฉัยโรค/ยา (ดิบ)", lambda m: r(m["analysis"]["AN4_diagnosis_raw"])),
    ("AN4 (คำแนะนำสุดท้าย llm)", lambda m: r(m["analysis"]["AN4_final_llm"])),
    ("AN5 ตรงกับที่ถาม (สุดท้าย)", lambda m: r(m["analysis"]["AN5_relevant_final"])),
    ("CJK ในข้อความดิบ", lambda m: r(m["analysis"]["raw_cjk"])),
    ("ความยาวเฉลี่ย (llm)", lambda m: str(m["analysis"]["advice_len_mean_llm"])),
    ("เวลา POST→DONE p50 / p95 / max", lambda m: "{p50:.2f} / {p95:.2f} / {max:.2f}".format(**m["analysis"]["D_latency_done"])),
])

table(f"เวลาตอบ (วินาที) แยกฟีเจอร์ — warm p50 / p95 / max (sd)  [{SRC}]", [
    ("แชตมื้อเดียว", lambda m: "{p50:.2f} / {p95:.2f} / {max:.2f} ({sd:.2f})".format(**m["single"]["D_latency_llm"])),
    ("แชตหลายมื้อ", lambda m: "{p50:.2f} / {p95:.2f} / {max:.2f} ({sd:.2f})".format(**m["multi"]["D_latency_llm"])),
    ("ขอเมนูอื่น", lambda m: "{p50:.2f} / {p95:.2f} / {max:.2f} ({sd:.2f})".format(**m["more"]["D_latency_llm"])),
    ("วิเคราะห์ (POST→DONE)", lambda m: "{p50:.2f} / {p95:.2f} / {max:.2f} ({sd:.2f})".format(**m["analysis"]["D_latency_done"])),
    ("cold แชตมื้อเดียว p50 (n) / load ms p50", lambda m: f"{l(m['D_cold']['single']['t_s'])} ({m['D_cold']['single']['t_s']['n']}) / {l(m['D_cold']['single']['load_ms'])}"),
    ("cold แชตหลายมื้อ p50 (n) / load ms p50", lambda m: f"{l(m['D_cold']['multi']['t_s'])} ({m['D_cold']['multi']['t_s']['n']}) / {l(m['D_cold']['multi']['load_ms'])}"),
    ("cold วิเคราะห์ p50 (n) / load ms p50", lambda m: f"{l(m['D_cold']['analysis']['t_s'])} ({m['D_cold']['analysis']['t_s']['n']}) / {l(m['D_cold']['analysis']['load_ms'])}"),
    ("tokens/s (สร้าง) แชต p50", lambda m: l(m["D_tokens"]["chat"]["gen_tok_s"])),
    ("tokens/s (สร้าง) วิเคราะห์ p50", lambda m: l(m["D_tokens"]["analysis"]["gen_tok_s"])),
    ("prompt tokens แชต p50 / max", lambda m: f"{l(m['D_tokens']['chat']['prompt_eval_count'])} / {l(m['D_tokens']['chat']['prompt_eval_count'], 'max')}"),
    ("tokens ที่สร้าง แชต p50 / max", lambda m: f"{l(m['D_tokens']['chat']['eval_count'])} / {l(m['D_tokens']['chat']['eval_count'], 'max')}"),
])

table(f"ความเสถียร (E)  [{SRC} → conds.*.E_*]", [
    ("คำขอ LLM ทั้งหมด (main)", lambda m: str(m["E_calls"]["n_calls"])),
    ("HTTP error / content ว่าง / JSON เสีย", lambda m: "{http_error} / {empty_content} / {json_bad}".format(**m["E_calls"])),
    ("ตัดจบ (length) / มี thinking", lambda m: "{done_length} / {thinking_nonempty}".format(**m["E_calls"])),
    ("ข้อความที่มีคำตอบว่าง/JSON เสีย ≥1 ครั้ง", lambda m: r(m["E_per_message"]["empty_or_bad_json"])),
    ("ข้อความที่ LLM error/timeout", lambda m: r(m["E_per_message"]["timeout_or_llm_error"])),
])

table("ความสม่ำเสมอ (C) — ข้อความเดียวกันหลายรอบ", [
    ("ข้อความที่ละเมิดอย่างน้อย 1 รอบ (w15)", lambda m: str(m["C_consistency"]["cases_with_any_violation"])),
    ("ข้อความที่ fallback บางรอบแต่ไม่ทุกรอบ", lambda m: str(m["C_consistency"]["cases_fallback_some_not_all"])),
    ("มื้อเดียว: ชุดเมนูที่ต่างกัน (เฉลี่ยต่อข้อความ)", lambda m: str(m["C_consistency"]["single_mean_distinct_menu_sets"])),
    ("sd เวลาภายในข้อความเดียวกัน (เฉลี่ย, วินาที)", lambda m: str(m["C_consistency"]["mean_within_case_sd_s"])),
])

print("\n**context / หน่วยความจำ**  [metrics.json → context, memory]\n")
print("| เงื่อนไข | ctx ที่ Ollama ใช้ | prompt tokens max | prompt+สร้าง max | ≥90% ctx | ขนาดโมเดลในหน่วยความจำ (MB) | อยู่ใน VRAM (MB) |")
print("|---|---|---|---|---|---|---|")
for c in C:
    x = M["context"].get(c, {})
    mm = M["memory"].get(c, {})
    print(f"| {c} | {x.get('ctx_seen_in_ps')} | {x.get('prompt_eval_max')} | {x.get('max_prompt_plus_generated')} | {x.get('n_over_90pct_ctx')} | "
          f"{mm.get('size_mb')} | {mm.get('size_vram_mb')} |")

print("\n**GPU ต่อบล็อก**  [metrics.json → gpu]\n")
print("| บล็อก | นาที | อุณหภูมิสูงสุด | อุณหภูมิเฉลี่ยช่วงทำงาน | ความถี่มัธยฐาน/ต่ำสุด ช่วงทำงาน (MHz) | VRAM สูงสุด (MB) | กำลังไฟสูงสุด (W) | thermal flag | power-cap flag (ช่วงทำงาน) | ช่องว่างตัวอย่างสูงสุด (วิ) |")
print("|---|---|---|---|---|---|---|---|---|---|")
for b, g in M["gpu"].items():
    print(f"| {b} | {g['duration_min']} | {g['temp_max']} | {g['temp_mean_busy']} | {g['sm_mhz_median_busy']}/{g['sm_mhz_min_busy']} | "
          f"{g['vram_used_max_mb']} | {g['power_max_w']} | {g['thermal_flag_samples']} | {g['powercap_flag_samples_busy']}/{g['n_busy']} | {g['max_sample_gap_s']} |")
print(f"\nบล็อกที่ใช้: {len(M['blocks_used'])}; บล็อกที่ตัดออก: {M['blocks_excluded']}; การรันที่หยุดกลางทาง: {M['aborted_runs']}")
