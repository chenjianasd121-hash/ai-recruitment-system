package com.example.aimatch.service.matching;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;

class RecommendationEligibilityPolicyTest {
    @Test
    void failIsExcludedFromNormalRecommendation() {
        assertFalse(RecommendationEligibilityPolicy.isEligible(Map.of("eligibilityStatus", "FAIL")));
        assertTrue(RecommendationEligibilityPolicy.isEligible(Map.of("eligibilityStatus", "PASS")));
        assertTrue(RecommendationEligibilityPolicy.isEligible(Map.of("eligibilityStatus", "REVIEW")));
    }

    @Test
    void failedResultIsRetainedForDiagnosticPresentation() {
        assertTrue(RecommendationEligibilityPolicy.isDiagnosticOnly(Map.of("eligibilityStatus", "FAIL")));
        assertTrue(RecommendationEligibilityPolicy.isDiagnosticOnly(Map.of(
                "eligibilityStatus", "REVIEW", "diagnosticOnly", true)));
        assertFalse(RecommendationEligibilityPolicy.isDiagnosticOnly(Map.of("eligibilityStatus", "PASS")));
    }

    @Test
    void reviewIsKeptButSortedBehindPass() {
        Map<String, Object> pass = Map.of("eligibilityStatus", "PASS");
        Map<String, Object> review = Map.of("eligibilityStatus", "REVIEW");

        assertTrue(RecommendationEligibilityPolicy.requiresReview(review));
        assertEquals(-1, Integer.signum(Integer.compare(
                RecommendationEligibilityPolicy.sortRank(pass),
                RecommendationEligibilityPolicy.sortRank(review))));
    }

    @Test
    void v2RecommendationTierIsSortedBeforeScore() {
        Map<String, Object> eligible = Map.of("eligibilityStatus", "PASS", "recommendationTier", "ELIGIBLE");
        Map<String, Object> coreGap = Map.of("eligibilityStatus", "PASS", "recommendationTier", "CORE_GAP");

        assertTrue(RecommendationEligibilityPolicy.sortRank(eligible)
                < RecommendationEligibilityPolicy.sortRank(coreGap));
    }
}
