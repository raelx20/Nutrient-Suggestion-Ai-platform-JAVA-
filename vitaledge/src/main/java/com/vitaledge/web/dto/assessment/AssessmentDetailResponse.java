package com.vitaledge.web.dto.assessment;

import com.vitaledge.domain.assessment.AssessmentAnswer;
import com.vitaledge.domain.assessment.AssessmentSession;
import com.vitaledge.domain.assessment.HealthProfile;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * D-15: the detail response now returns the **answers** (FR-AS5: "fetch an
 * assessment with its answers and score") and a summary built from the real
 * answer count. Before this fix {@code of(...)} hardcoded
 * {@code AssessmentSummary.of(session, null, 0)}, so every detail fetch reported
 * {@code answeredQuestions=0}, {@code progressPercent=0} and no answers at all.
 */
public record AssessmentDetailResponse(
        UUID id,
        String status,
        AssessmentSummary assessment,
        HealthProfileResponse healthProfile,
        List<RecommendationResponse> recommendations,
        List<AnswerResponse> answers
) {
    public static AssessmentDetailResponse of(AssessmentSession session,
                                              HealthProfile hp,
                                              List<RecommendationResponse> recommendations,
                                              List<AssessmentAnswer> answers) {
        List<AssessmentAnswer> ordered = answers.stream()
                .sorted(Comparator.comparingInt(a -> a.getQuestion().getOrderIndex()))
                .toList();
        List<AnswerResponse> answerDtos = ordered.stream()
                .map(AnswerResponse::from)
                .toList();
        return new AssessmentDetailResponse(
                session.getId(),
                session.getStatus().name(),
                AssessmentSummary.of(session, null, ordered.size()),
                hp == null ? null : HealthProfileResponse.from(hp),
                recommendations,
                answerDtos);
    }
}
