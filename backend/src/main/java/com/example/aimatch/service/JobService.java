package com.example.aimatch.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.aimatch.common.AppException;
import com.example.aimatch.common.PageData;
import com.example.aimatch.mapper.EnterpriseMapper;
import com.example.aimatch.mapper.JobMapper;
import com.example.aimatch.mapper.UserMapper;
import com.example.aimatch.pojo.entity.Enterprise;
import com.example.aimatch.pojo.entity.Job;
import com.example.aimatch.pojo.entity.User;
import com.example.aimatch.security.AuthSupport;
import com.example.aimatch.service.matching.v2.JobV2ConfigurationService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class JobService {
    private static final Logger log = LoggerFactory.getLogger(JobService.class);
    private final UserMapper users;
    private final EnterpriseMapper enterprises;
    private final JobMapper jobs;
    private final ObjectMapper mapper;
    private final GraphBuildService graphBuildService;
    private final GraphSyncService graphSyncService;
    private final AiParseClient aiParseClient;
    private final JobV2ConfigurationService jobV2ConfigurationService;

    public JobService(UserMapper users, EnterpriseMapper enterprises, JobMapper jobs, ObjectMapper mapper, GraphBuildService graphBuildService,
                      GraphSyncService graphSyncService, AiParseClient aiParseClient, JobV2ConfigurationService jobV2ConfigurationService) {
        this.users = users;
        this.enterprises = enterprises;
        this.jobs = jobs;
        this.mapper = mapper;
        this.graphBuildService = graphBuildService;
        this.graphSyncService = graphSyncService;
        this.aiParseClient = aiParseClient;
        this.jobV2ConfigurationService = jobV2ConfigurationService;
    }

    @Transactional
    public Map<String, Object> create(String auth, Map<String, Object> body) throws IOException {
        User u = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(u, "ENTERPRISE");
        Enterprise e = enterprises.findByUserId(u.id).orElseThrow(() -> new AppException(404, "企业信息不存在"));
        Job j = apply(new Job(), body);
        j.enterpriseId = e.id;
        j.status = "OPEN";
        j.parseStatus = "PARSED";
        j.versionNo = jobs.findActiveByEnterpriseId(e.id).size() + 1;
        j.deleted = 0;
        j.createdAt = LocalDateTime.now();
        j.updatedAt = LocalDateTime.now();
        jobs.save(j);
        jobV2ConfigurationService.initializeNewJob(j, body);
        if (body.get("dimensionWeights") instanceof Map<?, ?> map) {
            jobV2ConfigurationService.saveWeights(auth, j.id, Map.of("weights", map));
        }
        graphBuildService.rebuildJobGraph(j.id, j.jobName, j.skillsJson);
        graphSyncService.syncJobGraph(j.id);
        return toMap(j);
    }

    public Map<String, Object> detail(Long jobId) throws IOException {
        Job job = jobs.findById(jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        if (isDeleted(job)) throw new AppException(404, "职位不存在");
        return toMap(job);
    }

    public Map<String, Object> companyJobDetail(String auth, Long jobId) throws IOException {
        User u = AuthSupport.requireUser(auth, users);
        return toMap(requireOwnedJob(u, jobId));
    }

    public List<Map<String, Object>> recommendableJobs(String auth) {
        User u = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(u, "ENTERPRISE");
        Enterprise e = enterprises.findByUserId(u.id).orElseThrow(() -> new AppException(404, "企业信息不存在"));
        return jobs.findRecommendableByEnterpriseId(e.id).stream().map(this::uncheckedToMap).toList();
    }

    public PageData<Map<String, Object>> myJobs(String auth, int pageNum, int pageSize) {
        User u = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(u, "ENTERPRISE");
        Enterprise e = enterprises.findByUserId(u.id).orElseThrow(() -> new AppException(404, "企业信息不存在"));
        Page<Job> source = jobs.findByEnterpriseId(e.id, pageNum, pageSize);
        Page<Map<String, Object>> page = new Page<>(pageNum, pageSize);
        page.setRecords(source.getRecords().stream().map(j -> uncheckedToMap(j)).toList());
        page.setTotal(source.getTotal());
        return PageData.of(page);
    }

    public PageData<Map<String, Object>> list(String keyword, String city, int pageNum, int pageSize) {
        List<Map<String, Object>> all = jobs.findByStatus("OPEN").stream()
                .filter(j -> keyword == null || keyword.isBlank() || safe(j.jobName).contains(keyword))
                .filter(j -> city == null || city.isBlank() || safe(j.city).contains(city))
                .map(this::uncheckedToMap)
                .toList();
        return PageData.fromList(all, pageNum, pageSize);
    }

    @Transactional
    public boolean update(String auth, Long jobId, Map<String, Object> body) throws IOException {
        User u = AuthSupport.requireUser(auth, users);
        Job j = requireOwnedJob(u, jobId);
        apply(j, body);
        j.updatedAt = LocalDateTime.now();
        jobs.save(j);
        if (body.get("jobRequirements") instanceof List<?> || body.get("requirementsV2") instanceof List<?>) {
            jobV2ConfigurationService.saveRequirements(auth, j.id, body);
        }
        if (body.get("dimensionWeights") instanceof Map<?, ?> map) {
            jobV2ConfigurationService.saveWeights(auth, j.id, Map.of("weights", map));
        }
        graphBuildService.rebuildJobGraph(j.id, j.jobName, j.skillsJson);
        graphSyncService.syncJobGraph(j.id);
        return true;
    }

    public boolean updateStatus(String auth, Long jobId, String status) {
        User u = AuthSupport.requireUser(auth, users);
        Job j = requireOwnedJob(u, jobId);
        String normalized = normalizeJobStatus(status);
        j.status = normalized;
        j.updatedAt = LocalDateTime.now();
        jobs.save(j);
        try {
            if ("OPEN".equals(normalized)) {
                graphBuildService.rebuildJobGraph(j.id, j.jobName, j.skillsJson);
                graphSyncService.syncJobGraph(j.id);
            } else if ("CLOSED".equals(normalized) || "DELETED".equals(normalized)) {
                graphBuildService.deleteGraph("JOB", j.id);
                graphSyncService.deleteJobGraph(j.id);
            }
        } catch (IOException ex) {
            throw new AppException(1004, "岗位图谱同步失败");
        }
        return true;
    }

    public boolean delete(String auth, Long jobId) {
        User u = AuthSupport.requireUser(auth, users);
        Job j = requireOwnedJob(u, jobId);
        j.status = "DELETED";
        j.deleted = 1;
        j.updatedAt = LocalDateTime.now();
        jobs.save(j);
        graphBuildService.deleteGraph("JOB", j.id);
        graphSyncService.deleteJobGraph(j.id);
        return true;
    }

    public Map<String, Object> parseJdText(String auth, Map<String, Object> body) throws IOException {
        User u = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(u, "ENTERPRISE");
        String text = AuthService.str(body, "text");
        if (text == null || text.isBlank()) {
            throw new AppException(400, "JD 文本不能为空");
        }
        Map<String, Object> parsed = aiParseClient.parseText("JOB", text.trim());
        return mapValue(parsed.get("structuredData"));
    }

    private Job requireOwnedJob(User user, Long jobId) {
        AuthSupport.requireRole(user, "ENTERPRISE");
        Enterprise enterprise = enterprises.findByUserId(user.id).orElseThrow(() -> new AppException(404, "企业信息不存在"));
        Job job = jobs.findById(jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        if (isDeleted(job)) throw new AppException(404, "职位不存在");
        if (!enterprise.id.equals(job.enterpriseId)) {
            throw new AppException(403, "无权限操作该职位");
        }
        return job;
    }

    private static boolean isDeleted(Job job) {
        return deleted(job);
    }

    public static boolean deleted(Job job) {
        return job.deleted != null && job.deleted != 0 || "DELETED".equalsIgnoreCase(stringValue(job.status));
    }

    public static boolean isActive(Job job) {
        return !deleted(job) && "OPEN".equalsIgnoreCase(stringValue(job.status));
    }

    public static boolean parseSucceeded(Job job) {
        String status = value(job.parseStatus, "PARSED").trim().toUpperCase(Locale.ROOT);
        return status.isBlank() || "SUCCESS".equals(status) || "PARSED".equals(status);
    }

    private static String normalizeJobStatus(String status) {
        String value = stringValue(status).trim().toUpperCase(Locale.ROOT);
        if (value.isBlank() || "ACTIVE".equals(value)) return "OPEN";
        if ("INACTIVE".equals(value)) return "CLOSED";
        if ("OPEN".equals(value) || "CLOSED".equals(value) || "DELETED".equals(value)) return value;
        return value;
    }

    private static String jobDirection(Job job) {
        String text = (stringValue(job.jobName) + " " + stringValue(job.requirements) + " " + stringValue(job.skillsJson)).toLowerCase(Locale.ROOT);
        if (text.contains("前端") || text.contains("vue") || text.contains("react")) return "前端开发";
        if (text.contains("ai") || text.contains("大模型") || text.contains("python")) return "AI应用开发";
        if (text.contains("测试")) return "测试工程";
        if (text.contains("产品")) return "产品经理";
        return "后端开发";
    }

    private int skillCount(Job job, String... importances) throws IOException {
        Set<String> targets = Set.of(importances);
        return (int) mapper.readValue(ResumeService.nullToEmptyJson(job.skillsJson), new TypeReference<List<Map<String, Object>>>() {}).stream()
                .filter(skill -> targets.contains(stringValue(skill.get("importance")).toUpperCase(Locale.ROOT)))
                .count();
    }

    private Job apply(Job j, Map<String, Object> body) throws IOException {
        j.jobName = AuthService.str(body, "jobName");
        j.department = AuthService.str(body, "department");
        j.city = AuthService.str(body, "city");
        j.salaryMin = ResumeService.intVal(body.get("salaryMin"), 0);
        j.salaryMax = ResumeService.intVal(body.get("salaryMax"), 0);
        j.educationRequirement = AuthService.str(body, "educationRequirement");
        j.workYearsRequirement = ResumeService.intVal(body.get("workYearsRequirement"), 0);
        j.jobDescription = AuthService.str(body, "jobDescription");
        j.requirements = AuthService.str(body, "requirements");
        if (body.containsKey("skills")) {
            j.skillsJson = mapper.writeValueAsString(normalizeSkills(body.get("skills")));
        } else if (j.skillsJson == null) {
            j.skillsJson = "[]";
        }
        j.jobType = jobDirection(j);
        return j;
    }

    private List<Map<String, Object>> normalizeSkills(Object rawSkills) {
        if (!(rawSkills instanceof List<?> source)) return List.of();
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object raw : source) {
            Map<String, Object> skill = normalizeSkill(raw);
            if (skill != null) result.add(skill);
        }
        normalizeSkillWeights(result);
        return result;
    }

    private Map<String, Object> normalizeSkill(Object raw) {
        Map<String, Object> source = raw instanceof Map<?, ?> map ? copyMap(map) : Map.of("skillName", raw == null ? "" : String.valueOf(raw));
        String skillName = firstString(source, "skillName", "name", "title");
        if (skillName.isBlank()) return null;
        int weight = clamp(ResumeService.intVal(source.get("weight"), 20), 1, 100);
        int requiredLevel = clamp(ResumeService.intVal(source.get("requiredLevel"), 70), 1, 100);
        String importance = normalizeImportance(stringValue(source.get("importance")), stringValue(source.get("skillType")), requiredLevel);
        Map<String, Object> skill = new LinkedHashMap<>();
        skill.put("skillName", skillName);
        skill.put("skillType", stringValue(source.get("skillType")));
        skill.put("level", clamp(ResumeService.intVal(source.get("level"), 0), 0, 100));
        skill.put("weight", weight);
        skill.put("requiredLevel", alignRequiredLevel(requiredLevel, importance));
        skill.put("importance", importance);
        skill.put("evidence", stringValue(source.get("evidence")).isBlank() ? "职位管理维护" : stringValue(source.get("evidence")));
        return skill;
    }

    private void normalizeSkillWeights(List<Map<String, Object>> skills) {
        int count = skills.size();
        if (count == 0) return;
        if (count > 100) throw new AppException(400, "单个岗位最多配置100项技能");
        if (count == 1) {
            skills.get(0).put("weight", 100);
            return;
        }

        double[] rawWeights = new double[count];
        int[] normalized = new int[count];
        List<Integer> active = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            rawWeights[index] = clamp(ResumeService.intVal(skills.get(index).get("weight"), 1), 1, 100);
            active.add(index);
        }

        int remainingTotal = 100;
        while (!active.isEmpty()) {
            double weightSum = active.stream().mapToDouble(index -> rawWeights[index]).sum();
            int currentTotal = remainingTotal;
            List<Integer> constrained = active.stream()
                    .filter(index -> currentTotal * rawWeights[index] / weightSum < 1)
                    .toList();
            if (constrained.isEmpty()) break;
            for (Integer index : constrained) normalized[index] = 1;
            remainingTotal -= constrained.size();
            active = active.stream().filter(index -> !constrained.contains(index)).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        }

        if (!active.isEmpty()) {
            double weightSum = active.stream().mapToDouble(index -> rawWeights[index]).sum();
            double[] fractions = new double[count];
            for (Integer index : active) {
                double exact = remainingTotal * rawWeights[index] / weightSum;
                normalized[index] = (int) Math.floor(exact);
                fractions[index] = exact - normalized[index];
            }
            int assigned = 0;
            for (int value : normalized) assigned += value;
            int remainder = 100 - assigned;
            active.sort((left, right) -> {
                int fractionCompare = Double.compare(fractions[right], fractions[left]);
                return fractionCompare != 0 ? fractionCompare : Integer.compare(left, right);
            });
            for (int index = 0; index < remainder; index++) {
                normalized[active.get(index % active.size())] += 1;
            }
        }

        for (int index = 0; index < count; index++) {
            skills.get(index).put("weight", normalized[index]);
        }
    }

    private Map<String, Object> copyMap(Map<?, ?> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            if (key != null) result.put(String.valueOf(key), value);
        });
        return result;
    }

    private Map<String, Object> mapValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return copyMap(map);
        }
        return Map.of();
    }

    private static String firstString(Map<String, Object> source, String... keys) {
        for (String key : keys) {
            String value = stringValue(source.get(key)).trim();
            if (!value.isBlank()) return value;
        }
        return "";
    }

    private static String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static String value(Object value, String fallback) {
        String text = stringValue(value);
        return text.isBlank() ? fallback : text;
    }

    private static String normalizeImportance(String importance, String skillType, int requiredLevel) {
        String value = importance == null ? "" : importance.trim().toUpperCase(Locale.ROOT);
        if ("CORE".equals(value) || "IMPORTANT".equals(value) || "BONUS".equals(value)) return value;
        String type = skillType == null ? "" : skillType.toLowerCase(Locale.ROOT);
        if (type.contains("核心") || type.contains("必须") || type.contains("required")) return "CORE";
        if (type.contains("加分") || type.contains("优先") || type.contains("preferred") || type.contains("bonus")) return "BONUS";
        if (requiredLevel >= 80) return "CORE";
        if (requiredLevel >= 60) return "IMPORTANT";
        return "BONUS";
    }

    private static int alignRequiredLevel(int requiredLevel, String importance) {
        if ("CORE".equals(importance) && requiredLevel >= 80) return requiredLevel;
        if ("IMPORTANT".equals(importance) && requiredLevel >= 60 && requiredLevel < 80) return requiredLevel;
        if ("BONUS".equals(importance) && requiredLevel < 60) return requiredLevel;
        if ("CORE".equals(importance)) return 85;
        if ("BONUS".equals(importance)) return 50;
        return 70;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    public Map<String, Object> toMap(Job j) throws IOException {
        Enterprise e = enterprises.findById(j.enterpriseId).orElse(new Enterprise());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("jobId", j.id);
        m.put("id", j.id);
        m.put("enterpriseId", j.enterpriseId);
        m.put("documentId", j.documentId);
        m.put("enterpriseName", e.enterpriseName);
        m.put("jobName", j.jobName);
        m.put("title", j.jobName);
        m.put("department", j.department);
        m.put("city", j.city);
        m.put("salaryMin", j.salaryMin);
        m.put("salaryMax", j.salaryMax);
        m.put("educationRequirement", j.educationRequirement);
        m.put("workYearsRequirement", j.workYearsRequirement);
        m.put("jobDescription", j.jobDescription);
        m.put("requirements", j.requirements);
        m.put("skills", mapper.readValue(ResumeService.nullToEmptyJson(j.skillsJson), new TypeReference<List<Map<String, Object>>>() {}));
        m.put("status", j.status);
        m.put("isActive", isActive(j));
        m.put("versionNo", j.versionNo == null ? 1 : j.versionNo);
        m.put("parseStatus", value(j.parseStatus, "PARSED"));
        m.put("jobType", value(j.jobType, jobDirection(j)));
        m.put("direction", value(j.jobType, jobDirection(j)));
        m.put("deleted", isDeleted(j));
        m.put("requiredSkillCount", skillCount(j, "CORE", "IMPORTANT"));
        m.put("bonusSkillCount", skillCount(j, "BONUS"));
        m.put("createdAt", j.createdAt);
        m.put("updatedAt", j.updatedAt == null ? j.createdAt : j.updatedAt);
        return m;
    }

    private Map<String, Object> uncheckedToMap(Job j) {
        try {
            return toMap(j);
        } catch (IOException e) {
            throw new AppException(500, "职位数据转换失败");
        }
    }

    private static String safe(String v) {
        return v == null ? "" : v;
    }
}
