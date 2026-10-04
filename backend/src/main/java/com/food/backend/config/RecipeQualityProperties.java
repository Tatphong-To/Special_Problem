package com.food.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;

/**
 * `app.recipe-quality.*` — เมนูที่ข้อมูล "น่าจะไม่ตรง" กับชื่อ (ผลตรวจ scraper/data/audit/recipe_data_audit.csv).
 *
 * @param excludeSuspects ซ่อนเมนูในรายการออกจากการสุ่มและรูปแบนเนอร์ (หน้า /menu/:id ยังเปิดได้ตามปกติ)
 * @param suspectIdsFile  ไฟล์รายการ menu_id บรรทัดละ 1 id (# = comment)
 */
@ConfigurationProperties(prefix = "app.recipe-quality")
public record RecipeQualityProperties(boolean excludeSuspects, Resource suspectIdsFile) {
}
