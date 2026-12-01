package com.vitaledge.nutrition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * D-10 regression: the engine must produce deterministic, evidence-based
 * nutrient requirements WITH uncertainty bands and honest degradation —
 * exactly what "only BMI + point-lookup scores" lacked.
 */
class NutritionEngineTest {

    private final NutritionEngine engine = new NutritionEngine();

    private Map<String, Object> completeAdultMale() {
        Map<String, Object> a = new HashMap<>();
        a.put("age_group", "adults");
        a.put("gender", "male");
        a.put("weight_kg", 70);
        a.put("height_cm", 175);
        a.put("activity_level", "moderate");
        a.put("health_goals", List.of("general_health"));
        return a;
    }

    @Test
    void energyMatchesHandComputedMifflinStJeor() {
        // male, 70 kg, 175 cm, 40 y: 700 + 1093.75 - 200 + 5 = 1598.75 BMR
        // x PAL 1.55 (moderate) = 2478.0625 -> 2478 kcal
        NutritionEngine.Result r = engine.evaluate(completeAdultMale());
        NutritionEngine.NutrientRequirement energy = nutrient(r, "energy");
        assertEquals(2478.0, energy.value(), 0.001, "Mifflin-St Jeor x PAL hand-check");
        assertTrue(energy.basis().contains("Mifflin-St Jeor"));
        assertTrue(energy.basis().contains("1.550"), "PAL factor must be stated: " + energy.basis());
    }

    @Test
    void proteinReflectsActivityAndGoalAdjustment() {
        NutritionEngine.Result moderate = engine.evaluate(completeAdultMale());
        // moderate -> 1.2 g/kg x 70 = 84.0 g
        assertEquals(84.0, nutrient(moderate, "protein").value(), 0.001);

        Map<String, Object> withGoal = completeAdultMale();
        withGoal.put("health_goals", List.of("muscle_gain"));
        // active 1.4 + muscle_gain 0.3 = 1.7 g/kg x 70 = 119.0 g
        withGoal.put("activity_level", "active");
        assertEquals(119.0, nutrient(engine.evaluate(withGoal), "protein").value(), 0.001);
    }

    @Test
    void macrosSplitEnergyWithinAmdr() {
        NutritionEngine.Result r = engine.evaluate(completeAdultMale());
        double energy = nutrient(r, "energy").value();
        NutritionEngine.NutrientRequirement carbs = nutrient(r, "carbohydrate");
        NutritionEngine.NutrientRequirement fat = nutrient(r, "fat");
        assertEquals(Math.round(energy * 0.50 / 4 * 10) / 10.0, carbs.value(), 0.001);
        assertEquals(Math.round(energy * 0.30 / 9 * 10) / 10.0, fat.value(), 0.001);
        // bands must be the AMDR ranges, in order
        assertTrue(carbs.low() <= carbs.value() && carbs.value() <= carbs.high());
        assertTrue(carbs.low() < carbs.high());
        assertTrue(fat.low() < fat.high());
    }

    @Test
    void fullPanelEmittedWithInvariantLowValueHigh() {
        NutritionEngine.Result r = engine.evaluate(completeAdultMale());
        assertEquals(NutritionRules.RULES_VERSION, r.ruleVersion(), "D-10 rule versioning");
        assertTrue(r.inputsSufficient());
        assertTrue(r.missingInputs().isEmpty());
        assertEquals(23, r.nutrients().size(), "4 computed + 19 table nutrients");
        for (NutritionEngine.NutrientRequirement n : r.nutrients()) {
            assertFalse(n.key().isBlank());
            assertFalse(n.unit().isBlank());
            assertFalse(n.source().isBlank(), n.key() + " must cite its source");
            assertTrue(n.low() <= n.value() && n.value() <= n.high(),
                    n.key() + " band broken: " + n.low() + "/" + n.value() + "/" + n.high());
        }
    }

    @Test
    void tableValuesComeFromTheReferenceCells() {
        NutritionEngine.Result r = engine.evaluate(completeAdultMale());
        // adult male iron RDA = 8 mg
        assertEquals(8.0, nutrient(r, "iron").value(), 0.001);
        // adult male vitamin C = 90 mg, +35 for smokers -> 125
        Map<String, Object> smoker = completeAdultMale();
        smoker.put("smoker", true);
        assertEquals(125.0, nutrient(engine.evaluate(smoker), "vitamin_c").value(), 0.001);
        assertTrue(nutrient(engine.evaluate(smoker), "vitamin_c").basis().contains("smokers"));
    }

    @Test
    void pregnancyAppliesRdaOverrides() {
        Map<String, Object> pregnant = completeAdultMale();
        pregnant.put("gender", "female");
        pregnant.put("pregnant_or_nursing", true);
        NutritionEngine.Result r = engine.evaluate(pregnant);
        assertEquals(27.0, nutrient(r, "iron").value(), 0.001, "pregnancy iron RDA");
        assertEquals(600.0, nutrient(r, "folate").value(), 0.001, "pregnancy folate RDA");
        assertTrue(nutrient(r, "iron").basis().contains("pregnancy"));
        assertTrue(r.notes().stream().anyMatch(n -> n.contains("cannot distinguish trimester")));
        // pregnancy energy uplift is visible in the basis
        assertTrue(nutrient(r, "energy").basis().contains("pregnancy"));
    }

    @Test
    void missingInputsDegradeInsteadOfInventingNumbers() {
        Map<String, Object> partial = new HashMap<>();
        partial.put("age_group", "adults");
        partial.put("gender", "female");
        // no weight/height/activity -> energy, protein and macros omitted;
        // demographic table nutrients still emitted
        NutritionEngine.Result r = engine.evaluate(partial);
        assertFalse(r.inputsSufficient());
        assertTrue(r.missingInputs().contains("weight_kg"));
        assertTrue(r.missingInputs().contains("height_cm"));
        assertTrue(r.missingInputs().contains("activity_level"));
        assertEquals(19, r.nutrients().size(), "only the table panel is computable");
        assertTrue(r.nutrients().stream().noneMatch(n -> n.key().equals("energy")));
        assertTrue(r.nutrients().stream().noneMatch(n -> n.key().equals("protein")));
        assertEquals(18.0, nutrient(r, "iron").value(), 0.001, "female iron still correct");
        assertTrue(r.notes().stream().anyMatch(n -> n.contains("Insufficient inputs")));
    }

    @Test
    void emptyAnswersYieldAnHonestEmptyResult() {
        NutritionEngine.Result r = engine.evaluate(Map.of());
        assertFalse(r.inputsSufficient());
        assertFalse(r.missingInputs().isEmpty());
        assertTrue(r.nutrients().isEmpty(), "nothing computable -> nothing claimed");
        assertEquals(NutritionRules.RULES_VERSION, r.ruleVersion());
        assertTrue(r.computedAtEpoch() > 0);
    }

    @Test
    void wideAgeBandsProduceWiderUncertainty() {
        Map<String, Object> child = completeAdultMale();
        child.put("age_group", "children");
        Map<String, Object> senior = completeAdultMale();
        senior.put("age_group", "seniors");
        NutritionEngine.NutrientRequirement childCalcium = nutrient(engine.evaluate(child), "calcium");
        NutritionEngine.NutrientRequirement adultCalcium = nutrient(engine.evaluate(completeAdultMale()), "calcium");
        NutritionEngine.NutrientRequirement seniorCalcium = nutrient(engine.evaluate(senior), "calcium");
        double childSpread = childCalcium.high() - childCalcium.low();
        double adultSpread = adultCalcium.high() - adultCalcium.low();
        double seniorSpread = seniorCalcium.high() - seniorCalcium.low();
        assertTrue(childSpread > adultSpread, "children band wider than adults");
        assertTrue(seniorSpread > adultSpread, "seniors band wider than adults");
        assertTrue(engine.evaluate(child).notes().stream()
                .anyMatch(n -> n.contains("Wide age band")));
    }

    @Test
    void derivedGenderMidpointWidensTheBand() {
        Map<String, Object> other = completeAdultMale();
        other.put("gender", "other");
        NutritionEngine.NutrientRequirement pot = nutrient(engine.evaluate(other), "potassium");
        assertEquals((3400 + 2600) / 2.0, pot.value(), 0.001, "midpoint of male/female cells");
        NutritionEngine.Result r = engine.evaluate(other);
        assertTrue(r.notes().stream().anyMatch(n -> n.contains("midpoint")));
        // midpoint value must carry a WIDER band than the plain adult male cell
        NutritionEngine.NutrientRequirement malePot = nutrient(engine.evaluate(completeAdultMale()), "potassium");
        assertEquals(3400.0, malePot.value(), 0.001, "adult male reference cell");
        assertTrue((pot.high() - pot.low()) > (malePot.high() - malePot.low()));
    }

    private static NutritionEngine.NutrientRequirement nutrient(NutritionEngine.Result r, String key) {
        return r.nutrients().stream()
                .filter(n -> n.key().equals(key))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing nutrient " + key
                        + " in " + r.nutrients().stream().map(NutritionEngine.NutrientRequirement::key).toList()));
    }
}
