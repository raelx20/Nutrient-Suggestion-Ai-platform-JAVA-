package com.vitaledge.domain.survey;

import com.vitaledge.domain.BaseEntity;
import com.vitaledge.domain.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;

/**
 * A user's response to a survey (D-12). One response per user per survey
 * (UNIQUE constraint on {@code (user_id, survey_id)}).
 */
@Entity
@Table(
        name = "survey_responses",
        indexes = {
                @Index(name = "idx_survey_response_user", columnList = "user_id"),
                @Index(name = "idx_survey_response_survey", columnList = "survey_id")
        },
        uniqueConstraints = @UniqueConstraint(
                name = "ux_survey_response_user_survey",
                columnNames = {"user_id", "survey_id"})
)
@Getter
@Setter
public class SurveyResponse extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "survey_id", nullable = false)
    private Survey survey;

    @Column(name = "answers", nullable = false)
    private Map<String, Object> answers;

    @Column(name = "submitted_at", nullable = false)
    private LocalDateTime submittedAt = LocalDateTime.now(ZoneOffset.UTC);

    @Version
    @Column(name = "lock_version", nullable = false)
    private Long lockVersion;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC);

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now(ZoneOffset.UTC);

    public SurveyResponse() {
    }

    public SurveyResponse(User user, Survey survey, Map<String, Object> answers) {
        this.user = user;
        this.survey = survey;
        this.answers = answers;
    }
}
