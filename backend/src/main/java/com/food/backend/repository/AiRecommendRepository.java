package com.food.backend.repository;

import com.food.backend.service.airecommend.RotationPicker.Shown;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * ตาราง ai_recommend_history + ai_chat_usage (V15) — JDBC ตรง (UPSERT ... RETURNING แบบ atomic เหมือน SpinUsageRepository).
 * subject: ผู้ใช้ login = user_id, guest = anon_key (HMAC ของ Anonymous ID)
 */
@Repository
public class AiRecommendRepository {

    public enum SubjectType { USER, GUEST, IP }

    private static final int HISTORY_LIMIT = 5000;

    private final NamedParameterJdbcTemplate jdbc;

    public AiRecommendRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ---------------- ประวัติการแนะนำ ----------------

    /** ล่าสุดก่อน */
    public List<Shown> history(UUID userId, String anonKey) {
        String where = userId != null ? "user_id = :user" : "anon_key = :anon";
        return jdbc.query("SELECT recipe_id, created_at FROM ai_recommend_history WHERE " + where
                        + " ORDER BY created_at DESC LIMIT " + HISTORY_LIMIT,
                new MapSqlParameterSource("user", userId).addValue("anon", anonKey),
                (rs, i) -> new Shown(rs.getObject(1, UUID.class), rs.getObject(2, OffsetDateTime.class)));
    }

    /** ทุกเมนูในคำตอบเดียวกันใช้ created_at เดียวกัน (= คำตอบเดียว) */
    public void record(UUID userId, String anonKey, Collection<UUID> recipeIds, OffsetDateTime at) {
        for (UUID id : recipeIds) {
            jdbc.update("INSERT INTO ai_recommend_history (user_id, anon_key, recipe_id, created_at) VALUES (:user, :anon, :recipe, :at)",
                    new MapSqlParameterSource("user", userId).addValue("anon", userId == null ? anonKey : null)
                            .addValue("recipe", id).addValue("at", at));
        }
    }

    public int deleteGuestHistoryBefore(OffsetDateTime before) {
        return jdbc.update("DELETE FROM ai_recommend_history WHERE user_id IS NULL AND created_at < :before",
                new MapSqlParameterSource("before", before));
    }

    // ---------------- โควตา ----------------

    private static final String TRY_INCREMENT = """
            INSERT INTO ai_chat_usage (subject_type, subject_key, usage_date, count, updated_at)
            VALUES (:type, :key, :day, 1, now())
            ON CONFLICT (subject_type, subject_key, usage_date)
            DO UPDATE SET count = ai_chat_usage.count + 1, updated_at = now()
            WHERE ai_chat_usage.count < :limit
            RETURNING count
            """;

    public OptionalInt tryIncrement(SubjectType type, String key, LocalDate day, int limit) {
        if (limit <= 0) return OptionalInt.empty();
        List<Integer> rows = jdbc.queryForList(TRY_INCREMENT, params(type, key, day).addValue("limit", limit), Integer.class);
        return rows.isEmpty() ? OptionalInt.empty() : OptionalInt.of(rows.get(0));
    }

    public int currentCount(SubjectType type, String key, LocalDate day) {
        List<Integer> rows = jdbc.queryForList(
                "SELECT count FROM ai_chat_usage WHERE subject_type = :type AND subject_key = :key AND usage_date = :day",
                params(type, key, day), Integer.class);
        return rows.isEmpty() ? 0 : rows.get(0);
    }

    public int deleteUsageBefore(LocalDate day) {
        return jdbc.update("DELETE FROM ai_chat_usage WHERE usage_date < :day", new MapSqlParameterSource("day", day));
    }

    private static MapSqlParameterSource params(SubjectType type, String key, LocalDate day) {
        return new MapSqlParameterSource().addValue("type", type.name()).addValue("key", key).addValue("day", day);
    }
}
