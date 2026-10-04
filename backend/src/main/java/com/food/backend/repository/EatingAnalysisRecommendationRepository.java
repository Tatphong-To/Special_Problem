package com.food.backend.repository;

import com.food.backend.domain.analysis.EatingAnalysisRecommendation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface EatingAnalysisRecommendationRepository
        extends JpaRepository<EatingAnalysisRecommendation, EatingAnalysisRecommendation.Key> {

    List<EatingAnalysisRecommendation> findByAnalysisIdOrderByRank(UUID analysisId);

    @Modifying
    @Query("DELETE FROM EatingAnalysisRecommendation r WHERE r.analysisId = :analysisId")
    void deleteByAnalysis(@Param("analysisId") UUID analysisId);
}
