package com.vitaledge.domain.survey;

import com.vitaledge.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.Setter;

/**
 * A follow-up survey template (D-12, journey step 10). A survey has a
 * {@code triggerDaysAfterAssessment} that controls how many days after a completed
 * assessment the follow-up survey invitation is sent.
 */
@Entity
@Table(
        name = "surveys",
        indexes = @Index(name = "idx_survey_active", columnList = "is_active")
)
@Getter
@Setter
public class Survey extends BaseEntity {

    @Column(nullable = false, length = 200)
    private String title;

    @Column(length = 500)
    private String description;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "trigger_days_after_assessment", nullable = false)
    private int triggerDaysAfterAssessment = 7;

    @Version
    @Column(name = "lock_version", nullable = false)
    private Long lockVersion;

    @Column(name = "created_at", nullable = false)
    private java.time.LocalDateTime createdAt = java.time.LocalDateTime.now(java.time.ZoneOffset.UTC);

    @Column(name = "updated_at", nullable = false)
    private java.time.LocalDateTime updatedAt = java.time.LocalDateTime.now(java.time.ZoneOffset.UTC);

    public Survey() {
    }

    public Survey(String title, String description, int triggerDaysAfterAssessment) {
        this.title = title;
        this.description = description;
        this.triggerDaysAfterAssessment = triggerDaysAfterAssessment;
    }
}
