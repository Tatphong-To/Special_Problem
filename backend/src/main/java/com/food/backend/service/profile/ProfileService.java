package com.food.backend.service.profile;

import com.food.backend.api.profile.dto.BmiInfo;
import com.food.backend.api.profile.dto.ProfileResponse;
import com.food.backend.api.profile.dto.UpdateProfileRequest;
import com.food.backend.domain.user.User;
import com.food.backend.exception.InvalidCredentialsException;
import com.food.backend.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** อ่าน/แก้ profile ของผู้ใช้ที่ล็อกอินอยู่ (ตาราง users) + คำนวณ BMI สด. */
@Service
public class ProfileService {

    private final UserRepository users;

    public ProfileService(UserRepository users) {
        this.users = users;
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
                BmiInfo.from(u.getHeightCm(), u.getWeightKg())
        );
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }
}
