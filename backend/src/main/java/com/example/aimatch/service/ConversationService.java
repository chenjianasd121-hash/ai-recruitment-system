package com.example.aimatch.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.aimatch.common.AppException;
import com.example.aimatch.common.PageData;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ConversationService {
    private static final String CONVERSATION_PREFIX = "app-";
    private static final String ATTACHMENT_PREFIX = "__ATTACHMENT__|";
    private static final Set<String> ALLOWED_ATTACHMENT_EXTENSIONS = Set.of(
            ".pdf", ".doc", ".docx", ".xls", ".xlsx", ".txt", ".md", ".jpg", ".jpeg", ".png", ".webp", ".zip", ".rar"
    );

    private final UserMapper users;
    private final ApplicationMapper applications;
    private final EnterpriseMapper enterprises;
    private final JobMapper jobs;
    private final ResumeMapper resumes;
    private final MessageMapper messages;
    private final SimpMessagingTemplate messagingTemplate;
    private final Path uploadDir;

    public ConversationService(UserMapper users, ApplicationMapper applications, EnterpriseMapper enterprises,
                               JobMapper jobs, ResumeMapper resumes, MessageMapper messages,
                               SimpMessagingTemplate messagingTemplate,
                               @Value("${app.upload-dir}") String uploadDir) {
        this.users = users;
        this.applications = applications;
        this.enterprises = enterprises;
        this.jobs = jobs;
        this.resumes = resumes;
        this.messages = messages;
        this.messagingTemplate = messagingTemplate;
        this.uploadDir = Path.of(uploadDir);
    }

    public PageData<Map<String, Object>> conversations(String auth, int pageNum, int pageSize) {
        User user = AuthSupport.requireUser(auth, users);
        List<JobApplication> source = switch (normalizeRole(user.userRole)) {
            case "ENTERPRISE" -> enterpriseApplications(user);
            case "PERSONAL" -> applications.findByUserId(user.id, 1, 1000).getRecords();
            default -> throw new AppException(403, "无权限查看会话");
        };
        List<Map<String, Object>> rows = source.stream()
                .map(application -> conversationMap(user, application))
                .sorted(Comparator.comparing((Map<String, Object> item) -> String.valueOf(item.getOrDefault("lastMessageAt", ""))).reversed())
                .toList();
        return PageData.fromList(rows, pageNum, pageSize);
    }

    public PageData<Map<String, Object>> conversationMessages(String auth, String conversationId, int pageNum, int pageSize, boolean markRead) {
        User user = AuthSupport.requireUser(auth, users);
        resolveApplication(user, conversationId);
        if (markRead) {
            messages.markRead(conversationId, user.id);
            publishRead(conversationId, user.id);
        }
        Page<ChatMessage> page = messages.findByConversationId(conversationId, pageNum, pageSize);
        Page<Map<String, Object>> mapped = new Page<>(pageNum, pageSize);
        mapped.setRecords(page.getRecords().stream().map(this::messageMap).toList());
        mapped.setTotal(page.getTotal());
        return PageData.of(mapped);
    }

    public boolean markRead(String auth, String conversationId) {
        User user = AuthSupport.requireUser(auth, users);
        resolveApplication(user, conversationId);
        messages.markRead(conversationId, user.id);
        publishRead(conversationId, user.id);
        return true;
    }

    public Map<String, Object> sendMessage(String auth, String conversationId, Map<String, Object> body) {
        User user = AuthSupport.requireUser(auth, users);
        String content = AuthService.str(body, "content");
        if (content == null || content.isBlank()) throw new AppException(400, "消息内容不能为空");
        JobApplication application = resolveApplication(user, conversationId);
        Job job = jobs.findById(application.jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        Long receiverUserId = resolveReceiverUserId(user, job, application);
        ChatMessage message = new ChatMessage();
        message.conversationId = conversationId;
        message.applicationId = application.id;
        message.senderUserId = user.id;
        message.senderType = senderType(user.userRole);
        message.receiverUserId = receiverUserId;
        message.enterpriseId = job.enterpriseId;
        message.content = content.trim();
        message.readStatus = "unread";
        message.aiGenerated = 0;
        message.createdAt = LocalDateTime.now();
        messages.save(message);
        Map<String, Object> result = messageMap(message);
        publishMessage(user.id, receiverUserId, conversationId, result);
        return result;
    }

    public Map<String, Object> uploadAttachment(String auth, String conversationId, MultipartFile file) throws IOException {
        User user = AuthSupport.requireUser(auth, users);
        if (file == null || file.isEmpty()) throw new AppException(400, "上传文件不能为空");
        if (file.getSize() > 20L * 1024 * 1024) throw new AppException(400, "文件不能超过 20MB");
        String originalName = Paths.get(Optional.ofNullable(file.getOriginalFilename()).orElse("attachment")).getFileName().toString();
        String extension = extensionOf(originalName);
        if (!ALLOWED_ATTACHMENT_EXTENSIONS.contains(extension)) throw new AppException(400, "文件格式不支持");

        JobApplication application = resolveApplication(user, conversationId);
        Job job = jobs.findById(application.jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        Long receiverUserId = resolveReceiverUserId(user, job, application);

        Files.createDirectories(uploadDir);
        String savedName = UUID.randomUUID() + extension;
        Path target = uploadDir.resolve(savedName).normalize();
        if (!target.toAbsolutePath().startsWith(uploadDir.toAbsolutePath().normalize())) {
            throw new AppException(400, "文件名不合法");
        }
        file.transferTo(target);

        ChatMessage message = new ChatMessage();
        message.conversationId = conversationId;
        message.applicationId = application.id;
        message.senderUserId = user.id;
        message.senderType = senderType(user.userRole);
        message.receiverUserId = receiverUserId;
        message.enterpriseId = job.enterpriseId;
        message.content = attachmentContent(originalName, "/files/" + savedName, file.getSize());
        message.readStatus = "unread";
        message.aiGenerated = 0;
        message.createdAt = LocalDateTime.now();
        messages.save(message);
        Map<String, Object> result = messageMap(message);
        publishMessage(user.id, receiverUserId, conversationId, result);
        return result;
    }

    public void notifyApplicationSubmitted(JobApplication application) {
        Job job = jobs.findById(application.jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        Resume resume = resumes.findById(application.resumeId).orElseThrow(() -> new AppException(404, "简历不存在"));
        Enterprise enterprise = enterprises.findById(job.enterpriseId).orElseThrow(() -> new AppException(404, "企业信息不存在"));
        String content = "候选人 " + valueOrDefault(resume.name, "未命名候选人") + " 投递了职位「" + valueOrDefault(job.jobName, "未命名职位") + "」，请及时处理。";
        createApplicationMessage(application, application.userId, "personal", enterprise.userId, job.enterpriseId, content);
    }

    public void notifyApplicationStatusChanged(JobApplication application, Long enterpriseUserId, String statusText) {
        Job job = jobs.findById(application.jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        String content = "你投递的职位「" + valueOrDefault(job.jobName, "未命名职位") + "」状态更新为：" + valueOrDefault(statusText, application.status) + "。";
        createApplicationMessage(application, enterpriseUserId, "enterprise", application.userId, job.enterpriseId, content);
    }

    public void notifyInterviewCreated(JobApplication application, Long enterpriseUserId, Map<String, Object> body) {
        Job job = jobs.findById(application.jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        Map<String, Object> safeBody = body == null ? Map.of() : body;
        String time = AuthService.str(safeBody, "interviewTime");
        String method = AuthService.str(safeBody, "method");
        String content = "你投递的职位「" + valueOrDefault(job.jobName, "未命名职位") + "」已收到面试邀约"
                + (time.isBlank() ? "" : "，时间：" + time)
                + (method.isBlank() ? "" : "，方式：" + method)
                + "。";
        createApplicationMessage(application, enterpriseUserId, "enterprise", application.userId, job.enterpriseId, content);
    }

    private Map<String, Object> createApplicationMessage(JobApplication application, Long senderUserId, String senderType,
                                                         Long receiverUserId, Long enterpriseId, String content) {
        if (application == null || application.id == null || receiverUserId == null) return Map.of();
        ChatMessage message = new ChatMessage();
        message.conversationId = conversationId(application.id);
        message.applicationId = application.id;
        message.senderUserId = senderUserId;
        message.senderType = senderType;
        message.receiverUserId = receiverUserId;
        message.enterpriseId = enterpriseId;
        message.content = content;
        message.readStatus = "unread";
        message.aiGenerated = 0;
        message.createdAt = LocalDateTime.now();
        messages.save(message);
        Map<String, Object> result = messageMap(message);
        publishMessage(senderUserId, receiverUserId, message.conversationId, result);
        return result;
    }

    private List<JobApplication> enterpriseApplications(User user) {
        Enterprise enterprise = enterprises.findByUserId(user.id).orElseThrow(() -> new AppException(404, "企业信息不存在"));
        List<Long> jobIds = jobs.findByEnterpriseId(enterprise.id, 1, 1000).getRecords().stream().map(job -> job.id).toList();
        return applications.findByJobIds(jobIds, 1, 1000).getRecords();
    }

    private Map<String, Object> conversationMap(User user, JobApplication application) {
        String conversationId = conversationId(application.id);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("conversationId", conversationId);
        result.put("id", conversationId);
        result.put("applicationId", application.id);
        result.put("resumeId", application.resumeId);
        result.put("jobId", application.jobId);
        result.put("status", application.status);
        result.put("matchScore", application.matchScore == null ? 0 : Math.round(application.matchScore));
        result.put("unreadCount", messages.countUnread(conversationId, user.id));
        jobs.findById(application.jobId).ifPresent(job -> {
            result.put("jobName", job.jobName);
            result.put("enterpriseId", job.enterpriseId);
            enterprises.findById(job.enterpriseId).ifPresent(enterprise -> {
                result.put("enterpriseName", enterprise.enterpriseName);
                result.put("enterpriseCity", enterprise.city);
            });
        });
        resumes.findById(application.resumeId).ifPresent(resume -> {
            result.put("candidateName", resume.name);
            result.put("participantName", participantName(user, resume, result));
            result.put("participantRole", valueOrDefault(resume.expectedPosition, "候选人"));
            result.put("candidateEmail", resume.email);
            result.put("candidatePhone", resume.phone);
            result.put("currentCity", resume.currentCity);
            result.put("expectedPosition", resume.expectedPosition);
            result.put("workYears", resume.workYears);
        });
        if (!result.containsKey("participantName")) {
            result.put("participantName", valueOrDefault((String) result.get("enterpriseName"), "会话对象"));
        }
        result.put("title", result.get("participantName"));
        messages.findLatestByConversationId(conversationId).ifPresentOrElse(latest -> {
            result.put("lastMessage", messageMap(latest).get("content"));
            result.put("lastMessageAt", latest.createdAt);
            result.put("time", latest.createdAt);
        }, () -> {
            result.put("lastMessage", "暂无消息");
            result.put("lastMessageAt", application.createdAt);
            result.put("time", application.createdAt);
        });
        return result;
    }

    private JobApplication resolveApplication(User user, String conversationId) {
        Long applicationId = parseApplicationId(conversationId);
        JobApplication application = applications.findById(applicationId).orElseThrow(() -> new AppException(404, "会话不存在"));
        String role = normalizeRole(user.userRole);
        if ("PERSONAL".equals(role) && user.id.equals(application.userId)) return application;
        if ("ENTERPRISE".equals(role)) {
            Job job = jobs.findById(application.jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
            Enterprise enterprise = enterprises.findByUserId(user.id).orElseThrow(() -> new AppException(404, "企业信息不存在"));
            if (enterprise.id.equals(job.enterpriseId)) return application;
        }
        throw new AppException(403, "无权限查看会话");
    }

    private Long resolveReceiverUserId(User sender, Job job, JobApplication application) {
        String role = normalizeRole(sender.userRole);
        if ("ENTERPRISE".equals(role)) return application.userId;
        if ("PERSONAL".equals(role)) {
            return enterprises.findById(job.enterpriseId).map(enterprise -> enterprise.userId)
                    .orElseThrow(() -> new AppException(404, "企业信息不存在"));
        }
        throw new AppException(403, "无权限发送消息");
    }

    private void publishMessage(Long senderUserId, Long receiverUserId, String conversationId, Map<String, Object> message) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "message.created");
        event.put("conversationId", conversationId);
        event.put("message", message);
        sendUserEvent(receiverUserId, event);
        sendUserEvent(senderUserId, event);
    }

    private void publishRead(String conversationId, Long readerUserId) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "conversation.read");
        event.put("conversationId", conversationId);
        event.put("readerUserId", readerUserId);
        sendUserEvent(readerUserId, event);
    }

    private void sendUserEvent(Long userId, Map<String, Object> event) {
        if (userId == null) return;
        messagingTemplate.convertAndSendToUser(String.valueOf(userId), "/queue/conversations", event);
    }

    private Map<String, Object> messageMap(ChatMessage message) {
        Map<String, Object> result = new LinkedHashMap<>();
        Map<String, Object> attachment = parseAttachment(message.content);
        result.put("id", message.id);
        result.put("conversationId", message.conversationId);
        result.put("applicationId", message.applicationId);
        result.put("senderUserId", message.senderUserId);
        result.put("senderType", message.senderType);
        result.put("role", "enterprise".equals(message.senderType) ? "hr" : message.senderType);
        result.put("receiverUserId", message.receiverUserId);
        result.put("enterpriseId", message.enterpriseId);
        result.put("messageType", attachment == null ? "text" : "attachment");
        result.put("content", attachment == null ? message.content : "附件：" + attachment.get("attachmentName"));
        result.put("text", attachment == null ? message.content : "附件：" + attachment.get("attachmentName"));
        if (attachment != null) result.putAll(attachment);
        result.put("readStatus", message.readStatus);
        result.put("isRead", "read".equals(message.readStatus));
        result.put("aiGenerated", message.aiGenerated != null && message.aiGenerated == 1);
        result.put("createdAt", message.createdAt);
        result.put("sentAt", message.createdAt);
        return result;
    }

    private String participantName(User user, Resume resume, Map<String, Object> result) {
        if ("ENTERPRISE".equals(normalizeRole(user.userRole))) return valueOrDefault(resume.name, "候选人");
        return valueOrDefault((String) result.get("enterpriseName"), "企业 HR");
    }

    private static String conversationId(Long applicationId) {
        return CONVERSATION_PREFIX + applicationId;
    }

    private static Long parseApplicationId(String conversationId) {
        if (conversationId == null || !conversationId.startsWith(CONVERSATION_PREFIX)) {
            throw new AppException(400, "会话 ID 不支持");
        }
        try {
            return Long.parseLong(conversationId.substring(CONVERSATION_PREFIX.length()));
        } catch (NumberFormatException ex) {
            throw new AppException(400, "会话 ID 不支持");
        }
    }

    private static String senderType(String userRole) {
        return switch (normalizeRole(userRole)) {
            case "ENTERPRISE" -> "enterprise";
            case "PERSONAL" -> "personal";
            case "ADMIN" -> "admin";
            default -> "system";
        };
    }

    private static String normalizeRole(String role) {
        String value = role == null ? "" : role.trim().toUpperCase();
        return switch (value) {
            case "PERSON" -> "PERSONAL";
            case "COMPANY" -> "ENTERPRISE";
            default -> value;
        };
    }

    private static String valueOrDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String extensionOf(String name) {
        int index = name == null ? -1 : name.lastIndexOf('.');
        return index < 0 ? "" : name.substring(index).toLowerCase();
    }

    private static String attachmentContent(String name, String url, long size) {
        String encodedName = Base64.getUrlEncoder().encodeToString(name.getBytes(StandardCharsets.UTF_8));
        return ATTACHMENT_PREFIX + encodedName + "|" + url + "|" + size;
    }

    private static Map<String, Object> parseAttachment(String content) {
        if (content == null || !content.startsWith(ATTACHMENT_PREFIX)) return null;
        String[] parts = content.split("\\|", 4);
        if (parts.length < 4) return null;
        try {
            String name = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
            Map<String, Object> attachment = new LinkedHashMap<>();
            attachment.put("attachmentName", name);
            attachment.put("attachmentUrl", parts[2]);
            attachment.put("attachmentSize", Long.parseLong(parts[3]));
            return attachment;
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
