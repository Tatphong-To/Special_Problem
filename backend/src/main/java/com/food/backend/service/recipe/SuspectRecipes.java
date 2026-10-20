package com.food.backend.service.recipe;

import com.food.backend.config.RecipeQualityProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

/**
 * รายการเมนูที่ข้อมูล "น่าจะไม่ตรง" — ใช้ตัดออกจากการสุ่มและรูปแบนเนอร์ระหว่างรอแก้ข้อมูล
 * (เปิด/ปิดด้วย app.recipe-quality.exclude-suspects). ไม่กระทบหน้ารายละเอียดเมนู.
 */
@Component
public class SuspectRecipes {

    private static final Logger log = LoggerFactory.getLogger(SuspectRecipes.class);

    private final Set<UUID> ids;

    public SuspectRecipes(RecipeQualityProperties props) {
        this.ids = props.excludeSuspects() ? RecipeIdList.read(props.suspectIdsFile(), "recipe-quality") : Set.of();
        log.info("recipe-quality: exclude-suspects={} ({} recipes hidden from random)", props.excludeSuspects(), ids.size());
    }

    /** true = ไม่ควรสุ่ม/แสดงในแบนเนอร์ */
    public boolean isExcluded(UUID recipeId) {
        return ids.contains(recipeId);
    }

    public Set<UUID> ids() {
        return ids;
    }
}
