package com.food.backend.service.airecommend;

import com.food.backend.config.AiRecommendProperties;
import com.food.backend.service.airecommend.MenuIndex.Menu;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * "ขอเมนูแกง แซ่บๆ เผ็ดสุดๆ" กับข้อมูลเมนูจริง (อ่านอย่างเดียว) — เดิมได้ต้มเล้ง / ต้มกระดูกหมู
 * (ต้มเล้งติด tag เมนูแกงด้วย และ "แกง" เป็นความชอบเดียวกับ "ต้ม"); ตอนนี้กองมีแต่เมนูแกงตามชื่อ
 */
@SpringBootTest
class CurryRequestDataTest {

    @Autowired MenuIndex index;
    @Autowired AiRecommendProperties props;

    private PoolBuilder.Pool pool(String message) {
        Conditions c = new ConditionParser(props, index.vocabulary()).parse(message, List.of());
        return new PoolBuilder(props).build(index.menus().values(), c, List.of(), m -> 0);
    }

    private List<Menu> menus(PoolBuilder.Pool p) {
        return p.ids().stream().map(index.menus()::get).toList();
    }

    private boolean curryName(Menu m) {
        String n = m.shortName().replace("พริกแกง", "").replace("เครื่องแกง", "");
        return props.preferenceSubtypes().get(0).nameWords().stream().anyMatch(n::contains);
    }

    @Test
    void spicyCurryRequestGivesOnlyCurries() {
        var p = pool("ขอเมนูแกง แซ่บๆ เผ็ดสุดๆ");
        List<Menu> ms = menus(p);
        assertThat(ms).hasSizeGreaterThanOrEqualTo(3)
                .allSatisfy(m -> assertThat(curryName(m)).as(m.shortName()).isTrue())
                .noneSatisfy(m -> assertThat(m.shortName()).startsWith("ต้ม"));
        assertThat(ms).extracting(Menu::shortName).doesNotContain("ต้มเล้ง", "ต้มกระดูกหมู");
        assertThat(p.notices()).doesNotContain(props.preferenceSubtypes().get(0).fallbackNotice());
    }

    @Test
    void soupRequestStillGetsSoups() {
        assertThat(menus(pool("ขอเมนูต้มเผ็ดๆ"))).anySatisfy(m -> assertThat(m.shortName()).startsWith("ต้ม"));
    }
}
