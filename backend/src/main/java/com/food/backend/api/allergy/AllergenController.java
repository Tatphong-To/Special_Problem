package com.food.backend.api.allergy;

import com.food.backend.service.allergy.AllergenMatcher;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** ตัวเลือกอาหารที่แพ้ (จาก allergens.yml) สำหรับหน้าโปรไฟล์ — public */
@RestController
@RequestMapping("/api/allergens")
@Tag(name = "Allergens")
@SecurityRequirements
public class AllergenController {

    public record Option(String key, String label) {
    }

    public record AllergenOptions(List<Option> items, int customMaxItems, int customMaxLength) {
    }

    private final AllergenMatcher matcher;

    public AllergenController(AllergenMatcher matcher) {
        this.matcher = matcher;
    }

    @GetMapping
    @Operation(summary = "ตัวเลือกอาหารที่แพ้มาตรฐาน + ข้อจำกัดของรายการที่เพิ่มเอง")
    public AllergenOptions options() {
        return new AllergenOptions(matcher.options().stream().map(i -> new Option(i.key(), i.label())).toList(),
                matcher.props().customMaxItems(), matcher.props().customMaxLength());
    }
}
