package com.food.backend.repository;

import com.food.backend.domain.analysis.AnalysisStatus;
import com.food.backend.domain.analysis.EatingAnalysis;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EatingAnalysisRepository extends JpaRepository<EatingAnalysis, UUID> {

    /** เปิดได้เฉพาะของตัวเอง (ของคนอื่น = ไม่พบ) */
    Optional<EatingAnalysis> findByIdAndUserId(UUID id, UUID userId);

    long countByUserIdAndCreatedAtGreaterThanEqual(UUID userId, OffsetDateTime from);

    /** ผลที่เสร็จแล้ว ล่าสุดก่อน (สำหรับการ์ดสรุปหน้าแรก: ล่าสุด + ครั้งก่อน) */
    List<EatingAnalysis> findTop2ByUserIdAndStatusOrderByCreatedAtDesc(UUID userId, AnalysisStatus status);

    /** ประวัติ: ทุกการวิเคราะห์ที่เสร็จแล้วในช่วงวัน (from null = ทั้งหมด) ล่าสุดก่อน */
    @Query(value = """
            SELECT a FROM EatingAnalysis a WHERE a.userId = :userId AND a.status = :status
              AND a.analysisDate <= :to AND a.analysisDate >= :from
            ORDER BY a.analysisDate DESC, a.createdAt DESC""",
            countQuery = """
            SELECT count(a) FROM EatingAnalysis a WHERE a.userId = :userId AND a.status = :status
              AND a.analysisDate <= :to AND a.analysisDate >= :from""")
    Page<EatingAnalysis> findDoneBetween(@Param("userId") UUID userId, @Param("status") AnalysisStatus status,
                                         @Param("from") LocalDate from, @Param("to") LocalDate to, Pageable pageable);

    /** id ของการวิเคราะห์ล่าสุดของแต่ละวัน (ที่เสร็จแล้ว) ในช่วงวัน — ใช้ร่วมกันระหว่างหน้าประวัติกับ Dashboard */
    @Query(value = """
            SELECT CAST(x.id AS varchar) FROM (
              SELECT DISTINCT ON (a.analysis_date) a.id, a.analysis_date
              FROM eating_analysis a
              WHERE a.user_id = :userId AND a.status = 'DONE' AND a.analysis_date BETWEEN :from AND :to
              ORDER BY a.analysis_date, a.created_at DESC) x
            ORDER BY x.analysis_date""", nativeQuery = true)
    List<String> findLatestIdPerDay(@Param("userId") UUID userId, @Param("from") LocalDate from,
                                    @Param("to") LocalDate to);

    boolean existsByUserIdAndStatus(UUID userId, AnalysisStatus status);

    /** งานที่ค้าง (server restart ระหว่างทำ) → FAILED */
    @Modifying
    @Query("""
            UPDATE EatingAnalysis a SET a.status = com.food.backend.domain.analysis.AnalysisStatus.FAILED, a.step = 0,
                   a.failureReason = :reason, a.finishedAt = :now
            WHERE a.status IN :running AND a.createdAt < :before""")
    int failStale(@Param("running") Collection<AnalysisStatus> running, @Param("before") OffsetDateTime before,
                  @Param("now") OffsetDateTime now, @Param("reason") String reason);
}
