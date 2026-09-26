package com.example.aimatch.service;

import com.example.aimatch.common.AppException;
import com.example.aimatch.mapper.ResumeMapper;
import com.example.aimatch.mapper.UserMapper;
import com.example.aimatch.mapper.UserProfileSettingMapper;
import com.example.aimatch.pojo.entity.Resume;
import com.example.aimatch.pojo.entity.User;
import com.example.aimatch.pojo.entity.UserProfileSetting;
import com.example.aimatch.security.AuthSupport;
import com.example.aimatch.service.matching.v2.ResumeEvidenceService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.context.ApplicationEventPublisher;

@Service
public class ResumeService {
    private final UserMapper users;
    private final ResumeMapper resumes;
    private final UserProfileSettingMapper profileSettings;
    private final ObjectMapper mapper;
    private final GraphBuildService graphBuildService;
    private final GraphSyncService graphSyncService;
    private final ApplicationEventPublisher events;
    private final ResumeEvidenceService resumeEvidenceService;

    public ResumeService(UserMapper users, ResumeMapper resumes, UserProfileSettingMapper profileSettings, ObjectMapper mapper,
                         GraphBuildService graphBuildService, GraphSyncService graphSyncService, ApplicationEventPublisher events,
                         ResumeEvidenceService resumeEvidenceService) {
        this.users = users;
        this.resumes = resumes;
        this.profileSettings = profileSettings;
        this.mapper = mapper;
        this.graphBuildService = graphBuildService;
        this.graphSyncService = graphSyncService;
        this.events = events;
        this.resumeEvidenceService = resumeEvidenceService;
    }

    public Map<String, Object> myResume(String auth) throws IOException {
        return defaultResume(auth);
    }

    public List<Map<String, Object>> myResumes(String auth) {
        User u = AuthSupport.requireUser(auth, users);
        return resumes.findAllByUserId(u.id).stream().map(this::safeToMap).toList();
    }

    public List<Map<String, Object>> recommendableResumes(String auth) {
        User u = AuthSupport.requireUser(auth, users);
        return resumes.findRecommendableByUserId(u.id).stream().map(this::safeToMap).toList();
    }

    public Map<String, Object> defaultResume(String auth) throws IOException {
        User u = AuthSupport.requireUser(auth, users);
        return toMap(resumes.findByUserId(u.id).orElseThrow(() -> new AppException(404, "请先上传并解析简历")));
    }

    public Map<String, Object> getMyResumeById(String auth, Long resumeId) throws IOException {
        User u = AuthSupport.requireUser(auth, users);
        return toMap(requireOwnedResume(u, resumeId));
    }

    @Transactional
    public boolean updateMyResume(String auth, Map<String, Object> body) throws IOException {
        User u = AuthSupport.requireUser(auth, users);
        Resume r = resumes.findByUserId(u.id).orElseGet(() -> newResume(u.id));
        applyResumeBody(r, body);
        resumes.save(r);
        if (r.documentId == null) resumeEvidenceService.writeManualEvidence(r);
        graphBuildService.rebuildResumeGraph(r.id, r.name, r.skillsJson);
        publishRecommendationPrewarm(r);
        return true;
    }

    @Transactional
    public boolean updateMyResumeById(String auth, Long resumeId, Map<String, Object> body) throws IOException {
        User u = AuthSupport.requireUser(auth, users);
        Resume r = requireOwnedResume(u, resumeId);
        applyResumeBody(r, body);
        resumes.save(r);
        if (r.documentId == null) resumeEvidenceService.writeManualEvidence(r);
        graphBuildService.rebuildResumeGraph(r.id, r.name, r.skillsJson);
        publishRecommendationPrewarm(r);
        return true;
    }

    @Transactional
    public boolean setDefaultResume(String auth, Long resumeId) throws IOException {
        User u = AuthSupport.requireUser(auth, users);
        Resume r = requireOwnedResume(u, resumeId);
        if (!isSelfResume(r)) {
            throw new AppException(400, "样例简历不能设为默认简历");
        }
        Resume currentProfile = resumes.findByUserId(u.id).orElse(null);
        if (currentProfile != null && !currentProfile.id.equals(r.id)) {
            copyPersonalProfileToResume(u, currentProfile, r);
        }
        resumes.clearDefaultByUserId(u.id);
        r.isDefault = 1;
        r.updatedAt = LocalDateTime.now();
        resumes.save(r);
        publishRecommendationPrewarm(r);
        return true;
    }

    private void publishRecommendationPrewarm(Resume resume) {
        if (resume == null || resume.id == null || resume.userId == null || !enabled(resume.isDefault)
                || !isSelfResume(resume) || !includeInProfile(resume) || deleted(resume)) return;
        events.publishEvent(new RecommendationPrewarmEvent(resume.userId, resume.id));
    }

    @Transactional
    public Map<String, Object> updateResumeOwnerType(String auth, Long resumeId, Map<String, Object> body) throws IOException {
        User u = AuthSupport.requireUser(auth, users);
        Resume r = requireOwnedResume(u, resumeId);
        String ownerType = normalizeResumeOwnerType(body.getOrDefault("resumeOwnerType",
                body.getOrDefault("ownerType", body.get("sourceType"))));
        boolean selfResume = "SELF".equals(ownerType);
        boolean wasDefault = enabled(r.isDefault);

        r.resumeOwnerType = ownerType;
        r.includeInProfile = selfResume ? 1 : 0;
        if (selfResume) {
            boolean hasOtherDefault = resumes.findDefaultByUserId(u.id)
                    .filter(defaultResume -> !defaultResume.id.equals(r.id))
                    .isPresent();
            r.isDefault = hasOtherDefault ? 0 : 1;
        } else {
            r.isDefault = 0;
        }
        r.updatedAt = LocalDateTime.now();
        resumes.save(r);

        if (!selfResume && wasDefault) {
            resumes.findLatestByUserId(u.id).ifPresent(next -> {
                next.isDefault = 1;
                next.updatedAt = LocalDateTime.now();
                resumes.save(next);
            });
        }
        if (selfResume) syncParsedPersonalInfo(u, r);
        return toMap(r);
    }

    @Transactional
    public void syncParsedPersonalInfo(User user, Resume source) throws IOException {
        if (!isSelfResume(source) || deleted(source)) return;
        Resume profile = resumes.findByUserId(user.id).orElse(source);
        Set<String> manualFields = manualPersonalFields(user);
        boolean profileChanged = false;
        boolean userChanged = false;

        String parsedName = firstFilled(source.parsedName, source.name);
        if (!manualFields.contains("name") && filled(parsedName)) {
            if (!Objects.equals(profile.name, parsedName)) {
                profile.name = parsedName;
                profileChanged = true;
            }
            if (!Objects.equals(user.displayName, parsedName)) {
                user.displayName = parsedName;
                userChanged = true;
            }
        } else if (!filled(profile.name)) {
            profile.name = firstFilled(user.displayName, parsedName);
            profileChanged = filled(profile.name);
        }
        if (!manualFields.contains("gender") && filled(source.gender) && !Objects.equals(profile.gender, source.gender)) {
            profile.gender = source.gender;
            profileChanged = true;
        }
        if (!manualFields.contains("age") && source.age != null && source.age > 0 && !Objects.equals(profile.age, source.age)) {
            profile.age = source.age;
            profileChanged = true;
        }
        if (!manualFields.contains("phone") && filled(source.phone)) {
            if (!Objects.equals(profile.phone, source.phone)) {
                profile.phone = source.phone;
                profileChanged = true;
            }
            if (!Objects.equals(user.phone, source.phone)) {
                user.phone = source.phone;
                userChanged = true;
            }
        } else if (!filled(profile.phone) && filled(user.phone)) {
            profile.phone = user.phone;
            profileChanged = true;
        }
        if (!manualFields.contains("email") && filled(source.email)) {
            if (!Objects.equals(profile.email, source.email)) {
                profile.email = source.email;
                profileChanged = true;
            }
            if (!Objects.equals(user.email, source.email)) {
                user.email = source.email;
                userChanged = true;
            }
        } else if (!filled(profile.email) && filled(user.email)) {
            profile.email = user.email;
            profileChanged = true;
        }
        if (!manualFields.contains("currentCity") && filled(source.currentCity)
                && !Objects.equals(profile.currentCity, source.currentCity)) {
            profile.currentCity = source.currentCity;
            profileChanged = true;
        }
        if (!manualFields.contains("expectedCity") && filled(source.expectedCity)
                && !Objects.equals(profile.expectedCity, source.expectedCity)) {
            profile.expectedCity = source.expectedCity;
            profileChanged = true;
        }
        if (!manualFields.contains("expectedPosition") && filled(source.expectedPosition)
                && !Objects.equals(profile.expectedPosition, source.expectedPosition)) {
            profile.expectedPosition = source.expectedPosition;
            profileChanged = true;
        }
        profileChanged = mergePreference(profile, source, false) || profileChanged;

        if (userChanged) users.save(user);
        if (profileChanged) {
            profile.updatedAt = LocalDateTime.now();
            resumes.save(profile);
        }
    }

    Set<String> manualPersonalFields(User user) {
        Set<String> result = new LinkedHashSet<>();
        UserProfileSetting setting = profileSettings.findByUserId(user.id).orElse(null);
        if (setting != null && filled(setting.manualFieldsJson)) {
            try {
                result.addAll(mapper.readValue(setting.manualFieldsJson, new TypeReference<List<String>>() {}));
                return result;
            } catch (IOException ignored) {
            }
        }
        if (filled(user.displayName) && !user.displayName.equals(user.username)) result.add("name");
        if (filled(user.phone)) result.add("phone");
        if (filled(user.email)) result.add("email");
        return result;
    }

    private void copyPersonalProfileToResume(User user, Resume profile, Resume target) throws IOException {
        String profileName = firstFilled(profile.name, user.displayName);
        String profilePhone = firstFilled(user.phone, profile.phone);
        String profileEmail = firstFilled(user.email, profile.email);
        if (filled(profileName)) target.name = profileName;
        if (filled(profile.gender)) target.gender = profile.gender;
        if (profile.age != null) target.age = profile.age;
        if (filled(profilePhone)) target.phone = profilePhone;
        if (filled(profileEmail)) target.email = profileEmail;
        if (filled(profile.currentCity)) target.currentCity = profile.currentCity;
        if (filled(profile.expectedCity)) target.expectedCity = profile.expectedCity;
        if (filled(profile.expectedPosition)) target.expectedPosition = profile.expectedPosition;
        mergePreference(target, profile, true);
    }

    private boolean mergePreference(Resume target, Resume source, boolean sourceWins) throws IOException {
        List<Map<String, Object>> sourceEntries = mapper.readValue(nullToEmptyJson(source.experiencesJson),
                new TypeReference<List<Map<String, Object>>>() {});
        Map<String, Object> sourcePreference = preferenceEntry(sourceEntries);
        if (sourcePreference == null) return false;

        List<Map<String, Object>> targetEntries = new ArrayList<>(mapper.readValue(nullToEmptyJson(target.experiencesJson),
                new TypeReference<List<Map<String, Object>>>() {}));
        Map<String, Object> targetPreference = preferenceEntry(targetEntries);
        if (targetPreference == null) {
            targetEntries.add(new LinkedHashMap<>(sourcePreference));
            target.experiencesJson = mapper.writeValueAsString(targetEntries);
            return true;
        }

        boolean changed = false;
        for (String key : List.of("currentStatus", "employmentType", "expectedSalary")) {
            String sourceValue = stringValue(sourcePreference.get(key));
            String targetValue = stringValue(targetPreference.get(key));
            if (filled(sourceValue) && (sourceWins || !filled(targetValue)) && !sourceValue.equals(targetValue)) {
                targetPreference.put(key, sourceValue);
                changed = true;
            }
        }
        if (changed) target.experiencesJson = mapper.writeValueAsString(targetEntries);
        return changed;
    }

    private static Map<String, Object> preferenceEntry(List<Map<String, Object>> entries) {
        return entries.stream().filter(entry -> {
            String type = stringValue(entry.getOrDefault("experienceType", entry.get("type"))).toUpperCase();
            return "PREFERENCE".equals(type) || filled(stringValue(entry.get("currentStatus")))
                    || filled(stringValue(entry.get("employmentType"))) || filled(stringValue(entry.get("expectedSalary")));
        }).findFirst().orElse(null);
    }

    @Transactional
    public boolean deleteMyResume(String auth, Long resumeId) {
        User u = AuthSupport.requireUser(auth, users);
        Resume r = requireOwnedResume(u, resumeId);
        boolean wasDefault = enabled(r.isDefault);
        graphBuildService.deleteGraph("RESUME", r.id);
        graphSyncService.deleteResumeGraph(r.id);
        r.deleted = 1;
        r.isDefault = 0;
        r.includeInProfile = 0;
        r.updatedAt = LocalDateTime.now();
        resumes.save(r);
        if (wasDefault) {
            resumes.findLatestByUserId(u.id).ifPresent(next -> {
                next.isDefault = 1;
                next.updatedAt = LocalDateTime.now();
                resumes.save(next);
            });
        }
        return true;
    }

    public Map<String, Object> toMap(Resume r) throws IOException {
        List<Map<String, Object>> skills = mapper.readValue(nullToEmptyJson(r.skillsJson), new TypeReference<List<Map<String, Object>>>() {});
        List<Map<String, Object>> experiences = mapper.readValue(nullToEmptyJson(r.experiencesJson), new TypeReference<List<Map<String, Object>>>() {});
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("resumeId", r.id);
        m.put("id", r.id);
        m.put("documentId", r.documentId);
        m.put("title", resumeTitle(r));
        m.put("versionNo", r.versionNo == null ? 1 : r.versionNo);
        m.put("isDefault", enabled(r.isDefault));
        m.put("parsedName", r.parsedName);
        m.put("ownerUserId", ownerUserId(r));
        m.put("resumeOwnerType", resumeOwnerType(r));
        m.put("ownerType", resumeOwnerType(r));
        m.put("sourceType", resumeOwnerType(r));
        m.put("includeInProfile", includeInProfile(r));
        m.put("deleted", deleted(r));
        m.put("parseStatus", value(r.parseStatus, "PARSED"));
        m.put("name", r.name);
        m.put("gender", r.gender);
        m.put("age", r.age);
        m.put("phone", r.phone);
        m.put("email", r.email);
        m.put("currentCity", r.currentCity);
        m.put("expectedCity", r.expectedCity);
        m.put("educationLevel", r.educationLevel);
        m.put("major", r.major);
        m.put("workYears", r.workYears);
        m.put("workMonths", r.workMonths);
        m.put("expectedPosition", r.expectedPosition);
        m.put("skills", skills);
        m.put("experiences", experiences);
        m.put("skillCount", skills.size());
        boolean structuredEntries = experiences.stream().anyMatch(ResumeService::hasEntryType);
        m.put("projectCount", structuredEntries ? entryCount(experiences, "PROJECT") : experiences.size());
        m.put("workCount", structuredEntries ? entryCount(experiences, "WORK") : experiences.size());
        m.put("educationCount", entryCount(experiences, "EDUCATION"));
        m.put("certificateCount", entryCount(experiences, "CERTIFICATE"));
        m.put("awardCount", entryCount(experiences, "AWARD"));
        m.put("languageCount", entryCount(experiences, "LANGUAGE"));
        m.put("createdAt", r.createdAt);
        m.put("updatedAt", r.updatedAt);
        return m;
    }

    public static String nullToEmptyJson(String value) {
        return value == null || value.isBlank() ? "[]" : value;
    }

    public static int intVal(Object value, int defaultValue) {
        if (value == null || String.valueOf(value).isBlank()) return defaultValue;
        return new BigDecimal(String.valueOf(value)).intValue();
    }

    private Resume requireOwnedResume(User user, Long resumeId) {
        Resume resume = resumes.findById(resumeId).orElseThrow(() -> new AppException(404, "简历不存在"));
        if (deleted(resume)) {
            throw new AppException(404, "简历不存在");
        }
        if (!"ADMIN".equals(user.userRole) && !user.id.equals(ownerUserId(resume))) {
            throw new AppException(403, "无权限访问该简历");
        }
        return resume;
    }

    private Resume newResume(Long userId) {
        Resume resume = new Resume();
        resume.userId = userId;
        resume.ownerUserId = userId;
        resume.versionNo = resumes.maxVersionNoByUserId(userId) + 1;
        resume.title = "我的简历-版本" + resume.versionNo;
        resume.isDefault = resumes.findByUserId(userId).isEmpty() ? 1 : 0;
        resume.resumeOwnerType = "SELF";
        resume.includeInProfile = 1;
        resume.deleted = 0;
        resume.parseStatus = "PARSED";
        resume.createdAt = LocalDateTime.now();
        resume.updatedAt = resume.createdAt;
        return resume;
    }

    private void applyResumeBody(Resume r, Map<String, Object> body) throws IOException {
        r.title = value(AuthService.str(body, "title"), r.title == null ? "我的简历-版本" + (r.versionNo == null ? 1 : r.versionNo) : r.title);
        r.name = AuthService.str(body, "name");
        r.gender = AuthService.str(body, "gender");
        r.age = intVal(body.get("age"), 0);
        r.phone = AuthService.str(body, "phone");
        r.email = AuthService.str(body, "email");
        r.currentCity = AuthService.str(body, "currentCity");
        r.expectedCity = AuthService.str(body, "expectedCity");
        r.educationLevel = AuthService.str(body, "educationLevel");
        r.major = AuthService.str(body, "major");
        r.workYears = intVal(body.get("workYears"), 0);
        r.expectedPosition = AuthService.str(body, "expectedPosition");
        r.skillsJson = mapper.writeValueAsString(body.getOrDefault("skills", List.of()));
        r.experiencesJson = mapper.writeValueAsString(body.getOrDefault("experiences", List.of()));
        r.parseStatus = value(r.parseStatus, "PARSED");
        if (r.ownerUserId == null) r.ownerUserId = r.userId;
        if (r.resumeOwnerType == null || r.resumeOwnerType.isBlank()) r.resumeOwnerType = "SELF";
        if (r.includeInProfile == null) r.includeInProfile = isSelfResume(r) ? 1 : 0;
        if (r.deleted == null) r.deleted = 0;
        if (r.versionNo == null) r.versionNo = resumes.maxVersionNoByUserId(r.userId) + 1;
        if (r.createdAt == null) r.createdAt = LocalDateTime.now();
        if (r.isDefault == null) r.isDefault = resumes.countByUserId(r.userId) == 0 ? 1 : 0;
        r.updatedAt = LocalDateTime.now();
    }

    private Map<String, Object> safeToMap(Resume resume) {
        try {
            return toMap(resume);
        } catch (IOException ex) {
            throw new AppException(1004, "简历数据解析失败");
        }
    }

    private static boolean hasEntryType(Map<String, Object> entry) {
        Object value = entry.getOrDefault("experienceType", entry.get("type"));
        return value != null && !String.valueOf(value).isBlank();
    }

    private static long entryCount(List<Map<String, Object>> entries, String type) {
        return entries.stream()
                .filter(entry -> type.equalsIgnoreCase(String.valueOf(entry.getOrDefault("experienceType", entry.getOrDefault("type", "")))))
                .count();
    }

    private static boolean enabled(Integer value) {
        return value != null && value != 0;
    }

    public static Long ownerUserId(Resume resume) {
        return resume.ownerUserId == null ? resume.userId : resume.ownerUserId;
    }

    public static String resumeOwnerType(Resume resume) {
        return resume.resumeOwnerType == null || resume.resumeOwnerType.isBlank() ? "SELF" : resume.resumeOwnerType;
    }

    public static boolean isSelfResume(Resume resume) {
        return "SELF".equals(resumeOwnerType(resume));
    }

    public static boolean isMatchEligible(Resume resume) {
        return !deleted(resume) && isSelfResume(resume) && includeInProfile(resume);
    }

    public static boolean includeInProfile(Resume resume) {
        return resume.includeInProfile == null || resume.includeInProfile != 0;
    }

    public static boolean deleted(Resume resume) {
        return resume.deleted != null && resume.deleted != 0;
    }

    private static String normalizeResumeOwnerType(Object value) {
        String normalized = String.valueOf(value == null ? "" : value).trim().toUpperCase();
        if ("SELF".equals(normalized)) return "SELF";
        if ("SAMPLE".equals(normalized)) return "SAMPLE";
        throw new AppException(400, "简历类型不支持");
    }

    private static String resumeTitle(Resume resume) {
        if (resume.title != null && !resume.title.isBlank()) return resume.title;
        if (resume.name != null && !resume.name.isBlank()) return resume.name + "的简历";
        int version = resume.versionNo == null ? 1 : resume.versionNo;
        return "我的简历-版本" + version;
    }

    private static String value(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static boolean filled(String value) {
        return value != null && !value.isBlank();
    }

    private static String firstFilled(String... values) {
        for (String candidate : values) {
            if (filled(candidate)) return candidate;
        }
        return "";
    }
}
