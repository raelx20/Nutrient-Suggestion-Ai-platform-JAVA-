package com.vitaledge.repository;

import com.vitaledge.domain.assessment.AssessmentAnswerHistory;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** D-14: read access to the superseded-answer archive (V9). */
public interface AssessmentAnswerHistoryRepository extends JpaRepository<AssessmentAnswerHistory, UUID> {

    List<AssessmentAnswerHistory> findByAssessmentId(UUID assessmentId);

    List<AssessmentAnswerHistory> findByAssessmentIdAndQuestionIdOrderBySupersededAtDesc(UUID assessmentId, UUID questionId);
}
