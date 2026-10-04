package com.food.backend.service.account;

import com.cloudinary.Cloudinary;
import com.cloudinary.Transformation;
import com.cloudinary.utils.ObjectUtils;
import com.food.backend.config.CloudinaryProperties;
import com.food.backend.exception.AvatarUploadFailedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/**
 * อัปโหลดรูปโปรไฟล์ไป Cloudinary: folder {@code app.cloudinary.folder}, public_id = user_{id} (ทับรูปเดิมของคนเดิม),
 * ครอปจัตุรัส size×size จับใบหน้า (incoming transformation) แล้วแสดงด้วย f_auto,q_auto.
 * ไม่ตั้ง CLOUDINARY_URL → แอปเปิดได้ปกติ แต่ upload ตอบ 503. ห้าม log API secret.
 */
@Component
public class CloudinaryAvatarStorage implements AvatarStorage {

    private static final Logger log = LoggerFactory.getLogger(CloudinaryAvatarStorage.class);

    private final CloudinaryProperties props;
    private final Cloudinary cloudinary;

    public CloudinaryAvatarStorage(CloudinaryProperties props) {
        this.props = props;
        this.cloudinary = props.configured() ? parse(props.url().strip()) : null;
        if (cloudinary != null) {
            log.info("cloudinary: configured (folder={})", props.folder());
        } else if (!props.configured()) {
            log.warn("cloudinary: CLOUDINARY_URL is not set — avatar upload disabled (POST /api/users/me/avatar → 503)");
        }
    }

    /**
     * URL ผิดรูปแบบ (เช่น ยังเป็น &lt;your_api_key&gt; จากตัวอย่าง) → ถือว่ายังไม่ได้ตั้งค่า แอปต้องเปิดได้.
     * ห้าม log ตัว URL / ข้อความ exception (มี API secret อยู่ในนั้น)
     */
    private static Cloudinary parse(String url) {
        try {
            Cloudinary c = new Cloudinary(url);
            if (c.config.cloudName == null || c.config.apiKey == null || c.config.apiSecret == null) {
                throw new IllegalArgumentException("incomplete");
            }
            c.config.secure = true;
            return c;
        } catch (RuntimeException e) {
            log.warn("cloudinary: CLOUDINARY_URL is invalid (expected cloudinary://<api_key>:<api_secret>@<cloud_name>)"
                    + " — avatar upload disabled (POST /api/users/me/avatar → 503)");
            return null;
        }
    }

    @Override
    public boolean isConfigured() {
        return cloudinary != null;
    }

    @Override
    public StoredAvatar upload(UUID userId, byte[] image) {
        if (cloudinary == null) {
            log.warn("avatar upload rejected: Cloudinary is not configured (set CLOUDINARY_URL in backend/.env)");
            throw new AvatarUploadFailedException(AvatarUploadFailedException.NOT_CONFIGURED);
        }
        try {
            Map<?, ?> res = cloudinary.uploader().upload(image, ObjectUtils.asMap(
                    "folder", props.folder(),
                    "public_id", "user_" + userId,
                    "overwrite", true,
                    "invalidate", true,
                    "resource_type", "image",
                    "transformation", new Transformation<>()
                            .width(props.size()).height(props.size()).crop("fill").gravity("face")));
            String publicId = String.valueOf(res.get("public_id"));
            String url = cloudinary.url()
                    .secure(true)
                    .version(res.get("version"))
                    .transformation(new Transformation<>().fetchFormat("auto").quality("auto"))
                    .generate(publicId);
            return new StoredAvatar(url, publicId);
        } catch (Exception e) {
            log.error("avatar upload to Cloudinary failed: {}: {}", e.getClass().getSimpleName(), e.getMessage());
            throw new AvatarUploadFailedException(AvatarUploadFailedException.UPLOAD_FAILED);
        }
    }

    @Override
    public void delete(String publicId) {
        if (cloudinary == null || publicId == null || publicId.isBlank()) return;
        try {
            cloudinary.uploader().destroy(publicId, ObjectUtils.asMap("invalidate", true));
        } catch (Exception e) {
            log.warn("delete old avatar {} failed: {}: {}", publicId, e.getClass().getSimpleName(), e.getMessage());
        }
    }
}
