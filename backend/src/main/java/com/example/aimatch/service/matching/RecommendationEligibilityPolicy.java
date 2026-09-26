package com.example.aimatch.service.matching;

import java.util.Locale;
import java.util.Map;

public final class RecommendationEligibilityPolicy {
    private RecommendationEligibilityPolicy() {
    }

    public static boolean isEligible(Map<String, Object> record) {
        return !"FAIL".equals(status(record));
    }

    public static boolean requiresReview(Map<String, Object> record) {
        return "REVIEW".equals(status(record));
    }

    public static boolean isDiagnosticOnly(Map<String, Object> record) {
        if (record == null) return false;
        Object diagnosticOnly = record.get("diagnosticOnly");
        return "FAIL".equals(status(record)) || Boolean.TRUE.equals(diagnosticOnly)
                || "true".equalsIgnoreCase(String.valueOf(diagnosticOnly));
    }

    public static int sortRank(Map<String, Object> record) {
        String tier = tier(record);
        if (!tier.isBlank()) {
            return switch (tier) {
                case "ELIGIBLE" -> 0;
                case "CORE_GAP" -> 1;
                case "HARD_REVIEW" -> 2;
                case "HARD_FAIL" -> 3;
                default -> 1;
            };
        }
        return switch (status(record)) {
            case "PASS" -> 0;
            case "LEGACY" -> 1;
            case "REVIEW" -> 2;
            case "FAIL" -> 3;
            default -> 1;
        };
    }

    private static String status(Map<String, Object> record) {
        Object value = record == null ? null : record.get("eligibilityStatus");
        return value == null ? "LEGACY" : String.valueOf(value).trim().toUpperCase(Locale.ROOT);
    }

    private static String tier(Map<String, Object> record) {
        Object value = record == null ? null : record.get("recommendationTier");
        return value == null ? "" : String.valueOf(value).trim().toUpperCase(Locale.ROOT);
    }
}
