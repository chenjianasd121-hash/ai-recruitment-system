package com.example.aimatch.service.matching.v2;

import com.example.aimatch.service.match.SkillNormalizer;
import java.util.LinkedHashMap;
import java.util.Map;

public record FormulaProfile(
        String code,
        String name,
        String description,
        Map<String, Integer> evidenceQualityWeights,
        Map<String, Integer> sourceCaps,
        Map<String, Double> relationCoefficients,
        Map<String, Double> directedRelationOverrides,
        Map<String, Integer> recommendedDimensionWeights,
        boolean practiceSourceCapEnabled,
        boolean practiceEvidenceStackingEnabled
) {
    public FormulaProfile {
        code = text(code, "GENERAL").toUpperCase();
        name = text(name, code);
        description = text(description, "");
        evidenceQualityWeights = immutableIntMap(evidenceQualityWeights);
        sourceCaps = immutableIntMap(sourceCaps);
        relationCoefficients = immutableDoubleMap(relationCoefficients);
        directedRelationOverrides = immutableDoubleMap(directedRelationOverrides);
        recommendedDimensionWeights = immutableIntMap(recommendedDimensionWeights);
    }

    public int evidenceWeight(String key) {
        return evidenceQualityWeights.getOrDefault(key, 0);
    }

    public int sourceCap(String evidenceType, String sourceStatus, int inferredMax) {
        if ("AI_INFERRED".equals(sourceStatus)) return Math.min(inferredMax, sourceCaps.getOrDefault("AI_INFERRED", inferredMax));
        String normalized = switch (text(evidenceType, "DEFAULT").toUpperCase()) {
            case "SKILL_CLAIM" -> "SKILL_CLAIM";
            case "COURSE" -> "COURSE";
            case "PROJECT", "COMPETITION", "PORTFOLIO" -> "PROJECT";
            case "INTERNSHIP", "WORK" -> "WORK";
            case "ASSESSMENT" -> "ASSESSMENT";
            default -> "DEFAULT";
        };
        return sourceCaps.getOrDefault(normalized, sourceCaps.getOrDefault("DEFAULT", 80));
    }

    public double relationCoefficient(String relationType, double fallback) {
        return relationCoefficients.getOrDefault(text(relationType, "NONE").toUpperCase(), fallback);
    }

    public Double directedCoefficient(String requiredSkill, String candidateSkill) {
        return directedRelationOverrides.get(relationKey(requiredSkill, candidateSkill));
    }

    public int recommendedDimensionWeight(String category) {
        return recommendedDimensionWeights.getOrDefault(category, 0);
    }

    public static String relationKey(String requiredSkill, String candidateSkill) {
        return SkillNormalizer.normalizeKey(requiredSkill) + "<-" + SkillNormalizer.normalizeKey(candidateSkill);
    }

    private static Map<String, Integer> immutableIntMap(Map<String, Integer> source) {
        return Map.copyOf(source == null ? Map.of() : new LinkedHashMap<>(source));
    }

    private static Map<String, Double> immutableDoubleMap(Map<String, Double> source) {
        return Map.copyOf(source == null ? Map.of() : new LinkedHashMap<>(source));
    }

    private static String text(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
