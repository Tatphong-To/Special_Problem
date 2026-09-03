package com.food.backend.service.browse;

import com.food.backend.api.browse.CategoryBucket;
import com.food.backend.api.browse.dto.IngredientDetail;
import com.food.backend.api.browse.dto.IngredientSummary;
import com.food.backend.api.browse.dto.ProductDto;
import com.food.backend.api.common.PageResponse;
import com.food.backend.domain.ingredient.IngredientMaster;
import com.food.backend.exception.NotFoundException;
import com.food.backend.repository.IngredientMasterRepository;
import com.food.backend.repository.ProductRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class IngredientQueryService {

    private final IngredientMasterRepository ingredients;
    private final ProductRepository products;

    public IngredientQueryService(IngredientMasterRepository ingredients, ProductRepository products) {
        this.ingredients = ingredients;
        this.products = products;
    }

    public PageResponse<IngredientSummary> browse(String search, String category, Pageable pageable) {
        String code = null;
        if (category != null && !category.isBlank()) {
            code = CategoryBucket.fromCode(category)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "unknown category '" + category + "' (expected one of MEAT, PRODUCE, "
                                    + "DAIRY_EGG, DRY_STAPLE, SEASONING, OIL)"))
                    .code();
        }
        return PageResponse.of(
                ingredients.browse(blankToNull(search), code, pageable),
                IngredientSummary::of
        );
    }

    public IngredientDetail detail(UUID id) {
        IngredientMaster im = ingredients.findById(id)
                .orElseThrow(() -> new NotFoundException("ingredient " + id));
        List<ProductDto> ps = products.findByIngredientId(id).stream().map(ProductDto::of).toList();
        return new IngredientDetail(im.getId(), im.getName(), im.getCategory(), ps);
    }

    public PageResponse<ProductDto> productsOf(UUID ingredientId, BigDecimal minPrice,
                                               BigDecimal maxPrice, Pageable pageable) {
        if (!ingredients.existsById(ingredientId)) {
            throw new NotFoundException("ingredient " + ingredientId);
        }
        return PageResponse.of(
                products.browseByIngredient(ingredientId, minPrice, maxPrice, pageable),
                ProductDto::of
        );
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }
}
