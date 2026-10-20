package com.food.backend.service.admin;

import com.cloudinary.Cloudinary;
import com.cloudinary.Transformation;
import com.cloudinary.utils.ObjectUtils;
import com.food.backend.config.CloudinaryProperties;
import com.food.backend.config.RecipeImageProperties;
import com.food.backend.exception.ImageStorageException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/**
 * รูปเมนูบน Cloudinary (CLOUDINARY_URL เดียวกับรูปโปรไฟล์ — ใน .env เท่านั้น; ใส่ ?upload_prefix=... ชี้ Cloudinary จำลองในเทสต์ได้).
 * ห้าม log URL / ข้อความที่มี API secret
 */
@Component
public class CloudinaryRecipeImageStorage implements RecipeImageStorage {

    private static final Logger log = LoggerFactory.getLogger(CloudinaryRecipeImageStorage.class);

    private final RecipeImageProperties props;
    private final Cloudinary cloudinary;

    public CloudinaryRecipeImageStorage(CloudinaryProperties cloudinaryProps, RecipeImageProperties props) {
        this.props = props;
        this.cloudinary = parse(cloudinaryProps);
    }

    private static Cloudinary parse(CloudinaryProperties p) {
        if (!p.configured()) return null;
        try {
            Cloudinary c = new Cloudinary(p.url().strip());
            if (c.config.cloudName == null || c.config.apiKey == null || c.config.apiSecret == null) return null;
            c.config.secure = true;
            return c;
        } catch (RuntimeException e) {
            log.warn("cloudinary: CLOUDINARY_URL is invalid — recipe image upload disabled");
            return null;
        }
    }

    @Override
    public boolean isConfigured() {
        return cloudinary != null;
    }

    @Override
    public String publicId(UUID menuId) {
        return props.folder() + "/recipe_" + menuId;
    }

    @Override
    public String backupSource(UUID menuId) {
        requireConfigured();
        String to = publicId(menuId) + "_source";
        try {
            cloudinary.uploader().rename(publicId(menuId), to, ObjectUtils.asMap("overwrite", true, "invalidate", true));
            return to;
        } catch (Exception e) {
            // ไม่มีรูปต้นทางบน Cloudinary (เช่น เมนูยังไม่มีรูป) — ไม่ต้องเก็บสำเนา
            log.info("recipe image backup skipped for {}: {}", menuId, e.getClass().getSimpleName());
            return null;
        }
    }

    @Override
    public Stored upload(UUID menuId, byte[] image) {
        requireConfigured();
        try {
            Map<?, ?> res = cloudinary.uploader().upload(image, ObjectUtils.asMap(
                    "public_id", publicId(menuId),
                    "overwrite", true,
                    "invalidate", true,
                    "resource_type", "image",
                    "format", "webp",
                    "transformation", new Transformation<>()
                            .aspectRatio("1:1").crop("fill").gravity("center").chain()
                            .width(props.maxSide()).height(props.maxSide()).crop("limit").chain()
                            .quality(props.quality())));
            String publicId = String.valueOf(res.get("public_id"));
            if (!publicId.startsWith(props.folder() + "/")) {
                throw new IllegalStateException("public_id outside folder");
            }
            return new Stored(String.valueOf(res.get("secure_url")), publicId, String.valueOf(res.get("version")));
        } catch (Exception e) {
            log.error("recipe image upload to Cloudinary failed: {}: {}", e.getClass().getSimpleName(), e.getMessage());
            throw new ImageStorageException(ImageStorageException.FAILED);
        }
    }

    @Override
    public void restore(UUID menuId, String backupPublicId) {
        requireConfigured();
        try {
            if (backupPublicId != null) {
                if (!backupPublicId.startsWith(props.folder() + "/")) throw new IllegalStateException("backup outside folder");
                cloudinary.uploader().rename(backupPublicId, publicId(menuId), ObjectUtils.asMap("overwrite", true, "invalidate", true));
            } else {
                cloudinary.uploader().destroy(publicId(menuId), ObjectUtils.asMap("invalidate", true));
            }
        } catch (Exception e) {
            log.error("recipe image restore on Cloudinary failed: {}: {}", e.getClass().getSimpleName(), e.getMessage());
            throw new ImageStorageException(ImageStorageException.FAILED);
        }
    }

    private void requireConfigured() {
        if (cloudinary == null) {
            log.warn("recipe image change rejected: Cloudinary is not configured (set CLOUDINARY_URL in backend/.env)");
            throw new ImageStorageException(ImageStorageException.NOT_CONFIGURED);
        }
    }
}
