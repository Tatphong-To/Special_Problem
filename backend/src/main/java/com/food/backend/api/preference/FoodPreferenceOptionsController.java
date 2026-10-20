package com.food.backend.api.preference;

import com.food.backend.service.preference.FoodPreferenceService;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** ตัวเลือกของ pop-up ความชอบ (public — guest ก็เปิด pop-up) */
@RestController
@Tag(name = "Food preferences")
public class FoodPreferenceOptionsController {

    /** hidden = key ที่ไม่แสดงใน pop-up (เช่น sweet เมื่อซ่อนเมนูที่ไม่ใช่มื้ออาหาร) */
    public record FoodPreferenceOptions(List<String> hidden) {
    }

    private final FoodPreferenceService service;

    public FoodPreferenceOptionsController(FoodPreferenceService service) {
        this.service = service;
    }

    @GetMapping("/api/food-preferences/options")
    public FoodPreferenceOptions options() {
        return new FoodPreferenceOptions(service.hiddenKeys());
    }
}
