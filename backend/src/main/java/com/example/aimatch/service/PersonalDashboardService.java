package com.example.aimatch.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.aimatch.common.AppException;
import com.example.aimatch.common.PageData;
import com.example.aimatch.mapper.ApplicationMapper;
import com.example.aimatch.mapper.DocumentMapper;
import com.example.aimatch.mapper.ResumeMapper;
import com.example.aimatch.mapper.UserMapper;
import com.example.aimatch.pojo.entity.DocumentFile;
import com.example.aimatch.pojo.entity.JobApplication;
import com.example.aimatch.pojo.entity.Resume;
import com.example.aimatch.pojo.entity.User;
import com.example.aimatch.security.AuthSupport;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class PersonalDashboardService {
    private final UserMapper users;
    private final ResumeMapper resumes;
    private final DocumentMapper documents;
    private final ApplicationMapper applications;
    private final ApplicationService applicationService;
    private final MatchService matchService;
    private final ObjectMapper mapper;

    public PersonalDashboardService(UserMapper users, ResumeMapper resumes, DocumentMapper documents, ApplicationMapper applications,
                                    ApplicationService applicationService, MatchService matchService, ObjectMapper mapper) {
        this.users = users;
        this.resumes = resumes;
        this.documents = documents;
        this.applications = applications;
        this.applicationService = applicationService;
        this.matchService = matchService;
        this.mapper = mapper;
    }

    public Map<String, Object> myDashboard(String auth) throws IOException {
        User user = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(user, "PERSONAL");

        Resume resume = resumes.findByUserId(user.id).orElse(null);
        DocumentFile latestResumeDocument = documents.findLatestByOwnerUserIdAndType(user.id, "RESUME").orElse(null);
        List<Map<String, Object>> competencies = resume == null ? List.of() : competenciesFromResume(resume);
        PageData<Map<String, Object>> recentApplications = applicationService.myApplications(auth, 1, 3);
        long applicationTotal = recentApplications.total();
        long recent30d = applications.selectCount(new QueryWrapper<JobApplication>()
                .eq("user_id", user.id)
                .ge("created_at", LocalDate.now().minusDays(30).atStartOfDay()));

        Map<String, Object> recommendations = recommendations(auth, resume);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("isMock", false);
        result.put("generatedAt", LocalDateTime.now());
        result.put("profile", profile(user, resume));
        result.put("resume", resumeSummary(resume, latestResumeDocument, competencies));
        result.put("stats", stats(resume, latestResumeDocument, competencies, recommendations, applicationTotal, recent30d));
        result.put("competencies", competencies);
        result.put("recommendations", recommendations);
        result.put("applications", Map.of(
                "total", applicationTotal,
                "recent30d", recent30d,
                "recent", recentApplications.records()
        ));
        return result;
    }

    private Map<String, Object> profile(User user, Resume resume) {
        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("userId", user.id);
        profile.put("username", user.username);
        profile.put("displayName", user.displayName);
        profile.put("avatarUrl", user.avatarUrl);
        if (resume != null) {
            profile.put("resumeId", resume.id);
            profile.put("name", resume.name);
            profile.put("expectedPosition", resume.expectedPosition);
            profile.put("expectedCity", resume.expectedCity);
            profile.put("currentCity", resume.currentCity);
        }
        return profile;
    }

    private Map<String, Object> resumeSummary(Resume resume, DocumentFile document, List<Map<String, Object>> competencies) {
        String status = resumeStatus(resume, document);
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("status", status);
        summary.put("statusText", resumeStatusText(status));
        summary.put("resumeId", resume == null ? null : resume.id);
        summary.put("documentId", resume != null && resume.documentId != null ? resume.documentId : document == null ? null : document.id);
        summary.put("updatedAt", resume != null ? resume.updatedAt : document == null ? null : document.parsedAt == null ? document.createdAt : document.parsedAt);
        summary.put("competencyCount", competencies.size());
        return summary;
    }

    private List<Map<String, Object>> stats(Resume resume, DocumentFile document, List<Map<String, Object>> competencies,
                                            Map<String, Object> recommendations, long applicationTotal, long recent30d) {
        int recommendationTotal = numberValue(recommendations.get("total"));
        int highMatchCount = numberValue(recommendations.get("highMatchCount"));
        boolean recommendationsDisabled = Boolean.TRUE.equals(recommendations.get("disabled"));
        String status = resumeStatus(resume, document);
        String resumeStatus = resumeStatusText(status);
        String resumeNote = resumeStatusNote(status, competencies.size());
        String resumeTone = "FAILED".equals(status) ? "danger" : "MISSING".equals(status) || "UPLOADED".equals(status) || "PARSING".equals(status) ? "warning" : "success";

        return List.of(
                stat("resumeStatus", "简历解析状态", resumeStatus, resumeNote, resumeTone),
                stat("recommendedJobs", "推荐岗位数", recommendationTotal, recommendationsDisabled ? "推荐授权已关闭" : "基于当前简历实时匹配", recommendationsDisabled ? "neutral" : "success"),
                stat("applications", "已投递职位", applicationTotal, "近 30 天投递 " + recent30d + " 次", "neutral"),
                stat("highMatches", "高匹配岗位", highMatchCount, "匹配度 >= 90%", highMatchCount > 0 ? "danger" : "neutral")
        );
    }

    private String resumeStatus(Resume resume, DocumentFile document) {
        if (resume != null) return resume.documentId == null ? "MANUAL" : "PARSED";
        if (document == null || document.status == null) return "MISSING";
        return switch (document.status.trim().toUpperCase()) {
            case "UPLOADED" -> "UPLOADED";
            case "PARSING" -> "PARSING";
            case "FAILED" -> "FAILED";
            case "PARSED" -> "PARSING";
            default -> "MISSING";
        };
    }

    private String resumeStatusText(String status) {
        return switch (status) {
            case "UPLOADED" -> "已上传";
            case "PARSING" -> "解析中";
            case "FAILED" -> "解析失败";
            case "MANUAL" -> "已完善";
            case "PARSED" -> "已完成";
            default -> "待上传";
        };
    }

    private String resumeStatusNote(String status, int competencyCount) {
        return switch (status) {
            case "UPLOADED" -> "简历已上传，等待 AI 解析";
            case "PARSING" -> "AI 正在提取简历信息与技能标签";
            case "FAILED" -> "解析失败，请前往简历中心重新尝试";
            case "PARSED", "MANUAL" -> competencyCount > 0 ? "已识别 " + competencyCount + " 项技能" : "简历已完成，暂未识别到技能标签";
            default -> "上传或完善简历后生成技能与证据清单";
        };
    }

    private Map<String, Object> stat(String key, String title, Object value, String note, String tone) {
        Map<String, Object> stat = new LinkedHashMap<>();
        stat.put("key", key);
        stat.put("title", title);
        stat.put("value", value);
        stat.put("note", note);
        stat.put("tone", tone);
        return stat;
    }

    private Map<String, Object> recommendations(String auth, Resume resume) {
        if (resume == null) {
            return Map.of("total", 0, "highMatchCount", 0, "topJobs", List.of());
        }
        try {
            return matchService.savedRecommendationSummary(auth, resume.id, 0, 90);
        } catch (AppException ex) {
            if (ex.getCode() == 403 && ex.getMessage().contains("推荐授权")) {
                return Map.of("total", 0, "highMatchCount", 0, "topJobs", List.of(), "disabled", true);
            }
            throw ex;
        }
    }

    private List<Map<String, Object>> competenciesFromResume(Resume resume) throws IOException {
        List<Object> rawSkills = mapper.readValue(ResumeService.nullToEmptyJson(resume.skillsJson), new TypeReference<List<Object>>() {});
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object rawSkill : rawSkills) {
            Map<String, Object> row = competency(rawSkill);
            if (row != null) rows.add(row);
        }
        rows.sort(Comparator
                .comparingInt((Map<String, Object> item) -> -numberValue(item.get("evidenceCount")))
                .thenComparing(item -> String.valueOf(item.get("name"))));
        return rows.stream().limit(6).toList();
    }

    private Map<String, Object> competency(Object rawSkill) {
        if (rawSkill == null) return null;
        String name;
        String evidence;
        if (rawSkill instanceof Map<?, ?> skill) {
            Object nameValue = firstValue(skill, "skillName", "name", "skill", "label");
            name = nameValue == null ? "" : String.valueOf(nameValue).trim();
            Object evidenceValue = firstValue(skill, "evidence");
            evidence = evidenceValue == null ? "" : String.valueOf(evidenceValue).trim();
        } else {
            name = String.valueOf(rawSkill).trim();
            evidence = "";
        }
        if (name.isBlank()) return null;
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", name);
        row.put("evidence", evidence);
        row.put("evidenceCount", evidence.isBlank() ? 0 : 1);
        row.put("sourceStatus", evidence.isBlank() ? "UNSUPPORTED_CLAIM" : "RESUME_EXTRACTED");
        row.put("source", "resumes.skills_json");
        return row;
    }

    private Object firstValue(Map<?, ?> map, String... keys) {
        for (String key : keys) {
            if (map.containsKey(key) && map.get(key) != null) return map.get(key);
        }
        return null;
    }

    private static int numberValue(Object value) {
        if (value instanceof Number number) return number.intValue();
        if (value == null || String.valueOf(value).isBlank()) return 0;
        return (int) Math.round(Double.parseDouble(String.valueOf(value)));
    }

}
