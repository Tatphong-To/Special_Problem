package com.food.backend.service.dashboard;

import com.food.backend.api.dashboard.dto.TrendDtos.*;
import com.food.backend.config.AnalysisProperties.FoodGroup;
import com.food.backend.domain.analysis.EatingAnalysis;
import com.food.backend.exception.FieldValidationException;
import com.food.backend.service.airecommend.MenuIndex;
import com.food.backend.service.allergy.AllergyService;
import com.food.backend.service.analysis.AdviceService;
import com.food.backend.service.analysis.AnalysisRules;
import com.food.backend.service.history.DailyAnalyses;
import com.food.backend.service.history.DailyAnalyses.Day;
import com.food.backend.service.preference.PreferenceProfileService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.*;

/**
 * "แนวโน้มของคุณ" (Dashboard): คะแนนรายวันจากผลวิเคราะห์ล่าสุดของแต่ละวัน (logic เดียวกับหน้าประวัติ — {@link DailyAnalyses}),
 * ค่าเฉลี่ยเทียบช่วงก่อนหน้าที่ยาวเท่ากัน, หมู่อาหารที่ขาดบ่อยที่สุด + เมนูแนะนำที่มีหมู่นั้น (เลือกด้วยโค้ด).
 * วันที่ = เวลาไทย; days = 7 | 30 วันล่าสุดรวมวันนี้
 */
@Service
public class TrendsService {

    public static final int MAX_SCORE = 100;
    public static final int MIN_DAYS = 2;
    public static final int RECOMMENDATIONS = 4;
    private static final Set<Integer> ALLOWED_DAYS = Set.of(7, 30);
    private static final String[] BAND_TONES = {"good", "fair"};

    private final DailyAnalyses daily;
    private final AnalysisRules rules;
    private final MenuIndex menus;
    private final AllergyService allergies;
    private final PreferenceProfileService profiles;
    private final Clock clock;

    public TrendsService(DailyAnalyses daily, AnalysisRules rules, MenuIndex menus, AllergyService allergies,
                         PreferenceProfileService profiles, Clock clock) {
        this.daily = daily;
        this.rules = rules;
        this.menus = menus;
        this.allergies = allergies;
        this.profiles = profiles;
        this.clock = clock;
    }

    public static int parseDays(Integer days) {
        if (days == null) return 7;
        if (!ALLOWED_DAYS.contains(days)) throw new FieldValidationException("days", "ช่วงเวลาต้องเป็น 7 หรือ 30 วัน");
        return days;
    }

    @Transactional(readOnly = true)
    public Trends trends(UUID userId, int days) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), AnalysisRules.ZONE);
        LocalDate from = today.minusDays(days - 1L);
        List<Day> cur = daily.latestPerDay(userId, from, today);
        List<Day> prev = daily.latestPerDay(userId, from.minusDays(days), from.minusDays(1));

        Map<LocalDate, EatingAnalysis> byDate = new HashMap<>();
        cur.forEach(d -> byDate.put(d.date(), d.analysis()));
        List<Point> points = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
            EatingAnalysis a = byDate.get(d);
            Integer score = a == null ? null : a.getTotalScore();
            points.add(score == null ? new Point(d, null, null, null)
                    : new Point(d, score, a.getId(), level(score)));
        }

        Double avg = average(cur);
        Double prevAvg = average(prev);
        Integer average = avg == null ? null : (int) Math.round(avg);
        // ผลต่าง = ค่าเฉลี่ยที่ปัดแล้วของสองช่วง (ตรงกับตัวเลขที่ผู้ใช้เห็น ไม่ขึ้นกับทิศการปัดของ .5)
        Integer change = avg == null || prevAvg == null ? null : average - (int) Math.round(prevAvg);

        // หมู่ที่ขาด: นับจากวันที่มีผลวิเคราะห์ (food_groups.missing ของผลนั้น)
        int recorded = cur.size();
        List<MissingGroup> missing = new ArrayList<>();
        for (FoodGroup g : rules.foodGroups()) {
            int missed = (int) cur.stream().filter(d -> missingOf(d.analysis()).contains(g.key())).count();
            missing.add(new MissingGroup(g.key(), g.label(), AdviceService.groupWithExample(g), missed, recorded));
        }
        MissingGroup most = missing.stream().filter(m -> m.missedDays() > 0)
                .max(Comparator.comparingInt(MissingGroup::missedDays)
                        .thenComparing(m -> -missing.indexOf(m)))   // เท่ากัน → ลำดับใน config
                .orElse(null);
        List<Recommendation> recs = most == null ? List.of() : recommend(userId, most.key(), today);

        return new Trends(days, from, today, MAX_SCORE, points, recorded, recorded >= MIN_DAYS, average, change, bands(),
                missing, most, recs);
    }

    /**
     * 4 เมนูที่มีหมู่นั้น: มีรูป + ไม่อยู่ในรายการซ่อน (MenuIndex), ไม่มีอาหารที่แพ้, เรียงตามโปรไฟล์ความชอบ
     * (คะแนน tag) แล้วสุ่มแบบคงที่ต่อผู้ใช้ต่อวัน (หน้าเดิมไม่สลับไปมา), ชื่อสั้นไม่ซ้ำ
     */
    List<Recommendation> recommend(UUID userId, String group, LocalDate today) {
        Set<UUID> blocked = allergies.blockedMenus(userId);
        Map<String, Double> profile = profiles.profileFor(userId);
        long seed = Objects.hash(userId, today);
        List<MenuIndex.Menu> cands = menus.menus().values().stream()
                .filter(m -> m.groups().contains(group) && !blocked.contains(m.id())).toList();
        Map<UUID, Double> score = new HashMap<>();
        Map<UUID, Integer> tie = new HashMap<>();
        for (MenuIndex.Menu m : cands) {
            score.put(m.id(), m.tags().stream().mapToDouble(t -> profile.getOrDefault(t, 0d)).sum());
            tie.put(m.id(), new Random(seed ^ m.id().getMostSignificantBits() ^ m.id().getLeastSignificantBits()).nextInt());
        }
        List<MenuIndex.Menu> sorted = new ArrayList<>(cands);
        sorted.sort(Comparator.comparingDouble((MenuIndex.Menu m) -> -score.get(m.id())).thenComparingInt(m -> tie.get(m.id())));
        List<Recommendation> out = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (MenuIndex.Menu m : sorted) {
            if (out.size() >= RECOMMENDATIONS) break;
            if (!names.add(m.shortName())) continue;
            out.add(new Recommendation(m.id(), m.shortName(), m.menuName(), m.imageUrl(), m.groups()));
        }
        return out;
    }

    /** แถบสีพื้นหลัง: 2 ระดับบนสุดของ levels (≥80 good, 60–79 fair) + ที่เหลือ (low) */
    private List<Band> bands() {
        var levels = rules.props().levels();
        List<Band> out = new ArrayList<>();
        int top = MAX_SCORE;
        for (int i = 0; i < levels.size() && i < BAND_TONES.length; i++) {
            var l = levels.get(i);
            out.add(new Band(l.min(), top, BAND_TONES[i], l.label()));
            top = l.min() - 1;
        }
        if (top >= 0) out.add(new Band(0, top, "low", null));
        return out;
    }

    private Level level(int score) {
        var l = rules.level(score);
        return new Level(l.code(), l.label(), l.tone());
    }

    private static Double average(List<Day> days) {
        List<Integer> s = days.stream().map(d -> d.analysis().getTotalScore()).filter(Objects::nonNull).toList();
        return s.isEmpty() ? null : s.stream().mapToInt(Integer::intValue).average().orElse(0);
    }

    private static List<String> missingOf(EatingAnalysis a) {
        return a.getFoodGroups() == null ? List.of() : a.getFoodGroups().getOrDefault("missing", List.of());
    }
}
