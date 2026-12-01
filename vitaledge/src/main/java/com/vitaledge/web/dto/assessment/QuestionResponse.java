package com.vitaledge.web.dto.assessment;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * D-05: {@code validationRules} is now part of the payload - FR-AS2 promises the
 * start endpoint returns "question options, validation rules, scoring", and the
 * rules are what the server itself enforces on every submitted answer.
 */
public record QuestionResponse(
        UUID id,
        String key,
        String text,
        String type,
        List<String> options,
        boolean required,
        int orderIndex,
        Map<String, Object> validationRules
) {
}
