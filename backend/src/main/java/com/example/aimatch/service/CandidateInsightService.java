package com.example.aimatch.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.aimatch.common.AppException;
import com.example.aimatch.mapper.ApplicationMapper;
import com.example.aimatch.mapper.EnterpriseMapper;
import com.example.aimatch.mapper.JobMapper;
import com.example.aimatch.mapper.MessageMapper;
import com.example.aimatch.mapper.ResumeMapper;
import com.example.aimatch.mapper.UserMapper;
import com.example.aimatch.pojo.entity.ChatMessage;
import com.example.aimatch.pojo.entity.Enterprise;
import com.example.aimatch.pojo.entity.Job;
import com.example.aimatch.pojo.entity.JobApplication;
import com.example.aimatch.pojo.entity.Resume;
import com.example.aimatch.pojo.entity.User;
import com.example.aimatch.security.AuthSupport;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class CandidateInsightService {
    private static final String CONVERSATION_PREFIX = "app-";

    private final UserMapper users;
    private final EnterpriseMapper enterprises;
    private final JobMapper jobs;
    private final ResumeMapper resumes;
    private final ApplicationMapper applications;
    private final MessageMapper messages;
    private final AiParseClient ai;

    public CandidateInsightService(UserMapper users, EnterpriseMapper enterprises, JobMapper jobs,
                                   ResumeMapper resumes, ApplicationMapper applications,
                                   MessageMapper messages, AiParseClient ai) {
        this.users = users;
        this.enterprises = enterprises;
        this.jobs = jobs;
        this.resumes = resumes;
        this.applications = applications;
        this.messages = messages;
        this.ai = ai;
    }

    public Map<String, Object> generate(String auth, Long candidateId, Map<String, Object> body) throws IOException {
        User user = AuthSupport.requireUser(auth, users);
        if (!"ENTERPRISE".equals(normalizeRole(user.userRole))) throw new AppException(403, "无权限生成候选人洞察");

        JobApplication application = resolveApplication(candidateId, body);
        Job job = jobs.findById(application.jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        Enterprise enterprise = enterprises.findByUserId(user.id).orElseThrow(() -> new AppException(404, "企业信息不存在"));
        if (!enterprise.id.equals(job.enterpriseId)) throw new AppException(403, "无权限查看该候选人");
        Long resumeId = application.resumeId == null ? candidateId : application.resumeId;
        Resume resume = resumes.findById(resumeId).orElseThrow(() -> new AppException(404, "候选人不存在"));

        Map<String, Object> context = new LinkedHashMap<>();
        context.put("candidate", candidateMap(resume));
        context.put("job", jobMap(job));
        context.put("application", applicationMap(application));
        context.put("recentMessages", recentMessages(conversationId(application.id)));

        Map<String, Object> insight = new LinkedHashMap<>(ai.candidateInsight(context));
        insight.put("candidateId", resume.id);
        insight.put("applicationId", application.id);
        insight.put("jobId", job.id);
        insight.put("generatedAt", LocalDateTime.now());
        return insight;
    }

    private JobApplication resolveApplication(Long candidateId, Map<String, Object> body) {
        Long applicationId = longValue(body == null ? null : body.get("applicationId"));
        if (applicationId == null) {
            String conversationId = stringValue(body == null ? null : body.get("conversationId"));
            applicationId = parseConversationApplicationId(conversationId);
        }
        if (applicationId != null) {
            return applications.findById(applicationId).orElseThrow(() -> new AppException(404, "投递记录不存在"));
        }
        Long jobId = longValue(body == null ? null : body.get("jobId"));
        if (jobId != null) {
            return applications.findByResumeIdAndJobId(candidateId, jobId)
                    .orElseThrow(() -> new AppException(404, "投递记录不存在"));
        }
        throw new AppException(400, "缺少投递信息");
    }

    private List<Map<String, Object>> recentMessages(String conversationId) {
        Page<ChatMessage> page = messages.findByConversationId(conversationId, 1, 20);
        return page.getRecords().stream().map(message -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("senderType", message.senderType);
            row.put("content", message.content);
            row.put("createdAt", message.createdAt);
            return row;
        }).toList();
    }

    private static Map<String, Object> candidateMap(Resume resume) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", resume.name);
        row.put("currentCity", resume.currentCity);
        row.put("expectedCity", resume.expectedCity);
        row.put("expectedPosition", resume.expectedPosition);
        row.put("educationLevel", resume.educationLevel);
        row.put("major", resume.major);
        row.put("workYears", resume.workYears);
        row.put("workMonths", resume.workMonths);
        row.put("skillsJson", resume.skillsJson);
        row.put("experiencesJson", resume.experiencesJson);
        return row;
    }

    private static Map<String, Object> jobMap(Job job) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("jobName", job.jobName);
        row.put("department", job.department);
        row.put("city", job.city);
        row.put("salaryMin", job.salaryMin);
        row.put("salaryMax", job.salaryMax);
        row.put("educationRequirement", job.educationRequirement);
        row.put("workYearsRequirement", job.workYearsRequirement);
        row.put("jobDescription", job.jobDescription);
        row.put("requirements", job.requirements);
        row.put("skillsJson", job.skillsJson);
        return row;
    }

    private static Map<String, Object> applicationMap(JobApplication application) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("status", application.status);
        row.put("matchScore", application.matchScore);
        row.put("source", application.source);
        row.put("createdAt", application.createdAt);
        return row;
    }

    private static String conversationId(Long applicationId) {
        return CONVERSATION_PREFIX + applicationId;
    }

    private static Long parseConversationApplicationId(String conversationId) {
        if (conversationId == null || !conversationId.startsWith(CONVERSATION_PREFIX)) return null;
        try {
            return Long.parseLong(conversationId.substring(CONVERSATION_PREFIX.length()));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String normalizeRole(String role) {
        String value = role == null ? "" : role.trim().toUpperCase();
        return switch (value) {
            case "COMPANY" -> "ENTERPRISE";
            default -> value;
        };
    }

    private static Long longValue(Object value) {
        if (value instanceof Number number) return number.longValue();
        if (value instanceof String text && text.matches("\\d+")) return Long.parseLong(text);
        return null;
    }

    private static String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
