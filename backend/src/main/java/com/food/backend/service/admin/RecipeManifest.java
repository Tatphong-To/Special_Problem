package com.food.backend.service.admin;

import com.food.backend.config.RecipeImageProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * recipe_images/manifest.csv (id, source_file, public_id, secure_url, sha256, uploaded_at) — บันทึกรูปที่อัปโหลดขึ้น Cloudinary
 * ใช้ร่วมกับสคริปต์ recipe_images: แอดมินเปลี่ยนรูป → แทนแถวของเมนูนั้น (source_file = admin:&lt;ชื่อไฟล์&gt;), ย้อนรูป → คืนแถวเดิม.
 * แตะเฉพาะแถวของเมนูนั้น (ลำดับ/รูปแบบบรรทัดเดิมคงไว้), เขียนไฟล์ชั่วคราวแล้ว move ทับ. ไม่มีไฟล์ = ข้าม (log เตือน)
 */
@Component
public class RecipeManifest {

    public static final List<String> FIELDS = List.of("id", "source_file", "public_id", "secure_url", "sha256", "uploaded_at");

    private static final Logger log = LoggerFactory.getLogger(RecipeManifest.class);

    private final Path path;

    public RecipeManifest(RecipeImageProperties props) {
        this.path = props.manifestPath() == null || props.manifestPath().isBlank() ? null : Path.of(props.manifestPath());
    }

    public boolean available() {
        return path != null && Files.isRegularFile(path);
    }

    /** แถวของเมนูนี้ (ไม่มี → ว่าง) */
    public synchronized Optional<Map<String, String>> row(String id) {
        if (!available()) return Optional.empty();
        List<String> all = lines();
        for (int i = 1; i < all.size(); i++) {
            Map<String, String> r = parse(all.get(i));
            if (id.equals(r.get("id"))) return Optional.of(r);
        }
        return Optional.empty();
    }

    /** แทนแถวของ id (ไม่มี → ต่อท้าย); row = null → ลบแถวนั้น */
    public synchronized void put(String id, Map<String, String> row) {
        if (!available()) {
            log.warn("recipe manifest not found ({}) — skip updating manifest for {}", path, id);
            return;
        }
        try {
            String text = Files.readString(path, StandardCharsets.UTF_8);
            String nl = text.contains("\r\n") ? "\r\n" : "\n";
            List<String> lines = new ArrayList<>(List.of(text.split("\r?\n", -1)));
            boolean trailing = !lines.isEmpty() && lines.get(lines.size() - 1).isEmpty();
            if (trailing) lines.remove(lines.size() - 1);
            List<String> out = new ArrayList<>();
            boolean replaced = false;
            for (int i = 0; i < lines.size(); i++) {
                if (i > 0 && id.equals(parse(lines.get(i)).get("id"))) {
                    if (row != null && !replaced) out.add(format(row));
                    replaced = true;
                } else {
                    out.add(lines.get(i));
                }
            }
            if (!replaced && row != null) out.add(format(row));
            Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(tmp, String.join(nl, out) + (trailing ? nl : ""), StandardCharsets.UTF_8);
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            log.error("update recipe manifest failed for {}: {}", id, e.getMessage());
        }
    }

    private List<String> lines() {
        try {
            return Files.readAllLines(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return List.of();
        }
    }

    private static Map<String, String> parse(String line) {
        Map<String, String> out = new LinkedHashMap<>();
        List<String> cells = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') { cur.append('"'); i++; }
                else if (c == '"') quoted = false;
                else cur.append(c);
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                cells.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        cells.add(cur.toString());
        for (int i = 0; i < FIELDS.size(); i++) out.put(FIELDS.get(i), i < cells.size() ? cells.get(i) : "");
        return out;
    }

    private static String format(Map<String, String> row) {
        List<String> cells = new ArrayList<>();
        for (String f : FIELDS) {
            String v = row.getOrDefault(f, "");
            v = v == null ? "" : v;
            boolean quote = v.indexOf('"') >= 0 || v.indexOf(',') >= 0 || v.indexOf('\r') >= 0 || v.indexOf('\n') >= 0;
            cells.add(quote ? '"' + v.replace("\"", "\"\"") + '"' : v);
        }
        return String.join(",", cells);
    }
}
