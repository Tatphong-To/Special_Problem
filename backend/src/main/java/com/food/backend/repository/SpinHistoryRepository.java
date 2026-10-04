package com.food.backend.repository;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * ตาราง `random_spin_history` (V9/V10) — ผลการสุ่มแต่ละครั้งของบัญชี (user_id) หรือ guest (anon_key = HMAC ของ
 * Anonymous ID). มีอย่างใดอย่างหนึ่งเท่านั้น. ไม่มี preference ของ guest.
 */
@Repository
public class SpinHistoryRepository {

    /** เจ้าของผลการสุ่ม: userId หรือ anonKey (อีกค่าเป็น null) */
    public record Owner(UUID userId, String anonKey) {
        public static Owner user(UUID id) {
            return new Owner(id, null);
        }

        public static Owner guest(String anonKey) {
            return new Owner(null, anonKey);
        }
    }

    public record Entry(UUID id, UUID userId, UUID recipeId, OffsetDateTime createdAt) {
    }

    private static final String OWNER_WHERE =
            "(CAST(:userId AS uuid) IS NOT NULL AND user_id = CAST(:userId AS uuid)) "
                    + "OR (CAST(:anonKey AS text) IS NOT NULL AND anon_key = CAST(:anonKey AS text))";

    private final NamedParameterJdbcTemplate jdbc;

    public SpinHistoryRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public UUID insert(Owner owner, UUID recipeId, OffsetDateTime at) {
        return jdbc.queryForObject(
                "INSERT INTO random_spin_history (user_id, anon_key, recipe_id, created_at) "
                        + "VALUES (:userId, :anonKey, :recipeId, :at) RETURNING id",
                owner(owner).addValue("recipeId", recipeId).addValue("at", at), UUID.class);
    }

    /** recipe ที่เจ้าของคนนี้สุ่มได้ตั้งแต่ {@code since} */
    public Set<UUID> recentRecipeIds(Owner owner, OffsetDateTime since) {
        return new HashSet<>(jdbc.queryForList(
                "SELECT DISTINCT recipe_id FROM random_spin_history WHERE (" + OWNER_WHERE + ") AND created_at >= :since",
                owner(owner).addValue("since", since), UUID.class));
    }

    /** ผลล่าสุดในช่วง [from, to) ของเจ้าของคนนี้ */
    public Optional<Entry> latestBetween(Owner owner, OffsetDateTime from, OffsetDateTime to) {
        List<Entry> rows = jdbc.query(
                "SELECT id, user_id, recipe_id, created_at FROM random_spin_history WHERE (" + OWNER_WHERE + ") "
                        + "AND created_at >= :from AND created_at < :to ORDER BY created_at DESC, id DESC LIMIT 1",
                owner(owner).addValue("from", from).addValue("to", to),
                (rs, i) -> new Entry(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
                        rs.getObject("recipe_id", UUID.class), rs.getObject("created_at", OffsetDateTime.class)));
        return rows.stream().findFirst();
    }

    public Optional<Entry> findById(UUID id) {
        return jdbc.query("SELECT id, user_id, recipe_id, created_at FROM random_spin_history WHERE id = :id",
                new MapSqlParameterSource("id", id),
                (rs, i) -> new Entry(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
                        rs.getObject("recipe_id", UUID.class), rs.getObject("created_at", OffsetDateTime.class)))
                .stream().findFirst();
    }

    public int deleteGuestOlderThan(OffsetDateTime before) {
        return jdbc.update("DELETE FROM random_spin_history WHERE anon_key IS NOT NULL AND created_at < :before",
                new MapSqlParameterSource("before", before));
    }

    private static MapSqlParameterSource owner(Owner o) {
        return new MapSqlParameterSource().addValue("userId", o.userId()).addValue("anonKey", o.anonKey());
    }
}
