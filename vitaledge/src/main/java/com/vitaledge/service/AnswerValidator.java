package com.vitaledge.service;

import com.vitaledge.domain.assessment.Question;
import com.vitaledge.web.dto.error.ErrorResponse.ErrorDetail;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * D-05: server-side answer validation. Until now {@code AssessmentService.submitAnswers}
 * accepted literally any JSON value for any question - {@code Question.type},
 * {@code options}, {@code validationRules} and {@code isRequired} were never read on the
 * server, and a 1-of-16 assessment completed into "definitive" recommendations.
 *
 * <p>Supported seeded types and their rules:</p>
 * <ul>
 *   <li>{@code select} - string that must be one of {@code options}</li>
 *   <li>{@code multi_select} - list of strings, each in {@code options}; honors
 *       {@code validationRules.min_selections}</li>
 *   <li>{@code number} - JSON number; honors {@code validationRules.min}/{@code max}</li>
 *   <li>{@code boolean} - JSON boolean (strict; {@code "yes"/1} are rejected)</li>
 *   <li>unknown type - any non-null value (forward compatible) but still subject to the
 *       required-not-empty rule</li>
 * </ul>
 *
 * <p>The validator collects <b>all</b> violations for a batch so one 400 answers the
 * whole question ("which of my answers are bad?") instead of forcing trial and error.
 * It never touches persistence - the service validates everything first, then writes.</p>
 */
@Component
public class AnswerValidator {

    /**
     * @return every violation for this (question, value) pair; empty = valid
     */
    public List<ErrorDetail> validate(Question question, Object value) {
        List<ErrorDetail> violations = new ArrayList<>();
        Map<String, Object> rules = question.getValidationRules();

        boolean empty = isEmpty(value);
        if (question.isRequired() && empty) {
            violations.add(violation(question, "Required question was answered with an empty value.",
                    "ANSWER_REQUIRED"));
            return violations; // nothing further to check against
        }
        if (empty) {
            return violations; // optional question, explicitly empty: nothing to type-check
        }

        switch (question.getType() == null ? "" : question.getType()) {
            case "select" -> validateSelect(question, value, violations);
            case "multi_select" -> validateMultiSelect(question, value, rules, violations);
            case "number" -> validateNumber(question, value, rules, violations);
            case "boolean" -> {
                if (!(value instanceof Boolean)) {
                    violations.add(violation(question, "Expected a boolean value (true/false).",
                            "INVALID_TYPE"));
                }
            }
            default -> {
                // Unknown/new question type: accept the value as-is rather than blocking
                // the questionnaire, but never bypass the required check above.
            }
        }
        return violations;
    }

    private void validateSelect(Question question, Object value, List<ErrorDetail> violations) {
        if (!(value instanceof String s)) {
            violations.add(violation(question, "Expected one of the offered options as a string.",
                    "INVALID_TYPE"));
            return;
        }
        List<String> options = question.getOptions();
        if (options != null && !options.isEmpty() && !options.contains(s)) {
            violations.add(violation(question,
                    "Value is not one of the offered options.", "INVALID_OPTION"));
        }
    }

    private void validateMultiSelect(Question question, Object value, Map<String, Object> rules,
                                     List<ErrorDetail> violations) {
        if (!(value instanceof List<?> list)) {
            violations.add(violation(question, "Expected a list of option values.", "INVALID_TYPE"));
            return;
        }
        List<String> options = question.getOptions();
        boolean optionsKnown = options != null && !options.isEmpty();
        for (Object element : list) {
            if (!(element instanceof String s)) {
                violations.add(violation(question, "Selections must be strings.", "INVALID_TYPE"));
                return;
            }
            if (optionsKnown && !options.contains(s)) {
                violations.add(violation(question,
                        "Selection is not one of the offered options.", "INVALID_OPTION"));
                return;
            }
        }
        Integer minSelections = intRule(rules, "min_selections");
        if (minSelections != null && list.size() < minSelections) {
            violations.add(violation(question,
                    "At least " + minSelections + " selection(s) are required.", "TOO_FEW_SELECTIONS"));
        }
    }

    private void validateNumber(Question question, Object value, Map<String, Object> rules,
                                List<ErrorDetail> violations) {
        if (!(value instanceof Number n)) {
            violations.add(violation(question, "Expected a numeric value.", "INVALID_TYPE"));
            return;
        }
        double v = n.doubleValue();
        Double min = doubleRule(rules, "min");
        Double max = doubleRule(rules, "max");
        if (min != null && v < min) {
            violations.add(violation(question, "Value must be at least " + min + ".", "OUT_OF_RANGE"));
        }
        if (max != null && v > max) {
            violations.add(violation(question, "Value must be at most " + max + ".", "OUT_OF_RANGE"));
        }
    }

    private static boolean isEmpty(Object value) {
        if (value == null) {
            return true;
        }
        if (value instanceof String s) {
            return s.isBlank();
        }
        if (value instanceof List<?> list) {
            return list.isEmpty();
        }
        return false;
    }

    private static ErrorDetail violation(Question question, String message, String code) {
        return new ErrorDetail(question.getKey(), message, code);
    }

    private static Integer intRule(Map<String, Object> rules, String key) {
        Double d = doubleRule(rules, key);
        return d == null ? null : d.intValue();
    }

    private static Double doubleRule(Map<String, Object> rules, String key) {
        if (rules == null) {
            return null;
        }
        Object raw = rules.get(key);
        if (raw instanceof Number n) {
            return n.doubleValue();
        }
        if (raw instanceof String s) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }
}
