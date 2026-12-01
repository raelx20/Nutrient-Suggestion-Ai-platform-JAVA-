package com.vitaledge.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vitaledge.domain.assessment.Question;
import com.vitaledge.web.dto.error.ErrorResponse.ErrorDetail;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * D-05 unit coverage for {@link AnswerValidator} edge semantics that the seeded
 * questionnaire cannot exercise through the API (its min_selections is 1, so an
 * empty list always trips the required rule first).
 */
class AnswerValidatorTest {

    private final AnswerValidator validator = new AnswerValidator();

    private Question question(String type, boolean required, List<String> options,
                              Map<String, Object> rules) {
        Question q = new Question("k", "t", type, 1, required);
        q.setOptions(options);
        q.setValidationRules(rules);
        return q;
    }

    @Test
    void multiSelectEnforcesMinSelections() {
        Question q = question("multi_select", false, List.of("a", "b", "c"),
                Map.of("min_selections", 2));
        List<ErrorDetail> violations = validator.validate(q, List.of("a"));
        assertEquals(1, violations.size());
        assertEquals("TOO_FEW_SELECTIONS", violations.get(0).code());
        assertEquals("k", violations.get(0).field());
    }

    @Test
    void optionalQuestionAcceptsEmptyValue() {
        Question q = question("multi_select", false, List.of("a", "b"), Map.of());
        assertTrue(validator.validate(q, List.of()).isEmpty());
        assertTrue(validator.validate(q, "").isEmpty());
    }

    @Test
    void requiredQuestionRejectsBlankString() {
        Question q = question("select", true, List.of("a", "b"), Map.of());
        List<ErrorDetail> violations = validator.validate(q, "   ");
        assertEquals(1, violations.size());
        assertEquals("ANSWER_REQUIRED", violations.get(0).code());
    }

    @Test
    void unknownQuestionTypePassesThroughButStillHonorsRequired() {
        Question q = question("free_text", true, null, null);
        assertTrue(validator.validate(q, "anything at all").isEmpty());
        assertEquals("ANSWER_REQUIRED", validator.validate(q, "").get(0).code());
    }

    @Test
    void numberHonorsFractionalBounds() {
        Question q = question("number", true, null, Map.of("min", 0, "max", 24));
        assertTrue(validator.validate(q, 7.5).isEmpty());
        assertEquals("OUT_OF_RANGE", validator.validate(q, 24.1).get(0).code());
        assertEquals("OUT_OF_RANGE", validator.validate(q, -0.1).get(0).code());
    }

    @Test
    void selectAcceptsStringInOptions() {
        Question q = question("select", true, List.of("male", "female", "other"), Map.of());
        assertTrue(validator.validate(q, "other").isEmpty());
        assertEquals("INVALID_OPTION", validator.validate(q, "robot").get(0).code());
        assertEquals("INVALID_TYPE", validator.validate(q, 42).get(0).code());
    }
}
