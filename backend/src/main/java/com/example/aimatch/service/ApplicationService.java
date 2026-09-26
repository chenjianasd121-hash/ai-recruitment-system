package com.example.aimatch.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.aimatch.common.AppException;
import com.example.aimatch.common.PageData;
import com.example.aimatch.mapper.ApplicationMapper;
import com.example.aimatch.mapper.EnterpriseMapper;
import com.example.aimatch.mapper.JobMapper;
import com.example.aimatch.mapper.ResumeMapper;
import com.example.aimatch.mapper.UserMapper;
import com.example.aimatch.pojo.entity.Enterprise;
import com.example.aimatch.pojo.entity.Job;
import com.example.aimatch.pojo.entity.JobApplication;
import com.example.aimatch.pojo.entity.Resume;
import com.example.aimatch.pojo.entity.User;
import com.example.aimatch.security.AuthSupport;
import com.example.aimatch.service.matching.MatchResultDTO;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class ApplicationService {
    private static final String SOURCE_CANDIDATE_APPLY = "CANDIDATE_APPLY";
    private static final String SOURCE_COMPANY_INVITE = "COMPANY_INVITE";
    private static final Set<String> VALID_STATUSES = Set.of("INVITED", "SUBMITTED", "VIEWED", "INTERESTED", "INTERVIEW", "REJECTED", "HIRED", "WITHDRAWN");
    private static final Set<String> WITHDRAWABLE_STATUSES = Set.of("INVITED", "SUBMITTED", "VIEWED", "INTERESTED", "INTERVIEW");
    private static final Set<String> INTERVIEW_BLOCKED_STATUSES = Set.of("REJECTED", "HIRED", "WITHDRAWN");

    private final UserMapper users;
    private final ApplicationMapper applications;
    private final ResumeMapper resumes;
    private final JobMapper jobs;
    private final EnterpriseMapper enterprises;
    private final MatchService matcher;
    private final ConversationService conversations;

    public ApplicationService(UserMapper users, ApplicationMapper applications, ResumeMapper resumes, JobMapper jobs,
                              EnterpriseMapper enterprises, MatchService matcher, ConversationService conversations) {
        this.users = users;
        this.applications = applications;
        this.resumes = resumes;
        this.jobs = jobs;
        this.enterprises = enterprises;
        this.matcher = matcher;
        this.conversations = conversations;
    }

    public Map<String, Object> create(String auth, Map<String, Object> body) {
        User u = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(u, "PERSONAL");
        Long jobId = requiredLong(body, "jobId", "职位 ID 不能为空");
        Resume r = resumes.findByUserId(u.id).orElseThrow(() -> new AppException(404, "简历不存在"));
        requireMatchEligibleResume(r);
        Job j = jobs.findById(jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        if (!"OPEN".equals(j.status)) throw new AppException(400, "岗位已下架，暂不可投递");
        JobApplication a = applications.findByResumeIdAndJobId(r.id, jobId).orElseGet(JobApplication::new);
        boolean duplicated = a.id != null && !"WITHDRAWN".equals(normalizeStatus(a.status));
        boolean notifyEnterprise = false;
        if (a.id == null) {
            a.jobId = j.id;
            a.resumeId = r.id;
            a.userId = u.id;
            a.source = SOURCE_CANDIDATE_APPLY;
            a.remark = AuthService.str(body, "remark");
            applyMatchSnapshot(a, matcher.match(r, j));
            a.status = "SUBMITTED";
            a.createdAt = LocalDateTime.now();
            applications.save(a);
            notifyEnterprise = true;
        } else if ("WITHDRAWN".equals(normalizeStatus(a.status))) {
            a.source = SOURCE_CANDIDATE_APPLY;
            a.remark = AuthService.str(body, "remark");
            applyMatchSnapshot(a, matcher.match(r, j));
            a.status = "SUBMITTED";
            a.createdAt = LocalDateTime.now();
            applications.save(a);
            notifyEnterprise = true;
        } else if (SOURCE_COMPANY_INVITE.equals(normalizeSource(a.source)) && "INVITED".equals(normalizeStatus(a.status))) {
            a.status = "SUBMITTED";
            applications.save(a);
            notifyEnterprise = true;
        }
        if (notifyEnterprise) {
            matcher.invalidateRecommendationCachesAfterCommit();
            conversations.notifyApplicationSubmitted(a);
        }
        return creationResult(a, duplicated);
    }

    public PageData<Map<String, Object>> myApplications(String auth, int pageNum, int pageSize) {
        User u = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(u, "PERSONAL");
        Page<JobApplication> source = applications.findByUserId(u.id, pageNum, pageSize);
        return mapPage(source, pageNum, pageSize);
    }

    public Map<String, Object> myApplicationSummary(String auth) {
        User u = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(u, "PERSONAL");
        long total = applications.countByUserId(u.id);
        long viewed = applications.countByUserIdAndStatuses(u.id, Set.of("VIEWED", "INTERESTED", "INTERVIEW", "REJECTED", "HIRED"));
        long interviews = applications.countByUserIdAndStatuses(u.id, Set.of("INVITED", "INTERVIEW"));
        long rejected = applications.countByUserIdAndStatuses(u.id, Set.of("REJECTED"));
        Map<String, Object> statusCounts = new LinkedHashMap<>();
        VALID_STATUSES.forEach(status -> statusCounts.put(status, applications.countByUserIdAndStatuses(u.id, Set.of(status))));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", total);
        result.put("viewed", viewed);
        result.put("interviews", interviews);
        result.put("rejected", rejected);
        result.put("statusCounts", statusCounts);
        return result;
    }

    public PageData<Map<String, Object>> companyApplications(String auth, int pageNum, int pageSize) {
        User u = AuthSupport.requireUser(auth, users);
        Enterprise enterprise = enterprises.findByUserId(u.id).orElseThrow(() -> new AppException(404, "企业信息不存在"));
        List<Long> jobIds = jobs.findByEnterpriseId(enterprise.id, 1, 1000).getRecords().stream().map(job -> job.id).toList();
        return mapPage(applications.findByJobIds(jobIds, pageNum, pageSize), pageNum, pageSize);
    }

    public PageData<Map<String, Object>> jobApplications(String auth, Long jobId, int pageNum, int pageSize) {
        User u = AuthSupport.requireUser(auth, users);
        requireOwnedJob(u, jobId);
        Page<JobApplication> source = applications.findByJobId(jobId, pageNum, pageSize);
        return mapPage(source, pageNum, pageSize);
    }

    public Map<String, Object> detail(String auth, Long applicationId) {
        User u = AuthSupport.requireUser(auth, users);
        JobApplication a = applications.findById(applicationId).orElseThrow(() -> new AppException(404, "投递记录不存在"));
        String role = normalizeRole(u.userRole);
        if ("PERSONAL".equals(role) && u.id.equals(a.userId)) return toMap(a);
        if ("ENTERPRISE".equals(role)) {
            requireOwnedJob(u, a.jobId);
            return toMap(a);
        }
        if ("ADMIN".equals(role)) return toMap(a);
        throw new AppException(403, "无权限查看投递详情");
    }

    public Map<String, Object> invite(String auth, Long resumeId, Long jobId) {
        User u = AuthSupport.requireUser(auth, users);
        Job j = requireOwnedJob(u, jobId);
        if (!"OPEN".equals(j.status)) throw new AppException(400, "岗位已下架，暂不可邀约");
        Resume r = resumes.findById(resumeId).orElseThrow(() -> new AppException(404, "简历不存在"));
        users.findById(r.userId)
                .filter(candidate -> "ENABLED".equals(candidate.status))
                .orElseThrow(() -> new AppException(400, "候选人账号已停用，不能发起邀约"));
        requireMatchEligibleResume(r);
        JobApplication a = applications.findByResumeIdAndJobId(resumeId, jobId).orElseGet(JobApplication::new);
        boolean duplicated = a.id != null;
        boolean updated = false;
        boolean notifyCandidate = false;
        if (!duplicated) {
            a.jobId = j.id;
            a.resumeId = r.id;
            a.userId = r.userId;
            a.source = SOURCE_COMPANY_INVITE;
            a.status = "INVITED";
            a.remark = "企业邀请面试";
            applyMatchSnapshot(a, matcher.match(r, j));
            a.createdAt = LocalDateTime.now();
            applications.save(a);
            notifyCandidate = true;
        } else if (SOURCE_CANDIDATE_APPLY.equals(normalizeSource(a.source)) && Set.of("SUBMITTED", "VIEWED").contains(normalizeStatus(a.status))) {
            a.status = "INTERVIEW";
            applications.save(a);
            updated = true;
            notifyCandidate = true;
        }
        if (notifyCandidate) {
            matcher.invalidateRecommendationCachesAfterCommit();
            conversations.notifyApplicationStatusChanged(a, u.id, statusText(a.status));
        }
        return Map.of("applicationId", a.id, "duplicated", duplicated, "updated", updated);
    }

    public Map<String, Object> createInterview(String auth, Long applicationId, Map<String, Object> body) {
        User u = AuthSupport.requireUser(auth, users);
        JobApplication a = applications.findById(applicationId).orElseThrow(() -> new AppException(404, "Application not found"));
        requireOwnedJob(u, a.jobId);
        String currentStatus = normalizeStatus(a.status);
        if (INTERVIEW_BLOCKED_STATUSES.contains(currentStatus)) {
            throw new AppException(400, "Current application status cannot create interview invitation");
        }
        a.status = "INTERVIEW";
        a.remark = mergeRemark(a.remark, interviewRemark(body));
        applications.save(a);
        matcher.invalidateRecommendationCachesAfterCommit();
        conversations.notifyInterviewCreated(a, u.id, body);

        Map<String, Object> interview = new LinkedHashMap<>();
        interview.put("interviewId", "APP-" + a.id + "-INTERVIEW");
        interview.put("applicationId", a.id);
        interview.put("status", "SENT");
        interview.put("interviewTime", optionalString(body, "interviewTime"));
        interview.put("method", optionalString(body, "method"));
        interview.put("address", optionalString(body, "address"));
        interview.put("meetingLink", optionalString(body, "meetingLink"));
        interview.put("contactName", optionalString(body, "contactName"));
        interview.put("note", optionalString(body, "note"));
        interview.put("createdAt", LocalDateTime.now());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("applicationId", a.id);
        result.put("status", normalizeStatus(a.status));
        result.put("statusText", statusText(a.status));
        result.put("interview", interview);
        return result;
    }

    public boolean updateStatus(String auth, Long applicationId, String status) {
        User u = AuthSupport.requireUser(auth, users);
        JobApplication a = applications.findById(applicationId).orElseThrow(() -> new AppException(404, "投递记录不存在"));
        requireOwnedJob(u, a.jobId);
        String currentStatus = normalizeStatus(a.status);
        String nextStatus = normalizeStatus(status);
        if ("WITHDRAWN".equals(currentStatus)) {
            throw new AppException(400, "投递已撤销，不能继续处理");
        }
        if ("WITHDRAWN".equals(nextStatus)) {
            throw new AppException(400, "企业端不能撤销候选人投递");
        }
        a.status = nextStatus;
        applications.save(a);
        if (!nextStatus.equals(currentStatus)) {
            matcher.invalidateRecommendationCachesAfterCommit();
            conversations.notifyApplicationStatusChanged(a, u.id, statusText(nextStatus));
        }
        return true;
    }

    public Map<String, Object> withdraw(String auth, Long applicationId) {
        User u = AuthSupport.requireUser(auth, users);
        requireRole(u, "PERSONAL");
        JobApplication a = applications.findById(applicationId).orElseThrow(() -> new AppException(404, "投递记录不存在"));
        if (!u.id.equals(a.userId)) throw new AppException(403, "无权限撤销该投递");
        String currentStatus = normalizeStatus(a.status);
        if ("WITHDRAWN".equals(currentStatus)) return toMap(a);
        if (!WITHDRAWABLE_STATUSES.contains(currentStatus)) throw new AppException(400, "当前状态不可撤销");
        a.status = "WITHDRAWN";
        applications.save(a);
        matcher.invalidateRecommendationCachesAfterCommit();
        return toMap(a);
    }

    public Map<String, Object> createForJob(String auth, Long jobId, Map<String, Object> body) {
        Map<String, Object> next = new LinkedHashMap<>();
        next.put("jobId", jobId);
        if (body != null) next.put("remark", AuthService.str(body, "remark"));
        return create(auth, next);
    }

    private Job requireOwnedJob(User user, Long jobId) {
        requireRole(user, "ENTERPRISE");
        Enterprise enterprise = enterprises.findByUserId(user.id).orElseThrow(() -> new AppException(404, "企业信息不存在"));
        Job job = jobs.findById(jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        if (!enterprise.id.equals(job.enterpriseId)) {
            throw new AppException(403, "无权限操作该职位");
        }
        return job;
    }

    private static void requireRole(User user, String role) {
        if (!role.equals(normalizeRole(user.userRole))) {
            throw new AppException(403, "无权限访问");
        }
    }

    private PageData<Map<String, Object>> mapPage(Page<JobApplication> source, int pageNum, int pageSize) {
        Page<Map<String, Object>> page = new Page<>(pageNum, pageSize);
        page.setRecords(source.getRecords().stream().map(this::toMap).toList());
        page.setTotal(source.getTotal());
        return PageData.of(page);
    }

    private Map<String, Object> creationResult(JobApplication a, boolean duplicated) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("applicationId", a.id);
        result.put("status", normalizeStatus(a.status));
        result.put("statusText", statusText(a.status));
        result.put("matchScore", a.matchScore);
        result.put("matchRunId", a.matchRunId);
        result.put("engineVersion", a.engineVersion);
        result.put("weightVersion", a.weightVersion);
        result.put("eligibilityStatus", a.eligibilityStatus);
        result.put("createdAt", a.createdAt);
        result.put("duplicated", duplicated);
        return result;
    }

    private Map<String, Object> toMap(JobApplication a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("applicationId", a.id);
        m.put("jobId", a.jobId);
        m.put("resumeId", a.resumeId);
        m.put("userId", a.userId);
        m.put("status", normalizeStatus(a.status));
        m.put("statusText", statusText(a.status));
        m.put("statusLabel", statusText(a.status));
        m.put("source", normalizeSource(a.source));
        m.put("applySource", normalizeSource(a.source));
        m.put("sourceLabel", sourceLabel(a.source));
        m.put("remark", a.remark);
        m.put("matchScore", a.matchScore);
        m.put("matchRunId", a.matchRunId);
        m.put("engineVersion", a.engineVersion);
        m.put("weightVersion", a.weightVersion);
        m.put("eligibilityStatus", a.eligibilityStatus);
        m.put("createdAt", a.createdAt);
        jobs.findById(a.jobId).ifPresent(j -> {
            m.put("jobName", j.jobName);
            m.put("jobCity", j.city);
            m.put("jobStatus", j.status);
            m.put("educationRequirement", j.educationRequirement);
            m.put("workYearsRequirement", j.workYearsRequirement);
            m.put("jobDescription", j.jobDescription);
            m.put("requirements", j.requirements);
            enterprises.findById(j.enterpriseId).ifPresent(e -> {
                m.put("enterpriseId", e.id);
                m.put("enterpriseName", e.enterpriseName);
                m.put("enterpriseIndustry", e.industry);
                m.put("enterpriseCity", e.city);
                m.put("enterpriseAddress", e.address);
                m.put("enterpriseContact", e.contactName);
                m.put("enterprisePhone", e.contactPhone);
                m.put("enterpriseDescription", e.description);
            });
        });
        resumes.findById(a.resumeId).ifPresent(r -> {
            m.put("candidateName", r.name);
            m.put("candidatePhone", r.phone);
            m.put("candidateEmail", r.email);
            m.put("expectedPosition", r.expectedPosition);
            m.put("expectedCity", r.expectedCity);
            m.put("currentCity", r.currentCity);
            m.put("educationLevel", r.educationLevel);
            m.put("major", r.major);
            m.put("workYears", r.workYears);
            m.put("skillsJson", r.skillsJson);
            m.put("experiencesJson", r.experiencesJson);
        });
        return m;
    }

    private static void applyMatchSnapshot(JobApplication application, MatchResultDTO result) {
        application.matchScore = result.score();
        application.matchRunId = result.runId().isBlank() ? null : result.runId();
        application.engineVersion = result.engineVersion();
        application.weightVersion = result.weightVersion();
        application.eligibilityStatus = result.eligibilityStatus();
    }

    private static String interviewRemark(Map<String, Object> body) {
        List<String> parts = new ArrayList<>();
        addPart(parts, "time", optionalString(body, "interviewTime"));
        addPart(parts, "method", optionalString(body, "method"));
        addPart(parts, "address", optionalString(body, "address"));
        addPart(parts, "meetingLink", optionalString(body, "meetingLink"));
        addPart(parts, "contactName", optionalString(body, "contactName"));
        addPart(parts, "note", optionalString(body, "note"));
        if (parts.isEmpty()) return "INTERVIEW_INVITE";
        return "INTERVIEW_INVITE: " + String.join("; ", parts);
    }

    private static void addPart(List<String> parts, String label, String value) {
        if (!value.isBlank()) parts.add(label + "=" + value);
    }

    private static String mergeRemark(String existing, String addition) {
        if (addition == null || addition.isBlank()) return existing;
        if (existing == null || existing.isBlank()) return addition;
        return existing + "\n" + addition;
    }

    private static String optionalString(Map<String, Object> body, String key) {
        if (body == null) return "";
        Object value = body.get(key);
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static String normalizeStatus(String status) {
        String value = status == null || status.isBlank() ? "SUBMITTED" : status.trim().toUpperCase();
        value = switch (value) {
            case "APPLIED" -> "SUBMITTED";
            case "INVITE" -> "INVITED";
            case "CONTACTING" -> "INTERESTED";
            case "OFFER" -> "HIRED";
            case "NOT_FIT" -> "REJECTED";
            case "CANCELED", "CANCELLED", "WITHDRAW", "WITHDRAWED" -> "WITHDRAWN";
            default -> value;
        };
        if (!VALID_STATUSES.contains(value)) throw new AppException(400, "投递状态不支持");
        return value;
    }

    private static String normalizeRole(String role) {
        String value = role == null ? "" : role.trim().toUpperCase();
        return switch (value) {
            case "COMPANY" -> "ENTERPRISE";
            default -> value;
        };
    }

    private static void requireMatchEligibleResume(Resume resume) {
        if (!ResumeService.isSelfResume(resume)) {
            throw new AppException(400, "样例简历不能参与岗位匹配或投递");
        }
        if (!ResumeService.includeInProfile(resume)) {
            throw new AppException(400, "该简历未纳入个人档案，不能参与岗位匹配或投递");
        }
    }

    private static Long requiredLong(Map<String, Object> body, String key, String message) {
        Object value = body == null ? null : body.get(key);
        if (value == null || String.valueOf(value).isBlank()) throw new AppException(400, message);
        try {
            return new BigDecimal(String.valueOf(value)).longValue();
        } catch (NumberFormatException ex) {
            throw new AppException(400, message);
        }
    }

    private static String statusText(String status) {
        return switch (normalizeStatus(status)) {
            case "INVITED" -> "企业邀请";
            case "VIEWED" -> "已查看";
            case "INTERESTED" -> "感兴趣";
            case "INTERVIEW" -> "邀面试";
            case "REJECTED" -> "不合适";
            case "HIRED" -> "录用";
            case "WITHDRAWN" -> "已撤销";
            default -> "已投递";
        };
    }

    private static String normalizeSource(String source) {
        String value = source == null || source.isBlank() ? SOURCE_CANDIDATE_APPLY : source.trim().toUpperCase();
        return SOURCE_COMPANY_INVITE.equals(value) ? SOURCE_COMPANY_INVITE : SOURCE_CANDIDATE_APPLY;
    }

    private static String sourceLabel(String source) {
        return SOURCE_COMPANY_INVITE.equals(normalizeSource(source)) ? "企业邀请" : "候选人投递";
    }
}
