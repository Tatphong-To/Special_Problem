import e2e_config
import quota_reset; quota_reset.reset()  # แยกโควตา guest/IP ของแต่ละชุดเทสต์
import os, random, requests
from playwright.sync_api import sync_playwright
import stub_images  # noqa: F401 — รูป aroifin ช้า
BASE = e2e_config.BASE; API = e2e_config.API; PW = e2e_config.PW; R=random.randint(1000,9999)
import test_cleanup; test_cleanup.track(R)   # ลบบัญชี/ข้อมูลของรอบนี้ตอนจบ แม้ล้มกลางทาง
U=f"G429{R}"; tok=requests.post(f"{API}/api/auth/register",json={"username":U,"email":f"{U.lower()}@example.com","password":PW,"confirmPassword":PW}).json()["accessToken"]
res=[]
def check(n,c,e=""): res.append(f"{'PASS' if c else 'FAIL'}  {n}  {e}")
with sync_playwright() as p:
    b=p.chromium.launch(); pg=b.new_context(viewport={"width":1440,"height":900}).new_page()
    pg.goto(f"{BASE}/home"); pg.click("text=เริ่มสุ่มเมนู"); pg.click(".fpd-card[data-key='fried']"); pg.click(".fpd-submit"); pg.click(".fpa-actions .fpd-submit")
    pg.wait_for_selector(".spin-btn:not([disabled])"); pg.click(".spin-btn"); pg.wait_for_selector(".like-btn:not([disabled])",timeout=15000)
    name=pg.inner_text(".result-title")
    pg.click(".respin-btn"); pg.wait_for_selector(".result-card .quota-out")
    q=pg.inner_text(".result-card .quota")
    check("guest 429 on สุ่มใหม่ → message + login invite, same menu","วันนี้ใช้โควตาสุ่มครบแล้ว" in q and "เพื่อรับสิทธิ์สุ่ม 5 ครั้งต่อวัน" in q and pg.inner_text(".result-title")==name)
    pg.click(".quota-login a"); pg.wait_for_function("location.pathname === '/login'")
    from login_helper import fill_login; fill_login(pg, U, PW)   # รอฟอร์มพร้อมก่อนเติม
    pg.wait_for_function("location.pathname === '/recommend/random'",timeout=8000)
    pg.wait_for_selector(".fpd-dialog"); pg.click(".fpd-card[data-key='clean']"); pg.click(".fpd-submit"); pg.click(".fpa-actions .fpd-submit")
    pg.wait_for_selector(".quota-left")
    check("login → back to random page with account quota 5","อีก 5 ครั้ง" in pg.inner_text(".quota"), pg.inner_text(".quota"))
    b.close()
print("\n".join(res))
