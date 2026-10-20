package com.food.backend.service.recipe;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * ชั้นทับของแอดมิน (recipe_override, V20) ในหน่วยความจำ — อ่านทุกคำขอโดยไม่แตะ DB; โหลดใหม่ทันทีหลังแอดมินแก้ ({@link #reload})
 * แล้วประกาศ {@link Changed} ให้ cache อื่นล้าง (ดัชนีแชต AI, ตัวกรองการแนะนำ).
 * ทุกจุดที่อ่าน tag / ชื่อสั้น / รูปของเมนูต้องผ่านคลาสนี้: entity Recipe (RecipeOverrideListener), SQL ตรง (MenuFacts, ค้นหา ...)
 */
@Component
public class RecipeOverrides {

    /** ค่าที่ทับ — null = ใช้ค่าต้นทาง */
    public record Override(UUID menuId, String visibility, String visibilityReason, String shortName, JsonNode tags,
                           String cdnImageUrl, JsonNode imageCredit) {
        public boolean hidden() {
            return "HIDDEN".equals(visibility);
        }

        public boolean shown() {
            return "SHOWN".equals(visibility);
        }
    }

    /** ประกาศหลังโหลดใหม่ */
    public record Changed() {
    }

    private static final Logger log = LoggerFactory.getLogger(RecipeOverrides.class);

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final ApplicationEventPublisher events;
    private volatile Map<UUID, Override> byId = Map.of();

    public RecipeOverrides(JdbcTemplate jdbc, ObjectMapper json, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.json = json;
        this.events = events;
        load();
    }

    /** โหลดจาก DB ใหม่ + ประกาศ {@link Changed} (เรียกหลัง commit การแก้ของแอดมิน) */
    public void reload() {
        load();
        events.publishEvent(new Changed());
    }

    private void load() {
        Map<UUID, Override> next = new HashMap<>();
        jdbc.query("""
                SELECT menu_id, visibility, visibility_reason, short_name, tags::text, cdn_image_url, image_credit::text
                FROM recipe_override""", rs -> {
            UUID id = rs.getObject(1, UUID.class);
            next.put(id, new Override(id, rs.getString(2), rs.getString(3), rs.getString(4), parse(rs.getString(5)),
                    rs.getString(6), parse(rs.getString(7))));
        });
        byId = Map.copyOf(next);
        log.info("recipe overrides: {} menus ({} hidden, {} shown by admin)", next.size(),
                next.values().stream().filter(Override::hidden).count(), next.values().stream().filter(Override::shown).count());
    }

    public Override of(UUID id) {
        return id == null ? null : byId.get(id);
    }

    public boolean hiddenByAdmin(UUID id) {
        Override o = of(id);
        return o != null && o.hidden();
    }

    public boolean shownByAdmin(UUID id) {
        Override o = of(id);
        return o != null && o.shown();
    }

    public Set<UUID> hiddenIds() {
        return byId.values().stream().filter(Override::hidden).map(Override::menuId).collect(Collectors.toUnmodifiableSet());
    }

    public Set<UUID> shownIds() {
        return byId.values().stream().filter(Override::shown).map(Override::menuId).collect(Collectors.toUnmodifiableSet());
    }

    /** ชื่อสั้นที่แอดมินตั้ง — null = ใช้ชื่อที่ตัดจากชื่อบทความ */
    public String shortName(UUID id) {
        Override o = of(id);
        return o == null ? null : o.shortName();
    }

    public JsonNode tags(UUID id, JsonNode source) {
        Override o = of(id);
        return o != null && o.tags() != null ? o.tags() : source;
    }

    public String cdnImageUrl(UUID id, String source) {
        Override o = of(id);
        return o != null && o.cdnImageUrl() != null ? o.cdnImageUrl() : source;
    }

    public JsonNode imageCredit(UUID id, JsonNode source) {
        Override o = of(id);
        return o != null && o.cdnImageUrl() != null ? o.imageCredit() : source;
    }

    /** ผู้สมัครสุ่ม/แบนเนอร์ (JPQL projection ไม่ผ่าน entity listener) → tag / รูปที่ทับแล้ว */
    public java.util.List<com.food.backend.repository.RecipeRepository.BannerCandidate> apply(
            java.util.List<com.food.backend.repository.RecipeRepository.BannerCandidate> candidates) {
        if (byId.isEmpty()) return candidates;
        return candidates.stream().map(c -> of(c.id()) == null ? c
                : new com.food.backend.repository.RecipeRepository.BannerCandidate(c.id(), c.name(), c.imageUrl(),
                tags(c.id(), c.tags()), cdnImageUrl(c.id(), c.cdnImageUrl()))).toList();
    }

    /** tag ที่ทับ (ใช้รวมเข้ารายการ tag ทั้งหมด) */
    public Set<String> overrideTags() {
        return byId.values().stream().filter(o -> o.tags() != null)
                .flatMap(o -> { var out = new java.util.ArrayList<String>(); o.tags().forEach(t -> out.add(t.asText())); return out.stream(); })
                .collect(Collectors.toSet());
    }

    private JsonNode parse(String text) {
        if (text == null) return null;
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            return null;
        }
    }
}
