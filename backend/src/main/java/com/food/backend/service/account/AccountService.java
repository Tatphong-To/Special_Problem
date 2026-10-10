package com.food.backend.service.account;

import com.food.backend.api.account.dto.AccountResponse;
import com.food.backend.api.account.dto.ProfileFields;
import com.food.backend.service.allergy.AllergyService;
import com.food.backend.config.AccountProperties;
import com.food.backend.domain.user.User;
import com.food.backend.exception.DuplicateAccountException;
import com.food.backend.exception.FieldValidationException;
import com.food.backend.exception.InvalidCredentialsException;
import com.food.backend.repository.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * หน้า "บัญชีของฉัน": ดู/แก้ข้อมูลส่วนตัว (PATCH ไม่รับอีเมล), รูปโปรไฟล์.
 * เปลี่ยนอีเมล → {@link EmailChangeService} (ยืนยันรหัสผ่าน + OTP ที่อีเมลใหม่),
 * เปลี่ยนรหัสผ่าน → PasswordResetService (OTP ทางอีเมล).
 */
@Service
public class AccountService {

    private final UserRepository users;
    private final AvatarStorage avatars;
    private final AccountProperties props;
    private final TransactionTemplate tx;
    private final AllergyService allergies;
    private final com.fasterxml.jackson.databind.ObjectMapper json;
    private final jakarta.validation.Validator validator;
    private final com.food.backend.service.analysis.AnalysisRules rules;

    public AccountService(UserRepository users, AvatarStorage avatars, AccountProperties props,
                          TransactionTemplate tx, AllergyService allergies,
                          com.fasterxml.jackson.databind.ObjectMapper json, jakarta.validation.Validator validator,
                          com.food.backend.service.analysis.AnalysisRules rules) {
        this.rules = rules;
        this.json = json;
        this.validator = validator;
        this.users = users;
        this.avatars = avatars;
        this.props = props;
        this.tx = tx;
        this.allergies = allergies;
    }

    @Transactional(readOnly = true)
    public AccountResponse get(UUID userId) {
        return AccountResponse.of(load(userId), rules);
    }

    /** ช่องของ PATCH /api/users/me ตามลำดับฟอร์ม → ชนิดของค่า */
    private static final Map<String, Class<?>> PATCH_FIELDS = new java.util.LinkedHashMap<>();

    static {
        PATCH_FIELDS.put("username", String.class);
        PATCH_FIELDS.put("age", Integer.class);
        PATCH_FIELDS.put("gender", String.class);
        PATCH_FIELDS.put("weightKg", java.math.BigDecimal.class);
        PATCH_FIELDS.put("heightCm", java.math.BigDecimal.class);
    }

    /**
     * PATCH /api/users/me แบบ partial: ช่องที่ไม่มีใน body = คงค่าเดิม, null ชัดเจน = ล้าง (allergies null = ล้างเป็นว่าง).
     * ตรวจเฉพาะช่องที่ส่งมาด้วย annotation เดิมของ {@link ProfileFields} (ค่าเดิมใน DB ไม่ถูกตรวจซ้ำ)
     */
    @Transactional
    public AccountResponse updateProfile(UUID userId, com.fasterxml.jackson.databind.JsonNode body) {
        if (body == null || !body.isObject()) throw new FieldValidationException("body", "รูปแบบข้อมูลไม่ถูกต้อง");
        User user = load(userId);
        Map<String, Object> values = new java.util.LinkedHashMap<>();
        Map<String, String> errors = new java.util.LinkedHashMap<>();
        for (var f : PATCH_FIELDS.entrySet()) {
            if (!body.has(f.getKey())) continue;
            var node = body.get(f.getKey());
            Object v;
            try {
                v = node.isNull() ? null : json.convertValue(node, f.getValue());
            } catch (IllegalArgumentException e) {
                errors.put(f.getKey(), "รูปแบบข้อมูลไม่ถูกต้อง");
                continue;
            }
            if (v instanceof String str) v = "username".equals(f.getKey()) ? str.strip() : str.isBlank() ? null : str.strip();
            values.put(f.getKey(), v);
            String msg = firstViolation(f.getKey(), v);
            if (msg != null) errors.put(f.getKey(), msg);
        }
        ProfileFields.AllergiesInput allergiesIn = null;
        if (body.has("allergies")) {
            var node = body.get("allergies");
            try {
                allergiesIn = node.isNull() ? new ProfileFields.AllergiesInput(List.of(), List.of())
                        : json.convertValue(node, ProfileFields.AllergiesInput.class);
            } catch (IllegalArgumentException e) {
                errors.put("allergies", "รูปแบบข้อมูลไม่ถูกต้อง");
            }
        }
        if (!errors.isEmpty()) throw new FieldValidationException(errors);

        ProfileFields merged = new ProfileFields(
                values.containsKey("username") ? (String) values.get("username") : user.getUsername(),
                values.containsKey("age") ? (Integer) values.get("age") : user.getAge(),
                values.containsKey("gender") ? (String) values.get("gender") : user.getGender(),
                values.containsKey("weightKg") ? (java.math.BigDecimal) values.get("weightKg") : user.getWeightKg(),
                values.containsKey("heightCm") ? (java.math.BigDecimal) values.get("heightCm") : user.getHeightCm(),
                allergiesIn);
        applyProfile(user, merged);
        return AccountResponse.of(flush(user), rules);
    }

    /** ข้อความแรกของช่องนี้ตาม annotation ใน ProfileFields ("ต้องกรอก" ชนะ — แบบเดียวกับ @Valid handler) */
    private String firstViolation(String field, Object value) {
        var violations = validator.validateValue(ProfileFields.class, field, value);
        if (violations.isEmpty()) return null;
        return violations.stream()
                .sorted(java.util.Comparator.comparing(v -> v.getConstraintDescriptor().getAnnotation()
                        .annotationType().getSimpleName().equals("NotBlank") ? 0 : 1))
                .map(jakarta.validation.ConstraintViolation::getMessage).findFirst().orElse(null);
    }

    /** POST /me/avatar — ตรวจไฟล์ก่อน, อัปโหลดนอก transaction (network), แล้วบันทึก URL + public_id */
    public AccountResponse uploadAvatar(UUID userId, MultipartFile file) {
        byte[] bytes = validateAvatar(file);
        load(userId); // 401 ก่อนอัปโหลดถ้าบัญชีหายไปแล้ว
        AvatarStorage.StoredAvatar stored = avatars.upload(userId, bytes);
        String[] previous = new String[1];
        AccountResponse res = tx.execute(status -> {
            User user = load(userId);
            previous[0] = user.getAvatarPublicId();
            user.setAvatarUrl(stored.url());
            user.setAvatarPublicId(stored.publicId());
            return AccountResponse.of(users.saveAndFlush(user), rules);
        });
        if (previous[0] != null && !previous[0].equals(stored.publicId())) {
            avatars.delete(previous[0]);
        }
        return res;
    }

    /** DELETE /me/avatar — กลับไปใช้รูปเริ่มต้น (ลบใน Cloudinary แบบ best effort) */
    public AccountResponse deleteAvatar(UUID userId) {
        String[] previous = new String[1];
        AccountResponse res = tx.execute(status -> {
            User user = load(userId);
            previous[0] = user.getAvatarPublicId();
            user.setAvatarUrl(null);
            user.setAvatarPublicId(null);
            return AccountResponse.of(users.saveAndFlush(user), rules);
        });
        avatars.delete(previous[0]);
        return res;
    }

    // ---------- helpers ----------

    private void applyProfile(User user, ProfileFields f) {
        if (!f.username().equals(user.getUsername())
                && users.existsByUsernameIgnoreCaseAndIdNot(f.username(), user.getId())) {
            throw new DuplicateAccountException(Map.of("username", DuplicateAccountException.USERNAME_TAKEN));
        }
        user.setUsername(f.username());
        user.setAge(f.age());
        user.setGender(f.gender());
        user.setWeightKg(f.weightKg());
        user.setHeightCm(f.heightCm());
        if (f.allergies() != null) {
            user.setAllergies(allergies.validate(f.allergies().keys(), f.allergies().custom()).toJson());
        }
    }

    /** flush ทันที: แก้ชื่อ/อีเมลพร้อมกับอีกบัญชีจะชน unique index ตรงนี้ → 409 แทน 500 */
    private User flush(User user) {
        try {
            return users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            String msg = String.valueOf(e.getMostSpecificCause().getMessage());
            throw new DuplicateAccountException(msg.contains("email")
                    ? Map.of("email", DuplicateAccountException.EMAIL_TAKEN)
                    : Map.of("username", DuplicateAccountException.USERNAME_TAKEN));
        }
    }

    private byte[] validateAvatar(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new FieldValidationException("avatar", "กรุณาเลือกไฟล์รูป");
        }
        if (file.getSize() > props.avatarMaxBytes()) {
            throw new FieldValidationException("avatar", AVATAR_TOO_LARGE);
        }
        String declared = AvatarImage.normalizeType(file.getContentType());
        if (!AvatarImage.ALLOWED_TYPES.contains(declared)) {
            throw new FieldValidationException("avatar", AVATAR_BAD_TYPE);
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new FieldValidationException("avatar", "อ่านไฟล์ไม่สำเร็จ กรุณาลองใหม่");
        }
        // ไฟล์จริงต้องเป็นชนิดเดียวกับที่ประกาศ (กัน .exe เปลี่ยนชื่อเป็น .png)
        if (!AvatarImage.detect(bytes).map(declared::equals).orElse(false)) {
            throw new FieldValidationException("avatar", AVATAR_BAD_TYPE);
        }
        return bytes;
    }

    public static final String AVATAR_TOO_LARGE = "ไฟล์รูปต้องมีขนาดไม่เกิน 5MB";
    public static final String AVATAR_BAD_TYPE = "รองรับเฉพาะไฟล์รูป JPEG, PNG หรือ WebP";

    private User load(UUID userId) {
        return users.findById(userId).orElseThrow(InvalidCredentialsException::new);
    }
}
