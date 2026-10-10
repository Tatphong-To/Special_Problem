"""แยกโควตาเทสต์: ทุกชุดที่ใช้การสุ่มแบบ guest เรียก reset() ตอนเริ่ม → ล้างโควตา GUEST/IP ของวันนี้ (เวลาไทย) ที่ชุดก่อนหน้าใช้
ไป (เช่น api_random ใช้เพดาน IP 10 ครั้ง/วันหมด) ไม่ต้องล้างด้วยมือและไม่ขึ้นกับลำดับการรัน. โควตา USER ไม่แตะ (ผู้ใช้เทสต์สร้างใหม่ทุกครั้ง)"""
import e2e_config
import subprocess


def reset():
    q = ("DELETE FROM random_spin_usage WHERE subject_type IN ('GUEST','IP') "
         "AND usage_date = (now() AT TIME ZONE 'Asia/Bangkok')::date")
    subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec", "-tAc", q],
                   capture_output=True, text=True, check=True)


def reset_ai_chat():
    """ล้างโควตาแชต AI ของ GUEST/IP ของวันนี้ (เพดาน IP 30 ครั้ง/วัน — รันชุดที่แชตแบบ guest หลายรอบแล้วชน)"""
    q = ("DELETE FROM ai_chat_usage WHERE subject_type IN ('GUEST','IP') "
         "AND usage_date = (now() AT TIME ZONE 'Asia/Bangkok')::date")
    subprocess.run(["docker", "exec", "-i", e2e_config.PG_CONTAINER, "psql", "-U", "mealrec_user", "-d", "mealrec", "-tAc", q],
                   capture_output=True, text=True, check=True)
