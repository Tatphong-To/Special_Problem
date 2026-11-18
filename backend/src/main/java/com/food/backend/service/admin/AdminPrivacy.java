package com.food.backend.service.admin;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * กติกาความเป็นส่วนตัวของหน้าแอดมิน:
 * <ul>
 *   <li>ตัวนับการใช้งาน (ผู้ใช้ทั้งหมด / ใหม่, จำนวนวิเคราะห์, จำนวนครั้งที่แนะนำ, ความนิยมของเมนู) ไม่ระบุตัวบุคคล → ตัวเลขจริงเสมอ ({@link #count})</li>
 *   <li>ข้อมูลที่บอกลักษณะของคน (คะแนน Behavior Score, เพศ, ช่วงอายุ, ภาพรวมการวิเคราะห์) จากผู้ใช้น้อยกว่า {@link #MIN_GROUP} คน
 *       (รวม 0) → value = null, label = "น้อยกว่า 5" (ไม่ส่งตัวเลขจริง)</li>
 *   <li>สัดส่วน (เพศ / ช่วงอายุ): ถ้าถูกซ่อนแค่ช่องเดียว ซ่อนช่องที่เล็กที่สุดที่เหลือด้วย — กันคำนวณย้อนจากยอดรวม</li>
 *   <li>อีเมลแสดงแบบปิดบางส่วน: natcha@example.com → na***@example.com</li>
 * </ul>
 * บัญชีทดสอบ (@example.com) ไม่นับในสถิติ ({@link #realUser}) และผลวิเคราะห์สาธิต (is_demo) ไม่นับ
 */
public final class AdminPrivacy {

    public static final int MIN_GROUP = 5;
    public static final String LESS_THAN = "น้อยกว่า " + MIN_GROUP;

    private AdminPrivacy() {
    }

    /** ตัวเลขที่ผ่านกติกาแล้ว: value = null เมื่อถูกซ่อน (label บอกเหตุ) */
    public record Metric(Number value, String label) {
        public boolean hidden() {
            return value == null;
        }
    }

    /** หนึ่งช่องในสัดส่วน — percent = null เมื่อถูกซ่อน */
    public record Slice(String key, String label, Metric count, Integer percent) {
    }

    /** เงื่อนไข SQL "ไม่ใช่บัญชีทดสอบ" ของตาราง users ที่ alias = {@code alias} */
    public static String realUser(String alias) {
        return "(" + alias + ".email IS NULL OR lower(" + alias + ".email) NOT LIKE '%@example.com')";
    }

    /** ตัวนับการใช้งาน — แสดงจริงเสมอ */
    public static Metric count(long n) {
        return new Metric(n, format(n));
    }

    /** จำนวนคน: น้อยกว่า 5 (รวม 0) → ซ่อน */
    public static Metric people(long n) {
        return n < MIN_GROUP ? hidden() : new Metric(n, format(n));
    }

    /** จำนวนครั้งของเหตุการณ์ — แสดงเมื่อมาจากผู้ใช้อย่างน้อย 5 คน */
    public static Metric events(long n, long contributors) {
        return contributors < MIN_GROUP ? hidden() : new Metric(n, format(n));
    }

    /** ค่าเฉลี่ย (ทศนิยม 1 ตำแหน่ง) — แสดงเมื่อมาจากผู้ใช้อย่างน้อย 5 คน */
    public static Metric average(Double avg, long contributors) {
        if (avg == null || contributors < MIN_GROUP) return hidden();
        double v = BigDecimal.valueOf(avg).setScale(1, RoundingMode.HALF_UP).doubleValue();
        return new Metric(v, String.format(Locale.ROOT, "%.1f", v));
    }

    /** % เปลี่ยนจากช่วงก่อน (ทศนิยม 1 ตำแหน่ง) — ช่วงใดช่วงหนึ่งถูกซ่อน หรือช่วงก่อนเป็น 0 → null (ดู {@link #isNew}) */
    public static Double change(Metric current, Metric previous) {
        if (current.hidden() || previous.hidden()) return null;
        double prev = previous.value().doubleValue();
        if (prev == 0) return current.value().doubleValue() == 0 ? 0.0 : null;
        double pct = (current.value().doubleValue() - prev) / prev * 100;
        return BigDecimal.valueOf(pct).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    /** ช่วงก่อนเป็น 0 แต่ช่วงนี้มีค่า → หน้าเว็บแสดง "ใหม่" แทน % (หารด้วย 0 ไม่ได้) */
    public static boolean isNew(Metric current, Metric previous) {
        return !current.hidden() && !previous.hidden() && previous.value().doubleValue() == 0
                && current.value().doubleValue() != 0;
    }

    /**
     * ช่องดิบของสัดส่วน (จำนวนจริง — ใช้ภายใน ไม่ส่งออก). people = จำนวนคนในช่อง (ตัดสินการซ่อน) — นับคนอยู่แล้วใช้ค่าเดียวกับ count
     */
    public record RawSlice(String key, String label, long count, long people) {
        public RawSlice(String key, String label, long count) {
            this(key, label, count, count);
        }
    }

    /**
     * สัดส่วนที่ผ่านกติกา: ช่องที่มีคน < 5 ซ่อน; ถูกซ่อนช่องเดียว → ซ่อนช่องที่เล็กที่สุดที่เหลือด้วย.
     * percent คิดจากยอดรวมจริง (เฉพาะช่องที่แสดง) — คนรวม < 5 → ซ่อนทุกช่อง
     */
    public static List<Slice> breakdown(List<RawSlice> raw) {
        return breakdown(raw, raw.stream().mapToLong(RawSlice::people).sum());
    }

    /** @param people จำนวนคนทั้งหมด (ไม่ซ้ำ) — คนเดียวอยู่ได้หลายช่อง เช่น ระดับคะแนนของหลายวัน */
    public static List<Slice> breakdown(List<RawSlice> raw, long people) {
        long total = raw.stream().mapToLong(RawSlice::count).sum();
        boolean[] hide = new boolean[raw.size()];
        int hiddenCount = 0;
        for (int i = 0; i < raw.size(); i++) {
            hide[i] = people < MIN_GROUP || raw.get(i).people() < MIN_GROUP;
            if (hide[i]) hiddenCount++;
        }
        if (hiddenCount == 1) {
            int smallest = -1;
            for (int i = 0; i < raw.size(); i++) {
                if (!hide[i] && (smallest < 0 || raw.get(i).count() < raw.get(smallest).count())) smallest = i;
            }
            if (smallest >= 0) hide[smallest] = true;
        }
        List<Slice> out = new ArrayList<>();
        for (int i = 0; i < raw.size(); i++) {
            RawSlice r = raw.get(i);
            out.add(hide[i] ? new Slice(r.key(), r.label(), hidden(), null)
                    : new Slice(r.key(), r.label(), new Metric(r.count(), format(r.count())),
                    (int) Math.round(r.count() * 100.0 / total)));
        }
        return out;
    }

    /** natcha@example.com → na***@example.com, a@x.com → a***@x.com; ไม่มีอีเมล → null */
    public static String maskEmail(String email) {
        if (email == null || email.isBlank()) return null;
        int at = email.indexOf('@');
        if (at <= 0) return "***";
        String local = email.substring(0, at);
        return local.substring(0, local.length() > 2 ? 2 : 1) + "***" + email.substring(at);
    }

    private static Metric hidden() {
        return new Metric(null, LESS_THAN);
    }

    private static String format(long n) {
        return String.format(Locale.ROOT, "%,d", n);
    }
}
