package com.food.backend.service.recipe;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** อ่านไฟล์รายการ menu_id (บรรทัดละ 1 id, # = comment) — suspect-recipes.txt / non-meal-recipes.txt */
final class RecipeIdList {

    private static final Logger log = LoggerFactory.getLogger(RecipeIdList.class);

    private RecipeIdList() {
    }

    static Set<UUID> read(Resource file, String label) {
        if (file == null || !file.exists()) {
            log.warn("{}: id file not found — nothing excluded", label);
            return Set.of();
        }
        Set<UUID> out = new HashSet<>();
        try (var in = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                String id = line.replaceFirst("#.*$", "").strip();
                if (id.isEmpty()) continue;
                try {
                    out.add(UUID.fromString(id));
                } catch (IllegalArgumentException e) {
                    log.warn("{}: skip invalid id '{}'", label, id);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + label + " list", e);
        }
        return Collections.unmodifiableSet(out);
    }
}
