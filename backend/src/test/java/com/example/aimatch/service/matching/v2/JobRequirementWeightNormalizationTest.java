package com.example.aimatch.service.matching.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.aimatch.pojo.entity.JobRequirement;
import java.util.List;
import org.junit.jupiter.api.Test;

class JobRequirementWeightNormalizationTest {
    @Test
    void zeroWeightScoringRequirementsReceiveMinimumWeight() {
        List<JobRequirement> rows = List.of(
                requirement("SKILL", "CORE", 0),
                requirement("SKILL", "CORE", 0),
                requirement("SKILL", "NORMAL", 0),
                requirement("SKILL", "CORE", 40),
                requirement("SKILL", "CORE", 30),
                requirement("SKILL", "NORMAL", 30),
                requirement("SKILL", "HARD", 25),
                requirement("SKILL", "BONUS", 25));

        JobV2ConfigurationService.normalizeLocalWeights(rows);

        List<JobRequirement> scoring = rows.stream()
                .filter(row -> !"HARD".equals(row.importance) && !"BONUS".equals(row.importance)).toList();
        assertEquals(100, scoring.stream().mapToInt(row -> row.localWeight).sum());
        assertTrue(scoring.stream().allMatch(row -> row.localWeight >= 1));
        assertEquals(0, rows.get(6).localWeight);
        assertEquals(100, rows.get(7).localWeight);
    }

    @Test
    void alreadyValidWeightsRemainUnchanged() {
        List<JobRequirement> rows = List.of(
                requirement("SKILL", "CORE", 1),
                requirement("SKILL", "NORMAL", 1),
                requirement("SKILL", "NORMAL", 98));

        JobV2ConfigurationService.normalizeLocalWeights(rows);

        assertEquals(List.of(1, 1, 98), rows.stream().map(row -> row.localWeight).toList());
    }

    private static JobRequirement requirement(String category, String importance, int weight) {
        JobRequirement row = new JobRequirement();
        row.category = category;
        row.importance = importance;
        row.localWeight = weight;
        return row;
    }
}
