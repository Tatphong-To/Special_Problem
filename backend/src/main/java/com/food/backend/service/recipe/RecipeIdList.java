package com.food.backend.service.recipe;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** อ่านไฟล์รายการ menu_id (บรรทัดละ 1 id, # = comment) — suspect-recipes.txt / non-meal-recipes.txt */
final class RecipeIdList {

    private static final Logger log = LoggerFactory.getLogger(RecipeIdList.class);
    private RecipeIdList() {
    }

    static Set<UUID> read(Resource file, String label) {
        if (file == null || !file.exists()) {
            log.warn("{}: id file not found — nothing excluded", label);
            return Set.of();
        }
        Set<UUID> out = new HashSet<>();
        try (var in = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                String id = line.replaceFirst("#.*$", "").strip();
                if (id.isEmpty()) continue;
                try {
                    out.add(UUID.fromString(id));
                } catch (IllegalArgumentException e) {
                    log.warn("{}: skip invalid id '{}'", label, id);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + label + " list", e);
        }
        return Collections.unmodifiableSet(out);
    }

    /**
     * id → ประเภท (ไม่ใช่มื้ออาหาร: ของหวาน / เครื่องดื่ม / ค็อกเทล / ขนมขบเคี้ยว) จากหัวกลุ่ม "# --- ประเภท (n)"
     * หรือ comment ท้ายบรรทัด "# ประเภท — ชื่อ"; ไม่ระบุ → "อื่น ๆ"
     */
    static Map<UUID, String> readCategories(Resource file, String label) {
        Map<UUID, String> out = new LinkedHashMap<>();
        if (file == null || !file.exists()) {
            log.warn("{}: id file not found — nothing excluded", label);
            return out;
        }
        try (var in = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            String section = null;
            while ((line = in.readLine()) != null) {
                String head = section(line);
                if (head != null) {
                    section = head;
                    continue;
                }
                String id = line.replaceFirst("#.*$", "").strip();
                if (id.isEmpty()) continue;
                try {
                    String inline = inlineCategory(line);
                    String cat = inline != null ? inline : section;
                    out.put(UUID.fromString(id), cat == null || cat.isBlank() ? "อื่น ๆ" : cat);
                } catch (IllegalArgumentException e) {
                    log.warn("{}: skip invalid id '{}'", label, id);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + label + " list", e);
        }
        return Collections.unmodifiableMap(out);
    }

    /** หัวกลุ่ม "# --- ค็อกเทล (14)" → "ค็อกเทล"; ไม่ใช่หัวกลุ่ม → null (แยกด้วยสตริง ไม่ใช้ regex) */
    static String section(String line) {
        String t = line.strip();
        if (!t.startsWith("#")) return null;
        t = t.substring(1).strip();
        if (!t.startsWith("---")) return null;
        t = t.substring(3).strip();
        int open = t.lastIndexOf('(');
        if (!t.endsWith(")") || open < 0) return null;
        String count = t.substring(open + 1, t.length() - 1);
        if (count.isEmpty() || !count.chars().allMatch(Character::isDigit)) return null;
        String name = t.substring(0, open).strip();
        return name.isEmpty() ? null : name;
    }

    /** comment ท้าย id "# ค็อกเทล — วิธีทำ ..." → "ค็อกเทล"; ไม่มี → null */
    static String inlineCategory(String line) {
        int hash = line.indexOf('#');
        if (hash < 0) return null;
        String comment = line.substring(hash + 1);
        int dash = comment.indexOf('—');
        if (dash < 0) return null;
        String name = comment.substring(0, dash).strip();
        return name.isEmpty() || name.contains("#") ? null : name;
    }
}
