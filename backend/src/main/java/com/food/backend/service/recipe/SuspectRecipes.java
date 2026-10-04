package com.food.backend.service.recipe;

import com.food.backend.config.RecipeQualityProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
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
        this.ids = props.excludeSuspects() ? load(props) : Set.of();
        log.info("recipe-quality: exclude-suspects={} ({} recipes hidden from random)", props.excludeSuspects(), ids.size());
    }

    /** true = ไม่ควรสุ่ม/แสดงในแบนเนอร์ */
    public boolean isExcluded(UUID recipeId) {
        return ids.contains(recipeId);
    }

    public Set<UUID> ids() {
        return ids;
    }

    private static Set<UUID> load(RecipeQualityProperties props) {
        if (props.suspectIdsFile() == null || !props.suspectIdsFile().exists()) {
            log.warn("recipe-quality: suspect-ids-file not found — nothing excluded");
            return Set.of();
        }
        Set<UUID> out = new HashSet<>();
        try (var in = new BufferedReader(new InputStreamReader(props.suspectIdsFile().getInputStream(),
                StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                String id = line.replaceFirst("#.*$", "").strip();
                if (id.isEmpty()) continue;
                try {
                    out.add(UUID.fromString(id));
                } catch (IllegalArgumentException e) {
                    log.warn("recipe-quality: skip invalid id '{}'", id);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("cannot read recipe-quality suspect list", e);
        }
        return Collections.unmodifiableSet(out);
    }
}
