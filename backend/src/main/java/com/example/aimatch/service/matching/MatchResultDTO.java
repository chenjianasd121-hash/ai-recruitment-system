package com.example.aimatch.service.matching;

import java.util.Map;

public record MatchResultDTO(
        String runId,
        String engineVersion,
        Integer weightVersion,
        double score,
        String eligibilityStatus,
        Map<String, Object> payload) {
}
