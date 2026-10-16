package com.food.backend.service.browse;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** ลิงก์หน้าใบอนุญาตของเครดิตรูป (CC BY / CC BY-SA ตามเวอร์ชันที่กรอก) */
class LicenseUrlTest {

    @Test
    void ccBy_andBySa_linkToVersionedLicensePage() {
        assertThat(RecipeQueryService.licenseUrl("CC BY-SA 4.0")).isEqualTo("https://creativecommons.org/licenses/by-sa/4.0/");
        assertThat(RecipeQueryService.licenseUrl("CC BY 2.0")).isEqualTo("https://creativecommons.org/licenses/by/2.0/");
        assertThat(RecipeQueryService.licenseUrl("cc  by-sa 2.5")).isEqualTo("https://creativecommons.org/licenses/by-sa/2.5/");
        assertThat(RecipeQueryService.licenseUrl("CC BY-SA 3.0 Unported")).isEqualTo("https://creativecommons.org/licenses/by-sa/3.0/");
        assertThat(RecipeQueryService.licenseUrl("CC BY 3.0 TH")).isEqualTo("https://creativecommons.org/licenses/by/3.0/th/");
    }

    @Test
    void noLink_forPublicDomain_missingVersion_orOtherLicenses() {
        assertThat(RecipeQueryService.licenseUrl("CC0")).isNull();
        assertThat(RecipeQueryService.licenseUrl("Public Domain")).isNull();
        assertThat(RecipeQueryService.licenseUrl("CC BY")).isNull();
        assertThat(RecipeQueryService.licenseUrl("CC BY-SA 5.0")).isNull();
        assertThat(RecipeQueryService.licenseUrl("CC BY 4.0 th")).isNull();          // 4.0 ไม่มีรุ่นพอร์ต
        assertThat(RecipeQueryService.licenseUrl("CC BY-NC 4.0")).isNull();
        assertThat(RecipeQueryService.licenseUrl(null)).isNull();
    }
}
