package com.example.aimatch.service.matching.v2;

import com.example.aimatch.mapper.ResumeEvidenceMapper;
import com.example.aimatch.pojo.entity.Resume;
import com.example.aimatch.pojo.entity.ResumeEvidence;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ResumeEvidenceService {
    private final ResumeEvidenceMapper evidences;
    private final ObjectMapper mapper;
    private final GraphProjectionTaskService graphTasks;

    public ResumeEvidenceService(ResumeEvidenceMapper evidences, ObjectMapper mapper,
                                 GraphProjectionTaskService graphTasks) {
        this.evidences = evidences;
        this.mapper = mapper;
        this.graphTasks = graphTasks;
    }

    @Transactional
    public int writeParsedEvidence(Resume resume, Map<String, Object> parsed) throws IOException {
        int version = evidences.latestVersion(resume.id) + 1;
        List<Map<String, Object>> source = mergeEvidence(mapList(parsed.get("evidences")), deriveEvidence(parsed));
        String parserVersion = text(parsed.get("parserVersion"), "legacy-dual-write-1");
        String modelVersion = text(parsed.get("modelVersion"), "unknown");
        String promptVersion = text(parsed.get("promptVersion"), "legacy-compatible");
        for (Map<String, Object> item : source) {
            ResumeEvidence evidence = new ResumeEvidence();
            evidence.resumeId = resume.id;
            evidence.evidenceType = normalizedEvidenceType(item);
            evidence.title = text(item.get("title"), evidence.evidenceType);
            evidence.description = text(item.get("description"), "");
            evidence.startDate = text(item.get("startDate"), "");
            evidence.endDate = text(item.get("endDate"), "");
            evidence.sourceText = text(item.get("sourceText"), evidence.description);
            evidence.sourcePage = intValue(item.get("sourcePage"), 0);
            evidence.sourceStatus = normalizedSourceStatus(text(item.get("sourceStatus"), "AI_NORMALIZED"));
            evidence.aiConfidence = decimal(item.get("confidence"), 0.7);
            evidence.verificationStatus = text(item.get("verificationStatus"), verificationStatus(item));
            evidence.structuredJson = mapper.writeValueAsString(item);
            evidence.parserVersion = parserVersion;
            evidence.modelVersion = modelVersion;
            evidence.promptVersion = promptVersion;
            evidence.evidenceVersion = version;
            evidence.createdAt = LocalDateTime.now();
            evidence.updatedAt = evidence.createdAt;
            evidences.insert(evidence);
        }
        if (!source.isEmpty()) graphTasks.enqueueResume(resume.id, version);
        return version;
    }

    @Transactional
    public int writeManualEvidence(Resume resume) throws IOException {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("evidences", manualEvidence(resume));
        payload.put("parserVersion", "manual-profile-v2");
        payload.put("modelVersion", "manual");
        payload.put("promptVersion", "manual-questionnaire-v2");
        return writeParsedEvidence(resume, payload);
    }

    @Transactional
    public synchronized List<ResumeEvidence> backfillManualIfMissing(Resume resume) {
        List<ResumeEvidence> current = resume == null || resume.id == null ? List.of() : latest(resume.id);
        if (!current.isEmpty() || resume == null || resume.id == null || resume.documentId != null) return current;
        try {
            writeManualEvidence(resume);
            return latest(resume.id);
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to build V2 evidence for a manual resume", ex);
        }
    }

    private List<Map<String, Object>> mergeEvidence(List<Map<String, Object>> explicit,
                                                    List<Map<String, Object>> derived) {
        List<Map<String, Object>> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Map<String, Object> item : explicit) addUnique(result, seen, item);
        for (Map<String, Object> item : derived) addUnique(result, seen, item);
        return result;
    }

    private void addUnique(List<Map<String, Object>> target, Set<String> seen, Map<String, Object> item) {
        String type = normalizedType(text(item.get("evidenceType"), "SKILL_CLAIM"));
        String title = text(item.get("title"), type);
        String key = type + "|" + title.toLowerCase().replaceAll("[^a-z0-9\\u4e00-\\u9fa5]+", "");
        if (seen.add(key)) target.add(item);
    }

    public List<ResumeEvidence> latest(Long resumeId) {
        return evidences.findLatestByResumeId(resumeId);
    }

    private List<Map<String, Object>> manualEvidence(Resume resume) throws IOException {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object raw : jsonList(resume.skillsJson)) {
            Map<String, Object> skill = objectMap(raw);
            String name = raw instanceof Map<?, ?>
                    ? firstText(skill.get("skillName"), skill.get("name"), skill.get("title"))
                    : text(raw, "");
            if (name.isBlank()) continue;
            Map<String, Object> evidence = new LinkedHashMap<>(skill);
            evidence.put("evidenceType", "SKILL_CLAIM");
            evidence.put("title", name);
            evidence.put("description", firstText(skill.get("evidence"), skill.get("description"),
                    "用户在问卷中填写技能：" + name));
            evidence.put("sourceText", firstText(skill.get("evidence"), skill.get("sourceText"),
                    "用户在问卷中填写技能：" + name));
            evidence.put("skills", List.of(name));
            markUserConfirmed(evidence);
            result.add(evidence);
        }

        boolean hasEducation = false;
        boolean hasWork = false;
        for (Object raw : jsonList(resume.experiencesJson)) {
            if (!(raw instanceof Map<?, ?>)) continue;
            Map<String, Object> entry = objectMap(raw);
            String type = manualEvidenceType(entry);
            if (type.isBlank()) continue;
            hasEducation = hasEducation || "EDUCATION".equals(type);
            hasWork = hasWork || "WORK".equals(type) || "INTERNSHIP".equals(type);

            Map<String, Object> evidence = new LinkedHashMap<>(entry);
            evidence.put("evidenceType", type);
            evidence.put("title", manualTitle(type, entry));
            evidence.put("description", manualDescription(entry));
            evidence.put("sourceText", manualSourceText(type, entry));
            List<String> skills = manualSkills(entry);
            if (!skills.isEmpty()) evidence.put("skills", skills);
            markUserConfirmed(evidence);
            result.add(evidence);
        }

        if (!hasEducation && (!text(resume.educationLevel, "").isBlank() || !text(resume.major, "").isBlank())) {
            Map<String, Object> evidence = new LinkedHashMap<>();
            evidence.put("evidenceType", "EDUCATION");
            evidence.put("title", firstText(resume.educationLevel, resume.major, "教育经历"));
            evidence.put("description", joinText("学历：" + text(resume.educationLevel, ""),
                    "专业：" + text(resume.major, "")));
            evidence.put("sourceText", "用户通过问卷确认" + evidence.get("description"));
            evidence.put("educationLevel", text(resume.educationLevel, ""));
            evidence.put("major", text(resume.major, ""));
            markUserConfirmed(evidence);
            result.add(evidence);
        }

        if (!hasWork && (resume.workYears != null || resume.workMonths != null)) {
            int years = resume.workYears == null ? 0 : Math.max(0, resume.workYears);
            int months = resume.workMonths == null ? 0 : Math.max(0, resume.workMonths);
            String duration = years == 0 && months == 0 ? "暂无正式工作经历" : "累计正式工作经历" + years + "年" + months + "个月";
            Map<String, Object> evidence = new LinkedHashMap<>();
            evidence.put("evidenceType", "WORK");
            evidence.put("title", "工作经验");
            evidence.put("description", duration);
            evidence.put("sourceText", "用户通过问卷确认：" + duration);
            evidence.put("workMonths", years * 12 + months);
            markUserConfirmed(evidence);
            result.add(evidence);
        }

        if (result.isEmpty()) {
            Map<String, Object> evidence = new LinkedHashMap<>();
            evidence.put("evidenceType", "IDENTITY");
            evidence.put("title", "个人档案");
            evidence.put("description", joinText("姓名：" + text(resume.name, ""),
                    "意向岗位：" + text(resume.expectedPosition, ""), "当前城市：" + text(resume.currentCity, ""),
                    "意向城市：" + text(resume.expectedCity, "")));
            evidence.put("sourceText", "用户通过手动问卷创建个人档案" +
                    (text(evidence.get("description"), "").isBlank() ? "" : "：" + evidence.get("description")));
            markUserConfirmed(evidence);
            result.add(evidence);
        }
        return result;
    }

    private List<Object> jsonList(String json) throws IOException {
        if (json == null || json.isBlank()) return List.of();
        return mapper.readValue(json, mapper.getTypeFactory().constructCollectionType(List.class, Object.class));
    }

    private static Map<String, Object> objectMap(Object value) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (value instanceof Map<?, ?> map) map.forEach((key, child) -> result.put(String.valueOf(key), child));
        return result;
    }

    private static String manualEvidenceType(Map<String, Object> entry) {
        String explicit = firstText(entry.get("experienceType"), entry.get("type")).toUpperCase();
        if ("PREFERENCE".equals(explicit) || "SUMMARY".equals(explicit)) return "";
        if (explicit.isBlank() || "LEGACY".equals(explicit)) {
            if (!firstText(entry.get("projectName")).isBlank()) explicit = "PROJECT";
            else if (!firstText(entry.get("schoolName"), entry.get("educationLevel"), entry.get("degree")).isBlank()) explicit = "EDUCATION";
            else if (!firstText(entry.get("certificateName")).isBlank()) explicit = "CERTIFICATE";
            else if (!firstText(entry.get("awardName")).isBlank()) explicit = "AWARD";
            else if (!firstText(entry.get("languageName")).isBlank()) explicit = "LANGUAGE";
            else if (!firstText(entry.get("linkName"), entry.get("url")).isBlank()) explicit = "PORTFOLIO";
            else explicit = "WORK";
        }
        String nature = firstText(entry.get("experienceNature"), entry.get("nature")).toLowerCase();
        if ("WORK".equals(explicit) && nature.contains("实习")) return "INTERNSHIP";
        if ("WORK".equals(explicit) && isNonFormalExperience(nature)) return "PROJECT";
        return normalizedType(explicit);
    }

    private static String manualTitle(String type, Map<String, Object> entry) {
        return switch (type) {
            case "PROJECT", "COMPETITION" -> firstText(entry.get("projectName"), entry.get("title"), "项目经历");
            case "EDUCATION", "COURSE" -> firstText(entry.get("schoolName"), entry.get("major"), entry.get("educationLevel"), "教育经历");
            case "CERTIFICATE" -> firstText(entry.get("certificateName"), entry.get("title"), "证书");
            case "AWARD" -> firstText(entry.get("awardName"), entry.get("title"), "奖项");
            case "LANGUAGE" -> firstText(entry.get("languageName"), entry.get("title"), "语言能力");
            case "PORTFOLIO" -> firstText(entry.get("linkName"), entry.get("title"), "作品");
            default -> firstText(entry.get("position"), entry.get("title"), entry.get("companyName"), entry.get("company"), "工作经历");
        };
    }

    private static String manualDescription(Map<String, Object> entry) {
        String points = collectionText(entry.get("points"));
        return firstText(entry.get("description"), entry.get("summary"), entry.get("responsibilities"), points);
    }

    private static String manualSourceText(String type, Map<String, Object> entry) {
        String source = firstText(entry.get("sourceText"), entry.get("evidence"));
        if (!source.isBlank()) return source;
        return joinText(manualTitle(type, entry), firstText(entry.get("companyName"), entry.get("company")),
                manualDescription(entry), collectionText(entry.get("technologies")), collectionText(entry.get("technologyStack")),
                joinText(firstText(entry.get("startDate")), firstText(entry.get("endDate"))));
    }

    private static List<String> manualSkills(Map<String, Object> entry) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String key : List.of("skills", "technologies", "technologyStack")) {
            Object value = entry.get(key);
            if (value instanceof Collection<?> values) {
                values.stream().map(item -> text(item, "")).filter(item -> !item.isBlank()).forEach(result::add);
            } else {
                String text = text(value, "");
                if (!text.isBlank()) {
                    for (String item : text.split("[,，、/;；\\s]+")) if (!item.isBlank()) result.add(item);
                }
            }
        }
        return List.copyOf(result);
    }

    private static void markUserConfirmed(Map<String, Object> evidence) {
        evidence.put("sourceStatus", "USER_CONFIRMED");
        evidence.put("confidence", 1.0);
        evidence.put("verificationStatus", "VERIFIED");
    }

    private static String collectionText(Object value) {
        if (!(value instanceof Collection<?> values)) return text(value, "");
        return String.join("、", values.stream().map(item -> text(item, "")).filter(item -> !item.isBlank()).toList());
    }

    private static String joinText(String... values) {
        return String.join("；", java.util.Arrays.stream(values)
                .map(value -> text(value, "")).filter(value -> !value.isBlank() && !value.endsWith("：")).toList());
    }

    private static String firstText(Object... values) {
        for (Object value : values) {
            String candidate = text(value, "");
            if (!candidate.isBlank()) return candidate;
        }
        return "";
    }

    private List<Map<String, Object>> deriveEvidence(Map<String, Object> parsed) {
        List<Map<String, Object>> result = new ArrayList<>();
        addDerived(result, parsed.get("skills"), "SKILL_CLAIM", "skillName", "evidence");
        addDerived(result, parsed.get("projects"), "PROJECT", "projectName", "description");
        addDerived(result, parsed.get("experiences"), "WORK", "position", "description");
        addDerived(result, parsed.get("educations"), "EDUCATION", "schoolName", "description");
        addDerived(result, parsed.get("certificates"), "CERTIFICATE", "certificateName", "description");
        addDerived(result, parsed.get("awards"), "AWARD", "awardName", "description");
        addDerived(result, parsed.get("portfolios"), "PORTFOLIO", "linkName", "description");
        return result;
    }

    private void addDerived(List<Map<String, Object>> target, Object raw, String type, String titleKey, String descriptionKey) {
        for (Map<String, Object> item : mapList(raw)) {
            Map<String, Object> evidence = new LinkedHashMap<>(item);
            evidence.put("evidenceType", derivedType(type, item));
            evidence.put("title", text(item.get(titleKey), type));
            evidence.put("description", text(item.get(descriptionKey), ""));
            evidence.put("sourceText", text(item.get("evidence"), text(item.get(descriptionKey), "")));
            evidence.put("sourceStatus", "AI_NORMALIZED");
            evidence.put("confidence", 0.7);
            if ("SKILL_CLAIM".equals(type)) evidence.put("skills", List.of(text(item.get("skillName"), "")));
            target.add(evidence);
        }
    }

    private static String derivedType(String fallback, Map<String, Object> item) {
        if (!"WORK".equals(fallback)) return fallback;
        String nature = experienceNatureText(item);
        if (nature.contains("实习")) return "INTERNSHIP";
        if (isNonFormalExperience(nature)) return "PROJECT";
        return "WORK";
    }

    private static String normalizedEvidenceType(Map<String, Object> item) {
        String type = normalizedType(text(item.get("evidenceType"), "SKILL_CLAIM"));
        if (!"WORK".equals(type) && !"INTERNSHIP".equals(type)) return type;
        String nature = experienceNatureText(item);
        if (isNonFormalExperience(nature)) return "PROJECT";
        if (nature.contains("实习")) return "INTERNSHIP";
        return type;
    }

    private static String experienceNatureText(Map<String, Object> item) {
        return (text(item.get("experienceNature"), "") + " "
                + text(item.get("title"), "") + " "
                + text(item.get("description"), "") + " "
                + text(item.get("sourceText"), "")).toLowerCase();
    }

    private static boolean isNonFormalExperience(String text) {
        return text.contains("校园") || text.contains("科研实践") || text.contains("实验室")
                || text.contains("课程") || text.contains("社团") || text.contains("志愿")
                || text.contains("未作为正式员工") || text.contains("非正式工作");
    }

    private static String verificationStatus(Map<String, Object> item) {
        String status = text(item.get("sourceStatus"), "");
        if ("ASSESSMENT_VERIFIED".equals(status) || "USER_CONFIRMED".equals(status)) return "VERIFIED";
        return "UNVERIFIED";
    }

    private static String normalizedType(String value) {
        String normalized = value.trim().toUpperCase();
        return normalized.isBlank() ? "SKILL_CLAIM" : normalized;
    }

    private static String normalizedSourceStatus(String value) {
        String normalized = value.trim().toUpperCase();
        return switch (normalized) {
            case "RESUME_EXPLICIT", "AI_NORMALIZED", "AI_INFERRED", "MISSING", "USER_CONFIRMED", "ASSESSMENT_VERIFIED" -> normalized;
            default -> "AI_NORMALIZED";
        };
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> mapList(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> copy = new LinkedHashMap<>();
                map.forEach((key, child) -> copy.put(String.valueOf(key), child));
                result.add(copy);
            }
        }
        return result;
    }

    private static String text(Object value, String fallback) {
        String text = value == null ? "" : String.valueOf(value).trim();
        return text.isBlank() ? fallback : text;
    }

    private static int intValue(Object value, int fallback) {
        if (value instanceof Number number) return number.intValue();
        try {
            return value == null ? fallback : Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static double decimal(Object value, double fallback) {
        if (value instanceof Number number) return Math.max(0, Math.min(1, number.doubleValue()));
        try {
            return value == null ? fallback : Math.max(0, Math.min(1, Double.parseDouble(String.valueOf(value))));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
