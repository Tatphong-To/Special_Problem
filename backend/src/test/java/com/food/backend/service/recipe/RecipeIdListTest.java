package com.food.backend.service.recipe;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** แยกหัวกลุ่ม / ประเภทท้ายบรรทัดของ non-meal-recipes.txt ด้วยสตริง (ไม่ใช้ regex — กัน backtracking) */
class RecipeIdListTest {

    @Test
    void sectionHeader() {
        assertThat(RecipeIdList.section("# --- ค็อกเทล (14)")).isEqualTo("ค็อกเทล");
        assertThat(RecipeIdList.section("  #---ของหวาน(122)  ")).isEqualTo("ของหวาน");
        assertThat(RecipeIdList.section("# --- ขนม ขบเคี้ยว (8)")).isEqualTo("ขนม ขบเคี้ยว");
        assertThat(RecipeIdList.section("# --- ไม่มีจำนวน")).isNull();
        assertThat(RecipeIdList.section("# --- (5)")).isNull();
        assertThat(RecipeIdList.section("# --- ของหวาน (x)")).isNull();
        assertThat(RecipeIdList.section("# เมนูที่ไม่ใช่มื้ออาหาร")).isNull();
        assertThat(RecipeIdList.section("00bb6468-d296-4857-98b8-252bfd7ec200  # ค็อกเทล — ไมตาอิ")).isNull();
    }

    @Test
    void inlineCategory() {
        assertThat(RecipeIdList.inlineCategory("00bb6468-d296-4857-98b8-252bfd7ec200  # ค็อกเทล — วิธีทำ ไมตาอิ")).isEqualTo("ค็อกเทล");
        assertThat(RecipeIdList.inlineCategory("id # ของหวาน—ขนมชั้น")).isEqualTo("ของหวาน");
        assertThat(RecipeIdList.inlineCategory("id # ไม่มีขีด")).isNull();
        assertThat(RecipeIdList.inlineCategory("id")).isNull();
        assertThat(RecipeIdList.inlineCategory("id #  — ชื่อ")).isNull();
    }
}
