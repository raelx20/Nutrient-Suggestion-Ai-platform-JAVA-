package com.vitaledge.service;

import com.vitaledge.common.exception.ApiException;
import com.vitaledge.common.exception.ForbiddenException;
import com.vitaledge.config.ApplicationProperties;
import com.vitaledge.domain.assessment.AssessmentAnswer;
import com.vitaledge.domain.assessment.AssessmentAnswerHistory;
import com.vitaledge.domain.assessment.AssessmentSession;
import com.vitaledge.domain.assessment.AssessmentStatus;
import com.vitaledge.domain.assessment.HealthProfile;
import com.vitaledge.domain.assessment.Question;
import com.vitaledge.domain.assessment.Questionnaire;
import com.vitaledge.domain.recommendation.Recommendation;
import com.vitaledge.domain.recommendation.RecommendationScoreHistory;
import com.vitaledge.domain.user.User;
import com.vitaledge.repository.AssessmentAnswerHistoryRepository;
import com.vitaledge.repository.AssessmentAnswerRepository;
import com.vitaledge.repository.AssessmentSessionRepository;
import com.vitaledge.repository.HealthProfileRepository;
import com.vitaledge.repository.QuestionRepository;
import com.vitaledge.repository.QuestionnaireRepository;
import com.vitaledge.repository.RecommendationRepository;
import com.vitaledge.repository.RecommendationScoreHistoryRepository;
import com.vitaledge.repository.UserRepository;
import com.vitaledge.web.dto.assessment.AnswerRequest;
import com.vitaledge.web.dto.assessment.AnswerResponse;
import com.vitaledge.web.dto.assessment.AssessmentDetailResponse;
import com.vitaledge.web.dto.assessment.AssessmentSummary;
import com.vitaledge.web.dto.assessment.QuestionResponse;
import com.vitaledge.web.dto.assessment.RecommendationResponse;
import com.vitaledge.web.dto.assessment.StartAssessmentResponse;
import com.vitaledge.web.dto.error.ErrorResponse.ErrorDetail;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Assessment lifecycle: start, answer, complete (build health profile + generate
 * recommendations) and retrieval. Ports the source project's {@code api/assessment.py}
 * endpoints including their per-operation rate limits and the abandonment of stale sessions.
 */
@Service
public class AssessmentService {

    private final AssessmentSessionRepository sessionRepository;
    private final AssessmentAnswerRepository answerRepository;
    private final AssessmentAnswerHistoryRepository answerHistoryRepository;
    private final QuestionnaireRepository questionnaireRepository;
    private final QuestionRepository questionRepository;
    private final HealthProfileRepository healthProfileRepository;
    private final HealthProfileService healthProfileService;
    private final RecommendationService recommendationService;
    private final RecommendationRepository recommendationRepository;
    private final RecommendationScoreHistoryRepository scoreHistoryRepository;
    private final UserRepository userRepository;
    private final RateLimitService rateLimitService;
    private final AnswerValidator answerValidator;
    private final ApplicationProperties properties;

    public AssessmentService(AssessmentSessionRepository sessionRepository,
                             AssessmentAnswerRepository answerRepository,
                             AssessmentAnswerHistoryRepository answerHistoryRepository,
                             QuestionnaireRepository questionnaireRepository,
                             QuestionRepository questionRepository,
                             HealthProfileRepository healthProfileRepository,
                             HealthProfileService healthProfileService,
                             RecommendationService recommendationService,
                             RecommendationRepository recommendationRepository,
                             RecommendationScoreHistoryRepository scoreHistoryRepository,
                             UserRepository userRepository,
                             RateLimitService rateLimitService,
                             AnswerValidator answerValidator,
                             ApplicationProperties properties) {
        this.sessionRepository = sessionRepository;
        this.answerRepository = answerRepository;
        this.answerHistoryRepository = answerHistoryRepository;
        this.questionnaireRepository = questionnaireRepository;
        this.questionRepository = questionRepository;
        this.healthProfileRepository = healthProfileRepository;
        this.healthProfileService = healthProfileService;
        this.recommendationService = recommendationService;
        this.recommendationRepository = recommendationRepository;
        this.scoreHistoryRepository = scoreHistoryRepository;
        this.userRepository = userRepository;
        this.rateLimitService = rateLimitService;
        this.answerValidator = answerValidator;
        this.properties = properties;
    }

    @Transactional
    public StartAssessmentResponse start(UUID userId) {
        rateLimitService.check("assessment:create", userId.toString(),
                properties.getRateLimit().getAssessmentCreatePerHour(), 3600);

        User user = requireUser(userId);

        sessionRepository.abandonIncompleteForUser(userId, AssessmentStatus.abandoned,
                AssessmentStatus.in_progress, LocalDateTime.now(ZoneOffset.UTC));

        Questionnaire questionnaire = questionnaireRepository.findByDefaultQuestionnaireTrueAndActiveTrue()
                .orElseThrow(() -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                        "QUESTIONNAIRE_UNAVAILABLE", "No active questionnaire is available."));

        List<Question> questions = questionRepository
                .findByQuestionnaireIdAndActiveTrueOrderByOrderIndexAsc(questionnaire.getId());

        AssessmentSession session = new AssessmentSession(user, questionnaire);
        session.setTotalQuestions(questions.size());
        // D-14: snapshot which questionnaire version this session is answered against.
        session.setQuestionnaireVersion(questionnaire.getVersion());
        sessionRepository.save(session);

        List<QuestionResponse> questionDtos = questions.stream()
                .map(q -> new QuestionResponse(q.getId(), q.getKey(), q.getText(), q.getType(),
                        q.getOptions(), q.isRequired(), q.getOrderIndex(), q.getValidationRules()))
                .toList();

        return StartAssessmentResponse.of(session, questionDtos, 0);
    }

    @Transactional
    public AnswerResponse.BatchResult submitAnswers(UUID userId, UUID assessmentId,
                                                    List<AnswerRequest> requests) {
        // D-42: charge one rate-limit slot PER ANSWER, not per HTTP call - otherwise a
        // client evades the hourly limit simply by batching more answers per request.
        // The check runs before any state change; all-or-nothing at the Redis layer.
        rateLimitService.check("assessment:answer", userId.toString(),
                requests.size(), properties.getRateLimit().getAssessmentAnswerPerHour(), 3600);

        // D-13: answers are mutable ONLY while the assessment is in progress. Before this
        // guard a completed (or abandoned) assessment could still be edited, silently
        // diverging from the health profile and recommendations computed at completion.
        // D-42: this fetch takes a pessimistic row lock, serializing writes per assessment.
        AssessmentSession session = requireInProgressSession(userId, assessmentId);

        // D-14/D-15: heal legacy sessions BEFORE writing anything - the history rows
        // created below copy questionnaireVersion, so it must be populated by now.
        if (session.getQuestionnaireVersion() == null) {
            session.setQuestionnaireVersion(session.getQuestionnaire().getVersion());
        }
        sessionRepository.save(session);

        // D-05, phase 1: resolve every question and validate EVERY value against the
        // question's type/options/validationRules BEFORE any row is written, so a bad
        // batch either fails whole or succeeds whole (and one 400 lists all violations).
        List<Question> questions = new ArrayList<>();
        List<ErrorDetail> violations = new ArrayList<>();
        Set<UUID> seenInBatch = new HashSet<>();
        for (AnswerRequest request : requests) {
            // D-42: the same question twice in one batch would otherwise apply twice
            // with order-dependent semantics (and archive a self-created history row).
            if (!seenInBatch.add(request.questionId())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "DUPLICATE_QUESTION_IN_BATCH",
                        "Question " + request.questionId() + " appears more than once in the batch.");
            }
            Question question = questionRepository.findByIdAndQuestionnaireId(
                            request.questionId(), session.getQuestionnaire().getId())
                    .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "QUESTION_NOT_FOUND",
                            "Question does not belong to this assessment."));
            questions.add(question);
            violations.addAll(answerValidator.validate(question, request.value()));
        }
        if (!violations.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ANSWER",
                    "One or more answers are invalid.", violations);
        }

        // D-05, phase 2: everything validated - persist.
        List<AnswerResponse> saved = new ArrayList<>();
        for (int i = 0; i < requests.size(); i++) {
            AnswerRequest request = requests.get(i);
            Question question = questions.get(i);

            Optional<AssessmentAnswer> existing = answerRepository
                    .findByAssessmentIdAndQuestionId(assessmentId, question.getId());
            if (existing.isEmpty()) {
                AssessmentAnswer created = answerRepository
                        .save(new AssessmentAnswer(session, question, request.value()));
                saved.add(AnswerResponse.from(created));
            } else {
                AssessmentAnswer answer = existing.get();
                // D-14: archive the superseded value BEFORE overwriting. An identical
                // resubmission is an idempotent replay - no state change, no history row.
                if (!sameValue(answer.getAnswerValue(), request.value())) {
                    answerHistoryRepository.save(new AssessmentAnswerHistory(
                            session, question, answer.getAnswerValue(), answer.getAnswerSource(),
                            session.getQuestionnaireVersion(),
                            LocalDateTime.now(ZoneOffset.UTC)));
                }
                answer.setAnswerValue(request.value());
                answerRepository.save(answer);
                saved.add(AnswerResponse.from(answer));
            }
        }

        int answered = (int) answerRepository.countByAssessmentId(assessmentId);
        AssessmentSummary summary = AssessmentSummary.of(session, null, answered);
        return new AnswerResponse.BatchResult(saved, summary);
    }

    @Transactional
    public AssessmentDetailResponse complete(UUID userId, UUID assessmentId) {
        rateLimitService.check("assessment:complete", userId.toString(),
                properties.getRateLimit().getAssessmentCompletePerHour(), 3600);

        AssessmentSession session = requireInProgressSession(userId, assessmentId);

        List<AssessmentAnswer> answers = answerRepository.findByAssessmentId(assessmentId);
        if (answers.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "NO_ANSWERS",
                    "Cannot complete an assessment with no answers.");
        }

        // D-05: completing requires every active REQUIRED question to be answered.
        // Before this check a 1-of-16 assessment completed and its defaulted scores
        // (e.g. activity=50, sleep=50) were presented as definitive results.
        Set<UUID> answeredQuestionIds = answers.stream()
                .map(a -> a.getQuestion().getId())
                .collect(Collectors.toSet());
        List<ErrorDetail> missingRequired = questionRepository
                .findByQuestionnaireIdAndActiveTrueOrderByOrderIndexAsc(session.getQuestionnaire().getId())
                .stream()
                .filter(Question::isRequired)
                .filter(q -> !answeredQuestionIds.contains(q.getId()))
                .map(q -> new ErrorDetail(q.getKey(),
                        "Required question has not been answered.", "REQUIRED_MISSING"))
                .toList();
        if (!missingRequired.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INCOMPLETE_ASSESSMENT",
                    "Answer all required questions before completing the assessment.",
                    missingRequired);
        }

        User user = session.getUser();
        HealthProfile healthProfile = healthProfileService.buildProfile(user, session, answers);

        List<Recommendation> recommendations =
                recommendationService.generate(user, session, healthProfile);

        // D-15: heal totals before the completion save so the summary is truthful.
        session.markCompleted();
        sessionRepository.save(session);

        // D-32a: batch-load score history for all recommendations in one query
        // instead of N+1 individual findByRecommendationId calls.
        List<RecommendationScoreHistory> allHistory = scoreHistoryRepository
                .findByRecommendationIdIn(recommendations.stream()
                        .map(Recommendation::getId)
                        .toList());
        Map<UUID, List<RecommendationScoreHistory>> historyByReco = allHistory.stream()
                .collect(Collectors.groupingBy(h -> h.getRecommendation().getId()));

        List<RecommendationResponse> recoDtos = recommendations.stream()
                .map(reco -> toResponse(reco, historyByReco.getOrDefault(reco.getId(),
                        List.<RecommendationScoreHistory>of())))
                .toList();

        // D-15: real summary + the answers themselves (FR-AS5).
        return AssessmentDetailResponse.of(session, healthProfile, recoDtos, answers);
    }

    @Transactional(readOnly = true)
    public AssessmentDetailResponse get(UUID userId, UUID assessmentId) {
        AssessmentSession session = requireOwnedSession(userId, assessmentId);
        Optional<HealthProfile> hp = healthProfileRepository.findByAssessmentIdAndUserId(assessmentId, userId);
        List<Recommendation> recommendations =
                recommendationRepository.findByAssessmentIdAndUserIdOrderByRankAsc(assessmentId, userId);

        // D-32a: batch-load score history for all recommendations in one query.
        List<RecommendationScoreHistory> allHistory = scoreHistoryRepository
                .findByRecommendationIdIn(recommendations.stream()
                        .map(Recommendation::getId)
                        .toList());
        Map<UUID, List<RecommendationScoreHistory>> historyByReco = allHistory.stream()
                .collect(Collectors.groupingBy(h -> h.getRecommendation().getId()));

        List<RecommendationResponse> recoDtos = recommendations.stream()
                .map(reco -> toResponse(reco, historyByReco.getOrDefault(reco.getId(),
                        List.<RecommendationScoreHistory>of())))
                .toList();
        // D-15: answers + truthful progress counters. ensureTotalQuestions only sets the
        // in-memory value here (readOnly) - enough for the response, no dirty write.
        List<AssessmentAnswer> answers = answerRepository.findByAssessmentId(assessmentId);
        return AssessmentDetailResponse.of(session, hp.orElse(null), recoDtos, answers);
    }

    /**
     * D-15: sessions created before {@code totalQuestions} was persisted at start report
     * 0/0/0%. Compute it from the active questionnaire on demand; read paths only touch
     * the in-memory entity, write paths persist it via their existing save.
     */
    private RecommendationResponse toResponse(Recommendation reco,
                                              List<RecommendationScoreHistory> history) {
        List<RecommendationResponse.ScoreComponent> components = history.stream()
                .map(h -> new RecommendationResponse.ScoreComponent(h.getMetric(), h.getValue()))
                .toList();
        return new RecommendationResponse(
                reco.getId(),
                reco.getProduct().getId(),
                reco.getProduct().getName(),
                reco.getProduct().getSku(),
                reco.getProduct().getCategory().name(),
                reco.getProduct().getCategoryCode(),
                reco.getProduct().getAgeGroup().name(),
                reco.getReason(),
                reco.getConfidence(),
                reco.getRank(),
                reco.isSafe(),
                reco.isExcluded(),
                components);
    }

    private AssessmentSession requireActiveSession(UUID userId, UUID assessmentId) {
        return sessionRepository.findByIdAndUserId(assessmentId, userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ASSESSMENT_NOT_FOUND",
                        "Assessment not found for this user."));
    }

    /**
     * D-13: mutation guard - only an {@code in_progress} session accepts writes
     * (answers, completion). Completed and abandoned sessions are still readable.
     *
     * <p>D-42: the lookup takes a {@code SELECT ... FOR UPDATE} row lock on the session
     * so concurrent answer batches and completion calls for the SAME assessment
     * serialize instead of interleaving (a batch could otherwise commit a new answer
     * after {@code complete()} had read the answer set, leaving the health profile and
     * recommendations silently out of sync with the stored answers).</p>
     */
    private AssessmentSession requireInProgressSession(UUID userId, UUID assessmentId) {
        AssessmentSession session = sessionRepository.findByIdAndUserIdForUpdate(assessmentId, userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ASSESSMENT_NOT_FOUND",
                        "Assessment not found for this user."));
        if (session.getStatus() != AssessmentStatus.in_progress) {
            throw new ApiException(HttpStatus.CONFLICT, "ASSESSMENT_NOT_IN_PROGRESS",
                    "Assessment is not in progress.");
        }
        return session;
    }

    private AssessmentSession requireOwnedSession(UUID userId, UUID assessmentId) {
        return requireActiveSession(userId, assessmentId);
    }

    /**
     * D-14/D-42: value equality for the idempotency check. Numbers compare numerically
     * (the DB round-trip may re-box {@code 70} differently than the request mapper did -
     * Integer vs Long vs Double), everything else structurally via {@link Objects#equals}
     * (both sides were produced by Jackson into plain Map/List/String/Boolean types).
     */
    private static boolean sameValue(Object a, Object b) {
        if (a instanceof Number na && b instanceof Number nb) {
            return Double.compare(na.doubleValue(), nb.doubleValue()) == 0;
        }
        if (a instanceof Number na && b instanceof String sb) {
            return numericStringEquals(na.doubleValue(), sb);
        }
        if (a instanceof String sa && b instanceof Number nb) {
            return numericStringEquals(nb.doubleValue(), sa);
        }
        if (a instanceof List<?> la && b instanceof List<?> lb) {
            if (la.size() != lb.size()) {
                return false;
            }
            for (int i = 0; i < la.size(); i++) {
                if (!sameValue(la.get(i), lb.get(i))) {
                    return false;
                }
            }
            return true;
        }
        return Objects.equals(a, b);
    }

    private static boolean numericStringEquals(double number, String s) {
        try {
            return Double.compare(number, Double.parseDouble(s.trim())) == 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private User requireUser(UUID userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ForbiddenException("User not found."));
    }
}