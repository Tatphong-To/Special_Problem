package com.food.backend.service.preference;

import com.food.backend.domain.user.User;
import com.food.backend.exception.NotFoundException;
import com.food.backend.repository.UserRepository;
import com.food.backend.service.recipe.RecommendableRecipes;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * ค่าจาก pop-up "คุณชอบอาหารแบบไหน" ของผู้ใช้ที่ login (users.food_preferences).
 * แก้ค่านี้ไม่แตะประวัติ like (ดู PreferenceProfileService). guest ไม่มีการเก็บใดๆ.
 */
@Service
public class FoodPreferenceService {

    private final UserRepository users;
    private final RecommendableRecipes recommendable;

    public FoodPreferenceService(UserRepository users, RecommendableRecipes recommendable) {
        this.users = users;
        this.recommendable = recommendable;
    }

    /** ตัวเลือกที่ไม่แสดงใน pop-up (app.non-meal.hidden-preferences เมื่อเปิด) */
    public List<String> hiddenKeys() {
        return recommendable.hiddenPreferences();
    }

    /** null = ยังไม่เคยตั้ง */
    @Transactional(readOnly = true)
    public List<String> get(UUID userId) {
        return user(userId).getFoodPreferences();
    }

    /**
     * keys ผ่าน validation แล้ว (รู้จัก, ไม่ซ้ำ, อย่างน้อย 1). ตัวเลือกที่ซ่อนอยู่ซึ่งผู้ใช้เคยบันทึกไว้ถูกเก็บต่อ
     * (pop-up ไม่แสดงจึงส่งมาไม่ได้) — ไม่มีผลต่อการแนะนำจนกว่าจะปิด app.non-meal.exclude
     */
    @Transactional
    public List<String> save(UUID userId, List<String> keys) {
        User user = user(userId);
        List<String> out = new ArrayList<>(keys);
        List<String> before = user.getFoodPreferences();
        if (before != null) {
            hiddenKeys().stream().filter(before::contains).filter(k -> !out.contains(k)).forEach(out::add);
        }
        user.setFoodPreferences(List.copyOf(out));
        return user.getFoodPreferences();
    }

    private User user(UUID userId) {
        return users.findById(userId).orElseThrow(() -> new NotFoundException("user"));
    }
}
