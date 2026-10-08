"""ตัวรันการเปรียบเทียบโมเดล (qwen2.5:7b vs qwen3.5:9b) ผ่าน backend จริง บนเซิร์ฟเวอร์ทดสอบแยก (8082)
— ไม่แตะ backend 8080 / frontend 4200 / config ของ Ollama

ลำดับ (อนุมัติ 2026-10-08): C1 กับ C2 ครบ 5 รอบก่อน (สลับ C1→C2 / C2→C1 ทุกรอบ) → C2b 5 รอบ → C3a 2 รอบ → C3b 1 รอบ
  C1/C2/C2b = ชุดเต็ม (แชต 40 + ขอเมนูอื่น 4 + real_usage 20 + วิเคราะห์ 16); C3a/C3b = c3_subset.json

ต่อบล็อก (1 เงื่อนไข × 1 รอบ):
  เปิด backend 8082 (jar จาก worktree ที่ HEAD) → ตั้งเงื่อนไขที่ proxy → สร้างบัญชีทดสอบใหม่
  → [ถอดโมเดล → cold แชตมื้อเดียว] [ถอดโมเดล → cold แชตหลายมื้อ] [ถอดโมเดล → cold วิเคราะห์] → warm-up 2 ข้อความ
  → แชต → ขอเมนูอื่น → real_usage → วิเคราะห์ → ปิด backend → ตรวจ event log ว่าเครื่องเข้า standby ระหว่างบล็อกไหม
     (เข้า → บล็อกนั้นไม่ใช้ และรันซ้ำ 1 ครั้งอัตโนมัติ)
ผลดิบเขียนลงไฟล์ทันทีทุกข้อความ: raw/results.jsonl, raw/llm_calls.jsonl (proxy), raw/blocks.jsonl, raw/ollama_ps.jsonl,
raw/gpu_samples.csv, raw/env/*.json, raw/backend/*.log

ใช้:  CMP_BACKEND_DIR=<worktree>/backend python compare/run.py --pilot   (นำร่อง → compare/raw/pilot/)
      CMP_BACKEND_DIR=<worktree>/backend python compare/run.py           (รันจริง)
      ... --from-block r3_C1                                               (ต่อจากบล็อกนี้ ถ้าสะดุด)
"""
import argparse, ctypes, datetime, json, os, platform, random, socket, subprocess, sys, time
import requests

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import test_cleanup  # noqa: E402

sys.stdout.reconfigure(encoding="utf-8")
API = "http://localhost:8082"
PROXY = "http://127.0.0.1:11502"
OLLAMA = "http://127.0.0.1:11434"
JAVA = r"C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot\bin\java.exe"
BACKEND_DIR = os.environ.get("CMP_BACKEND_DIR")   # worktree/backend ที่ build jar แล้ว (มี .env)


def _test_password():
    """รหัสผ่านบัญชีทดสอบ สุ่มใหม่ทุกครั้งที่รัน (CMP_TEST_PASSWORD ใช้แทนได้) — ตามกฎ CredentialRules:
    9 ตัวพอดี = a-z 1 ตัว, A-Z 1 ตัว, อักขระพิเศษ 1 ตัว, ตัวเลข 6 ตัว"""
    import secrets, string
    if os.environ.get("CMP_TEST_PASSWORD"):
        return os.environ["CMP_TEST_PASSWORD"]
    chars = [secrets.choice(string.ascii_lowercase), secrets.choice(string.ascii_uppercase), secrets.choice("!@#$%^&*")]
    chars += [secrets.choice(string.digits) for _ in range(6)]
    secrets.SystemRandom().shuffle(chars)
    return "".join(chars)


PW = _test_password()
MODELS = ["qwen2.5:7b", "qwen3.5:9b"]
EXPECTED_MODEL = {"C1": "qwen2.5:7b", "C2": "qwen3.5:9b", "C2b": "qwen3.5:9b", "C3a": "qwen3.5:9b", "C3b": "qwen3.5:9b"}
TIMEOUT = {"C1": "45s", "C2": "45s", "C2b": "45s", "C3a": "45s", "C3b": "300s"}   # 45s = ค่าระบบจริง; C3b ขยายเฉพาะ 8082
PLAN = ([(r, c) for r in range(1, 6) for c in (["C1", "C2"] if r % 2 else ["C2", "C1"])]
        + [(r, "C2b") for r in range(1, 6)] + [(r, "C3a") for r in (1, 2)] + [(1, "C3b")])
SUBSET_CONDS = {"C3a", "C3b"}
PILOT = {"cases": ["M1", "F7", "O1"], "more": ["MO2"], "real_usage": ["R12"], "analysis": ["AN07"]}
ES_CONTINUOUS, ES_SYSTEM_REQUIRED, ES_DISPLAY_REQUIRED = 0x80000000, 0x00000001, 0x00000002


def now():
    return datetime.datetime.now().astimezone().isoformat(timespec="milliseconds")


class Out:
    def __init__(self, root):
        self.root = root
        os.makedirs(os.path.join(root, "backend"), exist_ok=True)
        os.makedirs(os.path.join(root, "env"), exist_ok=True)

    def path(self, *p):
        return os.path.join(self.root, *p)

    def append(self, name, rec):
        with open(self.path(name), "a", encoding="utf-8") as f:
            f.write(json.dumps(rec, ensure_ascii=False) + "\n")
            f.flush()
            os.fsync(f.fileno())


def sh(cmd):
    return subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace").stdout.strip()


def ps1(cmd):
    return sh(["powershell", "-NoProfile", "-Command", cmd])


def snapshot_env(out, label):
    env = {"ts": now(), "os": ps1("(Get-CimInstance Win32_OperatingSystem | Select Caption,Version,BuildNumber | ConvertTo-Json)"),
           "platform": platform.platform(),
           "cpu": ps1("(Get-CimInstance Win32_Processor | Select Name,NumberOfCores,NumberOfLogicalProcessors,MaxClockSpeed | ConvertTo-Json)"),
           "ram_total_gb": ps1("[math]::Round((Get-CimInstance Win32_ComputerSystem).TotalPhysicalMemory/1GB,2)"),
           "gpu": sh(["nvidia-smi", "--query-gpu=name,driver_version,memory.total,power.limit,clocks.max.sm", "--format=csv"]),
           "power_scheme": sh(["powercfg", "/getactivescheme"]),
           "battery": ps1("(Get-CimInstance Win32_Battery | Select BatteryStatus,EstimatedChargeRemaining | ConvertTo-Json)"),
           "ollama_version": requests.get(OLLAMA + "/api/version", timeout=10).json(),
           "ollama_user_env": ps1("[Environment]::GetEnvironmentVariables('User').GetEnumerator() | ? { $_.Key -like 'OLLAMA*' } | % { $_.Key + '=' + $_.Value }"),
           "ollama_machine_env": ps1("[Environment]::GetEnvironmentVariables('Machine').GetEnumerator() | ? { $_.Key -like 'OLLAMA*' } | % { $_.Key + '=' + $_.Value }"),
           "ollama_tags": requests.get(OLLAMA + "/api/tags", timeout=10).json(),
           "java": subprocess.run([JAVA, "-version"], capture_output=True, text=True).stderr.strip(),
           "git_head": sh(["git", "-C", HERE, "rev-parse", "HEAD"]),
           "backend_dir": BACKEND_DIR, "backend_head": sh(["git", "-C", BACKEND_DIR, "rev-parse", "HEAD"]),
           "proxy_conds": requests.get(PROXY + "/__conds", timeout=10).json(),
           "timeouts": TIMEOUT, "plan": label, "python": sys.version}
    with open(out.path("env", "env.json"), "w", encoding="utf-8") as f:
        json.dump(env, f, ensure_ascii=False, indent=2)
    for m in MODELS:
        show = requests.post(OLLAMA + "/api/show", json={"model": m}, timeout=30).json()
        with open(out.path("env", f"show_{m.replace(':', '_')}.json"), "w", encoding="utf-8") as f:
            json.dump(show, f, ensure_ascii=False, indent=2)


def loaded_models():
    return [m["name"] for m in requests.get(OLLAMA + "/api/ps", timeout=10).json().get("models", [])]


def unload_all():
    """ถอดโมเดลออกจากหน่วยความจำ (API มาตรฐานของ Ollama keep_alive=0) — ไม่แก้ config"""
    for m in loaded_models():
        requests.post(OLLAMA + "/api/generate", json={"model": m, "keep_alive": 0}, timeout=60)
    t = time.time()
    while loaded_models():
        if time.time() - t > 90:
            raise RuntimeError(f"unload timeout: {loaded_models()}")
        time.sleep(0.5)


def port_open(port):
    with socket.socket() as s:
        s.settimeout(0.5)
        return s.connect_ex(("127.0.0.1", port)) == 0


def standby_events(t0, t1):
    """Kernel-Power 506 (เข้า Modern Standby) / 42 (sleep) ระหว่างบล็อก"""
    a = datetime.datetime.fromisoformat(t0).strftime("%Y-%m-%d %H:%M:%S")
    b = datetime.datetime.fromisoformat(t1).strftime("%Y-%m-%d %H:%M:%S")
    out = ps1(f"Get-WinEvent -FilterHashtable @{{LogName='System'; ProviderName='Microsoft-Windows-Kernel-Power'; Id=506,42; "
              f"StartTime=[datetime]'{a}'; EndTime=[datetime]'{b}'}} -ErrorAction SilentlyContinue | % {{ $_.TimeCreated.ToString('s') + ' ' + $_.Id }}")
    return [x for x in out.splitlines() if x.strip()]


class Backend:
    def __init__(self, out, name, timeout):
        self.log_path = out.path("backend", f"{name}.log")
        jar = os.path.join(BACKEND_DIR, "target", "backend-0.0.1-SNAPSHOT.jar")
        self.cmd = [JAVA, "-jar", jar, "--server.port=8082", f"--app.llm.base-url={PROXY}", "--app.llm.warmup-on-startup=false",
                    f"--app.llm.timeout={timeout}", "--app.llm.model=qwen3.5:9b", "--app.ai-recommend.user-daily-limit=100000",
                    "--app.analysis.daily-limit=1000", "--jwt.access-token-ttl=86400"]
        self.f = open(self.log_path, "w", encoding="utf-8")
        self.p = subprocess.Popen(self.cmd, cwd=BACKEND_DIR, stdout=self.f, stderr=subprocess.STDOUT)
        t = time.time()
        while True:
            if self.p.poll() is not None:
                raise RuntimeError(f"backend exited early, see {self.log_path}")
            with open(self.log_path, encoding="utf-8", errors="replace") as r:
                if "Started BackendApplication" in r.read():
                    break
            if time.time() - t > 180:
                raise RuntimeError("backend start timeout")
            time.sleep(0.5)

    def log_size(self):
        return os.path.getsize(self.log_path)

    def log_since(self, pos):
        with open(self.log_path, "rb") as r:
            r.seek(pos)
            return r.read().decode("utf-8", "replace")

    def stop(self):
        subprocess.run(["taskkill", "/PID", str(self.p.pid), "/T", "/F"], capture_output=True)
        self.p.wait(30)
        self.f.close()
        t = time.time()
        while port_open(8082) and time.time() - t < 30:
            time.sleep(0.5)


def proxy_set(**kw):
    requests.post(PROXY + "/__control", json=kw, timeout=10).raise_for_status()


def wait_inflight():
    t = time.time()
    while requests.get(PROXY + "/__inflight", timeout=10).json()["inflight"] > 0:
        if time.time() - t > 900:
            raise RuntimeError("proxy inflight never drained")
        time.sleep(0.3)


def calls_since(out, pos):
    p = out.path("llm_calls.jsonl")
    if not os.path.exists(p):
        return [], pos
    with open(p, "rb") as r:
        r.seek(pos)
        data = r.read()
    return [json.loads(x) for x in data.decode("utf-8").splitlines() if x.strip()], pos + len(data)


class Abort(Exception):
    pass


# เกณฑ์หยุดเมื่อ GPU ผิดปกติ (อ้างอิงนำร่อง: ช่วงทำงาน ~2,000 MHz, 55–69°C)
GPU_TEMP_MAX = 90          # °C
GPU_BUSY_MHZ_MIN = 1200    # มัธยฐานความถี่ช่วง util ≥ 50% ต่ำกว่านี้ = ผิดปกติ
GPU_THERMAL_FLAGS = 0x8 | 0x20 | 0x40   # HW slowdown / SW thermal / HW thermal


def gpu_check(out, t0, t1):
    """None = ปกติ; ข้อความ = เหตุผลที่ต้องหยุด"""
    import statistics
    a = datetime.datetime.fromisoformat(t0).replace(tzinfo=None)
    b = datetime.datetime.fromisoformat(t1).replace(tzinfo=None)
    S = []
    try:
        for ln in open(out.path("gpu_samples.csv"), encoding="utf-8", errors="replace"):
            x = [v.strip() for v in ln.split(",")]
            if len(x) < 9 or x[0].startswith("timestamp"):
                continue
            try:
                ts = datetime.datetime.strptime(x[0], "%Y/%m/%d %H:%M:%S.%f")
                if a <= ts <= b:
                    S.append((float(x[1]), float(x[2].split()[0]), float(x[6].split()[0]), int(x[7], 16)))
            except (ValueError, IndexError):
                continue
    except OSError:
        return "gpu_samples.csv อ่านไม่ได้"
    if not S:
        return "ไม่มีตัวอย่าง GPU ในบล็อก"
    if max(t for t, *_ in S) >= GPU_TEMP_MAX:
        return f"อุณหภูมิ GPU สูงสุด {max(t for t, *_ in S)}°C"
    if any(r & GPU_THERMAL_FLAGS for *_, r in S):
        return "GPU รายงาน thermal/HW slowdown"
    busy = [mhz for t, mhz, u, r in S if u >= 50]
    if len(busy) >= 5 and statistics.median(busy) < GPU_BUSY_MHZ_MIN:
        return f"ความถี่ GPU ช่วงทำงาน (มัธยฐาน) {statistics.median(busy)} MHz < {GPU_BUSY_MHZ_MIN}"
    return None


class Block:
    def __init__(self, out, run_id, cond, rnd, data, R, args, attempt):
        self.out, self.run_id, self.cond, self.rnd, self.data, self.args = out, run_id, cond, rnd, data, args
        self.name = f"r{rnd}_{cond}" if not args.pilot else f"pilot_{cond}"
        self.user = f"Cmp{R}{cond}{'p' if args.pilot else 'r' + str(rnd)}{'x' * attempt}"
        self.call_pos = os.path.getsize(out.path("llm_calls.jsonl")) if os.path.exists(out.path("llm_calls.jsonl")) else 0
        self.bad = self.n_main = 0
        self.parents = {}
        self.liked = []

    # ---------------- ตรวจความน่าเชื่อถือของแต่ละคำขอ LLM
    def check_calls(self, calls, phase):
        for c in calls:
            resp = c.get("response") or {}
            if c.get("status") == 200 and resp.get("model") and not resp["model"].startswith(EXPECTED_MODEL[self.cond]):
                raise Abort(f"model mismatch: {resp.get('model')} != {EXPECTED_MODEL[self.cond]}")
            if c["out_body"]["model"] != EXPECTED_MODEL[self.cond]:
                raise Abort("proxy did not rewrite model")
            if self.cond == "C2b" and c["out_body"].get("options") != {"temperature": 0.3, "num_predict": 400}:
                raise Abort(f"C2b options not system default: {c['out_body'].get('options')}")
            err = (c.get("response_text") or c.get("error") or "")
            if c.get("status") not in (200, None) and ("memory" in str(err).lower() or "oom" in str(err).lower()):
                raise Abort(f"Ollama memory error: {err[:200]}")
        if phase == "main" and calls:
            self.n_main += 1
            if any(c.get("status") != 200 or not ((c.get("response") or {}).get("message") or {}).get("content", "").strip()
                   for c in calls):
                self.bad += 1
            if self.cond in ("C1", "C2", "C2b") and self.n_main >= 10 and self.bad / self.n_main >= 0.8:
                raise Abort(f"{self.bad}/{self.n_main} messages with empty/error LLM calls in {self.cond}")

    def record(self, be, kind, phase, cid, msg, pos, t0, ts0, status, body, extra=None):
        wait_inflight()
        time.sleep(0.3)
        dt = time.perf_counter() - t0
        logtxt = be.log_since(pos)
        calls, self.call_pos = calls_since(self.out, self.call_pos)
        rep_key = f"{self.run_id}:{self.name}:{cid}"
        calls = [c for c in calls if c.get("rep_key") == rep_key]
        rec = {"run_id": self.run_id, "block": self.name, "cond": self.cond, "round": self.rnd, "kind": kind, "phase": phase,
               "case": cid, "rep_key": rep_key, "message": msg, "ts": ts0, "t_client_s": round(dt, 3), "http_status": status,
               "response": body, "log": [ln for ln in logtxt.splitlines()
                                         if any(k in ln for k in ("ai-chat mode=", "analysis ", "LLM advice", " WARN ", " ERROR "))],
               "call_ids": [c["call_id"] for c in calls]}
        if extra:
            rec.update(extra)
        self.out.append("results.jsonl", rec)
        src = (body.get("source") or body.get("adviceSource")) if isinstance(body, dict) else None
        names = [x.get("displayName") for x in body.get("recipes", [])] if isinstance(body, dict) else []
        print(f"  {cid:7s} {dt:6.1f}s http={status} src={src} calls={len(calls)} {names[:3]}", flush=True)
        self.check_calls(calls, phase)
        if status == 401:
            raise Abort("401 — token expired")
        return body

    # ---------------- แชต
    def chat(self, be, H, phase, cid, payload, kind):
        rep_key = f"{self.run_id}:{self.name}:{cid}"
        proxy_set(phase=phase, case=cid, rep_key=rep_key)
        pos = be.log_size()
        t0, ts0 = time.perf_counter(), now()
        try:
            r = requests.post(API + "/api/recommend/ai/chat", json=payload, headers=H, timeout=900)
            status, body = r.status_code, (r.json() if r.headers.get("content-type", "").startswith("application/json") else r.text)
        except requests.RequestException as e:
            status, body = 0, f"{type(e).__name__}: {e}"
        return self.record(be, kind, phase, cid, payload.get("message", ""), pos, t0, ts0, status, body,
                           {"request": {k: v for k, v in payload.items() if k != "conditionsToken"}})

    # ---------------- วิเคราะห์พฤติกรรมการกิน
    def analysis(self, be, H, phase, case):
        cid = case["id"]
        rep_key = f"{self.run_id}:{self.name}:{cid}"
        proxy_set(phase=phase, case=cid, rep_key=rep_key)
        for mid in self.liked:   # ล้างเมนูของกรณีก่อน (ผลวิเคราะห์ใช้เมนูที่ถูกใจในวันนั้น)
            requests.delete(f"{API}/api/recipes/{mid}/like", headers=H, timeout=30)
        self.liked = []
        for m in case["menus"]:
            r = requests.post(f"{API}/api/recipes/{m['id']}/like", headers=H, timeout=30)
            if r.status_code != 204:
                raise RuntimeError(f"like {m['id']} failed: {r.status_code} {r.text[:200]}")
            self.liked.append(m["id"])
        pos = be.log_size()
        t0, ts0 = time.perf_counter(), now()
        body_req = {"date": datetime.date.today().isoformat(), **case["person"], "answers": case["answers"]}
        r = requests.post(API + "/api/analyses", json=body_req, headers=H, timeout=60)
        if r.status_code not in (200, 201):
            return self.record(be, "analysis", phase, cid, "", pos, t0, ts0, r.status_code, r.text, {"request": body_req})
        aid = r.json()["id"]
        polls, st = 0, None
        while True:
            st = requests.get(f"{API}/api/analyses/{aid}/status", headers=H, timeout=30).json()
            polls += 1
            if st["status"] in ("DONE", "FAILED"):
                break
            if time.perf_counter() - t0 > 900:
                break
            time.sleep(0.2)
        t_done = time.perf_counter() - t0
        res = requests.get(f"{API}/api/analyses/{aid}", headers=H, timeout=30)
        body = res.json() if res.status_code == 200 else res.text
        return self.record(be, "analysis", phase, cid, "", pos, t0, ts0, res.status_code, body,
                           {"request": body_req, "analysis_status": st, "polls": polls, "t_done_s": round(t_done, 3)})

    def run(self):
        out, data = self.out, self.data
        block = {"run_id": self.run_id, "cond": self.cond, "round": self.rnd, "name": self.name, "user_suffix": self.user[-4:],
                 "ts_start": now(), "free_ram_mb_start": ps1("[math]::Round((Get-CimInstance Win32_OperatingSystem).FreePhysicalMemory/1024)")}
        print(f"\n=== block {self.name} ({now()})", flush=True)
        be = Backend(out, self.name, TIMEOUT[self.cond])
        block["backend_cmd"] = be.cmd[2:]
        try:
            proxy_set(cond=self.cond, round=self.rnd, phase="setup", case=None, rep_key=None)
            res = requests.post(API + "/api/auth/register", json={"username": self.user, "email": f"{self.user.lower()}@example.com",
                                                                 "password": PW, "confirmPassword": PW}, timeout=30)
            if res.status_code not in (200, 201):
                raise RuntimeError(f"register {self.user} failed: {res.status_code}")
            H = {"Authorization": f"Bearer {res.json()['accessToken']}"}
            w = data["_doc"]["warmup"]
            # cold start แยกตามฟีเจอร์ (ถอดโมเดลก่อนทุกตัวอย่าง)
            unload_all()
            self.chat(be, H, "cold", "COLD-S", {"message": w["cold"], "history": [], "mode": "new"}, "chat")
            out.append("ollama_ps.jsonl", {"block": self.name, "ts": now(), "after": "cold", "ps": requests.get(OLLAMA + "/api/ps", timeout=10).json()})
            unload_all()
            self.chat(be, H, "cold", "COLD-M", {"message": w["cold_multi"], "history": [], "mode": "new"}, "chat")
            unload_all()
            self.analysis(be, H, "cold", data["analysis_cold"])
            for i, m in enumerate(w["warm"]):
                self.chat(be, H, "warmup", f"W{i + 1}", {"message": m, "history": [], "mode": "new"}, "chat")
            sel = data["select"]
            for c in data["cases"]:
                if c["id"] in sel["cases"]:
                    self.parents[c["id"]] = self.chat(be, H, "main", c["id"], {"message": c["message"], "history": [], "mode": "new"}, "chat")
            for c in data["more"]:
                if c["id"] not in sel["more"]:
                    continue
                p = self.parents.get(c["parent"])
                if not isinstance(p, dict) or not p.get("conditionsToken"):
                    out.append("results.jsonl", {"run_id": self.run_id, "block": self.name, "cond": self.cond, "round": self.rnd, "kind": "more",
                                                 "phase": "main", "case": c["id"], "skipped": "parent has no conditionsToken"})
                    continue
                payload = {"message": "", "history": [], "mode": "more", "conditionsToken": p["conditionsToken"]}
                if c["meal"]:
                    payload["meal"] = c["meal"]
                    payload["excludeIds"] = [x["id"] for x in p.get("recipes", [])]
                self.chat(be, H, "main", c["id"], payload, "more")
            for c in data["real_usage"]:
                if c["id"] in sel["real_usage"]:
                    self.chat(be, H, "main", c["id"], {"message": c["message"], "history": [], "mode": "new"}, "real_usage")
            for c in data["analysis"]:
                if c["id"] in sel["analysis"]:
                    self.analysis(be, H, "main", c)
            out.append("ollama_ps.jsonl", {"block": self.name, "ts": now(), "after": "end", "ps": requests.get(OLLAMA + "/api/ps", timeout=10).json()})
            block["completed"] = True
        finally:
            proxy_set(phase="idle", case=None, rep_key=None)
            be.stop()
            block["ts_end"] = now()
            block["free_ram_mb_end"] = ps1("[math]::Round((Get-CimInstance Win32_OperatingSystem).FreePhysicalMemory/1024)")
            block["standby_events"] = standby_events(block["ts_start"], block["ts_end"])
            out.append("blocks.jsonl", block)
        return block


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--pilot", action="store_true")
    ap.add_argument("--from-block", help="เริ่มจากบล็อกนี้ เช่น r3_C1")
    args = ap.parse_args()
    if not BACKEND_DIR:
        sys.exit("ต้องตั้ง CMP_BACKEND_DIR")
    if port_open(8082) or port_open(11502):
        sys.exit("พอร์ต 8082 หรือ 11502 ถูกใช้อยู่")
    root = os.path.join(HERE, "raw", "pilot") if args.pilot else os.path.join(HERE, "raw")
    out = Out(root)
    data = json.load(open(os.path.join(HERE, "cases.json"), encoding="utf-8"))
    sub = json.load(open(os.path.join(HERE, "c3_subset.json"), encoding="utf-8"))
    full = {k: [c["id"] for c in data[k]] for k in ("cases", "more", "real_usage", "analysis")}
    R = random.randint(1000, 9999)
    test_cleanup.track(R)
    run_id = f"{datetime.datetime.now():%Y%m%d-%H%M%S}-{R}"
    penv = dict(os.environ, CMP_CALL_LOG=os.path.relpath(out.path("llm_calls.jsonl"), os.path.join(HERE, "raw")))
    proxy = subprocess.Popen([sys.executable, os.path.join(HERE, "proxy.py")], env=penv,
                             stdout=open(out.path("proxy.out"), "a"), stderr=subprocess.STDOUT)
    gpu = subprocess.Popen(["nvidia-smi", "--query-gpu=timestamp,temperature.gpu,clocks.sm,clocks.max.sm,power.draw,memory.used,"
                            "utilization.gpu,clocks_event_reasons.active,pstate", "--format=csv", "-l", "2"],
                           stdout=open(out.path("gpu_samples.csv"), "a"), stderr=subprocess.DEVNULL)
    # กันเครื่องเข้า standby / ปิดจอ เฉพาะช่วงที่สคริปต์ทำงาน (ไม่แก้การตั้งค่า Windows; คืนค่าเองเมื่อจบ)
    ctypes.windll.kernel32.SetThreadExecutionState(ES_CONTINUOUS | ES_SYSTEM_REQUIRED | ES_DISPLAY_REQUIRED)
    try:
        t = time.time()
        while not port_open(11502):
            if time.time() - t > 15:
                raise RuntimeError("proxy did not start")
            time.sleep(0.2)
        plan = [(0, c) for c in ["C1", "C2b", "C3a"]] if args.pilot else PLAN
        if args.from_block:
            names = [f"r{r}_{c}" for r, c in plan]
            plan = plan[names.index(args.from_block):]
        snapshot_env(out, plan)
        out.append("runs.jsonl", {"run_id": run_id, "R": R, "ts": now(), "pilot": args.pilot, "plan": plan})
        print(f"run {run_id}: {len(plan)} blocks", flush=True)
        standby_streak = 0
        for rnd, cond in plan:
            data["select"] = PILOT if args.pilot else (sub if cond in SUBSET_CONDS else full)
            for attempt in range(3):
                b = Block(out, run_id, cond, rnd, data, R, args, attempt).run()
                why = gpu_check(out, b["ts_start"], b["ts_end"])
                if why:
                    raise Abort(f"GPU ผิดปกติในบล็อก {b['name']}: {why}")
                if not b["standby_events"]:
                    standby_streak = 0
                    break
                standby_streak += 1
                print(f"  !! standby during {b['name']}: {b['standby_events']} (ติดกัน {standby_streak})", flush=True)
                if standby_streak > 2:
                    raise Abort(f"เครื่องเข้า standby เกิน 2 ครั้งติดกัน (ล่าสุด {b['name']})")
        unload_all()   # จบ: กลับสู่สถานะเดิม (ไม่มีโมเดลค้างในหน่วยความจำ)
        print(f"\nDONE {now()}", flush=True)
    except Abort as e:
        out.append("runs.jsonl", {"run_id": run_id, "ts": now(), "aborted": str(e)})
        print(f"\nABORTED: {e}", flush=True)
        raise SystemExit(2)
    finally:
        ctypes.windll.kernel32.SetThreadExecutionState(ES_CONTINUOUS)
        gpu.terminate()
        proxy.terminate()
        try:
            proxy.wait(10)
        except subprocess.TimeoutExpired:
            proxy.kill()


if __name__ == "__main__":
    main()
