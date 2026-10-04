package com.food.backend.service.auth;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class IpRateLimiterTest {

    /** นาฬิกาที่เลื่อนเวลาเองได้ */
    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-10-02T00:00:00Z");

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @Test
    void allowsUpToLimitThenBlocksUntilWindowSlides() {
        MutableClock clock = new MutableClock();
        IpRateLimiter limiter = new IpRateLimiter(3, 600, clock);

        assertThat(limiter.tryAcquire("1.1.1.1")).isZero();
        clock.advance(Duration.ofSeconds(100));
        assertThat(limiter.tryAcquire("1.1.1.1")).isZero();
        assertThat(limiter.tryAcquire("1.1.1.1")).isZero();

        long wait = limiter.tryAcquire("1.1.1.1");
        assertThat(wait).isEqualTo(500); // ครั้งแรกหมด window ในอีก 600-100 วิ

        clock.advance(Duration.ofSeconds(500));
        assertThat(limiter.tryAcquire("1.1.1.1")).isZero(); // ครั้งแรกหลุด window แล้ว
        assertThat(limiter.tryAcquire("1.1.1.1")).isPositive();
    }

    @Test
    void ipsAreIndependentAndRejectedCallsAreNotCounted() {
        MutableClock clock = new MutableClock();
        IpRateLimiter limiter = new IpRateLimiter(1, 60, clock);

        assertThat(limiter.tryAcquire("a")).isZero();
        assertThat(limiter.tryAcquire("b")).isZero();
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.tryAcquire("a")).isPositive();
        }
        clock.advance(Duration.ofSeconds(60));
        assertThat(limiter.tryAcquire("a")).isZero(); // ครั้งที่ถูกปฏิเสธไม่ได้ยืด window
    }
}
