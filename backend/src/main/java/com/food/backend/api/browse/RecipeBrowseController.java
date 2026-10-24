package com.food.backend.api.browse;

import com.food.backend.api.browse.dto.RecipeDetail;
import com.food.backend.api.browse.dto.RecipeSearchItem;
import com.food.backend.api.browse.dto.RecipeSummary;
import com.food.backend.api.common.PageRequests;
import com.food.backend.api.common.PageResponse;
import com.food.backend.security.AuthPrincipal;
import com.food.backend.service.browse.RecipeQueryService;
import com.food.backend.service.browse.RecipeSearchService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/recipes")
@Tag(name = "Recipes", description = "ค้นหา / เรียกดูเมนู — public")
@SecurityRequirements // public
public class RecipeBrowseController {

    private final RecipeQueryService service;
    private final RecipeSearchService searcher;

    public RecipeBrowseController(RecipeQueryService service, RecipeSearchService searcher) {
        this.service = service;
        this.searcher = searcher;
    }

    @GetMapping
    public PageResponse<RecipeSummary> list(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false, defaultValue = "name") String sort,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String tags,
            @RequestParam(required = false, defaultValue = "all") String tagsMatch,
            @RequestParam(required = false) String excludeTags,
            @AuthenticationPrincipal AuthPrincipal principal) {
        Sort s = "newest".equalsIgnoreCase(sort)
                ? Sort.by(Sort.Direction.DESC, "created_at")
                : Sort.by("menu_name");
        boolean any = "any".equalsIgnoreCase(tagsMatch);
        // login → ตัดเมนูที่มีอาหารที่แพ้ (การ์ดหน้าแรก)
        // excludeTags = ตัดเมนูที่มี tag ใด tag หนึ่ง (comma-separated) — แท็บ "เมนูอาหารไทย" ตัดเมนูที่มี tag อาหารต่างชาติ
        return service.browse(search, tags, any, excludeTags, principal == null ? null : principal.userId(),
                PageRequests.of(page, size, s));
    }

    /**
     * ค้นหาเมนูตามชื่อ (pop-up เพิ่มเมนูที่กิน): q อย่างน้อย 2 ตัวอักษร (สั้นกว่า → []), ไม่เกิน 20 รายการ,
     * ไม่มีเมนูในรายการซ่อน; login → ไม่มีเมนูที่มีอาหารที่แพ้
     */
    @GetMapping("/search")
    public List<RecipeSearchItem> search(@RequestParam(required = false, defaultValue = "") String q,
                                         @AuthenticationPrincipal AuthPrincipal principal) {
        return searcher.search(q, principal == null ? null : principal.userId());
    }

    @GetMapping("/{id}")
    public RecipeDetail get(@PathVariable UUID id, @AuthenticationPrincipal AuthPrincipal principal) {
        return service.detail(id, principal == null ? null : principal.userId());
    }
}
