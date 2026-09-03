package com.food.backend.api.browse;

import com.food.backend.api.browse.dto.IngredientDetail;
import com.food.backend.api.browse.dto.IngredientSummary;
import com.food.backend.api.browse.dto.ProductDto;
import com.food.backend.api.common.PageRequests;
import com.food.backend.api.common.PageResponse;
import com.food.backend.service.browse.IngredientQueryService;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.UUID;

@RestController
@RequestMapping("/api/ingredients")
@Tag(name = "Ingredients", description = "ค้นหา / เรียกดูวัตถุดิบ + สินค้าที่ match — public")
@SecurityRequirements // public
public class IngredientBrowseController {

    private final IngredientQueryService service;

    public IngredientBrowseController(IngredientQueryService service) {
        this.service = service;
    }

    @GetMapping
    public PageResponse<IngredientSummary> list(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String category) {
        return service.browse(search, category, PageRequests.of(page, size, Sort.by("name")));
    }

    @GetMapping("/{id}")
    public IngredientDetail get(@PathVariable UUID id) {
        return service.detail(id);
    }

    @GetMapping("/{id}/products")
    public PageResponse<ProductDto> products(
            @PathVariable UUID id,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice) {
        return service.productsOf(id, minPrice, maxPrice, PageRequests.of(page, size, Sort.by("price")));
    }
}
