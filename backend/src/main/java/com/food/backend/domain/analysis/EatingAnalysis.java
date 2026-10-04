package com.food.backend.domain.analysis;

import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Type;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** ตาราง `eating_analysis` (V14) — งานวิเคราะห์ 1 ครั้ง (ข้อมูลพื้นฐาน, คำตอบ, ผลคะแนน, คำแนะนำ) */
@Entity
@Table(name = "eating_analysis")
@Getter
@Setter
@NoArgsConstructor
public class EatingAnalysis {

    @Id
    @GeneratedValue
    @Column(columnDefinition = "uuid", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "user_id", columnDefinition = "uuid", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "analysis_date", nullable = false)
    private LocalDate analysisDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AnalysisStatus status = AnalysisStatus.PENDING;

    @Column(nullable = false)
    private Integer step = 0;

    @Column(name = "weight_kg", nullable = false, precision = 5, scale = 1)
    private BigDecimal weightKg;

    @Column(name = "height_cm", nullable = false, precision = 5, scale = 1)
    private BigDecimal heightCm;

    @Column(nullable = false)
    private Integer age;

    @Column(nullable = false, length = 10)
    private String gender;

    @Column(precision = 4, scale = 1)
    private BigDecimal bmi;

    @Column(name = "bmi_category", length = 30)
    private String bmiCategory;

    /** {"present": [...], "missing": [...]} ตามลำดับหมู่ใน config */
    @Type(JsonType.class)
    @Column(name = "food_groups", columnDefinition = "jsonb")
    private Map<String, List<String>> foodGroups;

    @Column(name = "score_beneficial")
    private Integer scoreBeneficial;

    @Column(name = "score_limit")
    private Integer scoreLimit;

    @Column(name = "score_sweet_fat_salt")
    private Integer scoreSweetFatSalt;

    @Column(name = "score_pattern")
    private Integer scorePattern;

    @Column(name = "total_score")
    private Integer totalScore;

    @Column(length = 20)
    private String level;

    @Column(columnDefinition = "text")
    private String advice;

    @Column(name = "advice_source", length = 10)
    private String adviceSource;

    @Column(name = "llm_model", length = 60)
    private String llmModel;

    /** key คำถาม → value ตัวเลือก (ตรวจกับ config แล้ว) */
    @Type(JsonType.class)
    @Column(columnDefinition = "jsonb", nullable = false)
    private Map<String, String> answers;

    @Column(name = "failure_reason", length = 200)
    private String failureReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "finished_at")
    private OffsetDateTime finishedAt;

    public void moveTo(AnalysisStatus next) {
        this.status = next;
        this.step = next.step();
    }
}
