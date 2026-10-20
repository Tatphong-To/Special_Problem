package com.food.backend.service.admin;

import com.food.backend.service.admin.AdminPrivacy.RawSlice;
import com.food.backend.service.admin.AdminPrivacy.Slice;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AdminPrivacyTest {

    @Test
    void groupsBelowFiveAreHiddenIncludingZero() {
        for (long n : new long[]{0, 1, 4}) {
            assertThat(AdminPrivacy.people(n).value()).isNull();
            assertThat(AdminPrivacy.people(n).label()).isEqualTo("น้อยกว่า 5");
        }
        assertThat(AdminPrivacy.people(5).value()).isEqualTo(5L);
        assertThat(AdminPrivacy.people(1234).label()).isEqualTo("1,234");
        // เหตุการณ์ / ค่าเฉลี่ย ดูจำนวนคนที่ทำ ไม่ใช่จำนวนครั้ง
        assertThat(AdminPrivacy.events(40, 4).value()).isNull();
        assertThat(AdminPrivacy.events(40, 5).value()).isEqualTo(40L);
        assertThat(AdminPrivacy.average(72.25, 4).value()).isNull();
        assertThat(AdminPrivacy.average(72.25, 5).label()).isEqualTo("72.3");
    }

    @Test
    void changeNeedsBothPeriodsVisible() {
        assertThat(AdminPrivacy.change(AdminPrivacy.people(12), AdminPrivacy.people(10))).isEqualTo(20.0);
        assertThat(AdminPrivacy.change(AdminPrivacy.people(12), AdminPrivacy.people(3))).isNull();
        assertThat(AdminPrivacy.change(AdminPrivacy.people(3), AdminPrivacy.people(12))).isNull();
    }

    @Test
    void breakdownHidesSmallSlicesAndOneMoreWhenOnlyOneIsHidden() {
        // หญิง 20, ชาย 9, อื่น ๆ 2 → อื่น ๆ ถูกซ่อนช่องเดียว คำนวณย้อนจากยอดรวมได้ → ซ่อนชายด้วย (เล็กที่สุดที่เหลือ)
        List<Slice> s = AdminPrivacy.breakdown(List.of(new RawSlice("f", "หญิง", 20), new RawSlice("m", "ชาย", 9),
                new RawSlice("o", "อื่น ๆ", 2)));
        assertThat(s.get(0).count().value()).isEqualTo(20L);
        assertThat(s.get(0).percent()).isEqualTo(65);
        assertThat(s.get(1).count().value()).isNull();
        assertThat(s.get(1).percent()).isNull();
        assertThat(s.get(2).count().label()).isEqualTo("น้อยกว่า 5");

        // ซ่อนสองช่องอยู่แล้ว → ไม่ต้องซ่อนเพิ่ม
        s = AdminPrivacy.breakdown(List.of(new RawSlice("f", "หญิง", 20), new RawSlice("m", "ชาย", 9),
                new RawSlice("o", "อื่น ๆ", 2), new RawSlice("u", "ไม่ระบุ", 0)));
        assertThat(s.get(1).count().value()).isEqualTo(9L);

        // ยอดรวมน้อยกว่า 5 → ซ่อนทุกช่อง
        s = AdminPrivacy.breakdown(List.of(new RawSlice("f", "หญิง", 3), new RawSlice("m", "ชาย", 1)));
        assertThat(s).allMatch(x -> x.count().value() == null);
    }

    @Test
    void masksEmail() {
        assertThat(AdminPrivacy.maskEmail("natcha@gmail.com")).isEqualTo("na***@gmail.com");
        assertThat(AdminPrivacy.maskEmail("ab@x.co")).isEqualTo("a***@x.co");
        assertThat(AdminPrivacy.maskEmail("a@x.co")).isEqualTo("a***@x.co");
        assertThat(AdminPrivacy.maskEmail(null)).isNull();
    }

    @Test
    void realUserExcludesExampleComOnly() {
        assertThat(AdminPrivacy.realUser("u")).contains("@example.com").doesNotContain("example.org");
    }
}
