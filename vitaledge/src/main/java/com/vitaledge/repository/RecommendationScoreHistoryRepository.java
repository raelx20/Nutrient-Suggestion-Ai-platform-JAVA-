package com.vitaledge.repository;

import com.vitaledge.domain.recommendation.RecommendationScoreHistory;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RecommendationScoreHistoryRepository extends JpaRepository<RecommendationScoreHistory, UUID> {

    /**
     * D-32a: batch-load score history for multiple recommendations in one query
     * instead of N+1 individual calls.
     */
    List<RecommendationScoreHistory> findByRecommendationIdIn(List<UUID> recommendationIds);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query(
            "DELETE FROM RecommendationScoreHistory h WHERE h.recommendation.id IN "
                    + "(SELECT r.id FROM Recommendation r WHERE r.assessment.id = :assessmentId)")
    void deleteByAssessmentId(@org.springframework.data.repository.query.Param("assessmentId") UUID assessmentId);
}