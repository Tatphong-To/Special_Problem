package com.food.backend.service.admin;

import com.food.backend.service.recipe.RecommendableRecipes;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.PreparedStatement;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * สถานะข้อมูลของระบบ (อ่านอย่างเดียว) — การ์ด "สถานะข้อมูล" หน้าหลักแอดมิน + กระดิ่งเรื่องที่ต้องจัดการ.
 * "เมนูที่แนะนำ" = มีรูปต้นทาง (ใช้คัดเมนู) และไม่อยู่ในรายการซ่อน (RecommendableRecipes);
 * ราคาสินค้า: product.scraped_at ยังว่างทั้งตาราง → ใช้เวลาที่โหลดเข้าระบบ (created_at) แทน
 */
@Service
public class AdminDataStatusService {

    /** ราคาสินค้าที่อัปเดตเกินกี่วันถือว่าเก่า (แจ้งเตือน) */
    public static final int STALE_PRICE_DAYS = 30;

    public record ProductSource(String source, String label, long products, OffsetDateTime updatedAt, boolean stale) {
    }

    public record DataStatus(OffsetDateTime menusUpdatedAt, long totalMenus, long recommendedMenus, long hiddenMenus,
                             long menusWithImage, long menusWithoutImage, long recommendedWithoutImage,
                             List<ProductSource> products, long ingredientsWithoutGroup, long ingredientsTotal) {
    }

    /** severity: warn | info; link = หน้าแอดมินที่เกี่ยวข้อง */
    public record Notification(String key, String title, String detail, long count, String link, String severity) {
    }

    private final JdbcTemplate jdbc;
    private final RecommendableRecipes recommendable;
    private final Clock clock;

    public AdminDataStatusService(JdbcTemplate jdbc, RecommendableRecipes recommendable, Clock clock) {
        this.jdbc = jdbc;
        this.recommendable = recommendable;
        this.clock = clock;
    }

    public DataStatus status() {
        UUID[] hidden = recommendable.hiddenIds().toArray(UUID[]::new);
        var menus = jdbc.query(con -> {
            PreparedStatement ps = con.prepareStatement("""
                    SELECT count(*),
                           count(*) FILTER (WHERE has_source_image AND NOT hidden),
                           count(*) FILTER (WHERE hidden),
                           count(*) FILTER (WHERE cdn_image_url IS NOT NULL),
                           count(*) FILTER (WHERE has_source_image AND NOT hidden AND cdn_image_url IS NULL)
                    FROM (SELECT coalesce(o.cdn_image_url, r.cdn_image_url) AS cdn_image_url,
                                 (r.image_url IS NOT NULL AND r.image_url <> '') AS has_source_image,
                                 r.menu_id = ANY(?) AS hidden
                          FROM recipe r LEFT JOIN recipe_override o ON o.menu_id = r.menu_id) r""");
            ps.setArray(1, con.createArrayOf("uuid", hidden));
            return ps;
        }, rs -> {
            rs.next();
            return new long[]{rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5)};
        });
        OffsetDateTime menusUpdatedAt = jdbc.queryForObject("SELECT max(scraped_at) FROM recipe", OffsetDateTime.class);

        OffsetDateTime staleBefore = OffsetDateTime.now(clock).minusDays(STALE_PRICE_DAYS);
        List<ProductSource> products = new ArrayList<>();
        jdbc.query("""
                SELECT source, count(*), max(coalesce(scraped_at, created_at)) FROM product
                WHERE source IS NOT NULL GROUP BY source ORDER BY source""", rs -> {
            OffsetDateTime at = rs.getObject(3, OffsetDateTime.class);
            products.add(new ProductSource(rs.getString(1), sourceLabel(rs.getString(1)), rs.getLong(2), at,
                    at == null || at.isBefore(staleBefore)));
        });

        var ingredients = jdbc.queryForObject("""
                SELECT count(DISTINCT ri.ingredient_id) FILTER (WHERE NOT EXISTS
                         (SELECT 1 FROM ingredient_food_group g WHERE g.ingredient_id = ri.ingredient_id)),
                       count(DISTINCT ri.ingredient_id)
                FROM recipe_ingredient ri""", (rs, i) -> new long[]{rs.getLong(1), rs.getLong(2)});

        return new DataStatus(menusUpdatedAt, menus[0], menus[1], menus[2], menus[3], menus[0] - menus[3], menus[4],
                products, ingredients[0], ingredients[1]);
    }

    /** เรื่องที่ต้องจัดการ (count = 0 → ไม่แสดง) */
    public List<Notification> notifications() {
        DataStatus s = status();
        List<Notification> out = new ArrayList<>();
        if (s.recommendedWithoutImage() > 0) {
            out.add(new Notification("menu-no-image", "เมนูที่แนะนำแต่ยังไม่มีรูป",
                    s.recommendedWithoutImage() + " เมนู — ผู้ใช้เห็นภาพสำรองแทน", s.recommendedWithoutImage(),
                    "/admin/menus?status=recommended&image=none", "warn"));
        }
        List<ProductSource> stale = s.products().stream().filter(ProductSource::stale).toList();
        if (!stale.isEmpty()) {
            out.add(new Notification("price-stale", "ราคาสินค้าไม่อัปเดตเกิน " + STALE_PRICE_DAYS + " วัน",
                    String.join(", ", stale.stream().map(ProductSource::label).toList()), stale.size(),
                    "/admin?focus=data-status", "warn"));
        }
        if (s.ingredientsWithoutGroup() > 0) {
            out.add(new Notification("ingredient-no-group", "วัตถุดิบที่ยังไม่มีหมู่อาหาร",
                    s.ingredientsWithoutGroup() + " จาก " + s.ingredientsTotal() + " รายการที่ใช้ในเมนู",
                    s.ingredientsWithoutGroup(), "/admin?focus=data-status", "info"));
        }
        return out;
    }

    static String sourceLabel(String source) {
        return switch (source.toLowerCase()) {
            case "bigc" -> "Big C";
            case "lotus" -> "Lotus's";
            default -> source;
        };
    }
}
