package com.food.backend.service.admin;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.exception.NotFoundException;
import com.food.backend.service.admin.AdminPrivacy.Metric;
import com.food.backend.service.recipe.DishType;
import com.food.backend.service.recipe.RecipeImage;
import com.food.backend.service.recipe.RecipePresentation;
import com.food.backend.service.recipe.RecommendableRecipes;
import com.food.backend.service.recipe.RecommendableRecipes.HiddenSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.*;

import static com.food.backend.service.admin.AdminPrivacy.realUser;

/**
 * หน้า /admin/menus (อ่านอย่างเดียว): ตารางเมนู + ตัวกรอง + รายละเอียด (ค่าต้นทาง / ค่าที่ทับ / ค่าที่ใช้จริง / แหล่งที่ซ่อน / ประวัติ).
 * เมนูมีไม่กี่ร้อย → โหลดทั้งหมดครั้งเดียวต่อคำขอ แล้วกรอง/เรียง/แบ่งหน้าในหน่วยความจำ.
 * ความนิยม = ถูกใจ + สุ่มได้ ตลอดเวลา (บัญชีจริง + guest) — ผ่านกติกา "น้อยกว่า 5"
 */
@Service
public class AdminMenuQueryService {

    public static final int MAX_PAGE_SIZE = 100;

    /** ตัวกรองของตาราง — null = ไม่กรอง */
    public record Filter(String q, String type, String status, String image, String sort, int page, int size) {
    }

    public record MenuRow(UUID id, String shortName, String sourceShortName, String menuName, String type, String imageUrl,
                          boolean hasImage, boolean recommended, boolean hidden, List<HiddenSource> hiddenSources,
                          String visibility, boolean edited, Metric popularity, OffsetDateTime updatedAt) {
    }

    public record Counts(long all, long recommended, long hidden, long adminHidden, long nonMeal, long suspect,
                         long noImage, long edited) {
    }

    public record MenuPage(List<MenuRow> items, int page, int size, long total, Counts counts, List<String> types) {
    }

    /** ค่าชุดหนึ่งของเมนู (ต้นทาง / ที่ทับ / ที่ใช้จริง) — imageUrl = ย่อสำหรับแสดง */
    public record Values(String shortName, List<String> tags, String imageUrl, JsonNode credit) {
    }

    public record OverrideInfo(String visibility, String visibilityReason, String shortName, List<String> tags,
                               String imageUrl, JsonNode credit, boolean imageUploaded, OffsetDateTime updatedAt,
                               String updatedBy) {
    }

    public record MenuDetail(UUID id, String menuName, String sourceUrl, OffsetDateTime scrapedAt, String type,
                             String nonMealCategory, boolean recommended, boolean hidden, List<HiddenSource> hiddenSources,
                             boolean fileHidden, Values source, OverrideInfo override, Values effective, Metric popularity,
                             List<AdminAuditService.Entry> history) {
    }

    /** หนึ่งเมนูพร้อมค่าทั้งหมดที่ต้องใช้ (ภายใน) */
    record Item(UUID id, String menuName, List<String> sourceTags, String sourceImage, String cdnSource, OffsetDateTime scrapedAt,
                String visibility, String reason, String overrideName, List<String> overrideTags, String overrideCdn,
                OffsetDateTime updatedAt, long popularity, long contributors) {
        List<String> tags() {
            return overrideTags != null ? overrideTags : sourceTags;
        }

        String cdn() {
            return overrideCdn != null ? overrideCdn : cdnSource;
        }

        boolean hasSourceImage() {
            return sourceImage != null && !sourceImage.isBlank();
        }
    }

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final RecommendableRecipes recommendable;
    private final RecipePresentation presentation;
    private final AdminAuditService audit;

    public AdminMenuQueryService(JdbcTemplate jdbc, ObjectMapper json, RecommendableRecipes recommendable,
                                 RecipePresentation presentation, AdminAuditService audit) {
        this.jdbc = jdbc;
        this.json = json;
        this.recommendable = recommendable;
        this.presentation = presentation;
        this.audit = audit;
    }

    public MenuPage list(Filter f) {
        int size = Math.max(1, Math.min(MAX_PAGE_SIZE, f.size() <= 0 ? 20 : f.size()));
        int page = Math.max(0, f.page());
        List<Item> all = load(null);
        String q = f.q() == null ? "" : f.q().strip().toLowerCase(Locale.ROOT);

        List<MenuRow> rows = new ArrayList<>();
        long rec = 0, hid = 0, adm = 0, non = 0, sus = 0, noImg = 0, ed = 0;
        for (Item it : all) {
            MenuRow row = row(it);
            if (row.recommended()) rec++;
            if (row.hidden()) hid++;
            if ("HIDDEN".equals(it.visibility())) adm++;
            if (recommendable.isNonMeal(it.id())) non++;
            if (recommendable.suspects().isExcluded(it.id())) sus++;
            if (!row.hasImage()) noImg++;
            if (row.edited()) ed++;
            if (!q.isEmpty() && !row.shortName().toLowerCase(Locale.ROOT).contains(q)
                    && !it.menuName().toLowerCase(Locale.ROOT).contains(q)) continue;
            if (f.type() != null && !f.type().isBlank() && !f.type().equals(row.type())) continue;
            if (!matchesStatus(f.status(), it, row)) continue;
            if ("has".equals(f.image()) && !row.hasImage()) continue;
            if ("none".equals(f.image()) && row.hasImage()) continue;
            rows.add(row);
        }
        Comparator<MenuRow> byName = Comparator.comparing(MenuRow::shortName).thenComparing(MenuRow::id);
        Map<UUID, Long> pop = new HashMap<>();
        all.forEach(it -> pop.put(it.id(), it.popularity()));
        rows.sort(switch (f.sort() == null ? "" : f.sort()) {
            case "popular" -> Comparator.comparing((MenuRow r) -> pop.getOrDefault(r.id(), 0L)).reversed().thenComparing(byName);
            case "updated" -> Comparator.comparing((MenuRow r) -> r.updatedAt() == null ? OffsetDateTime.MIN : r.updatedAt())
                    .reversed().thenComparing(byName);
            default -> byName;
        });
        int from = Math.min(rows.size(), page * size);
        List<MenuRow> items = List.copyOf(rows.subList(from, Math.min(rows.size(), from + size)));
        return new MenuPage(items, page, size, rows.size(), new Counts(all.size(), rec, hid, adm, non, sus, noImg, ed),
                DishType.ALL);
    }

    private boolean matchesStatus(String status, Item it, MenuRow row) {
        if (status == null || status.isBlank()) return true;
        return switch (status) {
            case "recommended" -> row.recommended();
            case "hidden" -> row.hidden();
            case "admin-hidden" -> "HIDDEN".equals(it.visibility());
            case "admin-shown" -> "SHOWN".equals(it.visibility());
            case "non-meal" -> recommendable.isNonMeal(it.id());
            case "suspect" -> recommendable.suspects().isExcluded(it.id());
            case "edited" -> row.edited();
            default -> throw new IllegalArgumentException("status ไม่ถูกต้อง: " + status);
        };
    }

    public MenuDetail detail(UUID id) {
        Item it = load(id).stream().findFirst().orElseThrow(() -> new NotFoundException("recipe"));
        Map<String, Object> extra = jdbc.queryForMap("""
                SELECT r.source_url, r.image_credit::text AS source_credit, o.image_credit::text AS override_credit,
                       o.image_backup::text AS backup, u.username AS updated_by
                FROM recipe r LEFT JOIN recipe_override o ON o.menu_id = r.menu_id LEFT JOIN users u ON u.id = o.updated_by
                WHERE r.menu_id = ?""", id);
        JsonNode sourceCredit = parse((String) extra.get("source_credit"));
        JsonNode overrideCredit = parse((String) extra.get("override_credit"));
        JsonNode backup = parse((String) extra.get("backup"));
        String sourceShort = presentation.shortName(it.menuName());
        MenuRow row = row(it);
        Values source = new Values(sourceShort, it.sourceTags(), RecipeImage.card(it.cdnSource()),
                it.cdnSource() == null ? null : sourceCredit);
        OverrideInfo override = it.visibility() == null && it.overrideName() == null && it.overrideTags() == null
                && it.overrideCdn() == null ? null
                : new OverrideInfo(it.visibility(), it.reason(), it.overrideName(), it.overrideTags(),
                RecipeImage.card(it.overrideCdn()), it.overrideCdn() == null ? null : overrideCredit,
                backup != null && backup.path("uploaded").asBoolean(false), it.updatedAt(), (String) extra.get("updated_by"));
        Values effective = new Values(row.shortName(), it.tags(), row.imageUrl(),
                it.overrideCdn() != null ? overrideCredit : it.cdnSource() == null ? null : sourceCredit);
        boolean fileHidden = recommendable.suspects().isExcluded(id) || recommendable.isNonMeal(id);
        return new MenuDetail(id, it.menuName(), RecipePresentation.safeHttpUrl((String) extra.get("source_url")), it.scrapedAt(),
                row.type(), recommendable.nonMealCategory(id), row.recommended(), row.hidden(), row.hiddenSources(),
                fileHidden, source, override, effective, row.popularity(),
                audit.forTarget(AdminAuditService.TARGET_RECIPE, id.toString(), 20));
    }

    private MenuRow row(Item it) {
        String shortName = it.overrideName() != null ? it.overrideName() : presentation.shortName(it.menuName());
        boolean hidden = recommendable.isHidden(it.id());
        String cdn = it.cdn();
        return new MenuRow(it.id(), shortName, presentation.shortName(it.menuName()), it.menuName(),
                DishType.of(new HashSet<>(it.tags()), shortName), RecipeImage.card(cdn), cdn != null,
                it.hasSourceImage() && !hidden, hidden, recommendable.hiddenSources(it.id()), it.visibility(),
                it.overrideName() != null || it.overrideTags() != null || it.overrideCdn() != null || it.visibility() != null,
                AdminPrivacy.events(it.popularity(), it.contributors()), it.updatedAt());
    }

    /** ทุกเมนู (id = null) หรือเมนูเดียว */
    List<Item> load(UUID only) {
        Map<UUID, long[]> pop = new HashMap<>();
        jdbc.query("""
                SELECT recipe_id, count(*), count(DISTINCT who) FROM (
                  SELECT l.recipe_id, l.user_id::text AS who FROM user_recipe_likes l JOIN users u ON u.id = l.user_id WHERE %s
                  UNION ALL
                  SELECT h.recipe_id, coalesce(h.user_id::text, 'g:' || h.anon_key) FROM random_spin_history h
                  LEFT JOIN users u ON u.id = h.user_id WHERE h.user_id IS NULL OR %s) x
                GROUP BY recipe_id""".formatted(realUser("u"), realUser("u")),
                rs -> { pop.put(rs.getObject(1, UUID.class), new long[]{rs.getLong(2), rs.getLong(3)}); });
        List<Item> out = new ArrayList<>();
        String sql = """
                SELECT r.menu_id, r.menu_name, r.tags::text, r.image_url, r.cdn_image_url, r.scraped_at,
                       o.visibility, o.visibility_reason, o.short_name, o.tags::text, o.cdn_image_url, o.updated_at
                FROM recipe r LEFT JOIN recipe_override o ON o.menu_id = r.menu_id""" + (only == null ? "" : " WHERE r.menu_id = ?");
        jdbc.query(sql, rs -> {
            UUID id = rs.getObject(1, UUID.class);
            long[] p = pop.getOrDefault(id, new long[]{0, 0});
            out.add(new Item(id, rs.getString(2), tags(rs.getString(3)), rs.getString(4), rs.getString(5),
                    rs.getObject(6, OffsetDateTime.class), rs.getString(7), rs.getString(8), rs.getString(9),
                    rs.getString(10) == null ? null : tags(rs.getString(10)), rs.getString(11),
                    rs.getObject(12, OffsetDateTime.class), p[0], p[1]));
        }, only == null ? new Object[0] : new Object[]{only});
        return out;
    }

    private List<String> tags(String text) {
        JsonNode n = parse(text);
        List<String> out = new ArrayList<>();
        if (n != null && n.isArray()) n.forEach(t -> out.add(t.asText()));
        return out;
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
