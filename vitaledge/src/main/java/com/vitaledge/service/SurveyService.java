package com.vitaledge.service;

import com.vitaledge.config.ApplicationProperties;
import com.vitaledge.common.exception.ApiException;
import com.vitaledge.domain.assessment.AssessmentSession;
import com.vitaledge.domain.survey.Survey;
import com.vitaledge.domain.survey.SurveyQuestion;
import com.vitaledge.domain.survey.SurveyInvitation;
import com.vitaledge.domain.survey.SurveyResponse;
import com.vitaledge.domain.user.User;
import com.vitaledge.repository.AssessmentSessionRepository;
import com.vitaledge.repository.SurveyInvitationRepository;
import com.vitaledge.repository.SurveyQuestionRepository;
import com.vitaledge.repository.SurveyResponseRepository;
import com.vitaledge.repository.SurveyRepository;
import com.vitaledge.repository.UserRepository;
import com.vitaledge.web.dto.survey.SurveyQuestionResponse;
import com.vitaledge.web.dto.survey.SurveyResponseDTO;
import com.vitaledge.web.dto.survey.SurveySubmitRequest;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Follow-up survey service (D-12, journey step 10). Surveys are sent to users N
 * days after they complete an assessment. Users respond via {@code submitResponse};
 * the scheduler triggers invitations via {@code sendFollowUpSurveys}.
 */
@SuppressWarnings("null")
@Service
public class SurveyService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(SurveyService.class);

    private final SurveyRepository surveyRepository;
    private final SurveyQuestionRepository surveyQuestionRepository;
    private final SurveyResponseRepository surveyResponseRepository;
    private final SurveyInvitationRepository surveyInvitationRepository;
    private final AssessmentSessionRepository assessmentSessionRepository;
    private final UserRepository userRepository;
    private final EmailSender emailSender;
    private final ApplicationProperties properties;

    public SurveyService(SurveyRepository surveyRepository,
                         SurveyQuestionRepository surveyQuestionRepository,
                         SurveyResponseRepository surveyResponseRepository,
                         SurveyInvitationRepository surveyInvitationRepository,
                         AssessmentSessionRepository assessmentSessionRepository,
                         UserRepository userRepository,
                         EmailSender emailSender,
                         ApplicationProperties properties) {
        this.surveyRepository = surveyRepository;
        this.surveyQuestionRepository = surveyQuestionRepository;
        this.surveyResponseRepository = surveyResponseRepository;
        this.surveyInvitationRepository = surveyInvitationRepository;
        this.assessmentSessionRepository = assessmentSessionRepository;
        this.userRepository = userRepository;
        this.emailSender = emailSender;
        this.properties = properties;
    }

    public Page<SurveyResponseDTO> listAvailableSurveys(int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        int safePage = Math.max(page, 0);
        Page<Survey> surveyPage = surveyRepository
                .findByActiveTrueOrderByCreatedAtDesc(
                        org.springframework.data.domain.PageRequest.of(safePage, safeSize));
        List<SurveyResponseDTO> dtos = surveyPage.getContent().stream()
                .map(this::toDTO)
                .collect(Collectors.toList());
        return new PageImpl<>(dtos,
                org.springframework.data.domain.PageRequest.of(safePage, safeSize),
                surveyPage.getTotalElements());
    }

    public SurveyResponseDTO getSurvey(UUID id) {
        Survey survey = surveyRepository.findByIdAndActiveTrue(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "SURVEY_NOT_FOUND",
                        "Survey not found."));
        List<SurveyQuestionResponse> questions = surveyQuestionRepository
                .findBySurveyIdOrderByQuestionOrderAsc(id).stream()
                .map(this::toQuestionDTO)
                .collect(Collectors.toList());
        return new SurveyResponseDTO(survey.getId(), survey.getTitle(),
                survey.getDescription(), questions);
    }

    @Transactional
    public SurveyResponseDTO submitResponse(UUID userId, UUID surveyId,
                                            SurveySubmitRequest request) {
        Survey survey = surveyRepository.findByIdAndActiveTrue(surveyId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "SURVEY_NOT_FOUND",
                        "Survey not found."));
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND",
                        "User not found."));

        // One response per user per survey.
        if (surveyResponseRepository.findByUserIdAndSurveyId(userId, surveyId).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "SURVEY_ALREADY_RESPONDED",
                    "You have already responded to this survey.");
        }

        Map<String, Object> answers = new LinkedHashMap<>();
        for (var answer : request.answers()) {
            answers.put(answer.questionId().toString(), answer.value());
        }

        SurveyResponse response = new SurveyResponse(user, survey, answers);
        surveyResponseRepository.save(response);
        return toDTO(survey);
    }

    /**
     * B9: idempotent follow-up survey invitations.
     *
     * Sends invitations to users who completed an assessment exactly
     * {@code survey.getTriggerDaysAfterAssessment()} days ago and haven't yet
     * responded to that survey. Before sending, checks whether an invitation
     * already exists for the (user, survey) pair; if so, the user is skipped.
     * This makes the scheduled job idempotent: duplicate executions (e.g., two
     * app instances running the same {@code @Scheduled} job concurrently) create
     * no duplicate invitations.
     *
     * Emails are sent with per-user error isolation: a failure to send one
     * user's invitation does not prevent other users from being invited.
     */
    @Transactional
    public void sendFollowUpSurveys() {
        Page<Survey> activeSurveys = surveyRepository.findByActiveTrueOrderByCreatedAtDesc(
                org.springframework.data.domain.PageRequest.of(0, 1000));
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        for (Survey survey : activeSurveys.getContent()) {
            LocalDateTime targetDate = now.minusDays(survey.getTriggerDaysAfterAssessment());
            List<AssessmentSession> sessions = assessmentSessionRepository
                    .findCompletedAssessmentsOnDate(targetDate.toLocalDate());

            if (sessions.isEmpty()) {
                continue;
            }

            // Collect user IDs from sessions (each session has one user).
            Set<UUID> sessionUserIds = sessions.stream()
                    .map(session -> session.getUser().getId())
                    .collect(Collectors.toSet());

            // B-3: batch-check which users have already responded to this survey.
            Set<UUID> respondedUserIds = surveyResponseRepository
                    .findByUserIdInAndSurveyId(sessionUserIds, survey.getId())
                    .stream()
                    .map(response -> response.getUser().getId())
                    .collect(Collectors.toSet());

            // B9: batch-check which users have already been invited to this survey.
            Set<UUID> invitedUserIds = surveyInvitationRepository
                    .findByUserIdInAndSurveyId(sessionUserIds, survey.getId())
                    .stream()
                    .map(invitation -> invitation.getUser().getId())
                    .collect(Collectors.toSet());

            // Users to invite: completed assessment, not yet responded, not yet invited.
            List<User> usersToInvite = sessions.stream()
                    .map(AssessmentSession::getUser)
                    .filter(user -> !respondedUserIds.contains(user.getId()))
                    .filter(user -> !invitedUserIds.contains(user.getId()))
                    .collect(Collectors.toList());

            for (User user : usersToInvite) {
                // Record the invitation FIRST (idempotency marker), then send email.
                // If the email fails, the invitation is still recorded so we won't
                // re-send on retry. If we crash between insert and email, the user
                // misses one invitation but won't get duplicates.
                surveyInvitationRepository.save(new SurveyInvitation(user, survey));

                try {
                    String surveyUrl = properties.getMail().getVerifyBaseUrl()
                            .replace("/verify", "/surveys/" + survey.getId());
                    emailSender.send(user.getEmail(),
                            "Follow-up survey: " + survey.getTitle(),
                            "Hi " + (user.getFullName() != null ? user.getFullName() : "") + ",\n\n"
                                    + "You completed an assessment " + survey.getTriggerDaysAfterAssessment()
                                    + " days ago. We'd love your feedback:\n"
                                    + surveyUrl + "\n\n"
                                    + "Thank you,\nThe VitalEdge Team");
                } catch (Exception e) {
                    // Per-user error isolation: one failed email doesn't block others.
                    log.warn("Failed to send follow-up survey invitation to user {} for survey {}: {}",
                            user.getId(), survey.getId(), e.getMessage());
                }
            }
        }
    }

    private SurveyResponseDTO toDTO(Survey survey) {
        return new SurveyResponseDTO(survey.getId(), survey.getTitle(),
                survey.getDescription(), List.of());
    }

    private SurveyQuestionResponse toQuestionDTO(SurveyQuestion q) {
        return new SurveyQuestionResponse(q.getId(), q.getQuestionText(),
                q.getQuestionType().name(), q.getOptions(), q.isRequired(),
                q.getQuestionOrder());
    }
}
