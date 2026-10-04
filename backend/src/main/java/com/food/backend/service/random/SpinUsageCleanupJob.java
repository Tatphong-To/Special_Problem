package com.food.backend.service.random;

import com.food.backend.config.RandomPickProperties;
import com.food.backend.config.RandomSpinProperties;
import com.food.backend.repository.SpinHistoryRepository;
import com.food.backend.repository.SpinUsageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.OffsetDateTime;

/** ทุกวัน 04:15 เวลาไทย: ลบ random_spin_usage เก่ากว่า usage-retention-days และ history ของ guest เก่ากว่า guest-history-retention-days */
@Component
public class SpinUsageCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(SpinUsageCleanupJob.class);

    private final SpinUsageRepository usage;
    private final SpinHistoryRepository history;
    private final SpinQuotaService quota;
    private final RandomSpinProperties props;
    private final RandomPickProperties pickProps;
    private final Clock clock;

    public SpinUsageCleanupJob(SpinUsageRepository usage, SpinHistoryRepository history, SpinQuotaService quota,
                               RandomSpinProperties props, RandomPickProperties pickProps, Clock clock) {
        this.usage = usage;
        this.history = history;
        this.quota = quota;
        this.props = props;
        this.pickProps = pickProps;
        this.clock = clock;
    }

    @Scheduled(cron = "0 15 4 * * *", zone = "Asia/Bangkok")
    public void purgeOldUsage() {
        int deleted = usage.deleteOlderThan(quota.today().minusDays(props.usageRetentionDays()));
        log.info("random_spin_usage cleanup: {} rows older than {} days deleted", deleted, props.usageRetentionDays());
        int guestRows = history.deleteGuestOlderThan(
                OffsetDateTime.now(clock).minusDays(pickProps.guestHistoryRetentionDays()));
        log.info("random_spin_history cleanup: {} guest rows older than {} days deleted",
                guestRows, pickProps.guestHistoryRetentionDays());
    }
}
