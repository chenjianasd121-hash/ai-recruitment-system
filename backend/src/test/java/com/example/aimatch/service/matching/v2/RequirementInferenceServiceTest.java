package com.example.aimatch.service.matching.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.example.aimatch.pojo.entity.JobRequirement;
import com.example.aimatch.pojo.entity.ResumeEvidence;
import com.example.aimatch.service.AiParseClient;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RequirementInferenceServiceTest {
    @Test
    void keepsInferenceBoundToReturnedSourceEvidence() throws IOException {
        AiParseClient ai = mock(AiParseClient.class);
        when(ai.inferRequirementEvidence(any())).thenReturn(Map.of(
                "supported", true,
                "relationType", "STRONG_IMPLICATION",
                "confidence", 0.8,
                "sourceEvidenceIds", List.of(11),
                "explanation", "TTL和热点数据治理有限支持缓存能力",
                "modelVersion", "qwen-test",
                "promptVersion", "inference-test"));
        RequirementInferenceService service = new RequirementInferenceService(ai);

        RequirementInferenceService.InferenceResult result = service.infer(requirement("NORMAL"), List.of(evidence())).orElseThrow();

        assertEquals(List.of(11L), result.basisEvidence().stream().map(item -> item.evidenceId).toList());
        assertEquals("STRONG_IMPLICATION", result.relationType());
        assertEquals(0.7, result.relationCoefficient(), 0.001);
        assertEquals(0.8, result.confidence(), 0.001);
    }

    @Test
    void neverCallsAiForHardRequirement() {
        AiParseClient ai = mock(AiParseClient.class);
        RequirementInferenceService service = new RequirementInferenceService(ai);

        assertTrue(service.infer(requirement("HARD"), List.of(evidence())).isEmpty());
        verifyNoInteractions(ai);
    }

    private static JobRequirement requirement(String importance) {
        JobRequirement requirement = new JobRequirement();
        requirement.requirementId = 21L;
        requirement.requirementText = "具备Redis缓存能力";
        requirement.canonicalTarget = "Redis";
        requirement.category = "SKILL";
        requirement.importance = importance;
        requirement.allowAiInference = 1;
        return requirement;
    }

    private static ResumeEvidence evidence() {
        ResumeEvidence evidence = new ResumeEvidence();
        evidence.evidenceId = 11L;
        evidence.evidenceType = "PROJECT";
        evidence.title = "订单热点治理";
        evidence.description = "使用TTL和热点键治理降低数据库压力";
        evidence.sourceText = evidence.description;
        evidence.sourceStatus = "RESUME_EXPLICIT";
        evidence.aiConfidence = 0.9;
        return evidence;
    }
}
