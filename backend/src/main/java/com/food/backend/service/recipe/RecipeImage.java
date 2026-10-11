package com.food.backend.service.recipe;

/**
 * URL รูปเมนูที่ส่งให้ frontend — ใช้เฉพาะรูปของเราบน Cloudinary (recipe.cdn_image_url); ไม่มี → null
 * (หน้าเว็บแสดงภาพสำรอง, ไม่ใช้รูปจาก aroifin.com แล้ว). recipe.image_url เดิมยังใช้คัดเมนู (เช่น สุ่ม/แบนเนอร์) เหมือนเดิม.
 *
 * <p>ย่อตามขนาดที่แสดงจริงด้วย Cloudinary transformation + f_auto,q_auto (รูปต้นทางครอป 1:1 ด้านยาวไม่เกิน 1200px):
 * {@link #card} การ์ด/รายการ (แสดงไม่เกิน ~300px), {@link #detail} รูปหลักหน้ารายละเอียด/จานหน้าสุ่ม (~360–520px บนจอ 2x)
 */
public final class RecipeImage {

    static final String CARD = "c_limit,w_600,f_auto,q_auto";
    static final String DETAIL = "c_limit,w_1200,f_auto,q_auto";
    private static final String UPLOAD = "/image/upload/";

    private RecipeImage() {
    }

    public static String card(String cdnUrl) {
        return transform(cdnUrl, CARD);
    }

    public static String detail(String cdnUrl) {
        return transform(cdnUrl, DETAIL);
    }

    /** แทรก transformation หลัง /image/upload/ ของ URL Cloudinary; URL อื่นที่เป็น https ส่งตามเดิม; ไม่ปลอดภัย/ว่าง → null */
    static String transform(String cdnUrl, String transformation) {
        String url = RecipePresentation.safeHttpUrl(cdnUrl);
        if (url == null) return null;
        int at = url.indexOf(UPLOAD);
        if (!url.startsWith("https://res.cloudinary.com/") || at < 0) return url;
        return url.substring(0, at + UPLOAD.length()) + transformation + "/" + url.substring(at + UPLOAD.length());
    }
}
