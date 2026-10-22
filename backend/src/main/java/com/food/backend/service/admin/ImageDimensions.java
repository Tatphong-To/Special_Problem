package com.food.backend.service.admin;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Optional;

/**
 * ขนาด (กว้าง × สูง) ของรูปจากหัวไฟล์ — ไม่ถอดรหัสทั้งรูป. JPEG / PNG ผ่าน ImageIO, WebP อ่านหัว VP8 / VP8L / VP8X เอง
 * (ImageIO ไม่รองรับ WebP). ใช้กันรูปที่ Cloudinary แผนฟรีไม่รับ (เกิน 25 ล้านพิกเซล) ก่อนอัปโหลด
 */
public final class ImageDimensions {

    /** เพดานของ Cloudinary แผนฟรี ("Maximum image size is 25 Megapixels") */
    public static final long MAX_PIXELS = 25_000_000L;

    public record Size(int width, int height) {
        public long pixels() {
            return (long) width * height;
        }
    }

    private ImageDimensions() {
    }

    /** @param type ชนิดที่ตรวจจากเนื้อไฟล์แล้ว (image/jpeg, image/png, image/webp) — อ่านไม่ได้ → empty */
    public static Optional<Size> of(byte[] bytes, String type) {
        if (bytes == null) return Optional.empty();
        return "image/webp".equals(type) ? webp(bytes) : imageIo(bytes);
    }

    private static Optional<Size> imageIo(byte[] bytes) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = in == null ? null : ImageIO.getImageReaders(in);
            if (readers == null || !readers.hasNext()) return Optional.empty();
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                return Optional.of(new Size(reader.getWidth(0), reader.getHeight(0)));
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /** RIFF....WEBP + chunk แรก: VP8X (ขนาด canvas 24 บิต), VP8 (lossy 14 บิต), VP8L (lossless 14 บิต) */
    static Optional<Size> webp(byte[] b) {
        if (b.length < 30) return Optional.empty();
        String chunk = new String(b, 12, 4, java.nio.charset.StandardCharsets.US_ASCII);
        switch (chunk) {
            case "VP8X" -> {
                return Optional.of(new Size(1 + u24(b, 24), 1 + u24(b, 27)));
            }
            case "VP8 " -> {
                return Optional.of(new Size(u16(b, 26) & 0x3FFF, u16(b, 28) & 0x3FFF));
            }
            case "VP8L" -> {
                int bits = (b[21] & 0xFF) | (b[22] & 0xFF) << 8 | (b[23] & 0xFF) << 16 | (b[24] & 0xFF) << 24;
                return Optional.of(new Size(1 + (bits & 0x3FFF), 1 + ((bits >>> 14) & 0x3FFF)));
            }
            default -> {
                return Optional.empty();
            }
        }
    }

    private static int u16(byte[] b, int at) {
        return (b[at] & 0xFF) | (b[at + 1] & 0xFF) << 8;
    }

    private static int u24(byte[] b, int at) {
        return (b[at] & 0xFF) | (b[at + 1] & 0xFF) << 8 | (b[at + 2] & 0xFF) << 16;
    }
}
