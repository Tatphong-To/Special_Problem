package com.food.backend.domain.recipe;

import com.fasterxml.jackson.databind.JsonNode;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.Type;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * ตาราง `recipe` — เมนู/สูตรที่ scrape มา (Flyway V1). ขั้นตอนแยกอยู่ `recipe_step` (V3).
 * backend อ่านอย่างเดียว ({@link Immutable} — ไม่มีการเขียนกลับ): โหลดแล้ว {@link RecipeOverrideListener} ใส่ tag / รูป / เครดิต
 * ที่แอดมินทับ (recipe_override, V20) — ค่าต้นทางที่ scrape มาอ่านด้วย SQL ตรงในหน้าแอดมินเท่านั้น
 */
@Entity
@Immutable
@EntityListeners(RecipeOverrideListener.class)
@Table(name = "recipe")
@Getter
@Setter
@NoArgsConstructor
public class Recipe {

    @Id
    @GeneratedValue
    @Column(name = "menu_id", columnDefinition = "uuid", updatable = false, nullable = false)
    private UUID menuId;

    @Column(name = "menu_name", nullable = false, length = 255)
    private String menuName;

    @Type(JsonType.class)
    @Column(name = "tags", columnDefinition = "jsonb")
    private JsonNode tags;

    @Column(columnDefinition = "text")
    private String description;

    @Column(name = "image_url", length = 500)
    private String imageUrl;

    /** รูปของเราบน Cloudinary (V18) — null = ยังไม่มีรูป; เขียนโดยสคริปต์ recipe_images เท่านั้น */
    @Column(name = "cdn_image_url", length = 500)
    private String cdnImageUrl;

    /** เครดิตรูป {"site", "photographer", "url"} (V18) */
    @Type(JsonType.class)
    @Column(name = "image_credit", columnDefinition = "jsonb")
    private JsonNode imageCredit;

    private Integer servings;

    @Column(columnDefinition = "text")
    private String instructions;

    @Column(name = "prep_time_minutes")
    private Integer prepTimeMinutes;

    @Column(name = "cook_time_minutes")
    private Integer cookTimeMinutes;

    @Column(length = 30)
    private String state; // published, draft, removed

    @Column(length = 30)
    private String quality; // ผลตรวจ data quality

    @Column(name = "recipe_type", length = 50)
    private String recipeType;

    @Column(name = "published_at")
    private OffsetDateTime publishedAt;

    @Column(length = 100)
    private String source;

    @Column(name = "source_url", length = 500)
    private String sourceUrl;

    @Column(name = "scraped_at")
    private OffsetDateTime scrapedAt;

    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private OffsetDateTime createdAt;
}
