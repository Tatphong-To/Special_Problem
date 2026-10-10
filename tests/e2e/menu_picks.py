"""เมนูตัวอย่างสำหรับ ui_menu_ingredients / ui_menu_shop: "none" = ไม่มีวัตถุดิบไหนมีรูป+ลิงก์สินค้า, "all" = มีครบทุกตัว.
อ่านจาก shots/picks.json ถ้ามี; ไม่มีก็สุ่มเมนูจาก DB แล้วถาม API รายละเอียดเมนูจนเจออย่างละ 1 แล้วบันทึกไว้ (อ่านอย่างเดียว ไม่แก้ DB)."""
import json, os, subprocess
import requests
import e2e_config

PATH = os.path.join(e2e_config.OUT, "picks.json")


def _menu_ids(limit=400):
    out = subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec", "-tA"],
                         input=f"select menu_id from recipe_ingredient group by menu_id having count(*) >= 4 order by random() limit {limit}",
                         capture_output=True, text=True, encoding="utf-8")
    return [l.strip() for l in out.stdout.splitlines() if l.strip()]


def load():
    if os.path.exists(PATH):
        return json.load(open(PATH, encoding="utf-8"))
    picks = {"none": [], "all": []}
    for mid in _menu_ids():
        ings = requests.get(f"{e2e_config.API}/api/recipes/{mid}", timeout=20).json().get("ingredients", [])
        full = [bool(x.get("imageUrl")) and bool(x.get("linkUrl")) for x in ings]
        if ings and not any(full) and not picks["none"]:
            picks["none"].append([mid, len(ings)])
        elif ings and all(full) and not picks["all"]:
            picks["all"].append([mid, len(ings)])
        if picks["none"] and picks["all"]:
            break
    if not (picks["none"] and picks["all"]):
        raise RuntimeError("หาเมนูตัวอย่าง none/all ไม่ครบ: " + json.dumps(picks))
    json.dump(picks, open(PATH, "w", encoding="utf-8"))
    return picks
