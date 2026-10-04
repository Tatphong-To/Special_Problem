package com.food.backend.service.recipe;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.config.RecipeDisplayProperties;
import com.food.backend.config.RecipeDisplayProperties.Highlight;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RecipePresentationTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private final RecipePresentation p = new RecipePresentation(new RecipeDisplayProperties(List.of(
            new Highlight("สุขภาพดี", "heart", List.of("อาหารเพื่อสุขภาพ")),
            new Highlight("โปรตีน", "protein", List.of("เมนูไก่", "เมนูหมู")),
            new Highlight("ทำง่าย", "clock", List.of("เมนูทำง่าย")),
            new Highlight("อาหารจานเดียว", "plate", List.of("อาหารจานเดียว"))),
            3, List.of("รวมสูตรวิธีทำ", "สูตรวิธีทำ", "แจกวิธีทำ", "แจกสูตร", "แกะสูตร", "วิธีทำ", "วิธีชง", "สูตร", "แจก"),
            List.of("วิธีทำ")));

    @Test
    void shortNames() {
        assertThat(p.shortName("วิธีทำ หมูย่างเกาหลี เนื้อนุ่มติดมัน เผ็ดอร่อย")).isEqualTo("หมูย่างเกาหลี");
        assertThat(p.shortName("วิธีทำผัดเผ็ดกบใส่ใบยี่หร่า รสจัดจ้าน")).isEqualTo("ผัดเผ็ดกบใส่ใบยี่หร่า");
        assertThat(p.shortName("แจกสูตร แคปหมู ไม่ตากแดด")).isEqualTo("แคปหมู");
        assertThat(p.shortName("ข้าวผัดอเมริกัน อาหารสุดอร่อย")).isEqualTo("ข้าวผัดอเมริกัน");
        assertThat(p.shortName("วิธีทำ ยำ แซ่บนัว")).isEqualTo("ยำ แซ่บนัว");   // วลีแรกสั้นเกิน (<3) → ชื่อเต็ม
        assertThat(p.shortName("ต้มยำ")).isEqualTo("ต้มยำ");
        // ข้อมูลต้นทางบางบทความพิมพ์ "ำ" เป็น นิคหิต+สระอา
        assertThat(p.shortName("วิธีทํา บะหมี่เกี๊ยว หมูเด้ง")).isEqualTo("บะหมี่เกี๊ยว");
        // คำนำหน้าแบบอื่น / ซ้อนกัน (ข้อมูลจริง)
        assertThat(p.shortName("วิธีชง คาปูชิโน่ แบบไม่ใช้เครื่อง")).isEqualTo("คาปูชิโน่");
        assertThat(p.shortName("วิธีชงโอเลี้ยง กาแฟโบราณ")).isEqualTo("โอเลี้ยง");
        assertThat(p.shortName("แกะสูตร ไก่ทอดสไตล์อเมริกัน ทำกินเอง")).isEqualTo("ไก่ทอดสไตล์อเมริกัน");
        assertThat(p.shortName("สูตรวิธีทำ ชาบูหม่าล่า สูตรน้ำซุปแซ่บ")).isEqualTo("ชาบูหม่าล่า");
        assertThat(p.shortName("แจก สูตรบาร์บีคิวเสียบไม้ รสเด็ด")).isEqualTo("บาร์บีคิวเสียบไม้");
        assertThat(p.shortName("แจกวิธีทำหมูเค็มรสเด็ด ทำกินก็ได้")).isEqualTo("หมูเค็มรสเด็ด");
        assertThat(p.shortName("แจกสูตร วิธีทำไก่ทอดหาดใหญ่ พร้อมสูตรน้ำจิ้ม")).isEqualTo("ไก่ทอดหาดใหญ่");
        assertThat(p.shortName("5 สูตรพิซซ่า แป้งนุ่ม")).isEqualTo("พิซซ่า");
        assertThat(p.shortName("3 ชั้นหมูกรอบ อร่อย")).isEqualTo("3 ชั้นหมูกรอบ อร่อย");   // ตัวเลขที่ไม่ตามด้วยคำนำหน้า → ไม่ตัด
        // ชื่อภาษาอังกฤษหลายคำ: เอาคำอังกฤษที่ติดกันจนถึงคำไทยคำแรก
        assertThat(p.shortName("แจกสูตร Butter Tteok ขนมสุดไวรัล กรอบนอกหนึบใน")).isEqualTo("Butter Tteok");
        assertThat(p.shortName("วิธีทำ Jalapeno Grapefruit Margarita เปรี้ยวซ่า")).isEqualTo("Jalapeno Grapefruit Margarita");
        assertThat(p.shortName("วิธีทำ B-52 ค็อกเทล เลเยอร์สวย")).isEqualTo("B-52");
        assertThat(p.shortName("Ratatouille เมนูผักสไตล์ฝรั่งเศส")).isEqualTo("Ratatouille");
        // เครื่องหมายคำพูดที่ครอบชื่อ
        assertThat(p.shortName("วิธีทำ “สังขยาฟักทอง” ไม่ใส่แป้ง เนื้อเนียน")).isEqualTo("สังขยาฟักทอง");
        assertThat(p.shortName("แจกสูตร “คอหมูย่าง” บนเตาย่างหินลาวา")).isEqualTo("คอหมูย่าง");
        assertThat(p.shortName("“ข้าวมัน ไก่” สูตรเด็ด")).isEqualTo("ข้าวมัน ไก่");             // ในเครื่องหมายมีช่องว่างได้
        assertThat(p.shortName("\"ผัดไทย\" เส้นจันท์")).isEqualTo("ผัดไทย");
        assertThat(p.shortName("“ต้มยำกุ้ง น้ำข้น อร่อย")).isEqualTo("ต้มยำกุ้ง");             // ไม่มีเครื่องหมายปิด → วลีแรก ตัดเครื่องหมายออก
    }

    @Test
    void descriptionDropsLeadingHowTo() {
        assertThat(p.description("วิธีทำ ไข่เจียวหมูสับ ไข่กรอบฟูก")).isEqualTo("ไข่เจียวหมูสับ ไข่กรอบฟูก");
        assertThat(p.description("วิธีทําข้าวผัด อร่อย")).isEqualTo("ข้าวผัด อร่อย");
        assertThat(p.description("ชวนทำ ฟักทองแกงบวด")).isEqualTo("ชวนทำ ฟักทองแกงบวด");   // ไม่ใช่คำนำหน้าที่ตั้งไว้
        assertThat(p.description("สูตรนี้อร่อย")).isEqualTo("สูตรนี้อร่อย");             // ไม่ตัด "สูตร" ในคำอธิบาย
        assertThat(p.description("   ")).isNull();
        assertThat(p.description(null)).isNull();
    }

    @Test
    void highlightsFollowConfigOrderAndLimit() {
        var tags = JSON.valueToTree(List.of("อาหารจานเดียว", "เมนูทำง่าย", "เมนูไก่", "อาหารเพื่อสุขภาพ"));
        assertThat(p.highlights(tags, false)).extracting(RecipePresentation.Chip::label)
                .containsExactly("สุขภาพดี", "โปรตีน", "ทำง่าย");
        assertThat(p.highlights(tags, true)).hasSize(2); // มีแคลอรี่ 1 ป้าย → highlights เหลือ 2
        assertThat(p.highlights(JSON.valueToTree(List.of("อื่นๆ")), false)).isEmpty();
        assertThat(p.highlights(null, false)).isEmpty();
    }

    @Test
    void stepTextDropsDuplicatedNumber() {
        assertThat(p.stepText("1 นำซี่โครงหมู ไปล้าง")).isEqualTo("นำซี่โครงหมู ไปล้าง");
        assertThat(p.stepText("12. ตั้งกระทะ")).isEqualTo("ตั้งกระทะ");
        assertThat(p.stepText("ใส่ไข่ 2 ฟอง")).isEqualTo("ใส่ไข่ 2 ฟอง");
        assertThat(p.stepText("  3  ")).isNull();
    }

    @Test
    void onlyHttpLinksAreAllowed() {
        assertThat(RecipePresentation.safeHttpUrl("https://www.lotuss.com/th/product/1")).isEqualTo("https://www.lotuss.com/th/product/1");
        assertThat(RecipePresentation.safeHttpUrl("HTTP://bigc.co.th/x")).isNotNull();
        assertThat(RecipePresentation.safeHttpUrl("javascript:alert(1)")).isNull();
        assertThat(RecipePresentation.safeHttpUrl("data:text/html,x")).isNull();
        assertThat(RecipePresentation.safeHttpUrl("//evil.com/x")).isNull();
        assertThat(RecipePresentation.safeHttpUrl("not a url")).isNull();
        assertThat(RecipePresentation.safeHttpUrl(null)).isNull();
    }
}
