package com.food.backend.domain.analysis;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;
import java.util.UUID;

/** ตาราง `eating_analysis_recommendation` (V14) — เมนูแนะนำ (PK = analysis_id + rank) */
@Entity
@Table(name = "eating_analysis_recommendation")
@IdClass(EatingAnalysisRecommendation.Key.class)
@Getter
@Setter
@NoArgsConstructor
public class EatingAnalysisRecommendation {

    @Id
    @Column(name = "analysis_id", columnDefinition = "uuid", nullable = false)
    private UUID analysisId;

    @Id
    @Column(nullable = false)
    private Integer rank;

    @Column(name = "recipe_id", columnDefinition = "uuid", nullable = false)
    private UUID recipeId;

    public EatingAnalysisRecommendation(UUID analysisId, int rank, UUID recipeId) {
        this.analysisId = analysisId;
        this.rank = rank;
        this.recipeId = recipeId;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @lombok.EqualsAndHashCode
    public static class Key implements Serializable {
        private UUID analysisId;
        private Integer rank;
    }
}
