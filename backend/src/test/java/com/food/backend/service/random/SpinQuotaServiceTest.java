package com.food.backend.service.random;

import com.food.backend.config.RandomSpinProperties;
import com.food.backend.exception.DailySpinLimitException;
import com.food.backend.repository.SpinUsageRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.OptionalInt;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SpinQuotaServiceTest {

    /** SpinUsageRepository ในหน่วยความจำ (logic เดียวกับ UPSERT ... WHERE count < limit) */
    static class FakeUsage extends SpinUsageRepository {
        final Map<String, Integer> rows = new HashMap<>();

        FakeUsage() {
            super(null);
        }

        private static String k(SubjectType t, String key, LocalDate d) {
            return t + "|" + key + "|" + d;
        }

        @Override
        public OptionalInt tryIncrement(SubjectType type, String key, LocalDate day, int limit) {
            int cur = rows.getOrDefault(k(type, key, day), 0);
            if (cur >= limit) return OptionalInt.empty();
            rows.put(k(type, key, day), cur + 1);
            return OptionalInt.of(cur + 1);
        }

        @Override
        public int currentCount(SubjectType type, String key, LocalDate day) {
            return rows.getOrDefault(k(type, key, day), 0);
        }
    }

    /** นาฬิกาที่เลื่อนได้ */
    static class MutableClock extends Clock {
        Instant now;

        MutableClock(String iso) {
            now = Instant.parse(iso);
        }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId z) { return this; }
        @Override public Instant instant() { return now; }
    }

    private static final ZoneId BKK = ZoneId.of("Asia/Bangkok");
    private static final RandomSpinProperties PROPS = new RandomSpinProperties(BKK, 5, 1, 10, 7, 8, 5,
            "kr_anon", 365, "s1", "s2");

    @Test
    void dayRollsOverAtBangkokMidnightNotUtc() {
        MutableClock clock = new MutableClock("2026-10-02T16:59:59Z"); // = 23:59:59 ไทย
        SpinQuotaService s = new SpinQuotaService(new FakeUsage(), PROPS, clock);
        assertThat(s.today()).isEqualTo(LocalDate.of(2026, 10, 2));
        assertThat(s.resetsAt()).isEqualTo(OffsetDateTime.parse("2026-10-03T00:00:00+07:00"));

        clock.now = Instant.parse("2026-10-02T17:00:00Z");             // = 00:00 ไทย วันใหม่
        assertThat(s.today()).isEqualTo(LocalDate.of(2026, 10, 3));
    }

    @Test
    void userGetsFiveThenLimitedAndResetsAfterMidnight() {
        MutableClock clock = new MutableClock("2026-10-02T16:58:00Z");
        SpinQuotaService s = new SpinQuotaService(new FakeUsage(), PROPS, clock);
        var user = new SpinQuotaService.UserSubject(UUID.randomUUID());
        for (int i = 4; i >= 0; i--) {
            assertThat(s.consume(user).remaining()).isEqualTo(i);
        }
        assertThatThrownBy(() -> s.consume(user)).isInstanceOf(DailySpinLimitException.class);
        assertThat(s.quota(user).remaining()).isZero();

        clock.now = Instant.parse("2026-10-02T17:00:01Z"); // เลยเที่ยงคืนไทย
        assertThat(s.quota(user).remaining()).isEqualTo(5);
        assertThat(s.consume(user).remaining()).isEqualTo(4);
    }

    @Test
    void guestGetsOneAndIsCappedPerIp() {
        SpinQuotaService s = new SpinQuotaService(new FakeUsage(), PROPS, new MutableClock("2026-10-02T03:00:00Z"));
        var g1 = new SpinQuotaService.GuestSubject("anon-1", "ip-A");
        assertThat(s.quota(g1).remaining()).isEqualTo(1);
        assertThat(s.consume(g1).remaining()).isZero();
        assertThatThrownBy(() -> s.consume(g1)).isInstanceOf(DailySpinLimitException.class);

        // ลบ cookie = ID ใหม่ทุกครั้ง แต่ IP เดิม → ครบ 10 ครั้ง/IP แล้วโดนกัน
        for (int i = 2; i <= 10; i++) {
            s.consume(new SpinQuotaService.GuestSubject("anon-" + i, "ip-A"));
        }
        var g11 = new SpinQuotaService.GuestSubject("anon-11", "ip-A");
        assertThat(s.quota(g11).remaining()).isZero();
        assertThatThrownBy(() -> s.consume(g11)).isInstanceOf(DailySpinLimitException.class);
        // IP อื่นยังได้
        assertThat(s.consume(new SpinQuotaService.GuestSubject("anon-12", "ip-B")).remaining()).isZero();
    }

    @Test
    void guestAndAccountQuotasAreSeparate() {
        SpinQuotaService s = new SpinQuotaService(new FakeUsage(), PROPS, new MutableClock("2026-10-02T03:00:00Z"));
        s.consume(new SpinQuotaService.GuestSubject("anon-1", "ip-A"));
        assertThat(s.quota(new SpinQuotaService.UserSubject(UUID.randomUUID())).remaining()).isEqualTo(5);
    }
}
