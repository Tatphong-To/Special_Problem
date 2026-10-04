package com.food.backend.service.airecommend;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * ลำดับการเลือกเมนูจาก pool ให้ผู้ใช้คนหนึ่ง (deterministic เมื่อกำหนด Random):
 * <ol>
 *   <li>เมนูที่ยังไม่เคยแนะนำ → สุ่มจากกลุ่มนี้ก่อนเสมอ (ถ้าพอ ตัวเลือกทั้งหมดมาจากกลุ่มนี้)</li>
 *   <li>ไม่พอ → วนรอบใหม่: เติมจากเมนูที่เคยแนะนำ ตัดช่วงพัก (K เมนูล่าสุด) ออก เรียงจากเห็นนานที่สุด
 *       แล้วสุ่มจากครึ่งที่เก่ากว่าก่อน (คละ ไม่เรียงตามลำดับเดิม)</li>
 *   <li>ไม่พอ → ลดช่วงพักลง แต่ไม่ซ้ำกับเมนูในคำตอบก่อนหน้าทันที</li>
 *   <li>pool เล็กกว่าจำนวนที่ขอ → ทุกเมนูใน pool ลำดับสุ่ม + notice</li>
 * </ol>
 * ในผลลัพธ์ไม่มีเมนูซ้ำ
 */
public class RotationPicker {

    public static final String NOTICE_NEW_ROUND = "แนะนำเมนูในหัวข้อนี้ครบแล้ว ขอวนมาแนะนำอีกรอบนะ";
    public static final String NOTICE_SMALL_POOL = "หัวข้อนี้มีแค่ %d เมนู";

    /** เมนูที่เคยแสดงให้ผู้ใช้คนนี้ (createdAt เดียวกัน = คำตอบเดียวกัน) */
    public record Shown(UUID recipeId, OffsetDateTime at) {
    }

    /**
     * @param candidates ตัวเลือกเรียงตามลำดับความสำคัญ (count + extra ตัวแรกส่งให้ LLM)
     * @param mandatory  เมนูที่ยังไม่เคยแนะนำซึ่งต้องอยู่ในคำตอบ (กรณีที่ยังไม่เคยแนะนำมีน้อยกว่าจำนวนที่ขอ)
     * @param count      จำนวนที่จะแสดงจริง (pool เล็ก → เท่าขนาด pool)
     */
    public record Selection(List<UUID> candidates, Set<UUID> mandatory, int count, List<String> notices,
                            boolean rotated) {
    }

    private final int cooldownMax;

    public RotationPicker(int cooldownMax) {
        this.cooldownMax = cooldownMax;
    }

    public Selection pick(List<UUID> pool, List<Shown> history, int count, int extra, Random random) {
        List<String> notices = new ArrayList<>();
        List<UUID> poolList = new ArrayList<>(new LinkedHashSet<>(pool));
        if (poolList.isEmpty()) return new Selection(List.of(), Set.of(), 0, notices, false);

        Map<UUID, OffsetDateTime> last = new HashMap<>();
        Map<UUID, Integer> times = new HashMap<>();
        OffsetDateTime latestAt = null;
        for (Shown s : history) {
            last.merge(s.recipeId(), s.at(), (a, b) -> a.isAfter(b) ? a : b);
            times.merge(s.recipeId(), 1, Integer::sum);
            if (latestAt == null || s.at().isAfter(latestAt)) latestAt = s.at();
        }
        final OffsetDateTime prevAt = latestAt;
        Set<UUID> previousAnswer = new HashSet<>();
        if (prevAt != null) history.stream().filter(s -> s.at().equals(prevAt)).forEach(s -> previousAnswer.add(s.recipeId()));

        if (poolList.size() < count) {
            Collections.shuffle(poolList, random);
            notices.add(String.format(NOTICE_SMALL_POOL, poolList.size()));
            return new Selection(poolList, Set.copyOf(poolList), poolList.size(), notices, false);
        }

        int need = count + extra;
        List<UUID> unseen = new ArrayList<>(poolList.stream().filter(id -> !last.containsKey(id)).toList());
        Collections.shuffle(unseen, random);
        if (unseen.size() >= count) {
            return new Selection(List.copyOf(unseen.subList(0, Math.min(need, unseen.size()))), Set.of(), count, notices, false);
        }

        // วนรอบใหม่: เคยแนะนำแล้ว ตัดช่วงพัก + คำตอบก่อนหน้า
        List<UUID> seen = poolList.stream().filter(last::containsKey)
                .sorted(Comparator.comparing(last::get)).toList();                // เก่า → ใหม่
        List<UUID> recentFirst = new ArrayList<>(seen);
        Collections.reverse(recentFirst);
        int missing = count - unseen.size();
        int k = Math.min(cooldownMax, poolList.size() / 2);
        List<UUID> eligible = List.of();
        for (; k >= 0; k--) {
            Set<UUID> cooldown = new HashSet<>(recentFirst.subList(0, Math.min(k, recentFirst.size())));
            eligible = seen.stream().filter(id -> !cooldown.contains(id) && !previousAnswer.contains(id)).toList();
            if (eligible.size() >= missing) break;
        }
        if (eligible.size() < missing) {   // pool เล็กมาก: ยอมให้ซ้ำคำตอบก่อนหน้า (ยังไม่ซ้ำในคำตอบเดียวกัน)
            eligible = seen;
        }
        int half = (eligible.size() + 1) / 2;
        List<UUID> older = new ArrayList<>(eligible.subList(0, half));
        List<UUID> newer = new ArrayList<>(eligible.subList(half, eligible.size()));
        Collections.shuffle(older, random);
        Collections.shuffle(newer, random);

        // ส่งให้ LLM เลือกเฉพาะครึ่งที่เห็นนานที่สุด (ถ้าพอ) — ไม่งั้น LLM เลือกเมนูที่ชอบซ้ำๆ และบางเมนูไม่ถูกวนกลับมาเลย
        List<UUID> candidates = new ArrayList<>(unseen);
        for (UUID id : older) if (candidates.size() < need) candidates.add(id);
        if (older.size() < missing) for (UUID id : newer) if (candidates.size() < need) candidates.add(id);

        int maxTimes = poolList.stream().mapToInt(id -> times.getOrDefault(id, 0)).max().orElse(0);
        if (maxTimes <= 1) notices.add(NOTICE_NEW_ROUND);   // เริ่มวนรอบแรกในหัวข้อนี้
        return new Selection(List.copyOf(candidates), Set.copyOf(unseen), count, notices, true);
    }
}
