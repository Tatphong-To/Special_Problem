"""เติมฟอร์ม login อย่างเสถียร: รอช่องพร้อม (visible + enabled) แล้วเติมและตรวจว่าค่ายังอยู่ (Angular init อาจล้างค่าที่เติมเร็วเกินไป)"""


def fill_login(page, username, password, timeout=8000):
    page.wait_for_selector("#login-username:visible:enabled", timeout=timeout)
    page.wait_for_selector("#login-password:visible:enabled", timeout=timeout)
    for _ in range(5):
        page.fill("#login-username", username)
        page.fill("#login-password", password)
        page.wait_for_timeout(150)
        if page.input_value("#login-username") == username and page.input_value("#login-password") == password:
            break
    page.click(".auth-submit")
