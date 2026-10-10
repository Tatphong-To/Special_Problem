package com.food.backend.service.profile;

import com.food.backend.api.account.dto.AccountResponse;
import com.food.backend.api.profile.dto.ProfileResponse;
import com.food.backend.api.profile.dto.UpdateProfileRequest;
import com.food.backend.domain.user.User;
import com.food.backend.exception.InvalidCredentialsException;
import com.food.backend.repository.UserRepository;
import com.food.backend.service.analysis.AnalysisRules;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** อ่าน/แก้ profile ของผู้ใช้ที่ล็อกอินอยู่ (ตาราง users) + คำนวณ BMI สดด้วย AnalysisRules.bmi (ที่เดียวทั้งระบบ). */
@Service
public class ProfileService {

    private final UserRepository users;
    private final AnalysisRules rules;

    public ProfileService(UserRepository users, AnalysisRules rules) {
        this.users = users;
        this.rules = rules;
    }

    @Transactional(readOnly = true)
    public ProfileResponse get(UUID userId) {
        return toResponse(load(userId));
    }

    @Transactional
    public ProfileResponse update(UUID userId, UpdateProfileRequest req) {
        User user = load(userId);
        if (req.displayName() != null) user.setDisplayName(blankToNull(req.displayName()));
        if (req.age() != null) user.setAge(req.age());
        if (req.gender() != null) user.setGender(blankToNull(req.gender()));
        if (req.activityLevel() != null) user.setActivityLevel(blankToNull(req.activityLevel()));
        if (req.dietGoal() != null) user.setDietGoal(blankToNull(req.dietGoal()));
        if (req.dietType() != null) user.setDietType(blankToNull(req.dietType()));
        if (req.allergies() != null) user.setAllergies(req.allergies());
        if (req.heightCm() != null) user.setHeightCm(req.heightCm());
        if (req.weightKg() != null) user.setWeightKg(req.weightKg());
        return toResponse(user);
    }

    private User load(UUID userId) {
        return users.findById(userId).orElseThrow(InvalidCredentialsException::new);
    }

    private ProfileResponse toResponse(User u) {
        return new ProfileResponse(
                u.getEmail(), u.getDisplayName(), u.getAge(), u.getGender(),
                u.getActivityLevel(), u.getDietGoal(), u.getDietType(), u.getAllergies(),
                u.getHeightCm(), u.getWeightKg(),
                bmi(u)
        );
    }

    private AccountResponse.Bmi bmi(User u) {
        AnalysisRules.Bmi b = rules.bmiOrNull(u.getWeightKg(), u.getHeightCm());
        return b == null ? null : new AccountResponse.Bmi(b.value(), b.category(), b.tone());
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }
}
