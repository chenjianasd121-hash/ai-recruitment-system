package com.example.aimatch.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.example.aimatch.pojo.entity.Job;
import com.example.aimatch.pojo.entity.Resume;
import com.example.aimatch.service.matching.v2.GraphProjectionV2Service;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.Driver;

class GraphMatchReasoningServiceTest {
    @Test
    void buildsV2EvidenceRequirementGraphWithoutFallingBackToLegacySkillFields() {
        Driver driver = mock(Driver.class);
        GraphProjectionV2Service projection = mock(GraphProjectionV2Service.class);
        when(projection.project(any())).thenThrow(new IllegalStateException("Neo4j temporarily unavailable"));
        when(driver.session()).thenThrow(new IllegalStateException("Neo4j temporarily unavailable"));

        Resume resume = new Resume();
        resume.id = 7L;
        resume.parsedName = "张三";
        resume.skillsJson = "[]";
        Job job = new Job();
        job.id = 9L;
        job.jobName = "Java后端工程师";
        job.skillsJson = "[]";

        Map<String, Object> result = Map.of(
                "runId", "run-v2-1",
                "requirementVersion", 3,
                "requirementResults", List.of(Map.of(
                        "requirementId", 101L,
                        "requirementText", "熟练使用Java",
                        "canonicalTarget", "Java",
                        "category", "SKILL",
                        "importance", "CORE",
                        "fitStatus", "SATISFIED",
                        "evidences", List.of(Map.of(
                                "evidenceId", 201L,
                                "evidenceType", "PROJECT",
                                "title", "订单系统项目",
                                "sourceText", "使用Java完成订单服务开发",
                                "sourceStatus", "RESUME_EXPLICIT",
                                "relationType", "EXACT",
                                "relationCoefficient", 1.0,
                                "confidence", 0.96
                        ))
                ))
        );

        GraphMatchReasoningService.GraphMatchReasoning reasoning =
                new GraphMatchReasoningService(driver, projection).buildDetailReasoning(result, resume, job);

        assertEquals(1, reasoning.pathEvidences().size());
        assertTrue(String.valueOf(reasoning.pathEvidences().get(0).get("snippet")).contains("订单系统项目"));
        assertEquals("V2_MATCH_RESULT", reasoning.scoreFactors().get("projectionSource"));
        assertEquals("MATCH_PATH_V2", reasoning.matchPathGraph().get("graphType"));

        List<Map<String, Object>> nodes = maps(reasoning.matchPathGraph().get("nodes"));
        List<Map<String, Object>> links = maps(reasoning.matchPathGraph().get("links"));
        assertEquals(List.of("RESUME", "JOB", "EVIDENCE", "REQUIREMENT"),
                nodes.stream().map(node -> String.valueOf(node.get("category"))).toList());
        assertEquals(List.of("HAS_EVIDENCE", "SUPPORTS", "HAS_REQUIREMENT"),
                links.stream().map(link -> String.valueOf(link.get("type"))).toList());
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> maps(Object value) {
        return (List<Map<String, Object>>) value;
    }
}
