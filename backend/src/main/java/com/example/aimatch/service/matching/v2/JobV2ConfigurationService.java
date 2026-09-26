package com.example.aimatch.service.matching.v2;

import com.example.aimatch.common.AppException;
import com.example.aimatch.mapper.EnterpriseMapper;
import com.example.aimatch.mapper.JobMapper;
import com.example.aimatch.mapper.JobRequirementMapper;
import com.example.aimatch.mapper.JobWeightSnapshotMapper;
import com.example.aimatch.mapper.UserMapper;
import com.example.aimatch.pojo.entity.Enterprise;
import com.example.aimatch.pojo.entity.Job;
import com.example.aimatch.pojo.entity.JobRequirement;
import com.example.aimatch.pojo.entity.JobWeightSnapshot;
import com.example.aimatch.pojo.entity.User;
import com.example.aimatch.security.AuthSupport;
import com.example.aimatch.service.CandidateRecommendationPrewarmEvent;
import com.example.aimatch.service.ResumeService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Transactional;

@Service
public class JobV2ConfigurationService {
    public static final List<String> CATEGORIES = List.of("SKILL", "PRACTICE", "EXPERIENCE", "EDUCATION", "CITY", "QUALIFICATION");
    private static final double DEFAULT_BONUS_CAP = 5;
    private static final double MAX_BONUS_CAP = 20;
    private final UserMapper users;
    private final EnterpriseMapper enterprises;
    private final JobMapper jobs;
    private final JobRequirementMapper requirements;
    private final JobWeightSnapshotMapper weights;
    private final ObjectMapper mapper;
    private final GraphProjectionTaskService graphTasks;
    private final AlgorithmGovernanceService governance;
    private final ApplicationEventPublisher events;

    public JobV2ConfigurationService(UserMapper users, EnterpriseMapper enterprises, JobMapper jobs,
                                     JobRequirementMapper requirements, JobWeightSnapshotMapper weights, ObjectMapper mapper,
                                     GraphProjectionTaskService graphTasks, AlgorithmGovernanceService governance,
                                     ApplicationEventPublisher events) {
        this.users = users;
        this.enterprises = enterprises;
        this.jobs = jobs;
        this.requirements = requirements;
        this.weights = weights;
        this.mapper = mapper;
        this.graphTasks = graphTasks;
        this.governance = governance;
        this.events = events;
    }

    @Transactional
    public void initializeNewJob(Job job, Map<String, Object> source) throws IOException {
        writeRequirementDraft(job, source, true);
        if (weights.findLatest(job.id).isEmpty()) saveWeightDraft(job.id, defaultWeights(job, requirements.findLatestByJobId(job.id)));
    }

    @Transactional
    public void writeParsedJob(Job job, Map<String, Object> parsed) throws IOException {
        writeRequirementDraft(job, parsed, true);
        saveWeightDraft(job.id, defaultWeights(job, requirements.findLatestByJobId(job.id)));
    }

    @Transactional
    public Map<String, Object> getRequirements(String auth, Long jobId) {
        requireOwnedJob(auth, jobId);
        List<JobRequirement> rows = requirements.findLatestByJobId(jobId);
        normalizeAndPersistLocalWeights(rows);
        return requirementResponse(jobId, rows);
    }

    @Transactional
    public Map<String, Object> saveRequirements(String auth, Long jobId, Map<String, Object> body) throws IOException {
        requireOwnedJob(auth, jobId);
        writeRequirementDraft(jobs.findById(jobId).orElseThrow(), body, false);
        return requirementResponse(jobId, requirements.findLatestByJobId(jobId));
    }

    public Map<String, Object> getWeights(String auth, Long jobId) {
        requireOwnedJob(auth, jobId);
        Job job = jobs.findById(jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        JobWeightSnapshot snapshot = weights.findLatest(jobId).orElseGet(() -> defaultWeights(job, requirements.findLatestByJobId(jobId)));
        return weightMap(snapshot);
    }

    @Transactional
    public Map<String, Object> saveWeights(String auth, Long jobId, Map<String, Object> body) {
        requireOwnedJob(auth, jobId);
        JobWeightSnapshot snapshot = weightFromBody(jobId, body);
        validateDimensionTotal(snapshot);
        validatePolicy(snapshot);
        saveWeightDraft(jobId, snapshot);
        return weightMap(weights.findLatest(jobId).orElseThrow());
    }

    @Transactional
    public Map<String, Object> confirm(String auth, Long jobId) {
        User actor = requireOwnedJob(auth, jobId);
        List<JobRequirement> rows = requirements.findLatestByJobId(jobId);
        if (rows.isEmpty()) throw new AppException(400, "请先保存岗位原子要求");
        normalizeAndPersistLocalWeights(rows);
        JobWeightSnapshot snapshot = weights.findLatest(jobId).orElseThrow(() -> new AppException(400, "请先保存岗位维度权重"));
        validateConfiguration(rows, snapshot);
        for (JobRequirement row : rows) {
            row.enterpriseConfirmed = 1;
            row.updatedAt = LocalDateTime.now();
            requirements.updateById(row);
        }
        snapshot.status = "CONFIRMED";
        snapshot.confirmedBy = actor.id;
        snapshot.confirmedAt = LocalDateTime.now();
        weights.updateById(snapshot);
        graphTasks.enqueueJob(jobId, rows.get(0).requirementVersion);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("jobId", jobId);
        result.put("status", "CONFIRMED");
        result.put("requirementVersion", rows.get(0).requirementVersion);
        result.put("weightVersion", snapshot.versionNo);
        result.put("confirmedBy", actor.id);
        result.put("confirmedAt", snapshot.confirmedAt);
        result.put("requirements", rows.stream().map(this::requirementMap).toList());
        result.put("weights", weightMap(snapshot));
        events.publishEvent(new CandidateRecommendationPrewarmEvent(actor.id, jobId));
        return result;
    }

    public boolean isReady(Long jobId) {
        return !requirements.findLatestConfirmedByJobId(jobId).isEmpty() && weights.findLatestConfirmed(jobId).isPresent();
    }

    @Transactional
    public List<JobRequirement> confirmedRequirements(Long jobId) {
        List<JobRequirement> rows = requirements.findLatestConfirmedByJobId(jobId);
        if (normalizeAndPersistLocalWeights(rows) && !rows.isEmpty()) {
            graphTasks.enqueueJobRefresh(jobId, rows.get(0).requirementVersion, "requirement-weight-minimum-v1");
        }
        return rows;
    }

    public JobWeightSnapshot confirmedWeights(Long jobId) {
        return weights.findLatestConfirmed(jobId).orElseThrow(() -> new AppException(409, "岗位尚未确认V2权重"));
    }

    private void writeRequirementDraft(Job job, Map<String, Object> source, boolean deriveWhenMissing) throws IOException {
        List<Map<String, Object>> raw = mapList(source.get("jobRequirements"));
        if (raw.isEmpty() && source.get("requirementsV2") instanceof List<?>) raw = mapList(source.get("requirementsV2"));
        if (raw.isEmpty() && deriveWhenMissing) raw = deriveRequirements(job, source);
        if (raw.isEmpty()) throw new AppException(400, "岗位原子要求不能为空");
        int version = requirements.latestVersion(job.id) + 1;
        String parserVersion = text(source.get("parserVersion"), "enterprise-editor-v2");
        String modelVersion = text(source.get("modelVersion"), "manual");
        String promptVersion = text(source.get("promptVersion"), "manual-v2");
        List<JobRequirement> rows = new ArrayList<>();
        for (Map<String, Object> item : raw) {
            JobRequirement row = new JobRequirement();
            row.jobId = job.id;
            row.requirementText = firstText(item, "requirementText", "text", "name");
            if (row.requirementText.isBlank()) continue;
            row.category = category(item.get("category"));
            row.importance = importance(firstText(item, "importance", "suggestedImportance"));
            row.localWeight = clamp(intValue(firstValue(item, "localWeight", "suggestedWeight", "weight"), 0), 0, 100);
            if ("HARD".equals(row.importance)) row.localWeight = 0;
            row.threshold = clamp(decimal(item.get("threshold"), 60), 0, 100);
            row.canonicalTarget = firstText(item, "canonicalTarget", "target", "skillName");
            row.allowRelatedSkill = boolInt(item.get("allowRelatedSkill"), true);
            row.allowAiInference = boolInt(item.get("allowAiInference"), false);
            row.enterpriseConfirmed = 0;
            row.requirementVersion = version;
            row.sourceText = text(item.get("sourceText"), row.requirementText);
            row.sourceStatus = text(item.get("sourceStatus"), modelVersion.equals("manual") ? "ENTERPRISE_EDITED" : "AI_NORMALIZED");
            row.confidence = clamp(decimal(item.get("confidence"), modelVersion.equals("manual") ? 1 : 0.75), 0, 1);
            row.requiredEvidenceType = text(item.get("requiredEvidenceType"), "");
            row.structuredJson = mapper.writeValueAsString(item);
            row.parserVersion = parserVersion;
            row.modelVersion = modelVersion;
            row.promptVersion = promptVersion;
            row.createdAt = LocalDateTime.now();
            row.updatedAt = row.createdAt;
            requirements.insert(row);
            rows.add(row);
        }
        normalizeLocalWeights(rows);
        for (JobRequirement row : rows) requirements.updateById(row);
        syncJobSkillProjection(job, rows);
    }

    private void syncJobSkillProjection(Job job, List<JobRequirement> rows) throws IOException {
        List<Map<String, Object>> skills = rows.stream()
                .filter(row -> "SKILL".equals(row.category))
                .map(row -> {
                    Map<String, Object> skill = new LinkedHashMap<>();
                    skill.put("skillName", text(row.canonicalTarget, row.requirementText));
                    skill.put("skillType", "岗位要求");
                    skill.put("weight", value(row.localWeight));
                    skill.put("requiredLevel", (int) Math.round(row.threshold == null ? 60 : row.threshold));
                    skill.put("importance", row.importance);
                    skill.put("evidence", text(row.sourceText, row.requirementText));
                    return skill;
                })
                .toList();
        job.skillsJson = mapper.writeValueAsString(skills);
        job.updatedAt = LocalDateTime.now();
        jobs.save(job);
    }

    private List<Map<String, Object>> deriveRequirements(Job job, Map<String, Object> source) {
        List<Map<String, Object>> result = new ArrayList<>();
        Object rawSkills = source.get("skills");
        if (!(rawSkills instanceof List<?>)) rawSkills = readSkills(job.skillsJson);
        for (Map<String, Object> skill : mapList(rawSkills)) {
            String name = firstText(skill, "skillName", "name", "title");
            if (name.isBlank()) continue;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("requirementText", "具备" + name + "相关能力");
            item.put("category", "SKILL");
            item.put("suggestedImportance", legacyImportance(skill));
            item.put("suggestedWeight", intValue(skill.get("weight"), 0));
            item.put("threshold", intValue(skill.get("requiredLevel"), 60));
            item.put("canonicalTarget", name);
            item.put("allowRelatedSkill", true);
            item.put("allowAiInference", false);
            item.put("sourceText", text(skill.get("evidence"), job.requirements));
            item.put("sourceStatus", "AI_NORMALIZED");
            result.add(item);
        }
        if (job.workYearsRequirement != null && job.workYearsRequirement > 0) {
            result.add(simpleRequirement("至少" + job.workYearsRequirement + "年相关工作经验", "EXPERIENCE", "NORMAL", 100,
                    job.workYearsRequirement * 12, "WORK"));
        }
        if (job.educationRequirement != null && !job.educationRequirement.isBlank()) {
            result.add(simpleRequirement(job.educationRequirement + "及以上学历", "EDUCATION", "NORMAL", 100, 60, "EDUCATION"));
        }
        if (job.city != null && !job.city.isBlank()) {
            result.add(simpleRequirement("接受在" + job.city + "工作", "CITY", "NORMAL", 100, 60, "CITY"));
        }
        if (result.stream().noneMatch(item -> "PRACTICE".equals(item.get("category")))) {
            result.add(simpleRequirement("具备与岗位方向相关的项目实践", "PRACTICE", "NORMAL", 100, 60, "PROJECT"));
        }
        return result;
    }

    private Map<String, Object> simpleRequirement(String text, String category, String importance, int weight,
                                                   double threshold, String evidenceType) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("requirementText", text);
        item.put("category", category);
        item.put("suggestedImportance", importance);
        item.put("suggestedWeight", weight);
        item.put("threshold", threshold);
        item.put("canonicalTarget", category.equals("CITY") ? text.replace("接受在", "").replace("工作", "") : text);
        item.put("requiredEvidenceType", evidenceType);
        item.put("sourceText", text);
        item.put("sourceStatus", "AI_NORMALIZED");
        if ("EXPERIENCE".equals(category)) item.put("requiredMonths", (int) Math.round(threshold));
        return item;
    }

    private JobWeightSnapshot defaultWeights(Job job, List<JobRequirement> rows) {
        String formulaProfile = suggestedFormulaProfile(job);
        FormulaProfile profile = governance.activeConfig().profile(formulaProfile);
        Map<String, Integer> defaults = profile.recommendedDimensionWeights();
        Set<String> baseCategories = new LinkedHashSet<>();
        for (JobRequirement row : rows) {
            if (!"HARD".equals(row.importance) && !"BONUS".equals(row.importance)) baseCategories.add(row.category);
        }
        int total = baseCategories.stream().mapToInt(category -> defaults.getOrDefault(category, 0)).sum();
        JobWeightSnapshot snapshot = new JobWeightSnapshot();
        snapshot.skillWeight = normalizedDimension(defaults, baseCategories, total, "SKILL");
        snapshot.projectWeight = normalizedDimension(defaults, baseCategories, total, "PRACTICE");
        snapshot.experienceWeight = normalizedDimension(defaults, baseCategories, total, "EXPERIENCE");
        snapshot.educationWeight = normalizedDimension(defaults, baseCategories, total, "EDUCATION");
        snapshot.cityWeight = normalizedDimension(defaults, baseCategories, total, "CITY");
        snapshot.qualificationWeight = normalizedDimension(defaults, baseCategories, total, "QUALIFICATION");
        fixRounding(snapshot);
        snapshot.bonusCap = DEFAULT_BONUS_CAP;
        snapshot.formulaProfile = profile.code();
        snapshot.candidateAudience = suggestedCandidateAudience(job);
        snapshot.audienceImportance = "HARD";
        applyAudienceDefaults(snapshot);
        snapshot.status = "DRAFT";
        return snapshot;
    }

    private static int normalizedDimension(Map<String, Integer> defaults, Set<String> active, int total, String category) {
        if (!active.contains(category) || total <= 0) return 0;
        return (int) Math.round(defaults.getOrDefault(category, 0) * 100.0 / total);
    }

    private static void fixRounding(JobWeightSnapshot snapshot) {
        int total = dimensionTotal(snapshot);
        snapshot.skillWeight = value(snapshot.skillWeight) + (100 - total);
    }

    private void saveWeightDraft(Long jobId, JobWeightSnapshot snapshot) {
        snapshot.id = null;
        snapshot.jobId = jobId;
        snapshot.versionNo = weights.findLatest(jobId).map(row -> value(row.versionNo) + 1).orElse(1);
        snapshot.status = "DRAFT";
        snapshot.confirmedAt = null;
        snapshot.confirmedBy = null;
        snapshot.createdAt = LocalDateTime.now();
        weights.insert(snapshot);
    }

    private JobWeightSnapshot weightFromBody(Long jobId, Map<String, Object> body) {
        Map<String, Object> source = body != null && body.get("weights") instanceof Map<?, ?> map ? copyMap(map) : body;
        JobWeightSnapshot snapshot = new JobWeightSnapshot();
        snapshot.jobId = jobId;
        snapshot.skillWeight = intValue(source == null ? null : source.get("skillWeight"), 0);
        snapshot.projectWeight = intValue(source == null ? null : source.get("projectWeight"), 0);
        snapshot.experienceWeight = intValue(source == null ? null : source.get("experienceWeight"), 0);
        snapshot.educationWeight = intValue(source == null ? null : source.get("educationWeight"), 0);
        snapshot.cityWeight = intValue(source == null ? null : source.get("cityWeight"), 0);
        snapshot.qualificationWeight = intValue(source == null ? null : source.get("qualificationWeight"), 0);
        snapshot.bonusCap = clamp(decimal(source == null ? null : source.get("bonusCap"), DEFAULT_BONUS_CAP),
                0, MAX_BONUS_CAP);
        Job job = jobs.findById(jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        String fallbackProfile = weights.findLatest(jobId).map(row -> text(row.formulaProfile, ""))
                .filter(value -> !value.isBlank()).orElseGet(() -> suggestedFormulaProfile(job));
        snapshot.formulaProfile = text(source == null ? null : source.get("formulaProfile"), fallbackProfile).toUpperCase(Locale.ROOT);
        String fallbackAudience = weights.findLatest(jobId).map(row -> text(row.candidateAudience, ""))
                .filter(value -> !value.isBlank()).orElseGet(() -> suggestedCandidateAudience(job));
        String fallbackAudienceImportance = weights.findLatest(jobId).map(row -> text(row.audienceImportance, ""))
                .filter(value -> !value.isBlank()).orElse("HARD");
        snapshot.candidateAudience = candidateAudience(source == null ? fallbackAudience
                : source.getOrDefault("candidateAudience", fallbackAudience));
        snapshot.audienceImportance = audienceImportance(source == null ? fallbackAudienceImportance
                : source.getOrDefault("audienceImportance", fallbackAudienceImportance));
        snapshot.minFormalWorkMonths = nullableInt(source == null ? null : source.get("minFormalWorkMonths"), 0, 600);
        snapshot.maxFormalWorkMonths = nullableInt(source == null ? null : source.get("maxFormalWorkMonths"), 0, 600);
        snapshot.graduationYearFrom = nullableInt(source == null ? null : source.get("graduationYearFrom"), 1900, 2100);
        snapshot.graduationYearTo = nullableInt(source == null ? null : source.get("graduationYearTo"), 1900, 2100);
        applyAudienceDefaults(snapshot);
        snapshot.status = "DRAFT";
        return snapshot;
    }

    private static void applyAudienceDefaults(JobWeightSnapshot snapshot) {
        int currentYear = java.time.Year.now().getValue();
        if ("GRADUATE".equals(snapshot.candidateAudience)) {
            if (snapshot.minFormalWorkMonths == null) snapshot.minFormalWorkMonths = 0;
            if (snapshot.maxFormalWorkMonths == null) snapshot.maxFormalWorkMonths = 12;
            if (snapshot.graduationYearFrom == null) snapshot.graduationYearFrom = currentYear - 1;
            if (snapshot.graduationYearTo == null) snapshot.graduationYearTo = currentYear + 1;
        } else if ("EXPERIENCED".equals(snapshot.candidateAudience) && snapshot.minFormalWorkMonths == null) {
            snapshot.minFormalWorkMonths = 12;
        }
    }

    private void validateConfiguration(List<JobRequirement> rows, JobWeightSnapshot snapshot) {
        validateDimensionTotal(snapshot);
        validatePolicy(snapshot);
        Map<String, Integer> dimensionWeights = dimensionWeights(snapshot);
        for (String category : CATEGORIES) {
            List<JobRequirement> base = rows.stream().filter(row -> category.equals(row.category))
                    .filter(row -> !"HARD".equals(row.importance) && !"BONUS".equals(row.importance)).toList();
            int dimensionWeight = dimensionWeights.get(category);
            if (dimensionWeight > 0 && base.isEmpty()) throw new AppException(400, categoryLabel(category) + "权重大于0，但没有普通评分要求");
            if (base.stream().anyMatch(row -> value(row.localWeight) < 1)) {
                throw new AppException(400, categoryLabel(category) + "每条核心或普通要求的内部权重至少为1%");
            }
            if (!base.isEmpty() && base.stream().mapToInt(row -> value(row.localWeight)).sum() != 100) {
                throw new AppException(400, categoryLabel(category) + "维度内部要求权重必须等于100%");
            }
        }
        List<JobRequirement> bonusRows = rows.stream().filter(row -> "BONUS".equals(row.importance)).toList();
        if (!bonusRows.isEmpty()) {
            if (decimal(snapshot.bonusCap, 0) <= 0 || decimal(snapshot.bonusCap, 0) > MAX_BONUS_CAP) {
                throw new AppException(400, "存在加分项时，加分总上限必须在1-20分之间");
            }
            if (bonusRows.stream().anyMatch(row -> value(row.localWeight) < 1)
                    || bonusRows.stream().mapToInt(row -> value(row.localWeight)).sum() != 100) {
                throw new AppException(400, "所有加分项的加分池占比必须合计100%，且每项至少为1%");
            }
        }
    }

    private static void validateDimensionTotal(JobWeightSnapshot snapshot) {
        if (dimensionTotal(snapshot) != 100) throw new AppException(400, "岗位维度权重合计必须等于100%");
        if (List.of(snapshot.skillWeight, snapshot.projectWeight, snapshot.experienceWeight, snapshot.educationWeight,
                snapshot.cityWeight, snapshot.qualificationWeight).stream().anyMatch(value -> value(value) < 0 || value(value) > 100)) {
            throw new AppException(400, "岗位维度权重必须在0-100之间");
        }
    }

    private static int dimensionTotal(JobWeightSnapshot row) {
        return value(row.skillWeight) + value(row.projectWeight) + value(row.experienceWeight)
                + value(row.educationWeight) + value(row.cityWeight) + value(row.qualificationWeight);
    }

    private static Map<String, Integer> dimensionWeights(JobWeightSnapshot row) {
        Map<String, Integer> result = new LinkedHashMap<>();
        result.put("SKILL", value(row.skillWeight));
        result.put("PRACTICE", value(row.projectWeight));
        result.put("EXPERIENCE", value(row.experienceWeight));
        result.put("EDUCATION", value(row.educationWeight));
        result.put("CITY", value(row.cityWeight));
        result.put("QUALIFICATION", value(row.qualificationWeight));
        return result;
    }

    static void normalizeLocalWeights(List<JobRequirement> rows) {
        for (String category : CATEGORIES) {
            normalizeGroup(rows.stream().filter(row -> category.equals(row.category))
                    .filter(row -> !"HARD".equals(row.importance) && !"BONUS".equals(row.importance)).toList());
            rows.stream().filter(row -> category.equals(row.category))
                    .filter(row -> "HARD".equals(row.importance))
                    .forEach(row -> row.localWeight = 0);
        }
        normalizeGroup(rows.stream().filter(row -> "BONUS".equals(row.importance)).toList());
    }

    private static void normalizeGroup(List<JobRequirement> rows) {
        if (rows.isEmpty()) return;
        if (rows.size() > 100) throw new AppException(400, "同一评分维度最多配置100条核心或普通要求");
        int[] source = rows.stream().mapToInt(row -> Math.max(0, value(row.localWeight))).toArray();
        int positiveTotal = java.util.Arrays.stream(source).sum();
        if (positiveTotal == 100 && java.util.Arrays.stream(source).allMatch(weight -> weight >= 1)) return;
        int distributable = 100 - rows.size();
        double[] exact = new double[rows.size()];
        int assigned = rows.size();
        for (int i = 0; i < rows.size(); i++) {
            double ratio = positiveTotal > 0 ? source[i] / (double) positiveTotal : 1.0 / rows.size();
            exact[i] = distributable * ratio;
            rows.get(i).localWeight = 1 + (int) Math.floor(exact[i]);
            assigned += (int) Math.floor(exact[i]);
        }
        while (assigned < 100) {
            int target = 0;
            for (int i = 1; i < rows.size(); i++) {
                double currentRemainder = exact[i] - Math.floor(exact[i]);
                double targetRemainder = exact[target] - Math.floor(exact[target]);
                if (currentRemainder > targetRemainder) target = i;
            }
            rows.get(target).localWeight++;
            exact[target] = Math.floor(exact[target]);
            assigned++;
        }
    }

    private boolean normalizeAndPersistLocalWeights(List<JobRequirement> rows) {
        if (rows == null || rows.isEmpty()) return false;
        Map<Long, Integer> before = new LinkedHashMap<>();
        for (JobRequirement row : rows) before.put(row.requirementId, value(row.localWeight));
        normalizeLocalWeights(rows);
        boolean changed = false;
        for (JobRequirement row : rows) {
            if (before.getOrDefault(row.requirementId, 0) == value(row.localWeight)) continue;
            row.updatedAt = LocalDateTime.now();
            requirements.updateById(row);
            changed = true;
        }
        return changed;
    }

    private Map<String, Object> requirementResponse(Long jobId, List<JobRequirement> rows) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("jobId", jobId);
        result.put("status", rows.isEmpty() ? "NOT_INITIALIZED" : rows.stream().allMatch(row -> value(row.enterpriseConfirmed) == 1) ? "CONFIRMED" : "DRAFT");
        result.put("requirementVersion", rows.isEmpty() ? 0 : rows.get(0).requirementVersion);
        result.put("requirements", rows.stream().map(this::requirementMap).toList());
        result.put("v2Ready", isReady(jobId));
        return result;
    }

    private Map<String, Object> requirementMap(JobRequirement row) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("requirementId", row.requirementId);
        result.put("requirementText", row.requirementText);
        result.put("category", row.category);
        result.put("importance", row.importance);
        result.put("localWeight", "HARD".equals(row.importance) ? 0 : row.localWeight);
        result.put("threshold", row.threshold);
        result.put("canonicalTarget", row.canonicalTarget);
        result.put("allowRelatedSkill", value(row.allowRelatedSkill) == 1);
        result.put("allowAiInference", value(row.allowAiInference) == 1);
        result.put("enterpriseConfirmed", value(row.enterpriseConfirmed) == 1);
        result.put("sourceText", row.sourceText);
        result.put("sourceStatus", row.sourceStatus);
        result.put("confidence", row.confidence);
        result.put("requiredEvidenceType", row.requiredEvidenceType);
        return result;
    }

    private Map<String, Object> weightMap(JobWeightSnapshot row) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("jobId", row.jobId);
        result.put("versionNo", row.versionNo);
        result.put("skillWeight", value(row.skillWeight));
        result.put("projectWeight", value(row.projectWeight));
        result.put("experienceWeight", value(row.experienceWeight));
        result.put("educationWeight", value(row.educationWeight));
        result.put("cityWeight", value(row.cityWeight));
        result.put("qualificationWeight", value(row.qualificationWeight));
        result.put("bonusCap", decimal(row.bonusCap, 0) > 0 ? decimal(row.bonusCap, 0) : DEFAULT_BONUS_CAP);
        result.put("formulaProfile", text(row.formulaProfile, governance.activeConfig().defaultProfileCode()));
        result.put("candidateAudience", text(row.candidateAudience, "UNRESTRICTED"));
        result.put("audienceImportance", text(row.audienceImportance, "HARD"));
        result.put("minFormalWorkMonths", row.minFormalWorkMonths);
        result.put("maxFormalWorkMonths", row.maxFormalWorkMonths);
        result.put("graduationYearFrom", row.graduationYearFrom);
        result.put("graduationYearTo", row.graduationYearTo);
        result.put("totalWeight", dimensionTotal(row));
        result.put("status", text(row.status, "DRAFT"));
        result.put("confirmedBy", row.confirmedBy);
        result.put("confirmedAt", row.confirmedAt);
        result.put("configurationWarnings", configurationWarnings(row));
        result.put("formulaProfiles", governance.activeConfig().profiles().values().stream().map(profile -> Map.of(
                "code", profile.code(), "name", profile.name(), "description", profile.description(),
                "recommendedDimensionWeights", profile.recommendedDimensionWeights())).toList());
        return result;
    }

    private void validatePolicy(JobWeightSnapshot snapshot) {
        if (!governance.activeConfig().profiles().containsKey(text(snapshot.formulaProfile, "").toUpperCase(Locale.ROOT))) {
            throw new AppException(400, "岗位选择的公式模板不存在");
        }
        if (snapshot.minFormalWorkMonths != null && snapshot.maxFormalWorkMonths != null
                && snapshot.minFormalWorkMonths > snapshot.maxFormalWorkMonths) {
            throw new AppException(400, "最小正式工龄不能大于最大正式工龄");
        }
        if (snapshot.graduationYearFrom != null && snapshot.graduationYearTo != null
                && snapshot.graduationYearFrom > snapshot.graduationYearTo) {
            throw new AppException(400, "毕业年份起始值不能大于结束值");
        }
        if (decimal(snapshot.bonusCap, 0) < 0 || decimal(snapshot.bonusCap, 0) > MAX_BONUS_CAP) {
            throw new AppException(400, "加分总上限必须在0-20分之间");
        }
    }

    private List<String> configurationWarnings(JobWeightSnapshot snapshot) {
        List<String> warnings = new ArrayList<>();
        if (value(snapshot.cityWeight) > 40) warnings.add("城市权重超过40%，可能压过岗位核心能力");
        if (value(snapshot.skillWeight) < 10 && "TECHNOLOGY".equals(text(snapshot.formulaProfile, ""))) {
            warnings.add("技术研发模板的技能权重低于10%，请确认岗位意图");
        }
        if ("GRADUATE".equals(text(snapshot.candidateAudience, ""))
                && snapshot.maxFormalWorkMonths == null && snapshot.graduationYearFrom == null && snapshot.graduationYearTo == null) {
            warnings.add("校招岗位尚未设置最大正式工龄或毕业年份范围");
        }
        if ("UNRESTRICTED".equals(text(snapshot.candidateAudience, "UNRESTRICTED"))
                && (snapshot.minFormalWorkMonths != null || snapshot.maxFormalWorkMonths != null
                || snapshot.graduationYearFrom != null || snapshot.graduationYearTo != null)) {
            warnings.add("候选人范围为不限，但仍配置了工龄或毕业年份条件");
        }
        return warnings;
    }

    static String suggestedFormulaProfile(Job job) {
        String text = ((job == null ? "" : JobV2ConfigurationService.text(job.jobName, "")) + " "
                + (job == null ? "" : JobV2ConfigurationService.text(job.department, "")) + " "
                + (job == null ? "" : JobV2ConfigurationService.text(job.jobDescription, ""))).toLowerCase(Locale.ROOT);
        if (containsAny(text, "销售", "商务", "客户", "渠道")) return "SALES";
        if (containsAny(text, "生产", "制造", "工艺", "设备", "机械", "质量工程")) return "MANUFACTURING";
        if (containsAny(text, "财务", "会计", "审计", "税务", "金融")) return "FINANCE";
        if (containsAny(text, "医疗", "护理", "护士", "药师", "医生")) return "HEALTHCARE";
        if (containsAny(text, "教师", "教学", "培训", "课程顾问")) return "EDUCATION";
        if (containsAny(text, "物流", "仓储", "运输", "供应链")) return "LOGISTICS";
        if (containsAny(text, "视觉设计", "平面设计", "交互设计", "ui设计", "品牌设计", "内容运营", "文案", "创意")) return "DESIGN";
        if (containsAny(text, "开发", "工程师", "程序", "算法", "数据", "测试", "运维", "java", "python", "前端", "后端", "全栈", "软件", "数据库")) return "TECHNOLOGY";
        return "GENERAL";
    }

    private static String suggestedCandidateAudience(Job job) {
        String content = ((job == null ? "" : text(job.jobName, "")) + " "
                + (job == null ? "" : text(job.jobDescription, "")) + " "
                + (job == null ? "" : text(job.requirements, ""))).toLowerCase(Locale.ROOT);
        if (containsAny(content, "校招", "应届", "毕业生", "管培生", "校园招聘")) return "GRADUATE";
        if (containsAny(content, "社招", "资深", "高级", "专家")) return "EXPERIENCED";
        return "UNRESTRICTED";
    }

    private static boolean containsAny(String text, String... values) {
        for (String value : values) if (text.contains(value)) return true;
        return false;
    }

    private static String candidateAudience(Object value) {
        String normalized = text(value, "UNRESTRICTED").toUpperCase(Locale.ROOT);
        return List.of("UNRESTRICTED", "GRADUATE", "EXPERIENCED").contains(normalized) ? normalized : "UNRESTRICTED";
    }

    private static String audienceImportance(Object value) {
        String normalized = text(value, "HARD").toUpperCase(Locale.ROOT);
        return "CORE".equals(normalized) ? "CORE" : "HARD";
    }

    private static Integer nullableInt(Object value, int min, int max) {
        if (value == null || String.valueOf(value).isBlank()) return null;
        int parsed = intValue(value, min - 1);
        if (parsed < min || parsed > max) throw new AppException(400, "岗位范围配置超出允许区间");
        return parsed;
    }

    private User requireOwnedJob(String auth, Long jobId) {
        User actor = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(actor, "ENTERPRISE");
        Enterprise enterprise = enterprises.findByUserId(actor.id).orElseThrow(() -> new AppException(404, "企业信息不存在"));
        Job job = jobs.findById(jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        if (!enterprise.id.equals(job.enterpriseId)) throw new AppException(403, "无权限操作该职位");
        return actor;
    }

    private List<Map<String, Object>> readSkills(String json) {
        try {
            return mapList(mapper.readValue(ResumeService.nullToEmptyJson(json), List.class));
        } catch (IOException ignored) {
            return List.of();
        }
    }

    private static String legacyImportance(Map<String, Object> skill) {
        String value = text(skill.get("importance"), "").toUpperCase(Locale.ROOT);
        if ("CORE".equals(value)) return "CORE";
        if ("BONUS".equals(value)) return "BONUS";
        return "NORMAL";
    }

    private static String category(Object value) {
        String normalized = text(value, "SKILL").toUpperCase(Locale.ROOT);
        return CATEGORIES.contains(normalized) ? normalized : "SKILL";
    }

    private static String importance(String value) {
        String normalized = value.toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "HARD", "CORE", "NORMAL", "BONUS" -> normalized;
            case "IMPORTANT" -> "NORMAL";
            default -> "NORMAL";
        };
    }

    private static String categoryLabel(String category) {
        return switch (category) {
            case "SKILL" -> "专业技能";
            case "PRACTICE" -> "项目实践";
            case "EXPERIENCE" -> "工作经历";
            case "EDUCATION" -> "学历背景";
            case "CITY" -> "城市适配";
            case "QUALIFICATION" -> "证书奖项";
            default -> category;
        };
    }

    private static Object firstValue(Map<String, Object> source, String... keys) {
        for (String key : keys) if (source.containsKey(key) && source.get(key) != null) return source.get(key);
        return null;
    }

    private static String firstText(Map<String, Object> source, String... keys) {
        for (String key : keys) {
            String value = text(source.get(key), "");
            if (!value.isBlank()) return value;
        }
        return "";
    }

    private static Map<String, Object> copyMap(Map<?, ?> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> result.put(String.valueOf(key), value));
        return result;
    }

    private static List<Map<String, Object>> mapList(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : list) if (item instanceof Map<?, ?> map) result.add(copyMap(map));
        return result;
    }

    private static String text(Object value, String fallback) {
        String result = value == null ? "" : String.valueOf(value).trim();
        return result.isBlank() ? fallback : result;
    }

    private static int value(Integer value) {
        return value == null ? 0 : value;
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
        if (value instanceof Number number) return number.doubleValue();
        try {
            return value == null ? fallback : Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static int boolInt(Object value, boolean fallback) {
        if (value instanceof Boolean bool) return bool ? 1 : 0;
        if (value instanceof Number number) return number.intValue() == 0 ? 0 : 1;
        if (value == null) return fallback ? 1 : 0;
        return Boolean.parseBoolean(String.valueOf(value)) ? 1 : 0;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
