"""API tests (round 3): register+email, login, forgot 404/503/case, OTP rules. Never prints secrets.
usage: api_test3.py            -> full suite (backend started with high IP limit)
       api_test3.py iplimit    -> IP rate limit only (backend started with default 10/10min)"""
import e2e_config
import json, random, re, subprocess, sys, time
import requests

API = e2e_config.API + "/api/auth"
MAIL = e2e_config.MAIL + "/api/v1"
S = e2e_config.OUT
PW, NEW_PW = e2e_config.PW, e2e_config.NEW_PW
R = random.randint(1000, 9999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชี/ข้อมูลของรอบนี้ตอนจบ แม้ล้มกลางทาง
import stub_images  # noqa: F401  — ห้ามยิง aroifin.com (AGENTS.md)
results = []


def check(name, cond, extra=""):
    results.append(f"{'PASS' if cond else 'FAIL'}  {name}{('  ' + str(extra)) if extra != '' else ''}")


def sql(q):
    out = subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec",
                          "-tA", "-v", "ON_ERROR_STOP=1"], input=q, capture_output=True, text=True, encoding="utf-8")
    if out.returncode:
        raise RuntimeError(out.stderr)
    return out.stdout.strip()


def post(path, body):
    r = requests.post(f"{API}/{path}", json=body, timeout=30)
    try:
        return r.status_code, r.json(), r
    except ValueError:
        return r.status_code, {}, r


def fe(body):
    return sorted((body.get("fieldErrors") or {}).keys())


SEEN = set()


def latest_otp(email):
    for _ in range(40):
        msgs = requests.get(f"{MAIL}/search", params={"query": f'to:"{email}"'}, timeout=10).json().get("messages", [])
        new = [m for m in msgs if m["ID"] not in SEEN]
        if new:
            m = max(new, key=lambda m: m["Created"])
            SEEN.update(x["ID"] for x in msgs)
            text = requests.get(f"{MAIL}/message/{m['ID']}", timeout=10).json()["Text"]
            return re.search(r"(?<![0-9])([0-9]{6})(?![0-9])", text).group(1)
        time.sleep(0.25)
    return None


def otp_rows(email):
    return int(sql(f"select count(*) from password_reset_otp where email = lower('{email}')"))


def reg(u, e, pw=PW, cpw=None):
    return post("register", {"username": u, "email": e, "password": pw, "confirmPassword": cpw or pw, "rememberMe": False})


if len(sys.argv) > 1 and sys.argv[1] == "iplimit":
    codes = [post("forgot-password", {"email": f"iplimit{R}_{i}@example.com"})[0] for i in range(10)]
    c, b, r = post("forgot-password", {"email": f"iplimit{R}_x@example.com"})
    check("IP limit: 10 requests pass (404 unknown emails)", codes == [404] * 10, codes)
    check("IP limit: 11th → 429 IP_RATE_LIMITED + Retry-After", c == 429 and b.get("error") == "IP_RATE_LIMITED"
          and int(r.headers.get("Retry-After", 0)) > 0, f"{c} {b.get('error')} {b.get('message')}")
    print("\n".join(results)); print(f"\n{sum(x.startswith('PASS') for x in results)}/{len(results)} passed")
    sys.exit()

# ---------------- fixtures ----------------
h_old = e2e_config.bcrypt_hash("oldpassword")   # บัญชีเดิมที่รหัสผ่านไม่ตามกฎ 9 ตัว
h_valid = e2e_config.bcrypt_hash(PW)
emails = {k: f"{k}{R}@example.com" for k in ("old", "happy", "wrong", "expire", "cool", "limit", "smtp")}
rows = [("old", h_old)] + [(k, h_valid) for k in ("happy", "wrong", "expire", "cool", "limit", "smtp")]
sql("".join(f"INSERT INTO users(username,email,password_hash) VALUES ('fx{k}{R}','{emails[k]}','{h}');\n" for k, h in rows))
sql(f"INSERT INTO users(username,email,password_hash) VALUES ('noemail{R}', NULL, '{h_valid}');")

# ---------------- Register (+ email) ----------------
E = f"John{R}@Example.com"
c, b, _ = reg(f"John{R}", f"  {E} ")
check("register 201 + user.email lower-cased + no hash", c == 201 and b["user"]["email"] == E.lower()
      and "passwordHash" not in json.dumps(b), f"status={c} email={b.get('user', {}).get('email')}")
check("DB: email stored lower-case, BCrypt", sql(f"select email || '|' || left(password_hash,4) from users where username='John{R}'")
      == f"{E.lower()}|$2a$")
c, b, _ = reg(f"Other{R}", E.upper())
check("register duplicate EMAIL (different case) → 409 email", c == 409 and fe(b) == ["email"]
      and b["fieldErrors"]["email"] == "อีเมลนี้ถูกใช้แล้ว", b.get("fieldErrors"))
c, b, _ = reg(f"JOHN{R}", f"new{R}@example.com")
check("register duplicate USERNAME (different case) → 409 username", c == 409 and fe(b) == ["username"], b.get("fieldErrors"))
c, b, _ = reg(f"JOHN{R}", E.upper())
check("both duplicate → 409 on both fields", c == 409 and fe(b) == ["email", "username"], b.get("fieldErrors"))
c, b, _ = reg(f"Mia{R}", "   ")
check("register blank email → 400 email", c == 400 and fe(b) == ["email"] and b["fieldErrors"]["email"] == "กรุณากรอกอีเมล")
for bad in ["mia@example", "mia example.com", "mia@@example.com", "a" * 243 + "@example.com"]:
    c, b, _ = reg(f"Mia{R}", bad)
    check(f"register bad email {bad[:20]!r}… → 400 email", c == 400 and fe(b) == ["email"], (b.get("fieldErrors") or {}).get("email"))
c, b, _ = post("register", {"username": "  ", "email": "", "password": "", "confirmPassword": ""})
check("register blank → 400 on all 4 fields", c == 400 and fe(b) == ["confirmPassword", "email", "password", "username"])
c, b, _ = reg(f"Mia{R}", f"mia{R}@example.com", PW, e2e_config.other_password(PW))
check("register mismatch → 400 confirmPassword", c == 400 and fe(b) == ["confirmPassword"])
for pw, why in {"Ab1234!5": "8 chars", "Ab123!!56": "2 specials", "Ab1234 56": "space"}.items():
    c, b, _ = reg(f"Pw{R}{len(why)}", f"pw{R}{len(why)}@example.com", pw)
    check(f"password rejected: {why}", c == 400 and fe(b) == ["password"])
for u in ["john_01", "john 01", "จอห์น", "ab"]:
    c, b, _ = reg(u, f"u{R}{len(u)}@example.com")
    check(f"username {u!r} rejected", c == 400 and fe(b) == ["username"])

# ---------------- Login ----------------
c, b, _ = post("login", {"username": f"john{R}", "password": PW, "rememberMe": True})
check("login by username (case-insensitive)", c == 200)
c, b, _ = post("login", {"username": E.upper(), "password": PW})
check("login by email (case-insensitive)", c == 200)
c, b, _ = post("login", {"username": emails["old"], "password": "oldpassword"})
check("old user (email, non-9-rule password) logs in", c == 200)
c, b, _ = post("login", {"username": f"noemail{R}", "password": PW})
check("account WITHOUT email still logs in", c == 200 and b["user"]["email"] is None)
c, b, _ = post("login", {"username": f"John{R}", "password": "Wrong1!23"})
c3, b3, _ = post("login", {"username": f"Nobody{R}", "password": "Wrong1!23"})
check("wrong password / unknown user → same 401 message",
      c == c3 == 401 and b["message"] == b3["message"] == "username หรือรหัสผ่านไม่ถูกต้อง")

# ---------------- Forgot: 404 / case / SMTP ----------------
unknown = f"nobody{R}@example.com"
c, b, _ = post("forgot-password", {"email": unknown})
check("unknown email → 404 + error on email field", c == 404 and fe(b) == ["email"]
      and b["fieldErrors"]["email"] == "ไม่พบอีเมลนี้ในระบบ กรุณาตรวจสอบอีกครั้ง", b.get("message"))
check("unknown email → no OTP row created", otp_rows(unknown) == 0)
c, b, _ = post("forgot-password", {"email": unknown})
check("unknown email again → still 404 (no cooldown)", c == 404)
c, b, _ = post("forgot-password", {"email": "bad-email"})
check("bad email format → 400 email", c == 400 and fe(b) == ["email"])

c, b, _ = post("forgot-password", {"email": "  " + emails["happy"].upper() + " "})
check("known email with different case + spaces → 200", c == 200 and b.get("cooldownSeconds") == 60, b.get("message"))
otp = latest_otp(emails["happy"])
check("OTP mail delivered", otp is not None)

# SMTP down → 503, no row, no cooldown; then retry immediately → 200
subprocess.run(["docker", "stop", "kinrai-mailpit-test"], capture_output=True)
t0 = time.time(); c, b, _ = post("forgot-password", {"email": emails["smtp"]}); dt = time.time() - t0
check("SMTP down → 503 MAIL_DELIVERY_FAILED", c == 503 and b.get("error") == "MAIL_DELIVERY_FAILED"
      and b.get("message") == "ส่งอีเมลไม่สำเร็จ กรุณาลองใหม่ภายหลัง", f"{c} ({dt:.1f}s)")
check("SMTP down → OTP row rolled back", otp_rows(emails["smtp"]) == 0)
# README เปิด Mailpit ด้วย --rm → stop แล้ว container ถูกลบ, start ไม่ได้ → run ใหม่
if subprocess.run(["docker", "start", "kinrai-mailpit-test"], capture_output=True).returncode != 0:
    subprocess.run(["docker", "run", "-d", "--rm", "--name", "kinrai-mailpit-test", "-p", "1025:1025", "-p", "8025:8025",
                    "axllent/mailpit"], capture_output=True)
for _ in range(40):
    try:
        requests.get(f"{MAIL}/messages", timeout=2); break
    except Exception:
        time.sleep(0.25)
time.sleep(1)
c, b, _ = post("forgot-password", {"email": emails["smtp"]})
check("after SMTP recovers → retry immediately 200 (no cooldown)", c == 200, f"{c} {b.get('message')}")
check("server log names the SMTP cause", "PASSWORD_RESET OTP mail failed" in open(f"{S}/boot8082.log", encoding="utf-8", errors="ignore").read())

# ---------------- Forgot: happy path + existing rules ----------------
c, b, _ = post("verify-otp", {"email": emails["happy"], "otp": otp})
token = b.get("resetToken")
check("verify-otp correct → resetToken", c == 200 and token)
c, b, _ = post("verify-otp", {"email": emails["happy"], "otp": otp})
check("OTP reuse rejected", c == 400 and b["error"] == "OTP_NOT_FOUND")
c, b, _ = post("reset-password", {"resetToken": token, "newPassword": PW, "confirmPassword": PW})
check("new password = old → 400 newPassword", c == 400 and fe(b) == ["newPassword"])
c, b, _ = post("reset-password", {"resetToken": token, "newPassword": "Zz9876#54", "confirmPassword": "Zz9876#54"})
check("reset-password 200", c == 200 and b.get("message") == "เปลี่ยนรหัสผ่านสำเร็จ")
c, b, _ = post("reset-password", {"resetToken": token, "newPassword": "Yy1234@56", "confirmPassword": "Yy1234@56"})
check("reset token reuse rejected", c == 400 and b["error"] == "RESET_TOKEN_INVALID")
check("login with NEW password", post("login", {"username": f"fxhappy{R}", "password": "Zz9876#54"})[0] == 200)
check("login with OLD password fails", post("login", {"username": f"fxhappy{R}", "password": PW})[0] == 401)

post("forgot-password", {"email": emails["wrong"]}); real = latest_otp(emails["wrong"])
wrong = "000000" if real != "000000" else "111111"
bodies = [post("verify-otp", {"email": emails["wrong"], "otp": wrong})[1] for _ in range(5)]
errs = [x["error"] for x in bodies]
check("wrong OTP ×4 = OTP_INVALID, 5th = TOO_MANY", errs == ["OTP_INVALID"] * 4 + ["OTP_TOO_MANY_ATTEMPTS"], errs[-1])
check("5th wrong OTP message = 'ใส่รหัสผิดครบ 5 ครั้ง กรุณาขอรหัสใหม่'",
      bodies[-1].get("message") == "ใส่รหัสผิดครบ 5 ครั้ง กรุณาขอรหัสใหม่", bodies[-1].get("message"))
check("correct OTP after 5 wrong → rejected", post("verify-otp", {"email": emails["wrong"], "otp": real})[0] == 400)

post("forgot-password", {"email": emails["expire"]}); real = latest_otp(emails["expire"])
sql(f"update password_reset_otp set expires_at = now() - interval '1 second' where email='{emails['expire']}' and consumed_at is null")
c, b, _ = post("verify-otp", {"email": emails["expire"], "otp": real})
check("expired OTP rejected", c == 400 and b["error"] == "OTP_EXPIRED")

post("forgot-password", {"email": emails["cool"]}); first = latest_otp(emails["cool"])
c, b, r = post("forgot-password", {"email": emails["cool"]})
check("resend within 60s → 429 OTP_COOLDOWN + Retry-After", c == 429 and b.get("error") == "OTP_COOLDOWN"
      and 55 <= int(r.headers.get("Retry-After", 0)) <= 60, b.get("message"))
sql(f"update password_reset_otp set created_at = created_at - interval '61 seconds' where email='{emails['cool']}'")
c, b, _ = post("forgot-password", {"email": emails["cool"]}); second = latest_otp(emails["cool"])
check("after cooldown: OLD code invalid", c == 200 and first != second
      and post("verify-otp", {"email": emails["cool"], "otp": first})[0] == 400)
check("NEW code valid", post("verify-otp", {"email": emails["cool"], "otp": second})[0] == 200)

for _ in range(5):
    sql(f"update password_reset_otp set created_at = created_at - interval '61 seconds' where email='{emails['limit']}'")
    post("forgot-password", {"email": emails["limit"]})
sql(f"update password_reset_otp set created_at = created_at - interval '61 seconds' where email='{emails['limit']}'")
c, b, _ = post("forgot-password", {"email": emails["limit"]})
check("6th request within an hour → 429 OTP_HOURLY_LIMIT", c == 429 and b.get("error") == "OTP_HOURLY_LIMIT", b.get("message"))

log = open(f"{S}/boot8082.log", encoding="utf-8", errors="ignore").read()
leaks = [n for n, v in [("otp", otp), ("otp2", second), ("resetToken", token), ("pw", "Ab1234!5"), ("pw2", "Zz9876#5"),
                        ("pw3", "oldpassword")] if v and v in log]
check("no OTP / token / password in backend log", not leaks, f"found: {leaks}")

print("\n".join(results))
print(f"\n{sum(x.startswith('PASS') for x in results)}/{len(results)} passed; suffix={R}")
