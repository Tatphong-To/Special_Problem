package com.food.backend.service.account;

import com.food.backend.config.AccountProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * นับการยืนยันรหัสผ่านปัจจุบันที่ "ผิด" ต่อบัญชี (เปลี่ยนอีเมล + เปลี่ยนรหัสผ่าน ใช้ตัวนับเดียวกัน) แบบ sliding window.
 * ผิดครบ maxFailures ภายใน window → ครั้งที่ครบตอบ 429 ทันที (ผู้เรียกตรวจ retryAfterSeconds หลัง recordFailure)
 * และทุกครั้งถัดไปจนครั้งแรกพ้นช่วง. ยืนยันถูก = ล้างตัวนับ.
 * เก็บในหน่วยความจำ (restart = รีเซ็ต, ไม่แชร์ข้าม instance) แบบเดียวกับ IpRateLimiter.
 */
@Component
public class PasswordAttemptLimiter {

    private final Map<UUID, Deque<Long>> failures = new ConcurrentHashMap<>();
    private final int maxFailures;
    private final long windowMillis;
    private final Clock clock;

    @Autowired
    public PasswordAttemptLimiter(AccountProperties props) {
        this(props.passwordMaxFailures(), props.passwordFailureWindow(), Clock.systemUTC());
    }

    PasswordAttemptLimiter(int maxFailures, long windowSeconds, Clock clock) {
        this.maxFailures = maxFailures;
        this.windowMillis = windowSeconds * 1000;
        this.clock = clock;
    }

    /** 0 = ลองได้, มากกว่า 0 = ต้องรออีกกี่วินาที */
    public long retryAfterSeconds(UUID userId) {
        long now = clock.millis();
        Deque<Long> q = failures.get(userId);
        if (q == null) return 0;
        synchronized (q) {
            prune(q, now);
            if (q.size() < maxFailures) return 0;
            return Math.max(1, (q.peekFirst() + windowMillis - now + 999) / 1000);
        }
    }

    public void recordFailure(UUID userId) {
        long now = clock.millis();
        Deque<Long> q = failures.computeIfAbsent(userId, k -> new ArrayDeque<>());
        synchronized (q) {
            prune(q, now);
            q.addLast(now);
        }
    }

    public void reset(UUID userId) {
        failures.remove(userId);
    }

    private void prune(Deque<Long> q, long now) {
        while (!q.isEmpty() && q.peekFirst() <= now - windowMillis) {
            q.pollFirst();
        }
    }
}
