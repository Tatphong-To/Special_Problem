package com.food.backend.service.admin;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.config.AiRecommendProperties;
import com.food.backend.config.NonMealProperties;
import com.food.backend.config.RandomSpinProperties;
import com.food.backend.exception.FieldValidationException;
import com.food.backend.service.recipe.RecipeOverrides;
import com.food.backend.service.recipe.RecommendableRecipes;
import jakarta.annotation.PostConstruct;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * ค่าตั้งที่แอดมินแก้ได้ (app_setting, V21) — ไม่มีแถว = ค่าเริ่มต้นจาก application.yml / ai-recommend-rules.yml.
 * มีผลทันทีโดยไม่ต้อง restart: โควตาสุ่ม (SpinQuotaService) / แชต AI (AiChatService) อ่านทุกคำขอ, การซ่อนเมนูที่ไม่ใช่มื้ออาหาร
 * ส่งให้ RecommendableRecipes เป็น NonMealPolicy แล้วประกาศ RecipeOverrides.Changed (ล้างดัชนีแชต AI / ตัวกรอง).
 * เครื่องมือรูปใน scraper อ่านตาราง app_setting เดียวกัน (common.admin_settings)
 */
@Service
public class AppSettings implements RecommendableRecipes.NonMealPolicy {

    public static final String RANDOM_USER = "random.user-daily-limit";
    public static final String RANDOM_GUEST = "random.guest-daily-limit";
    public static final String AI_USER = "ai.user-daily-limit";
    public static final String AI_GUEST = "ai.guest-daily-limit";
    public static final String NON_MEAL_EXCLUDE = "non-meal.exclude";
    public static final String NON_MEAL_CATEGORIES = "non-meal.categories";
    public static final int MIN_QUOTA = 1;
    public static final int MAX_QUOTA = 100;

    /** type = int | bool | categories */
    public record Definition(String key, String group, String label, String hint, String type, Integer min, Integer max,
                             List<String> options) {
    }

    public record Setting(Definition definition, JsonNode value, JsonNode defaultValue, boolean overridden,
                          OffsetDateTime updatedAt, String updatedBy) {
    }

    private record Stored(JsonNode value, OffsetDateTime updatedAt, String updatedBy) {
    }

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final RandomSpinProperties random;
    private final AiRecommendProperties ai;
    private final NonMealProperties nonMeal;
    private final RecommendableRecipes recommendable;
    private final AdminAuditService audit;
    private final ApplicationEventPublisher events;
    private final List<Definition> definitions;
    private volatile Map<String, Stored> stored = Map.of();

    public AppSettings(JdbcTemplate jdbc, ObjectMapper json, RandomSpinProperties random, AiRecommendProperties ai,
                       NonMealProperties nonMeal, RecommendableRecipes recommendable, AdminAuditService audit,
                       ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.json = json;
        this.random = random;
        this.ai = ai;
        this.nonMeal = nonMeal;
        this.recommendable = recommendable;
        this.audit = audit;
        this.events = events;
        List<String> categories = List.copyOf(recommendable.nonMealCategoryCounts().keySet());
        this.definitions = List.of(
                new Definition(RANDOM_USER, "สุ่มเมนู", "โควตาต่อวัน — ผู้ใช้ที่เข้าสู่ระบบ", "ครั้ง/วัน/บัญชี", "int", MIN_QUOTA, MAX_QUOTA, null),
                new Definition(RANDOM_GUEST, "สุ่มเมนู", "โควตาต่อวัน — ผู้ใช้ทั่วไป (ไม่เข้าสู่ระบบ)", "ครั้ง/วัน/เบราว์เซอร์", "int", MIN_QUOTA, MAX_QUOTA, null),
                new Definition(AI_USER, "แชตแนะนำเมนู AI", "โควตาต่อวัน — ผู้ใช้ที่เข้าสู่ระบบ", "ข้อความ/วัน/บัญชี", "int", MIN_QUOTA, MAX_QUOTA, null),
                new Definition(AI_GUEST, "แชตแนะนำเมนู AI", "โควตาต่อวัน — ผู้ใช้ทั่วไป (ไม่เข้าสู่ระบบ)", "ข้อความ/วัน/เบราว์เซอร์", "int", MIN_QUOTA, MAX_QUOTA, null),
                new Definition(NON_MEAL_EXCLUDE, "เมนูที่ไม่ใช่มื้ออาหาร", "ซ่อนเมนูที่ไม่ใช่มื้ออาหารจากการแนะนำ",
                        "สุ่ม แบนเนอร์ แชต AI เมนูแนะนำ การ์ดหน้าแรก (ค้นหาเพิ่มมื้อและหน้าเมนูยังเห็น)", "bool", null, null, null),
                new Definition(NON_MEAL_CATEGORIES, "เมนูที่ไม่ใช่มื้ออาหาร", "ประเภทที่ซ่อน",
                        "มีผลเมื่อเปิดการซ่อน — ประเภทมาจาก non-meal-recipes.txt", "categories", null, null, categories));
    }

    @PostConstruct
    void init() {
        load();
        recommendable.usePolicy(this);
    }

    /** โหลดจาก DB ใหม่ + ล้าง cache ของการแนะนำ (เทสต์ที่ลบแถวตรง ๆ) */
    public void reload() {
        load();
        events.publishEvent(new RecipeOverrides.Changed());
    }

    private void load() {
        Map<String, Stored> next = new HashMap<>();
        jdbc.query("SELECT s.key, s.value::text, s.updated_at, u.username FROM app_setting s LEFT JOIN users u ON u.id = s.updated_by",
                rs -> {
                    try {
                        next.put(rs.getString(1), new Stored(json.readTree(rs.getString(2)),
                                rs.getObject(3, OffsetDateTime.class), rs.getString(4)));
                    } catch (JsonProcessingException e) {
                        // ค่าเสีย → ใช้ค่าเริ่มต้น
                    }
                });
        stored = Map.copyOf(next);
    }

    // ---------- ค่าที่ใช้จริง ----------

    public int randomUserLimit() {
        return intValue(RANDOM_USER, random.userDailyLimit());
    }

    public int randomGuestLimit() {
        return intValue(RANDOM_GUEST, random.guestDailyLimit());
    }

    public int aiUserLimit() {
        return intValue(AI_USER, ai.userDailyLimit());
    }

    public int aiGuestLimit() {
        return intValue(AI_GUEST, ai.guestDailyLimit());
    }

    @Override
    public boolean excluded() {
        Stored s = stored.get(NON_MEAL_EXCLUDE);
        return s != null && s.value().isBoolean() ? s.value().asBoolean() : nonMeal.exclude();
    }

    @Override
    public Set<String> hiddenCategories() {
        Stored s = stored.get(NON_MEAL_CATEGORIES);
        if (s == null || !s.value().isArray()) return Set.copyOf(recommendable.nonMealCategoryCounts().keySet());
        Set<String> out = new HashSet<>();
        s.value().forEach(v -> out.add(v.asText()));
        return Set.copyOf(out);
    }

    @Override
    public List<String> hiddenPreferences() {
        return nonMeal.hiddenPreferences();
    }

    private int intValue(String key, int fallback) {
        Stored s = stored.get(key);
        return s != null && s.value().canConvertToInt() ? s.value().asInt() : fallback;
    }

    // ---------- หน้าตั้งค่า ----------

    public List<Setting> list() {
        List<Setting> out = new ArrayList<>();
        for (Definition d : definitions) {
            Stored s = stored.get(d.key());
            out.add(new Setting(d, current(d.key()), defaultValue(d.key()), s != null, s == null ? null : s.updatedAt(),
                    s == null ? null : s.updatedBy()));
        }
        return out;
    }

    JsonNode current(String key) {
        return switch (key) {
            case RANDOM_USER -> json.valueToTree(randomUserLimit());
            case RANDOM_GUEST -> json.valueToTree(randomGuestLimit());
            case AI_USER -> json.valueToTree(aiUserLimit());
            case AI_GUEST -> json.valueToTree(aiGuestLimit());
            case NON_MEAL_EXCLUDE -> json.valueToTree(excluded());
            case NON_MEAL_CATEGORIES -> json.valueToTree(new TreeSet<>(hiddenCategories()));
            default -> throw new IllegalArgumentException(key);
        };
    }

    JsonNode defaultValue(String key) {
        return switch (key) {
            case RANDOM_USER -> json.valueToTree(random.userDailyLimit());
            case RANDOM_GUEST -> json.valueToTree(random.guestDailyLimit());
            case AI_USER -> json.valueToTree(ai.userDailyLimit());
            case AI_GUEST -> json.valueToTree(ai.guestDailyLimit());
            case NON_MEAL_EXCLUDE -> json.valueToTree(nonMeal.exclude());
            case NON_MEAL_CATEGORIES -> json.valueToTree(new TreeSet<>(recommendable.nonMealCategoryCounts().keySet()));
            default -> throw new IllegalArgumentException(key);
        };
    }

    /** แก้หลายค่าพร้อมกัน (ตรวจทุกค่าก่อน — ผิดข้อใดไม่บันทึกเลย, 400 รายช่อง); ค่าเท่าเดิมข้าม */
    @Transactional
    public List<Setting> update(UUID admin, Map<String, JsonNode> values, String reason) {
        if (values == null || values.isEmpty()) throw new IllegalArgumentException("ไม่มีค่าที่จะแก้");
        Map<String, String> errors = new LinkedHashMap<>();
        Map<String, JsonNode> clean = new LinkedHashMap<>();
        for (var e : values.entrySet()) {
            Definition d = definitions.stream().filter(x -> x.key().equals(e.getKey())).findFirst().orElse(null);
            if (d == null) {
                errors.put(e.getKey(), "ไม่มีค่าตั้งนี้");
                continue;
            }
            String err = validate(d, e.getValue());
            if (err != null) errors.put(d.key(), err);
            else clean.put(d.key(), normalize(d, e.getValue()));
        }
        if (!errors.isEmpty()) throw new FieldValidationException(errors);
        int changed = 0;
        for (var e : clean.entrySet()) {
            JsonNode before = current(e.getKey());
            if (before.equals(e.getValue())) continue;
            jdbc.update("""
                    INSERT INTO app_setting (key, value, updated_by, updated_at) VALUES (?, ?::jsonb, ?, now())
                    ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_by = EXCLUDED.updated_by, updated_at = now()""",
                    e.getKey(), e.getValue().toString(), admin);
            audit.record(admin, "SETTING_UPDATE", AdminAuditService.TARGET_SETTING, e.getKey(),
                    Map.of("value", before), Map.of("value", e.getValue()), reason);
            changed++;
        }
        if (changed == 0) throw new IllegalArgumentException("ไม่มีการเปลี่ยนแปลง");
        reloadAfterCommit();
        load();
        return list();
    }

    /** คืนค่าเริ่มต้น — keys ว่าง = ทุกค่าที่แก้ไว้ */
    @Transactional
    public List<Setting> reset(UUID admin, Collection<String> keys, String reason) {
        Set<String> want = keys == null || keys.isEmpty() ? new HashSet<>(stored.keySet()) : new HashSet<>(keys);
        for (String k : want) {
            if (definitions.stream().noneMatch(d -> d.key().equals(k))) throw new FieldValidationException(k, "ไม่มีค่าตั้งนี้");
        }
        int n = 0;
        for (String k : want) {
            if (!stored.containsKey(k)) continue;
            JsonNode before = current(k);
            jdbc.update("DELETE FROM app_setting WHERE key = ?", k);
            audit.record(admin, "SETTING_RESET", AdminAuditService.TARGET_SETTING, k, Map.of("value", before),
                    Map.of("value", defaultValue(k)), reason);
            n++;
        }
        if (n == 0) throw new IllegalArgumentException("ทุกค่าเป็นค่าเริ่มต้นอยู่แล้ว");
        reloadAfterCommit();
        load();
        return list();
    }

    private String validate(Definition d, JsonNode v) {
        if (v == null || v.isNull()) return "กรุณาระบุค่า";
        return switch (d.type()) {
            case "int" -> !v.isIntegralNumber() || v.asLong() < d.min() || v.asLong() > d.max()
                    ? "ต้องเป็นจำนวนเต็ม " + d.min() + "–" + d.max() : null;
            case "bool" -> v.isBoolean() ? null : "ต้องเป็นเปิด/ปิด";
            case "categories" -> {
                if (!v.isArray()) yield "ต้องเป็นรายการประเภท";
                for (JsonNode c : v) if (!c.isTextual() || !d.options().contains(c.asText())) yield "ไม่มีประเภท " + c.asText();
                yield null;
            }
            default -> "ชนิดค่าไม่รู้จัก";
        };
    }

    private JsonNode normalize(Definition d, JsonNode v) {
        if ("categories".equals(d.type())) {
            Set<String> s = new TreeSet<>();
            v.forEach(c -> s.add(c.asText()));
            return json.valueToTree(s);
        }
        return v;
    }

    /** หลัง commit: โหลดใหม่ + ล้าง cache ของการแนะนำ (RecommendableRecipes / ดัชนีแชต AI ฟัง event นี้) */
    private void reloadAfterCommit() {
        Runnable after = () -> {
            load();
            events.publishEvent(new RecipeOverrides.Changed());
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    after.run();
                }

                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) load();   // rollback → คืนค่าเดิมในหน่วยความจำ
                }
            });
        } else {
            after.run();
        }
    }
}
