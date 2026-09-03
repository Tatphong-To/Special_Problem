package com.food.backend.api.browse;

import com.food.backend.api.browse.dto.CategoryDto;
import com.food.backend.service.browse.MetadataService;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
@Tag(name = "Metadata", description = "tags / categories — public")
@SecurityRequirements // public
public class MetadataController {

    private final MetadataService service;

    public MetadataController(MetadataService service) {
        this.service = service;
    }

    @GetMapping("/tags")
    public List<String> tags() {
        return service.tags();
    }

    /** 6 หมวดวัตถุดิบ — ใช้ทั้ง browse filter (5.6) และ category-fallback link (5.5). */
    @GetMapping("/categories")
    public List<CategoryDto> categories() {
        return service.categories();
    }
}
