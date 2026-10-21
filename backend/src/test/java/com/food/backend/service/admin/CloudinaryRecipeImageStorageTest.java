package com.food.backend.service.admin;

import com.food.backend.config.CloudinaryProperties;
import com.food.backend.config.RecipeImageProperties;
import com.food.backend.exception.ImageStorageException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** ไม่ตั้ง / ตั้ง CLOUDINARY_URL ผิด → แอปเปิดได้ แต่เปลี่ยนรูปเมนูได้ 503 (ไม่ยิง Cloudinary จริง) */
class CloudinaryRecipeImageStorageTest {

    private static final RecipeImageProperties PROPS = new RecipeImageProperties("kinrai/recipes", 5_242_880, 1200, 85, "");
    private static final UUID ID = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static CloudinaryRecipeImageStorage storage(String url) {
        return new CloudinaryRecipeImageStorage(new CloudinaryProperties(url, "kinrai/avatars", 400), PROPS);
    }

    @Test
    void notConfiguredRejectsEveryChange() {
        for (String url : new String[]{"", "not-a-url", "cloudinary://only-key@cloud"}) {
            CloudinaryRecipeImageStorage s = storage(url);
            assertThat(s.isConfigured()).as(url).isFalse();
            assertThatThrownBy(() -> s.upload(ID, new byte[]{1})).isInstanceOf(ImageStorageException.class)
                    .extracting(e -> ((ImageStorageException) e).getCode()).isEqualTo(ImageStorageException.NOT_CONFIGURED);
            assertThatThrownBy(() -> s.backupSource(ID)).isInstanceOf(ImageStorageException.class);
            assertThatThrownBy(() -> s.restore(ID, null)).isInstanceOf(ImageStorageException.class);
        }
    }

    @Test
    void publicIdUsesRecipeFolder() {
        CloudinaryRecipeImageStorage s = storage("cloudinary://key:secret@cloud");
        assertThat(s.isConfigured()).isTrue();
        assertThat(s.publicId(ID)).isEqualTo("kinrai/recipes/recipe_" + ID);
        // สำเนาต้องอยู่ใต้ folder เดียวกันเท่านั้น
        assertThatThrownBy(() -> s.restore(ID, "other/folder/x")).isInstanceOf(ImageStorageException.class)
                .extracting(e -> ((ImageStorageException) e).getCode()).isEqualTo(ImageStorageException.FAILED);
    }

    @Test
    void uploadIsComparedByContent() {
        var a = new AdminMenuService.Upload(new byte[]{1, 2}, "a.png", "image/png");
        var b = new AdminMenuService.Upload(new byte[]{1, 2}, "a.png", "image/png");
        assertThat(a).isEqualTo(b).hasSameHashCodeAs(b);
        assertThat(a).isNotEqualTo(new AdminMenuService.Upload(new byte[]{1, 3}, "a.png", "image/png"));
        assertThat(a.toString()).contains("a.png", "2 bytes");
        a.bytes()[0] = 9;                                   // คืนสำเนา — แก้ข้างนอกไม่กระทบ
        assertThat(a).isEqualTo(b);
    }
}
