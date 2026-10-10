package com.food.backend.service.browse;

import com.food.backend.api.browse.dto.RecipeDetail.ProductOffer;
import com.food.backend.repository.ProductRepository.IngredientOffer;
import com.food.backend.service.recipe.RecipePresentation;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * แปลงแถว product → สินค้าเปรียบเทียบในหน้ารายละเอียดเมนู (กล่อง "สนใจซื้อ").
 * ร้านละไม่เกิน 1 ชิ้น (query เลือกถูกสุดมาแล้ว), ลำดับคงที่ BIGC → LOTUS, ร้านอื่น/ลิงก์หรือรูปไม่ใช่ http(s) ตัดทิ้ง.
 */
public final class ProductOffers {

    /** ลำดับร้านในกล่อง (ตามดีไซน์: Big C ซ้าย, Lotus's ขวา) */
    static final List<String> STORE_ORDER = List.of("BIGC", "LOTUS");
    private static final ZoneId BANGKOK = ZoneId.of("Asia/Bangkok");

    /** ขนาดท้ายชื่อ: ตัวเลข + หน่วย ไปจนจบชื่อ (เช่น "500ก.", "10 แผ่น 200 กรัม", "125 กรัม แพ็ค 4", "100 กรัม X6") */
    private static final Pattern SIZE = Pattern.compile(
            "(?:\\s|(?<=[ก-๙]))(\\d+(?:[.,]\\d+)?\\s*(?:กิโลกรัม|กก\\.?|กรัม|ก\\.|มิลลิลิตร|มล\\.?|ลิตร|ล\\.|ซีซี\\.?|cc|kg|g|ml|l"
                    + "|ฟอง|ชิ้น|แผ่น|ลูก|ซอง|ขวด|ถุง|แพ็ค|แพค|กระป๋อง|หัว|ต้น|กำ|ถาด|กล่อง)(?![ก-๙A-Za-z]).*)$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    /** หน่วยขายท้ายชื่อ "ซีพี น่องติดสะโพกไก่ กก.ละ" / "หอมแดง แพ็คละ" → กก. / แพ็ค */
    private static final Pattern PER_UNIT = Pattern.compile(
            "\\s*(กก\\.|กิโลกรัม|แพ็ค|แพค|ชิ้น|ถุง|ฟอง|ลูก|หัว|กำ|ถาด|กล่อง|ขีด)\\s*ละ\\s*$");

    private ProductOffers() {
    }

    public static List<ProductOffer> of(List<IngredientOffer> rows) {
        List<ProductOffer> out = new ArrayList<>();
        for (IngredientOffer r : rows) {
            String store = storeCode(r.getSource());
            String url = RecipePresentation.safeHttpUrl(r.getSourceUrl());
            String img = RecipePresentation.safeHttpUrl(r.getImageUrl());
            if (store == null || url == null || img == null) continue;
            if (out.stream().anyMatch(o -> o.store().equals(store))) continue;
            String[] ns = splitSize(r.getProductName());
            LocalDate at = r.getScrapedAt() == null ? null : r.getScrapedAt().atZone(BANGKOK).toLocalDate();
            out.add(new ProductOffer(store, ns[0], ns[1], ns[2], r.getPrice(), img, url, at));
        }
        out.sort(Comparator.comparingInt(o -> STORE_ORDER.indexOf(o.store())));
        return List.copyOf(out);
    }

    /** product.source ("BigC", "Lotus") → BIGC | LOTUS; ร้านอื่น → null */
    static String storeCode(String source) {
        if (source == null) return null;
        String s = source.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        if (s.startsWith("bigc")) return "BIGC";
        if (s.startsWith("lotus")) return "LOTUS";
        return null;
    }

    /** ชื่อสินค้า → [ชื่อ, ขนาด|null, หน่วยขาย|null] */
    static String[] splitSize(String productName) {
        String name = productName == null ? "" : productName.trim();
        String unit = null;
        Matcher per = PER_UNIT.matcher(name);
        if (per.find() && per.start() > 0) {
            unit = per.group(1).equals("กิโลกรัม") ? "กก." : per.group(1).replace("แพค", "แพ็ค");
            name = name.substring(0, per.start()).trim();
        }
        Matcher m = SIZE.matcher(name);
        if (m.find()) {
            String base = name.substring(0, m.start()).trim();
            if (!base.isEmpty()) return new String[]{base, m.group(1).trim(), unit};
        }
        return new String[]{name, null, unit};
    }
}
