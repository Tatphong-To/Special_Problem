package com.food.backend.service.admin;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.config.AnalysisProperties;
import com.food.backend.service.admin.AdminPrivacy.Metric;
import com.food.backend.service.admin.AdminPrivacy.RawSlice;
import com.food.backend.service.admin.AdminPrivacy.Slice;
import com.food.backend.service.analysis.AnalysisRules;
import com.food.backend.service.analysis.AnalysisService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.*;

import static com.food.backend.service.admin.AdminPrivacy.realUser;

/**
 * ภาพรวมการวิเคราะห์ (/admin/analysis) — สถิติรวมไม่ระบุตัวตามช่วงวันที่: คะแนนเฉลี่ย 4 ด้าน + รวม, สัดส่วนระดับคะแนน,
 * หมู่อาหารที่ขาดบ่อยที่สุด, แนวโน้มคะแนนเฉลี่ยรายวัน. ใช้ผลวิเคราะห์ล่าสุดของแต่ละคนต่อวัน (เหมือน Dashboard ผู้ใช้),
 * status DONE, ไม่นับ is_demo / บัญชี @example.com; ทุกตัวเลขผ่านกติกา "น้อยกว่า 5" (นับจากจำนวนคน)
 */
@Service
public class AdminAnalysisService {

    public record Area(String key, String label, Metric average, int max) {
    }

    public record MissingGroup(String key, String label, Metric people, Integer percent) {
    }

    public record DayPoint(LocalDate date, Metric average, Metric analyses) {
    }

    public record AnalysisOverview(LocalDate from, LocalDate to, Metric people, Metric analyses, Metric averageTotal,
                                   List<Area> areas, List<Slice> levels, List<MissingGroup> missingGroups,
                                   List<DayPoint> trend, int maxPerArea) {
    }

    /** ผลวิเคราะห์หนึ่งรายการ (ภายใน — ไม่ส่งออก) */
    record Row(UUID user, LocalDate date, int total, int beneficial, int limit, int sweetFatSalt, int pattern, String level,
               List<String> missing) {
    }

    private final JdbcTemplate jdbc;
    private final AnalysisRules rules;
    private final ObjectMapper json;

    public AdminAnalysisService(JdbcTemplate jdbc, AnalysisRules rules, ObjectMapper json) {
        this.jdbc = jdbc;
        this.rules = rules;
        this.json = json;
    }

    public AnalysisOverview overview(AdminRange range) {
        List<Row> rows = rows(range);
        long people = rows.stream().map(Row::user).distinct().count();
        int max = rules.props().scoring().maxPerCategory();

        Map<String, String> label = AnalysisService.CATEGORY_LABELS;
        List<Area> areas = List.of(
                area(AnalysisProperties.BENEFICIAL, label.get(AnalysisProperties.BENEFICIAL), rows, people, Row::beneficial, max),
                area(AnalysisProperties.LIMIT, label.get(AnalysisProperties.LIMIT), rows, people, Row::limit, max),
                area(AnalysisProperties.SWEET_FAT_SALT, label.get(AnalysisProperties.SWEET_FAT_SALT), rows, people, Row::sweetFatSalt, max),
                area(AnalysisProperties.PATTERN, label.get(AnalysisProperties.PATTERN), rows, people, Row::pattern, max));

        // ระดับคะแนน: นับผลวิเคราะห์ ซ่อนตามจำนวนคนในระดับนั้น
        List<RawSlice> levelSlices = new ArrayList<>();
        for (AnalysisProperties.Level l : rules.props().levels()) {
            List<Row> in = rows.stream().filter(r -> l.code().equals(r.level())).toList();
            levelSlices.add(new RawSlice(l.code(), l.label(), in.size(), in.stream().map(Row::user).distinct().count()));
        }
        List<Slice> levels = AdminPrivacy.breakdown(levelSlices, people);

        // หมู่อาหารที่ขาด: จำนวนคนที่เคยขาดหมู่นั้นในช่วงนี้ (อย่างน้อย 1 วัน) เรียงมากไปน้อย
        List<MissingGroup> missing = new ArrayList<>();
        for (AnalysisProperties.FoodGroup g : rules.foodGroups()) {
            long n = rows.stream().filter(r -> r.missing().contains(g.key())).map(Row::user).distinct().count();
            Metric m = people < AdminPrivacy.MIN_GROUP ? AdminPrivacy.people(0) : AdminPrivacy.people(n);
            missing.add(new MissingGroup(g.key(), g.label(), m, m.hidden() ? null : (int) Math.round(n * 100.0 / people)));
        }
        Map<String, Long> rank = new HashMap<>();
        for (AnalysisProperties.FoodGroup g : rules.foodGroups()) {
            rank.put(g.key(), rows.stream().filter(r -> r.missing().contains(g.key())).map(Row::user).distinct().count());
        }
        missing.sort(Comparator.comparing((MissingGroup g) -> rank.get(g.key())).reversed());

        List<DayPoint> trend = new ArrayList<>();
        for (LocalDate d = range.from(); !d.isAfter(range.to()); d = d.plusDays(1)) {
            LocalDate day = d;
            List<Row> on = rows.stream().filter(r -> r.date().equals(day)).toList();
            long who = on.stream().map(Row::user).distinct().count();
            trend.add(new DayPoint(d, AdminPrivacy.average(on.isEmpty() ? null : on.stream().mapToInt(Row::total).average().orElse(0), who),
                    AdminPrivacy.events(on.size(), who)));
        }

        Double avgTotal = rows.isEmpty() ? null : rows.stream().mapToInt(Row::total).average().orElse(0);
        return new AnalysisOverview(range.from(), range.to(), AdminPrivacy.people(people),
                AdminPrivacy.events(rows.size(), people), AdminPrivacy.average(avgTotal, people), areas, levels, missing,
                trend, max);
    }

    private static Area area(String key, String label, List<Row> rows, long people,
                             java.util.function.ToIntFunction<Row> score, int max) {
        Double avg = rows.isEmpty() ? null : rows.stream().mapToInt(score).average().orElse(0);
        return new Area(key, label, AdminPrivacy.average(avg, people), max);
    }

    /** ผลล่าสุดของแต่ละคนต่อวัน (analysis_date ในช่วง) */
    List<Row> rows(AdminRange r) {
        return jdbc.query("""
                SELECT DISTINCT ON (a.user_id, a.analysis_date) a.user_id, a.analysis_date, a.total_score,
                       coalesce(a.score_beneficial, 0), coalesce(a.score_limit, 0), coalesce(a.score_sweet_fat_salt, 0),
                       coalesce(a.score_pattern, 0), a.level, a.food_groups::text
                FROM eating_analysis a JOIN users u ON u.id = a.user_id
                WHERE a.status = 'DONE' AND NOT a.is_demo AND a.total_score IS NOT NULL
                  AND a.analysis_date BETWEEN ? AND ? AND %s
                ORDER BY a.user_id, a.analysis_date, a.created_at DESC""".formatted(realUser("u")),
                (rs, i) -> new Row(rs.getObject(1, UUID.class), rs.getDate(2).toLocalDate(), rs.getInt(3), rs.getInt(4),
                        rs.getInt(5), rs.getInt(6), rs.getInt(7), rs.getString(8), missing(rs.getString(9))),
                r.from(), r.to());
    }

    private List<String> missing(String foodGroups) {
        if (foodGroups == null) return List.of();
        try {
            JsonNode n = json.readTree(foodGroups).path("missing");
            List<String> out = new ArrayList<>();
            n.forEach(x -> out.add(x.asText()));
            return out;
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }
}
