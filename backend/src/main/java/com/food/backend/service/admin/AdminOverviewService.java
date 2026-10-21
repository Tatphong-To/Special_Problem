package com.food.backend.service.admin;

import com.food.backend.service.admin.AdminDataStatusService.DataStatus;
import com.food.backend.service.admin.AdminPrivacy.Metric;
import com.food.backend.service.admin.AdminPrivacy.RawSlice;
import com.food.backend.service.admin.AdminPrivacy.Slice;
import com.food.backend.service.recipe.RecipeImage;
import com.food.backend.service.recipe.RecipePresentation;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;

import static com.food.backend.service.admin.AdminPrivacy.realUser;

/**
 * หน้าหลักแอดมิน (/api/admin/overview): การ์ด 4 ใบ (+ % เทียบช่วงก่อนหน้าที่ยาวเท่ากัน), แนวโน้มรายวัน, เพศ, ช่วงอายุ,
 * อาหารยอดนิยม, กิจกรรมล่าสุด (ไม่ระบุตัว + การแก้ของแอดมิน), สถานะข้อมูล. ตัวนับการใช้งานแสดงจริง; คะแนนเฉลี่ย / เพศ / อายุ
 * ใช้กติกา "น้อยกว่า 5" ({@link AdminPrivacy});
 * ไม่นับบัญชี @example.com และผลวิเคราะห์สาธิต (is_demo). "แนะนำ" = เมนูที่สุ่มได้ + เมนูที่แชต AI แนะนำ (นับรายเมนู).
 */
@Service
public class AdminOverviewService {

    /** isNew = ช่วงก่อนเป็น 0 แต่ช่วงนี้มีค่า (แสดง "ใหม่" แทน %) */
    public record Card(Metric value, Double changePercent, Metric previous, boolean isNew) {
        static Card of(Metric value, Metric previous) {
            return new Card(value, AdminPrivacy.change(value, previous), previous, AdminPrivacy.isNew(value, previous));
        }
    }

    public record Cards(Card users, Card analyses, Card recommendations, Card averageScore) {
    }

    public record TrendPoint(LocalDate date, Metric newUsers, Metric analyses, Metric recommendations) {
    }

    public record TopMenu(int rank, UUID id, String name, String imageUrl, Metric count) {
    }

    /** kind = system (เหตุการณ์ไม่ระบุตัว รายวัน — ไม่มีเวลา) | admin (จาก audit log) */
    public record Activity(String kind, String icon, String title, String detail, LocalDate date, OffsetDateTime at) {
    }

    public record Overview(LocalDate from, LocalDate to, LocalDate previousFrom, LocalDate previousTo, Cards cards,
                           List<TrendPoint> trend, List<Slice> gender, List<Slice> age, List<TopMenu> topMenus,
                           List<Activity> activity, DataStatus dataStatus) {
    }

    /** ผลรวมของเหตุการณ์: รายวัน + ทั้งช่วง (count, จำนวนคนที่ทำ) */
    record Daily(Map<LocalDate, long[]> byDay, long total, long contributors) {
        long[] on(LocalDate d) {
            return byDay.getOrDefault(d, new long[]{0, 0});
        }
    }

    static final String BKK_DATE = "(%s AT TIME ZONE 'Asia/Bangkok')::date";
    private static final int ACTIVITY_LIMIT = 8;
    private static final int ACTIVITY_DAYS = 7;

    private final JdbcTemplate jdbc;
    private final AdminDataStatusService dataStatus;
    private final AdminAuditService audit;
    private final RecipePresentation presentation;

    public AdminOverviewService(JdbcTemplate jdbc, AdminDataStatusService dataStatus, AdminAuditService audit,
                                RecipePresentation presentation) {
        this.jdbc = jdbc;
        this.dataStatus = dataStatus;
        this.audit = audit;
        this.presentation = presentation;
    }

    public Overview overview(AdminRange range) {
        AdminRange prev = range.previous();
        Daily newUsers = newUsers(range), analyses = analyses(range), recs = recommendations(range);
        Daily prevAnalyses = analyses(prev), prevRecs = recommendations(prev);

        // ตัวนับการใช้งาน = ตัวเลขจริงเสมอ; คะแนนเฉลี่ย = กติกา "น้อยกว่า 5"
        Metric users = AdminPrivacy.count(totalUsersBefore(range.end()));
        Metric usersPrev = AdminPrivacy.count(totalUsersBefore(prev.end()));
        Metric an = AdminPrivacy.count(analyses.total());
        Metric anPrev = AdminPrivacy.count(prevAnalyses.total());
        Metric rc = AdminPrivacy.count(recs.total());
        Metric rcPrev = AdminPrivacy.count(prevRecs.total());
        Metric score = averageScore(range);
        Metric scorePrev = averageScore(prev);
        Cards cards = new Cards(
                Card.of(users, usersPrev), Card.of(an, anPrev), Card.of(rc, rcPrev), Card.of(score, scorePrev));

        List<TrendPoint> trend = new ArrayList<>();
        for (LocalDate d = range.from(); !d.isAfter(range.to()); d = d.plusDays(1)) {
            long[] nu = newUsers.on(d), a = analyses.on(d), r = recs.on(d);
            trend.add(new TrendPoint(d, AdminPrivacy.count(nu[0]), AdminPrivacy.count(a[0]), AdminPrivacy.count(r[0])));
        }

        return new Overview(range.from(), range.to(), prev.from(), prev.to(), cards, trend,
                gender(range.end()), age(range.end()), topMenus(range),
                activity(range, newUsers, analyses, recs), dataStatus.status());
    }

    // ---------- การ์ด / แนวโน้ม ----------

    long totalUsersBefore(OffsetDateTime end) {
        Long n = jdbc.queryForObject("SELECT count(*) FROM users u WHERE u.created_at < ? AND " + realUser("u"),
                Long.class, end);
        return n == null ? 0 : n;
    }

    Daily newUsers(AdminRange r) {
        return daily("""
                SELECT %s AS d, u.id::text AS who FROM users u
                WHERE u.created_at >= ? AND u.created_at < ? AND %s""".formatted(BKK_DATE.formatted("u.created_at"),
                realUser("u")), r.start(), r.end());
    }

    Daily analyses(AdminRange r) {
        return daily("""
                SELECT %s AS d, a.user_id::text AS who FROM eating_analysis a JOIN users u ON u.id = a.user_id
                WHERE a.status = 'DONE' AND NOT a.is_demo AND a.created_at >= ? AND a.created_at < ? AND %s"""
                .formatted(BKK_DATE.formatted("a.created_at"), realUser("u")), r.start(), r.end());
    }

    /** สุ่ม + แชต AI (guest นับด้วย anon_key) */
    Daily recommendations(AdminRange r) {
        String part = """
                SELECT %s AS d, coalesce(h.user_id::text, 'g:' || h.anon_key) AS who FROM %s h
                LEFT JOIN users u ON u.id = h.user_id
                WHERE h.created_at >= ? AND h.created_at < ? AND (h.user_id IS NULL OR %s)""";
        String spin = part.formatted(BKK_DATE.formatted("h.created_at"), "random_spin_history", realUser("u"));
        String ai = part.formatted(BKK_DATE.formatted("h.created_at"), "ai_recommend_history", realUser("u"));
        return daily(spin + " UNION ALL " + ai, r.start(), r.end(), r.start(), r.end());
    }

    /** rows (d, who) → รายวัน + ทั้งช่วง; GROUPING SETS ให้จำนวนคนทั้งช่วงที่ถูกต้อง (ไม่ใช่ผลรวมรายวัน) */
    private Daily daily(String rows, Object... args) {
        Map<LocalDate, long[]> byDay = new HashMap<>();
        long[] total = {0, 0};
        jdbc.query("SELECT d, count(*), count(DISTINCT who) FROM (" + rows + ") x GROUP BY GROUPING SETS ((d), ())",
                rs -> {
                    Date d = rs.getDate(1);
                    long[] v = {rs.getLong(2), rs.getLong(3)};
                    if (d == null) {
                        total[0] = v[0];
                        total[1] = v[1];
                    } else {
                        byDay.put(d.toLocalDate(), v);
                    }
                }, args);
        return new Daily(byDay, total[0], total[1]);
    }

    /** ค่าเฉลี่ย Behavior Score: ผลล่าสุดของแต่ละคนต่อวัน (เหมือน Dashboard ผู้ใช้) ที่ analysis_date อยู่ในช่วง */
    Metric averageScore(AdminRange r) {
        return jdbc.queryForObject("""
                SELECT avg(total_score), count(DISTINCT user_id) FROM (
                  SELECT DISTINCT ON (a.user_id, a.analysis_date) a.user_id, a.total_score
                  FROM eating_analysis a JOIN users u ON u.id = a.user_id
                  WHERE a.status = 'DONE' AND NOT a.is_demo AND a.total_score IS NOT NULL
                    AND a.analysis_date BETWEEN ? AND ? AND %s
                  ORDER BY a.user_id, a.analysis_date, a.created_at DESC) x""".formatted(realUser("u")),
                (rs, i) -> AdminPrivacy.average(rs.getObject(1) == null ? null : rs.getDouble(1), rs.getLong(2)),
                r.from(), r.to());
    }

    // ---------- ผู้ใช้ ----------

    List<Slice> gender(OffsetDateTime end) {
        Map<String, Long> n = new HashMap<>();
        jdbc.query("SELECT coalesce(u.gender, ''), count(*) FROM users u WHERE u.created_at < ? AND "
                + realUser("u") + " GROUP BY 1", rs -> { n.merge(rs.getString(1), rs.getLong(2), Long::sum); }, end);
        long other = n.entrySet().stream().filter(e -> !Set.of("female", "male", "").contains(e.getKey()))
                .mapToLong(Map.Entry::getValue).sum();
        return AdminPrivacy.breakdown(List.of(
                new RawSlice("female", "หญิง", n.getOrDefault("female", 0L)),
                new RawSlice("male", "ชาย", n.getOrDefault("male", 0L)),
                new RawSlice("other", "อื่น ๆ", other),
                new RawSlice("unknown", "ไม่ระบุ", n.getOrDefault("", 0L))));
    }

    List<Slice> age(OffsetDateTime end) {
        Map<String, Long> n = new HashMap<>();
        jdbc.query("""
                SELECT CASE WHEN u.age IS NULL THEN 'unknown' WHEN u.age < 18 THEN 'u18' WHEN u.age <= 25 THEN '18-25'
                            WHEN u.age <= 35 THEN '26-35' WHEN u.age <= 45 THEN '36-45' WHEN u.age <= 55 THEN '46-55'
                            ELSE '56+' END, count(*)
                FROM users u WHERE u.created_at < ? AND %s GROUP BY 1""".formatted(realUser("u")),
                rs -> { n.put(rs.getString(1), rs.getLong(2)); }, end);
        return AdminPrivacy.breakdown(List.of(
                new RawSlice("u18", "ต่ำกว่า 18", n.getOrDefault("u18", 0L)),
                new RawSlice("18-25", "18-25", n.getOrDefault("18-25", 0L)),
                new RawSlice("26-35", "26-35", n.getOrDefault("26-35", 0L)),
                new RawSlice("36-45", "36-45", n.getOrDefault("36-45", 0L)),
                new RawSlice("46-55", "46-55", n.getOrDefault("46-55", 0L)),
                new RawSlice("56+", "มากกว่า 55", n.getOrDefault("56+", 0L)),
                new RawSlice("unknown", "ไม่ระบุ", n.getOrDefault("unknown", 0L))));
    }

    // ---------- อาหารยอดนิยม ----------

    /** ถูกใจ + สุ่มได้ ในช่วง (ตัวนับการใช้งาน — ตัวเลขจริง) */
    List<TopMenu> topMenus(AdminRange r) {
        record Row(UUID id, long n, long who) {
        }
        List<Row> rows = jdbc.query("""
                SELECT recipe_id, count(*), count(DISTINCT who) FROM (
                  SELECT l.recipe_id, l.user_id::text AS who FROM user_recipe_likes l JOIN users u ON u.id = l.user_id
                  WHERE l.created_at >= ? AND l.created_at < ? AND %s
                  UNION ALL
                  SELECT h.recipe_id, coalesce(h.user_id::text, 'g:' || h.anon_key) FROM random_spin_history h
                  LEFT JOIN users u ON u.id = h.user_id
                  WHERE h.created_at >= ? AND h.created_at < ? AND (h.user_id IS NULL OR %s)) x
                GROUP BY recipe_id ORDER BY count(*) DESC, recipe_id LIMIT 5""".formatted(realUser("u"), realUser("u")),
                (rs, i) -> new Row(rs.getObject(1, UUID.class), rs.getLong(2), rs.getLong(3)),
                r.start(), r.end(), r.start(), r.end());
        if (rows.isEmpty()) return List.of();
        Map<UUID, String[]> recipes = new HashMap<>();
        jdbc.query(con -> {
            var ps = con.prepareStatement("SELECT r.menu_id, r.menu_name, coalesce(o.cdn_image_url, r.cdn_image_url) FROM recipe r "
                    + "LEFT JOIN recipe_override o ON o.menu_id = r.menu_id WHERE r.menu_id = ANY(?)");
            ps.setArray(1, con.createArrayOf("uuid", rows.stream().map(Row::id).toArray()));
            return ps;
        }, rs -> { recipes.put(rs.getObject(1, UUID.class), new String[]{rs.getString(2), rs.getString(3)}); });
        List<TopMenu> out = new ArrayList<>();
        for (Row row : rows) {
            String[] rec = recipes.get(row.id());
            if (rec == null) continue;
            out.add(new TopMenu(out.size() + 1, row.id(), presentation.shortName(row.id(), rec[0]),
                    RecipeImage.card(rec[1]), AdminPrivacy.count(row.n())));
        }
        return out;
    }

    // ---------- กิจกรรมล่าสุด ----------

    /** เหตุการณ์รายวันแบบไม่ระบุตัว (ไม่บอกเวลา) ช่วง 7 วันท้ายของช่วง + การแก้ไขของแอดมิน — ใหม่สุดก่อน */
    List<Activity> activity(AdminRange r, Daily newUsers, Daily analyses, Daily recs) {
        List<Activity> out = new ArrayList<>();
        LocalDate stop = r.to().minusDays(ACTIVITY_DAYS - 1L).isBefore(r.from()) ? r.from() : r.to().minusDays(ACTIVITY_DAYS - 1L);
        for (LocalDate d = r.to(); !d.isBefore(stop); d = d.minusDays(1)) {
            long[] nu = newUsers.on(d), a = analyses.on(d), rc = recs.on(d);
            if (nu[0] > 0) out.add(system("user", "ผู้ใช้สมัครใหม่", "ผู้ใช้ใหม่ " + AdminPrivacy.count(nu[0]).label()
                    + " คน", d));
            if (a[0] > 0) out.add(system("analysis", "มีการวิเคราะห์พฤติกรรมการกิน", "การวิเคราะห์ "
                    + AdminPrivacy.count(a[0]).label() + " ครั้ง", d));
            if (rc[0] > 0) out.add(system("recommend", "มีการแนะนำเมนู", "แนะนำเมนู "
                    + AdminPrivacy.count(rc[0]).label() + " ครั้ง (สุ่ม + แชต AI)", d));
        }
        for (AdminAuditService.Entry e : audit.recent(r.start(), r.end(), ACTIVITY_LIMIT)) {
            out.add(new Activity("admin", "admin", e.summary(), e.adminName() == null ? "โดยสคริปต์ของระบบ" : "โดย " + e.adminName(),
                    e.at().atZoneSameInstant(AdminRange.ZONE).toLocalDate(), e.at()));
        }
        // ลำดับ: วันใหม่สุดก่อน; ในวันเดียวกัน การแก้ของแอดมิน (มีเวลา) ก่อนเหตุการณ์รายวัน
        out.sort(Comparator.comparing(Activity::date).reversed()
                .thenComparing(a -> a.at() == null ? OffsetDateTime.MIN : a.at(), Comparator.reverseOrder()));
        return out.size() > ACTIVITY_LIMIT ? List.copyOf(out.subList(0, ACTIVITY_LIMIT)) : out;
    }

    private static Activity system(String icon, String title, String detail, LocalDate d) {
        return new Activity("system", icon, title, detail, d, null);
    }
}
