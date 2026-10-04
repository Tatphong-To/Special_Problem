package com.food.backend.service.preference;

import com.food.backend.domain.user.User;
import com.food.backend.exception.NotFoundException;
import com.food.backend.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * ค่าจาก pop-up "คุณชอบอาหารแบบไหน" ของผู้ใช้ที่ login (users.food_preferences).
 * แก้ค่านี้ไม่แตะประวัติ like (ดู PreferenceProfileService). guest ไม่มีการเก็บใดๆ.
 */
@Service
public class FoodPreferenceService {

    private final UserRepository users;

    public FoodPreferenceService(UserRepository users) {
        this.users = users;
    }

    /** null = ยังไม่เคยตั้ง */
    @Transactional(readOnly = true)
    public List<String> get(UUID userId) {
        return user(userId).getFoodPreferences();
    }

    /** keys ผ่าน validation แล้ว (รู้จัก, ไม่ซ้ำ, อย่างน้อย 1) */
    @Transactional
    public List<String> save(UUID userId, List<String> keys) {
        User user = user(userId);
        user.setFoodPreferences(List.copyOf(keys));
        return user.getFoodPreferences();
    }

    private User user(UUID userId) {
        return users.findById(userId).orElseThrow(() -> new NotFoundException("user"));
    }
}
