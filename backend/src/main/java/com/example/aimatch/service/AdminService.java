package com.example.aimatch.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.aimatch.common.AppException;
import com.example.aimatch.common.PageData;
import com.example.aimatch.mapper.ApplicationMapper;
import com.example.aimatch.mapper.DocumentMapper;
import com.example.aimatch.mapper.EnterpriseMapper;
import com.example.aimatch.mapper.JobMapper;
import com.example.aimatch.mapper.ResumeMapper;
import com.example.aimatch.mapper.SecurityLogMapper;
import com.example.aimatch.mapper.UserMapper;
import com.example.aimatch.pojo.entity.DocumentFile;
import com.example.aimatch.pojo.entity.Enterprise;
import com.example.aimatch.pojo.entity.Job;
import com.example.aimatch.pojo.entity.JobApplication;
import com.example.aimatch.pojo.entity.Resume;
import com.example.aimatch.pojo.entity.SecurityLog;
import com.example.aimatch.pojo.entity.User;
import com.example.aimatch.security.AuthSupport;
import com.example.aimatch.service.match.SkillNormalizer;
import com.example.aimatch.service.matching.v2.AlgorithmGovernanceService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminService {
    private final UserMapper users;
    private final DocumentMapper documents;
    private final JobMapper jobs;
    private final ResumeMapper resumes;
    private final EnterpriseMapper enterprises;
    private final ApplicationMapper applications;
    private final SecurityLogMapper securityLogs;
    private final AuthService authService;
    private final DocumentService documentService;
    private final MatchService matchService;
    private final GraphBuildService graphBuildService;
    private final AiParseClient aiParseClient;
    private final ObjectMapper mapper;
    private final PasswordEncoder passwordEncoder;
    private final UserLifecycleService userLifecycle;
    private final AlgorithmGovernanceService algorithmGovernanceService;

    public AdminService(UserMapper users, DocumentMapper documents, JobMapper jobs, ResumeMapper resumes,
                        EnterpriseMapper enterprises, ApplicationMapper applications, SecurityLogMapper securityLogs, AuthService authService,
                        DocumentService documentService, MatchService matchService,
                        GraphBuildService graphBuildService, AiParseClient aiParseClient, ObjectMapper mapper,
                        PasswordEncoder passwordEncoder, UserLifecycleService userLifecycle,
                        AlgorithmGovernanceService algorithmGovernanceService) {
        this.users = users;
        this.documents = documents;
        this.jobs = jobs;
        this.resumes = resumes;
        this.enterprises = enterprises;
        this.applications = applications;
        this.securityLogs = securityLogs;
        this.authService = authService;
        this.documentService = documentService;
        this.matchService = matchService;
        this.graphBuildService = graphBuildService;
        this.aiParseClient = aiParseClient;
        this.mapper = mapper;
        this.passwordEncoder = passwordEncoder;
        this.userLifecycle = userLifecycle;
        this.algorithmGovernanceService = algorithmGovernanceService;
    }

    public PageData<Map<String, Object>> users(String auth, String keyword, String userRole, String status, int pageNum, int pageSize) {
        requireAdmin(auth);
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.max(1, Math.min(pageSize, 100));
        QueryWrapper<User> wrapper = new QueryWrapper<>();
        String normalizedRole = normalizeUserRole(userRole, false);
        String normalizedStatus = normalizeUserStatus(status, false);
        if (normalizedRole != null && !normalizedRole.isBlank()) wrapper.in("user_role", roleStorageValues(normalizedRole));
        if (normalizedStatus != null && !normalizedStatus.isBlank()) wrapper.eq("status", normalizedStatus);
        else wrapper.ne("status", "DELETED");
        if (keyword != null && !keyword.isBlank()) {
            String value = keyword.trim();
            wrapper.and(q -> q.like("username", value)
                    .or().like("display_name", value)
                    .or().like("email", value)
                    .or().like("phone", value));
        }
        Page<User> source = users.selectPage(new Page<>(safePageNum, safePageSize), wrapper.orderByDesc("created_at"));
        Page<Map<String, Object>> page = new Page<>(safePageNum, safePageSize);
        page.setRecords(source.getRecords().stream().map(this::adminUserMap).toList());
        page.setTotal(source.getTotal());
        return PageData.of(page);
    }

    @Transactional
    public Map<String, Object> createUser(String auth, Map<String, Object> body) {
        requireAdmin(auth);
        String username = required(body, "username", "用户名不能为空");
        userLifecycle.ensureUsernameAvailable(username, null);
        String password = required(body, "password", "密码不能为空");
        User user = User.of(username, passwordEncoder.encode(password), normalizeUserRole(AuthService.str(body, "userRole"), true),
                valueOrDefault(AuthService.str(body, "displayName"), username));
        user.phone = blankToNull(AuthService.str(body, "phone"));
        user.email = blankToNull(AuthService.str(body, "email"));
        user.avatarUrl = blankToNull(AuthService.str(body, "avatarUrl"));
        user.status = normalizeUserStatus(AuthService.str(body, "status"), false);
        if (user.status == null || user.status.isBlank()) user.status = "ENABLED";
        users.save(user);
        return adminUserMap(user);
    }

    @Transactional
    public Map<String, Object> updateUser(String auth, Long userId, Map<String, Object> body) {
        User operator = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(operator, "ADMIN");
        User user = users.findById(userId).orElseThrow(() -> new AppException(404, "用户不存在"));
        String previousRole = user.userRole;
        String previousStatus = user.status;
        if (body.containsKey("username")) {
            String username = required(body, "username", "用户名不能为空");
            userLifecycle.ensureUsernameAvailable(username, user.id);
            user.username = username;
        }
        if (body.containsKey("password")) {
            String password = AuthService.str(body, "password").trim();
            if (!password.isBlank()) {
                user.password = passwordEncoder.encode(password);
            }
        }
        if (body.containsKey("userRole")) {
            String nextRole = normalizeUserRole(AuthService.str(body, "userRole"), true);
            if (operator.id.equals(userId) && !"ADMIN".equals(nextRole)) {
                throw new AppException(400, "不能修改当前登录用户的管理员角色");
            }
            ensureCanChangeEnabledAdmin(user, nextRole, user.status);
            user.userRole = nextRole;
        }
        if (body.containsKey("displayName")) user.displayName = blankToNull(AuthService.str(body, "displayName"));
        if (body.containsKey("phone")) user.phone = blankToNull(AuthService.str(body, "phone"));
        if (body.containsKey("email")) user.email = blankToNull(AuthService.str(body, "email"));
        if (body.containsKey("avatarUrl")) user.avatarUrl = blankToNull(AuthService.str(body, "avatarUrl"));
        if (body.containsKey("status")) {
            String nextStatus = normalizeUserStatus(AuthService.str(body, "status"), true);
            if (operator.id.equals(userId) && !"ENABLED".equals(nextStatus)) {
                throw new AppException(400, "不能禁用当前登录用户");
            }
            ensureCanChangeEnabledAdmin(user, user.userRole, nextStatus);
            user.status = nextStatus;
        }
        if ("DELETED".equals(user.status)) userLifecycle.markDeleted(user);
        else users.save(user);
        if (!Objects.equals(previousRole, user.userRole) || !Objects.equals(previousStatus, user.status)) {
            matchService.invalidateRecommendationCachesAfterCommit();
        }
        return adminUserMap(user);
    }

    @Transactional
    public boolean updateUserStatus(String auth, Long userId, String status) {
        User operator = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(operator, "ADMIN");
        User u = users.findById(userId).orElseThrow(() -> new AppException(404, "用户不存在"));
        String previousStatus = u.status;
        String normalizedStatus = normalizeUserStatus(status, true);
        if (operator.id.equals(userId) && !"ENABLED".equals(normalizedStatus)) {
            throw new AppException(400, "不能禁用当前登录用户");
        }
        ensureCanChangeEnabledAdmin(u, u.userRole, normalizedStatus);
        if ("DELETED".equals(normalizedStatus)) userLifecycle.markDeleted(u);
        else {
            u.status = normalizedStatus;
            users.save(u);
        }
        if (!Objects.equals(previousStatus, normalizedStatus)) {
            matchService.invalidateRecommendationCachesAfterCommit();
        }
        return true;
    }

    @Transactional
    public boolean deleteUser(String auth, Long userId) {
        User operator = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(operator, "ADMIN");
        if (operator.id.equals(userId)) {
            throw new AppException(400, "不能删除当前登录用户");
        }
        User u = users.findById(userId).orElseThrow(() -> new AppException(404, "用户不存在"));
        ensureCanChangeEnabledAdmin(u, u.userRole, "DELETED");
        userLifecycle.markDeleted(u);
        matchService.invalidateRecommendationCachesAfterCommit();
        return true;
    }

    public PageData<Map<String, Object>> documents(String auth, int pageNum, int pageSize) {
        requireAdmin(auth);
        Page<DocumentFile> source = documents.selectPage(new Page<>(pageNum, pageSize), new QueryWrapper<DocumentFile>().orderByDesc("created_at"));
        Page<Map<String, Object>> page = new Page<>(pageNum, pageSize);
        page.setRecords(source.getRecords().stream().map(this::documentMap).toList());
        page.setTotal(source.getTotal());
        return PageData.of(page);
    }

    public PageData<Map<String, Object>> jobs(String auth, String keyword, String department, String city, String status, int pageNum, int pageSize) {
        requireAdmin(auth);
        int safePageNum = safePageNum(pageNum);
        int safePageSize = safePageSize(pageSize);
        Page<Job> source = jobs.selectPage(new Page<>(safePageNum, safePageSize), jobQuery(keyword, department, city, status).orderByDesc("created_at"));
        Page<Map<String, Object>> page = new Page<>(safePageNum, safePageSize);
        page.setRecords(source.getRecords().stream().map(this::jobMap).toList());
        page.setTotal(source.getTotal());
        return PageData.of(page);
    }

    public Map<String, Object> jobSummary(String auth) {
        requireAdmin(auth);
        long total = jobs.selectCount(null);
        long openCount = countJobsByStatus("OPEN");
        long pendingCount = countJobsByStatus("PENDING");
        long closedCount = countJobsByStatus("CLOSED");
        List<Job> allJobs = jobs.selectList(null);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("isMock", false);
        result.put("dataSource", "jobs realtime aggregation");
        result.put("backendStatus", "basic status summary is derived from jobs.status; JD quality, city/type distributions and operation quality require later backend fields");
        result.put("generatedAt", LocalDateTime.now());
        result.put("total", total);
        result.put("openCount", openCount);
        result.put("pendingCount", pendingCount);
        result.put("closedCount", closedCount);
        result.put("departments", facetRows(allJobs.stream().map(j -> j.department).toList()));
        result.put("cities", facetRows(allJobs.stream().map(j -> j.city).toList()));
        result.put("metrics", List.of(
                metric("totalJobs", "职位总量", total, "实时", "jobs 总量", "blue"),
                metric("openJobs", "招聘中", openCount, "实时", "OPEN 状态职位", "green"),
                metric("pendingJobs", "待审核", pendingCount, pendingCount > 0 ? "需处理" : "实时", "PENDING/WAITING 状态职位", pendingCount > 0 ? "amber" : "green"),
                metric("closedJobs", "已关闭", closedCount, "实时", "CLOSED/OFFLINE 状态职位", "slate")
        ));
        return result;
    }

    public Map<String, Object> jobDetail(String auth, Long jobId) {
        requireAdmin(auth);
        Job job = jobs.findById(jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        Map<String, Object> result = jobMap(job);
        result.put("skillsRaw", readJsonMapList(job.skillsJson));
        return result;
    }

    public Map<String, Object> updateJob(String auth, Long jobId, Map<String, Object> body) throws IOException {
        requireAdmin(auth);
        Job job = jobs.findById(jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        if (body.containsKey("jobName")) {
            job.jobName = required(body, "jobName", "职位名称不能为空");
        }
        if (body.containsKey("department")) job.department = blankToNull(AuthService.str(body, "department"));
        if (body.containsKey("city")) job.city = blankToNull(AuthService.str(body, "city"));
        if (body.containsKey("salaryMin")) job.salaryMin = ResumeService.intVal(body.get("salaryMin"), 0);
        if (body.containsKey("salaryMax")) job.salaryMax = ResumeService.intVal(body.get("salaryMax"), 0);
        if (body.containsKey("educationRequirement")) job.educationRequirement = blankToNull(AuthService.str(body, "educationRequirement"));
        if (body.containsKey("workYearsRequirement")) job.workYearsRequirement = ResumeService.intVal(body.get("workYearsRequirement"), 0);
        if (body.containsKey("jobDescription")) job.jobDescription = blankToNull(AuthService.str(body, "jobDescription"));
        if (body.containsKey("requirements")) job.requirements = blankToNull(AuthService.str(body, "requirements"));
        if (body.containsKey("status")) job.status = normalizeEditableJobStatus(AuthService.str(body, "status"));
        if (body.containsKey("skills")) {
            job.skillsJson = mapper.writeValueAsString(body.getOrDefault("skills", List.of()));
        }
        jobs.save(job);
        graphBuildService.rebuildJobGraph(job.id, valueOrDefault(job.jobName, "未命名职位"), job.skillsJson);
        return jobMap(job);
    }

    public boolean updateJobStatus(String auth, Long jobId, String status) {
        requireAdmin(auth);
        Job job = jobs.findById(jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        job.status = normalizeEditableJobStatus(status);
        jobs.save(job);
        return true;
    }

    public PageData<Map<String, Object>> resumes(String auth, String keyword, String educationLevel, String experience,
                                                 String expectedCity, String parseStatus, int pageNum, int pageSize) {
        requireAdmin(auth);
        int safePageNum = safePageNum(pageNum);
        int safePageSize = safePageSize(pageSize);
        Page<Resume> source = resumes.selectPage(
                new Page<>(safePageNum, safePageSize),
                resumeQuery(keyword, educationLevel, experience, expectedCity, parseStatus).orderByDesc("updated_at")
        );
        Page<Map<String, Object>> page = new Page<>(source.getCurrent(), source.getSize());
        page.setRecords(source.getRecords().stream().map(this::resumeMap).toList());
        page.setTotal(source.getTotal());
        return PageData.of(page);
    }

    public Map<String, Object> resumeSummary(String auth) {
        requireAdmin(auth);
        long total = resumes.selectCount(null);
        long parsedCount = resumes.selectCount(new QueryWrapper<Resume>().isNotNull("document_id"));
        long pendingCount = Math.max(0, total - parsedCount);
        long todayNew = resumes.selectCount(new QueryWrapper<Resume>().ge("updated_at", LocalDate.now().atStartOfDay()));
        double parseRate = total == 0 ? 0 : percentage(parsedCount, total);
        double completionRate = averageResumeCompletion();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("isMock", false);
        result.put("dataSource", "resumes realtime aggregation");
        result.put("backendStatus", "basic list filters and summary aggregation; match scores, review workflow and quality trend require later backend tables");
        result.put("generatedAt", LocalDateTime.now());
        result.put("total", total);
        result.put("parsedCount", parsedCount);
        result.put("pendingCount", pendingCount);
        result.put("todayNew", todayNew);
        result.put("parseSuccessRate", round(parseRate));
        result.put("profileCompletionRate", round(completionRate));
        result.put("skillFacets", skillRanking(resumes.selectList(null).stream().map(r -> r.skillsJson).toList()));
        result.put("metrics", List.of(
                metric("talentTotal", "人才总数", total, "实时", "resumes 总量", "blue"),
                metric("parseSuccessRate", "解析成功率", round(parseRate) + "%", "实时", "document_id 已关联", "green"),
                metric("todayNew", "今日新增", todayNew, "实时", "updated_at 今日", "emerald"),
                metric("pendingReview", "待审核", pendingCount, "需处理", "未关联解析文档", pendingCount > 0 ? "amber" : "green")
        ));
        return result;
    }

    public Map<String, Object> resumeDetail(String auth, Long resumeId) {
        requireAdmin(auth);
        Resume resume = resumes.findById(resumeId).orElseThrow(() -> new AppException(404, "简历不存在"));
        return resumeDetailMap(resume);
    }

    public Map<String, Object> updateResume(String auth, Long resumeId, Map<String, Object> body) throws IOException {
        requireAdmin(auth);
        Resume resume = resumes.findById(resumeId).orElseThrow(() -> new AppException(404, "简历不存在"));
        if (body.containsKey("name")) resume.name = blankToNull(AuthService.str(body, "name"));
        if (body.containsKey("gender")) resume.gender = blankToNull(AuthService.str(body, "gender"));
        if (body.containsKey("age")) resume.age = ResumeService.intVal(body.get("age"), 0);
        if (body.containsKey("phone")) resume.phone = blankToNull(AuthService.str(body, "phone"));
        if (body.containsKey("email")) resume.email = blankToNull(AuthService.str(body, "email"));
        if (body.containsKey("currentCity")) resume.currentCity = blankToNull(AuthService.str(body, "currentCity"));
        if (body.containsKey("expectedCity")) resume.expectedCity = blankToNull(AuthService.str(body, "expectedCity"));
        if (body.containsKey("educationLevel")) resume.educationLevel = blankToNull(AuthService.str(body, "educationLevel"));
        if (body.containsKey("major")) resume.major = blankToNull(AuthService.str(body, "major"));
        if (body.containsKey("workYears")) resume.workYears = ResumeService.intVal(body.get("workYears"), 0);
        if (body.containsKey("expectedPosition")) resume.expectedPosition = blankToNull(AuthService.str(body, "expectedPosition"));
        if (body.containsKey("skills")) {
            resume.skillsJson = mapper.writeValueAsString(normalizeSkillPayload(body.get("skills")));
        }
        if (body.containsKey("experiences")) {
            resume.experiencesJson = mapper.writeValueAsString(body.getOrDefault("experiences", List.of()));
        }
        resume.updatedAt = LocalDateTime.now();
        resumes.save(resume);
        graphBuildService.rebuildResumeGraph(resume.id, valueOrDefault(resume.name, "未命名简历"), resume.skillsJson);
        return resumeDetailMap(resume);
    }

    public boolean deleteResume(String auth, Long resumeId) {
        requireAdmin(auth);
        Resume resume = resumes.findById(resumeId).orElseThrow(() -> new AppException(404, "简历不存在"));
        graphBuildService.deleteGraph("RESUME", resume.id);
        resumes.deleteById(resume.id);
        return true;
    }

    public PageData<Map<String, Object>> enterprises(String auth, String authStatus, int pageNum, int pageSize) {
        requireAdmin(auth);
        Page<Enterprise> source = enterprises.selectPage(new Page<>(pageNum, pageSize), new QueryWrapper<Enterprise>().orderByDesc("updated_at"));
        List<Map<String, Object>> records = source.getRecords().stream()
                .map(this::enterpriseMap)
                .filter(e -> authStatus == null || authStatus.isBlank() || authStatus.equals(e.get("authStatus")))
                .toList();
        Page<Map<String, Object>> page = new Page<>(pageNum, pageSize);
        page.setRecords(records);
        page.setTotal(source.getTotal());
        return PageData.of(page);
    }

    public boolean auditEnterprise(String auth, Long enterpriseId, String authStatus) {
        requireAdmin(auth);
        Enterprise enterprise = enterprises.findById(enterpriseId).orElseThrow(() -> new AppException(404, "企业不存在"));
        User user = users.findById(enterprise.userId).orElseThrow(() -> new AppException(404, "企业账号不存在"));
        String previousStatus = user.status;
        if ("APPROVED".equals(authStatus)) user.status = "ENABLED";
        else if ("REJECTED".equals(authStatus)) user.status = "DISABLED";
        else if ("PENDING".equals(authStatus)) user.status = "PENDING";
        else throw new AppException(400, "审核状态不支持");
        users.save(user);
        if (!Objects.equals(previousStatus, user.status)) matchService.invalidateRecommendationCachesAfterCommit();
        return true;
    }

    public PageData<Map<String, Object>> enterpriseAudits(String auth, String authStatus, int pageNum, int pageSize) {
        requireAdmin(auth);
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.max(1, Math.min(pageSize, 100));
        String normalizedStatus = normalizeEnterpriseAuditStatus(authStatus);
        List<Map<String, Object>> rows = enterprises.selectList(new QueryWrapper<Enterprise>().orderByDesc("updated_at")).stream()
                .map(this::enterpriseAuditRow)
                .filter(row -> normalizedStatus.isBlank() || normalizedStatus.equals(row.get("authStatus")))
                .toList();
        return PageData.fromList(rows, safePageNum, safePageSize);
    }

    public Map<String, Object> enterpriseAuditSummary(String auth) {
        requireAdmin(auth);
        List<Map<String, Object>> rows = enterprises.selectList(new QueryWrapper<Enterprise>().orderByDesc("updated_at")).stream()
                .map(this::enterpriseAuditRow)
                .toList();
        long total = rows.size();
        long approvedCount = rows.stream().filter(row -> "APPROVED".equals(row.get("authStatus"))).count();
        long pendingCount = rows.stream().filter(row -> "PENDING".equals(row.get("authStatus"))).count();
        long rejectedCount = rows.stream().filter(row -> "REJECTED".equals(row.get("authStatus"))).count();
        double passRate = total == 0 ? 0 : percentage(approvedCount, total);
        int healthScore = total == 0 ? 100 : (int) Math.max(0, Math.min(100, Math.round(passRate)));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("isMock", false);
        result.put("dataSource", "enterprises/users realtime aggregation");
        result.put("backendStatus", "enterprise audit summary is derived from enterprise account status; audit_logs and risk model are not introduced yet");
        result.put("generatedAt", LocalDateTime.now());
        result.put("riskCards", List.of(
                metric("enterpriseAuditTotal", "企业审核记录", total, "实时", "基于企业账号状态", "blue"),
                metric("enterpriseAuditPassRate", "合规通过率", round(passRate) + "%", "基于已通过企业", "APPROVED / 全部企业", "green"),
                metric("pendingEnterpriseAudits", "待审核申请", pendingCount, pendingCount > 0 ? "需关注" : "无待办", "PENDING 企业", pendingCount > 0 ? "amber" : "green"),
                metric("enterpriseAuditRisk", "风险预警", rejectedCount, rejectedCount > 0 ? "已驳回" : "暂无高风险", "REJECTED 企业", rejectedCount > 0 ? "red" : "green")
        ));
        result.put("auditLogs", rows.stream().limit(8).toList());
        result.put("riskNetwork", List.of(
                Map.of("name", "数据安全", "tone", "success", "count", 0),
                Map.of("name", "法律合规", "tone", pendingCount > 0 ? "warning" : "success", "count", pendingCount),
                Map.of("name", "隐私保护", "tone", "success", "count", 0),
                Map.of("name", "企业资质", "tone", rejectedCount > 0 ? "error" : "success", "count", rejectedCount)
        ));
        result.put("health", Map.of(
                "score", healthScore,
                "highestRisk", enterpriseHighestRisk(pendingCount, rejectedCount),
                "trend", "实时聚合"
        ));
        result.put("timeline", rows.stream()
                .limit(5)
                .map(row -> Map.<String, Object>of(
                        "time", row.getOrDefault("time", ""),
                        "title", row.getOrDefault("enterpriseName", "-") + "：" + row.getOrDefault("status", "-"),
                        "status", row.getOrDefault("tone", "warning")
                ))
                .toList());
        return result;
    }

    public PageData<Map<String, Object>> securityLogs(String auth, String keyword, String actionType, String status,
                                                      String riskLevel, String dateRange, int pageNum, int pageSize) {
        requireAdmin(auth);
        int safePageNum = safePageNum(pageNum);
        int safePageSize = safePageSize(pageSize);
        Page<SecurityLog> source = securityLogs.selectPage(
                new Page<>(safePageNum, safePageSize),
                securityLogQuery(keyword, actionType, status, riskLevel, dateRange).orderByDesc("occurred_at")
        );
        Page<Map<String, Object>> page = new Page<>(source.getCurrent(), source.getSize());
        page.setRecords(source.getRecords().stream().map(this::securityLogMap).toList());
        page.setTotal(source.getTotal());
        return PageData.of(page);
    }

    public Map<String, Object> securityLogSummary(String auth) {
        requireAdmin(auth);
        LocalDateTime last24h = LocalDateTime.now().minusHours(24);
        long total = securityLogs.selectCount(null);
        long successCount = securityLogs.selectCount(new QueryWrapper<SecurityLog>().eq("status", "SUCCESS"));
        long alertCount = securityLogs.selectCount(new QueryWrapper<SecurityLog>()
                .ge("occurred_at", last24h)
                .and(q -> q.in("status", List.of("FAILED", "BLOCKED")).or().in("risk_level", List.of("HIGH", "CRITICAL"))));
        long activeAdminCount = securityLogs.selectList(new QueryWrapper<SecurityLog>()
                        .select("operator_id", "operator_name")
                        .ge("occurred_at", last24h)
                        .eq("status", "SUCCESS"))
                .stream()
                .map(log -> log.operatorId == null ? valueOrDefault(log.operatorName, "") : String.valueOf(log.operatorId))
                .filter(value -> value != null && !value.isBlank())
                .distinct()
                .count();
        double passRate = total == 0 ? 100 : percentage(successCount, total);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("isMock", false);
        result.put("dataSource", "security_logs");
        result.put("backendStatus", "minimal security log backend; currently records login success/failure and exposes query/summary");
        result.put("generatedAt", LocalDateTime.now());
        result.put("total", total);
        result.put("alertCount", alertCount);
        result.put("activeAdminCount", activeAdminCount);
        result.put("passRate", round(passRate));
        result.put("metrics", List.of(
                metric("securityLogTotal", "日志总数", total, "实时", "security_logs 总量", "blue"),
                metric("securityAlerts", "异常预警", alertCount, alertCount > 0 ? "需处理" : "正常", "最近 24 小时失败/高风险记录", alertCount > 0 ? "red" : "green"),
                metric("activeAdmins", "活跃管理员", activeAdminCount, "最近 24 小时", "成功登录/操作主体", "blue"),
                metric("complianceRate", "合规通过率", round(passRate) + "%", "实时", "SUCCESS / 全部日志", passRate >= 99 ? "green" : "amber")
        ));
        return result;
    }

    public Map<String, Object> overview(String auth) {
        requireAdmin(auth);
        long resumeCount = resumes.selectCount(null);
        long jobCount = jobs.selectCount(null);
        long documentCount = documents.selectCount(null);
        long applicationCount = applications.selectCount(null);
        long todayUploadCount = documents.selectCount(new QueryWrapper<DocumentFile>().ge("created_at", LocalDate.now().atStartOfDay()));
        double avgMatchScore = averageMatchScore();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("userCount", users.selectCount(null));
        result.put("personalUserCount", users.selectCount(new QueryWrapper<User>().eq("user_role", "PERSONAL")));
        result.put("enterpriseUserCount", users.selectCount(new QueryWrapper<User>().eq("user_role", "ENTERPRISE")));
        result.put("enterpriseCount", enterprises.selectCount(null));
        result.put("resumeCount", resumeCount);
        result.put("jobCount", jobCount);
        result.put("documentCount", documentCount);
        result.put("parseTaskCount", documentCount);
        result.put("todayUploadCount", todayUploadCount);
        result.put("todayMatchCount", applicationCount);
        result.put("matchCount", applicationCount);
        result.put("applicationCount", applicationCount);
        result.put("avgMatchScore", round(avgMatchScore));
        result.put("hotSkills", skillRanking(resumes.selectList(null).stream().map(r -> r.skillsJson).toList()));
        result.put("jobDemandRanking", skillRanking(jobs.selectList(null).stream().map(j -> j.skillsJson).toList()));
        return result;
    }

    public Map<String, Object> dashboardTrends(String auth) {
        requireAdmin(auth);
        long userCount = users.selectCount(null);
        long documentCount = documents.selectCount(null);
        long parsedCount = documents.selectCount(new QueryWrapper<DocumentFile>().eq("status", "PARSED"));
        long failedCount = documents.selectCount(new QueryWrapper<DocumentFile>().eq("status", "FAILED"));
        long parsingCount = documents.selectCount(new QueryWrapper<DocumentFile>().eq("status", "PARSING"));
        long pendingCount = documents.selectCount(new QueryWrapper<DocumentFile>().in("status", List.of("UPLOADED", "PENDING")));
        long jobCount = jobs.selectCount(null);
        long activeJobCount = jobs.selectCount(new QueryWrapper<Job>().eq("status", "OPEN"));
        long applicationCount = applications.selectCount(null);
        long disabledUserCount = users.selectCount(new QueryWrapper<User>().eq("status", "DISABLED"));
        long newUsers7d = users.selectCount(new QueryWrapper<User>().ge("created_at", LocalDate.now().minusDays(6).atStartOfDay()));
        long newApplications7d = applications.selectCount(new QueryWrapper<JobApplication>().ge("created_at", LocalDate.now().minusDays(6).atStartOfDay()));
        long parseTotal = parsedCount + failedCount;
        double aiSuccessRate = parseTotal == 0 ? 0 : percentage(parsedCount, parseTotal);
        double avgMatchScore = averageMatchScore();

        List<Map<String, Object>> trendSeries = trendSeries(LocalDate.now(), 30);
        List<Map<String, Object>> health = serviceHealth(aiSuccessRate, parseTotal, failedCount, parsingCount + pendingCount, applicationCount, avgMatchScore);
        long riskCount = failedCount + disabledUserCount;

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("isMock", false);
        result.put("dataSource", "users/documents/resumes/jobs/applications realtime aggregation");
        result.put("backendStatus", "partial realtime aggregation; metrics warehouse, audit log and OS monitoring are not introduced yet");
        result.put("generatedAt", LocalDateTime.now());
        result.put("metrics", List.of(
                metric("registeredUsers", "累计注册用户", userCount, "+" + newUsers7d, "近 7 天新增", "blue"),
                metric("parsedDocuments", "文档 AI 解析量", parsedCount, documentCount + " 总文档", "基于 documents.status 聚合", "green"),
                metric("activeJobs", "在招职位", activeJobCount, jobCount + " 总职位", "OPEN 状态职位", "indigo"),
                metric("matchCalls", "双向匹配调用次数", applicationCount, "+" + newApplications7d, "近 7 天投递/匹配", "emerald")
        ));
        result.put("trendSeries", trendSeries);
        result.put("trendValues", normalizedTrendValues(trendSeries));
        result.put("aiSuccessRate", round(aiSuccessRate));
        result.put("riskCount", riskCount);
        result.put("serviceHealth", health);
        result.put("health", health);
        result.put("activities", dashboardActivities());
        return result;
    }

    public Map<String, Object> operationReport(String auth) {
        return dashboardReport(auth, "operation");
    }

    public Map<String, Object> graphReport(String auth) {
        return dashboardReport(auth, "graph");
    }

    private Map<String, Object> dashboardReport(String auth, String reportType) {
        requireAdmin(auth);
        Map<String, Object> context = reportContext(auth, reportType);
        try {
            Map<String, Object> report = aiParseClient.adminReport(reportType, context);
            report.putIfAbsent("title", "graph".equals(reportType) ? "能力图谱实体报告" : "平台运营报告");
            report.put("reportType", reportType);
            report.put("generatedAt", LocalDateTime.now());
            return report;
        } catch (IOException ex) {
            throw new AppException(1003, "管理员报告生成失败");
        }
    }

    private Map<String, Object> reportContext(String auth, String reportType) {
        Map<String, Object> overviewData = overview(auth);
        Map<String, Object> trendsData = dashboardTrends(auth);
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("reportType", reportType);
        context.put("generatedAt", LocalDateTime.now());
        context.put("overview", overviewData);
        context.put("dashboardTrends", trendsData);
        context.put("aiTaskSummary", aiTaskSummary(auth));
        context.put("resumeSummary", resumeSummary(auth));
        context.put("jobSummary", jobSummary(auth));
        context.put("enterpriseAuditSummary", enterpriseAuditSummary(auth));
        context.put("securityLogSummary", securityLogSummary(auth));
        if ("graph".equals(reportType)) {
            context.put("hotSkills", overviewData.getOrDefault("hotSkills", List.of()));
            context.put("jobDemandRanking", overviewData.getOrDefault("jobDemandRanking", List.of()));
            context.put("serviceHealth", trendsData.getOrDefault("serviceHealth", List.of()));
            context.put("matchTraceOverview", matchTraceOverview(auth, 3));
        }
        return context;
    }

    public List<Map<String, Object>> parseTasks(String auth, int limit) {
        requireAdmin(auth);
        int safeLimit = Math.max(1, Math.min(limit, 100));
        return documents.selectPage(new Page<>(1, safeLimit), new QueryWrapper<DocumentFile>().orderByDesc("created_at")).getRecords().stream()
                .map(this::parseTaskMap)
                .toList();
    }

    public PageData<Map<String, Object>> aiTasks(String auth, String status, String documentType, int pageNum, int pageSize) {
        requireAdmin(auth);
        int safePageSize = Math.max(1, Math.min(pageSize, 100));
        QueryWrapper<DocumentFile> wrapper = new QueryWrapper<>();
        List<String> dbStatuses = normalizeTaskStatuses(status);
        if (!dbStatuses.isEmpty()) {
            wrapper.in("status", dbStatuses);
        }
        String dbDocumentType = normalizeTaskDocumentType(documentType);
        if (!dbDocumentType.isBlank()) {
            wrapper.eq("document_type", dbDocumentType);
        }

        Page<DocumentFile> source = documents.selectPage(new Page<>(Math.max(pageNum, 1), safePageSize), wrapper.orderByDesc("created_at"));
        Page<Map<String, Object>> page = new Page<>(source.getCurrent(), source.getSize());
        page.setRecords(source.getRecords().stream().map(this::parseTaskMap).toList());
        page.setTotal(source.getTotal());
        return PageData.of(page);
    }

    public Map<String, Object> aiTaskSummary(String auth) {
        requireAdmin(auth);
        long total = documents.selectCount(null);
        long parsedCount = documents.selectCount(new QueryWrapper<DocumentFile>().eq("status", "PARSED"));
        long failedCount = documents.selectCount(new QueryWrapper<DocumentFile>().eq("status", "FAILED"));
        long parsingCount = documents.selectCount(new QueryWrapper<DocumentFile>().eq("status", "PARSING"));
        long pendingCount = documents.selectCount(new QueryWrapper<DocumentFile>().in("status", List.of("UPLOADED", "PENDING")));
        long activeCount = parsingCount + pendingCount;
        long completedCount = parsedCount + failedCount;
        double successRate = completedCount == 0 ? 0 : percentage(parsedCount, completedCount);
        double averageDurationSeconds = averageParseDurationSeconds(documents.selectList(null));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("isMock", false);
        result.put("dataSource", "documents.status/documents.parsed_at realtime aggregation");
        result.put("backendStatus", "documents adapter; model latency, retry history and raw result snapshots require ai_task_records later");
        result.put("generatedAt", LocalDateTime.now());
        result.put("total", total);
        result.put("queuedCount", pendingCount);
        result.put("parsingCount", parsingCount);
        result.put("activeCount", activeCount);
        result.put("successCount", parsedCount);
        result.put("failedCount", failedCount);
        result.put("successRate", round(successRate));
        result.put("averageDurationMs", Math.round(averageDurationSeconds * 1000));
        result.put("averageDuration", formatSeconds(averageDurationSeconds));
        result.put("taskMetrics", List.of(
                taskMetric("activeTasks", "队列处理中", activeCount, "实时", "PARSING/PENDING", activeCount > 0 ? "amber" : "green", null),
                taskMetric("successRate", "解析成功率", round(successRate) + "%", "实时", "基于已完成任务", "green", round(successRate) + "%"),
                taskMetric("averageDuration", "平均解析耗时", formatSeconds(averageDurationSeconds), "实时", "基于 parsed_at-created_at", "blue", null)
        ));
        result.put("pagination", Map.of("total", total));
        result.put("modelStats", List.of());
        return result;
    }

    public Map<String, Object> aiTaskDetail(String auth, String taskId) {
        requireAdmin(auth);
        DocumentFile document = documents.findById(resolveTaskDocumentId(taskId)).orElseThrow(() -> new AppException(404, "AI 任务不存在"));
        Map<String, Object> result = parseTaskMap(document);
        result.put("model", "documents-adapter");
        result.put("retryCount", 0);
        result.put("rawJson", Map.of(
                "documentId", document.id,
                "documentType", valueOrDefault(document.documentType, ""),
                "status", valueOrDefault(document.status, ""),
                "parseError", valueOrDefault(document.parseError, "")
        ));
        result.put("steps", parseTaskSteps(document));
        result.put("isMock", false);
        result.put("backendStatus", "documents projection; retry history/model/result snapshot require ai_task_records later");
        return result;
    }

    public Map<String, Object> retryAiTask(String auth, String taskId) throws IOException {
        requireAdmin(auth);
        Long documentId = resolveTaskDocumentId(taskId);
        documents.findById(documentId).orElseThrow(() -> new AppException(404, "AI 任务不存在"));
        documentService.parse(auth, documentId);
        return aiTaskDetail(auth, taskId);
    }

    public Map<String, Object> matchTraceOverview(String auth, int limit) {
        requireAdmin(auth);
        int safeLimit = Math.max(1, Math.min(limit, 5));
        List<Map<String, Object>> rows = realtimeMatchRows(30, 30);
        rows.sort(Comparator.comparingDouble((Map<String, Object> row) -> doubleValue(row.get("matchScore"))).reversed());

        List<Map<String, Object>> successCases = rows.stream()
                .limit(safeLimit)
                .map(this::matchSuccessCase)
                .toList();
        Map<String, Object> diagnostics = rows.stream()
                .filter(this::hasTraceIssue)
                .min(Comparator.comparingDouble(row -> doubleValue(row.get("matchScore"))))
                .map(this::matchDiagnosticCase)
                .orElse(emptyMatchDiagnostic());
        double avgScore = rows.stream()
                .mapToDouble(row -> doubleValue(row.get("matchScore")))
                .average()
                .orElse(0);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("isMock", false);
        result.put("dataSource", "MatchService.score realtime adapter");
        result.put("backendStatus", "realtime score explanation; match_records/match_traces persistence is not introduced yet");
        result.put("generatedAt", LocalDateTime.now());
        result.put("score", round(avgScore));
        result.put("algorithmConfig", algorithmGovernanceService.currentConfig());
        result.put("successCases", successCases);
        result.put("diagnostics", diagnostics);
        result.put("traceCount", rows.size());
        return result;
    }
    public Map<String, Object> v2AlgorithmConfig(String auth) {
        requireAdmin(auth);
        return algorithmGovernanceService.currentConfig();
    }

    public Map<String, Object> updateV2AlgorithmConfig(String auth, Map<String, Object> body) {
        User operator = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(operator, "ADMIN");
        return algorithmGovernanceService.update(body, operator.id);
    }

    public Map<String, Object> resetV2AlgorithmConfig(String auth) {
        User operator = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(operator, "ADMIN");
        return algorithmGovernanceService.reset(operator.id);
    }
    public Map<String, Object> matchTraceTuningSuggestions(String auth) {
        requireAdmin(auth);
        List<Map<String, Object>> rows = realtimeMatchRows(30, 30);
        rows.sort(Comparator.comparingDouble((Map<String, Object> row) -> doubleValue(row.get("matchScore"))));

        Map<String, Long> missingSkillCounts = new LinkedHashMap<>();
        Map<String, Integer> weakDimensionCounts = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            for (String skill : stringList(row.get("missingSkills"))) {
                missingSkillCounts.merge(skill, 1L, Long::sum);
            }
            Object dimensions = row.get("dimensionScores");
            if (dimensions instanceof Map<?, ?> map) {
                for (Object value : map.values()) {
                    if (value instanceof Map<?, ?> dimension && doubleValue(dimension.get("score")) < 75) {
                        String name = objectText(dimension.get("name"), "匹配维度");
                        weakDimensionCounts.merge(name, 1, Integer::sum);
                    }
                }
            }
        }

        double avgScore = rows.stream().mapToDouble(row -> doubleValue(row.get("matchScore"))).average().orElse(0);
        List<Map<String, Object>> suggestions = new ArrayList<>();
        if (!rows.isEmpty()) {
            missingSkillCounts.entrySet().stream()
                    .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                    .limit(3)
                    .forEach(entry -> suggestions.add(tuningSuggestion(
                            "提高关键技能识别权重",
                            "当前样本中 " + entry.getKey() + " 缺失出现 " + entry.getValue() + " 次。建议优先检查岗位技能配置、候选人技能同义词和相关学习成果识别。",
                            "high")));
            weakDimensionCounts.entrySet().stream()
                    .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                    .limit(3)
                    .forEach(entry -> suggestions.add(tuningSuggestion(
                            "关注低分维度: " + entry.getKey(),
                            "该维度在当前样本中低于 75 分共 " + entry.getValue() + " 次。建议结合业务侧重要性调整维度权重，或补充对应字段的解析质量。",
                            entry.getValue() >= 5 ? "high" : "medium")));
            if (avgScore < 70) {
                suggestions.add(tuningSuggestion("整体匹配分偏低",
                        "当前可计算样本平均分为 " + round(avgScore) + "。建议先排查简历/JD 解析字段完整性，再调整维度权重。",
                        "high"));
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("isMock", false);
        result.put("generatedAt", LocalDateTime.now());
        result.put("dataSource", "MatchService realtime rows");
        result.put("sampleCount", rows.size());
        result.put("averageScore", round(avgScore));
        result.put("algorithmConfig", algorithmGovernanceService.currentConfig());
        result.put("suggestions", suggestions.stream().limit(6).toList());
        return result;
    }

    public Map<String, Object> matchTraceDetail(String auth, String traceId) {
        requireAdmin(auth);
        Long[] ids = parseTraceIds(traceId);
        Resume resume = resumes.findById(ids[0]).orElseThrow(() -> new AppException(404, "溯源简历不存在"));
        Job job = jobs.findById(ids[1]).orElseThrow(() -> new AppException(404, "溯源职位不存在"));

        Map<String, Object> result = new LinkedHashMap<>(matchService.score(resume, job));
        result.put("traceId", traceIdFor(resume.id, job.id));
        result.put("finalScore", result.get("matchScore"));
        result.put("algorithmConfig", result.getOrDefault("algorithmConfig", algorithmGovernanceService.currentConfig()));
        result.put("steps", matchTraceSteps(result));
        result.put("featureVectorSummary", matchFeatureVectorSummary(result));
        result.put("isMock", false);
        result.put("dataSource", "MatchService.score realtime adapter");
        result.put("backendStatus", "realtime trace view; no persisted trace snapshot");
        return result;
    }

    private List<Map<String, Object>> realtimeMatchRows(int resumeLimit, int jobLimit) {
        List<Map<String, Object>> rows = new ArrayList<>();
        List<String> seenPairs = new ArrayList<>();

        applications.selectPage(new Page<>(1, 50), new QueryWrapper<JobApplication>().orderByDesc("created_at")).getRecords()
                .forEach(application -> {
                    if (application.resumeId == null || application.jobId == null) return;
                    resumes.findById(application.resumeId).ifPresent(resume ->
                            jobs.findById(application.jobId).ifPresent(job ->
                                    appendMatchRow(rows, seenPairs, resume, job, "applications")));
                });

        List<Resume> resumeRows = resumes.selectPage(new Page<>(1, resumeLimit), new QueryWrapper<Resume>().orderByDesc("updated_at")).getRecords();
        List<Job> jobRows = jobs.selectPage(new Page<>(1, jobLimit), new QueryWrapper<Job>().eq("status", "OPEN").orderByDesc("created_at")).getRecords();
        for (Resume resume : resumeRows) {
            for (Job job : jobRows) {
                if (rows.size() >= 80) return rows;
                appendMatchRow(rows, seenPairs, resume, job, "resumes/jobs realtime sample");
            }
        }
        return rows;
    }

    private void appendMatchRow(List<Map<String, Object>> rows, List<String> seenPairs, Resume resume, Job job, String source) {
        if (resume == null || job == null || resume.id == null || job.id == null) return;
        String pairKey = resume.id + ":" + job.id;
        if (seenPairs.contains(pairKey)) return;
        seenPairs.add(pairKey);
        try {
            Map<String, Object> row = new LinkedHashMap<>(matchService.score(resume, job));
            row.put("traceId", traceIdFor(resume.id, job.id));
            row.put("traceSource", source);
            rows.add(row);
        } catch (RuntimeException ignored) {
            // Skip malformed legacy records so one bad resume/JD does not break the admin overview.
        }
    }

    private Map<String, Object> matchSuccessCase(Map<String, Object> source) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("traceId", source.get("traceId"));
        row.put("resumeId", source.get("resumeId"));
        row.put("jobId", source.get("jobId"));
        row.put("title", objectText(source.get("jobName"), "未命名职位"));
        row.put("candidate", objectText(source.get("name"), "未命名候选人"));
        row.put("candidateId", String.valueOf(source.getOrDefault("resumeId", "-")));
        row.put("score", percent(source.get("matchScore")));
        row.put("tags", matchTraceTags(source));
        return row;
    }

    private List<Map<String, Object>> matchTraceTags(Map<String, Object> source) {
        List<Map<String, Object>> tags = new ArrayList<>();
        for (Map<String, Object> detail : mapList(source.get("matchedSkillDetails"))) {
            if (tags.size() >= 4) break;
            double score = doubleValue(detail.get("score"));
            tags.add(traceTag(objectText(detail.get("skillName"), "能力项"), percent(score), score >= 75 ? "success" : "warning"));
        }
        if (tags.isEmpty()) {
            for (String skill : stringList(source.get("matchedSkills"))) {
                if (tags.size() >= 3) break;
                tags.add(traceTag(skill, null, "success"));
            }
        }
        String city = objectText(source.get("city"), "");
        if (!city.isBlank() && tags.size() < 4) {
            tags.add(traceTag(city, null, "neutral"));
        }
        return tags;
    }

    private static Map<String, Object> traceTag(String label, Integer value, String tone) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("label", label);
        if (value != null) row.put("value", value + "%");
        row.put("tone", tone);
        return row;
    }

    private boolean hasTraceIssue(Map<String, Object> source) {
        if (!stringList(source.get("missingSkills")).isEmpty()) return true;
        if (doubleValue(source.get("matchScore")) < 75) return true;
        Object dimensions = source.get("dimensionScores");
        if (dimensions instanceof Map<?, ?> map) {
            for (Object value : map.values()) {
                if (value instanceof Map<?, ?> dimension && doubleValue(dimension.get("score")) < 75) {
                    return true;
                }
            }
        }
        return false;
    }

    private Map<String, Object> matchDiagnosticCase(Map<String, Object> source) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("traceId", source.get("traceId"));
        row.put("resumeId", source.get("resumeId"));
        row.put("jobId", source.get("jobId"));
        row.put("job", objectText(source.get("jobName"), "未命名职位"));
        row.put("candidate", objectText(source.get("name"), "未命名候选人"));
        row.put("score", percent(source.get("matchScore")));
        row.put("issues", traceIssues(source, 4));
        return row;
    }

    private Map<String, Object> emptyMatchDiagnostic() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("traceId", "-");
        row.put("job", "-");
        row.put("candidate", "-");
        row.put("issues", List.of());
        return row;
    }

    private List<Map<String, Object>> traceIssues(Map<String, Object> source, int limit) {
        List<Map<String, Object>> issues = new ArrayList<>();
        for (Map<String, Object> detail : mapList(source.get("missingSkillDetails"))) {
            if (issues.size() >= limit) return issues;
            int value = percent(detail.get("score"));
            String skillName = objectText(detail.get("skillName"), "岗位能力");
            String suggestion = objectText(detail.get("suggestion"), "候选能力未覆盖岗位要求。");
            issues.add(traceIssue("要求: " + skillName, value < 30 ? "失败" : "部分匹配", value, value < 30 ? "error" : "warning", suggestion));
        }

        Object dimensions = source.get("dimensionScores");
        if (dimensions instanceof Map<?, ?> map) {
            for (Object value : map.values()) {
                if (issues.size() >= limit) return issues;
                if (value instanceof Map<?, ?> dimension) {
                    int score = percent(dimension.get("score"));
                    if (score < 75) {
                        String name = objectText(dimension.get("name"), "匹配维度");
                        issues.add(traceIssue(name, score < 60 ? "失败" : "部分匹配", score, score < 60 ? "error" : "warning", "该维度得分 " + score + "%，影响最终匹配推荐。"));
                    }
                }
            }
        }

        if (issues.isEmpty()) {
            int score = percent(source.get("matchScore"));
            issues.add(traceIssue("综合评分", score < 75 ? "需关注" : "可解释", score, score < 75 ? "warning" : "info", objectText(source.get("reason"), "暂无明显偏离项。")));
        }
        return issues;
    }

    private static Map<String, Object> traceIssue(String requirement, String status, int value, String tone, String detail) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("requirement", requirement);
        row.put("status", status);
        row.put("value", value);
        row.put("tone", tone);
        row.put("detail", detail);
        return row;
    }

    private static Map<String, Object> tuningSuggestion(String title, String detail, String priority) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("title", title);
        row.put("detail", detail);
        row.put("priority", priority);
        row.put("priorityText", switch (priority) {
            case "high" -> "高";
            case "medium" -> "中";
            default -> "低";
        });
        return row;
    }

    private static List<Map<String, Object>> matchTraceSteps(Map<String, Object> source) {
        List<Map<String, Object>> steps = new ArrayList<>();
        List<String> matchedSkills = stringList(source.get("matchedSkills"));
        List<String> missingSkills = stringList(source.get("missingSkills"));
        steps.add(traceStep("文档解析", "completed", "简历与职位结构化字段已读取"));
        steps.add(traceStep("能力识别", "completed", matchedSkills.isEmpty() ? "未发现明确技能命中" : "命中 " + String.join("、", matchedSkills.stream().limit(5).toList())));
        steps.add(traceStep("证据链聚合", "completed", "生成 " + mapList(source.get("evidences")).size() + " 条规则/文本证据"));
        steps.add(traceStep("分数加权", "completed", "最终得分 " + objectText(source.get("matchScore"), "0") + " 分"));
        steps.add(traceStep("偏离诊断", missingSkills.isEmpty() ? "completed" : "warning", missingSkills.isEmpty() ? "暂无明显缺失能力" : "缺失 " + String.join("、", missingSkills.stream().limit(5).toList())));
        return steps;
    }

    private static Map<String, Object> traceStep(String name, String status, String detail) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", name);
        row.put("status", status);
        row.put("detail", detail);
        return row;
    }

    private static Map<String, Object> matchFeatureVectorSummary(Map<String, Object> source) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("matchedSkills", stringList(source.get("matchedSkills")).stream().limit(8).toList());
        row.put("missingSkills", stringList(source.get("missingSkills")).stream().limit(8).toList());
        row.put("dimensionScores", source.get("dimensionScores"));
        row.put("evidenceCount", mapList(source.get("evidences")).size());
        return row;
    }

    private static String traceIdFor(Long resumeId, Long jobId) {
        return "TR-R" + String.format(Locale.ROOT, "%06d", resumeId == null ? 0 : resumeId)
                + "-J" + String.format(Locale.ROOT, "%06d", jobId == null ? 0 : jobId);
    }

    private static Long[] parseTraceIds(String traceId) {
        if (traceId == null || traceId.isBlank()) {
            throw new AppException(400, "溯源 ID 不能为空");
        }
        String value = traceId.trim();
        if (value.contains(":")) {
            String[] parts = value.split(":");
            if (parts.length == 2) return new Long[]{parseTraceLong(parts[0]), parseTraceLong(parts[1])};
        }
        Long resumeId = null;
        Long jobId = null;
        for (String part : value.toUpperCase(Locale.ROOT).split("-")) {
            if (part.startsWith("R") && part.length() > 1) resumeId = parseTraceLong(part.substring(1));
            if (part.startsWith("J") && part.length() > 1) jobId = parseTraceLong(part.substring(1));
        }
        if (resumeId == null || jobId == null) {
            throw new AppException(400, "溯源 ID 格式不支持");
        }
        return new Long[]{resumeId, jobId};
    }

    private static Long parseTraceLong(String value) {
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            throw new AppException(400, "溯源 ID 格式不支持");
        }
    }

    private static List<Map<String, Object>> mapList(Object value) {
        if (!(value instanceof List<?> source)) return List.of();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object item : source) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> row = new LinkedHashMap<>();
                map.forEach((k, v) -> row.put(String.valueOf(k), v));
                rows.add(row);
            }
        }
        return rows;
    }

    private List<Map<String, Object>> readJsonMapList(String json) {
        try {
            return mapper.readValue(ResumeService.nullToEmptyJson(json), new TypeReference<List<Map<String, Object>>>() {});
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private static List<Map<String, Object>> normalizeSkillPayload(Object value) {
        if (value instanceof String text) {
            return skillNamesFromText(text).stream()
                    .map(name -> Map.<String, Object>of("skillName", name, "level", 60))
                    .toList();
        }
        if (!(value instanceof List<?> source)) return List.of();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object item : source) {
            if (item instanceof Map<?, ?> map) {
                String name = objectText(map.containsKey("skillName") ? map.get("skillName") : map.get("name"), "");
                if (!name.isBlank()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("skillName", name);
                    row.put("level", map.containsKey("level") ? map.get("level") : map.containsKey("weight") ? map.get("weight") : 60);
                    row.put("category", objectText(map.get("category"), ""));
                    row.put("description", objectText(map.get("description"), ""));
                    rows.add(row);
                }
            } else {
                String name = objectText(item, "");
                if (!name.isBlank()) rows.add(Map.of("skillName", name, "level", 60));
            }
        }
        return rows;
    }

    private static List<String> skillNamesFromText(String text) {
        if (text == null || text.isBlank()) return List.of();
        return List.of(text.split("[,，;；\\n\\r]+")).stream()
                .map(String::trim)
                .filter(name -> !name.isBlank())
                .distinct()
                .toList();
    }

    private static List<String> stringList(Object value) {
        if (!(value instanceof List<?> source)) return List.of();
        return source.stream()
                .map(item -> objectText(item, ""))
                .filter(text -> !text.isBlank())
                .toList();
    }

    private static int percent(Object value) {
        return (int) Math.max(0, Math.min(100, Math.round(doubleValue(value))));
    }

    private static double doubleValue(Object value) {
        Double number = numberValue(value);
        return number == null ? 0 : number;
    }

    private static String objectText(Object value, String defaultValue) {
        if (value == null) return defaultValue;
        String text = String.valueOf(value);
        return text.isBlank() || "null".equalsIgnoreCase(text) ? defaultValue : text;
    }

    private List<Map<String, Object>> trendSeries(LocalDate today, int days) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = days - 1; i >= 0; i--) {
            LocalDate date = today.minusDays(i);
            LocalDateTime start = date.atStartOfDay();
            LocalDateTime end = date.plusDays(1).atStartOfDay();
            long newUsers = users.selectCount(new QueryWrapper<User>().ge("created_at", start).lt("created_at", end));
            long uploads = documents.selectCount(new QueryWrapper<DocumentFile>().ge("created_at", start).lt("created_at", end));
            long parsed = documents.selectCount(new QueryWrapper<DocumentFile>().eq("status", "PARSED").ge("parsed_at", start).lt("parsed_at", end));
            long newJobs = jobs.selectCount(new QueryWrapper<Job>().ge("created_at", start).lt("created_at", end));
            long matches = applications.selectCount(new QueryWrapper<JobApplication>().ge("created_at", start).lt("created_at", end));

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", date.toString());
            row.put("newUsers", newUsers);
            row.put("documentUploads", uploads);
            row.put("parsedDocuments", parsed);
            row.put("newJobs", newJobs);
            row.put("matchCalls", matches);
            row.put("activityCount", newUsers + uploads + parsed + newJobs + matches);
            rows.add(row);
        }
        return rows;
    }

    private List<Integer> normalizedTrendValues(List<Map<String, Object>> rows) {
        long max = rows.stream()
                .map(row -> (Number) row.getOrDefault("activityCount", 0))
                .mapToLong(Number::longValue)
                .max()
                .orElse(0);
        if (max == 0) return rows.stream().map(row -> 0).toList();
        return rows.stream()
                .map(row -> (Number) row.getOrDefault("activityCount", 0))
                .map(value -> (int) Math.round(20 + value.doubleValue() * 80 / max))
                .toList();
    }

    private List<Map<String, Object>> serviceHealth(double aiSuccessRate, long parseTotal, long failedCount, long queuedCount,
                                                    long applicationCount, double avgMatchScore) {
        List<Map<String, Object>> health = new ArrayList<>();
        if (parseTotal == 0) {
            health.add(healthItem("AI 解析服务", "暂无任务", "0 个任务", "info", "documents.status"));
        } else {
            String tone = failedCount == 0 ? "success" : aiSuccessRate >= 90 ? "warning" : "danger";
            String status = failedCount == 0 ? "正常" : aiSuccessRate >= 90 ? "关注" : "异常";
            health.add(healthItem("AI 解析服务", status, round(aiSuccessRate) + "%", tone, "documents.status"));
        }
        health.add(healthItem("任务队列", queuedCount > 0 ? "处理中" : "空闲", String.valueOf(queuedCount), queuedCount > 0 ? "warning" : "success", "documents.status"));
        health.add(healthItem("推荐引擎", applicationCount > 0 ? "有调用" : "暂无调用", applicationCount > 0 ? round(avgMatchScore) + " 分" : "0 次", applicationCount > 0 ? "success" : "info", "applications.match_score"));
        health.add(healthItem("核心业务 API", "可用", "实时聚合", "success", "backend aggregation"));
        return health;
    }

    private double averageMatchScore() {
        return applications.selectObjs(new QueryWrapper<JobApplication>().select("match_score").isNotNull("match_score")).stream()
                .map(AdminService::numberValue)
                .filter(Objects::nonNull)
                .mapToDouble(Double::doubleValue)
                .average()
                .orElse(0);
    }

    private List<Map<String, Object>> dashboardActivities() {
        List<Map<String, Object>> rows = new ArrayList<>();
        users.selectPage(new Page<>(1, 5), new QueryWrapper<User>().orderByDesc("created_at")).getRecords()
                .forEach(user -> rows.add(activity(user.createdAt, "NEW_USER", "新用户 \"" + displayName(user) + "\" 完成注册", "Success", "USR-" + user.id, "success")));
        documents.selectPage(new Page<>(1, 5), new QueryWrapper<DocumentFile>().orderByDesc("created_at")).getRecords()
                .forEach(document -> rows.add(activity(document.parsedAt == null ? document.createdAt : document.parsedAt,
                        "AI_PARSE", documentActivityTitle(document), "FAILED".equals(document.status) ? "Warning" : "Success", "DOC-" + document.id,
                        "FAILED".equals(document.status) ? "warning" : "success")));
        jobs.selectPage(new Page<>(1, 5), new QueryWrapper<Job>().orderByDesc("created_at")).getRecords()
                .forEach(job -> rows.add(activity(job.createdAt, "JOB", "职位 \"" + valueOrDefault(job.jobName, "未命名职位") + "\" 已进入职位池", "Success", "JOB-" + job.id, "success")));
        applications.selectPage(new Page<>(1, 5), new QueryWrapper<JobApplication>().select("id", "created_at").orderByDesc("created_at")).getRecords()
                .forEach(application -> rows.add(activity(application.createdAt, "MATCH", "生成一次岗位匹配/投递记录", "Success", "APP-" + application.id, "success")));

        rows.sort(Comparator.comparing((Map<String, Object> row) -> (LocalDateTime) row.getOrDefault("sortTime", LocalDateTime.MIN)).reversed());
        return rows.stream().limit(8).map(row -> {
            Map<String, Object> cleaned = new LinkedHashMap<>(row);
            cleaned.remove("sortTime");
            return cleaned;
        }).toList();
    }

    private QueryWrapper<SecurityLog> securityLogQuery(String keyword, String actionType, String status, String riskLevel, String dateRange) {
        QueryWrapper<SecurityLog> wrapper = new QueryWrapper<>();
        String normalizedActionType = normalizeSecurityActionType(actionType);
        String normalizedStatus = normalizeSecurityStatus(status);
        String normalizedRiskLevel = normalizeSecurityRiskLevel(riskLevel);
        if (!normalizedActionType.isBlank()) wrapper.eq("action_type", normalizedActionType);
        if (!normalizedStatus.isBlank()) wrapper.eq("status", normalizedStatus);
        if (!normalizedRiskLevel.isBlank()) wrapper.eq("risk_level", normalizedRiskLevel);
        LocalDateTime startTime = securityLogStartTime(dateRange);
        if (startTime != null) wrapper.ge("occurred_at", startTime);
        if (keyword != null && !keyword.isBlank()) {
            String value = keyword.trim();
            if (isLong(value)) {
                long id = Long.parseLong(value);
                wrapper.and(q -> q.like("operator_name", value)
                        .or().like("action", value)
                        .or().like("ip_address", value)
                        .or().like("client_env", value)
                        .or().eq("operator_id", id));
            } else {
                wrapper.and(q -> q.like("operator_name", value)
                        .or().like("action", value)
                        .or().like("ip_address", value)
                        .or().like("client_env", value));
            }
        }
        return wrapper;
    }

    private Map<String, Object> securityLogMap(SecurityLog log) {
        String actor = valueOrDefault(log.operatorName, log.operatorId == null ? "Unknown" : "User-" + log.operatorId);
        String status = valueOrDefault(log.status, "SUCCESS").toUpperCase(Locale.ROOT);
        String riskLevel = valueOrDefault(log.riskLevel, "LOW").toUpperCase(Locale.ROOT);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", log.id);
        row.put("time", formatDateTime(log.occurredAt));
        row.put("occurredAt", log.occurredAt);
        row.put("actor", actor);
        row.put("operator", actor);
        row.put("operatorId", log.operatorId);
        row.put("initials", initials(actor));
        row.put("actionType", valueOrDefault(log.actionType, "AUTH"));
        row.put("action", valueOrDefault(log.action, "-"));
        row.put("ip", valueOrDefault(log.ipAddress, "-"));
        row.put("ipAddress", valueOrDefault(log.ipAddress, "-"));
        row.put("client", valueOrDefault(log.clientEnv, "-"));
        row.put("clientEnv", valueOrDefault(log.clientEnv, "-"));
        row.put("status", status);
        row.put("statusText", securityStatusText(status));
        row.put("riskLevel", riskLevel);
        row.put("riskLevelText", securityRiskLevelText(riskLevel));
        row.put("level", securityLevel(status, riskLevel));
        row.put("detail", valueOrDefault(log.detail, ""));
        row.put("isMock", false);
        row.put("dataSource", "security_logs");
        return row;
    }

    private static LocalDateTime securityLogStartTime(String dateRange) {
        if (dateRange == null || dateRange.isBlank()) return null;
        String value = dateRange.trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case "TODAY", "DAY" -> LocalDate.now().atStartOfDay();
            case "30D", "LAST_30_DAYS" -> LocalDate.now().minusDays(29).atStartOfDay();
            case "7D", "LAST_7_DAYS" -> LocalDate.now().minusDays(6).atStartOfDay();
            default -> null;
        };
    }

    private static String normalizeSecurityActionType(String actionType) {
        if (actionType == null || actionType.isBlank()) return "";
        String value = actionType.trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case "ALL", "全部类型" -> "";
            case "LOGIN", "SYSTEM_LOGIN" -> "AUTH";
            case "DATA_CHANGE" -> "DATA";
            case "PERMISSION_CHANGE" -> "PERMISSION";
            case "DOWNLOAD" -> "FILE";
            case "SENSITIVE_OPERATION" -> "SENSITIVE";
            default -> value;
        };
    }

    private static String normalizeSecurityStatus(String status) {
        if (status == null || status.isBlank()) return "";
        String value = status.trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case "ALL", "全部状态" -> "";
            case "FAIL" -> "FAILED";
            default -> value;
        };
    }

    private static String normalizeSecurityRiskLevel(String riskLevel) {
        if (riskLevel == null || riskLevel.isBlank()) return "";
        String value = riskLevel.trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case "ALL", "全部风险" -> "";
            default -> value;
        };
    }

    private static String securityLevel(String status, String riskLevel) {
        if ("BLOCKED".equals(status) || "FAILED".equals(status)) return "blocked";
        if ("HIGH".equals(riskLevel) || "CRITICAL".equals(riskLevel)) return "blocked";
        return "success";
    }

    private static String securityStatusText(String status) {
        return switch (status == null ? "" : status) {
            case "BLOCKED" -> "Blocked";
            case "FAILED" -> "Failed";
            default -> "Success";
        };
    }

    private static String securityRiskLevelText(String riskLevel) {
        return switch (riskLevel == null ? "" : riskLevel) {
            case "CRITICAL" -> "严重";
            case "HIGH" -> "高";
            case "MEDIUM" -> "中";
            default -> "低";
        };
    }

    private static String initials(String value) {
        String compact = value == null ? "" : value.replaceAll("\\s+", "");
        if (compact.isBlank()) return "NA";
        return compact.substring(0, Math.min(2, compact.length())).toUpperCase(Locale.ROOT);
    }

    private static boolean isLong(String value) {
        try {
            Long.parseLong(value);
            return true;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    private void requireAdmin(String auth) {
        AuthSupport.requireRole(AuthSupport.requireUser(auth, users), "ADMIN");
    }

    private void ensureCanChangeEnabledAdmin(User user, String nextRole, String nextStatus) {
        if (!"ADMIN".equals(user.userRole) || !"ENABLED".equals(user.status)) return;
        if ("ADMIN".equals(nextRole) && "ENABLED".equals(nextStatus)) return;
        long remainingEnabledAdmins = users.selectCount(new QueryWrapper<User>()
                .eq("user_role", "ADMIN")
                .eq("status", "ENABLED")
                .ne("id", user.id));
        if (remainingEnabledAdmins < 1) {
            throw new AppException(400, "至少保留一个启用的管理员账号");
        }
    }

    private QueryWrapper<Resume> resumeQuery(String keyword, String educationLevel, String experience,
                                             String expectedCity, String parseStatus) {
        QueryWrapper<Resume> wrapper = new QueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            String value = keyword.trim();
            wrapper.and(q -> q.like("name", value)
                    .or().like("email", value)
                    .or().like("phone", value)
                    .or().like("major", value)
                    .or().like("expected_position", value));
        }
        if (educationLevel != null && !educationLevel.isBlank()) {
            wrapper.like("education_level", educationLevel.trim());
        }
        if (expectedCity != null && !expectedCity.isBlank()) {
            wrapper.like("expected_city", expectedCity.trim());
        }
        applyExperienceFilter(wrapper, experience);
        String normalizedStatus = normalizeResumeParseStatus(parseStatus);
        if ("PARSED".equals(normalizedStatus)) wrapper.isNotNull("document_id");
        else if ("PENDING".equals(normalizedStatus)) wrapper.isNull("document_id");
        return wrapper;
    }

    private static void applyExperienceFilter(QueryWrapper<Resume> wrapper, String experience) {
        if (experience == null || experience.isBlank()) return;
        String value = experience.trim().toUpperCase(Locale.ROOT);
        try {
            if (value.endsWith("+")) {
                wrapper.ge("work_years", Integer.parseInt(value.substring(0, value.length() - 1)));
            } else if (value.contains("-")) {
                String[] parts = value.split("-", 2);
                wrapper.ge("work_years", Integer.parseInt(parts[0].trim()));
                wrapper.le("work_years", Integer.parseInt(parts[1].trim()));
            } else {
                wrapper.eq("work_years", Integer.parseInt(value));
            }
        } catch (NumberFormatException ignored) {
            wrapper.like("experiences_json", experience.trim());
        }
    }

    private static String normalizeResumeParseStatus(String parseStatus) {
        if (parseStatus == null || parseStatus.isBlank()) return "";
        String value = parseStatus.trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case "PARSED", "SUCCESS", "已解析" -> "PARSED";
            case "PENDING", "UNKNOWN", "WAITING", "待解析", "待审核" -> "PENDING";
            default -> "";
        };
    }

    private double averageResumeCompletion() {
        List<Resume> rows = resumes.selectList(null);
        if (rows.isEmpty()) return 0;
        return rows.stream().mapToDouble(this::resumeCompletion).average().orElse(0);
    }

    private double resumeCompletion(Resume resume) {
        int total = 11;
        int filled = 0;
        if (isFilled(resume.name)) filled++;
        if (isFilled(resume.phone)) filled++;
        if (isFilled(resume.email)) filled++;
        if (isFilled(resume.currentCity)) filled++;
        if (isFilled(resume.expectedCity)) filled++;
        if (isFilled(resume.educationLevel)) filled++;
        if (isFilled(resume.major)) filled++;
        if (resume.workYears != null) filled++;
        if (isFilled(resume.expectedPosition)) filled++;
        if (jsonFilled(resume.skillsJson)) filled++;
        if (jsonFilled(resume.experiencesJson)) filled++;
        return percentage(filled, total);
    }

    private static boolean isFilled(String value) {
        return value != null && !value.isBlank();
    }

    private static boolean jsonFilled(String value) {
        if (value == null || value.isBlank()) return false;
        String trimmed = value.trim();
        return !"[]".equals(trimmed) && !"{}".equals(trimmed);
    }

    private Map<String, Object> documentMap(DocumentFile d) {
        Map<String, Object> m = DocumentService.documentMap(d);
        users.findById(d.ownerUserId).ifPresent(u -> m.put("uploader", displayName(u)));
        return m;
    }

    private Map<String, Object> parseTaskMap(DocumentFile d) {
        Map<String, Object> m = documentMap(d);
        m.put("id", d.id);
        m.put("taskId", taskId(d));
        m.put("taskNo", taskId(d));
        m.put("docName", d.fileName == null || d.fileName.isBlank() ? d.title : d.fileName);
        m.put("docType", d.documentType);
        m.put("docTypeText", documentTypeText(d.documentType));
        m.put("parseStatus", parseStatus(d.status));
        m.put("parseStatusText", parseStatusText(d.status));
        m.put("statusSource", d.status);
        m.put("aiServiceStatus", "FAILED".equals(d.status) ? "异常" : "正常");
        m.put("failureReason", d.parseError);
        m.put("parseTime", d.parsedAt);
        m.put("durationMs", parseDurationMs(d));
        m.put("duration", parseDurationText(d));
        m.put("model", "documents-adapter");
        m.put("retryCount", 0);
        m.put("dataSource", "documents");
        return m;
    }

    private List<Map<String, Object>> parseTaskSteps(DocumentFile d) {
        List<Map<String, Object>> steps = new ArrayList<>();
        steps.add(taskStep("文档上传", "completed", d.createdAt, "documents 记录已创建"));
        String status = d.status == null ? "" : d.status;
        if ("UPLOADED".equals(status) || "PENDING".equals(status)) {
            steps.add(taskStep("等待解析", "pending", null, "等待触发 AI 解析"));
            return steps;
        }
        if ("PARSING".equals(status)) {
            steps.add(taskStep("AI 解析中", "running", null, "解析任务正在执行"));
            return steps;
        }
        if ("PARSED".equals(status)) {
            steps.add(taskStep("AI 解析完成", "completed", d.parsedAt, "结构化结果已写入业务表"));
            return steps;
        }
        if ("FAILED".equals(status)) {
            steps.add(taskStep("AI 解析失败", "failed", d.parsedAt, valueOrDefault(d.parseError, "解析失败，等待重试")));
            return steps;
        }
        steps.add(taskStep("状态同步", "pending", null, "未知解析状态：" + status));
        return steps;
    }

    private static Map<String, Object> taskStep(String name, String status, LocalDateTime time, String detail) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", name);
        row.put("status", status);
        row.put("time", formatDateTime(time));
        row.put("detail", detail);
        return row;
    }

    private Long resolveTaskDocumentId(String taskId) {
        if (taskId == null || taskId.isBlank()) {
            throw new AppException(400, "AI 任务 ID 不能为空");
        }
        String value = taskId.trim();
        int end = value.length();
        int start = end;
        while (start > 0 && Character.isDigit(value.charAt(start - 1))) {
            start--;
        }
        if (start == end) {
            throw new AppException(400, "AI 任务 ID 格式不支持");
        }
        try {
            return Long.parseLong(value.substring(start, end));
        } catch (NumberFormatException ex) {
            throw new AppException(400, "AI 任务 ID 格式不支持");
        }
    }

    private static List<String> normalizeTaskStatuses(String status) {
        if (status == null || status.isBlank()) return List.of();
        return switch (status.trim().toUpperCase(Locale.ROOT)) {
            case "UPLOADED", "PENDING", "QUEUED" -> List.of("UPLOADED", "PENDING");
            case "PARSING", "PROCESSING", "RUNNING" -> List.of("PARSING");
            case "PARSED", "SUCCESS", "SUCCEEDED" -> List.of("PARSED");
            case "FAILED", "FAIL", "ERROR" -> List.of("FAILED");
            default -> List.of();
        };
    }

    private static String normalizeTaskDocumentType(String documentType) {
        if (documentType == null || documentType.isBlank()) return "";
        String value = documentType.trim().toUpperCase(Locale.ROOT);
        if ("RESUME".equals(value) || "CV".equals(value) || "简历".equals(documentType.trim())) return "RESUME";
        if ("JOB".equals(value) || "JD".equals(value) || "JOB_DESC".equals(value)
                || "职位".equals(documentType.trim()) || "职位描述".equals(documentType.trim())) return "JOB";
        return "";
    }

    private static String taskId(DocumentFile d) {
        LocalDate date = d.createdAt == null ? LocalDate.now() : d.createdAt.toLocalDate();
        return "TSK-" + DateTimeFormatter.BASIC_ISO_DATE.format(date) + "-" + String.format(Locale.ROOT, "%06d", d.id == null ? 0 : d.id);
    }

    private static String documentTypeText(String documentType) {
        if ("RESUME".equals(documentType)) return "简历";
        if ("JOB".equals(documentType)) return "职位描述";
        return valueOrDefault(documentType, "文档");
    }

    private static Long parseDurationMs(DocumentFile d) {
        if (d.createdAt == null) return null;
        if (d.parsedAt != null) {
            return Math.max(0, Duration.between(d.createdAt, d.parsedAt).toMillis());
        }
        if ("PARSING".equals(d.status)) {
            return Math.max(0, Duration.between(d.createdAt, LocalDateTime.now()).toMillis());
        }
        return null;
    }

    private static String parseDurationText(DocumentFile d) {
        Long durationMs = parseDurationMs(d);
        if (durationMs != null) {
            return formatSeconds(durationMs / 1000.0);
        }
        if ("UPLOADED".equals(d.status) || "PENDING".equals(d.status)) return "待解析";
        return "-";
    }

    private static double averageParseDurationSeconds(List<DocumentFile> rows) {
        return rows.stream()
                .filter(d -> d.createdAt != null && d.parsedAt != null)
                .mapToLong(d -> Math.max(0, Duration.between(d.createdAt, d.parsedAt).toMillis()))
                .average()
                .orElse(0) / 1000.0;
    }

    private static String formatSeconds(double seconds) {
        if (seconds <= 0) return "0s";
        if (seconds < 60) return String.format(Locale.ROOT, "%.1fs", seconds);
        long minutes = (long) seconds / 60;
        double rest = seconds - minutes * 60;
        return minutes + "m " + String.format(Locale.ROOT, "%.1fs", rest);
    }

    private QueryWrapper<Job> jobQuery(String keyword, String department, String city, String status) {
        QueryWrapper<Job> wrapper = new QueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            String value = keyword.trim();
            Long keywordId = parseLong(value);
            wrapper.and(q -> {
                q.like("job_name", value)
                        .or().like("department", value)
                        .or().like("city", value)
                        .or().like("requirements", value);
                if (keywordId != null) q.or().eq("id", keywordId);
            });
        }
        if (department != null && !department.isBlank()) {
            wrapper.eq("department", department.trim());
        }
        if (city != null && !city.isBlank()) {
            wrapper.eq("city", city.trim());
        }
        List<String> statuses = jobStatusValues(status);
        if (!statuses.isEmpty()) {
            wrapper.in("status", statuses);
        }
        return wrapper;
    }

    private long countJobsByStatus(String status) {
        List<String> statuses = jobStatusValues(status);
        if (statuses.isEmpty()) return 0;
        return jobs.selectCount(new QueryWrapper<Job>().in("status", statuses));
    }

    private static List<String> jobStatusValues(String status) {
        return switch (normalizeJobStatus(status)) {
            case "OPEN" -> List.of("OPEN", "PUBLISHED", "ACTIVE", "RECRUITING", "招聘中", "上架");
            case "PENDING" -> List.of("PENDING", "WAITING", "REVIEWING", "DRAFT", "待审核", "待发布");
            case "CLOSED" -> List.of("CLOSED", "CLOSE", "OFFLINE", "INACTIVE", "DISABLED", "已关闭", "下架");
            default -> List.of();
        };
    }

    private static String normalizeJobStatus(String status) {
        if (status == null || status.isBlank()) return "";
        return switch (status.trim().toUpperCase(Locale.ROOT)) {
            case "OPEN", "PUBLISHED", "ACTIVE", "RECRUITING", "招聘中", "上架" -> "OPEN";
            case "PENDING", "WAITING", "REVIEWING", "DRAFT", "待审核", "待发布" -> "PENDING";
            case "CLOSED", "CLOSE", "OFFLINE", "INACTIVE", "DISABLED", "已关闭", "下架" -> "CLOSED";
            default -> status.trim().toUpperCase(Locale.ROOT);
        };
    }

    private static String jobStatusLabel(String status) {
        return switch (normalizeJobStatus(status)) {
            case "OPEN" -> "招聘中";
            case "PENDING" -> "待审核";
            case "CLOSED" -> "已关闭";
            default -> valueOrDefault(status, "未知");
        };
    }

    private static String normalizeEditableJobStatus(String status) {
        return switch (normalizeJobStatus(status)) {
            case "OPEN" -> "OPEN";
            case "PENDING" -> "PENDING";
            case "CLOSED" -> "CLOSED";
            default -> throw new AppException(400, "职位状态不支持");
        };
    }

    private static String salaryRange(Integer salaryMin, Integer salaryMax) {
        if ((salaryMin == null || salaryMin <= 0) && (salaryMax == null || salaryMax <= 0)) return "-";
        if (salaryMin != null && salaryMin > 0 && salaryMax != null && salaryMax > 0) {
            return salaryText(salaryMin) + "-" + salaryText(salaryMax);
        }
        Integer value = salaryMin != null && salaryMin > 0 ? salaryMin : salaryMax;
        return salaryText(value);
    }

    private static String experienceSalary(Integer workYears, Integer salaryMin, Integer salaryMax) {
        String experience = workYears == null ? "-" : (workYears <= 0 ? "应届/无经验" : workYears + "年以上");
        String salary = salaryRange(salaryMin, salaryMax);
        return "-".equals(salary) ? experience : experience + " / " + salary;
    }

    private static String salaryText(Integer value) {
        if (value == null || value <= 0) return "-";
        if (value >= 1000) {
            double k = value / 1000.0;
            return (k == Math.rint(k) ? String.valueOf((int) k) : String.format(Locale.ROOT, "%.1f", k)) + "K";
        }
        return value + "K";
    }

    private static Long parseLong(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private Map<String, Object> jobMap(Job j) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("jobId", j.id);
        m.put("jobCode", j.id == null ? "" : "JOB-" + j.id);
        m.put("enterpriseId", j.enterpriseId);
        m.put("jobName", j.jobName);
        m.put("department", j.department);
        m.put("city", j.city);
        m.put("salaryMin", j.salaryMin);
        m.put("salaryMax", j.salaryMax);
        m.put("salaryRange", salaryRange(j.salaryMin, j.salaryMax));
        m.put("experienceSalary", experienceSalary(j.workYearsRequirement, j.salaryMin, j.salaryMax));
        m.put("educationRequirement", j.educationRequirement);
        m.put("workYearsRequirement", j.workYearsRequirement);
        m.put("jobDescription", j.jobDescription);
        m.put("requirements", j.requirements);
        m.put("status", j.status);
        m.put("statusCategory", normalizeJobStatus(j.status));
        m.put("statusLabel", jobStatusLabel(j.status));
        m.put("statusText", jobStatusLabel(j.status));
        m.put("createdAt", j.createdAt);
        m.put("publishedAt", formatDate(j.createdAt));
        m.put("skills", skillNames(j.skillsJson));
        m.put("parseStatus", j.documentId == null ? "MANUAL" : "PARSED");
        m.put("parseStatusText", j.documentId == null ? "手动创建" : "已解析");
        m.put("candidateCount", applications.selectCount(new QueryWrapper<JobApplication>().eq("job_id", j.id)));
        m.put("newCandidateCount", applications.selectCount(new QueryWrapper<JobApplication>().eq("job_id", j.id).ge("created_at", LocalDate.now().atStartOfDay())));
        m.put("isMock", false);
        m.put("dataSource", "jobs/applications");
        enterprises.findById(j.enterpriseId).ifPresent(e -> m.put("enterpriseName", e.enterpriseName));
        return m;
    }

    private Map<String, Object> resumeMap(Resume r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("resumeId", r.id);
        m.put("talentId", r.id == null ? "" : "TG-" + r.id);
        m.put("documentId", r.documentId);
        m.put("userId", r.userId);
        m.put("candidateName", r.name);
        m.put("name", r.name);
        m.put("gender", r.gender);
        m.put("age", r.age);
        m.put("educationLevel", r.educationLevel);
        m.put("education", resumeEducationText(r));
        m.put("major", r.major);
        m.put("expectedPosition", r.expectedPosition);
        m.put("expectedCity", r.expectedCity);
        m.put("currentCity", r.currentCity);
        m.put("phone", r.phone);
        m.put("email", r.email);
        m.put("workYears", r.workYears);
        m.put("experience", resumeExperienceText(r.workYears));
        m.put("skills", skillNames(r.skillsJson));
        m.put("parseStatus", r.documentId == null ? "UNKNOWN" : "PARSED");
        m.put("parseStatusText", r.documentId == null ? "未知" : "已解析");
        m.put("statusLabel", r.documentId == null ? "待审核" : "已解析");
        m.put("updatedAt", r.updatedAt);
        users.findById(r.userId).ifPresent(u -> m.put("username", u.username));
        return m;
    }

    private Map<String, Object> resumeDetailMap(Resume resume) {
        Map<String, Object> row = resumeMap(resume);
        row.put("skills", readJsonMapList(resume.skillsJson));
        row.put("skillNames", skillNames(resume.skillsJson));
        row.put("experiences", readJsonMapList(resume.experiencesJson));
        row.put("skillsText", String.join("，", skillNames(resume.skillsJson)));
        row.put("isMock", false);
        row.put("dataSource", "resumes");
        return row;
    }

    private static String resumeEducationText(Resume r) {
        String education = valueOrDefault(r.educationLevel, "");
        String major = valueOrDefault(r.major, "");
        if (!education.isBlank() && !major.isBlank()) return education + " · " + major;
        return valueOrDefault(!education.isBlank() ? education : major, "-");
    }

    private static String resumeExperienceText(Integer workYears) {
        if (workYears == null) return "-";
        if (workYears <= 0) return "应届/无工作经验";
        return workYears + "年工作经验";
    }

    private Map<String, Object> enterpriseMap(Enterprise e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enterpriseId", e.id);
        m.put("userId", e.userId);
        m.put("enterpriseName", e.enterpriseName);
        m.put("contactName", e.contactName);
        m.put("contactPhone", e.contactPhone);
        m.put("creditCode", e.creditCode);
        m.put("industry", e.industry);
        m.put("city", e.city);
        m.put("submittedAt", e.updatedAt);
        users.findById(e.userId).ifPresent(u -> {
            m.put("username", u.username);
            m.put("authStatus", enterpriseAuthStatus(u.status));
            m.put("authStatusText", enterpriseAuthStatusText(u.status));
        });
        m.putIfAbsent("authStatus", "PENDING");
        m.putIfAbsent("authStatusText", "待审核");
        return m;
    }

    private Map<String, Object> enterpriseAuditRow(Enterprise enterprise) {
        Map<String, Object> base = enterpriseMap(enterprise);
        String authStatus = objectText(base.get("authStatus"), "PENDING");
        String statusText = enterpriseAuditStatusText(authStatus);
        String tone = enterpriseAuditTone(authStatus);
        Map<String, Object> row = new LinkedHashMap<>(base);
        row.put("auditId", "EA-" + String.format(Locale.ROOT, "%06d", enterprise.id == null ? 0 : enterprise.id));
        row.put("auditType", "企业资质审核");
        row.put("type", "企业资质审核");
        row.put("status", statusText);
        row.put("statusText", statusText);
        row.put("riskCategory", enterpriseRiskCategory(enterprise, authStatus));
        row.put("riskScore", enterpriseRiskScore(enterprise, authStatus));
        row.put("updatedAt", enterprise.updatedAt);
        row.put("time", formatDateTime(enterprise.updatedAt));
        row.put("auditor", "系统聚合");
        row.put("tone", tone);
        row.put("code", enterpriseCode(enterprise.enterpriseName));
        row.put("jobCount", jobs.selectCount(new QueryWrapper<Job>().eq("enterprise_id", enterprise.id)));
        row.put("isMock", false);
        row.put("dataSource", "enterprises/users");
        return row;
    }

    private static String normalizeEnterpriseAuditStatus(String status) {
        if (status == null || status.isBlank()) return "";
        String value = status.trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case "APPROVED", "ENABLED", "PASS", "PASSED", "通过", "已通过" -> "APPROVED";
            case "REJECTED", "DISABLED", "FAIL", "FAILED", "驳回", "已驳回" -> "REJECTED";
            case "PENDING", "WAITING", "待审核", "待处理" -> "PENDING";
            default -> "";
        };
    }

    private static String enterpriseAuditStatusText(String authStatus) {
        return switch (authStatus == null ? "" : authStatus) {
            case "APPROVED" -> "成功";
            case "REJECTED" -> "失败";
            default -> "待审核";
        };
    }

    private static String enterpriseAuditTone(String authStatus) {
        return switch (authStatus == null ? "" : authStatus) {
            case "APPROVED" -> "success";
            case "REJECTED" -> "error";
            default -> "warning";
        };
    }

    private static String enterpriseRiskCategory(Enterprise enterprise, String authStatus) {
        if ("REJECTED".equals(authStatus)) return "企业资质风险";
        if ("PENDING".equals(authStatus)) return "材料待核验";
        if (enterprise.creditCode == null || enterprise.creditCode.isBlank()) return "资料完整性";
        return "常规合规";
    }

    private static int enterpriseRiskScore(Enterprise enterprise, String authStatus) {
        int score = switch (authStatus == null ? "" : authStatus) {
            case "APPROVED" -> 20;
            case "REJECTED" -> 85;
            default -> 55;
        };
        if (enterprise.creditCode == null || enterprise.creditCode.isBlank()) score += 10;
        if (enterprise.contactName == null || enterprise.contactName.isBlank()) score += 5;
        if (enterprise.contactPhone == null || enterprise.contactPhone.isBlank()) score += 5;
        return Math.min(100, score);
    }

    private static String enterpriseCode(String enterpriseName) {
        String value = valueOrDefault(enterpriseName, "EA").trim();
        return value.substring(0, Math.min(2, value.length())).toUpperCase(Locale.ROOT);
    }

    private static String enterpriseHighestRisk(long pendingCount, long rejectedCount) {
        if (rejectedCount > 0) return "企业资质审核未通过";
        if (pendingCount > 0) return "待审核申请积压";
        return "暂无高风险项";
    }

    private List<Map<String, Object>> skillRanking(List<String> jsonValues) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String json : jsonValues) {
            for (String skill : skillNames(json)) {
                counts.merge(skill, 1, Integer::sum);
            }
        }
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(8)
                .map(e -> Map.<String, Object>of("name", e.getKey(), "count", e.getValue()))
                .toList();
    }

    private static List<Map<String, Object>> facetRows(List<String> values) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String value : values) {
            if (value == null || value.isBlank()) continue;
            counts.merge(value.trim(), 1, Integer::sum);
        }
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .map(e -> Map.<String, Object>of("label", e.getKey(), "value", e.getKey(), "count", e.getValue()))
                .toList();
    }

    private List<String> skillNames(String skillsJson) {
        try {
            List<Map<String, Object>> rows = mapper.readValue(ResumeService.nullToEmptyJson(skillsJson), new TypeReference<List<Map<String, Object>>>() {});
            return rows.stream()
                    .map(row -> String.valueOf(row.getOrDefault("skillName", "")))
                    .filter(name -> !name.isBlank())
                    .map(SkillNormalizer::canonical)
                    .distinct()
                    .limit(12)
                    .toList();
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private static String parseStatus(String status) {
        return switch (status == null ? "" : status) {
            case "UPLOADED" -> "pending";
            case "PARSING" -> "parsing";
            case "PARSED" -> "success";
            case "FAILED" -> "fail";
            default -> "pending";
        };
    }

    private static String parseStatusText(String status) {
        return switch (status == null ? "" : status) {
            case "PARSING" -> "解析中";
            case "PARSED" -> "成功";
            case "FAILED" -> "失败";
            default -> "待解析";
        };
    }

    private static String enterpriseAuthStatus(String userStatus) {
        if ("ENABLED".equals(userStatus)) return "APPROVED";
        if ("DISABLED".equals(userStatus)) return "REJECTED";
        return "PENDING";
    }

    private static String enterpriseAuthStatusText(String userStatus) {
        if ("ENABLED".equals(userStatus)) return "已通过";
        if ("DISABLED".equals(userStatus)) return "已驳回";
        return "待审核";
    }

    private static String displayName(User u) {
        if (u.displayName != null && !u.displayName.isBlank()) return u.displayName;
        return u.username;
    }

    private Map<String, Object> adminUserMap(User user) {
        Map<String, Object> row = new LinkedHashMap<>(authService.userMap(user));
        row.put("id", user.id);
        row.put("name", displayName(user));
        row.put("role", user.userRole);
        row.put("roleLabel", roleLabel(user.userRole));
        row.put("statusLabel", statusLabel(user.status));
        row.put("department", "");
        row.put("lastLoginAt", null);
        row.put("isMock", false);
        row.put("dataSource", "users");
        return row;
    }

    private static String normalizeUserRole(String role, boolean required) {
        String value = AuthService.normalizeRole(role == null ? "" : role.trim().toUpperCase(Locale.ROOT));
        if (value == null || value.isBlank()) {
            if (required) throw new AppException(400, "用户角色不能为空");
            return "";
        }
        if (!List.of("PERSONAL", "ENTERPRISE", "ADMIN").contains(value)) {
            throw new AppException(400, "用户角色不支持");
        }
        return value;
    }

    private static String normalizeUserStatus(String status, boolean required) {
        if (status == null || status.isBlank()) {
            if (required) throw new AppException(400, "用户状态不能为空");
            return "";
        }
        String value = status.trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case "ENABLED", "ACTIVE", "启用" -> "ENABLED";
            case "DISABLED", "INACTIVE", "禁用" -> "DISABLED";
            case "PENDING", "待激活", "待审核" -> "PENDING";
            case "LOCKED", "锁定" -> "LOCKED";
            case "DELETED", "删除", "已删除" -> "DELETED";
            default -> throw new AppException(400, "用户状态不支持");
        };
    }

    private static String roleLabel(String role) {
        return switch (role == null ? "" : role) {
            case "ADMIN" -> "管理员";
            case "ENTERPRISE", "COMPANY" -> "企业用户";
            case "PERSONAL", "PERSON" -> "个人用户";
            default -> valueOrDefault(role, "-");
        };
    }

    private static List<String> roleStorageValues(String normalizedRole) {
        return switch (normalizedRole) {
            case "PERSONAL" -> List.of("PERSONAL", "PERSON");
            case "ENTERPRISE" -> List.of("ENTERPRISE", "COMPANY");
            default -> List.of(normalizedRole);
        };
    }

    private static String statusLabel(String status) {
        return switch (status == null ? "" : status) {
            case "ENABLED" -> "启用";
            case "DISABLED" -> "已禁用";
            case "PENDING" -> "待激活";
            case "LOCKED" -> "已锁定";
            default -> valueOrDefault(status, "-");
        };
    }

    private static String required(Map<String, Object> body, String key, String message) {
        String value = AuthService.str(body, key).trim();
        if (value.isBlank()) throw new AppException(400, message);
        return value;
    }

    private static String blankToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isBlank() ? null : trimmed;
    }

    private static Map<String, Object> metric(String key, String title, Object value, String trend, String caption, String tone) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("key", key);
        row.put("title", title);
        row.put("label", title);
        row.put("value", value);
        row.put("trend", trend);
        row.put("caption", caption);
        row.put("tone", tone);
        return row;
    }

    private static Map<String, Object> taskMetric(String key, String title, Object value, String trend, String caption, String tone, String progress) {
        Map<String, Object> row = metric(key, title, value, trend, caption, tone);
        if (progress != null) {
            row.put("progress", progress);
        }
        return row;
    }

    private static Map<String, Object> healthItem(String name, String status, String value, String tone, String source) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", name);
        row.put("status", status);
        row.put("value", value);
        row.put("tone", tone);
        row.put("source", source);
        return row;
    }

    private static Map<String, Object> activity(LocalDateTime time, String type, String title, String status, String tx, String tone) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("time", formatDateTime(time));
        row.put("type", type);
        row.put("title", title);
        row.put("detail", title);
        row.put("status", status);
        row.put("tx", tx);
        row.put("tone", tone);
        row.put("sortTime", time == null ? LocalDateTime.MIN : time);
        return row;
    }

    private static String documentActivityTitle(DocumentFile document) {
        String name = valueOrDefault(document.fileName, valueOrDefault(document.title, "未命名文档"));
        return switch (document.status == null ? "" : document.status) {
            case "PARSED" -> "完成文档解析：" + name;
            case "PARSING" -> "正在解析文档：" + name;
            case "FAILED" -> "文档解析失败：" + name;
            default -> "上传文档：" + name;
        };
    }

    private static int safePageNum(int pageNum) {
        return Math.max(pageNum, 1);
    }

    private static int safePageSize(int pageSize) {
        return Math.max(1, Math.min(pageSize, 100));
    }

    private static String valueOrDefault(String value, String defaultValue) {
        return value == null || value.isBlank() ? defaultValue : value;
    }

    private static String formatDateTime(LocalDateTime time) {
        if (time == null) return "";
        return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").format(time);
    }

    private static String formatDate(LocalDateTime time) {
        if (time == null) return "";
        return DateTimeFormatter.ofPattern("yyyy-MM-dd").format(time);
    }

    private static double percentage(long part, long total) {
        if (total <= 0) return 0;
        return part * 100.0 / total;
    }

    private static Double numberValue(Object value) {
        if (value instanceof Number number) return number.doubleValue();
        if (value == null) return null;
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static double round(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
