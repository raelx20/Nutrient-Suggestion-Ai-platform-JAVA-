package com.vitaledge.web.dto.survey;

import java.util.List;
import java.util.UUID;

/**
 * A single question within a survey response (D-12).
 */
public record SurveyQuestionResponse(
        UUID id,
        String questionText,
        String questionType,
        List<String> options,
        boolean required,
        int questionOrder
) {
}
