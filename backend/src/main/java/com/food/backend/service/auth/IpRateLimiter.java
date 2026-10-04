package com.food.backend.service.auth;

import com.food.backend.config.PasswordResetProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Rate limit แบบ sliding window ต่อ IP สำหรับ forgot-password (เก็บในหน่วยความจำ — รีเซ็ตเมื่อ restart,
 * ไม่แชร์ข้าม instance; พอสำหรับ deploy เครื่องเดียว). ใช้ request.getRemoteAddr() เท่านั้น
 * ไม่เชื่อ X-Forwarded-For (ปลอมได้) — ถ้าวาง reverse proxy ข้างหน้าต้องตั้ง server.forward-headers-strategy.
 */
@Component
public class IpRateLimiter {

    private final Map<String, Deque<Long>> hits = new ConcurrentHashMap<>();
    private final int maxRequests;
    private final long windowMillis;
    private final Clock clock;

    @Autowired
    public IpRateLimiter(PasswordResetProperties props) {
        this(props.ipMaxRequests(), props.ipWindow(), Clock.systemUTC());
    }

    IpRateLimiter(int maxRequests, long windowSeconds, Clock clock) {
        this.maxRequests = maxRequests;
        this.windowMillis = windowSeconds * 1000;
        this.clock = clock;
    }

    /**
     * บันทึก 1 ครั้งสำหรับ ip. คืน 0 ถ้าผ่าน หรือจำนวนวินาทีที่ต้องรอถ้าเกินโควตา (ครั้งที่เกินไม่ถูกนับ).
     */
    public long tryAcquire(String ip) {
        long now = clock.millis();
        long[] retryAfter = {0};
        hits.compute(ip, (k, q) -> {
            Deque<Long> queue = q == null ? new ArrayDeque<>() : q;
            while (!queue.isEmpty() && queue.peekFirst() <= now - windowMillis) {
                queue.pollFirst();
            }
            if (queue.size() >= maxRequests) {
                retryAfter[0] = Math.max(1, (queue.peekFirst() + windowMillis - now + 999) / 1000);
            } else {
                queue.addLast(now);
            }
            return queue;
        });
        // ล้าง IP ที่ไม่มีครั้งไหนอยู่ใน window แล้ว กัน map โตไม่จำกัด
        if (hits.size() > 10_000) {
            hits.entrySet().removeIf(e -> e.getValue().isEmpty()
                    || e.getValue().peekLast() <= now - windowMillis);
        }
        return retryAfter[0];
    }
}
