package com.example.aimatch.service.matching;

import com.example.aimatch.common.AppException;
import com.example.aimatch.pojo.entity.Job;
import com.example.aimatch.pojo.entity.Resume;
import com.example.aimatch.service.matching.v2.MatchingEngineV2;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class MatchingFacade {
    private final MatchingEngineV2 v2Engine;

    public MatchingFacade(MatchingEngineV2 v2Engine) {
        this.v2Engine = v2Engine;
    }

    public MatchResultDTO match(Resume resume, Job job) {
        MatchingEngineV2.Readiness readiness = v2Engine.readiness(resume.id, job.id);
        if (readiness == null || !readiness.ready()) {
            throw new AppException(409, readinessMessage(readiness));
        }
        return v2Result(v2Engine.run(resume.id, job.id), readiness);
    }

    private MatchResultDTO v2Result(Map<String, Object> source, MatchingEngineV2.Readiness readiness) {
        Map<String, Object> payload = new LinkedHashMap<>(source);
        payload.put("v2Ready", true);
        payload.put("v2Readiness", readinessMap(readiness));
        payload.put("engineVersion", "V2");
        double score = number(payload.get("finalScore"), 0);
        payload.put("matchScore", score);
        payload.putIfAbsent("matchLevel", levelCode(score));
        payload.putIfAbsent("matchLevelText", levelText(score));
        payload.put("score", Math.round(score));
        payload.put("level", payload.get("matchLevelText"));
        payload.put("matchRunId", text(payload.get("runId")));
        adaptV2Presentation(payload);
        String runId = text(payload.get("runId"));
        int weightVersion = integer(payload.get("weightVersion"), 0);
        String eligibility = text(payload.get("eligibilityStatus"));
        return new MatchResultDTO(runId, "V2", weightVersion, score, eligibility, payload);
    }

    private static void adaptV2Presentation(Map<String, Object> payload) {
        List<Map<String, Object>> requirements = mapList(payload.get("requirementResults"));
        List<String> matchedSkills = requirements.stream()
                .filter(row -> "SKILL".equals(text(row.get("category"))))
                .filter(row -> statusIn(row, "PASS", "SATISFIED"))
                .map(row -> text(row.get("requirementText"))).filter(value -> !value.isBlank()).distinct().toList();
        List<String> missingSkills = requirements.stream()
                .filter(row -> "SKILL".equals(text(row.get("category"))))
                .filter(row -> !"BONUS".equals(text(row.get("importance"))))
                .filter(row -> statusIn(row, "FAIL", "REVIEW", "MISSING", "PARTIAL"))
                .map(row -> text(row.get("requirementText"))).filter(value -> !value.isBlank()).distinct().toList();
        List<String> reviewItems = requirements.stream()
                .filter(row -> !"BONUS".equals(text(row.get("importance"))))
                .filter(row -> statusIn(row, "REVIEW"))
                .map(row -> text(row.get("requirementText"))).filter(value -> !value.isBlank()).distinct().toList();
        List<String> weaknesses = requirements.stream()
                .filter(row -> !"BONUS".equals(text(row.get("importance"))))
                .filter(row -> statusIn(row, "FAIL", "REVIEW", "MISSING", "PARTIAL"))
                .map(row -> firstNonBlank(text(row.get("gapDescription")), text(row.get("requirementText"))))
                .filter(value -> !value.isBlank()).distinct().limit(6).toList();
        List<String> reasons = new ArrayList<>();
        matchedSkills.stream().limit(3).forEach(skill -> reasons.add("岗位要求已获得证据支持：" + skill));
        if (!reviewItems.isEmpty()) reasons.add("仍有 " + reviewItems.size() + " 项要求需要补充或人工确认");
        if (reasons.isEmpty()) reasons.add("已按企业确认的岗位要求和权重完成 V2 评分");

        payload.putIfAbsent("matchedSkills", matchedSkills);
        payload.putIfAbsent("missingSkills", missingSkills);
        payload.putIfAbsent("advantages", matchedSkills);
        payload.putIfAbsent("weaknesses", weaknesses);
        payload.putIfAbsent("suggestions", reviewItems.stream().map(item -> "补充或确认：" + item).toList());
        payload.putIfAbsent("recommendationReasons", reasons);
        payload.putIfAbsent("reason", reasons.get(0));
        payload.putIfAbsent("pathEvidences", evidencePresentation(requirements));
    }

    private static List<Map<String, Object>> evidencePresentation(List<Map<String, Object>> requirements) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> requirement : requirements) {
            for (Map<String, Object> evidence : mapList(requirement.get("evidences"))) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("type", "V2_EVIDENCE");
                item.put("field", text(requirement.get("category")));
                item.put("snippet", firstNonBlank(text(evidence.get("sourceText")), text(evidence.get("title"))));
                item.put("weight", number(requirement.get("localWeight"), 0));
                item.put("properties", evidence);
                result.add(item);
            }
        }
        return result.stream().filter(item -> !text(item.get("snippet")).isBlank()).limit(12).toList();
    }

    private static String readinessMessage(MatchingEngineV2.Readiness readiness) {
        if (readiness == null || readiness.reasons() == null || readiness.reasons().isEmpty()) {
            return "V2 数据尚未准备完成，请先重新解析简历并确认岗位标准";
        }
        return "V2 数据尚未准备完成：" + String.join("；", readiness.reasons());
    }

    private static Map<String, Object> readinessMap(MatchingEngineV2.Readiness readiness) {
        if (readiness == null) {
            return Map.of("ready", false, "resumeReady", false, "jobReady", false,
                    "reasons", List.of("V2 就绪状态不可用"));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ready", readiness.ready());
        result.put("resumeReady", readiness.resumeReady());
        result.put("jobReady", readiness.jobReady());
        result.put("reasons", readiness.reasons());
        return result;
    }

    private static boolean statusIn(Map<String, Object> row, String... statuses) {
        String actual = text(row.get("fitStatus")).toUpperCase(Locale.ROOT);
        for (String status : statuses) if (status.equals(actual)) return true;
        return false;
    }

    private static List<Map<String, Object>> mapList(Object value) {
        if (!(value instanceof Collection<?> collection)) return List.of();
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : collection) {
            if (!(item instanceof Map<?, ?> map)) continue;
            Map<String, Object> copy = new LinkedHashMap<>();
            map.forEach((key, child) -> copy.put(String.valueOf(key), child));
            result.add(copy);
        }
        return result;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) if (value != null && !value.isBlank()) return value;
        return "";
    }

    private static String levelCode(double score) {
        if (score >= 90) return "EXCELLENT";
        if (score >= 75) return "GOOD";
        if (score >= 60) return "FAIR";
        return "LOW";
    }

    private static String levelText(double score) {
        if (score >= 90) return "非常匹配";
        if (score >= 75) return "较为匹配";
        if (score >= 60) return "基本匹配";
        return "匹配度较低";
    }

    private static int integer(Object value, int fallback) {
        if (value instanceof Number number) return number.intValue();
        try {
            return value == null ? fallback : Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static double number(Object value, double fallback) {
        if (value instanceof Number number) return number.doubleValue();
        try {
            return value == null ? fallback : Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
