package com.food.backend.domain.user;

import com.fasterxml.jackson.databind.JsonNode;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Type;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** ตาราง `user_preference` (Flyway V1) — ค่าความชอบสำหรับ recommendation. user_id UNIQUE (1 ต่อ user). */
@Entity
@Table(name = "user_preference")
@Getter
@Setter
@NoArgsConstructor
public class UserPreference {

    @Id
    @GeneratedValue
    @Column(columnDefinition = "uuid", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Column(name = "spice_level", length = 20)
    private String spiceLevel; // none, mild, medium, high

    @Type(JsonType.class)
    @Column(name = "taste_preference", columnDefinition = "jsonb")
    private JsonNode tastePreference;

    @Type(JsonType.class)
    @Column(name = "favorite_cuisine", columnDefinition = "jsonb")
    private JsonNode favoriteCuisine;

    @Type(JsonType.class)
    @Column(name = "disliked_cuisine", columnDefinition = "jsonb")
    private JsonNode dislikedCuisine;

    @Column(name = "price_min", precision = 10, scale = 2)
    private BigDecimal priceMin;

    @Column(name = "price_max", precision = 10, scale = 2)
    private BigDecimal priceMax;

    @Type(JsonType.class)
    @Column(name = "extra_preferences", columnDefinition = "jsonb")
    private JsonNode extraPreferences;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
