package com.food.backend.service.admin;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

import static org.assertj.core.api.Assertions.assertThat;

/** ขนาดรูปจากหัวไฟล์ (กันรูปเกิน 25 ล้านพิกเซลที่ Cloudinary แผนฟรีไม่รับ) */
public class ImageDimensionsTest {

    /** PNG ขาวดำ (1 บิตต่อพิกเซล) — ขนาดใหญ่ได้โดยไม่กินหน่วยความจำ/ไฟล์ไม่ใหญ่ */
    public static byte[] png(int width, int height) {
        return encode(new BufferedImage(width, height, BufferedImage.TYPE_BYTE_BINARY), "png");
    }

    private static byte[] encode(BufferedImage img, String format) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(img, format, out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] webpHeader(String chunk, byte... payload) {
        byte[] b = new byte[40];
        System.arraycopy("RIFF".getBytes(), 0, b, 0, 4);
        System.arraycopy("WEBP".getBytes(), 0, b, 8, 4);
        System.arraycopy(chunk.getBytes(), 0, b, 12, 4);
        System.arraycopy(payload, 0, b, 20, payload.length);
        return b;
    }

    @Test
    void jpegAndPngFromHeader() {
        assertThat(ImageDimensions.of(png(6000, 4500), "image/png")).hasValue(new ImageDimensions.Size(6000, 4500));
        assertThat(ImageDimensions.of(png(6000, 4500), "image/png").orElseThrow().pixels()).isGreaterThan(ImageDimensions.MAX_PIXELS);
        byte[] jpeg = encode(new BufferedImage(320, 200, BufferedImage.TYPE_INT_RGB), "jpg");
        assertThat(ImageDimensions.of(jpeg, "image/jpeg")).hasValue(new ImageDimensions.Size(320, 200));
    }

    @Test
    void webpChunks() {
        // VP8X: ความกว้าง-1 / ความสูง-1 เป็น 24 บิต ที่ byte 24 / 27  (6000×5000)
        byte[] vp8x = webpHeader("VP8X", new byte[]{0, 0, 0, 0, (byte) 0x6F, 0x17, 0, (byte) 0x87, 0x13, 0});
        assertThat(ImageDimensions.of(vp8x, "image/webp")).hasValue(new ImageDimensions.Size(6000, 5000));
        // VP8 (lossy): 14 บิตที่ byte 26 / 28  (1200×800)
        byte[] vp8 = webpHeader("VP8 ", new byte[]{0, 0, 0, 0, 0, 0, (byte) 0xB0, 0x04, 0x20, 0x03});
        assertThat(ImageDimensions.of(vp8, "image/webp")).hasValue(new ImageDimensions.Size(1200, 800));
        // VP8L (lossless): byte 21.. = กว้าง-1 (14 บิต) | สูง-1 (14 บิต)  (100×50)
        int bits = 99 | 49 << 14;
        byte[] vp8l = webpHeader("VP8L", new byte[]{0, (byte) bits, (byte) (bits >> 8), (byte) (bits >> 16), (byte) (bits >> 24)});
        assertThat(ImageDimensions.of(vp8l, "image/webp")).hasValue(new ImageDimensions.Size(100, 50));
    }

    @Test
    void unreadableIsEmpty() {
        assertThat(ImageDimensions.of("not an image".getBytes(), "image/png")).isEmpty();
        assertThat(ImageDimensions.of(new byte[10], "image/webp")).isEmpty();
        assertThat(ImageDimensions.of(webpHeader("ABCD"), "image/webp")).isEmpty();
        assertThat(ImageDimensions.of(null, "image/jpeg")).isEmpty();
    }
}
