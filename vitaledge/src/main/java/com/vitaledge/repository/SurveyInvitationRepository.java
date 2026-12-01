package com.vitaledge.repository;

import com.vitaledge.domain.survey.SurveyInvitation;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for survey invitations (B9). Tracks invitations sent via
 * {@code sendFollowUpSurveys()} so the scheduled job is idempotent.
 */
public interface SurveyInvitationRepository extends JpaRepository<SurveyInvitation, UUID> {

    /**
     * Batch check whether any of the given users have already been invited to a survey,
     * replacing per-user lookups in a loop (N+1).
     */
    List<SurveyInvitation> findByUserIdInAndSurveyId(Set<UUID> userIds, UUID surveyId);
}
