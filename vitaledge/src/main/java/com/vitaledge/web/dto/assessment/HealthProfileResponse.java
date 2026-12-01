package com.vitaledge.web.dto.assessment;

import com.vitaledge.domain.assessment.HealthProfile;
import java.util.List;
import java.util.Map;
import java.util.Set;

public record HealthProfileResponse(
        double bmi,
        String bmiClassification,
        Map<String, Object> scores,
        List<String> riskFactors,
        boolean counsellorRecommended,
        Map<String, Object> profileData,
        int version
) {
    /**
     * D-09a: Filters sensitive profile data fields before exposing to the consumer API.
     * The following keys are considered sensitive and are stripped:
     * allergies, medical_conditions, pregnant_or_nursing, smoker, alcohol,
     * blood_group, weight_kg, height_cm, chronic_diseases.
     * Non-sensitive fields (age_group, gender, activity_level, health_goals,
     * dietary_preferences) are preserved.
     */
    private static final Set<String> SENSITIVE_PROFILE_KEYS = Set.of(
            "allergies", "medical_conditions", "pregnant_or_nursing",
            "smoker", "alcohol", "blood_group", "weight_kg", "height_cm",
            "chronic_diseases", "extracted"
    );

    @SuppressWarnings("unchecked")
    public static HealthProfileResponse from(HealthProfile hp) {
        Map<String, Object> data = hp.getProfileData();
        // D-09a: strip sensitive fields before exposing to consumer API
        Map<String, Object> safeData = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : data.entrySet()) {
            if (!SENSITIVE_PROFILE_KEYS.contains(entry.getKey())) {
                safeData.put(entry.getKey(), entry.getValue());
            }
        }
        Map<String, Object> bmiData = new java.util.LinkedHashMap<>();
        Object bmiRaw = safeData.get("bmi");
        if (bmiRaw instanceof Map<?, ?> m) {
            bmiData = (Map<String, Object>) m;
        }
        double bmi = bmiData.get("value") instanceof Number n ? n.doubleValue() : 0.0;
        Object scoresRaw = safeData.get("scores");
        Map<String, Object> scores = new java.util.LinkedHashMap<>();
        if (scoresRaw instanceof Map<?, ?> m) {
            scores = (Map<String, Object>) m;
        }
        List<String> riskFactors = new java.util.ArrayList<>();
        Object risksRaw = safeData.get("risk_factors");
        if (risksRaw instanceof List<?> l) {
            l.forEach(o -> riskFactors.add(String.valueOf(o)));
        }
        return new HealthProfileResponse(
                bmi,
                String.valueOf(bmiData.get("classification")),
                scores,
                riskFactors,
                hp.isCounsellorRecommended(),
                safeData,
                hp.getVersion());
    }
}