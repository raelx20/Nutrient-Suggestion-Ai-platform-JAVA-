package com.vitaledge.nutrition;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * D-10 (M7): the deterministic, evidence-based nutrition engine.
 *
 * <p>Replaces "no nutrient requirements" with a computed, explainable panel:
 * energy from Mifflin-St Jeor BMR x WHO/FAO PAL, protein from g/kg adjusted by
 * activity and goals, carbohydrate/fat from the IOM AMDR split, and 19 table
 * reference intakes from {@link NutritionRules} with pregnancy/smoking
 * adjustments.</p>
 *
 * <p><b>Uncertainty handling</b> (the fourth D-10 gap): every value ships a
 * {@code low}/{@code high} band derived from the precision the questionnaire
 * actually supports — wide age bands widen the band, a derived gender
 * midpoint widens it further, computed values carry the BMR/PAL and
 * adjustment-granularity bands. <b>Insufficient inputs</b> degrade instead of
 * inventing numbers: whatever cannot be computed is omitted, its inputs are
 * listed in {@code missingInputs}, and {@code inputsSufficient} goes false
 * (groundwork for M9's counsellor-referral trigger).</p>
 */
public final class NutritionEngine {

    private static final double PAL_PREGNANCY_KCAL = 300.0;
    private static final double PROTEIN_BASE_G_PER_KG = 0.8;
    private static final double PROTEIN_CAP_G_PER_KG = 2.2;

    /** One nutrient line of the computed panel. */
    public record NutrientRequirement(String key, String unit, Double value, Double low,
                                      Double high, String basis, String source) {
    }

    /** The full nutrition block embedded into the health profile JSON. */
    public record Result(String ruleVersion, boolean inputsSufficient, List<String> missingInputs,
                         List<NutrientRequirement> nutrients, List<String> notes,
                         long computedAtEpoch) {

        /**
         * Snake_case map form, matching the surrounding profileData keys
         * ({@code risk_factors}, {@code counsellor_recommended},
         * {@code built_at_epoch}); nutrient entries serialize from their record
         * component names (all single-word, identical in both conventions).
         */
        public Map<String, Object> toMap() {
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("rule_version", ruleVersion);
            m.put("inputs_sufficient", inputsSufficient);
            m.put("missing_inputs", missingInputs);
            m.put("nutrients", nutrients);
            m.put("notes", notes);
            m.put("computed_at_epoch", computedAtEpoch);
            return m;
        }
    }

    /**
     * Evaluate the panel from the extracted assessment answers.
     * Never throws for missing/odd data — degrades and reports instead.
     */
    public Result evaluate(Map<String, Object> answers) {
        Double weight = doubleValue(answers.get("weight_kg"));
        Double height = doubleValue(answers.get("height_cm"));
        String ageGroup = stringValue(answers.get("age_group"));
        String gender = stringValue(answers.get("gender"));
        String activity = stringValue(answers.get("activity_level"));
        boolean pregnant = booleanValue(answers.get("pregnant_or_nursing"));
        boolean smoker = booleanValue(answers.get("smoker"));
        List<String> goals = stringList(answers.get("health_goals"));

        List<String> missing = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        List<NutrientRequirement> out = new ArrayList<>();

        boolean haveDemographics = ageGroup != null && gender != null;
        if (ageGroup == null) {
            missing.add("age_group");
        }
        if (gender == null) {
            missing.add("gender");
        }
        if (weight == null) {
            missing.add("weight_kg");
        }
        if (height == null) {
            missing.add("height_cm");
        }
        if (activity == null) {
            missing.add("activity_level");
        }

        // ---- energy (Mifflin-St Jeor x PAL) ----
        Double energy = null;
        Double energyBand = NutritionRules.BAND_ENERGY;
        if (weight != null && height != null && haveDemographics && activity != null) {
            int age = NutritionRules.representativeAge(ageGroup);
            double bmr = switch (gender.toLowerCase()) {
                case "male" -> 10 * weight + 6.25 * height - 5 * age + 5;
                case "female" -> 10 * weight + 6.25 * height - 5 * age - 161;
                default -> (2 * (10 * weight + 6.25 * height - 5 * age) - 156) / 2.0;
            };
            double pal = NutritionRules.palFactor(activity);
            energy = bmr * pal;
            if (pregnant) {
                energy += PAL_PREGNANCY_KCAL;
            }
            String basis = "Mifflin-St Jeor BMR %.0f kcal x PAL %.3f"
                    .formatted(bmr, pal) + (pregnant ? " + 300 kcal pregnancy" : "");
            out.add(new NutrientRequirement("energy", "kcal",
                    round(energy, 0), round(energy * (1 - energyBand), 0),
                    round(energy * (1 + energyBand), 0), basis,
                    "Mifflin-St Jeor equation; WHO/FAO PAL factors"));
        }

        // ---- protein (g/kg x weight, activity + goal adjusted) ----
        if (weight != null) {
            double gPerKg = proteinFactor(activity, goals);
            double protein = gPerKg * weight;
            String basis = "%.1f g/kg x %.0f kg (%s)".formatted(gPerKg, weight, describeGoals(goals));
            out.add(new NutrientRequirement("protein", "g",
                    round(protein, 1), round(protein * (1 - NutritionRules.BAND_PROTEIN), 1),
                    round(protein * (1 + NutritionRules.BAND_PROTEIN), 1), basis,
                    NutritionRules.SPECS.get(1).source()));
        }

        // ---- carbohydrate / fat (AMDR split of energy) ----
        if (energy != null) {
            double carbs = energy * 0.50 / 4;
            out.add(new NutrientRequirement("carbohydrate", "g",
                    round(carbs, 1), round(energy * 0.45 / 4, 1), round(energy * 0.65 / 4, 1),
                    "50% of energy (AMDR 45-65%)", NutritionRules.SPECS.get(2).source()));
            double fat = energy * 0.30 / 9;
            out.add(new NutrientRequirement("fat", "g",
                    round(fat, 1), round(energy * 0.20 / 9, 1), round(energy * 0.35 / 9, 1),
                    "30% of energy (AMDR 20-35%)", NutritionRules.SPECS.get(3).source()));
        }

        // ---- table reference intakes (with adjustments + bands) ----
        if (haveDemographics) {
            for (NutritionRules.NutrientSpec spec : NutritionRules.SPECS) {
                if (!spec.tableLookup()) {
                    continue;
                }
                double value = NutritionRules.referenceValue(spec.key(), ageGroup, gender);
                StringBuilder basis = new StringBuilder("reference intake for ")
                        .append(ageGroup).append("/").append(gender);
                Double override = NutritionRules.pregnancyOverride(spec.key());
                if (pregnant && override != null) {
                    value = override;
                    basis.append("; pregnancy/nursing RDA");
                }
                Double smoke = NutritionRules.smokingAddition(spec.key());
                if (smoker && smoke != null) {
                    value += smoke;
                    basis.append("; +").append(smoke.intValue()).append(" mg for smokers");
                }
                double band = NutritionRules.tableBandWidth(ageGroup, gender);
                out.add(new NutrientRequirement(spec.key(), spec.unit(),
                        round(value, 2), round(value * (1 - band), 2), round(value * (1 + band), 2),
                        basis.toString(), spec.source()));
            }
        }

        // ---- uncertainty / sufficiency notes ----
        notes.add("Reference intakes for the questionnaire's demographic bands; "
                + "estimates for guidance, not medical advice.");
        if ("children".equals(ageGroup) || "seniors".equals(ageGroup)) {
            notes.add("Wide age band (" + ageGroup + ") widens every uncertainty interval.");
        }
        if (gender != null && !("male".equalsIgnoreCase(gender) || "female".equalsIgnoreCase(gender))) {
            notes.add("Gender not male/female: midpoint of male and female reference values used.");
        }
        if (pregnant) {
            notes.add("Pregnancy/nursing adjustments applied; the questionnaire cannot "
                    + "distinguish trimester or lactation.");
        }
        if (smoker) {
            notes.add("Smoking adjustment applied (vitamin C +35 mg).");
        }
        boolean sufficient = missing.isEmpty();
        if (!sufficient) {
            notes.add("Insufficient inputs for the energy/protein estimate: "
                    + String.join(", ", missing) + " unanswered — affected values omitted.");
        }

        return new Result(NutritionRules.RULES_VERSION, sufficient,
                List.copyOf(missing), List.copyOf(out), List.copyOf(notes),
                System.currentTimeMillis() / 1000);
    }

    private double proteinFactor(String activity, List<String> goals) {
        double f = PROTEIN_BASE_G_PER_KG;
        if (activity != null) {
            f = switch (activity.toLowerCase()) {
                case "light" -> 1.0;
                case "moderate" -> 1.2;
                case "active" -> 1.4;
                case "very_active" -> 1.6;
                default -> PROTEIN_BASE_G_PER_KG; // sedentary / unknown
            };
        }
        if (goals.contains("muscle_gain")) {
            f += 0.3;
        } else if (goals.contains("weight_loss")) {
            f += 0.1;
        }
        return Math.min(f, PROTEIN_CAP_G_PER_KG);
    }

    private String describeGoals(List<String> goals) {
        return goals.isEmpty() ? "no goal adjustment" : String.join("+", goals);
    }

    // ------------------------------------------------------------------
    // extraction helpers (self-contained; the profile builder keeps its own)
    // ------------------------------------------------------------------

    private static Double doubleValue(Object v) {
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        if (v instanceof String s) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static String stringValue(Object v) {
        if (v instanceof String s) {
            return s.isBlank() ? null : s;
        }
        return v == null ? null : String.valueOf(v);
    }

    private static boolean booleanValue(Object v) {
        if (v instanceof Boolean b) {
            return b;
        }
        if (v instanceof String s) {
            return "true".equalsIgnoreCase(s) || "yes".equalsIgnoreCase(s) || "1".equals(s);
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static List<String> stringList(Object v) {
        if (v instanceof List<?> list) {
            List<String> out = new ArrayList<>();
            for (Object o : list) {
                if (o != null) {
                    out.add(String.valueOf(o));
                }
            }
            return out;
        }
        if (v instanceof String s && !s.isBlank() && !"[]".equals(s.trim())) {
            String[] parts = s.replace("[", "").replace("]", "").replace("\"", "").split(",");
            List<String> out = new ArrayList<>();
            for (String p : parts) {
                if (!p.isBlank()) {
                    out.add(p.trim());
                }
            }
            return out;
        }
        return new ArrayList<>();
    }

    private static double round(double v, int places) {
        double f = Math.pow(10, places);
        return Math.round(v * f) / f;
    }
}
