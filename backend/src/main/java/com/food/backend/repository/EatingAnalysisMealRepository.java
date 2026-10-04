package com.food.backend.repository;

import com.food.backend.domain.analysis.EatingAnalysisMeal;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface EatingAnalysisMealRepository extends JpaRepository<EatingAnalysisMeal, UUID> {

    List<EatingAnalysisMeal> findByAnalysisIdOrderByPosition(UUID analysisId);

    List<EatingAnalysisMeal> findByAnalysisIdInOrderByPosition(Collection<UUID> analysisIds);

    @Modifying
    @Query("DELETE FROM EatingAnalysisMeal m WHERE m.analysisId = :analysisId")
    void deleteByAnalysis(@Param("analysisId") UUID analysisId);
}
