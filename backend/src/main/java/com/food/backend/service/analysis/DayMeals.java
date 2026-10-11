package com.food.backend.service.analysis;

import com.food.backend.service.recipe.RecipeImage;
import com.food.backend.domain.activity.UserMealLog;
import com.food.backend.domain.recipe.Recipe;
import com.food.backend.domain.recipe.UserRecipeLike;
import com.food.backend.exception.FieldValidationException;
import com.food.backend.exception.NotFoundException;
import com.food.backend.repository.RecipeRepository;
import com.food.backend.repository.UserMealLogRepository;
import com.food.backend.repository.UserRecipeLikeRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * รายการมื้ออาหารของวันหนึ่ง (วันไทย) ที่ใช้ทั้งหน้าตรวจสอบเมนูและตอนวิเคราะห์:
 * เมนูที่ถูกใจวันนั้น (LIKE) + เมนูที่เพิ่มเอง (MANUAL) − รายการที่ผู้ใช้ลบ, มื้อ = ที่ผู้ใช้เลือก หรือตามเวลาที่กดถูกใจ.
 * การแก้เก็บใน user_meal_log (V16) — ลบรายการ LIKE ไม่ยกเลิกการถูกใจ. id ของรายการ = id ของการถูกใจ (LIKE) หรือของแถว log (MANUAL)
 */
@Component
public class DayMeals {

    public static final String LIKE = UserMealLog.LIKE;
    public static final String MANUAL = UserMealLog.MANUAL;

    /** at = เวลาที่กดถูกใจ / เวลาที่เพิ่ม */
    public record Entry(UUID id, String source, UUID recipeId, String menuName, String imageUrl, OffsetDateTime at,
                        String slot) {
    }

    private final UserRecipeLikeRepository likes;
    private final UserMealLogRepository logs;
    private final RecipeRepository recipes;
    private final AnalysisRules rules;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public DayMeals(UserRecipeLikeRepository likes, UserMealLogRepository logs, RecipeRepository recipes,
                    AnalysisRules rules, JdbcTemplate jdbc, Clock clock) {
        this.likes = likes;
        this.logs = logs;
        this.recipes = recipes;
        this.rules = rules;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    // ---------------- อ่าน ----------------

    /** รายการที่แก้แล้ว เรียงตามมื้อ (เช้า → ดึก) แล้วตามเวลา */
    @Transactional(readOnly = true)
    public List<Entry> of(UUID userId, LocalDate date) {
        List<Entry> out = new ArrayList<>();
        List<UserRecipeLike> liked = likedOn(userId, date);
        Map<UUID, UserMealLog> edits = liked.isEmpty() ? Map.of()
                : logs.findByLikeIdIn(liked.stream().map(UserRecipeLike::getId).toList()).stream()
                .collect(Collectors.toMap(UserMealLog::getLikeId, Function.identity()));
        for (UserRecipeLike l : liked) {
            UserMealLog e = edits.get(l.getId());
            if (e != null && e.isExcluded()) continue;
            String slot = e != null && e.getMealSlot() != null ? e.getMealSlot() : rules.mealSlot(l.getCreatedAt()).key();
            Recipe r = l.getRecipe();
            out.add(new Entry(l.getId(), LIKE, r.getMenuId(), r.getMenuName(), RecipeImage.card(r.getCdnImageUrl()), l.getCreatedAt(), slot));
        }
        List<UserMealLog> manual = logs.findManual(userId, date).stream()
                .filter(m -> !m.isExcluded() && m.getMenuId() != null).toList();
        Map<UUID, Recipe> byId = recipes.findAllById(manual.stream().map(UserMealLog::getMenuId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Recipe::getMenuId, Function.identity()));
        for (UserMealLog m : manual) {
            Recipe r = byId.get(m.getMenuId());
            if (r == null) continue;
            out.add(new Entry(m.getId(), MANUAL, r.getMenuId(), r.getMenuName(), RecipeImage.card(r.getCdnImageUrl()), m.getConsumedAt(),
                    m.getMealSlot()));
        }
        out.sort(Comparator.comparingInt((Entry e) -> rules.slotOrder(e.slot()))
                .thenComparing(Entry::at).thenComparing(Entry::id));
        return out;
    }

    /** เมนูที่เพิ่มเองที่ยังอยู่ในรายการของวันนั้น */
    @Transactional(readOnly = true)
    public int manualCount(UUID userId, LocalDate date) {
        return (int) logs.findManual(userId, date).stream().filter(m -> !m.isExcluded()).count();
    }

    public int manualLimit() {
        int n = rules.props().manualMealsPerDay();
        return n > 0 ? n : 10;
    }

    public LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), AnalysisRules.ZONE);
    }

    /** วันนี้ย้อนหลังไม่เกิน review-days วัน (รวมวันนี้) — ไม่งั้น 400 field "date" */
    public LocalDate checkDate(LocalDate d) {
        LocalDate t = today();
        if (d == null || d.isAfter(t) || d.isBefore(t.minusDays(rules.props().reviewDays() - 1L))) {
            throw new FieldValidationException("date",
                    "เลือกวันที่ได้ตั้งแต่วันนี้ย้อนหลังไม่เกิน " + rules.props().reviewDays() + " วัน");
        }
        return d;
    }

    // ---------------- แก้ไข ----------------

    /** เพิ่มเมนูที่กิน (MANUAL) → คืนวันที่ของรายการ */
    @Transactional
    public LocalDate add(UUID userId, LocalDate date, UUID recipeId, String slot) {
        LocalDate d = checkDate(date);
        checkSlot(slot);
        if (recipeId == null || !recipes.existsById(recipeId)) {
            throw new FieldValidationException("recipeId", "ไม่พบเมนูนี้ในระบบ");
        }
        lockUser(userId);
        if (manualCount(userId, d) >= manualLimit()) {
            throw new FieldValidationException("recipeId", "เพิ่มเมนูเองได้ไม่เกิน " + manualLimit() + " รายการต่อวัน");
        }
        checkNotDuplicate(userId, d, null, recipeId, slot);
        UserMealLog m = new UserMealLog();
        m.setUserId(userId);
        m.setMenuId(recipeId);
        m.setConsumedDate(d);
        m.setConsumedAt(OffsetDateTime.now(clock));
        m.setMealSlot(slot);
        m.setSource(MANUAL);
        logs.save(m);
        return d;
    }

    /**
     * เปลี่ยนมื้อ (slot) และ/หรือ ลบ/คืนรายการ (excluded) — null = ไม่เปลี่ยน. รายการของคนอื่น / ไม่มี → 404.
     * คืนวันที่ของรายการ
     */
    @Transactional
    public LocalDate update(UUID userId, UUID itemId, String slot, Boolean excluded) {
        if (slot == null && excluded == null) throw new FieldValidationException("mealSlot", "ไม่มีสิ่งที่ต้องแก้ไข");
        if (slot != null) checkSlot(slot);
        lockUser(userId);

        UserMealLog manual = logs.findByIdAndUserId(itemId, userId).filter(m -> MANUAL.equals(m.getSource())).orElse(null);
        if (manual != null) {
            LocalDate d = checkDate(manual.getConsumedDate());
            boolean nowExcluded = excluded != null ? excluded : manual.isExcluded();
            String nowSlot = slot != null ? slot : manual.getMealSlot();
            if (!nowExcluded) {
                if (manual.isExcluded() && manualCount(userId, d) >= manualLimit()) {
                    throw new FieldValidationException("recipeId", "เพิ่มเมนูเองได้ไม่เกิน " + manualLimit() + " รายการต่อวัน");
                }
                checkNotDuplicate(userId, d, itemId, manual.getMenuId(), nowSlot);
            }
            manual.setExcluded(nowExcluded);
            manual.setMealSlot(nowSlot);
            logs.save(manual);
            return d;
        }

        UserRecipeLike like = likes.findOwn(itemId, userId).orElseThrow(() -> new NotFoundException("meal"));
        LocalDate d = checkDate(LocalDate.ofInstant(like.getCreatedAt().toInstant(), AnalysisRules.ZONE));
        UserMealLog edit = logs.findByLikeId(like.getId()).orElseGet(() -> {
            UserMealLog m = new UserMealLog();
            m.setUserId(userId);
            m.setMenuId(like.getRecipe().getMenuId());
            m.setConsumedDate(d);
            m.setConsumedAt(like.getCreatedAt());
            m.setSource(LIKE);
            m.setLikeId(like.getId());
            return m;
        });
        boolean nowExcluded = excluded != null ? excluded : edit.isExcluded();
        if (slot != null) edit.setMealSlot(slot);
        if (!nowExcluded) {
            String nowSlot = edit.getMealSlot() != null ? edit.getMealSlot() : rules.mealSlot(like.getCreatedAt()).key();
            checkNotDuplicate(userId, d, itemId, like.getRecipe().getMenuId(), nowSlot);
        }
        edit.setExcluded(nowExcluded);
        logs.save(edit);
        return d;
    }

    // ---------------- helpers ----------------

    List<UserRecipeLike> likedOn(UUID userId, LocalDate date) {
        OffsetDateTime from = date.atStartOfDay(AnalysisRules.ZONE).toOffsetDateTime();
        return likes.findByUserBetween(userId, from, from.plusDays(1));
    }

    private void checkSlot(String slot) {
        if (!rules.isSlot(slot)) throw new FieldValidationException("mealSlot", "กรุณาเลือกมื้อ");
    }

    /** เมนูเดียวกันซ้ำในวันเดียวได้ถ้าต่างมื้อ */
    private void checkNotDuplicate(UUID userId, LocalDate d, UUID self, UUID recipeId, String slot) {
        boolean dup = of(userId, d).stream()
                .anyMatch(e -> !e.id().equals(self) && e.recipeId().equals(recipeId) && e.slot().equals(slot));
        if (dup) {
            throw new FieldValidationException("mealSlot", "มีเมนูนี้ใน" + rules.mealSlotLabel(slot) + "แล้ว");
        }
    }

    /** แก้รายการของผู้ใช้คนเดียวกันทีละคำขอ (กันเพิ่มเกินโควตาจากการกดพร้อมกัน) */
    private void lockUser(UUID userId) {
        jdbc.queryForList("SELECT id FROM users WHERE id = ? FOR UPDATE", userId);
    }
}
