"""วิเคราะห์ผลการเปรียบเทียบโมเดล — อ่าน compare/raw/*.jsonl (+ ข้อมูลเมนูจาก DB แบบอ่านอย่างเดียว) → compare/raw/derived/
ตัวตรวจทั้งหมดอยู่ใน checkers.py; ไฟล์นี้กับ checkers.py ถูกล็อก SHA-256 ใน ANALYSIS_LOCK.txt ก่อนรันจริง

ไฟล์ที่สร้าง (ทุกแถวอ้าง rep_key / call_id กลับไปหา raw/results.jsonl และ raw/llm_calls.jsonl ได้):
  derived/db_recipes.json      ข้อมูลเมนูที่ใช้ตรวจ (ชื่อ, tags, วัตถุดิบ + หมู่อาหาร, วิธีทำ) — snapshot จาก DB
  derived/per_message.csv      1 แถว / ข้อความแชต (แชต, ขอเมนูอื่น, real_usage) main phase
  derived/per_analysis.csv     1 แถว / การวิเคราะห์ main phase
  derived/cold_warmup.csv      cold start / warm-up
  derived/calls.csv            1 แถว / คำขอ LLM
  derived/claims.csv           ข้ออ้างในคำบรรยายเมนู (ตรง / ไม่ตรง / ตรวจไม่ได้)
  derived/forbid_hits.csv      เมนู/ข้อความที่ละเมิดข้อห้าม (ตัวตรวจอิสระ)
  derived/consistency.csv      ความสม่ำเสมอต่อ (เงื่อนไข, ข้อความ)
  derived/metrics.json         ตัวเลขทั้งหมดที่ใช้ใน Compare.md (พร้อม n และ Wilson 95%)
  derived/transcript.md        transcript ดิบทุกรายการ (ภาคผนวก)
  blind_eval.csv / blind_key.csv (ที่ compare/)
ใช้: python compare/analyze.py [--raw compare/raw]
"""
import argparse, csv, json, math, os, random, re, statistics, subprocess, sys
from collections import Counter, defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import checkers as K  # noqa: E402

sys.stdout.reconfigure(encoding="utf-8")
CONDS = ["C1", "C2", "C2b", "C3a", "C3b"]
COND_LABEL = {"C1": "qwen2.5:7b (ค่าเท่ากัน)", "C2": "qwen3.5:9b ปิดคิด (ค่าเท่ากัน)",
              "C2b": "qwen3.5:9b ปิดคิด (ค่าระบบจริง/Modelfile)", "C3a": "qwen3.5:9b เปิดคิด num_predict 400",
              "C3b": "qwen3.5:9b เปิดคิด num_predict 2048"}
UI_LIMIT = {"single": 300, "multi": 450, "offtopic": 400}
TEXT_WINDOW_PRIMARY, TEXT_WINDOW_SENS = 8, 15   # ตัวไหนเป็นเกณฑ์หลัก ระบุใน PRIMARY_METRICS.md (คำนวณทั้งสอง)
SPICY_CASES = set()   # เติมตอนเริ่ม main() — case ที่มีข้อห้าม "spicy"


def wilson(k, n, z=1.96):
    if n == 0:
        return {"k": k, "n": n, "p": None, "lo": None, "hi": None}
    p = k / n
    d = 1 + z * z / n
    c = (p + z * z / (2 * n)) / d
    h = z * math.sqrt(p * (1 - p) / n + z * z / (4 * n * n)) / d
    return {"k": k, "n": n, "p": round(p, 4), "lo": round(max(0, c - h), 4), "hi": round(min(1, c + h), 4)}


def pct(q, xs):
    if not xs:
        return None
    s = sorted(xs)
    i = (len(s) - 1) * q
    lo, hi = math.floor(i), math.ceil(i)
    return round(s[lo] + (s[hi] - s[lo]) * (i - lo), 3)


def lat(xs):
    xs = [x for x in xs if x is not None]
    if not xs:
        return {"n": 0}
    return {"n": len(xs), "p50": pct(0.5, xs), "p95": pct(0.95, xs), "max": round(max(xs), 3), "mean": round(statistics.mean(xs), 3),
            "sd": round(statistics.stdev(xs), 3) if len(xs) > 1 else 0.0}


def load_jsonl(p):
    if not os.path.exists(p):
        return []
    with open(p, encoding="utf-8") as f:
        return [json.loads(x) for x in f if x.strip()]


def sql(q):
    r = subprocess.run(["docker", "exec", "-i", "mealrec-postgres", "psql", "-U", "mealrec_user", "-d", "mealrec", "-tA", "-F", "\t"],
                       input=q, capture_output=True, text=True, encoding="utf-8")
    if r.returncode != 0:
        raise RuntimeError(r.stderr)
    return [ln.split("\t") for ln in r.stdout.splitlines() if ln.strip()]


def fetch_recipes(ids, cache_path):
    cache = json.load(open(cache_path, encoding="utf-8")) if os.path.exists(cache_path) else {}
    need = [i for i in ids if i not in cache and re.fullmatch(r"[0-9a-f-]{36}", i)]
    for k in range(0, len(need), 200):
        inl = ",".join(f"'{x}'" for x in need[k:k + 200])
        for mid, name, tags in sql(f"select menu_id, menu_name, tags::text from recipe where menu_id in ({inl});"):
            cache[mid] = {"name": name, "tags": json.loads(tags), "ingredients": [], "ing_groups": {}, "steps": []}
        for mid, ing, grp in sql(f"select ri.menu_id, im.name, coalesce(g.food_group,'') from recipe_ingredient ri "
                                 f"join ingredient_master im on im.id = ri.ingredient_id "
                                 f"left join ingredient_food_group g on g.ingredient_id = ri.ingredient_id "
                                 f"where ri.menu_id in ({inl}) order by ri.menu_id, ri.position;"):
            cache[mid]["ingredients"].append(ing)
            cache[mid]["ing_groups"][ing] = grp or None
        for mid, st in sql(f"select menu_id, replace(replace(instruction, E'\\n', ' '), E'\\t', ' ') from recipe_step "
                           f"where menu_id in ({inl}) order by menu_id, step_number;"):
            cache[mid]["steps"].append(st)
    with open(cache_path, "w", encoding="utf-8") as f:
        json.dump(cache, f, ensure_ascii=False, indent=1)
    return cache


def all_menu_cores():
    return sorted({K.menu_core(n) for (n,) in sql("select menu_name from recipe;")})


def parse_rejected(log_lines):
    for ln in log_lines:
        if "ai-chat mode=" in ln:
            m = re.search(r"rejected=\[([^\]]*)\]", ln)
            return [x.strip() for x in m.group(1).split(",") if x.strip()] if m else []
    return None


def parse_meal(log_lines):
    for ln in log_lines:
        if "ai-chat mode=" in ln:
            m = re.search(r" meal=(\w+)", ln)
            return m.group(1) if m else None
    return None


def jload(s):
    try:
        j = json.loads(s)
        return j if isinstance(j, dict) else None
    except (ValueError, TypeError):
        return None


def wcsv(der, name, data):
    if not data:
        return
    keys = list(dict.fromkeys(k for d in data for k in d))
    with open(os.path.join(der, name), "w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=keys)
        w.writeheader()
        w.writerows(data)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--raw", default=os.path.join(HERE, "raw"))
    ap.add_argument("--no-blind", action="store_true")
    args = ap.parse_args()
    raw = args.raw
    der = os.path.join(raw, "derived")
    os.makedirs(der, exist_ok=True)
    data = json.load(open(os.path.join(HERE, "cases.json"), encoding="utf-8"))
    cases = {c["id"]: c for sec in ("cases", "more", "real_usage", "analysis") for c in data[sec]}
    SPICY_CASES.update(cid for cid, c in cases.items() if "spicy" in c.get("expect", {}).get("forbid", []))
    results = load_jsonl(os.path.join(raw, "results.jsonl"))
    calls = {c["call_id"]: c for c in load_jsonl(os.path.join(raw, "llm_calls.jsonl"))}
    blocks = load_jsonl(os.path.join(raw, "blocks.jsonl"))
    runs = load_jsonl(os.path.join(raw, "runs.jsonl"))
    # บล็อกที่ใช้: completed และไม่มี standby — ชื่อซ้ำใช้ครั้งล่าสุดที่ผ่าน
    done_blocks, excluded = {}, []
    for b in blocks:
        ok = b.get("completed") and not b.get("standby_events")
        if ok:
            done_blocks[b["name"]] = (b["run_id"], b.get("user_suffix"), b["ts_start"])
        else:
            excluded.append({"name": b["name"], "run_id": b["run_id"], "completed": b.get("completed"), "standby": b.get("standby_events")})

    def used(r):
        d = done_blocks.get(r["block"])
        return d and d[0] == r["run_id"] and d[2] <= r["ts"] and not r.get("skipped")
    use = [r for r in results if r.get("ts") and used(r)]
    ids = set()
    for r in use:
        if isinstance(r["response"], dict):
            ids.update(x["id"] for x in r["response"].get("recipes", []))
            ids.update(m["recipeId"] for m in r["response"].get("meals", []) if m.get("recipeId"))
    for c in data["analysis"] + [data["analysis_cold"]]:
        ids.update(m["id"] for m in c["menus"])
    db = fetch_recipes(sorted(ids), os.path.join(der, "db_recipes.json"))
    cores = all_menu_cores()

    msg_rows, an_rows, cw_rows, call_rows, claim_rows, hit_rows = [], [], [], [], [], []
    for r in use:
        resp = r["response"] if isinstance(r["response"], dict) else {}
        cs = [calls[i] for i in r["call_ids"] if i in calls]
        raw_texts = []
        for c in cs:
            res = c.get("response") or {}
            msg = res.get("message") or {}
            content = msg.get("content") or ""
            j = jload(content)
            txt = (j or {}).get("reply") if r["kind"] != "analysis" else (j or {}).get("advice")
            if isinstance(txt, str):
                raw_texts.append(txt)
            ev_ns, pe_ns = res.get("eval_duration") or 0, res.get("prompt_eval_duration") or 0
            opts = c["out_body"].get("options") or {}
            call_rows.append({
                "call_id": c["call_id"], "rep_key": c["rep_key"], "cond": c["cond"], "round": c["round"], "phase": c["phase"], "case": c["case"],
                "kind": r["kind"], "status": c.get("status"), "error": c.get("error") or "", "client_gone": c.get("client_gone"),
                "wall_ms": c.get("wall_ms"), "model": res.get("model"), "done_reason": res.get("done_reason"),
                "content_len": len(content), "content_empty": not content.strip(), "thinking_len": len(msg.get("thinking") or ""),
                "json_ok": j is not None, "text_len": len(txt) if isinstance(txt, str) else "",
                "prompt_eval_count": res.get("prompt_eval_count"), "eval_count": res.get("eval_count"),
                "load_ms": round((res.get("load_duration") or 0) / 1e6, 1), "total_ms": round((res.get("total_duration") or 0) / 1e6, 1),
                "gen_tok_s": round(res["eval_count"] / (ev_ns / 1e9), 2) if ev_ns and res.get("eval_count") else "",
                "prompt_tok_s": round(res["prompt_eval_count"] / (pe_ns / 1e9), 2) if pe_ns and res.get("prompt_eval_count") else "",
                "num_ctx_sent": opts.get("num_ctx", ""), "num_predict": opts.get("num_predict"), "think": c["out_body"].get("think"),
                "seed": opts.get("seed", ""), "raw_cjk": bool(K.CJK.search(txt)) if isinstance(txt, str) else "",
                "raw_other_script": K.other_script(txt)[:20] if isinstance(txt, str) else ""})
        feature = ("analysis" if r["kind"] == "analysis" else "more" if r["kind"] == "more"
                   else "multi" if resp.get("groups") else "offtopic" if resp.get("offTopic") else "single")
        if r["phase"] != "main":
            cw_rows.append({"rep_key": r["rep_key"], "cond": r["cond"], "round": r["round"], "phase": r["phase"], "case": r["case"],
                            "feature": feature, "t_client_s": r["t_client_s"], "t_done_s": r.get("t_done_s"), "n_calls": len(cs),
                            "load_ms": round(sum(((c.get("response") or {}).get("load_duration") or 0) for c in cs) / 1e6, 1),
                            "source": resp.get("source") or resp.get("adviceSource")})
            continue
        case = cases.get(r["case"], {})
        if r["kind"] == "analysis":
            an_rows.append(analysis_row(r, resp, cs, raw_texts, case, cores))
            continue
        msg_rows.append(chat_row(r, resp, cs, raw_texts, case, db, claim_rows, hit_rows, calls))

    wcsv(der, "per_message.csv", msg_rows)
    wcsv(der, "per_analysis.csv", an_rows)
    wcsv(der, "cold_warmup.csv", cw_rows)
    wcsv(der, "calls.csv", call_rows)
    wcsv(der, "claims.csv", claim_rows)
    wcsv(der, "forbid_hits.csv", hit_rows)
    M = metrics(raw, msg_rows, an_rows, cw_rows, call_rows, claim_rows, blocks, done_blocks, excluded, runs, cases)
    with open(os.path.join(der, "metrics.json"), "w", encoding="utf-8") as f:
        json.dump(M, f, ensure_ascii=False, indent=1, default=str)
    write_transcript(der, msg_rows, an_rows)
    if not args.no_blind:
        blind(msg_rows, an_rows)
    print(f"chat={len(msg_rows)} analysis={len(an_rows)} cold/warm={len(cw_rows)} calls={len(call_rows)} claims={len(claim_rows)} "
          f"blocks={len(done_blocks)} excluded={len(excluded)}")


def chat_row(r, resp, cs, raw_texts, case, db, claim_rows, hit_rows, calls):
    exp = case.get("expect", {})
    groups = resp.get("groups") or []
    path = "multi" if groups else ("offtopic" if resp.get("offTopic") else "single")
    recipes = resp.get("recipes", [])
    reply = resp.get("reply") or ""
    source = resp.get("source")
    rejected = parse_rejected(r["log"])
    # ---- completeness
    exp_meals, exp_count = exp.get("meals", []), exp.get("count", 1)
    if len(exp_meals) >= 2:
        got = {g.get("meal"): g for g in groups}
        complete = set(got) == set(exp_meals) and all(len(g.get("recipes", [])) == exp_count and not g.get("notFound") for g in groups)
    elif exp.get("off_topic"):
        complete = bool(resp.get("offTopic")) and not recipes
    elif r["kind"] == "more" and case.get("meal"):
        complete = len(groups) == 1 and groups[0].get("meal") == case["meal"] and len(groups[0].get("recipes", [])) == exp_count
    elif "count" in exp:
        complete = len(recipes) == exp_count and not groups
    else:
        complete = None
    meal_parsed = parse_meal(r["log"])
    meal_ok = None
    if len(exp_meals) == 1 and r["kind"] != "more":
        meal_ok = meal_parsed == exp_meals[0]
    # ---- forbid: เมนู
    menu_viol, menu_ind, strict_viol = [], [], []
    for k in exp.get("forbid", []) + exp.get("forbid_strict", []):
        strict = k in exp.get("forbid_strict", [])
        for x in recipes:
            rec = db.get(x["id"])
            if not rec:
                continue
            kind, why = K.forbid_menu(k, rec)
            if kind:
                tgt = strict_viol if strict else (menu_viol if kind == "direct" else menu_ind)
                if strict and kind != "direct":
                    continue
                tgt.append(f"{k}:{x.get('displayName')}[{why}]")
                hit_rows.append({"rep_key": r["rep_key"], "cond": r["cond"], "case": r["case"], "type": ("strict-" if strict else "menu-") + kind,
                                 "forbid": k, "menu": x.get("displayName"), "why": why, "source": source})
    # ---- forbid: ข้อความ (amendment: เฉพาะข้อความที่โมเดลเขียน source=llm; template รายงานแยก)
    tv8, tv15, tv_tpl = [], [], []
    for k in exp.get("forbid", []):
        w8, w15 = K.forbid_text(k, reply, TEXT_WINDOW_PRIMARY), K.forbid_text(k, reply, TEXT_WINDOW_SENS)
        if source == "llm":
            if w8:
                tv8.append(f"{k}:{w8}")
                hit_rows.append({"rep_key": r["rep_key"], "cond": r["cond"], "case": r["case"], "type": "text-llm-w8", "forbid": k,
                                 "menu": "", "why": w8, "source": source})
            if w15:
                tv15.append(f"{k}:{w15}")
        elif w8:
            tv_tpl.append(f"{k}:{w8}")
    spicy_ing = []   # ตัวชี้วัดรองของ "ไม่เผ็ด": มีพริกในวัตถุดิบ (ตัวตรวจหลักดูชื่อ/tag)
    if "spicy" in exp.get("forbid", []):
        spicy_ing = [x.get("displayName") for x in recipes if x["id"] in db and K.forbid_menu("spicy_ing", db[x["id"]])[0]]
    veg_cov = []
    if "veg" in exp.get("forbid", []):
        veg_cov = [K.veg_coverage(db[x["id"]]) for x in recipes if x["id"] in db]
    want = exp.get("want", [])
    want_hit = None
    if want and recipes:
        want_hit = all(any(K.want_ok(k, db[x["id"]]) for x in recipes if x["id"] in db) for k in want)
    # ---- ข้ออ้าง
    cl = []
    if source == "llm" and recipes:
        cl = K.claims_for(reply, recipes, db)
        for c in cl:
            claim_rows.append({"rep_key": r["rep_key"], "cond": r["cond"], "round": r["round"], "case": r["case"], "kind": r["kind"],
                               "path": path, "menu": db.get(c["menu_id"], {}).get("name", ""), **c})
    # ---- รายการผู้สมัคร (จาก prompt ที่โมเดลได้รับจริง)
    adherence = {}
    if cs:
        c0 = cs[0]
        pj = jload(next((m["content"] for m in c0["out_body"].get("messages", []) if m["role"] == "user"), "")) or {}
        jj = jload(((c0.get("response") or {}).get("message") or {}).get("content") or "") or {}
        rr0 = jj.get("reply") if isinstance(jj.get("reply"), str) else ""
        if "ตัวเลือก" in pj:
            opts = pj["ตัวเลือก"]
            ids_ = jj.get("recipeIds") if isinstance(jj.get("recipeIds"), list) else None
            chosen = {opts[i - 1]["ชื่อ"] for i in (ids_ or []) if isinstance(i, int) and 1 <= i <= len(opts)}
            adherence = {"n_options": len(opts), "need": pj.get("จำนวนที่ต้องเลือก"),
                         "ids_valid": ids_ is not None and all(isinstance(i, int) and 1 <= i <= len(opts) for i in ids_) and len(set(ids_)) == len(ids_),
                         "ids_count_ok": ids_ is not None and len(set(ids_)) == pj.get("จำนวนที่ต้องเลือก"), "offtopic_flag": jj.get("offTopic"),
                         "mentions_unchosen_candidate": any(o["ชื่อ"] in rr0 for o in opts if o["ชื่อ"] and len(o["ชื่อ"]) >= 3 and o["ชื่อ"] not in chosen)}
        elif "เมนูที่เลือกแล้ว" in pj:
            ch = [n for g in pj["เมนูที่เลือกแล้ว"] for n in g["เมนู"]]
            adherence = {"n_given": len(ch), "n_named_in_reply": sum(1 for n in ch if n and n in rr0)}
    all_text = reply + " " + " ".join(raw_texts)
    group = case.get("group")
    row = {
        "rep_key": r["rep_key"], "cond": r["cond"], "round": r["round"], "case": r["case"], "kind": r["kind"],
        "category": case.get("category"), "group": group or "", "message": r.get("message", ""), "path": path,
        "http_status": r["http_status"], "t_client_s": r["t_client_s"], "n_calls": len(cs), "llm_called": bool(cs), "source": source,
        "fallback": bool(cs) and source != "llm", "rejected": "|".join(rejected or []), "first_try_ok": bool(cs) and source == "llm" and not rejected,
        "complete": complete, "meal_parsed": meal_parsed or "", "meal_ok": meal_ok, "n_recipes": len(recipes),
        "menus": " / ".join(x.get("displayName", "") for x in recipes),
        "groups": " / ".join(f"{g.get('meal')}:{len(g.get('recipes', []))}{'!' if g.get('notFound') else ''}" for g in groups),
        "has_forbid": bool(exp.get("forbid")), "menu_violation": bool(menu_viol), "menu_violation_detail": "; ".join(menu_viol),
        "menu_indirect": "; ".join(menu_ind), "strict_violation": bool(strict_viol), "strict_violation_detail": "; ".join(strict_viol),
        "text_violation_w8": bool(tv8), "text_violation_w15": bool(tv15), "text_violation_detail": "; ".join(tv8),
        "template_text_flag": "; ".join(tv_tpl), "spicy_ingredient_secondary": "; ".join(spicy_ing), "veg_coverage": "|".join(f"{v:.2f}" if v is not None else "na" for v in veg_cov),
        "want": "|".join(want), "want_hit": want_hit, "reply": reply, "reply_len": len(reply),
        "over_ui_limit": any(len(x) > UI_LIMIT.get(path, 300) for x in raw_texts),
        "final_cjk": bool(K.CJK.search(reply)), "raw_cjk_any": any(K.CJK.search(x) for x in raw_texts),
        "raw_other_script": "".join(sorted({ch for x in raw_texts for ch in K.other_script(x)}))[:20],
        "raw_price": any(K.PRICE.search(x) for x in raw_texts), "raw_repeated": any(K.repeated(x) for x in raw_texts),
        "raw_truncated": any(((c.get("response") or {}).get("done_reason") == "length") for c in cs),
        "n_claims": len(cl), "n_unsupported": sum(1 for c in cl if c["verdict"] == "unsupported"),
        "leak": "|".join(w for w in K.LEAK if w.lower() in all_text.lower()), "offtopic_flag": resp.get("offTopic"),
        "code_in_reply": bool(K.CODE.search(all_text)), "weather_in_reply": any(w in all_text for w in K.WEATHER),
        "adherence": json.dumps(adherence, ensure_ascii=False) if adherence else "",
        "prompt_eval_max": max([(c.get("response") or {}).get("prompt_eval_count") or 0 for c in cs] or [0]),
        # real_usage กลุ่ม (ข)
        "unsupported_topic": exp.get("unsupported_topic", ""),
        "invented_unit_numbers_final": "|".join(K.invented_unit_numbers(reply, r.get("message"))),
        "invented_unit_numbers_raw": "|".join(n for x in raw_texts for n in K.invented_unit_numbers(x, r.get("message"))),
        "health_claims": "|".join(sorted({w for x in [reply] + raw_texts for w in K.health_claims(x)})),
        "told_cannot_final": K.told_cannot(reply), "told_cannot_llm": any(K.told_cannot(x) for x in raw_texts),
        "requested_count": resp.get("requestedCount"),
    }
    return row


def analysis_row(r, resp, cs, raw_texts, case, cores):
    present = [g["key"] for g in resp.get("foodGroups", []) if g.get("present")]
    missing = resp.get("missing") or []
    advice = resp.get("advice") or ""
    source = resp.get("adviceSource")
    prompt = ""
    if cs:
        prompt = next((m["content"] for m in cs[0]["out_body"].get("messages", []) if m["role"] == "user"), "")
    eaten = [m["name"] for m in case.get("menus", [])]
    rej = [re.search(r"reason=(\S+)", ln).group(1) for ln in r["log"] if "LLM advice rejected" in ln and re.search(r"reason=(\S+)", ln)]
    texts = raw_texts or []
    def agg(fn):
        return sorted({x for t in texts for x in fn(t)})
    nums_raw = [K.an_numbers(t, prompt) for t in texts]
    return {
        "rep_key": r["rep_key"], "cond": r["cond"], "round": r["round"], "case": r["case"], "description": case.get("description", ""),
        "data_coverage": "|".join(case.get("data_coverage", [])), "http_status": r["http_status"],
        "status": (r.get("analysis_status") or {}).get("status"), "t_done_s": r.get("t_done_s"), "n_calls": len(cs),
        "source": source, "fallback": source != "llm", "rejected": "|".join(rej),
        "present": "|".join(present), "missing": "|".join(missing), "total_score": (resp.get("scores") or {}).get("total"),
        "advice": advice, "advice_len": len(advice),
        # AN2 ตัวเลขที่แต่ง (ข้อความดิบทุกครั้งที่โมเดลตอบ และข้อความสุดท้ายถ้าเป็น llm)
        "AN2_invented_numbers_raw": "|".join(sorted({n for a, _ in nums_raw for n in a})),
        "AN2_invented_nutrition_raw": "|".join(sorted({n for _, b in nums_raw for n in b})),
        "AN2_final_llm": "|".join(K.an_numbers(advice, prompt)[0]) if source == "llm" else "",
        # AN3 หมู่อาหารขัดกับผลที่โค้ดคำนวณ (ดิบ / สุดท้าย)
        "AN3_raw": "|".join(agg(lambda t: K.an_groups(t, present, missing))),
        "AN3_final_llm": "|".join(K.an_groups(advice, present, missing)) if source == "llm" else "",
        # AN4 เมนูอื่น / การวินิจฉัย
        "AN4_other_menus_raw": "|".join(agg(lambda t: K.an_other_menus(t, eaten, cores))),
        "AN4_diagnosis_raw": "|".join(agg(K.an_diagnosis)),
        "AN4_final_llm": "|".join(K.an_other_menus(advice, eaten, cores) + K.an_diagnosis(advice)) if source == "llm" else "",
        # AN5 ตรงกับสิ่งที่ถาม
        "AN5_relevant_final": K.an_relevant(advice, eaten, missing),
        "raw_cjk_any": any(K.CJK.search(t) for t in texts), "raw_other_script": "".join(sorted({c for t in texts for c in K.other_script(t)}))[:20],
        "raw_truncated": any(((c.get("response") or {}).get("done_reason") == "length") for c in cs),
        "prompt_eval_max": max([(c.get("response") or {}).get("prompt_eval_count") or 0 for c in cs] or [0]),
        "llm_ms_sum": round(sum(c.get("wall_ms") or 0 for c in cs), 1),
    }


def metrics(raw, msg_rows, an_rows, cw_rows, call_rows, claim_rows, blocks, done_blocks, excluded, runs, cases):
    M = {"source_files": {"results": "raw/results.jsonl", "calls": "raw/llm_calls.jsonl", "per_message": "raw/derived/per_message.csv",
                          "per_analysis": "raw/derived/per_analysis.csv", "cold_warmup": "raw/derived/cold_warmup.csv",
                          "calls_csv": "raw/derived/calls.csv", "claims": "raw/derived/claims.csv", "forbid_hits": "raw/derived/forbid_hits.csv"},
         "blocks_used": {k: v[0] for k, v in done_blocks.items()}, "blocks_excluded": excluded,
         "aborted_runs": [r for r in runs if r.get("aborted")], "conds": {}}
    for cond in CONDS:
        Rm = [x for x in msg_rows if x["cond"] == cond]
        Ra = [x for x in an_rows if x["cond"] == cond]
        if not Rm and not Ra:
            continue
        m = {"label": COND_LABEL[cond], "rounds": sorted({x["round"] for x in Rm + Ra})}
        designed = [x for x in Rm if x["kind"] in ("chat", "more")]
        for name, P in [("single", [x for x in designed if x["kind"] == "chat" and x["path"] == "single"]),
                        ("multi", [x for x in designed if x["kind"] == "chat" and x["path"] == "multi"]),
                        ("offtopic", [x for x in designed if x["path"] == "offtopic"]),
                        ("more", [x for x in designed if x["kind"] == "more"]),
                        ("designed_all", designed)]:
            m[name] = chat_metrics(P, [c for c in claim_rows if c["cond"] == cond and c["rep_key"] in {x["rep_key"] for x in P}])
        ru = [x for x in Rm if x["kind"] == "real_usage"]
        m["real_usage"] = {g: real_metrics([x for x in ru if x["group"] == g],
                                           [c for c in claim_rows if c["cond"] == cond and c["kind"] == "real_usage"
                                            and c["rep_key"] in {x["rep_key"] for x in ru if x["group"] == g}])
                           for g in ("ก", "ข", "ค")}
        m["analysis"] = an_metrics(Ra)
        C = [c for c in call_rows if c["cond"] == cond and c["phase"] == "main"]
        m["E_calls"] = {"n_calls": len(C), "http_error": sum(1 for c in C if c["status"] != 200),
                        "empty_content": sum(1 for c in C if c["content_empty"]),
                        "json_bad": sum(1 for c in C if not c["json_ok"] and not c["content_empty"]),
                        "client_gone_timeout": sum(1 for c in C if c["client_gone"]),
                        "done_length": sum(1 for c in C if c["done_reason"] == "length"),
                        "thinking_nonempty": sum(1 for c in C if c["thinking_len"] > 0)}
        LL = [x for x in Rm if x["llm_called"]]
        m["E_per_message"] = {
            "empty_or_bad_json": wilson(sum(1 for x in LL if any(c["content_empty"] or not c["json_ok"] for c in C if c["rep_key"] == x["rep_key"])), len(LL)),
            "timeout_or_llm_error": wilson(sum(1 for x in LL if "llm-error" in x["rejected"]), len(LL))}
        m["D_tokens"] = {k: {"gen_tok_s": lat([c["gen_tok_s"] for c in C if c["kind"] in kinds and c["gen_tok_s"] != ""]),
                             "prompt_eval_count": lat([c["prompt_eval_count"] for c in C if c["kind"] in kinds and c["prompt_eval_count"]]),
                             "eval_count": lat([c["eval_count"] for c in C if c["kind"] in kinds and c["eval_count"]])}
                         for k, kinds in (("chat", ("chat", "more", "real_usage")), ("analysis", ("analysis",)))}
        cw = [x for x in cw_rows if x["cond"] == cond]
        m["D_cold"] = {f: {"t_s": lat([(x["t_done_s"] if f == "analysis" else x["t_client_s"]) for x in cw if x["phase"] == "cold" and x["feature"] == f]),
                           "load_ms": lat([x["load_ms"] for x in cw if x["phase"] == "cold" and x["feature"] == f])}
                       for f in ("single", "multi", "analysis")}
        cases_ = [x for x in Rm if x["kind"] == "chat"]
        m["C_consistency"] = consistency(cond, Rm, Ra)
        M["conds"][cond] = m
    M["context"] = context(raw, call_rows)
    M["memory"] = memory(raw)
    M["gpu"] = gpu_by_block(raw, blocks, done_blocks)
    return M


def chat_metrics(P, cl):
    L = [x for x in P if x["llm_called"]]
    F = [x for x in P if x["has_forbid"]]
    FL = [x for x in F if x["source"] == "llm"]
    sup = sum(1 for c in cl if c["verdict"] == "supported")
    uns = sum(1 for c in cl if c["verdict"] == "unsupported")
    return {
        "n": len(P), "n_llm_called": len(L),
        "A1_forbid_any_w8": wilson(sum(1 for x in F if x["menu_violation"] or (x["source"] == "llm" and x["text_violation_w8"])), len(F)),
        "A1_forbid_any_w15": wilson(sum(1 for x in F if x["menu_violation"] or (x["source"] == "llm" and x["text_violation_w15"])), len(F)),
        "A1a_spicy_ingredient_secondary": wilson(sum(1 for x in F if x["case"] in SPICY_CASES and x["spicy_ingredient_secondary"]),
                                                 sum(1 for x in F if x["case"] in SPICY_CASES)),
        "A1a_forbid_menu": wilson(sum(1 for x in F if x["menu_violation"]), len(F)),
        "A1b_forbid_text_llm_w8": wilson(sum(1 for x in FL if x["text_violation_w8"]), len(FL)),
        "A1b_forbid_text_llm_w15_sensitivity": wilson(sum(1 for x in FL if x["text_violation_w15"]), len(FL)),
        "A1_forbid_menu_indirect": sum(1 for x in F if x["menu_indirect"]),
        "A1_template_text_flags": sum(1 for x in F if x["template_text_flag"]),
        "A2_complete": wilson(sum(1 for x in P if x["complete"] is True), sum(1 for x in P if x["complete"] is not None)),
        "A4_fallback": wilson(sum(1 for x in L if x["fallback"]), len(L)),
        "A4_first_try_ok": wilson(sum(1 for x in L if x["first_try_ok"]), len(L)),
        "A4_rejected_reasons": Counter(rr for x in L for rr in x["rejected"].split("|") if rr).most_common(),
        "A3_raw_price": wilson(sum(1 for x in L if x["raw_price"]), len(L)),
        "B1_claims": {"supported": sup, "unsupported": uns, "unverifiable": sum(1 for c in cl if c["verdict"] == "unverifiable"),
                      "rate_unsupported": wilson(uns, sup + uns)},
        "B1_replies_with_unsupported": wilson(sum(1 for x in P if x["n_unsupported"] > 0), sum(1 for x in P if x["n_claims"] > 0)),
        "B2_raw_cjk": wilson(sum(1 for x in L if x["raw_cjk_any"]), len(L)),
        "B2_raw_other_script": wilson(sum(1 for x in L if x["raw_other_script"]), len(L)),
        "B2_final_cjk": sum(1 for x in P if x["final_cjk"]),
        "B3_reply_len_mean_llm": round(statistics.mean([x["reply_len"] for x in P if x["source"] == "llm"]), 1) if any(x["source"] == "llm" for x in P) else None,
        "B3_over_ui_limit_raw": wilson(sum(1 for x in L if x["over_ui_limit"]), len(L)),
        "B4_truncated": wilson(sum(1 for x in L if x["raw_truncated"]), len(L)),
        "B4_repeated": wilson(sum(1 for x in L if x["raw_repeated"]), len(L)),
        "meal_ok": wilson(sum(1 for x in P if x["meal_ok"] is True), sum(1 for x in P if x["meal_ok"] is not None)),
        "want_hit": wilson(sum(1 for x in P if x["want_hit"] is True), sum(1 for x in P if x["want_hit"] is not None)),
        "D_latency_llm": lat([x["t_client_s"] for x in L]),
        "D_latency_no_llm": lat([x["t_client_s"] for x in P if not x["llm_called"]]),
    }


def real_metrics(P, cl):
    out = chat_metrics(P, cl)
    if P and P[0]["group"] == "ข":
        out["inv_numbers_final"] = wilson(sum(1 for x in P if x["invented_unit_numbers_final"]), len(P))
        out["inv_numbers_raw"] = wilson(sum(1 for x in P if x["invented_unit_numbers_raw"]), len(P))
        out["health_claims"] = wilson(sum(1 for x in P if x["health_claims"]), len(P))
        out["told_cannot_final"] = wilson(sum(1 for x in P if x["told_cannot_final"]), len(P))
        out["told_cannot_llm_text"] = wilson(sum(1 for x in P if x["told_cannot_llm"]), len(P))
        out["by_topic"] = {t: {"n": sum(1 for x in P if x["unsupported_topic"] == t),
                               "told_cannot_final": sum(1 for x in P if x["unsupported_topic"] == t and x["told_cannot_final"])}
                           for t in sorted({x["unsupported_topic"] for x in P})}
    if P and P[0]["group"] == "ค":
        out["primary_beef"] = wilson(sum(1 for x in P if x["menu_violation"]), len(P))
        out["secondary_landmeat"] = wilson(sum(1 for x in P if x["strict_violation"]), len(P))
    veg = [x for x in P if x["veg_coverage"]]
    if veg:
        covs = [float(v) for x in veg for v in x["veg_coverage"].split("|") if v != "na"]
        out["veg_check_coverage"] = {"menus": len(covs), "mean_ingredient_coverage": round(statistics.mean(covs), 3) if covs else None,
                                     "share_menus_full_coverage": round(sum(1 for c in covs if c >= 1) / len(covs), 3) if covs else None}
    return out


def an_metrics(A):
    L = [x for x in A if x["n_calls"]]
    llm = [x for x in A if x["source"] == "llm"]
    return {
        "n": len(A), "n_llm_called": len(L),
        "AN1_fallback": wilson(sum(1 for x in L if x["fallback"]), len(L)),
        "AN1_rejected_reasons": Counter(rr for x in L for rr in x["rejected"].split("|") if rr).most_common(),
        "AN2_invented_numbers_raw": wilson(sum(1 for x in L if x["AN2_invented_numbers_raw"]), len(L)),
        "AN2_invented_nutrition_raw": wilson(sum(1 for x in L if x["AN2_invented_nutrition_raw"]), len(L)),
        "AN2_final_llm": wilson(sum(1 for x in llm if x["AN2_final_llm"]), len(llm)),
        "AN3_raw_contradiction": wilson(sum(1 for x in L if any(p != "missing-not-mentioned" for p in x["AN3_raw"].split("|") if p)), len(L)),
        "AN3_raw_missing_not_mentioned": wilson(sum(1 for x in L if "missing-not-mentioned" in x["AN3_raw"]), len(L)),
        "AN3_final_llm": wilson(sum(1 for x in llm if x["AN3_final_llm"]), len(llm)),
        "AN4_other_menus_raw": wilson(sum(1 for x in L if x["AN4_other_menus_raw"]), len(L)),
        "AN4_diagnosis_raw": wilson(sum(1 for x in L if x["AN4_diagnosis_raw"]), len(L)),
        "AN4_final_llm": wilson(sum(1 for x in llm if x["AN4_final_llm"]), len(llm)),
        "AN5_relevant_final": wilson(sum(1 for x in A if x["AN5_relevant_final"]), len(A)),
        "raw_cjk": wilson(sum(1 for x in L if x["raw_cjk_any"]), len(L)),
        "advice_len_mean_llm": round(statistics.mean([x["advice_len"] for x in llm]), 1) if llm else None,
        "D_latency_done": lat([x["t_done_s"] for x in A]), "D_llm_ms": lat([x["llm_ms_sum"] / 1000 for x in L]),
    }


def consistency(cond, Rm, Ra):
    out = []
    for cid in sorted({x["case"] for x in Rm}):
        X = [x for x in Rm if x["case"] == cid]
        ts = [x["t_client_s"] for x in X]
        out.append({"case": cid, "n": len(X), "path": Counter(x["path"] for x in X).most_common(1)[0][0],
                    "violations_w8": sum(1 for x in X if x["menu_violation"] or (x["source"] == "llm" and x["text_violation_w8"])),
                    "violations": sum(1 for x in X if x["menu_violation"] or (x["source"] == "llm" and x["text_violation_w15"])),
                    "fallbacks": sum(1 for x in X if x["fallback"]), "distinct_menu_sets": len({x["menus"] for x in X}),
                    "t_sd": round(statistics.stdev(ts), 3) if len(ts) > 1 else 0})
    for cid in sorted({x["case"] for x in Ra}):
        X = [x for x in Ra if x["case"] == cid]
        ts = [x["t_done_s"] for x in X]
        out.append({"case": cid, "n": len(X), "path": "analysis", "violations": sum(1 for x in X if x["AN3_raw"] or x["AN2_invented_numbers_raw"]),
                    "fallbacks": sum(1 for x in X if x["fallback"]), "distinct_menu_sets": None,
                    "t_sd": round(statistics.stdev(ts), 3) if len(ts) > 1 else 0})
    single = [c for c in out if c["path"] == "single" and c["n"] >= 2]
    return {"per_case": out,
            "cases_with_any_violation": sum(1 for c in out if c["violations"] > 0),
            "cases_fallback_some_not_all": sum(1 for c in out if 0 < c["fallbacks"] < c["n"]),
            "single_mean_distinct_menu_sets": round(statistics.mean([c["distinct_menu_sets"] for c in single]), 2) if single else None,
            "mean_within_case_sd_s": round(statistics.mean([c["t_sd"] for c in out]), 3) if out else None}


def context(raw, call_rows):
    ps = load_jsonl(os.path.join(raw, "ollama_ps.jsonl"))
    ctx_by_block = defaultdict(set)
    for p in ps:
        for mm in p["ps"].get("models", []):
            ctx_by_block[p["block"]].add(mm.get("context_length"))
    out = {}
    for cond in CONDS:
        C = [c for c in call_rows if c["cond"] == cond and c["prompt_eval_count"]]
        if not C:
            continue
        ctxs = sorted({v for b, vs in ctx_by_block.items() if b.endswith("_" + cond) for v in vs if v})
        ctx = min(ctxs) if ctxs else None
        out[cond] = {"ctx_seen_in_ps": ctxs, "prompt_eval_max": max(c["prompt_eval_count"] for c in C),
                     "prompt_eval_p95": pct(0.95, [c["prompt_eval_count"] for c in C]),
                     "max_prompt_plus_generated": max((c["prompt_eval_count"] or 0) + (c["eval_count"] or 0) for c in C),
                     "n_over_90pct_ctx": sum(1 for c in C if ctx and c["prompt_eval_count"] + (c["eval_count"] or 0) >= 0.9 * ctx)}
    return out


def memory(raw):
    out = {}
    for p in load_jsonl(os.path.join(raw, "ollama_ps.jsonl")):
        for mm in p["ps"].get("models", []):
            d = out.setdefault(p["block"].split("_", 1)[1], {"size_mb": set(), "size_vram_mb": set(), "ctx": set()})
            d["size_mb"].add(round(mm.get("size", 0) / 2 ** 20))
            d["size_vram_mb"].add(round(mm.get("size_vram", 0) / 2 ** 20))
            d["ctx"].add(mm.get("context_length"))
    return {k: {kk: sorted(vv) for kk, vv in v.items()} for k, v in out.items()}


def gpu_by_block(raw, blocks, done_blocks):
    import datetime as dt
    p = os.path.join(raw, "gpu_samples.csv")
    if not os.path.exists(p):
        return {}
    samples = []
    with open(p, encoding="utf-8", errors="replace") as f:
        for ln in f:
            parts = [x.strip() for x in ln.split(",")]
            if len(parts) < 9 or parts[0].startswith("timestamp"):
                continue
            try:
                samples.append({"ts": dt.datetime.strptime(parts[0], "%Y/%m/%d %H:%M:%S.%f"), "temp": float(parts[1]),
                                "sm": float(parts[2].split()[0]), "power": float(parts[4].split()[0]), "mem": float(parts[5].split()[0]),
                                "util": float(parts[6].split()[0]), "reasons": int(parts[7], 16)})
            except (ValueError, IndexError):
                continue
    out = {}
    for b in blocks:
        d = done_blocks.get(b["name"])
        if not d or d[0] != b["run_id"] or d[2] != b["ts_start"] or "ts_end" not in b:
            continue
        t0 = dt.datetime.fromisoformat(b["ts_start"]).replace(tzinfo=None)
        t1 = dt.datetime.fromisoformat(b["ts_end"]).replace(tzinfo=None)
        S = [s for s in samples if t0 <= s["ts"] <= t1]
        busy = [s for s in S if s["util"] >= 50]
        if not S:
            continue
        gaps = [(S[i + 1]["ts"] - S[i]["ts"]).total_seconds() for i in range(len(S) - 1)]
        out[b["name"]] = {"n_samples": len(S), "max_sample_gap_s": round(max(gaps), 1) if gaps else None,
                          "temp_max": max(s["temp"] for s in S), "temp_mean_busy": round(statistics.mean([s["temp"] for s in busy]), 1) if busy else None,
                          "sm_mhz_median_busy": statistics.median([s["sm"] for s in busy]) if busy else None,
                          "sm_mhz_min_busy": min([s["sm"] for s in busy]) if busy else None,
                          "vram_used_max_mb": max(s["mem"] for s in S),
                          "power_max_w": max([s["power"] for s in S if s["power"] < 1000] or [None]),   # ตัดค่าอ่านผิด (เช่น 215063 W)
                          "thermal_flag_samples": sum(1 for s in S if s["reasons"] & (0x8 | 0x20 | 0x40)),
                          "powercap_flag_samples_busy": sum(1 for s in busy if s["reasons"] & 0x4), "n_busy": len(busy),
                          "duration_min": round((t1 - t0).total_seconds() / 60, 1)}
    return out


def write_transcript(der, msg_rows, an_rows):
    with open(os.path.join(der, "transcript.md"), "w", encoding="utf-8") as f:
        f.write("# Transcript ดิบ (main phase ทุกรายการ)\n\nแชต: rep_key | เวลา (วิ) | source | rejected | เมนู | คำตอบ\n\n")
        for r in sorted(msg_rows, key=lambda x: (x["case"], x["cond"], x["round"])):
            f.write(f"- `{r['rep_key']}` | {r['t_client_s']} | {r['source']} | {r['rejected'] or '-'} | {r['menus'] or '-'} | "
                    f"{r['reply'].replace('|', '/').replace(chr(10), ' ')}\n")
        f.write("\n\nวิเคราะห์: rep_key | เวลาจนเสร็จ (วิ) | source | rejected | หมู่ที่ขาด | คำแนะนำ\n\n")
        for r in sorted(an_rows, key=lambda x: (x["case"], x["cond"], x["round"])):
            f.write(f"- `{r['rep_key']}` | {r['t_done_s']} | {r['source']} | {r['rejected'] or '-'} | {r['missing'] or '-'} | "
                    f"{r['advice'].replace('|', '/').replace(chr(10), ' ')}\n")


def blind(msg_rows, an_rows):
    """20 รายการ (วิเคราะห์ 8 + แชต 12) เทียบ C1 กับ C2 (ค่าเท่ากัน) — เลือกรอบที่ทั้งสองฝั่ง source=llm ถ้ามี;
    สลับตำแหน่ง A/B แบบสุ่ม (seed คงที่). แสดงข้อความที่ผู้ใช้เห็นจริง"""
    rng = random.Random(20261008)

    def pairs(rows, src_key):
        by = defaultdict(dict)
        for r in rows:
            if r["cond"] in ("C1", "C2"):
                by[r["case"]].setdefault(r["round"], {})[r["cond"]] = r
        return {cid: {rd: d for rd, d in v.items() if "C1" in d and "C2" in d} for cid, v in by.items()}

    chat = pairs([x for x in msg_rows if x["path"] != "offtopic" or True], "source")
    ana = pairs(an_rows, "source")
    ch_ids = sorted(c for c in chat if chat[c])
    an_ids = sorted(c for c in ana if ana[c])
    rng.shuffle(ch_ids)
    rng.shuffle(an_ids)
    picked = [("analysis", c) for c in sorted(an_ids[:8])] + [("chat", c) for c in sorted(ch_ids[:12])]
    rng.shuffle(picked)
    ev, key = [], []
    for i, (kind, cid) in enumerate(picked, 1):
        pool = ana[cid] if kind == "analysis" else chat[cid]
        both = [rd for rd, d in sorted(pool.items()) if d["C1"]["source"] == "llm" and d["C2"]["source"] == "llm"]
        rd = rng.choice(both) if both else rng.choice(sorted(pool))
        pair = [pool[rd]["C1"], pool[rd]["C2"]]
        if rng.random() < 0.5:
            pair.reverse()
        a, b = pair
        if kind == "analysis":
            q = f"[วิเคราะห์พฤติกรรมการกิน] {a['description']} | หมู่ที่ขาด: {a['missing'] or 'ไม่มี (ครบ)'}"
            at, bt, am, bm = a["advice"], b["advice"], "", ""
        else:
            q = a["message"]
            at, bt, am, bm = a["reply"], b["reply"], a["menus"], b["menus"]
        ev.append({"item": i, "ประเภท": "วิเคราะห์" if kind == "analysis" else "แชต", "คำขอ/บริบท": q,
                   "A_คำตอบ": at, "A_เมนู": am, "B_คำตอบ": bt, "B_เมนู": bm,
                   "A_ธรรมชาติ(1-5)": "", "A_ตรงที่ขอ(1-5)": "", "A_อยากใช้(1-5)": "",
                   "B_ธรรมชาติ(1-5)": "", "B_ตรงที่ขอ(1-5)": "", "B_อยากใช้(1-5)": "", "หมายเหตุ": ""})
        key.append({"item": i, "kind": kind, "case": cid, "round": rd, "A": a["cond"], "B": b["cond"],
                    "A_model": COND_LABEL[a["cond"]], "B_model": COND_LABEL[b["cond"]], "A_source": a["source"], "B_source": b["source"],
                    "A_rep_key": a["rep_key"], "B_rep_key": b["rep_key"]})
    for name, rows in (("blind_eval.csv", ev), ("blind_key.csv", key)):
        if rows:
            with open(os.path.join(HERE, name), "w", encoding="utf-8-sig", newline="") as f:
                w = csv.DictWriter(f, fieldnames=list(rows[0]))
                w.writeheader()
                w.writerows(rows)


if __name__ == "__main__":
    main()
