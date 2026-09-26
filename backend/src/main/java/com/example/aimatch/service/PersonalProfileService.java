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
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PersonalProfileService {
    private static final Logger log = LoggerFactory.getLogger(PersonalProfileService.class);
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^1[3-9]\\d{9}$");
    private static final Pattern NAME_PATTERN = Pattern.compile("^[\\u4e00-\\u9fa5A-Za-z0-9·\\-\\s]+$");
    private static final Pattern ROLE_PATTERN = Pattern.compile("^[\\u4e00-\\u9fa5A-Za-z0-9·+#/\\-\\s]+$");
    private static final Pattern CITY_PATTERN = Pattern.compile("^[\\u4e00-\\u9fa5A-Za-z·\\-\\s]+$");
    private static final Set<String> EDUCATION_LEVELS = Set.of("高中", "中专", "大专", "本科", "硕士", "博士", "其他");

    private final UserMapper users;
    private final ResumeMapper resumes;
    private final UserProfileSettingMapper settings;
    private final ObjectMapper mapper;
    private final GraphBuildService graphBuildService;
    private final UserLifecycleService userLifecycle;
    private final AiParseClient aiParseClient;
    private final ResumeEvidenceService resumeEvidenceService;

    public PersonalProfileService(UserMapper users, ResumeMapper resumes, UserProfileSettingMapper settings,
                                  ObjectMapper mapper, GraphBuildService graphBuildService,
                                  UserLifecycleService userLifecycle, AiParseClient aiParseClient,
                                  ResumeEvidenceService resumeEvidenceService) {
        this.users = users;
        this.resumes = resumes;
        this.settings = settings;
        this.mapper = mapper;
        this.graphBuildService = graphBuildService;
        this.userLifecycle = userLifecycle;
        this.aiParseClient = aiParseClient;
        this.resumeEvidenceService = resumeEvidenceService;
    }

    public Map<String, Object> profile(String auth) throws IOException {
        User user = requirePersonal(auth);
        Resume resume = resumes.findByUserId(user.id).orElse(null);
        return profileMap(user, resume, settingFor(user.id));
    }

    @Transactional
    public Map<String, Object> updateProfile(String auth, Map<String, Object> body) throws IOException {
        User user = requirePersonal(auth);
        Resume resume = resumes.findByUserId(user.id).orElseGet(Resume::new);
        boolean newResume = resume.id == null;
        initializeManualResume(resume, user.id);
        UserProfileSetting setting = settingFor(user.id);
        Set<String> manualFields = manualFields(setting, user);

        if (body.containsKey("username")) updateUsername(user, AuthService.str(body, "username"));
        if (body.containsKey("name") || body.containsKey("displayName")) {
            String key = body.containsKey("name") ? "name" : "displayName";
            String name = validateName(clean(AuthService.str(body, key)));
            user.displayName = name;
            resume.name = name;
            updateManualField(manualFields, "name", name);
        }
        if (body.containsKey("avatarUrl")) user.avatarUrl = clean(AuthService.str(body, "avatarUrl"));
        if (body.containsKey("phone")) {
            String phone = clean(AuthService.str(body, "phone"));
            validatePhone(phone);
            user.phone = phone;
            resume.phone = phone;
            updateManualField(manualFields, "phone", phone);
        }
        if (body.containsKey("email")) {
            String email = clean(AuthService.str(body, "email"));
            validateEmail(email);
            user.email = email;
            resume.email = email;
            updateManualField(manualFields, "email", email);
        }
        if (body.containsKey("gender")) {
            resume.gender = clean(AuthService.str(body, "gender"));
            updateManualField(manualFields, "gender", resume.gender);
        }
        if (body.containsKey("age")) {
            resume.age = nullableInt(body.get("age"));
            updateManualField(manualFields, "age", resume.age);
        }
        if (body.containsKey("currentCity")) {
            resume.currentCity = validateCity(clean(AuthService.str(body, "currentCity")), "当前城市格式不正确");
            updateManualField(manualFields, "currentCity", resume.currentCity);
        }
        if (body.containsKey("targetCity") || body.containsKey("expectedCity")) {
            String key = body.containsKey("targetCity") ? "targetCity" : "expectedCity";
            resume.expectedCity = validateCity(clean(AuthService.str(body, key)), "意向城市格式不正确");
            updateManualField(manualFields, "expectedCity", resume.expectedCity);
        }
        if (body.containsKey("targetRole") || body.containsKey("expectedPosition")) {
            String key = body.containsKey("targetRole") ? "targetRole" : "expectedPosition";
            resume.expectedPosition = validateRole(clean(AuthService.str(body, key)));
            updateManualField(manualFields, "expectedPosition", resume.expectedPosition);
        }
        if (body.containsKey("experienceYears")) resume.workYears = nullableYear(body.get("experienceYears"));
        if (body.containsKey("workYears")) resume.workYears = nullableYear(body.get("workYears"));
        if (body.containsKey("experienceMonths")) resume.workMonths = nullableMonth(body.get("experienceMonths"));
        if (body.containsKey("workMonths")) resume.workMonths = nullableMonth(body.get("workMonths"));
        if (body.containsKey("educationLevel")) resume.educationLevel = validateEducation(clean(AuthService.str(body, "educationLevel")));
        if (body.containsKey("major")) resume.major = clean(AuthService.str(body, "major"));
        if (body.containsKey("skills")) resume.skillsJson = mapper.writeValueAsString(body.getOrDefault("skills", List.of()));
        if (body.containsKey("experiences")) resume.experiencesJson = mapper.writeValueAsString(body.getOrDefault("experiences", List.of()));

        resume.updatedAt = LocalDateTime.now();
        setting.manualFieldsJson = mapper.writeValueAsString(manualFields);
        setting.updatedAt = resume.updatedAt;
        users.save(user);
        resumes.save(resume);
        settings.save(setting);
        if (resume.documentId == null) {
            if (newResume || evidenceInputsChanged(body)) resumeEvidenceService.writeManualEvidence(resume);
            else resumeEvidenceService.backfillManualIfMissing(resume);
        }
        rebuildResumeGraphQuietly(resume, user);
        return profileMap(user, resume, setting);
    }

    private void initializeManualResume(Resume resume, Long userId) {
        resume.userId = userId;
        if (resume.ownerUserId == null) resume.ownerUserId = userId;
        if (resume.versionNo == null) resume.versionNo = resumes.maxVersionNoByUserId(userId) + 1;
        if (!filled(resume.title)) resume.title = "我的简历-版本" + resume.versionNo;
        if (!filled(resume.resumeOwnerType)) resume.resumeOwnerType = "SELF";
        if (resume.includeInProfile == null) resume.includeInProfile = 1;
        if (resume.deleted == null) resume.deleted = 0;
        if (!filled(resume.parseStatus)) resume.parseStatus = "PARSED";
        if (resume.isDefault == null) {
            boolean hasOtherDefault = resumes.findDefaultByUserId(userId)
                    .filter(current -> resume.id == null || !current.id.equals(resume.id))
                    .isPresent();
            resume.isDefault = hasOtherDefault ? 0 : 1;
        }
        if (resume.createdAt == null) resume.createdAt = LocalDateTime.now();
    }

    private static boolean evidenceInputsChanged(Map<String, Object> body) {
        return body.keySet().stream().anyMatch(Set.of("skills", "experiences", "educationLevel", "major",
                "experienceYears", "workYears", "experienceMonths", "workMonths")::contains);
    }

    public Map<String, Object> inferSkills(String auth, Map<String, Object> body) throws IOException {
        User user = requirePersonal(auth);
        UserProfileSetting setting = settingFor(user.id);
        if (!enabled(setting.parseEnabled)) {
            throw new AppException(403, "简历解析授权未开启");
        }
        String text = clean(AuthService.str(body, "text"));
        if (!filled(text)) throw new AppException(400, "简历内容不能为空");
        if (text.length() > 30000) throw new AppException(400, "简历内容过长");

        Map<String, Object> parsed = aiParseClient.parseText("RESUME", text);
        Object structuredValue = parsed.get("structuredData");
        Map<String, Object> structured = structuredValue instanceof Map<?, ?> value
                ? mapper.convertValue(value, new TypeReference<>() {})
                : Map.of();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("skills", normalizeSkillRows(structured.get("skills")));
        result.put("confidence", parsed.getOrDefault("confidence", 0));
        result.put("warnings", parsed.getOrDefault("warnings", List.of()));
        return result;
    }

    public Map<String, Object> updateSettings(String auth, Map<String, Object> body) throws IOException {
        User user = requirePersonal(auth);
        UserProfileSetting setting = settingFor(user.id);
        if (body.containsKey("parseEnabled")) setting.parseEnabled = boolInt(body.get("parseEnabled"));
        if (body.containsKey("recommendEnabled")) setting.recommendEnabled = boolInt(body.get("recommendEnabled"));
        if (body.containsKey("pushEnabled")) setting.pushEnabled = boolInt(body.get("pushEnabled"));
        setting.updatedAt = LocalDateTime.now();
        settings.save(setting);
        return profileMap(user, resumes.findByUserId(user.id).orElse(null), setting);
    }

    private User requirePersonal(String auth) {
        User user = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(user, "PERSONAL");
        return user;
    }

    private UserProfileSetting settingFor(Long userId) {
        return settings.findByUserId(userId).orElseGet(() -> {
            UserProfileSetting setting = new UserProfileSetting();
            setting.userId = userId;
            return settings.save(setting);
        });
    }

    private Set<String> manualFields(UserProfileSetting setting, User user) {
        Set<String> result = new LinkedHashSet<>();
        if (filled(setting.manualFieldsJson)) {
            try {
                result.addAll(mapper.readValue(setting.manualFieldsJson, new TypeReference<List<String>>() {}));
            } catch (IOException ex) {
                log.warn("Unable to read manual profile field sources, userId={}", user.id, ex);
            }
        } else {
            if (filled(user.displayName) && !user.displayName.equals(user.username)) result.add("name");
            if (filled(user.phone)) result.add("phone");
            if (filled(user.email)) result.add("email");
        }
        return result;
    }

    private static void updateManualField(Set<String> manualFields, String field, Object value) {
        if (value != null && (!(value instanceof String text) || !text.isBlank())) manualFields.add(field);
        else manualFields.remove(field);
    }

    private Map<String, Object> profileMap(User user, Resume resume, UserProfileSetting setting) throws IOException {
        List<Map<String, Object>> skills = readList(resume == null ? null : resume.skillsJson);
        List<Map<String, Object>> experiences = readList(resume == null ? null : resume.experiencesJson);
        List<Map<String, Object>> competencies = competencies(skills);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", user.id);
        result.put("userId", user.id);
        result.put("username", user.username);
        result.put("displayName", user.displayName);
        result.put("avatarUrl", user.avatarUrl);
        result.put("phone", firstFilled(user.phone, resume == null ? null : resume.phone));
        result.put("email", firstFilled(user.email, resume == null ? null : resume.email));
        result.put("userRole", user.userRole);
        result.put("status", user.status);
        result.put("createdAt", user.createdAt);
        result.put("resumeId", resume == null ? null : resume.id);
        result.put("name", firstFilled(resume == null ? null : resume.name, user.displayName));
        result.put("gender", resume == null ? null : resume.gender);
        result.put("age", resume == null ? null : resume.age);
        result.put("currentCity", resume == null ? null : resume.currentCity);
        result.put("targetRole", resume == null ? null : resume.expectedPosition);
        result.put("targetCity", resume == null ? null : resume.expectedCity);
        result.put("expectedPosition", resume == null ? null : resume.expectedPosition);
        result.put("expectedCity", resume == null ? null : resume.expectedCity);
        result.put("experienceYears", resume == null ? null : resume.workYears);
        result.put("experienceMonths", resume == null ? null : resume.workMonths);
        result.put("workYears", resume == null ? null : resume.workYears);
        result.put("workMonths", resume == null ? null : resume.workMonths);
        result.put("educationLevel", resume == null ? null : resume.educationLevel);
        result.put("major", resume == null ? null : resume.major);
        result.put("education", educationText(resume));
        result.put("skills", skills);
        result.put("experiences", experiences);
        result.put("skillsText", skillsText(skills));
        result.put("competencies", competencies);
        result.put("profileCompletion", completion(user, resume, skills, experiences));
        result.put("skillEvidenceCount", competencies.stream()
                .mapToInt(row -> intValue(row.get("evidenceCount"), 0))
                .sum());
        result.put("settings", settingsMap(setting));
        result.put("updatedAt", resume == null ? null : resume.updatedAt);
        result.put("dataSource", "users/resumes/user_profile_settings");
        return result;
    }

    private List<Map<String, Object>> readList(String json) throws IOException {
        List<Object> raw = mapper.readValue(ResumeService.nullToEmptyJson(json), new TypeReference<List<Object>>() {});
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object item : raw) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> row = new LinkedHashMap<>();
                map.forEach((key, value) -> row.put(String.valueOf(key), value));
                rows.add(row);
            } else if (item != null) {
                rows.add(new LinkedHashMap<>(Map.of("name", String.valueOf(item))));
            }
        }
        return rows;
    }

    private List<Map<String, Object>> normalizeSkillRows(Object value) {
        if (!(value instanceof List<?> raw)) return List.of();
        List<Map<String, Object>> skills = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Object item : raw) {
            Map<String, Object> skill = item instanceof Map<?, ?> map
                    ? mapper.convertValue(map, new TypeReference<>() {})
                    : new LinkedHashMap<>(Map.of("skillName", strValue(item)));
            String name = firstFilled(strValue(skill.get("skillName")), strValue(skill.get("name"))).trim();
            if (!filled(name) || !seen.add(name.toLowerCase())) continue;
            skill.put("skillName", name);
            skill.putIfAbsent("name", name);
            skill.putIfAbsent("skillType", "专业技能");
            skill.put("level", 0);
            skill.put("weight", 0);
            skill.put("requiredLevel", 0);
            skills.add(skill);
        }
        return skills;
    }

    private List<Map<String, Object>> competencies(List<Map<String, Object>> skills) {
        return skills.stream().map(skill -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", firstFilled(strValue(skill.get("skillName")), strValue(skill.get("name")), "未命名能力"));
            row.put("skillType", firstFilled(strValue(skill.get("skillType")), "通用能力"));
            String evidence = strValue(skill.get("evidence"));
            row.put("evidence", evidence);
            row.put("evidenceCount", filled(evidence) ? 1 : 0);
            row.put("sourceStatus", filled(evidence) ? "RESUME_EXTRACTED" : "UNSUPPORTED_CLAIM");
            row.put("source", "resumes.skills_json");
            return row;
        }).toList();
    }

    private Map<String, Object> settingsMap(UserProfileSetting setting) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("parseEnabled", enabled(setting.parseEnabled));
        result.put("recommendEnabled", enabled(setting.recommendEnabled));
        result.put("pushEnabled", enabled(setting.pushEnabled));
        result.put("updatedAt", setting.updatedAt);
        return result;
    }

    private int completion(User user, Resume resume, List<Map<String, Object>> skills,
                           List<Map<String, Object>> experiences) {
        int score = 0;
        if (filled(user.displayName) || filled(resume == null ? null : resume.name)) score += 6;
        if (filled(firstFilled(user.phone, resume == null ? null : resume.phone))) score += 5;
        if (filled(firstFilled(user.email, resume == null ? null : resume.email))) score += 5;
        if (filled(resume == null ? null : resume.currentCity)) score += 4;

        if (filled(resume == null ? null : resume.expectedPosition)) score += 6;
        if (filled(resume == null ? null : resume.expectedCity)) score += 4;
        if (hasExperienceType(experiences, "PREFERENCE")) score += 5;

        if (filled(resume == null ? null : resume.educationLevel)
                || filled(resume == null ? null : resume.major)
                || hasExperienceType(experiences, "EDUCATION")) score += 12;
        if ((resume != null && (resume.workYears != null || resume.workMonths != null))
                || hasExperienceType(experiences, "WORK")) score += 12;
        if (hasExperienceType(experiences, "PROJECT")) score += 12;
        if (!skills.isEmpty()) score += 12;
        if (hasExperienceType(experiences, "SUMMARY")) score += 7;
        if (hasExperienceType(experiences, "CERTIFICATE", "AWARD")) score += 5;
        if (hasExperienceType(experiences, "LANGUAGE", "PORTFOLIO")) score += 5;
        return Math.min(100, score);
    }

    private boolean hasExperienceType(List<Map<String, Object>> experiences, String... expectedTypes) {
        Set<String> expected = Set.of(expectedTypes);
        return experiences.stream().map(this::experienceType).anyMatch(expected::contains);
    }

    private String experienceType(Map<String, Object> experience) {
        String explicit = firstFilled(strValue(experience.get("experienceType")), strValue(experience.get("type")));
        if (filled(explicit)) return explicit.trim().toUpperCase();
        if (hasValue(experience, "schoolName", "educationLevel", "degree")) return "EDUCATION";
        if (hasValue(experience, "projectName")) return "PROJECT";
        if (hasValue(experience, "certificateName")) return "CERTIFICATE";
        if (hasValue(experience, "awardName")) return "AWARD";
        if (hasValue(experience, "languageName")) return "LANGUAGE";
        if (hasValue(experience, "linkName")
                || (hasValue(experience, "url") && !hasValue(experience, "companyName"))) return "PORTFOLIO";
        if (hasValue(experience, "summary")) return "SUMMARY";
        if (hasValue(experience, "currentStatus", "employmentType", "expectedSalary")) return "PREFERENCE";
        return "WORK";
    }

    private boolean hasValue(Map<String, Object> values, String... keys) {
        for (String key : keys) {
            if (filled(strValue(values.get(key)))) return true;
        }
        return false;
    }

    private String skillsText(List<Map<String, Object>> skills) {
        return String.join("，", skills.stream()
                .map(skill -> firstFilled(strValue(skill.get("skillName")), strValue(skill.get("name"))))
                .filter(PersonalProfileService::filled)
                .toList());
    }

    private String educationText(Resume resume) {
        if (resume == null) return "";
        if (filled(resume.educationLevel) && filled(resume.major)) return resume.educationLevel + " · " + resume.major;
        return firstFilled(resume.educationLevel, resume.major);
    }

    private static void validateEmail(String email) {
        if (filled(email) && !EMAIL_PATTERN.matcher(email).matches()) {
            throw new AppException(400, "邮箱格式不正确");
        }
    }

    private static void validatePhone(String phone) {
        if (filled(phone) && !PHONE_PATTERN.matcher(phone).matches()) {
            throw new AppException(400, "手机号格式不正确");
        }
    }

    private static String validateName(String name) {
        if (filled(name) && (name.length() < 2 || name.length() > 30 || !NAME_PATTERN.matcher(name).matches())) {
            throw new AppException(400, "姓名格式不正确");
        }
        return name;
    }

    private static String validateRole(String role) {
        if (filled(role) && (role.length() < 2 || role.length() > 50 || !ROLE_PATTERN.matcher(role).matches())) {
            throw new AppException(400, "意向岗位格式不正确");
        }
        return role;
    }

    private static String validateCity(String city, String message) {
        if (filled(city) && (city.length() < 2 || city.length() > 30 || !CITY_PATTERN.matcher(city).matches() || city.matches("^\\d+$"))) {
            throw new AppException(400, message);
        }
        return city;
    }

    private static String validateEducation(String educationLevel) {
        if (filled(educationLevel) && !EDUCATION_LEVELS.contains(educationLevel)) {
            throw new AppException(400, "学历不支持");
        }
        return educationLevel;
    }

    private void updateUsername(User user, String rawUsername) {
        String username = clean(rawUsername);
        if (username == null) throw new AppException(400, "用户名不能为空");
        userLifecycle.ensureUsernameAvailable(username, user.id);
        user.username = username;
    }

    private void rebuildResumeGraphQuietly(Resume resume, User user) {
        try {
            graphBuildService.rebuildResumeGraph(resume.id, displayName(user, resume), resume.skillsJson);
        } catch (Exception ex) {
            log.warn("Resume profile saved but graph rebuild failed, resumeId={}", resume.id, ex);
        }
    }

    private static Integer nullableInt(Object value) {
        if (value == null || String.valueOf(value).isBlank()) return null;
        return ResumeService.intVal(value, 0);
    }

    private static Integer nullableYear(Object value) {
        Integer year = nullableInt(value);
        if (year != null && (year < 0 || year > 50)) {
            throw new AppException(400, "工作年限年份不正确");
        }
        return year;
    }

    private static Integer nullableMonth(Object value) {
        Integer month = nullableInt(value);
        if (month != null && (month < 0 || month > 11)) {
            throw new AppException(400, "工作年限月份不正确");
        }
        return month;
    }

    private static int boolInt(Object value) {
        if (value instanceof Boolean bool) return bool ? 1 : 0;
        String text = String.valueOf(value);
        return ("true".equalsIgnoreCase(text) || "1".equals(text) || "yes".equalsIgnoreCase(text)) ? 1 : 0;
    }

    private static boolean enabled(Integer value) {
        return value == null || value != 0;
    }

    private static int intValue(Object value, int fallback) {
        if (value == null || String.valueOf(value).isBlank()) return fallback;
        try {
            return ResumeService.intVal(value, fallback);
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private static String strValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static String clean(String value) {
        String text = value == null ? "" : value.trim();
        return text.isEmpty() ? null : text;
    }

    private static boolean filled(String value) {
        return value != null && !value.isBlank();
    }

    private static String firstFilled(String... values) {
        for (String value : values) {
            if (filled(value)) return value;
        }
        return "";
    }

    private static String displayName(User user, Resume resume) {
        return firstFilled(resume == null ? null : resume.name, user.displayName, user.username, "未命名简历");
    }
}
