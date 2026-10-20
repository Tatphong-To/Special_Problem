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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** อ่านไฟล์รายการ menu_id (บรรทัดละ 1 id, # = comment) — suspect-recipes.txt / non-meal-recipes.txt */
final class RecipeIdList {

    private static final Logger log = LoggerFactory.getLogger(RecipeIdList.class);
    /** หัวกลุ่มใน non-meal-recipes.txt: "# --- ค็อกเทล (14)" */
    private static final Pattern SECTION = Pattern.compile("^#\\s*---\\s*(.+?)\\s*\\(\\d+\\)\\s*$");
    /** comment ท้าย id: "# ค็อกเทล — วิธีทำ ..." */
    private static final Pattern INLINE = Pattern.compile("#\\s*([^—#]+?)\\s+—");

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
                Matcher sec = SECTION.matcher(line.strip());
                if (sec.matches()) {
                    section = sec.group(1);
                    continue;
                }
                String id = line.replaceFirst("#.*$", "").strip();
                if (id.isEmpty()) continue;
                try {
                    Matcher inline = INLINE.matcher(line);
                    String cat = inline.find() ? inline.group(1).strip() : section;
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
}
