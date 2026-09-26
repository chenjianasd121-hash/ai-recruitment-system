package com.example.aimatch.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.aimatch.common.AppException;
import com.example.aimatch.common.PageData;
import com.example.aimatch.mapper.DocumentMapper;
import com.example.aimatch.mapper.EnterpriseMapper;
import com.example.aimatch.mapper.JobMapper;
import com.example.aimatch.mapper.ResumeMapper;
import com.example.aimatch.mapper.UserMapper;
import com.example.aimatch.mapper.UserProfileSettingMapper;
import com.example.aimatch.pojo.entity.DocumentFile;
import com.example.aimatch.pojo.entity.Enterprise;
import com.example.aimatch.pojo.entity.Job;
import com.example.aimatch.pojo.entity.Resume;
import com.example.aimatch.pojo.entity.User;
import com.example.aimatch.security.AuthSupport;
import com.example.aimatch.service.matching.v2.JobV2ConfigurationService;
import com.example.aimatch.service.matching.v2.ResumeEvidenceService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class DocumentService {
    private static final Logger log = LoggerFactory.getLogger(DocumentService.class);
    private static final int MAX_RESUME_COUNT = 3;
    private static final AtomicInteger PARSE_THREAD_INDEX = new AtomicInteger();
    private static final ConcurrentHashMap<Long, ParseTaskState> PARSE_TASKS = new ConcurrentHashMap<>();

    private final DocumentMapper documents;
    private final UserMapper users;
    private final ResumeMapper resumes;
    private final EnterpriseMapper enterprises;
    private final JobMapper jobs;
    private final UserProfileSettingMapper profileSettings;
    private final ObjectMapper mapper;
    private final Path uploadDir;
    private final AiParseClient aiParseClient;
    private final GraphBuildService graphBuildService;
    private final GraphSyncService graphSyncService;
    private final ResumeService resumeService;
    private final ApplicationEventPublisher events;
    private final ResumeEvidenceService resumeEvidenceService;
    private final JobV2ConfigurationService jobV2ConfigurationService;
    private final ExecutorService parseExecutor = Executors.newFixedThreadPool(2, parseThreadFactory());

    public DocumentService(DocumentMapper documents, UserMapper users, ResumeMapper resumes, EnterpriseMapper enterprises,
                           JobMapper jobs, UserProfileSettingMapper profileSettings, ObjectMapper mapper, @Value("${app.upload-dir}") String uploadDir,
                           AiParseClient aiParseClient, GraphBuildService graphBuildService, GraphSyncService graphSyncService,
                           ResumeService resumeService, ApplicationEventPublisher events,
                           ResumeEvidenceService resumeEvidenceService, JobV2ConfigurationService jobV2ConfigurationService) {
        this.documents = documents;
        this.users = users;
        this.resumes = resumes;
        this.enterprises = enterprises;
        this.jobs = jobs;
        this.profileSettings = profileSettings;
        this.mapper = mapper;
        this.uploadDir = Path.of(uploadDir);
        this.aiParseClient = aiParseClient;
        this.graphBuildService = graphBuildService;
        this.graphSyncService = graphSyncService;
        this.resumeService = resumeService;
        this.events = events;
        this.resumeEvidenceService = resumeEvidenceService;
        this.jobV2ConfigurationService = jobV2ConfigurationService;
    }

    @PreDestroy
    public void shutdownParseExecutor() {
        parseExecutor.shutdownNow();
    }

    public Map<String, Object> upload(String auth, MultipartFile file, String documentType, String title) throws IOException {
        User u = AuthSupport.requireUser(auth, users);
        if (file == null || file.isEmpty()) {
            throw new AppException(400, "上传文件不能为空");
        }
        String type = normalizeDocumentType(documentType);
        if ("RESUME".equals(type) && !"PERSONAL".equals(u.userRole)) {
            throw new AppException(403, "只有个人用户可以上传简历");
        }
        if ("RESUME".equals(type) && resumes.countByUserId(u.id) >= MAX_RESUME_COUNT) {
            throw new AppException(400, "最多只能保留 3 份简历，请删除一份后再上传");
        }
        if ("JOB".equals(type) && !"ENTERPRISE".equals(u.userRole)) {
            throw new AppException(403, "只有企业用户可以上传职位 JD");
        }
        String name = Paths.get(Optional.ofNullable(file.getOriginalFilename()).orElse("document")).getFileName().toString();
        String extension = extensionOf(name);
        if (!(".docx".equals(extension) || ".pdf".equals(extension))) {
            throw new AppException(1001, "仅支持 PDF 或 DOCX 文件");
        }
        Files.createDirectories(uploadDir);
        String savedName = UUID.randomUUID() + extension;
        Path target = uploadDir.resolve(savedName).normalize();
        if (!target.toAbsolutePath().startsWith(uploadDir.toAbsolutePath().normalize())) {
            throw new AppException(400, "文件名不合法");
        }
        file.transferTo(target);
        DocumentFile d = new DocumentFile();
        d.ownerUserId = u.id;
        d.documentType = type;
        d.title = title == null || title.isBlank() ? name : title;
        d.fileName = name;
        d.fileSize = file.getSize();
        d.fileUrl = "/files/" + savedName;
        d.status = "UPLOADED";
        d.createdAt = LocalDateTime.now();
        documents.save(d);
        return documentMapWithRelations(d);
    }

    public Map<String, Object> parse(String auth, Long documentId) {
        User actor = AuthSupport.requireUser(auth, users);
        DocumentFile d = documents.findById(documentId).orElseThrow(() -> new AppException(404, "文档不存在"));
        if (!d.ownerUserId.equals(actor.id) && !"ADMIN".equals(actor.userRole)) {
            throw new AppException(403, "无权限访问");
        }
        User owner = users.findById(d.ownerUserId).orElseThrow(() -> new AppException(404, "文档所属用户不存在"));
        if ("RESUME".equals(d.documentType) && "PERSONAL".equals(owner.userRole) && !parseEnabled(owner.id)) {
            throw new AppException(403, "请先开启简历结构化解析授权");
        }

        if ("PARSING".equals(d.status) && PARSE_TASKS.containsKey(d.id)) {
            return documentMapWithRelations(d);
        }

        d.status = "PARSING";
        d.parseError = null;
        d.parsedAt = null;
        documents.save(d);
        startParseTask(d.id);
        return documentMapWithRelations(d);
    }

    public Map<String, Object> detail(String auth, Long documentId) {
        User u = AuthSupport.requireUser(auth, users);
        DocumentFile d = documents.findById(documentId).orElseThrow(() -> new AppException(404, "文档不存在"));
        if (!d.ownerUserId.equals(u.id) && !"ADMIN".equals(u.userRole)) {
            throw new AppException(403, "无权限访问");
        }
        return documentMapWithRelations(d);
    }

    public PageData<Map<String, Object>> myDocuments(String auth, int pageNum, int pageSize) {
        User u = AuthSupport.requireUser(auth, users);
        Page<DocumentFile> source = documents.findByOwnerUserId(u.id, pageNum, pageSize);
        Page<Map<String, Object>> page = new Page<>(pageNum, pageSize);
        page.setRecords(source.getRecords().stream().map(this::documentMapWithRelations).toList());
        page.setTotal(source.getTotal());
        return PageData.of(page);
    }

    private void startParseTask(Long documentId) {
        ParseTaskState state = ParseTaskState.started();
        PARSE_TASKS.put(documentId, state);
        Future<?> future = parseExecutor.submit(() -> runParseTask(documentId, state));
        state.setFuture(future);
    }

    private void runParseTask(Long documentId, ParseTaskState state) {
        try {
            ensureNotCancelled(state);
            updateParseTask(documentId, "READING_FILE", "正在读取文档", 18);
            DocumentFile d = documents.findById(documentId).orElseThrow(() -> new AppException(404, "文档不存在"));
            User owner = users.findById(d.ownerUserId).orElseThrow(() -> new AppException(404, "文档所属用户不存在"));
            Path path = filePath(d.fileUrl);

            ensureNotCancelled(state);
            updateParseTask(documentId, "CALLING_AI", "AI 模块正在解析文档", 24);
            Map<String, Object> parsed = aiParseClient.parseDocument(d.id, d.documentType, path.toAbsolutePath().toString(), d.fileName);

            ensureNotCancelled(state);
            updateParseTask(documentId, "STRUCTURING", "正在整理解析结果", 88);
            Map<String, Object> structuredData = mapValue(parsed.get("structuredData"));

            ensureNotCancelled(state);
            updateParseTask(documentId, "SAVING_RESULT", "正在写入简历与能力图谱", 94);
            if ("RESUME".equals(d.documentType)) saveParsedResume(owner, d, structuredData);
            if ("JOB".equals(d.documentType)) saveParsedJob(owner, d, structuredData);

            ensureNotCancelled(state);
            DocumentFile latest = documents.findById(documentId).orElse(d);
            latest.status = "PARSED";
            latest.parseError = null;
            latest.parsedAt = LocalDateTime.now();
            documents.save(latest);
            updateParseTask(documentId, "COMPLETED", "解析完成", 100);
        } catch (ParseCancelledException ex) {
            log.info("Document parse cancelled, documentId={}", documentId);
        } catch (AppException ex) {
            if (!state.isCancelled()) markParseFailed(documentId, ex.getMessage());
            log.warn("Document parse failed, documentId={}, message={}", documentId, ex.getMessage());
        } catch (Exception ex) {
            if (!state.isCancelled()) markParseFailed(documentId, "文档解析失败");
            log.warn("Document parse failed, documentId={}", documentId, ex);
        } finally {
            PARSE_TASKS.remove(documentId, state);
        }
    }

    public Map<String, Object> cancelParse(String auth, Long documentId) {
        User actor = AuthSupport.requireUser(auth, users);
        DocumentFile d = documents.findById(documentId).orElseThrow(() -> new AppException(404, "文档不存在"));
        if (!d.ownerUserId.equals(actor.id) && !"ADMIN".equals(actor.userRole)) {
            throw new AppException(403, "无权限访问");
        }
        ParseTaskState state = PARSE_TASKS.remove(d.id);
        if (state != null) {
            state.cancel();
        }
        d.status = "UPLOADED";
        d.parseError = null;
        d.parsedAt = null;
        documents.save(d);
        return documentMapWithRelations(d);
    }

    private void markParseFailed(Long documentId, String message) {
        documents.findById(documentId).ifPresent(d -> {
            d.status = "FAILED";
            d.parseError = message == null || message.isBlank() ? "文档解析失败" : message;
            documents.save(d);
        });
        updateParseTask(documentId, "FAILED", "请求失败", 100);
    }

    private static void updateParseTask(Long documentId, String stage, String message, int progress) {
        ParseTaskState state = PARSE_TASKS.get(documentId);
        if (state != null) {
            state.update(stage, message, progress);
        }
    }

    private static void ensureNotCancelled(ParseTaskState state) {
        if (state.isCancelled() || Thread.currentThread().isInterrupted()) {
            throw new ParseCancelledException();
        }
    }

    public boolean delete(String auth, Long documentId) {
        User u = AuthSupport.requireUser(auth, users);
        DocumentFile d = documents.findById(documentId).orElseThrow(() -> new AppException(404, "文档不存在"));
        if (!d.ownerUserId.equals(u.id) && !"ADMIN".equals(u.userRole)) {
            throw new AppException(403, "无权限访问");
        }
        documents.deleteById(d.id);
        deletePhysicalFile(d.fileUrl);
        return true;
    }

    private void saveParsedResume(User u, DocumentFile d, Map<String, Object> data) throws IOException {
        Resume existing = resumes.findByDocumentId(d.id).orElse(null);
        boolean creating = existing == null;
        if (creating && resumes.countByUserId(u.id) >= MAX_RESUME_COUNT) {
            throw new AppException(400, "最多只能保留 3 份简历，请删除一份后再解析");
        }

        Resume r = creating ? new Resume() : existing;
        int versionNo = creating ? resumes.maxVersionNoByUserId(u.id) + 1 : (r.versionNo == null ? 1 : r.versionNo);
        String parsedName = stringValue(data.get("name"), "");
        String parsedEmail = stringValue(data.get("email"), "");
        String registeredName = stringValue(u.displayName, "");
        Set<String> manualFields = resumeService.manualPersonalFields(u);
        boolean firstOwnedResume = creating && resumes.findByUserId(u.id).isEmpty();
        boolean selfResume = creating ? firstOwnedResume || isSelfResume(parsedName, u) : ResumeService.isSelfResume(r);
        boolean firstSelfResume = creating && selfResume && firstOwnedResume;
        Map<String, Object> preservedPreference = !creating && selfResume ? preferenceEntry(r.experiencesJson) : null;
        r.userId = u.id;
        r.ownerUserId = u.id;
        r.documentId = d.id;
        r.title = resumeTitle(d, versionNo);
        r.versionNo = versionNo;
        if (creating) r.isDefault = firstSelfResume ? 1 : 0;
        r.parsedName = parsedName;
        if (creating) r.resumeOwnerType = selfResume ? "SELF" : "SAMPLE";
        if (creating) r.includeInProfile = selfResume ? 1 : 0;
        r.deleted = 0;
        r.parseStatus = "PARSED";
        if (creating || r.createdAt == null) r.createdAt = LocalDateTime.now();
        if (selfResume) {
            String parsedGender = stringValue(data.get("gender"), "");
            String parsedPhone = stringValue(data.get("phone"), "");
            String parsedCurrentCity = stringValue(data.get("currentCity"), "");
            String parsedExpectedCity = stringValue(data.get("expectedCity"), "");
            String parsedExpectedPosition = stringValue(data.get("expectedPosition"), "");
            Integer parsedAge = intValue(data.get("age"), 0);
            if (parsedAge != null && parsedAge <= 0) parsedAge = null;

            r.name = mergePersonalText(manualFields, "name", stringValue(registeredName, r.name), parsedName);
            r.gender = mergePersonalText(manualFields, "gender", r.gender, parsedGender);
            r.age = mergePersonalNumber(manualFields, "age", r.age, parsedAge);
            r.phone = mergePersonalText(manualFields, "phone", stringValue(u.phone, r.phone), parsedPhone);
            r.email = mergePersonalText(manualFields, "email", stringValue(u.email, r.email), parsedEmail);
            r.currentCity = mergePersonalText(manualFields, "currentCity", r.currentCity, parsedCurrentCity);
            r.expectedCity = mergePersonalText(manualFields, "expectedCity", r.expectedCity, parsedExpectedCity);
            r.expectedPosition = mergePersonalText(manualFields, "expectedPosition", r.expectedPosition, parsedExpectedPosition);
        } else {
            r.name = stringValue(parsedName, stringValue(registeredName, u.username));
            r.gender = stringValue(data.get("gender"), "");
            r.age = intValue(data.get("age"), 0);
            r.phone = stringValue(data.get("phone"), u.phone);
            r.email = stringValue(parsedEmail, u.email);
            r.currentCity = stringValue(data.get("currentCity"), "");
            r.expectedCity = stringValue(data.get("expectedCity"), "");
            r.expectedPosition = stringValue(data.get("expectedPosition"), "");
        }
        r.educationLevel = stringValue(data.get("educationLevel"), firstListValue(data.get("educations"), "educationLevel"));
        r.major = stringValue(data.get("major"), firstListValue(data.get("educations"), "major"));
        r.workYears = intValue(data.get("workYears"), 0);
        r.workMonths = intValue(data.get("workMonths"), 0);
        r.skillsJson = mapper.writeValueAsString(listValue(data.get("skills")));
        List<Object> entries = resumeEntries(data);
        if (preservedPreference != null) entries.add(preservedPreference);
        r.experiencesJson = mapper.writeValueAsString(entries);
        r.updatedAt = LocalDateTime.now();
        resumes.save(r);
        try {
            resumeEvidenceService.writeParsedEvidence(r, data);
        } catch (IOException | RuntimeException ex) {
            log.warn("V2 resume evidence dual-write failed, resumeId={}", r.id, ex);
        }
        if (selfResume) resumeService.syncParsedPersonalInfo(u, r);
        graphBuildService.rebuildResumeGraph(r.id, r.name, r.skillsJson);
        if (selfResume && r.isDefault != null && r.isDefault != 0) {
            events.publishEvent(new RecommendationPrewarmEvent(u.id, r.id));
        }
    }

    private String mergePersonalText(Set<String> manualFields, String field, String manualValue, String parsedValue) {
        return manualFields.contains(field) ? stringValue(manualValue, parsedValue) : stringValue(parsedValue, manualValue);
    }

    private Integer mergePersonalNumber(Set<String> manualFields, String field, Integer manualValue, Integer parsedValue) {
        return manualFields.contains(field) ? manualValue != null ? manualValue : parsedValue
                : parsedValue != null ? parsedValue : manualValue;
    }

    private boolean isSelfResume(String parsedName, User user) {
        String normalizedParsedName = normalizeOwnerName(parsedName);
        if (normalizedParsedName.isBlank()) return false;
        String displayName = normalizeOwnerName(user.displayName);
        if (!displayName.isBlank()) return normalizedParsedName.equals(displayName);
        String username = normalizeOwnerName(user.username);
        return !username.isBlank() && normalizedParsedName.equals(username);
    }

    private static String normalizeOwnerName(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", "").toLowerCase();
    }

    private String resumeTitle(DocumentFile document, int versionNo) {
        String title = stringValue(document.title, "");
        if (!title.isBlank()) return title;
        return "我的简历-版本" + versionNo;
    }

    private void saveParsedJob(User u, DocumentFile d, Map<String, Object> data) throws IOException {
        Enterprise e = enterprises.findByUserId(u.id).orElseThrow(() -> new AppException(400, "企业信息不存在"));
        Job j = new Job();
        j.enterpriseId = e.id;
        j.documentId = d.id;
        j.jobName = stringValue(data.get("jobName"), d.title.replace(".pdf", "").replace(".docx", "").replace(".doc", ""));
        j.department = stringValue(data.get("department"), "");
        j.city = stringValue(data.get("city"), e.city == null || e.city.isBlank() ? "" : e.city);
        j.salaryMin = intValue(data.get("salaryMin"), 0);
        j.salaryMax = intValue(data.get("salaryMax"), 0);
        j.educationRequirement = stringValue(data.get("educationRequirement"), "");
        j.workYearsRequirement = intValue(data.get("workYearsRequirement"), 0);
        j.jobDescription = stringValue(data.get("jobDescription"), "");
        j.requirements = stringValue(data.get("requirements"), "");
        j.skillsJson = mapper.writeValueAsString(listValue(data.get("skills")));
        j.status = "OPEN";
        j.parseStatus = "PARSED";
        j.versionNo = jobs.findActiveByEnterpriseId(e.id).size() + 1;
        j.jobType = stringValue(data.get("jobType"), stringValue(data.get("direction"), ""));
        j.deleted = 0;
        j.createdAt = LocalDateTime.now();
        j.updatedAt = LocalDateTime.now();
        jobs.save(j);
        try {
            jobV2ConfigurationService.writeParsedJob(j, data);
        } catch (IOException | RuntimeException ex) {
            log.warn("V2 job requirement dual-write failed, jobId={}", j.id, ex);
        }
        graphBuildService.rebuildJobGraph(j.id, j.jobName, j.skillsJson);
        try {
            graphSyncService.syncJobGraph(j.id);
        } catch (IOException | RuntimeException ex) {
            log.warn("Parsed job graph sync failed, jobId={}", j.id, ex);
        }
    }

    private Path filePath(String fileUrl) {
        if (fileUrl == null || !fileUrl.startsWith("/files/")) {
            throw new AppException(404, "文件不存在");
        }
        Path target = uploadDir.resolve(fileUrl.substring("/files/".length())).normalize();
        if (!target.toAbsolutePath().startsWith(uploadDir.toAbsolutePath().normalize()) || !Files.exists(target)) {
            throw new AppException(404, "文件不存在");
        }
        return target;
    }

    private Map<String, Object> mapValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((k, v) -> result.put(String.valueOf(k), v));
            return result;
        }
        return Map.of();
    }

    private List<?> listValue(Object value) {
        return value instanceof List<?> list ? list : List.of();
    }

    private List<Object> resumeEntries(Map<String, Object> data) {
        List<Object> entries = new ArrayList<>();
        appendResumeEntries(entries, data.get("experiences"), "WORK");
        appendResumeEntries(entries, data.get("educations"), "EDUCATION");
        appendResumeEntries(entries, data.get("projects"), "PROJECT");
        appendResumeEntries(entries, data.get("certificates"), "CERTIFICATE");
        appendResumeEntries(entries, data.get("awards"), "AWARD");
        appendResumeEntries(entries, data.get("languages"), "LANGUAGE");
        appendResumeEntries(entries, data.get("portfolios"), "PORTFOLIO");
        String summary = stringValue(data.get("summary"), "");
        if (!summary.isBlank()) {
            entries.add(new LinkedHashMap<>(Map.of("experienceType", "SUMMARY", "summary", summary)));
        }
        return entries;
    }

    private Map<String, Object> preferenceEntry(String experiencesJson) throws IOException {
        List<Map<String, Object>> entries = mapper.readValue(ResumeService.nullToEmptyJson(experiencesJson),
                new TypeReference<List<Map<String, Object>>>() {});
        return entries.stream().filter(entry -> {
            String type = stringValue(entry.getOrDefault("experienceType", entry.get("type")), "").toUpperCase();
            return "PREFERENCE".equals(type) || !stringValue(entry.get("currentStatus"), "").isBlank()
                    || !stringValue(entry.get("employmentType"), "").isBlank()
                    || !stringValue(entry.get("expectedSalary"), "").isBlank();
        }).findFirst().map(LinkedHashMap::new).orElse(null);
    }

    private void appendResumeEntries(List<Object> target, Object value, String type) {
        for (Object item : listValue(value)) {
            Map<String, Object> entry = new LinkedHashMap<>();
            if (item instanceof Map<?, ?> map) {
                map.forEach((key, itemValue) -> entry.put(String.valueOf(key), itemValue));
            } else if (item != null && !String.valueOf(item).isBlank()) {
                entry.put("description", String.valueOf(item));
            }
            if (entry.values().stream().anyMatch(DocumentService::meaningfulValue)) {
                entry.putIfAbsent("experienceType", type);
                target.add(entry);
            }
        }
    }

    private static boolean meaningfulValue(Object value) {
        if (value == null) return false;
        if (value instanceof String text) return !text.isBlank();
        if (value instanceof Number number) return number.doubleValue() != 0;
        if (value instanceof java.util.Collection<?> collection) return !collection.isEmpty();
        return true;
    }

    private String firstListValue(Object value, String key) {
        for (Object item : listValue(value)) {
            if (item instanceof Map<?, ?> map) {
                String text = stringValue(map.get(key), "");
                if (!text.isBlank()) return text;
            }
        }
        return "";
    }

    private String stringValue(Object value, String fallback) {
        if (value == null) return fallback == null ? "" : fallback;
        String text = String.valueOf(value);
        return text.isBlank() ? fallback == null ? "" : fallback : text;
    }

    private Integer intValue(Object value, int fallback) {
        if (value instanceof Number number) return number.intValue();
        if (value instanceof String text && text.matches("\\d+")) return Integer.parseInt(text);
        return fallback;
    }

    private boolean parseEnabled(Long userId) {
        return profileSettings.findByUserId(userId)
                .map(setting -> enabled(setting.parseEnabled))
                .orElse(true);
    }

    private static boolean enabled(Integer value) {
        return value == null || value != 0;
    }

    private String normalizeDocumentType(String documentType) {
        if ("RESUME".equals(documentType)) return "RESUME";
        if ("JOB".equals(documentType) || "JOB_DESC".equals(documentType)) return "JOB";
        throw new AppException(400, "文档类型不支持");
    }

    private String extensionOf(String fileName) {
        String lower = fileName.toLowerCase();
        int dot = lower.lastIndexOf('.');
        return dot >= 0 ? lower.substring(dot) : "";
    }

    private void deletePhysicalFile(String fileUrl) {
        if (fileUrl == null || !fileUrl.startsWith("/files/")) {
            return;
        }
        try {
            Path target = uploadDir.resolve(fileUrl.substring("/files/".length())).normalize();
            if (target.toAbsolutePath().startsWith(uploadDir.toAbsolutePath().normalize())) {
                Files.deleteIfExists(target);
            }
        } catch (IOException ignored) {
        }
    }

    private Map<String, Object> documentMapWithRelations(DocumentFile d) {
        Map<String, Object> m = documentMap(d);
        if ("RESUME".equals(d.documentType)) {
            resumes.findByDocumentId(d.id).ifPresent(resume -> {
                Map<String, Object> resumeInfo = new LinkedHashMap<>();
                resumeInfo.put("resumeId", resume.id);
                resumeInfo.put("id", resume.id);
                resumeInfo.put("title", resume.title);
                resumeInfo.put("name", resume.name);
                resumeInfo.put("parsedName", resume.parsedName);
                resumeInfo.put("ownerUserId", resume.ownerUserId == null ? resume.userId : resume.ownerUserId);
                resumeInfo.put("resumeOwnerType", resume.resumeOwnerType == null || resume.resumeOwnerType.isBlank() ? "SELF" : resume.resumeOwnerType);
                resumeInfo.put("includeInProfile", resume.includeInProfile == null || resume.includeInProfile != 0);
                resumeInfo.put("isDefault", resume.isDefault != null && resume.isDefault != 0);
                resumeInfo.put("versionNo", resume.versionNo);
                resumeInfo.put("parseStatus", resume.parseStatus);
                resumeInfo.put("updatedAt", resume.updatedAt);
                m.put("resumeId", resume.id);
                m.put("generatedResumeId", resume.id);
                m.put("resume", resumeInfo);
            });
        }
        if ("JOB".equals(d.documentType)) {
            jobs.findByDocumentId(d.id).ifPresent(job -> {
                Map<String, Object> jobInfo = new LinkedHashMap<>();
                jobInfo.put("jobId", job.id);
                jobInfo.put("id", job.id);
                jobInfo.put("title", job.jobName);
                jobInfo.put("jobName", job.jobName);
                jobInfo.put("status", job.status);
                jobInfo.put("parseStatus", job.parseStatus == null || job.parseStatus.isBlank() ? "PARSED" : job.parseStatus);
                jobInfo.put("versionNo", job.versionNo == null ? 1 : job.versionNo);
                jobInfo.put("createdAt", job.createdAt);
                jobInfo.put("updatedAt", job.updatedAt == null ? job.createdAt : job.updatedAt);
                m.put("jobId", job.id);
                m.put("generatedJobId", job.id);
                m.put("job", jobInfo);
            });
        }
        return m;
    }

    public static Map<String, Object> documentMap(DocumentFile d) {
        Map<String, Object> m = new LinkedHashMap<>();
        ParseProgress progress = parseProgress(d);
        m.put("documentId", d.id);
        m.put("documentType", d.documentType);
        m.put("title", d.title);
        m.put("fileName", d.fileName);
        m.put("fileSize", d.fileSize);
        m.put("fileUrl", d.fileUrl);
        m.put("status", d.status);
        m.put("parseStage", progress.stage());
        m.put("parseProgress", progress.value());
        m.put("parseMessage", progress.message());
        m.put("parseError", d.parseError);
        m.put("ownerUserId", d.ownerUserId);
        m.put("createdAt", d.createdAt);
        m.put("parsedAt", d.parsedAt);
        return m;
    }

    private static ParseProgress parseProgress(DocumentFile d) {
        String status = d.status == null ? "" : d.status.toUpperCase();
        if ("PARSED".equals(status)) {
            return new ParseProgress(100, "COMPLETED", "解析完成");
        }
        if ("FAILED".equals(status)) {
            return new ParseProgress(100, "FAILED", "请求失败");
        }
        if ("PARSING".equals(status)) {
            ParseTaskState state = PARSE_TASKS.get(d.id);
            if (state == null) {
                return new ParseProgress(30, "CALLING_AI", "AI 模块正在解析文档");
            }
            return new ParseProgress(state.estimatedProgress(), state.stage, state.message);
        }
        if ("UPLOADED".equals(status)) {
            return new ParseProgress(0, "UPLOADED", "已上传，等待解析");
        }
        return new ParseProgress(0, "IDLE", "");
    }

    private static ThreadFactory parseThreadFactory() {
        return task -> {
            Thread thread = new Thread(task, "document-parse-" + PARSE_THREAD_INDEX.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }

    private record ParseProgress(int value, String stage, String message) {
    }

    private static class ParseCancelledException extends RuntimeException {
    }

    private static class ParseTaskState {
        private final LocalDateTime startedAt;
        private volatile String stage;
        private volatile String message;
        private volatile int lastProgress;
        private volatile boolean cancelled;
        private volatile Future<?> future;

        private ParseTaskState(LocalDateTime startedAt, String stage, String message, int lastProgress) {
            this.startedAt = startedAt;
            this.stage = stage;
            this.message = message;
            this.lastProgress = lastProgress;
        }

        static ParseTaskState started() {
            return new ParseTaskState(LocalDateTime.now(), "QUEUED", "解析任务已启动", 12);
        }

        void setFuture(Future<?> future) {
            this.future = future;
        }

        void cancel() {
            cancelled = true;
            update("CANCELLED", "已取消解析", 8);
            Future<?> currentFuture = future;
            if (currentFuture != null) {
                currentFuture.cancel(true);
            }
        }

        boolean isCancelled() {
            return cancelled;
        }

        synchronized void update(String stage, String message, int progress) {
            this.stage = stage;
            this.message = message;
            this.lastProgress = Math.max(this.lastProgress, clampProgress(progress));
        }

        synchronized int estimatedProgress() {
            long elapsedSeconds = Math.max(0, Duration.between(startedAt, LocalDateTime.now()).toSeconds());
            int estimated = switch (stage) {
                case "QUEUED" -> Math.min(16, 12 + (int) elapsedSeconds);
                case "READING_FILE" -> Math.min(24, 18 + (int) elapsedSeconds * 2);
                case "CALLING_AI" -> Math.min(88, 24 + (int) elapsedSeconds * 2);
                case "STRUCTURING" -> 90;
                case "SAVING_RESULT" -> 96;
                case "COMPLETED", "FAILED" -> 100;
                default -> Math.min(88, lastProgress + 1);
            };
            lastProgress = Math.max(lastProgress, clampProgress(estimated));
            return lastProgress;
        }

        private static int clampProgress(int value) {
            return Math.max(0, Math.min(100, value));
        }
    }
}
