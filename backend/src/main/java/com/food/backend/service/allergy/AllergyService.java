package com.food.backend.service.allergy;

import com.fasterxml.jackson.databind.JsonNode;
import com.food.backend.exception.FieldValidationException;
import com.food.backend.repository.UserRepository;
import com.food.backend.service.recipe.RecipePresentation;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * อาหารที่แพ้: อ่าน/ตรวจค่าจาก users.allergies และหาเมนูที่ต้องตัด (สุ่ม, แบนเนอร์, แชต AI, เมนูแนะนำ, หน้าแรก)
 * หรือที่ต้องเตือน (หน้ารายละเอียดเมนู). ดัชนีวัตถุดิบของทุกเมนูเก็บในหน่วยความจำ (รีเฟรชทุก 10 นาที — ข้อมูลเมนูแทบไม่เปลี่ยน).
 */
@Service
public class AllergyService {

    private static final Duration INDEX_TTL = Duration.ofMinutes(10);

    private record MenuText(String shortName, List<String> ingredients) {
    }

    private final AllergenMatcher matcher;
    private final UserRepository users;
    private final JdbcTemplate jdbc;
    private final RecipePresentation presentation;
    private final Clock clock;

    private volatile Map<UUID, MenuText> index;
    private volatile Instant indexedAt = Instant.EPOCH;

    public AllergyService(AllergenMatcher matcher, UserRepository users, JdbcTemplate jdbc,
                          RecipePresentation presentation, Clock clock) {
        this.matcher = matcher;
        this.users = users;
        this.jdbc = jdbc;
        this.presentation = presentation;
        this.clock = clock;
    }

    public Allergies of(UUID userId) {
        if (userId == null) return Allergies.NONE;
        return users.findById(userId).map(u -> parse(u.getAllergies())).orElse(Allergies.NONE);
    }

    public AllergenMatcher matcher() {
        return matcher;
    }

    public Allergies parse(JsonNode node) {
        return Allergies.parse(node, matcher.keys());
    }

    /** เมนูที่ต้องตัดสำหรับผู้ใช้คนนี้ (ไม่ login / ไม่มีอาหารที่แพ้ → ว่าง) */
    public Set<UUID> blockedMenus(UUID userId) {
        return blockedMenus(of(userId));
    }

    /**
     * login → ค่าจาก DB เสมอ (ไม่สนค่าที่ส่งมา); guest → ค่าที่ส่งมากับคำขอ (ตรวจด้วย {@link #validate} แล้ว, ใช้ในหน่วยความจำเท่านั้น)
     */
    public Allergies effective(UUID userId, Allergies guest) {
        return userId != null ? of(userId) : guest == null ? Allergies.NONE : guest;
    }

    /** เมนูที่ต้องตัดสำหรับอาหารที่แพ้ชุดนี้ (ว่าง → ว่าง) */
    public Set<UUID> blockedMenus(Allergies a) {
        if (a == null || a.isEmpty()) return Set.of();
        Set<UUID> out = new HashSet<>();
        index().forEach((id, m) -> { if (matcher.blocked(m.shortName(), m.ingredients(), a)) out.add(id); });
        return out;
    }

    /**
     * อาหารที่แพ้ที่เป็นสาเหตุให้เมนูเหล่านี้ถูกตัด (แชต AI: "เมนูที่ตรงกับที่ขอมีกุ้งซึ่งคุณระบุว่าแพ้") —
     * เรียงตามจำนวนเมนูที่ตัด (มากก่อน) ไม่เกิน limit รายการ
     */
    public List<String> causes(UUID userId, Collection<UUID> menuIds, int limit) {
        return causes(of(userId), menuIds, limit);
    }

    public List<String> causes(Allergies a, Collection<UUID> menuIds, int limit) {
        if (a == null || a.isEmpty() || menuIds.isEmpty()) return List.of();
        Map<UUID, MenuText> idx = index();
        Map<String, Integer> count = new LinkedHashMap<>();
        for (UUID id : menuIds) {
            MenuText m = idx.get(id);
            if (m == null) continue;
            matcher.causes(m.shortName(), m.ingredients(), a).forEach(c -> count.merge(c, 1, Integer::sum));
        }
        List<String> out = new ArrayList<>(count.keySet());
        out.sort((x, y) -> Integer.compare(count.get(y), count.get(x)));   // stable → เท่ากันตามลำดับในโปรไฟล์
        return out.subList(0, Math.min(limit, out.size()));
    }

    /** หน้ารายละเอียดเมนู: วัตถุดิบ/คำที่ตรงกับอาหารที่แพ้ (ไม่มี → ว่าง) */
    public List<String> matchesFor(UUID userId, UUID menuId, String menuName, List<String> ingredients) {
        Allergies a = of(userId);
        if (a.isEmpty()) return List.of();
        return matcher.matches(presentation.shortName(menuId, menuName), ingredients, a);
    }

    /** ตรวจค่าที่ผู้ใช้ส่งมา (key มาตรฐาน + ข้อความเอง) → ค่าที่จะเก็บ; ผิด → 400 field "allergies" */
    public Allergies validate(List<String> keys, List<String> custom) {
        Set<String> k = new LinkedHashSet<>();
        for (String key : keys == null ? List.<String>of() : keys) {
            if (key == null || !matcher.keys().contains(key.strip())) {
                throw new FieldValidationException("allergies", "ไม่รู้จักอาหารที่แพ้: " + key);
            }
            k.add(key.strip());
        }
        Set<String> c = new LinkedHashSet<>();
        int maxLen = matcher.props().customMaxLength();
        for (String s : custom == null ? List.<String>of() : custom) {
            String v = s == null ? "" : s.strip().replaceAll("\\s+", " ");
            if (v.isEmpty()) continue;
            if (v.codePointCount(0, v.length()) > maxLen) {
                throw new FieldValidationException("allergies", "อาหารที่แพ้แต่ละรายการยาวไม่เกิน " + maxLen + " ตัวอักษร");
            }
            c.add(v);
        }
        int maxItems = matcher.props().customMaxItems();
        if (c.size() > maxItems) {
            throw new FieldValidationException("allergies", "เพิ่มอาหารที่แพ้เองได้ไม่เกิน " + maxItems + " รายการ");
        }
        return new Allergies(new ArrayList<>(k), new ArrayList<>(c));
    }

    /** ชื่อสั้นของเมนูเปลี่ยน (แอดมินแก้) → สร้างดัชนีใหม่ครั้งถัดไป */
    @org.springframework.context.event.EventListener(com.food.backend.service.recipe.RecipeOverrides.Changed.class)
    public void invalidateIndex() {
        index = null;
    }

    private Map<UUID, MenuText> index() {
        Instant now = clock.instant();
        Map<UUID, MenuText> cur = index;
        if (cur != null && Duration.between(indexedAt, now).compareTo(INDEX_TTL) < 0) return cur;
        Map<UUID, List<String>> ings = new HashMap<>();
        jdbc.query("""
                SELECT ri.menu_id, m.name FROM recipe_ingredient ri
                JOIN ingredient_master m ON m.id = ri.ingredient_id ORDER BY ri.menu_id, ri.position""",
                rs -> { ings.computeIfAbsent(rs.getObject(1, UUID.class), x -> new ArrayList<>()).add(rs.getString(2)); });
        Map<UUID, MenuText> next = new HashMap<>();
        jdbc.query("SELECT menu_id, menu_name FROM recipe", rs -> {
            UUID id = rs.getObject(1, UUID.class);
            next.put(id, new MenuText(presentation.shortName(id, rs.getString(2)), ings.getOrDefault(id, List.of())));
        });
        index = next;
        indexedAt = now;
        return next;
    }
}
