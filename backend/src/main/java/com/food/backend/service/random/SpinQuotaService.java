package com.food.backend.service.random;

import com.food.backend.config.RandomSpinProperties;
import com.food.backend.exception.DailySpinLimitException;
import com.food.backend.repository.SpinUsageRepository;
import com.food.backend.repository.SpinUsageRepository.SubjectType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.UUID;

/**
 * โควตากดสุ่มต่อวัน — นับและตัดที่ backend เท่านั้น (frontend แค่แสดงผล).
 * "วัน" = วันที่ตาม {@code app.random.zone} (Asia/Bangkok) จาก {@link Clock} ของ server.
 * <ul>
 *   <li>ผู้ใช้ login: นับตาม user_id ({@code userDailyLimit}/วัน) — logout/login ใหม่หรือเครื่องอื่นก็โควตาเดิม</li>
 *   <li>guest: ต้องผ่านทั้ง Anonymous ID ({@code guestDailyLimit}) และเพดานต่อ IP ({@code ipDailyLimit});
 *       ถ้าข้อใดไม่ผ่าน transaction rollback → ไม่ตัดโควตาของอีกข้อ</li>
 *   <li>โควตา guest กับบัญชีแยกกัน</li>
 * </ul>
 */
@Service
public class SpinQuotaService {

    /** ใครเป็นคนกด */
    public interface Subject {
    }

    public record UserSubject(UUID userId) implements Subject {
    }

    /** anonId = Anonymous ID ที่ผ่านการตรวจ HMAC แล้ว, ipHash = HMAC ของ IP */
    public record GuestSubject(String anonId, String ipHash) implements Subject {
    }

    public record Quota(int remaining, int limit, OffsetDateTime resetsAt) {
    }

    private final SpinUsageRepository usage;
    private final RandomSpinProperties props;
    private final Clock clock;

    public SpinQuotaService(SpinUsageRepository usage, RandomSpinProperties props, Clock clock) {
        this.usage = usage;
        this.props = props;
        this.clock = clock;
    }

    /** โควตาที่แอดมินตั้ง (app_setting) — ไม่มี (เทสต์) = ค่าจาก application.yml */
    private com.food.backend.service.admin.AppSettings settings;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setSettings(com.food.backend.service.admin.AppSettings settings) {
        this.settings = settings;
    }

    private int userLimit() {
        return settings == null ? props.userDailyLimit() : settings.randomUserLimit();
    }

    private int guestLimit() {
        return settings == null ? props.guestDailyLimit() : settings.randomGuestLimit();
    }

    /** วันที่ (ไทย) ที่ใช้นับตอนนี้ */
    public LocalDate today() {
        return ZonedDateTime.now(clock).withZoneSameInstant(props.zone()).toLocalDate();
    }

    /** เที่ยงคืนถัดไปตามเวลาไทย (โควตารีเซ็ต) */
    public OffsetDateTime resetsAt() {
        return today().plusDays(1).atStartOfDay(props.zone()).toOffsetDateTime();
    }

    @Transactional(readOnly = true)
    public Quota quota(Subject subject) {
        LocalDate day = today();
        if (subject instanceof UserSubject u) {
            int used = usage.currentCount(SubjectType.USER, u.userId().toString(), day);
            return new Quota(Math.max(0, userLimit() - used), userLimit(), resetsAt());
        }
        GuestSubject g = (GuestSubject) subject;
        return new Quota(guestRemaining(g, day), guestLimit(), resetsAt());
    }

    /**
     * ตัดโควตา 1 ครั้งแบบ atomic.
     *
     * @throws DailySpinLimitException เมื่อหมดโควตา (ไม่มีการตัดใดๆ เกิดขึ้น)
     */
    @Transactional
    public Quota consume(Subject subject) {
        LocalDate day = today();
        if (subject instanceof UserSubject u) {
            int count = usage.tryIncrement(SubjectType.USER, u.userId().toString(), day, userLimit())
                    .orElseThrow(() -> new DailySpinLimitException(resetsAt()));
            return new Quota(userLimit() - count, userLimit(), resetsAt());
        }
        GuestSubject g = (GuestSubject) subject;
        // ลำดับคงที่ GUEST → IP (กัน deadlock); IP ไม่ผ่าน → exception → rollback การตัด GUEST ด้วย
        usage.tryIncrement(SubjectType.GUEST, g.anonId(), day, guestLimit())
                .orElseThrow(() -> new DailySpinLimitException(resetsAt()));
        usage.tryIncrement(SubjectType.IP, g.ipHash(), day, props.ipDailyLimit())
                .orElseThrow(() -> new DailySpinLimitException(resetsAt()));
        return new Quota(guestRemaining(g, day), guestLimit(), resetsAt());
    }

    private int guestRemaining(GuestSubject g, LocalDate day) {
        int byId = guestLimit() - usage.currentCount(SubjectType.GUEST, g.anonId(), day);
        int byIp = props.ipDailyLimit() - usage.currentCount(SubjectType.IP, g.ipHash(), day);
        return Math.max(0, Math.min(byId, byIp));
    }
}
