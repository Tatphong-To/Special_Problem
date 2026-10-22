package com.food.backend.service.admin;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.food.backend.config.RecipeImageProperties;
import com.food.backend.exception.FieldValidationException;
import com.food.backend.exception.NotFoundException;
import com.food.backend.service.account.AvatarImage;
import com.food.backend.service.recipe.RecipeOverrides;
import com.food.backend.service.recipe.RecipePresentation;
import com.food.backend.service.recipe.RecommendableRecipes;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * แก้ชั้นทับของเมนู (recipe_override) จากหน้าแอดมิน — ห้ามแก้ตาราง recipe; ทุกการแก้บันทึก audit log (ค่าก่อน/หลัง + เหตุผล)
 * ใน transaction เดียวกัน แล้วโหลดชั้นทับใหม่หลัง commit ({@link RecipeOverrides#reload}) ทุกส่วนเห็นค่าใหม่ทันที.
 * <ul>
 *   <li>ซ่อน / เปิด (ต้องมีเหตุผล): ซ่อน = HIDDEN; เปิดเมนูที่ซ่อนจากไฟล์ (suspect / ไม่ใช่มื้ออาหาร) = SHOWN</li>
 *   <li>ชื่อสั้น / tag: ค่าเท่าต้นทาง = ไม่ทับ</li>
 *   <li>รูป + เครดิต: อัปโหลดไป Cloudinary recipe_{id} (สำเนารูปต้นทางเป็น recipe_{id}_source ครั้งแรก) + แถวใน manifest.csv</li>
 *   <li>ย้อนกลับเป็นค่าต้นทาง: ทีละส่วน (visibility / display / image) — รูปคืนจากสำเนา + แถว manifest เดิม</li>
 * </ul>
 */
@Service
public class AdminMenuService {

    public static final int MAX_NAME = 60;
    public static final int MAX_TAG = 50;
    public static final int MAX_TAGS = 30;
    public static final int MAX_REASON = 300;
    public static final Set<String> REVERT_PARTS = Set.of("visibility", "display", "image");

    /** แถวของ recipe_override ที่กำลังแก้ */
    static final class Row {
        String visibility;
        String reason;
        String shortName;
        JsonNode tags;
        String cdnImageUrl;
        JsonNode imageCredit;
        JsonNode imageBackup;

        boolean empty() {
            return visibility == null && shortName == null && tags == null && cdnImageUrl == null && imageBackup == null;
        }
    }

    /** ไฟล์รูปที่อัปโหลด (record ที่มี byte[] เทียบ equals ตามที่อยู่ของ array — ใช้ class ที่เทียบตามเนื้อไฟล์แทน) */
    public static final class Upload {
        private final byte[] bytes;
        private final String filename;
        private final String contentType;

        public Upload(byte[] bytes, String filename, String contentType) {
            this.bytes = bytes == null ? new byte[0] : bytes.clone();
            this.filename = filename;
            this.contentType = contentType;
        }

        public byte[] bytes() {
            return bytes.clone();
        }

        public String filename() {
            return filename;
        }

        public String contentType() {
            return contentType;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Upload u && Arrays.equals(bytes, u.bytes) && Objects.equals(filename, u.filename)
                    && Objects.equals(contentType, u.contentType);
        }

        @Override
        public int hashCode() {
            return 31 * Objects.hash(filename, contentType) + Arrays.hashCode(bytes);
        }

        @Override
        public String toString() {
            return "Upload[" + filename + ", " + contentType + ", " + bytes.length + " bytes]";
        }
    }

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final RecipeOverrides overrides;
    private final RecommendableRecipes recommendable;
    private final RecipePresentation presentation;
    private final AdminAuditService audit;
    private final RecipeImageStorage storage;
    private final RecipeManifest manifest;
    private final RecipeImageProperties imageProps;
    private final Clock clock;

    public AdminMenuService(JdbcTemplate jdbc, ObjectMapper json, RecipeOverrides overrides, RecommendableRecipes recommendable,
                            RecipePresentation presentation, AdminAuditService audit, RecipeImageStorage storage,
                            RecipeManifest manifest, RecipeImageProperties imageProps, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.overrides = overrides;
        this.recommendable = recommendable;
        this.presentation = presentation;
        this.audit = audit;
        this.storage = storage;
        this.manifest = manifest;
        this.imageProps = imageProps;
        this.clock = clock;
    }

    // ---------- ซ่อน / เปิด ----------

    /** action = hide | show */
    @Transactional
    public void setVisibility(UUID admin, UUID id, String action, String reason) {
        String why = requireReason(reason);
        source(id);
        Row row = lock(id);
        boolean before = recommendable.isHidden(id);
        String old = row.visibility;
        switch (action == null ? "" : action) {
            // ซ่อน = HIDDEN เสมอ (ชนะทุกอย่าง)
            case "hide" -> {
                if (before) throw new IllegalArgumentException("เมนูนี้ถูกซ่อนอยู่แล้ว");
                row.visibility = "HIDDEN";
            }
            // เปิด = เอาการซ่อนของแอดมินออก; ยังถูกซ่อนจากไฟล์ (suspect / ไม่ใช่มื้ออาหาร) → SHOWN ทับ
            case "show" -> {
                if (!before) throw new IllegalArgumentException("เมนูนี้แสดงอยู่แล้ว");
                row.visibility = recommendable.hiddenByFiles(id) ? "SHOWN" : null;
            }
            default -> throw new FieldValidationException("action", "ต้องเป็น hide หรือ show");
        }
        row.reason = row.visibility == null ? null : why;
        save(admin, id, row);
        audit.record(admin, "hide".equals(action) ? "RECIPE_HIDE" : "RECIPE_UNHIDE", AdminAuditService.TARGET_RECIPE,
                id.toString(), visibilityJson(old, before), visibilityJson(row.visibility, "hide".equals(action)), why);
        reloadAfterCommit();
    }

    // ---------- ชื่อสั้น / tag ----------

    /** shortName / tags = null หรือเท่าค่าต้นทาง → ใช้ค่าต้นทาง */
    @Transactional
    public void updateDisplay(UUID admin, UUID id, String shortName, List<String> tags, String reason) {
        Map<String, Object> src = source(id);
        String sourceName = presentation.shortName((String) src.get("menu_name"));
        List<String> sourceTags = tagList(parse((String) src.get("tags")));

        String name = shortName == null ? null : shortName.strip().replaceAll("\\s+", " ");
        Map<String, String> errors = new LinkedHashMap<>();
        if (name != null && name.isEmpty()) name = null;
        if (name != null && name.codePointCount(0, name.length()) > MAX_NAME) errors.put("shortName", "ชื่อสั้นยาวได้ไม่เกิน " + MAX_NAME + " ตัวอักษร");
        if (name != null && name.equals(sourceName)) name = null;

        List<String> cleanTags = null;
        if (tags != null) {
            LinkedHashSet<String> set = new LinkedHashSet<>();
            for (String t : tags) {
                String v = t == null ? "" : t.strip().replaceAll("\\s+", " ");
                if (v.isEmpty()) continue;
                if (v.length() > MAX_TAG) errors.put("tags", "tag ยาวได้ไม่เกิน " + MAX_TAG + " ตัวอักษร");
                set.add(v);
            }
            if (set.size() > MAX_TAGS) errors.put("tags", "tag ได้ไม่เกิน " + MAX_TAGS + " รายการ");
            cleanTags = new ArrayList<>(set);
            if (cleanTags.equals(sourceTags)) cleanTags = null;
        }
        if (!errors.isEmpty()) throw new FieldValidationException(errors);

        Row row = lock(id);
        List<String> oldTags = row.tags == null ? null : tagList(row.tags);
        if (Objects.equals(row.shortName, name) && Objects.equals(oldTags, cleanTags)) {
            throw new IllegalArgumentException("ไม่มีการเปลี่ยนแปลง");
        }
        Map<String, Object> before = displayJson(row.shortName != null ? row.shortName : sourceName, oldTags != null ? oldTags : sourceTags);
        row.shortName = name;
        row.tags = cleanTags == null ? null : json.valueToTree(cleanTags);
        save(admin, id, row);
        audit.record(admin, "RECIPE_EDIT", AdminAuditService.TARGET_RECIPE, id.toString(), before,
                displayJson(name != null ? name : sourceName, cleanTags != null ? cleanTags : sourceTags), reason);
        reloadAfterCommit();
    }

    // ---------- รูป + เครดิต ----------

    /** file = null → แก้เครดิตของรูปที่ใช้อยู่อย่างเดียว */
    @Transactional
    public void updateImage(UUID admin, UUID id, Upload file, ImageCredits.Input creditInput, String reason) {
        Map<String, Object> src = source(id);
        Map<String, Object> credit = ImageCredits.validate(creditInput);
        Row row = lock(id);
        String sourceCdn = (String) src.get("cdn_image_url");
        String currentCdn = row.cdnImageUrl != null ? row.cdnImageUrl : sourceCdn;
        JsonNode currentCredit = row.cdnImageUrl != null ? row.imageCredit : parse((String) src.get("image_credit"));
        Map<String, Object> before = imageJson(currentCdn, currentCredit);

        if (file == null) {
            if (currentCdn == null) throw new FieldValidationException("file", "เมนูนี้ยังไม่มีรูป — กรุณาเลือกไฟล์รูป");
            row.cdnImageUrl = currentCdn;
        } else {
            checkImage(file);
            boolean firstUpload = row.imageBackup == null || !row.imageBackup.path("uploaded").asBoolean(false);
            ObjectNode backup = firstUpload ? json.createObjectNode() : (ObjectNode) row.imageBackup;
            if (firstUpload) {
                backup.put("uploaded", true);
                backup.put("sourcePublicId", sourceCdn == null ? null : storage.backupSource(id));
                backup.set("manifest", manifest.row(id.toString()).<JsonNode>map(json::valueToTree).orElse(null));
            }
            RecipeImageStorage.Stored stored;
            try {
                stored = storage.upload(id, file.bytes());
            } catch (RuntimeException e) {
                if (firstUpload && sourceCdn != null) storage.restore(id, backup.path("sourcePublicId").asText(null));
                throw e;
            }
            Map<String, String> m = new LinkedHashMap<>();
            m.put("id", id.toString());
            m.put("source_file", "admin:" + safeName(file.filename()));
            m.put("public_id", stored.publicId());
            m.put("secure_url", stored.secureUrl());
            m.put("sha256", sha256(file.bytes()));
            m.put("uploaded_at", OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS)
                    .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
            manifest.put(id.toString(), m);
            row.cdnImageUrl = stored.secureUrl();
            row.imageBackup = backup;
        }
        row.imageCredit = json.valueToTree(credit);
        save(admin, id, row);
        audit.record(admin, "RECIPE_IMAGE", AdminAuditService.TARGET_RECIPE, id.toString(), before,
                imageJson(row.cdnImageUrl, row.imageCredit), reason);
        reloadAfterCommit();
    }

    private void checkImage(Upload f) {
        if (f.bytes() == null || f.bytes().length == 0) throw new FieldValidationException("file", "กรุณาเลือกไฟล์รูป");
        if (f.bytes().length > imageProps.maxBytes()) {
            throw new FieldValidationException("file", "ไฟล์ใหญ่เกิน " + (imageProps.maxBytes() / 1024 / 1024) + "MB");
        }
        Optional<String> type = AvatarImage.detect(f.bytes());
        if (type.isEmpty()) throw new FieldValidationException("file", "รองรับเฉพาะไฟล์ JPEG, PNG หรือ WebP");
        String declared = AvatarImage.normalizeType(f.contentType());
        if (!declared.isEmpty() && !declared.equals(type.get())) {
            throw new FieldValidationException("file", "ชนิดไฟล์ไม่ตรงกับเนื้อไฟล์");
        }
        // Cloudinary แผนฟรีไม่รับรูปเกิน 25 ล้านพิกเซล (รูปจากมือถือหลายรุ่นเกิน แม้ไฟล์ไม่ถึง 5MB) — หน้าเว็บย่อให้ก่อนส่งแล้ว
        ImageDimensions.of(f.bytes(), type.get()).filter(s -> s.pixels() > ImageDimensions.MAX_PIXELS).ifPresent(s -> {
            throw new FieldValidationException("file", "รูปใหญ่เกิน 25 ล้านพิกเซล (" + s.width() + "×" + s.height()
                    + ") — ย่อรูปก่อนอัปโหลด");
        });
    }

    // ---------- ย้อนกลับ ----------

    /** parts ⊆ {visibility, display, image} — ว่าง = ทั้งหมด */
    @Transactional
    public void revert(UUID admin, UUID id, Collection<String> parts, String reason) {
        Map<String, Object> src = source(id);
        Set<String> want = parts == null || parts.isEmpty() ? REVERT_PARTS : new HashSet<>(parts);
        if (!REVERT_PARTS.containsAll(want)) throw new FieldValidationException("parts", "ต้องเป็น visibility, display หรือ image");
        Row row = lock(id);
        if (row.empty()) throw new IllegalArgumentException("เมนูนี้ไม่มีค่าที่แอดมินแก้");
        Map<String, Object> before = new LinkedHashMap<>(), after = new LinkedHashMap<>();
        if (want.contains("visibility") && row.visibility != null) {
            before.put("visibility", row.visibility);
            after.put("visibility", null);
            row.visibility = null;
            row.reason = null;
        }
        if (want.contains("display") && (row.shortName != null || row.tags != null)) {
            before.put("shortName", row.shortName);
            before.put("tags", row.tags == null ? null : tagList(row.tags));
            after.put("shortName", null);
            after.put("tags", null);
            row.shortName = null;
            row.tags = null;
        }
        if (want.contains("image") && (row.cdnImageUrl != null || row.imageBackup != null)) {
            before.put("imageUrl", row.cdnImageUrl);
            before.put("credit", row.imageCredit);
            JsonNode backup = row.imageBackup;
            if (backup != null && backup.path("uploaded").asBoolean(false)) {
                storage.restore(id, backup.hasNonNull("sourcePublicId") ? backup.get("sourcePublicId").asText() : null);
                JsonNode m = backup.get("manifest");
                manifest.put(id.toString(), m == null || m.isNull() ? null : json.convertValue(m, LinkedHashMap.class));
            }
            after.put("imageUrl", src.get("cdn_image_url"));
            row.cdnImageUrl = null;
            row.imageCredit = null;
            row.imageBackup = null;
        }
        if (before.isEmpty()) throw new IllegalArgumentException("ส่วนที่เลือกไม่มีค่าที่แอดมินแก้");
        save(admin, id, row);
        audit.record(admin, "RECIPE_REVERT", AdminAuditService.TARGET_RECIPE, id.toString(), before, after, reason);
        reloadAfterCommit();
    }

    // ---------- ภายใน ----------

    private Map<String, Object> source(UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT menu_name, tags::text AS tags, cdn_image_url, image_credit::text AS image_credit FROM recipe WHERE menu_id = ?", id);
        if (rows.isEmpty()) throw new NotFoundException("recipe");
        return rows.get(0);
    }

    /** อ่านแถวเดิมแบบล็อก (กันแอดมิน 2 คนแก้พร้อมกัน) — ไม่มี → แถวว่าง */
    private Row lock(UUID id) {
        Row r = new Row();
        jdbc.query("""
                SELECT visibility, visibility_reason, short_name, tags::text, cdn_image_url, image_credit::text, image_backup::text
                FROM recipe_override WHERE menu_id = ? FOR UPDATE""", rs -> {
            r.visibility = rs.getString(1);
            r.reason = rs.getString(2);
            r.shortName = rs.getString(3);
            r.tags = parse(rs.getString(4));
            r.cdnImageUrl = rs.getString(5);
            r.imageCredit = parse(rs.getString(6));
            r.imageBackup = parse(rs.getString(7));
        }, id);
        return r;
    }

    private void save(UUID admin, UUID id, Row r) {
        if (r.empty()) {
            jdbc.update("DELETE FROM recipe_override WHERE menu_id = ?", id);
            return;
        }
        jdbc.update("""
                INSERT INTO recipe_override (menu_id, visibility, visibility_reason, short_name, tags, cdn_image_url, image_credit,
                                             image_backup, updated_by, updated_at)
                VALUES (?, ?, ?, ?, ?::jsonb, ?, ?::jsonb, ?::jsonb, ?, now())
                ON CONFLICT (menu_id) DO UPDATE SET visibility = EXCLUDED.visibility, visibility_reason = EXCLUDED.visibility_reason,
                    short_name = EXCLUDED.short_name, tags = EXCLUDED.tags, cdn_image_url = EXCLUDED.cdn_image_url,
                    image_credit = EXCLUDED.image_credit, image_backup = EXCLUDED.image_backup,
                    updated_by = EXCLUDED.updated_by, updated_at = now()""",
                id, r.visibility, r.reason, r.shortName, text(r.tags), r.cdnImageUrl, text(r.imageCredit), text(r.imageBackup), admin);
    }

    /** โหลดชั้นทับใหม่หลัง commit (ไม่มี transaction → ทันที) */
    private void reloadAfterCommit() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    overrides.reload();
                }
            });
        } else {
            overrides.reload();
        }
    }

    private static String requireReason(String reason) {
        String r = reason == null ? "" : reason.strip();
        if (r.isEmpty()) throw new FieldValidationException("reason", "กรุณาระบุเหตุผล");
        if (r.length() > MAX_REASON) throw new FieldValidationException("reason", "เหตุผลยาวได้ไม่เกิน " + MAX_REASON + " ตัวอักษร");
        return r;
    }

    private static Map<String, Object> visibilityJson(String visibility, boolean hidden) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("visibility", visibility);
        m.put("hidden", hidden);
        return m;
    }

    private static Map<String, Object> displayJson(String shortName, List<String> tags) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("shortName", shortName);
        m.put("tags", tags);
        return m;
    }

    private static Map<String, Object> imageJson(String url, JsonNode credit) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("imageUrl", url);
        m.put("credit", credit);
        return m;
    }

    private static List<String> tagList(JsonNode n) {
        List<String> out = new ArrayList<>();
        if (n != null && n.isArray()) n.forEach(t -> out.add(t.asText()));
        return out;
    }

    private JsonNode parse(String text) {
        if (text == null) return null;
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private String text(JsonNode n) {
        return n == null || n.isNull() ? null : n.toString();
    }

    /** ชื่อไฟล์สำหรับ manifest: ตัดโฟลเดอร์ / อักขระที่ทำให้ CSV เพี้ยน */
    static String safeName(String name) {
        String n = name == null ? "upload" : name.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1).replaceAll("[\",\\r\\n]", "_").strip();
        return n.isEmpty() ? "upload" : n.length() > 120 ? n.substring(0, 120) : n;
    }

    private static String sha256(byte[] bytes) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
