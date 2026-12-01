package com.vitaledge.domain.assessment;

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
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

/**
 * D-14: immutable archive of a superseded answer value (V9). Written by
 * {@code AssessmentService.submitAnswers} immediately before an existing answer is
 * overwritten - and deliberately NOT written when the resubmitted value is identical
 * (idempotent replays leave no history noise).
 *
 * <p>{@code questionnaireVersion} is copied from the owning session's start-time
 * snapshot so a historical value can always be interpreted against the question
 * definitions that were live when it was given.</p>
 */
@Entity
@Table(
        name = "assessment_answer_history",
        uniqueConstraints = @UniqueConstraint(
                columnNames = {"assessment_id", "question_id", "superseded_at"}),
        indexes = @Index(name = "idx_answer_history_assessment", columnList = "assessment_id"))
@Getter
@Setter
public class AssessmentAnswerHistory extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assessment_id", nullable = false)
    private AssessmentSession assessment;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "question_id", nullable = false)
    private Question question;

    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name = "answer_value", nullable = false)
    private Object answerValue;

    @Enumerated(EnumType.STRING)
    @Column(name = "answer_source", nullable = false, length = 20)
    private AnswerSource answerSource = AnswerSource.user;

    /** The session's questionnaire_version snapshot at the moment of supersession. */
    @Column(name = "questionnaire_version")
    private Integer questionnaireVersion;

    @Column(name = "superseded_at", nullable = false)
    private LocalDateTime supersededAt;

    public AssessmentAnswerHistory() {
    }

    public AssessmentAnswerHistory(AssessmentSession assessment, Question question,
                                   Object answerValue, AnswerSource answerSource,
                                   Integer questionnaireVersion, LocalDateTime supersededAt) {
        this.assessment = assessment;
        this.question = question;
        this.answerValue = answerValue;
        this.answerSource = answerSource;
        this.questionnaireVersion = questionnaireVersion;
        this.supersededAt = supersededAt;
    }
}
