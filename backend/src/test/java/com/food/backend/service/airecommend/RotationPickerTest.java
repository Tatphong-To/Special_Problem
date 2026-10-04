package com.food.backend.service.airecommend;

import com.food.backend.service.airecommend.RotationPicker.Selection;
import com.food.backend.service.airecommend.RotationPicker.Shown;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** ลำดับกันซ้ำ / วนรอบ (pool สังเคราะห์, เลือกตัวแรกเหมือน fallback) */
class RotationPickerTest {

    private final RotationPicker picker = new RotationPicker(10);
    private OffsetDateTime now = OffsetDateTime.parse("2026-10-04T08:00:00+07:00");

    private static List<UUID> pool(int n) {
        return IntStream.range(0, n).mapToObj(i -> UUID.nameUUIDFromBytes(("m" + i).getBytes())).toList();
    }

    /** ถาม 1 ครั้ง: เลือก count ตัวแรกของ candidates (mandatory ก่อน) แล้วบันทึกเป็นคำตอบเดียว */
    private List<UUID> ask(List<UUID> pool, List<Shown> history, int count, Random r, List<List<String>> noticesOut) {
        Selection s = picker.pick(pool, history, count, 3, r);
        List<UUID> picks = new ArrayList<>(s.mandatory());
        for (UUID id : s.candidates()) if (picks.size() < s.count() && !picks.contains(id)) picks.add(id);
        now = now.plusMinutes(1);
        List<Shown> add = picks.stream().map(id -> new Shown(id, now)).toList();
        history.addAll(0, add);   // ล่าสุดก่อน
        if (noticesOut != null) noticesOut.add(s.notices());
        return picks;
    }

    @Test
    void noRepeatUntilAllSeenThenRotateWithoutBackToBack() {
        List<UUID> pool = pool(12);
        List<Shown> history = new ArrayList<>();
        Random r = new Random(1);
        List<List<String>> notices = new ArrayList<>();
        Set<UUID> firstRound = new LinkedHashSet<>();
        for (int i = 0; i < 12; i++) firstRound.addAll(ask(pool, history, 1, r, notices));
        assertThat(firstRound).hasSize(12);                                   // ครบ 12 ไม่ซ้ำ
        assertThat(notices).allMatch(List::isEmpty);

        // ครั้งที่ 13: เมนูเดิมจากกลุ่มที่เห็นนานที่สุด (ครึ่งเก่าของที่พ้นช่วงพัก) + notice
        List<UUID> order = new ArrayList<>(firstRound);                        // เก่า → ใหม่
        List<UUID> pick13 = ask(pool, history, 1, r, notices);
        int k = Math.min(10, 12 / 2);
        List<UUID> outsideCooldown = order.subList(0, 12 - k);                 // 6 เมนูที่เห็นนานที่สุด
        assertThat(outsideCooldown.subList(0, 3)).contains(pick13.get(0));     // ครึ่งที่เก่ากว่า
        assertThat(notices.get(12)).containsExactly(RotationPicker.NOTICE_NEW_ROUND);

        // ถามต่ออีก 12 ครั้ง: ไม่ซ้ำกับคำตอบก่อนหน้าทันที และ notice วนรอบไม่ขึ้นซ้ำ
        UUID prev = pick13.get(0);
        for (int i = 0; i < 12; i++) {
            UUID cur = ask(pool, history, 1, r, notices).get(0);
            assertThat(cur).isNotEqualTo(prev);
            prev = cur;
        }
        assertThat(notices.subList(13, notices.size())).allMatch(n -> !n.contains(RotationPicker.NOTICE_NEW_ROUND));
    }

    @Test
    void smallPoolRotatesButNeverBackToBack() {
        List<UUID> pool = pool(3);
        List<Shown> history = new ArrayList<>();
        Random r = new Random(7);
        UUID prev = null;
        for (int i = 0; i < 20; i++) {
            UUID cur = ask(pool, history, 1, r, null).get(0);
            if (prev != null) assertThat(cur).isNotEqualTo(prev);
            prev = cur;
        }
    }

    @Test
    void poolSmallerThanCountShowsAllWithNotice() {
        Selection s = picker.pick(pool(2), List.of(), 4, 3, new Random(3));
        assertThat(s.count()).isEqualTo(2);
        assertThat(s.candidates()).hasSize(2).doesNotHaveDuplicates();
        assertThat(s.notices()).containsExactly("หัวข้อนี้มีแค่ 2 เมนู");
    }

    @Test
    void multiCountAnswersHaveNoDuplicatesAndUnseenFirst() {
        List<UUID> pool = pool(10);
        List<Shown> history = new ArrayList<>();
        Random r = new Random(11);
        List<UUID> a = ask(pool, history, 3, r, null);
        List<UUID> b = ask(pool, history, 3, r, null);
        List<UUID> c = ask(pool, history, 3, r, null);
        assertThat(a).doesNotHaveDuplicates();
        Set<UUID> all = new HashSet<>(a);
        all.addAll(b);
        all.addAll(c);
        assertThat(all).hasSize(9);                                            // ยังไม่เคยแนะนำก่อนเสมอ
        List<UUID> d = ask(pool, history, 3, r, null);                         // เหลือ 1 ที่ยังไม่เคย → ต้องอยู่ในคำตอบ
        Set<UUID> unseen = new HashSet<>(pool);
        unseen.removeAll(all);
        assertThat(d).containsAll(unseen).doesNotHaveDuplicates();
        assertThat(d).doesNotContainAnyElementsOf(c);                          // ไม่ซ้ำคำตอบก่อนหน้า
    }

    @Test
    void randomNotAlwaysSameOrder() {
        List<UUID> pool = pool(30);
        Set<UUID> firsts = new HashSet<>();
        for (int seed = 0; seed < 10; seed++) firsts.add(picker.pick(pool, List.of(), 1, 3, new Random(seed)).candidates().get(0));
        assertThat(firsts.size()).isGreaterThan(3);
    }

    @Test
    void biasedChooserCannotStarveOldMenusDuringRotation() {
        // LLM จำลองที่ชอบตัวเลือกท้ายสุดเสมอ — ทุกเมนูยังต้องวนกลับมา
        List<UUID> pool = pool(7);
        List<Shown> history = new ArrayList<>();
        Random r = new Random(3);
        List<UUID> seq = new ArrayList<>();
        for (int i = 0; i < 28; i++) {
            Selection s = picker.pick(pool, history, 1, 3, r);
            UUID pick = s.mandatory().isEmpty() ? s.candidates().get(s.candidates().size() - 1) : s.mandatory().iterator().next();
            now = now.plusMinutes(1);
            history.add(0, new Shown(pick, now));
            seq.add(pick);
        }
        Map<UUID, Long> counts = new HashMap<>();
        seq.forEach(id -> counts.merge(id, 1L, Long::sum));
        assertThat(counts).hasSize(7).allSatisfy((id, n) -> assertThat(n).isGreaterThanOrEqualTo(3));   // 28 ครั้ง / 7 เมนู
        for (int i = 1; i < seq.size(); i++) assertThat(seq.get(i)).isNotEqualTo(seq.get(i - 1));
    }
}
