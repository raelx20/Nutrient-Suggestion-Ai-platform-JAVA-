package com.vitaledge.domain.survey;

import com.vitaledge.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * A question within a survey (D-12). Supports text, select, multi_select, number
 * and boolean question types, with optional JSON {@code options} for select types.
 */
@Entity
@Table(
        name = "survey_questions",
        indexes = @Index(name = "idx_survey_question_survey", columnList = "survey_id")
)
@Getter
@Setter
public class SurveyQuestion extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "survey_id", nullable = false)
    private Survey survey;

    @Column(nullable = false, length = 500)
    private String questionText;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private QuestionType questionType;

    @Column(name = "options")
    private List<String> options;

    @Column(name = "is_required", nullable = false)
    private boolean required = true;

    @Column(name = "question_order", nullable = false)
    private int questionOrder;

    @Version
    @Column(name = "lock_version", nullable = false)
    private Long lockVersion;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC);

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now(ZoneOffset.UTC);

    public SurveyQuestion() {
    }

    public SurveyQuestion(Survey survey, String questionText, QuestionType questionType,
                          List<String> options, boolean required, int questionOrder) {
        this.survey = survey;
        this.questionText = questionText;
        this.questionType = questionType;
        this.options = options;
        this.required = required;
        this.questionOrder = questionOrder;
    }
}
