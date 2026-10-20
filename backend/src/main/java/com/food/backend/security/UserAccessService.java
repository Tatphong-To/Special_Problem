package com.food.backend.security;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * role + สถานะระงับของผู้ใช้ ตรวจทุกคำขอที่มี access token (V19) — ไม่เชื่อค่าใน JWT เพื่อให้ระงับบัญชี / เปลี่ยน role
 * มีผลทันทีโดยไม่ต้องรอ token หมดอายุ. cache สั้น ๆ ในหน่วยความจำ ({@link #TTL}) และล้างทันทีเมื่อแอดมินแก้ ({@link #evict}).
 */
@Service
public class UserAccessService {

    /** สถานะของบัญชี ณ ตอนตรวจ */
    public record Access(String role, boolean suspended) {
        public boolean admin() {
            return "ADMIN".equals(role);
        }
    }

    private record Entry(Optional<Access> access, long loadedAt) {
    }

    static final Duration TTL = Duration.ofSeconds(30);

    private final JdbcTemplate jdbc;
    private final Map<UUID, Entry> cache = new ConcurrentHashMap<>();

    public UserAccessService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** ว่าง = ไม่มีบัญชีนี้แล้ว (ถูกลบ) */
    public Optional<Access> of(UUID userId) {
        Entry e = cache.get(userId);
        if (e != null && System.nanoTime() - e.loadedAt() < TTL.toNanos()) {
            return e.access();
        }
        Optional<Access> fresh = jdbc.query("SELECT role, suspended_at IS NOT NULL FROM users WHERE id = ?",
                rs -> rs.next() ? Optional.of(new Access(rs.getString(1), rs.getBoolean(2))) : Optional.<Access>empty(),
                userId);
        cache.put(userId, new Entry(fresh, System.nanoTime()));
        return fresh;
    }

    /** เรียกหลังเปลี่ยน role / ระงับ / เปิดบัญชี — คำขอถัดไปอ่านจาก DB */
    public void evict(UUID userId) {
        cache.remove(userId);
    }
}
