package com.food.backend.service.airecommend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.food.backend.config.LlmProperties;
import com.food.backend.repository.AiRecommendRepository;
import com.food.backend.repository.UserRecipeLikeRepository;
import com.food.backend.repository.UserRepository;
import com.food.backend.service.airecommend.AiChatService.MealGroup;
import com.food.backend.service.airecommend.AiChatService.Reply;
import com.food.backend.service.airecommend.MenuIndex.Menu;
import com.food.backend.service.analysis.AnalysisRulesTest;
import com.food.backend.service.analysis.llm.LlmClient;
import com.food.backend.service.preference.PreferenceProfileService;
import com.food.backend.service.recipe.RecipePresentation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.util.*;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** คำขอหลายมื้อในระดับ service — เมนูสังเคราะห์ (กำหนดผลได้แน่นอน), LLM ปิด (template) */
class AiChatServiceMultiMealTest {

    private final MenuIndex index = mock(MenuIndex.class);
    private final AiRecommendRepository repo = mock(AiRecommendRepository.class);
    private final ConditionsToken tokens = mock(ConditionsToken.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);
    private final AiChatService.Subject user = new AiChatService.Subject(UUID.randomUUID(), null, null, null);
    private AiChatService service;

    private static Menu menu(String name, List<String> tags, List<String> ingredients) {
        String text = (name + " " + String.join(" ", ingredients) + " " + String.join(" ", tags)).toLowerCase();
        return new Menu(UUID.nameUUIDFromBytes(name.getBytes()), name + " สูตรอร่อย", name, "https://x/" + name.hashCode(),
                new LinkedHashSet<>(tags), List.of(), ingredients, text, text);
    }

    // breakfast tags: เมนูอาหารเช้า เมนูไข่ (ไม่รวมแบบกับข้าว) · lunch: อาหารจานเดียว อาหารตามสั่ง เมนูข้าวกล่อง เมนูเส้น · dinner: เมนูกับข้าว เมนูแกง เมนูต้ม เมนูข้าวราดแกง
    private static final Menu PORK_CONGEE = menu("โจ๊กหมู", List.of("เมนูอาหารเช้า"), List.of("หมูสับ", "ข้าวสวย"));
    private static final Menu PORK_EGG = menu("ไข่ตุ๋นหมูสับ", List.of("เมนูไข่"), List.of("ไข่ไก่", "หมูสับ"));
    private static final Menu TOFU_SOUP = menu("แกงจืดเต้าหู้", List.of("เมนูกับข้าว"), List.of("เต้าหู้", "ผักกาดขาว"));
    private static final Menu TOM_YUM = menu("ต้มยำกุ้ง", List.of("เมนูต้ม"), List.of("กุ้ง", "เห็ดฟาง"));
    private static final Menu FRIED_RICE = menu("ข้าวผัดไข่", List.of("เมนูไข่", "อาหารจานเดียว"), List.of("ข้าวสวย", "ไข่ไก่"));
    private static final Menu NOODLE = menu("ผัดซีอิ๊วไก่", List.of("เมนูเส้น"), List.of("เส้นใหญ่", "ไก่"));
    private static final Menu NOODLE2 = menu("ราดหน้าไก่", List.of("เมนูเส้น"), List.of("เส้นใหญ่", "ไก่", "คะน้า"));

    @BeforeEach
    void setUp() {
        LlmClient llm = mock(LlmClient.class);
        AiAnswerWriter writer = new AiAnswerWriter(llm, new LlmProperties("none", "http://x", "m", Duration.ofSeconds(45),
                "30m", false, 0.3, 400), ConditionParserTest.PROPS, AnalysisRulesTest.loadProps(), new ObjectMapper());
        when(repo.tryIncrement(any(), anyString(), any(), anyInt())).thenReturn(OptionalInt.of(1));
        when(repo.history(any(), any())).thenReturn(List.of());
        when(index.vocabulary()).thenReturn(List.of());
        doAnswer(inv -> { inv.<Consumer<TransactionStatus>>getArgument(0).accept(mock(TransactionStatus.class)); return null; })
                .when(tx).executeWithoutResult(any());
        PreferenceProfileService profiles = mock(PreferenceProfileService.class);
        when(profiles.profileFor(any())).thenReturn(Map.of());
        UserRepository users = mock(UserRepository.class);
        when(users.findById(any())).thenReturn(Optional.empty());
        service = new AiChatService(ConditionParserTest.PROPS, index, repo, writer, tokens, profiles,
                mock(com.food.backend.service.allergy.AllergyService.class),
                mock(UserRecipeLikeRepository.class), mock(RecipePresentation.class), tx, new Random(7), Clock.systemUTC(),
                mock(com.food.backend.service.recipe.RecommendableRecipes.class));
    }

    private void menus(Menu... ms) {
        Map<UUID, Menu> m = new LinkedHashMap<>();
        for (Menu x : ms) m.put(x.id(), x);
        when(index.menus()).thenReturn(m);
    }

    private static List<String> names(MealGroup g) {
        return g.recipes().stream().map(AiChatService.RecipeOut::displayName).toList();
    }

    @SuppressWarnings("unchecked")
    private List<UUID> recorded() {
        ArgumentCaptor<Collection<UUID>> ids = ArgumentCaptor.forClass(Collection.class);
        verify(repo).record(eq(user.userId()), isNull(), ids.capture(), any());
        return List.copyOf(ids.getValue());
    }

    @Test
    void mealWithoutMatchesIsNotFoundOthersStillAnswered() {
        menus(PORK_CONGEE, PORK_EGG, TOFU_SOUP, TOM_YUM, NOODLE);
        Reply r = service.chat(user, "ไม่เอาหมู ขอเมนูเช้ากับเย็น", List.of(), "new", null);
        assertThat(r.groups()).extracting(MealGroup::meal).containsExactly("breakfast", "dinner");
        MealGroup breakfast = r.groups().get(0), dinner = r.groups().get(1);
        assertThat(breakfast.notFound()).isTrue();                       // มื้อเช้ามีแต่หมู → ไม่พบ (ไม่เติมเมนูมื้ออื่น)
        assertThat(breakfast.recipes()).isEmpty();
        assertThat(dinner.notFound()).isFalse();
        assertThat(names(dinner)).hasSize(1).allMatch(n -> n.equals("แกงจืดเต้าหู้") || n.equals("ต้มยำกุ้ง"));
        assertThat(r.reply()).contains("แนะนำเมนูมื้อเย็นให้แล้วนะ").contains("ไม่มีหมูตามที่บอกไว้")
                .contains("ยังไม่พบเมนูสำหรับมื้อเช้า");
        assertThat(r.notices()).contains("ไม่พบเมนูสำหรับมื้อเช้าตามเงื่อนไข");
        assertThat(r.recipes()).hasSize(1);                               // recipes = รวมทุกมื้อ
        assertThat(recorded()).hasSize(1);                                // บันทึกเฉพาะที่แสดงจริง
        verify(repo, times(1)).tryIncrement(any(), anyString(), any(), anyInt());   // หลายมื้อ = 1 โควตา
    }

    @Test
    void noMenuRepeatsAcrossMealsEvenWhenTagsOverlap() {
        // ข้าวผัดไข่เป็นทั้งมื้อเช้าและกลางวัน (อาหารจานเดียว) — มื้อเช้ามีแค่เมนูนี้ → มื้อกลางวันต้องได้เมนูอื่น
        menus(FRIED_RICE, NOODLE);
        Reply r = service.chat(user, "ขอเมนูเช้ากับเที่ยง", List.of(), "new", null);
        assertThat(names(r.groups().get(0))).containsExactly("ข้าวผัดไข่");
        assertThat(names(r.groups().get(1))).containsExactly("ผัดซีอิ๊วไก่");
        assertThat(recorded()).hasSize(2);
        // ถ้ามื้อกลางวันมีแต่เมนูที่ซ้ำ → ไม่พบ (ห้ามซ้ำข้ามมื้อ)
        reset(repo);
        when(repo.tryIncrement(any(), anyString(), any(), anyInt())).thenReturn(OptionalInt.of(1));
        menus(FRIED_RICE);
        Reply only = service.chat(user, "ขอเมนูเช้ากับเที่ยง", List.of(), "new", null);
        assertThat(names(only.groups().get(0))).containsExactly("ข้าวผัดไข่");
        assertThat(only.groups().get(1).notFound()).isTrue();
    }

    @Test
    void allMealsNotFoundIsPolite() {
        menus(PORK_CONGEE, PORK_EGG);
        Reply r = service.chat(user, "ไม่เอาหมู ขอเมนูทั้งวัน", List.of(), "new", null);
        assertThat(r.groups()).hasSize(3).allMatch(MealGroup::notFound);
        assertThat(r.recipes()).isEmpty();
        assertThat(r.reply()).startsWith("ขอโทษนะ ยังไม่พบเมนูสำหรับมื้อเช้า มื้อกลางวัน และมื้อเย็น");
        verify(repo, never()).record(any(), any(), any(), any());
    }

    @Test
    void moreForOneMealSkipsMenusShownAndCountsNoQuota() {
        menus(TOFU_SOUP, TOM_YUM, NOODLE, NOODLE2);
        Conditions c = new ConditionParser(ConditionParserTest.PROPS, List.of()).parse("ขอเมนูเที่ยงกับเย็น", List.of());
        when(tokens.verify("tok")).thenReturn(c);
        Reply r = service.chat(user, null, List.of(), "more", "tok", "lunch", List.of(NOODLE.id(), TOM_YUM.id()));
        assertThat(r.groups()).extracting(MealGroup::meal).containsExactly("lunch");
        assertThat(names(r.groups().get(0))).containsExactly("ราดหน้าไก่");    // ไม่ใช่ผัดซีอิ๊วที่กำลังแสดง
        verify(repo, never()).tryIncrement(any(), anyString(), any(), anyInt());
    }

    @Test
    void singleMealStillUsesOldPath() {
        menus(PORK_CONGEE, TOFU_SOUP);
        Reply r = service.chat(user, "ขอเมนูเช้า", List.of(), "new", null);
        assertThat(r.groups()).isEmpty();
        assertThat(r.recipes()).hasSize(1);
    }
}
