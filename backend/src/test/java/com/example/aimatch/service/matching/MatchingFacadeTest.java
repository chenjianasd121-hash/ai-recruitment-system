package com.example.aimatch.service.matching;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.aimatch.common.AppException;
import com.example.aimatch.pojo.entity.Job;
import com.example.aimatch.pojo.entity.Resume;
import com.example.aimatch.service.matching.v2.MatchingEngineV2;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MatchingFacadeTest {
    @Test
    void rejectsPairsWhoseV2DataIsNotReady() {
        MatchingEngineV2 engine = mock(MatchingEngineV2.class);
        when(engine.readiness(1L, 2L)).thenReturn(new MatchingEngineV2.Readiness(
                false,
                false,
                List.of("简历尚未生成V2证据", "岗位尚未确认V2要求和权重")));

        AppException exception = assertThrows(AppException.class,
                () -> new MatchingFacade(engine).match(resume(), job()));

        assertEquals(409, exception.getCode());
        assertTrue(exception.getMessage().contains("简历尚未生成V2证据"));
        verify(engine).readiness(1L, 2L);
    }

    @Test
    void returnsOnlyV2ResultAndAdaptsEvidenceForRecommendationPages() {
        MatchingEngineV2 engine = mock(MatchingEngineV2.class);
        when(engine.readiness(1L, 2L)).thenReturn(new MatchingEngineV2.Readiness(true, true, List.of()));
        when(engine.run(1L, 2L)).thenReturn(Map.of(
                "runId", "v2-ready",
                "weightVersion", 3,
                "finalScore", 86.0,
                "eligibilityStatus", "REVIEW",
                "requirementResults", List.of(
                        Map.of(
                                "category", "SKILL",
                                "fitStatus", "SATISFIED",
                                "requirementText", "Java",
                                "localWeight", 70,
                                "evidences", List.of(Map.of(
                                        "title", "订单系统",
                                        "sourceText", "使用Java开发订单服务"))),
                        Map.of(
                                "category", "CITY",
                                "fitStatus", "REVIEW",
                                "requirementText", "广州到岗",
                                "gapDescription", "需要确认到岗意愿",
                                "evidences", List.of()))));

        MatchResultDTO result = new MatchingFacade(engine).match(resume(), job());

        assertEquals("V2", result.engineVersion());
        assertEquals(86.0, result.score(), 0.01);
        assertEquals("REVIEW", result.eligibilityStatus());
        assertEquals(true, result.payload().get("v2Ready"));
        assertEquals(List.of("Java"), result.payload().get("matchedSkills"));
        assertEquals(1, ((List<?>) result.payload().get("pathEvidences")).size());
        verify(engine).run(1L, 2L);
    }

    private static Resume resume() {
        Resume resume = new Resume();
        resume.id = 1L;
        return resume;
    }

    private static Job job() {
        Job job = new Job();
        job.id = 2L;
        return job;
    }
}
