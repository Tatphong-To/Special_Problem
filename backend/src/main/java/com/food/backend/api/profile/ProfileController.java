package com.food.backend.api.profile;

import com.food.backend.api.profile.dto.ProfileResponse;
import com.food.backend.api.profile.dto.UpdateProfileRequest;
import com.food.backend.security.AuthPrincipal;
import com.food.backend.service.profile.ProfileService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/profile")
@Tag(name = "Profile", description = "โปรไฟล์ผู้ใช้ + BMI (ต้องใส่ JWT)")
public class ProfileController {

    private final ProfileService profileService;

    public ProfileController(ProfileService profileService) {
        this.profileService = profileService;
    }

    @GetMapping("/me")
    public ProfileResponse me(@AuthenticationPrincipal AuthPrincipal principal) {
        return profileService.get(principal.userId());
    }

    @PatchMapping("/me")
    public ProfileResponse update(@AuthenticationPrincipal AuthPrincipal principal,
                                  @Valid @RequestBody UpdateProfileRequest request) {
        return profileService.update(principal.userId(), request);
    }
}
