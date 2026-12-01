package com.vitaledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vitaledge.domain.assessment.AssessmentAnswer;
import com.vitaledge.domain.assessment.AssessmentSession;
import com.vitaledge.domain.assessment.HealthProfile;
import com.vitaledge.domain.assessment.Question;
import com.vitaledge.domain.user.User;
import com.vitaledge.repository.HealthProfileRepository;
import com.vitaledge.service.HealthProfileService;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * D-10 integration: {@link HealthProfileService#buildProfile} must embed the
 * nutrition engine's block into {@code profileData} — and, critically, the
 * DEGRADED variant the public API cannot produce (weight/height are required
 * questions since D-05, so only a direct service test can exercise an
 * assessment answered without them).
 *
 * <p>The repository is a {@link Proxy} stub: {@code save} echoes the entity,
 * the version lookup reports "none yet" — no Spring context, no mocking
 * framework (none on the classpath).</p>
 */
class HealthProfileServiceNutritionTest {

    private HealthProfileService serviceWithStubRepo() {
        HealthProfileRepository stub = (HealthProfileRepository) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{HealthProfileRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "save" -> args[0];
                    case "findFirstByUserIdOrderByVersionDesc" -> java.util.Optional.empty();
                    case "toString" -> "HealthProfileRepositoryStub";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(
                            "unexpected repository call: " + method.getName());
                });
        return new HealthProfileService(stub);
    }

    private static AssessmentAnswer answer(AssessmentSession session, String key, Object value) {
        return new AssessmentAnswer(session, new Question(key, key, "text", 1, true), value);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> nutritionOf(HealthProfile hp) {
        Object n = hp.getProfileData().get("nutrition");
        assertNotNull(n, "profileData must contain the D-10 nutrition block");
        return (Map<String, Object>) n;
    }

    @Test
    void buildProfileEmbedsTheVersionedNutritionBlock() {
        AssessmentSession session = new AssessmentSession();
        User user = new User("n1@example.com", "hash", "N One");
        List<AssessmentAnswer> answers = List.of(
                answer(session, "age_group", "adults"),
                answer(session, "gender", "male"),
                answer(session, "weight_kg", 80),
                answer(session, "height_cm", 180),
                answer(session, "activity_level", "active"),
                answer(session, "health_goals", List.of("muscle_gain")));

        HealthProfile hp = serviceWithStubRepo().buildProfile(user, session, answers);
        Map<String, Object> nutrition = nutritionOf(hp);

        assertEquals("m7-v1", nutrition.get("rule_version"), "D-10 rule versioning in the profile");
        assertEquals(Boolean.TRUE, nutrition.get("inputs_sufficient"));
        assertTrue(((List<?>) nutrition.get("missing_inputs")).isEmpty());
        List<?> nutrients = (List<?>) nutrition.get("nutrients");
        assertEquals(23, nutrients.size());
        // legacy blocks untouched
        assertNotNull(hp.getProfileData().get("bmi"));
        assertNotNull(hp.getProfileData().get("scores"));
    }

    @Test
    void buildProfileDegradesHonestlyWhenBodyMetricsAreMissing() {
        AssessmentSession session = new AssessmentSession();
        User user = new User("n2@example.com", "hash", "N Two");
        // no weight/height: exactly what a pre-validation legacy answer set or a
        // future optional-input questionnaire could look like
        List<AssessmentAnswer> answers = List.of(
                answer(session, "age_group", "seniors"),
                answer(session, "gender", "female"),
                answer(session, "activity_level", "light"));

        HealthProfile hp = serviceWithStubRepo().buildProfile(user, session, answers);
        Map<String, Object> nutrition = nutritionOf(hp);

        assertEquals(Boolean.FALSE, nutrition.get("inputs_sufficient"),
                "missing body metrics must be reported, not papered over");
        List<?> missing = (List<?>) nutrition.get("missing_inputs");
        assertTrue(missing.contains("weight_kg"));
        assertTrue(missing.contains("height_cm"));
        // demographic reference values still computable -> 19 table nutrients only
        List<?> nutrients = (List<?>) nutrition.get("nutrients");
        assertEquals(19, nutrients.size());
        assertTrue(nutrients.stream().noneMatch(n ->
                        "energy".equals(((com.vitaledge.nutrition.NutritionEngine.NutrientRequirement) n).key())),
                "energy must be omitted, not invented");
        // uncertainty note explains the degradation
        List<?> notes = (List<?>) nutrition.get("notes");
        assertTrue(notes.stream().anyMatch(n -> String.valueOf(n).contains("Insufficient inputs")));
        assertEquals("m7-v1", nutrition.get("rule_version"));
    }

    @Test
    void nutritionValuesAreNumericWithOrderedBands() {
        AssessmentSession session = new AssessmentSession();
        User user = new User("n3@example.com", "hash", "N Three");
        HealthProfile hp = serviceWithStubRepo().buildProfile(user, session, List.of(
                answer(session, "age_group", "children"),
                answer(session, "gender", "other"),
                answer(session, "weight_kg", 35),
                answer(session, "height_cm", 140),
                answer(session, "activity_level", "sedentary")));

        Map<String, Object> nutrition = nutritionOf(hp);
        List<?> raw = (List<?>) nutrition.get("nutrients");
        assertFalse(raw.isEmpty());
        for (Object o : raw) {
            // in-memory profile holds the engine records (maps only after JSON round-trip)
            com.vitaledge.nutrition.NutritionEngine.NutrientRequirement n =
                    (com.vitaledge.nutrition.NutritionEngine.NutrientRequirement) o;
            assertNotNull(n.value(), n.key() + " value");
            assertTrue(n.low() <= n.value() && n.value() <= n.high(),
                    n.key() + " band must bracket the value: "
                            + n.low() + "/" + n.value() + "/" + n.high());
            assertFalse(n.source().isBlank(), n.key() + " must cite its source");
        }
    }
}
