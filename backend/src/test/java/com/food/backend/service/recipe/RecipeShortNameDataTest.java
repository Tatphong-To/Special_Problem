package com.food.backend.service.recipe;

import com.food.backend.config.RecipeDisplayProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** ชื่อสั้นของทุกเมนูใน DB จริง: ไม่เหลือคำนำหน้า (วิธีทำ วิธีชง แกะสูตร แจก ...) — อ่านอย่างเดียว */
@SpringBootTest
class RecipeShortNameDataTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired RecipePresentation presentation;
    @Autowired RecipeDisplayProperties props;

    @Test
    void noShortNameStartsWithAPrefixWord() {
        List<String> titles = jdbc.queryForList("SELECT menu_name FROM recipe ORDER BY menu_name", String.class);
        List<String> bad = new ArrayList<>();
        Map<String, String> stripped = new TreeMap<>();
        for (String title : titles) {
            String s = presentation.shortName(title);
            String norm = RecipePresentation.normalize(title).strip();
            if (props.namePrefixes().stream().anyMatch(s::startsWith) || s.matches("^(วิธี|แกะ|แจก|เคล็ดลับ).*")
                    || s.matches("^[0-9๐-๙]+$")) {
                bad.add(title + " → " + s);
            }
            // เครื่องหมายคำพูดที่ครอบชื่อต้องถูกตัด
            if (s.matches("^[\"'“”‘’«»].*|.*[\"'“”‘’«»]$")) bad.add("quote: " + title + " → " + s);
            // ชื่ออังกฤษหลายคำต้องไม่ถูกตัดกลางชื่อ: หลังชื่อสั้นต้องไม่ใช่ " คำอังกฤษ"
            int at = norm.indexOf(s);
            if (at >= 0 && s.matches(".*[A-Za-z0-9]$") && norm.substring(at + s.length()).matches("^\\s+[A-Za-z].*")) {
                bad.add("latin cut: " + title + " → " + s);
            }
            if (!norm.startsWith(s) && !norm.startsWith("วิธีทำ")) stripped.put(title, s);   // คำนำหน้าอื่นนอกจาก "วิธีทำ"
            if (s.matches(".*[A-Za-z].*") || norm.matches("^[^ ]*[\"“”].*")) stripped.put(title, s);   // รายงานกรณีอังกฤษ/คำพูด
        }
        stripped.forEach((t, s) -> System.out.println("short-name " + s + "  ⟵  " + t));
        assertThat(bad).isEmpty();
    }
}
