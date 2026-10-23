package com.food.backend.service.allergy;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * อาหารที่แพ้ของผู้ใช้ (users.allergies). รูปแบบที่เก็บ: {"keys": ["shrimp"], "custom": ["ผักชี"]}.
 * อ่านรูปแบบเดิม (array ["shrimp", "ผักชี"]) ได้ด้วย: ตัวที่เป็น key มาตรฐาน → keys, ที่เหลือ → custom.
 * knownKeys = null → เชื่อ keys ในรูปแบบใหม่ตามที่เก็บ (ใช้ตอนแสดงผล; ตอนเขียนผ่าน AllergyService.validate แล้ว)
 */
public record Allergies(List<String> keys, List<String> custom) {

    public static final Allergies NONE = new Allergies(List.of(), List.of());

    public Allergies {
        keys = keys == null ? List.of() : List.copyOf(keys);
        custom = custom == null ? List.of() : List.copyOf(custom);
    }

    @JsonIgnore
    public boolean isEmpty() {
        return keys.isEmpty() && custom.isEmpty();
    }

    /** รวม key เพิ่ม (เช่น "แพ้กุ้ง" ที่พิมพ์ในแชต AI) — ไม่ซ้ำ, ลำดับเดิมก่อน; ไม่มีอะไรเพิ่ม → ตัวเดิม */
    public Allergies withKeys(java.util.Collection<String> more) {
        if (more == null || more.isEmpty() || keys.containsAll(more)) return this;
        Set<String> k = new LinkedHashSet<>(keys);
        k.addAll(more);
        return new Allergies(new ArrayList<>(k), custom);
    }

    public static Allergies parse(JsonNode node, Set<String> knownKeys) {
        if (node == null || node.isNull()) return NONE;
        Set<String> keys = new LinkedHashSet<>();
        Set<String> custom = new LinkedHashSet<>();
        if (node.isArray()) {
            node.forEach(x -> {
                String v = text(x);
                if (v == null) return;
                if (knownKeys != null && knownKeys.contains(v)) keys.add(v); else custom.add(v);
            });
        } else if (node.isObject()) {
            node.path("keys").forEach(x -> { String v = text(x); if (v != null && (knownKeys == null || knownKeys.contains(v))) keys.add(v); });
            node.path("custom").forEach(x -> { String v = text(x); if (v != null) custom.add(v); });
        }
        return new Allergies(new ArrayList<>(keys), new ArrayList<>(custom));
    }

    public JsonNode toJson() {
        ObjectNode o = JsonNodeFactory.instance.objectNode();
        keys.forEach(o.putArray("keys")::add);
        custom.forEach(o.putArray("custom")::add);
        return o;
    }

    private static String text(JsonNode x) {
        if (x == null || !x.isTextual()) return null;
        String v = x.asText().strip();
        return v.isEmpty() ? null : v;
    }
}
