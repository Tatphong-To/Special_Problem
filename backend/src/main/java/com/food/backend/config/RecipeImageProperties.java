package com.food.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * `app.recipe-images.*` — รูปเมนูที่แอดมินอัปโหลด (หน้า /admin/menus) ใช้กติกาเดียวกับสคริปต์ scraper.processing.load.recipe_images.
 *
 * @param folder        โฟลเดอร์บน Cloudinary (public_id = {folder}/recipe_{id})
 * @param maxBytes      ขนาดไฟล์สูงสุด (JPEG / PNG / WebP — ตรวจ magic bytes)
 * @param maxSide       ด้านยาวสูงสุดหลังครอป 1:1 (px)
 * @param quality       คุณภาพ WebP
 * @param manifestPath  recipe_images/manifest.csv (แถวของรูปที่อัปโหลด) — ไม่มีไฟล์ = ข้าม (log เตือน)
 */
@ConfigurationProperties(prefix = "app.recipe-images")
public record RecipeImageProperties(String folder, long maxBytes, int maxSide, int quality, String manifestPath) {
}
