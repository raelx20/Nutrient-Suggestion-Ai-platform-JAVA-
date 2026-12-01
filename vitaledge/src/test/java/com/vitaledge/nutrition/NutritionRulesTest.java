package com.vitaledge.nutrition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * D-10 regression: the nutrition engine's reference data must be complete,
 * citable and versioned — the absence of exactly this (no nutrient requirements,
 * no reference data, no rule versioning) is what D-10 records as missing.
 */
class NutritionRulesTest {

    @Test
    void rulesetIsVersioned() {
        assertFalse(NutritionRules.RULES_VERSION.isBlank(), "D-10: profiles must state their ruleset version");
    }

    @Test
    void broadPanelHas23NutrientsWithUnitsAndSources() {
        assertTrue(NutritionRules.SPECS.size() >= 20,
                "owner chose the broad set (~20+), got " + NutritionRules.SPECS.size());
        Set<String> keys = new HashSet<>();
        for (NutritionRules.NutrientSpec s : NutritionRules.SPECS) {
            assertFalse(s.key().isBlank(), "nutrient key must not be blank");
            assertFalse(s.unit().isBlank(), s.key() + " needs a unit");
            assertFalse(s.source().isBlank(), s.key() + " must cite its evidence source");
            assertTrue(keys.add(s.key()), "duplicate nutrient key " + s.key());
        }
        // the four computed cornerstones must be present alongside the table panel
        for (String core : new String[]{"energy", "protein", "carbohydrate", "fat"}) {
            assertTrue(keys.contains(core), "missing computed nutrient " + core);
        }
    }

    @Test
    void everyTableNutrientCoversEveryAgeGroup() {
        assertTrue(NutritionRules.tableComplete(),
                "each table nutrient needs children/adults/seniors cells");
    }

    @Test
    void referenceValuesResolvePerGenderAndBand() {
        // adult female iron is 18 mg (premenopausal RDA), adult male 8 mg
        assertEquals(18.0, NutritionRules.referenceValue("iron", "adults", "female"));
        assertEquals(8.0, NutritionRules.referenceValue("iron", "adults", "male"));
        // seniors return to 8 mg for both (postmenopausal band)
        assertEquals(8.0, NutritionRules.referenceValue("iron", "seniors", "female"));
    }

    @Test
    void otherGenderIsTheMidpointOfMaleAndFemale() {
        double male = NutritionRules.referenceValue("potassium", "adults", "male");
        double female = NutritionRules.referenceValue("potassium", "adults", "female");
        assertEquals((male + female) / 2.0,
                NutritionRules.referenceValue("potassium", "adults", "other"), 1e-9);
    }

    @Test
    void unknownDimensionsFailFast() {
        assertThrows(IllegalArgumentException.class,
                () -> NutritionRules.referenceValue("not_a_nutrient", "adults", "male"));
        assertThrows(IllegalArgumentException.class,
                () -> NutritionRules.referenceValue("iron", "teenagers", "male"));
        assertThrows(IllegalArgumentException.class,
                () -> NutritionRules.representativeAge("fetus"));
        assertThrows(IllegalArgumentException.class,
                () -> NutritionRules.palFactor("couch_potato"));
        assertThrows(IllegalArgumentException.class,
                () -> NutritionRules.palFactor(null));
    }

    @Test
    void palFactorsMatchWhoBands() {
        assertEquals(1.2, NutritionRules.palFactor("sedentary"));
        assertEquals(1.55, NutritionRules.palFactor("moderate"));
        assertEquals(1.9, NutritionRules.palFactor("very_active"));
    }

    @Test
    void adjustmentRulesExistForPregnancyAndSmoking() {
        assertEquals(27.0, NutritionRules.pregnancyOverride("iron"), "pregnancy iron RDA");
        assertEquals(600.0, NutritionRules.pregnancyOverride("folate"), "pregnancy folate RDA");
        assertNull(NutritionRules.pregnancyOverride("calcium"), "no calcium override");
        assertEquals(35.0, NutritionRules.smokingAddition("vitamin_c"), "smokers +35 mg vitamin C");
        assertNull(NutritionRules.smokingAddition("calcium"));
    }

    @Test
    void uncertaintyBandsReflectBandWidthAndDerivedGender() {
        double adultMale = NutritionRules.tableBandWidth("adults", "male");
        double childMale = NutritionRules.tableBandWidth("children", "male");
        double seniorMale = NutritionRules.tableBandWidth("seniors", "male");
        double adultOther = NutritionRules.tableBandWidth("adults", "other");
        assertTrue(childMale > adultMale, "children band must be wider than the adult band");
        assertTrue(seniorMale > adultMale, "seniors band must be wider than the adult band");
        assertTrue(adultOther > adultMale, "derived gender must add uncertainty");
        assertTrue(adultMale > 0, "bands must be positive");
    }

    @Test
    void specAndTableKeysAgree() {
        // every tableLookup spec resolves; computed specs are NOT in the table
        for (NutritionRules.NutrientSpec s : NutritionRules.SPECS) {
            if (s.tableLookup()) {
                assertNotNull(NutritionRules.referenceValue(s.key(), "adults", "male"),
                        s.key() + " must be table-backed");
            } else {
                assertThrows(IllegalArgumentException.class,
                        () -> NutritionRules.referenceValue(s.key(), "adults", "male"),
                        s.key() + " is computed, not table-backed");
            }
        }
    }
}
