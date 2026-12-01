package com.vitaledge.web.dto.survey;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Request body for submitting a survey response (D-12).
 */
public record SurveySubmitRequest(
        List<SurveyAnswer> answers
) {
    public record SurveyAnswer(UUID questionId, Object value) {
    }
}
