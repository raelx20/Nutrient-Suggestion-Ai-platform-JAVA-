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

/**
 * Records that a follow-up survey invitation was sent to a user.
 *
 * <p>B9: used by {@link com.vitaledge.service.SurveyService#sendFollowUpSurveys()}
 * to make the scheduled job idempotent. Before sending an invitation, the service
 * checks whether a {@code SurveyInvitation} already exists for the
 * {@code (user_id, survey_id)} pair; if so, the user is skipped. This ensures
 * reprocessing (e.g., two app instances running the same {@code @Scheduled} job
 * concurrently) creates no duplicate invitations.</p>
 */
@Entity
@Table(
        name = "survey_invitations",
        indexes = {
                @Index(name = "idx_survey_invitation_survey", columnList = "survey_id"),
                @Index(name = "idx_survey_invitation_user", columnList = "user_id")
        },
        uniqueConstraints = @UniqueConstraint(
                name = "ux_survey_invitation_user_survey",
                columnNames = {"user_id", "survey_id"})
)
@Getter
@Setter
public class SurveyInvitation extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "survey_id", nullable = false)
    private Survey survey;

    @Column(name = "sent_at", nullable = false)
    private LocalDateTime sentAt = LocalDateTime.now(ZoneOffset.UTC);

    @Version
    @Column(name = "lock_version", nullable = false)
    private Long lockVersion;

    public SurveyInvitation() {
    }

    public SurveyInvitation(User user, Survey survey) {
        this.user = user;
        this.survey = survey;
    }
}
