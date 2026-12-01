package com.vitaledge.repository;

import com.vitaledge.domain.survey.SurveyQuestion;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for survey questions (D-12).
 */
public interface SurveyQuestionRepository extends JpaRepository<SurveyQuestion, UUID> {

    List<SurveyQuestion> findBySurveyIdOrderByQuestionOrderAsc(UUID surveyId);
}
