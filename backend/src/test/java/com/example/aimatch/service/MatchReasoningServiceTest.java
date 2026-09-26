package com.example.aimatch.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.aimatch.pojo.entity.Job;
import com.example.aimatch.pojo.entity.Resume;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MatchReasoningServiceTest {
    @Test
    void buildsTraceFromExactRelatedAndMissingSkills() {
        Resume resume = new Resume();
        resume.id = 7L;
        resume.parsedName = "小王";
        resume.name = "xiaowang";
        resume.educationLevel = "本科";
        resume.workYears = 2;
        resume.expectedCity = "广州";
        resume.skillsJson = """
                [
                  {"skillName":"Spring Boot","level":85,"evidence":"负责订单接口与权限模块开发"},
                  {"skillName":"MySQL","level":80,"evidence":"负责订单库表与索引设计"}
                ]
                """;
        resume.experiencesJson = """
                [{"experienceType":"PROJECT","projectName":"电商订单系统","technologies":["Spring Boot","MySQL"],"description":"负责电商订单系统开发，使用 Spring Boot、Redis、MySQL"}]
                """;

        Job job = new Job();
        job.id = 9L;
        job.jobName = "Java 后端工程师";
        job.educationRequirement = "本科";
        job.workYearsRequirement = 1;
        job.city = "广州";
        job.requirements = "熟悉 Spring Boot、Redis，了解达梦数据库";
        job.skillsJson = """
                [
                  {"skillName":"Spring Boot","requiredLevel":75,"importance":"CORE"},
                  {"skillName":"达梦数据库","requiredLevel":70,"importance":"IMPORTANT"},
                  {"skillName":"Redis","requiredLevel":70,"importance":"CORE"}
                ]
                """;

        Map<String, Object> record = new LinkedHashMap<>();
        record.put("name", "小王");
        record.put("jobName", job.jobName);
        record.put("matchScore", 75.8);
        record.put("ruleScore", 75.0);
        record.put("graphScore", 80.0);
        record.put("graphMatch", Map.of("enabled", true));
        record.put("dimensionScores", Map.of(
                "skill", dimension("技能匹配", 70, 0.45, 31.5),
                "project", dimension("项目经验", 80, 0.20, 16),
                "education", dimension("学历匹配", 80, 0.10, 8),
                "experience", dimension("工作年限", 75, 0.10, 7.5),
                "city", dimension("城市匹配", 70, 0.10, 7),
                "certificate", dimension("证书加分", 100, 0.05, 5)
        ));
        record.put("matchedSkills", List.of("Spring Boot", "达梦数据库"));
        record.put("missingSkills", List.of("Redis"));
        record.put("matchedSkillDetails", List.of(
                skill("Spring Boot", "Spring Boot", "EXACT", 85, 75, 100, 22),
                skill("达梦数据库", "MySQL", "RELATED", 80, 70, 40, 18)
        ));
        record.put("missingSkillDetails", List.of(skill("Redis", null, null, 0, 70, 0, 22)));
        record.put("scoreFactors", Map.of("pathCount", 4, "evidenceCount", 5, "matchedAbilityNames", List.of("Java 后端开发", "数据库开发")));
        record.put("evidences", List.of(Map.of("type", "RULE", "field", "education", "snippet", "学历满足岗位要求：本科 / 本科")));
        record.put("pathEvidences", List.of(Map.of(
                "field", "project",
                "snippet", "项目「电商订单系统」使用 MySQL，关联支撑岗位达梦数据库",
                "properties", Map.of("projectName", "电商订单系统", "skillName", "MySQL", "jobSkillName", "达梦数据库")
        )));

        Map<String, Object> result = new MatchReasoningService(new ObjectMapper()).build(record, resume, job);
        Map<String, Object> summary = map(result.get("summary"));
        List<Map<String, Object>> paths = maps(result.get("paths"));
        List<Map<String, Object>> skillPaths = paths.stream().filter(path -> "skill".equals(path.get("group"))).toList();
        List<Map<String, Object>> conditionPaths = paths.stream().filter(path -> "condition".equals(path.get("group"))).toList();
        List<Map<String, Object>> graphPaths = paths.stream().filter(path -> "graph".equals(path.get("group"))).toList();

        assertEquals("小王", result.get("candidateName"));
        assertEquals(75.8, ((Number) summary.get("finalScore")).doubleValue(), 0.01);
        assertEquals(3, summary.get("skillPathCount"));
        assertEquals(5, summary.get("conditionPathCount"));
        assertEquals(1, summary.get("graphPathCount"));
        assertTrue(String.valueOf(summary.get("formula")).contains("Neo4j"));
        assertEquals(List.of("MATCHED", "RELATED", "MISSING"), skillPaths.stream().map(path -> String.valueOf(path.get("status"))).toList());
        Map<String, Object> evidenceNode = maps(skillPaths.get(0).get("nodes")).get(0);
        assertTrue(String.valueOf(evidenceNode.get("evidence")).contains("电商订单系统"));
        assertEquals("简历项目/工作经历", map(evidenceNode.get("properties")).get("source"));
        assertEquals(List.of("项目经验", "学历匹配", "工作年限", "城市匹配", "证书加分"),
                conditionPaths.stream().map(path -> String.valueOf(path.get("label"))).toList());
        assertTrue(String.valueOf(graphPaths.get(0).get("label")).contains("电商订单系统"));
        assertTrue(((Number) skillPaths.get(2).get("potentialContribution")).doubleValue() > 0);
    }

    private static Map<String, Object> dimension(String name, double score, double weight, double weightedScore) {
        return Map.of("name", name, "score", score, "weight", weight, "weightedScore", weightedScore);
    }

    private static Map<String, Object> skill(String skillName, String matchedSkillName, String matchType,
                                             int personLevel, int requiredLevel, double score, int weight) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("skillName", skillName);
        if (matchedSkillName != null) result.put("matchedSkillName", matchedSkillName);
        if (matchType != null) result.put("matchType", matchType);
        result.put("personLevel", personLevel);
        result.put("requiredLevel", requiredLevel);
        result.put("score", score);
        result.put("weight", weight);
        result.put("importance", "核心技能");
        return result;
    }

    private static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    private static List<Map<String, Object>> maps(Object value) {
        return (List<Map<String, Object>>) value;
    }
}
