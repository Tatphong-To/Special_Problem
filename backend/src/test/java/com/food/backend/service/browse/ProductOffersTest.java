package com.food.backend.service.browse;

import com.food.backend.api.browse.dto.RecipeDetail.ProductOffer;
import com.food.backend.repository.ProductRepository.IngredientOffer;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ProductOffersTest {

    private static final UUID ING = UUID.randomUUID();

    private static IngredientOffer row(String source, String name, String price, String img, String url, Instant at) {
        return new IngredientOffer() {
            public UUID getIngredientId() { return ING; }
            public String getSource() { return source; }
            public String getProductName() { return name; }
            public BigDecimal getPrice() { return price == null ? null : new BigDecimal(price); }
            public String getImageUrl() { return img; }
            public String getSourceUrl() { return url; }
            public Instant getScrapedAt() { return at; }
        };
    }

    @Test
    void bigcBeforeLotus_onePerStore_andCollectedAtInBangkokDate() {
        List<ProductOffer> out = ProductOffers.of(List.of(
                row("Lotus", "โลตัส เนื้อไก่หั่นชิ้น 400 กรัม", "65", "https://l/i.jpg", "https://l/p", null),
                row("BigC", "เกษตร เต้าหู้ 200 ก.", "13", "https://b/i.jpg", "https://b/p", Instant.parse("2026-09-01T18:30:00Z")),
                row("BigC", "ชิ้นที่สองของร้านเดิม", "1", "https://b/j.jpg", "https://b/q", null)));
        assertThat(out).extracting(ProductOffer::store).containsExactly("BIGC", "LOTUS");
        assertThat(out.get(0).url()).isEqualTo("https://b/p");
        assertThat(out.get(0).collectedAt()).isEqualTo(LocalDate.of(2026, 9, 2));
        assertThat(out.get(1).collectedAt()).isNull();
    }

    @Test
    void unsafeUrlOrImageOrUnknownStore_dropped() {
        List<ProductOffer> out = ProductOffers.of(List.of(
                row("BigC", "x", "1", "https://b/i.jpg", "javascript:alert(1)", null),
                row("Lotus", "y", "2", "data:image/png;base64,AA", "https://l/p", null),
                row("Makro", "z", "3", "https://m/i.jpg", "https://m/p", null)));
        assertThat(out).isEmpty();
    }

    @Test
    void lotusOnly_singleOffer_priceMayBeNull() {
        List<ProductOffer> out = ProductOffers.of(List.of(row("Lotus", "น้ำปลา", null, "https://l/i.jpg", "http://l/p", null)));
        assertThat(out).singleElement().satisfies(o -> {
            assertThat(o.store()).isEqualTo("LOTUS");
            assertThat(o.price()).isNull();
        });
    }

    @Test
    void splitSize_fromProductName() {
        assertThat(ProductOffers.splitSize("ดาห์เลีย มอสซาเรลล่าชีส 10 แผ่น 200 กรัม"))
                .containsExactly("ดาห์เลีย มอสซาเรลล่าชีส", "10 แผ่น 200 กรัม", null);
        assertThat(ProductOffers.splitSize("โกกิแป้งทอดกรอบ 500ก.")).containsExactly("โกกิแป้งทอดกรอบ", "500ก.", null);
        assertThat(ProductOffers.splitSize("ดัชชี่ โยเกิร์ต รสธรรมชาติ 125 กรัม แพ็ค 4"))
                .containsExactly("ดัชชี่ โยเกิร์ต รสธรรมชาติ", "125 กรัม แพ็ค 4", null);
        assertThat(ProductOffers.splitSize("ซีพี น่องติดสะโพกไก่ กก.ละ")).containsExactly("ซีพี น่องติดสะโพกไก่", null, "กก.");
        assertThat(ProductOffers.splitSize("ฉัตร ข้าวหอม 100% ถุงสีม่วง 5 กก."))
                .containsExactly("ฉัตร ข้าวหอม 100% ถุงสีม่วง", "5 กก.", null);
        assertThat(ProductOffers.splitSize("ใบมะกรูด")).containsExactly("ใบมะกรูด", null, null);
        assertThat(ProductOffers.splitSize("โลตัส ใบมะกรูด 20 กรัม แพ็คละ")).containsExactly("โลตัส ใบมะกรูด", "20 กรัม", "แพ็ค");
        assertThat(ProductOffers.splitSize("เห็ดชิเมจิขาว แพ็คละ")).containsExactly("เห็ดชิเมจิขาว", null, "แพ็ค");
        assertThat(ProductOffers.splitSize("น้องพรซอสพริกไทยดำ320กรัม")).containsExactly("น้องพรซอสพริกไทยดำ", "320กรัม", null);
        assertThat(ProductOffers.splitSize("ฉัตร ข้าวหอม 100%")).containsExactly("ฉัตร ข้าวหอม 100%", null, null);
    }
}
