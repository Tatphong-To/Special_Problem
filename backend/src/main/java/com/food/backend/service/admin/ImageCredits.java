package com.food.backend.service.admin;

import com.food.backend.exception.FieldValidationException;
import com.food.backend.service.recipe.RecipePresentation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * เครดิตรูปเมนูที่แอดมินกรอก — กติกาเดียวกับ checklist (scraper/processing/images/common.py: credit_of / missing_credit_fields)
 * และรูปแบบ JSON เดียวกับ recipe.image_credit (หน้ารายละเอียดเมนูแสดงด้วย RecipeQueryService.credit):
 * <ul>
 *   <li>Unsplash / Pexels / Pixabay → ลิงก์หน้ารูป + ชื่อช่างภาพ → {site, photographer, url}</li>
 *   <li>Magnific / Freepik → ลิงก์หน้ารูป + ชื่อผู้สร้าง → {site: โดเมน, photographer, url: หน้าแรก, page, style: designed-by}</li>
 *   <li>เครื่องมือ AI ที่รู้จัก → ชื่อเครื่องมือ → {site, ai: true}</li>
 *   <li>เว็บรูปอื่น (CC) → ลิงก์ + ใบอนุญาต (+ ชื่อผู้สร้างเมื่อเป็น BY) → {site, url, license[, photographer]};
 *       NC / ND ใช้ไม่ได้ (เราใช้ในเว็บและครอปรูป), BY ต้องมีเวอร์ชัน (ลิงก์หน้าใบอนุญาต)</li>
 * </ul>
 */
public final class ImageCredits {

    public static final List<String> STOCK = List.of("Pexels", "Unsplash", "Pixabay");
    public static final List<String> AI_TOOLS = List.of("Microsoft Designer", "Canva", "Gemini", "ChatGPT", "Adobe Firefly",
            "DALL-E", "DALL·E", "Midjourney", "Copilot", "Bing Image Creator", "Ideogram", "Leonardo", "Stable Diffusion",
            "Imagen", "Flux", "Grok");
    private static final Map<String, String[]> DESIGNED_BY = Map.of(
            "magnific", new String[]{"Magnific.com", "https://www.magnific.com"},
            "freepik", new String[]{"Freepik.com", "https://www.freepik.com"});
    private static final Pattern CC_BY_VERSION =
            Pattern.compile("^CC BY(-SA)? (1\\.0|2\\.0|2\\.5|3\\.0|4\\.0)( (unported|[a-z]{2,3}))?$", Pattern.CASE_INSENSITIVE);
    private static final int MAX_TEXT = 200;

    /** ค่าที่แอดมินกรอก */
    public record Input(String site, String url, String photographer, String license) {
    }

    private ImageCredits() {
    }

    /** "stock" | "designed-by" | "ai" | "web" */
    static String kind(String site) {
        String v = norm(site);
        if (STOCK.stream().anyMatch(s -> s.toLowerCase(Locale.ROOT).equals(v))) return "stock";
        if (DESIGNED_BY.containsKey(v.replaceFirst("^www\\.", "").replaceFirst("\\.com$", ""))) return "designed-by";
        boolean ai = AI_TOOLS.stream().map(t -> t.toLowerCase(Locale.ROOT))
                .anyMatch(t -> v.equals(t) || v.startsWith(t + " ") || v.startsWith(t + "("));
        return ai ? "ai" : "web";
    }

    /** ตรวจแล้วคืน JSON เครดิต — ไม่ครบ/ผิด → 400 รายช่อง (credit.site, credit.url, credit.photographer, credit.license) */
    public static Map<String, Object> validate(Input in) {
        String site = squash(in.site());
        String url = in.url() == null ? "" : in.url().strip();
        String who = squash(in.photographer());
        String license = licenseOf(in.license());
        Map<String, String> errors = new LinkedHashMap<>();
        if (site.isEmpty()) {
            throw new FieldValidationException("site", "กรุณาระบุเว็บหรือเครื่องมือ AI ที่มาของรูป");
        }
        for (var e : Map.of("site", site, "url", url, "photographer", who, "license", license).entrySet()) {
            if (e.getValue().length() > (e.getKey().equals("url") ? 500 : MAX_TEXT)) errors.put(e.getKey(), "ยาวเกินไป");
        }
        String kind = kind(site);
        Map<String, Object> credit = new LinkedHashMap<>();
        if (kind.equals("ai")) {
            credit.put("site", site);
            credit.put("ai", true);
            return done(credit, errors);
        }
        if (RecipePresentation.safeHttpUrl(url) == null) errors.put("url", "กรุณาใส่ลิงก์หน้ารูป (http/https)");
        switch (kind) {
            case "stock" -> {
                if (who.isEmpty()) errors.put("photographer", "กรุณาใส่ชื่อช่างภาพ");
                credit.put("site", STOCK.stream().filter(s -> s.equalsIgnoreCase(site)).findFirst().orElse(site));
                credit.put("photographer", who);
                credit.put("url", url);
            }
            case "designed-by" -> {
                if (who.isEmpty()) errors.put("photographer", "กรุณาใส่ชื่อผู้สร้าง (เครดิต \"designed by ...\")");
                String[] d = DESIGNED_BY.get(norm(site).replaceFirst("^www\\.", "").replaceFirst("\\.com$", ""));
                credit.put("site", d[0]);
                credit.put("photographer", who);
                credit.put("url", d[1]);
                credit.put("page", url);
                credit.put("style", "designed-by");
            }
            default -> {
                if (license.isEmpty()) {
                    errors.put("license", "กรุณาระบุใบอนุญาต (เช่น CC0, CC BY 4.0)");
                } else {
                    String warn = licenseProblem(license);
                    if (warn != null) errors.put("license", warn);
                }
                if (needsName(license) && who.isEmpty()) errors.put("photographer", "ใบอนุญาตนี้ต้องให้เครดิตชื่อผู้สร้าง");
                credit.put("site", site);
                credit.put("url", url);
                credit.put("license", license);
                if (!who.isEmpty()) credit.put("photographer", who);
            }
        }
        return done(credit, errors);
    }

    private static Map<String, Object> done(Map<String, Object> credit, Map<String, String> errors) {
        if (!errors.isEmpty()) throw new FieldValidationException(errors);
        return credit;
    }

    /** CC0 / Public Domain / CC BY x.y ตัวสะกดมาตรฐาน; อื่น ๆ ตามที่กรอก */
    static String licenseOf(String raw) {
        String v = squash(raw);
        String up = v.toUpperCase(Locale.ROOT).replace("PUBLIC DOMAIN", "Public Domain");
        return up.startsWith("CC") || up.startsWith("Public Domain") ? up : v;
    }

    static boolean needsName(String license) {
        return List.of(license.toUpperCase(Locale.ROOT).replace("-", " ").split("\\s+")).contains("BY");
    }

    /** NC / ND ใช้ไม่ได้; BY ต้องมีเวอร์ชัน — ผ่าน → null */
    static String licenseProblem(String license) {
        List<String> parts = List.of(license.toUpperCase(Locale.ROOT).replace("-", " ").split("\\s+"));
        if (parts.contains("NC")) return "ใบอนุญาต NC ห้ามใช้เชิงพาณิชย์ — ใช้รูปนี้ไม่ได้";
        if (parts.contains("ND")) return "ใบอนุญาต ND ห้ามดัดแปลง (ระบบครอป/ย่อรูป) — ใช้รูปนี้ไม่ได้";
        if (needsName(license) && !CC_BY_VERSION.matcher(license).matches()) {
            return "กรุณาระบุเวอร์ชัน เช่น CC BY 4.0 หรือ CC BY-SA 4.0";
        }
        return null;
    }

    private static String norm(String s) {
        return squash(s).toLowerCase(Locale.ROOT);
    }

    private static String squash(String s) {
        return s == null ? "" : s.strip().replaceAll("\\s+", " ");
    }
}
