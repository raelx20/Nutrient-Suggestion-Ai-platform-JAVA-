package com.vitaledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.vitaledge.domain.assessment.AssessmentSession;
import com.vitaledge.domain.assessment.HealthProfile;
import com.vitaledge.domain.product.AgeGroupEnum;
import com.vitaledge.domain.product.Product;
import com.vitaledge.domain.product.ProductCategoryEnum;
import com.vitaledge.domain.product.ProductStatusEnum;
import com.vitaledge.domain.recommendation.Recommendation;
import com.vitaledge.domain.recommendation.RecommendationScoreHistory;
import com.vitaledge.domain.user.User;
import com.vitaledge.repository.ProductRepository;
import com.vitaledge.repository.ProductRuleRepository;
import com.vitaledge.repository.RecommendationRepository;
import com.vitaledge.repository.RecommendationScoreHistoryRepository;
import com.vitaledge.service.HealthProfileService;
import com.vitaledge.service.RecommendationService;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

/**
 * D-19 unit test: {@link com.vitaledge.service.RecommendationService#generate}
 * with Proxy-stubbed repositories (no Spring context, no mocking framework).
 *
 * <p>Covers all four D-19 sub-defects:</p>
 * <ul>
 *   <li>D-19a targeting: {@code bmi} is read from the profile TOP LEVEL, so an
 *       obese user targets the {@code low} category and a low-category product
 *       scores category 100.</li>
 *   <li>D-19b confidence: denominator is the theoretical max 140, so confidence
 *       is monotone and always {@code <= 1}.</li>
 *   <li>D-19c flags: {@code is_safe}/{@code is_excluded} are written from the
 *       computed values, so an allergen product is excluded and absent.</li>
 *   <li>D-19d bounded fetch: {@code findByStatus} throws in the stub, so any
 *       regression to the unbounded fetch fails this test; {@code findActivePage}
 *       is used instead.</li>
 * </ul>
 */
class RecommendationServiceTest {

    private static final UUID USER_ID = UUID.fromString("11111111-1111-1111-1111-111111110001");
    private static final UUID ASSESSMENT_ID = UUID.fromString("22222222-2222-2222-2222-222222220001");

    private static Product product(String name, String sku, ProductCategoryEnum category,
                                   AgeGroupEnum ageGroup, List<String> allergens) {
        Product p = new Product(name, sku, category.name(), category, ageGroup);
        p.setId(UUID.randomUUID());
        p.setStatus(ProductStatusEnum.ACTIVE);
        p.setAllergens(allergens == null ? List.of() : allergens);
        return p;
    }

    /** Stubbed repos plus a capture list for score history. */
    private static class Stubbed {
        RecommendationService service;
        List<RecommendationScoreHistory> captured = new ArrayList<>();
    }

    private Stubbed stubbed(List<Product> products) {
        Stubbed s = new Stubbed();
        ProductRepository productRepo = (ProductRepository) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{ProductRepository.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("findByStatus".equals(name)) {
                        // D-19d: any regression to the unbounded findByStatus fetch fails fast.
                        fail("generate() must not call unbounded findByStatus");
                    }
                    if ("findActivePage".equals(name)) {
                        return products;
                    }
                    if ("save".equals(name)) {
                        return args[0];
                    }
                    throw new UnsupportedOperationException(
                            "unexpected product repository call: " + name);
                });
        ProductRuleRepository ruleRepo = (ProductRuleRepository) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{ProductRuleRepository.class},
                (proxy, method, args) -> List.of());
        RecommendationRepository recoRepo = (RecommendationRepository) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{RecommendationRepository.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("deleteByAssessmentId".equals(name)) {
                        return null;
                    }
                    if ("save".equals(name)) {
                        return args[0];
                    }
                    throw new UnsupportedOperationException(
                            "unexpected recommendation repository call: " + name);
                });
        RecommendationScoreHistoryRepository historyRepo =
                (RecommendationScoreHistoryRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{RecommendationScoreHistoryRepository.class},
                        (proxy, method, args) -> {
                            String name = method.getName();
                            if ("save".equals(name)) {
                                s.captured.add((RecommendationScoreHistory) args[0]);
                                return null;
                            }
                            if ("deleteByAssessmentId".equals(name)) {
                                return null;
                            }
                            throw new UnsupportedOperationException(
                                    "unexpected score history repository call: " + name);
                        });
        s.service = new RecommendationService(productRepo, ruleRepo, recoRepo, historyRepo);
        return s;
    }

    private HealthProfile profileWithBmi(String classification, List<String> allergies,
                                         List<String> dietaryPrefs, List<String> goals) {
        Map<String, Object> extracted = new LinkedHashMap<>();
        extracted.put(HealthProfileService.KEY_AGE_GROUP, "adults");
        extracted.put(HealthProfileService.KEY_ALLERGIES, allergies == null ? List.of() : allergies);
        extracted.put(HealthProfileService.KEY_DIETARY,
                dietaryPrefs == null ? List.of() : dietaryPrefs);
        extracted.put(HealthProfileService.KEY_GOALS, goals == null ? List.of() : goals);
        extracted.put(HealthProfileService.KEY_PREGNANCY, false);

        Map<String, Object> profile = new LinkedHashMap<>();
        // D-19a: bmi lives at the profile TOP LEVEL, not inside "extracted".
        Map<String, Object> bmi = new LinkedHashMap<>();
        bmi.put("present", true);
        bmi.put("classification", classification);
        profile.put("bmi", bmi);
        profile.put("extracted", extracted);
        return new HealthProfile(new AssessmentSession(), new User("u@e.com", "h", "U"),
                profile, false);
    }

    private static double componentOf(List<RecommendationScoreHistory> captured,
                                      String productSku, String metric) {
        return captured.stream()
                .filter(h -> productSku.equals(h.getRecommendation().getProduct().getSku()))
                .filter(h -> metric.equals(h.getMetric()))
                .findFirst()
                .map(RecommendationScoreHistory::getValue)
                .orElseThrow(() -> new AssertionError(
                        "no score history for product %s metric %s".formatted(productSku, metric)));
    }

    @Test
    void boundedFetchUsedAndObeseUserTargetsLowCategoryWithConfidenceAtMostOne() {
        // D-19a: obese_class_i -> target low category.
        Product lowCalorie = product("Low-Calorie Shake", "SKU-P1", ProductCategoryEnum.low,
                AgeGroupEnum.adults, List.of());
        Product whey = product("Whey Protein", "SKU-P2", ProductCategoryEnum.high,
                AgeGroupEnum.adults, List.of());
        Product dairyBar = product("Dairy Bar", "SKU-P3", ProductCategoryEnum.medium,
                AgeGroupEnum.adults, List.of("dairy"));

        Stubbed s = stubbed(List.of(lowCalorie, whey, dairyBar));
        HealthProfile profile = profileWithBmi("obese_class_i",
                List.of("dairy"), List.of(), List.of());

        List<Recommendation> saved = s.service.generate(
                new User("u@e.com", "h", "U"), session(), profile);

        // D-19c: computed flags, not literals - allergen product is excluded and absent.
        assertEquals(2, saved.size(), "dairy-allergic user must not see the dairy product");
        assertFalse(saved.stream().anyMatch(r -> r.getProduct().getSku().equals("SKU-P3")),
                "allergen product must be absent");

        // D-19a: low-category product scores category 100 and ranks first.
        Recommendation first = saved.get(0);
        assertEquals("SKU-P1", first.getProduct().getSku());
        assertEquals(100.0, componentOf(s.captured, first.getProduct().getSku(), "category"), 0.001,
                "low-category product vs obese user must score category 100");
        assertTrue(first.isSafe());
        assertFalse(first.isExcluded());

        // D-19b: confidence monotone and always <= 1 (theoretical max 140).
        for (Recommendation r : saved) {
            assertTrue(r.getConfidence() <= 1.0 + 1e-9,
                "confidence %f must not exceed 1".formatted(r.getConfidence()));
        }
        // total = 50 + 0.25*100 + 0.15*100 + 0.2*60 + 0.2*50 + 10 = 122 -> 122/140 = 0.871
        assertEquals(0.871, first.getConfidence(), 0.001);
    }

    @Test
    void underweightUserTargetsHighCategoryAndConfidenceNeverExceedsOne() {
        Product highCalorie = product("High-Calorie Shake", "SKU-H1", ProductCategoryEnum.high,
                AgeGroupEnum.adults, List.of());
        Product lowCalorie = product("Low-Calorie Shake", "SKU-L1", ProductCategoryEnum.low,
                AgeGroupEnum.adults, List.of());

        Stubbed s = stubbed(List.of(highCalorie, lowCalorie));
        HealthProfile profile = profileWithBmi("underweight", List.of(), List.of(), List.of());

        List<Recommendation> saved = s.service.generate(
                new User("u@e.com", "h", "U"), session(), profile);

        assertEquals(2, saved.size());
        // D-19a: underweight -> target high category.
        assertEquals("SKU-H1", saved.get(0).getProduct().getSku());
        assertEquals(100.0, componentOf(s.captured, saved.get(0).getProduct().getSku(), "category"), 0.001);
        for (Recommendation r : saved) {
            assertTrue(r.getConfidence() <= 1.0 + 1e-9);
        }
    }

    private static AssessmentSession session() {
        AssessmentSession session = new AssessmentSession();
        session.setId(ASSESSMENT_ID);
        return session;
    }
}
