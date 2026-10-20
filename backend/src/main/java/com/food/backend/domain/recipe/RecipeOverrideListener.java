package com.food.backend.domain.recipe;

import com.food.backend.service.recipe.RecipeOverrides;
import jakarta.persistence.PostLoad;
import org.springframework.stereotype.Component;

/**
 * ใส่ค่าที่แอดมินทับลง entity {@link Recipe} หลังโหลด (Recipe เป็น @Immutable — ค่าที่ใส่ไม่ถูกเขียนกลับตาราง recipe).
 * Hibernate สร้างผ่าน Spring bean container จึงฉีด {@link RecipeOverrides} ได้
 */
@Component
public class RecipeOverrideListener {

    private final RecipeOverrides overrides;

    public RecipeOverrideListener(RecipeOverrides overrides) {
        this.overrides = overrides;
    }

    @PostLoad
    public void apply(Recipe r) {
        var o = overrides.of(r.getMenuId());
        if (o == null) return;
        if (o.tags() != null) r.setTags(o.tags());
        if (o.cdnImageUrl() != null) {
            r.setCdnImageUrl(o.cdnImageUrl());
            r.setImageCredit(o.imageCredit());
        }
    }
}
