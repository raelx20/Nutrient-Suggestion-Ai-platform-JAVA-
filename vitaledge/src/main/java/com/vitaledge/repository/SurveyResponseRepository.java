package com.vitaledge.repository;

import com.vitaledge.domain.survey.SurveyResponse;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for survey responses (D-12). One response per user per survey.
 */
public interface SurveyResponseRepository extends JpaRepository<SurveyResponse, UUID> {

    Optional<SurveyResponse> findByUserIdAndSurveyId(UUID userId, UUID surveyId);

    List<SurveyResponse> findBySurveyId(UUID surveyId);

    /**
     * B-3: batch check whether any of the given users have already responded to a survey,
     * replacing per-user {@code findByUserIdAndSurveyId} calls in a loop (N+1).
     */
    List<SurveyResponse> findByUserIdInAndSurveyId(Set<UUID> userIds, UUID surveyId);
}
