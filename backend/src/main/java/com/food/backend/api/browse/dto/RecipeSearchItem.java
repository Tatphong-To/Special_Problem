package com.food.backend.api.browse.dto;

import java.util.List;
import java.util.UUID;

/** ผลค้นหาเมนูตามชื่อ (pop-up เพิ่มเมนูที่กิน): name = ชื่อสั้น, foodGroups = key หมู่อาหาร */
public record RecipeSearchItem(UUID id, String name, String menuName, String imageUrl, List<String> foodGroups) {
}
