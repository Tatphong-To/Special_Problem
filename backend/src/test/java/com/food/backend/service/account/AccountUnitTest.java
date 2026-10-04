package com.food.backend.service.account;

import com.food.backend.config.CloudinaryProperties;
import com.food.backend.exception.AvatarUploadFailedException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class AccountUnitTest {

    @Test
    void invalidCloudinaryUrlDoesNotCrashOrLeakSecret(CapturedOutput output) {
        for (String bad : new String[]{"cloudinary://<your_api_key>:<TOPSECRET9>@demo", "cloudinary://onlykey@demo",
                "not a url TOPSECRET9"}) {
            CloudinaryAvatarStorage storage = new CloudinaryAvatarStorage(new CloudinaryProperties(bad, "f", 400));
            assertThat(storage.isConfigured()).isFalse();
        }
        assertThat(output.getAll()).contains("CLOUDINARY_URL is invalid").doesNotContain("TOPSECRET9");
    }

    @Test
    void detectsRealImageTypesFromMagicBytes() {
        assertThat(AvatarImage.detect(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x00})).contains("image/jpeg");
        assertThat(AvatarImage.detect(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'})).contains("image/png");
        assertThat(AvatarImage.detect("RIFF\0\0\0\0WEBPVP8 ".getBytes())).contains("image/webp");
        assertThat(AvatarImage.detect("MZ\u0090\0".getBytes())).isEmpty();          // .exe
        assertThat(AvatarImage.detect("RIFF\0\0\0\0WAVE".getBytes())).isEmpty();      // RIFF แต่ไม่ใช่ WebP
        assertThat(AvatarImage.detect(new byte[0])).isEmpty();
        assertThat(AvatarImage.normalizeType("image/JPG; charset=x")).isEqualTo("image/jpeg");
    }

    @Test
    void limiterBlocksAfterFiveFailuresUntilWindowPasses() {
        AtomicLong now = new AtomicLong(1_000_000);
        Clock clock = new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return Instant.ofEpochMilli(now.get()); }
        };
        PasswordAttemptLimiter limiter = new PasswordAttemptLimiter(5, 900, clock);
        UUID user = UUID.randomUUID();
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.retryAfterSeconds(user)).isZero();
            limiter.recordFailure(user);
        }
        assertThat(limiter.retryAfterSeconds(user)).isEqualTo(900);
        assertThat(limiter.retryAfterSeconds(UUID.randomUUID())).isZero();   // นับแยกบัญชี
        now.addAndGet(900_000);
        assertThat(limiter.retryAfterSeconds(user)).isZero();
        limiter.recordFailure(user);
        limiter.reset(user);
        assertThat(limiter.retryAfterSeconds(user)).isZero();
    }

    @Test
    void notConfiguredCloudinaryRejectsUploadButDeleteIsSilent() {
        CloudinaryAvatarStorage storage = new CloudinaryAvatarStorage(new CloudinaryProperties("", "kinrai/avatars", 400));
        assertThat(storage.isConfigured()).isFalse();
        assertThatThrownBy(() -> storage.upload(UUID.randomUUID(), new byte[]{1}))
                .isInstanceOf(AvatarUploadFailedException.class)
                .extracting("code").isEqualTo(AvatarUploadFailedException.NOT_CONFIGURED);
        storage.delete("kinrai/avatars/x");
        assertThat(new CloudinaryProperties("cloudinary://k:SECRET@c", "f", 400).toString()).doesNotContain("SECRET");
    }
}
