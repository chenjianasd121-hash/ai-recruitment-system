package com.example.aimatch.service.matching.v2;

import com.example.aimatch.pojo.entity.JobRequirement;
import com.example.aimatch.pojo.entity.ResumeEvidence;
import com.example.aimatch.service.AiParseClient;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class RequirementInferenceService {
    private static final Logger log = LoggerFactory.getLogger(RequirementInferenceService.class);
    private final AiParseClient ai;

    public RequirementInferenceService(AiParseClient ai) {
        this.ai = ai;
    }

    public Optional<InferenceResult> infer(JobRequirement requirement, List<ResumeEvidence> evidences) {
        try {
            return inferNow(requirement, evidences);
        } catch (IOException | RuntimeException ex) {
            log.warn("V2 requirement inference unavailable, requirementId={}, message={}",
                    requirement == null ? null : requirement.requirementId, ex.getMessage());
            return Optional.empty();
        }
    }

    public Optional<InferenceResult> inferNow(JobRequirement requirement, List<ResumeEvidence> evidences) throws IOException {
        if (requirement == null || "HARD".equals(requirement.importance) || value(requirement.allowAiInference) == 0) {
            return Optional.empty();
        }
        if (!List.of("SKILL", "PRACTICE", "QUALIFICATION").contains(requirement.category)) return Optional.empty();
        List<ResumeEvidence> candidates = evidences.stream()
                .filter(evidence -> evidence.evidenceId != null)
                .filter(evidence -> !"AI_INFERRED".equals(evidence.sourceStatus) && !"MISSING".equals(evidence.sourceStatus))
                .limit(30)
                .toList();
        if (candidates.isEmpty()) return Optional.empty();

        Map<String, Object> context = new LinkedHashMap<>();
        context.put("requirementText", text(requirement.requirementText));
        context.put("canonicalTarget", text(requirement.canonicalTarget));
        context.put("category", text(requirement.category));
        context.put("requiredEvidenceType", text(requirement.requiredEvidenceType));
        context.put("evidences", candidates.stream().map(RequirementInferenceService::evidenceMap).toList());
        Map<String, Object> response = ai.inferRequirementEvidence(context);
        if (!bool(response.get("supported"))) return Optional.empty();
        List<Long> ids = longList(response.get("sourceEvidenceIds"));
        List<ResumeEvidence> basis = candidates.stream().filter(item -> ids.contains(item.evidenceId)).limit(3).toList();
        if (basis.isEmpty()) return Optional.empty();
        String relationType = normalizedRelation(response.get("relationType"));
        double confidence = clamp(decimal(response.get("confidence")), 0, 1);
        if ("NONE".equals(relationType) || confidence < 0.35) return Optional.empty();
        return Optional.of(new InferenceResult(basis, relationType, relationCoefficient(relationType), confidence,
                text(response.get("explanation")), text(response.get("modelVersion")), text(response.get("promptVersion"))));
    }

    private static Map<String, Object> evidenceMap(ResumeEvidence evidence) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("evidenceId", evidence.evidenceId);
        result.put("evidenceType", text(evidence.evidenceType));
        result.put("title", text(evidence.title));
        result.put("description", text(evidence.description));
        result.put("sourceText", text(evidence.sourceText));
        result.put("sourceStatus", text(evidence.sourceStatus));
        result.put("confidence", evidence.aiConfidence == null ? 0 : evidence.aiConfidence);
        return result;
    }

    private static List<Long> longList(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        List<Long> result = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Number number) result.add(number.longValue());
            else try {
                result.add(Long.parseLong(String.valueOf(item)));
            } catch (NumberFormatException ignored) {
                // Ignore malformed IDs returned by the model.
            }
        }
        return result;
    }

    private static String normalizedRelation(Object value) {
        String relation = text(value).toUpperCase(Locale.ROOT);
        return List.of("STRONG_IMPLICATION", "RELATED_CONTEXT", "WEAK_SIGNAL").contains(relation) ? relation : "NONE";
    }

    private static double relationCoefficient(String relation) {
        return switch (relation) {
            case "STRONG_IMPLICATION" -> 0.7;
            case "RELATED_CONTEXT" -> 0.5;
            case "WEAK_SIGNAL" -> 0.3;
            default -> 0;
        };
    }

    private static boolean bool(Object value) {
        if (value instanceof Boolean bool) return bool;
        return value != null && Boolean.parseBoolean(String.valueOf(value));
    }

    private static double decimal(Object value) {
        if (value instanceof Number number) return number.doubleValue();
        try {
            return value == null ? 0 : Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static int value(Integer value) {
        return value == null ? 0 : value;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    public record InferenceResult(List<ResumeEvidence> basisEvidence, String relationType, double relationCoefficient,
                                  double confidence, String explanation, String modelVersion, String promptVersion) {
    }
}
