package com.food.backend.api.preference;

import com.food.backend.security.AuthPrincipal;
import com.food.backend.service.preference.FoodPreferenceService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** ความชอบจาก pop-up "คุณชอบอาหารแบบไหน" ของผู้ใช้ที่ login (ต้องมี JWT — ไม่มีได้ 401) */
@RestController
@RequestMapping("/api/users/me/food-preferences")
@Tag(name = "Food preferences", description = "ค่าความชอบจาก pop-up (spicy, sour, sweet, salty, clean, stir_fry, fried, soup_curry, noodle)")
public class FoodPreferenceController {

    /** preferences = null → ยังไม่เคยตั้ง (frontend เปิด pop-up) */
    public record FoodPreferencesResponse(List<String> preferences) {
    }

    public record FoodPreferencesRequest(@ValidFoodPreferences List<String> preferences) {
    }

    private final FoodPreferenceService service;

    public FoodPreferenceController(FoodPreferenceService service) {
        this.service = service;
    }

    @GetMapping
    public FoodPreferencesResponse get(@AuthenticationPrincipal AuthPrincipal principal) {
        return new FoodPreferencesResponse(service.get(principal.userId()));
    }

    @PutMapping
    public FoodPreferencesResponse put(@AuthenticationPrincipal AuthPrincipal principal,
                                       @Valid @RequestBody FoodPreferencesRequest request) {
        return new FoodPreferencesResponse(service.save(principal.userId(), request.preferences()));
    }
}
