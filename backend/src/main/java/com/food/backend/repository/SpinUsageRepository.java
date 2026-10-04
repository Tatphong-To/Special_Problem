package com.food.backend.repository;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.OptionalInt;

/**
 * ตาราง `random_spin_usage` (V9). ใช้ JDBC ตรงเพราะต้องการ UPSERT ... RETURNING แบบ atomic
 * (JPA derived query ทำไม่ได้). ทำงานใน transaction เดียวกับ JPA (Spring ผูก connection ให้).
 */
@Repository
public class SpinUsageRepository {

    public enum SubjectType { USER, GUEST, IP }

    /**
     * +1 แบบ atomic เมื่อยังไม่ถึง limit: แถวใหม่ = 1, แถวเดิมบวกเฉพาะเมื่อ count < limit.
     * request พร้อมกันบนแถวเดียวกันจะต่อคิวที่ row lock ของ ON CONFLICT DO UPDATE แล้วตรวจ WHERE กับค่าล่าสุด
     * → ไม่มีทางเกิน limit (ไม่อ่านก่อนแล้วค่อยเขียน).
     *
     * @return count ใหม่ หรือ empty ถ้าเต็มแล้ว (ไม่มีการเปลี่ยนแปลง)
     */
    private static final String TRY_INCREMENT = """
            INSERT INTO random_spin_usage (subject_type, subject_key, usage_date, count, updated_at)
            VALUES (:type, :key, :day, 1, now())
            ON CONFLICT (subject_type, subject_key, usage_date)
            DO UPDATE SET count = random_spin_usage.count + 1, updated_at = now()
            WHERE random_spin_usage.count < :limit
            RETURNING count
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public SpinUsageRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public OptionalInt tryIncrement(SubjectType type, String key, LocalDate day, int limit) {
        if (limit <= 0) {
            return OptionalInt.empty();
        }
        List<Integer> rows = jdbc.queryForList(TRY_INCREMENT, params(type, key, day).addValue("limit", limit),
                Integer.class);
        return rows.isEmpty() ? OptionalInt.empty() : OptionalInt.of(rows.get(0));
    }

    public int currentCount(SubjectType type, String key, LocalDate day) {
        List<Integer> rows = jdbc.queryForList(
                "SELECT count FROM random_spin_usage WHERE subject_type = :type AND subject_key = :key AND usage_date = :day",
                params(type, key, day), Integer.class);
        return rows.isEmpty() ? 0 : rows.get(0);
    }

    public int deleteOlderThan(LocalDate day) {
        return jdbc.update("DELETE FROM random_spin_usage WHERE usage_date < :day",
                new MapSqlParameterSource("day", day));
    }

    private static MapSqlParameterSource params(SubjectType type, String key, LocalDate day) {
        return new MapSqlParameterSource()
                .addValue("type", type.name())
                .addValue("key", key)
                .addValue("day", day);
    }
}
