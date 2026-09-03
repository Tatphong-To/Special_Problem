package com.food.backend.api.browse.dto;

import com.food.backend.domain.product.Product;

import java.math.BigDecimal;
import java.util.UUID;

public record ProductDto(
        UUID productId,
        String productName,
        String source,
        String category,
        BigDecimal price,
        BigDecimal originalPrice,
        String imageUrl,
        String sourceUrl
) {
    public static ProductDto of(Product p) {
        return new ProductDto(p.getProductId(), p.getProductName(), p.getSource(), p.getCategory(),
                p.getPrice(), p.getOriginalPrice(), p.getImageUrl(), p.getSourceUrl());
    }
}
