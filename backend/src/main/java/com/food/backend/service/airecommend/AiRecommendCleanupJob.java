package com.food.backend.service.airecommend;

import com.food.backend.config.AiRecommendProperties;
import com.food.backend.repository.AiRecommendRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/** ทุกวัน 04:30 เวลาไทย: ลบประวัติการแนะนำของ guest เก่ากว่า 30 วัน และตัวนับโควตาแชตเก่ากว่า usage-retention-days */
@Component
public class AiRecommendCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(AiRecommendCleanupJob.class);

    private final AiRecommendRepository repo;
    private final AiRecommendProperties props;
    private final Clock clock;

    public AiRecommendCleanupJob(AiRecommendRepository repo, AiRecommendProperties props, Clock clock) {
        this.repo = repo;
        this.props = props;
        this.clock = clock;
    }

    @Scheduled(cron = "0 30 4 * * *", zone = "Asia/Bangkok")
    public void purge() {
        int history = repo.deleteGuestHistoryBefore(OffsetDateTime.now(clock).minusDays(props.guestHistoryRetentionDays()));
        int usage = repo.deleteUsageBefore(LocalDate.ofInstant(clock.instant(), ZoneId.of("Asia/Bangkok"))
                .minusDays(props.usageRetentionDays()));
        log.info("ai-recommend cleanup: {} guest history rows (> {} days), {} usage rows deleted",
                history, props.guestHistoryRetentionDays(), usage);
    }
}
