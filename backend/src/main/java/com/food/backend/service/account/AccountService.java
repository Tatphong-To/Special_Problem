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

    public AccountService(UserRepository users, AvatarStorage avatars, AccountProperties props,
                          TransactionTemplate tx, AllergyService allergies) {
        this.users = users;
        this.avatars = avatars;
        this.props = props;
        this.tx = tx;
        this.allergies = allergies;
    }

    @Transactional(readOnly = true)
    public AccountResponse get(UUID userId) {
        return AccountResponse.of(load(userId));
    }

    /** PATCH /me — แทนค่าทุกช่อง (null = ล้าง) ยกเว้นอีเมล */
    @Transactional
    public AccountResponse updateProfile(UUID userId, ProfileFields fields) {
        User user = load(userId);
        applyProfile(user, fields);
        return AccountResponse.of(flush(user));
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
            return AccountResponse.of(users.saveAndFlush(user));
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
            return AccountResponse.of(users.saveAndFlush(user));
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
