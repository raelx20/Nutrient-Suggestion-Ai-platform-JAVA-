package com.vitaledge.web.dto.survey;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Survey detail response (D-12). Includes the survey's questions for client-side
 * rendering.
 */
public record SurveyResponseDTO(
        UUID id,
        String title,
        String description,
        List<SurveyQuestionResponse> questions
) {
}
