package com.vitaledge.nutrition;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * D-10 (M7): the evidence-based reference dataset and rule constants for the
 * nutrition engine — an IN-CODE versioned ruleset (owner decision 2026-10-27:
 * hybrid; a DB-seeded table + admin CRUD is deferred to the milestone that owns
 * rule administration, journey step 12).
 *
 * <p>Reference values are the published dietary reference intakes (DRIs):
 * IOM DRI tables as published by the NIH Office of Dietary Supplements (ODS)
 * fact sheets, and WHO/FAO guidance where IOM has no value (sodium, fiber
 * split). Each nutrient carries its source so every computed profile can cite
 * where its numbers came from.</p>
 *
 * <p>The seed questionnaire only asks for {@code age_group} bands
 * (children/adults/seniors) — not exact age — so the tables use one
 * representative cell per band and the engine widens the uncertainty band for
 * the wide children/seniors bands (that band width IS the uncertainty the
 * questionnaire can support).</p>
 *
 * <p>{@link #RULES_VERSION} is stamped into every computed profile so a
 * historical profile always states which ruleset produced it.</p>
 */
public final class NutritionRules {

    /** Stamped into every computed profile (D-10 rule versioning). */
    public static final String RULES_VERSION = "m7-v1";

    private NutritionRules() {
    }

    /**
     * One nutrient the engine can emit: key (profile JSON key), unit, evidence
     * source, and whether its value comes from the reference TABLE (true) or is
     * computed from energy/body metrics (false).
     */
    public record NutrientSpec(String key, String unit, String source, boolean tableLookup) {
    }

    /** Male/female reference cell for one (nutrient, age group). */
    public record GenderRow(double male, double female) {
    }

    /**
     * All 23 nutrients of the broad panel (owner decision: ~20+, not macros-only):
     * 4 computed (energy, protein, carbs, fat) + 19 table lookups.
     * Order defines the emission order in every profile.
     */
    public static final List<NutrientSpec> SPECS = List.of(
            // --- computed ---
            new NutrientSpec("energy", "kcal",
                    "Mifflin-St Jeor BMR x PAL (WHO/FAO activity factors)", false),
            new NutrientSpec("protein", "g",
                    "IOM RDA 0.8 g/kg baseline, activity/goal-adjusted (ISSN ranges)", false),
            new NutrientSpec("carbohydrate", "g",
                    "IOM AMDR 45-65% of energy", false),
            new NutrientSpec("fat", "g",
                    "IOM AMDR 20-35% of energy", false),
            // --- table lookups ---
            new NutrientSpec("fiber", "g", "IOM adequate intake (WHO 25-30 g/day)", true),
            new NutrientSpec("sodium", "mg", "IOM adequate intake; keep below 2300 mg max", true),
            new NutrientSpec("calcium", "mg", "IOM DRI / NIH ODS calcium fact sheet", true),
            new NutrientSpec("iron", "mg", "IOM DRI / NIH ODS iron fact sheet", true),
            new NutrientSpec("zinc", "mg", "IOM DRI / NIH ODS zinc fact sheet", true),
            new NutrientSpec("magnesium", "mg", "IOM DRI / NIH ODS magnesium fact sheet", true),
            new NutrientSpec("potassium", "mg", "IOM adequate intake / NIH ODS", true),
            new NutrientSpec("vitamin_a", "mcg RAE", "IOM DRI / NIH ODS vitamin A fact sheet", true),
            new NutrientSpec("thiamin", "mg", "IOM DRI / NIH ODS vitamin B1 fact sheet", true),
            new NutrientSpec("riboflavin", "mg", "IOM DRI / NIH ODS vitamin B2 fact sheet", true),
            new NutrientSpec("niacin", "mg NE", "IOM DRI / NIH ODS vitamin B3 fact sheet", true),
            new NutrientSpec("vitamin_b6", "mg", "IOM DRI / NIH ODS vitamin B6 fact sheet", true),
            new NutrientSpec("vitamin_b12", "mcg", "IOM DRI / NIH ODS vitamin B12 fact sheet", true),
            new NutrientSpec("vitamin_c", "mg", "IOM DRI / NIH ODS vitamin C fact sheet", true),
            new NutrientSpec("vitamin_d", "mcg", "IOM DRI / NIH ODS vitamin D fact sheet", true),
            new NutrientSpec("vitamin_e", "mg", "IOM DRI / NIH ODS vitamin E fact sheet", true),
            new NutrientSpec("folate", "mcg DFE", "IOM DRI / NIH ODS folate fact sheet", true),
            new NutrientSpec("phosphorus", "mg", "IOM DRI / NIH ODS phosphorus fact sheet", true),
            new NutrientSpec("selenium", "mcg", "IOM DRI / NIH ODS selenium fact sheet", true));

    // ------------------------------------------------------------------
    // Reference tables: nutrient -> ageGroup -> (male, female) cell.
    // Values are standard published DRIs for the representative population of
    // each band (children ~9-13, adults 19-50, seniors 51-71+).
    // ------------------------------------------------------------------

    private static final Map<String, Map<String, GenderRow>> TABLE = new LinkedHashMap<>();

    private static void row(String nutrient, GenderRow children, GenderRow adults, GenderRow seniors) {
        TABLE.put(nutrient, Map.of("children", children, "adults", adults, "seniors", seniors));
    }

    static {
        row("fiber", new GenderRow(25, 22), new GenderRow(38, 25), new GenderRow(30, 21));
        row("sodium", new GenderRow(1200, 1200), new GenderRow(1500, 1500), new GenderRow(1300, 1300));
        row("calcium", new GenderRow(1000, 1000), new GenderRow(1000, 1000), new GenderRow(1200, 1200));
        row("iron", new GenderRow(8, 8), new GenderRow(8, 18), new GenderRow(8, 8));
        row("zinc", new GenderRow(8, 8), new GenderRow(11, 8), new GenderRow(11, 8));
        row("magnesium", new GenderRow(240, 240), new GenderRow(420, 320), new GenderRow(420, 320));
        row("potassium", new GenderRow(2500, 2500), new GenderRow(3400, 2600), new GenderRow(3400, 2600));
        row("vitamin_a", new GenderRow(600, 600), new GenderRow(900, 700), new GenderRow(900, 700));
        row("thiamin", new GenderRow(0.9, 0.9), new GenderRow(1.2, 1.1), new GenderRow(1.2, 1.1));
        row("riboflavin", new GenderRow(0.9, 0.9), new GenderRow(1.3, 1.1), new GenderRow(1.3, 1.1));
        row("niacin", new GenderRow(12, 12), new GenderRow(16, 14), new GenderRow(16, 14));
        row("vitamin_b6", new GenderRow(1.0, 1.0), new GenderRow(1.3, 1.3), new GenderRow(1.7, 1.7));
        row("vitamin_b12", new GenderRow(1.8, 1.8), new GenderRow(2.4, 2.4), new GenderRow(2.4, 2.4));
        row("vitamin_c", new GenderRow(45, 45), new GenderRow(90, 75), new GenderRow(90, 75));
        row("vitamin_d", new GenderRow(15, 15), new GenderRow(15, 15), new GenderRow(20, 20));
        row("vitamin_e", new GenderRow(11, 11), new GenderRow(15, 15), new GenderRow(15, 15));
        row("folate", new GenderRow(300, 300), new GenderRow(400, 400), new GenderRow(400, 400));
        row("phosphorus", new GenderRow(1250, 1250), new GenderRow(700, 700), new GenderRow(700, 700));
        row("selenium", new GenderRow(40, 40), new GenderRow(55, 55), new GenderRow(55, 55));
    }

    /** Pregnancy/nursing overrides (the questionnaire cannot tell them apart). */
    private static final Map<String, Double> PREGNANCY_OVERRIDES = Map.of(
            "iron", 27.0,
            "folate", 600.0);

    /** Additive adjustment for current smokers (NIH ODS: smokers +35 mg vitamin C). */
    private static final Map<String, Double> SMOKING_ADDITIONS = Map.of(
            "vitamin_c", 35.0);

    // Uncertainty: fractional band half-width around the point value.
    static final double BAND_ADULTS = 0.15;   // representative cells within a band
    static final double BAND_WIDE_BAND = 0.30; // children/seniors: much wider age span
    static final double BAND_GENDER_DERIVED = 0.05; // "other" = midpoint of male/female
    static final double BAND_ENERGY = 0.15;   // BMR equation error + PAL granularity
    static final double BAND_PROTEIN = 0.20;  // activity/goal adjustment granularity

    /** Representative age used by Mifflin-St Jeor for each questionnaire band. */
    public static int representativeAge(String ageGroup) {
        return switch (ageGroup) {
            case "children" -> 10;
            case "adults" -> 40;
            case "seniors" -> 65;
            default -> throw new IllegalArgumentException("Unknown age group: " + ageGroup);
        };
    }

    /** WHO/FAO physical activity level for the questionnaire's activity bands. */
    public static double palFactor(String activityLevel) {
        if (activityLevel == null) {
            throw new IllegalArgumentException("activity level is required for energy estimation");
        }
        return switch (activityLevel.toLowerCase()) {
            case "sedentary" -> 1.2;
            case "light" -> 1.375;
            case "moderate" -> 1.55;
            case "active" -> 1.725;
            case "very_active" -> 1.9;
            default -> throw new IllegalArgumentException("Unknown activity level: " + activityLevel);
        };
    }

    /**
     * Reference value for a table nutrient. Gender {@code "other"} (and any
     * non male/female value) resolves to the midpoint of the male and female
     * cells — reported with an extra uncertainty band by the engine.
     */
    public static double referenceValue(String nutrient, String ageGroup, String gender) {
        Map<String, GenderRow> byAge = TABLE.get(nutrient);
        if (byAge == null) {
            throw new IllegalArgumentException("Unknown table nutrient: " + nutrient);
        }
        GenderRow r = byAge.get(ageGroup);
        if (r == null) {
            throw new IllegalArgumentException("Unknown age group '" + ageGroup + "' for " + nutrient);
        }
        if (gender == null) {
            throw new IllegalArgumentException("gender is required for " + nutrient);
        }
        return switch (gender.toLowerCase()) {
            case "male" -> r.male();
            case "female" -> r.female();
            default -> (r.male() + r.female()) / 2.0;
        };
    }

    /** Pregnancy/nursing override value, or {@code null} when none applies. */
    public static Double pregnancyOverride(String nutrient) {
        return PREGNANCY_OVERRIDES.get(nutrient);
    }

    /** Additive smoking adjustment, or {@code null} when none applies. */
    public static Double smokingAddition(String nutrient) {
        return SMOKING_ADDITIONS.get(nutrient);
    }

    /** Fractional band half-width for a table nutrient given the answer bands. */
    public static double tableBandWidth(String ageGroup, String gender) {
        double width = ("children".equals(ageGroup) || "seniors".equals(ageGroup))
                ? BAND_WIDE_BAND : BAND_ADULTS;
        if (gender == null || !("male".equalsIgnoreCase(gender) || "female".equalsIgnoreCase(gender))) {
            width += BAND_GENDER_DERIVED;
        }
        return width;
    }

    /** True when every table nutrient has all three age-group cells. */
    public static boolean tableComplete() {
        for (NutrientSpec s : SPECS) {
            if (!s.tableLookup()) {
                continue;
            }
            Map<String, GenderRow> byAge = TABLE.get(s.key());
            if (byAge == null
                    || !byAge.containsKey("children")
                    || !byAge.containsKey("adults")
                    || !byAge.containsKey("seniors")) {
                return false;
            }
        }
        return true;
    }
}
