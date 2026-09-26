package com.example.aimatch.service.matching.v2;

import com.example.aimatch.common.AppException;
import com.example.aimatch.mapper.JobMapper;
import com.example.aimatch.mapper.MatchRequirementResultMapper;
import com.example.aimatch.mapper.MatchRunMapper;
import com.example.aimatch.mapper.RequirementEvidenceLinkMapper;
import com.example.aimatch.mapper.ResumeMapper;
import com.example.aimatch.pojo.entity.Job;
import com.example.aimatch.pojo.entity.JobRequirement;
import com.example.aimatch.pojo.entity.JobWeightSnapshot;
import com.example.aimatch.pojo.entity.MatchRequirementResult;
import com.example.aimatch.pojo.entity.MatchRun;
import com.example.aimatch.pojo.entity.RequirementEvidenceLink;
import com.example.aimatch.pojo.entity.Resume;
import com.example.aimatch.pojo.entity.ResumeEvidence;
import com.example.aimatch.service.match.SkillNormalizer;
import com.example.aimatch.service.match.SkillNormalizer.MatchType;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MatchingEngineV2 {
    private static final String ENGINE_VERSION = "V2_FORMULA_4";
    private static final Pattern YEAR_PATTERN = Pattern.compile("(?:19|20)\\d{2}");
    private static final List<String> DIMENSION_ORDER = JobV2ConfigurationService.CATEGORIES;
    private static final List<Set<String>> DEFAULT_COMMUTE_GROUPS = List.of(
            Set.of("广州", "佛山"), Set.of("广州", "东莞"), Set.of("深圳", "东莞"),
            Set.of("上海", "苏州", "昆山", "嘉兴"), Set.of("北京", "廊坊", "燕郊")
    );
    private final ResumeMapper resumes;
    private final JobMapper jobs;
    private final ResumeEvidenceService evidenceService;
    private final JobV2ConfigurationService configurationService;
    private final AlgorithmGovernanceService governanceService;
    private final MatchRunMapper runs;
    private final MatchRequirementResultMapper requirementResults;
    private final RequirementEvidenceLinkMapper evidenceLinks;
    private final ObjectMapper mapper;
    private final GraphProjectionTaskService graphTasks;
    private final RequirementInferenceQueueService inferenceQueue;
    private final GraphSkillRelationService graphRelationService;

    public static String currentEngineVersion() {
        return ENGINE_VERSION;
    }

    public MatchingEngineV2(ResumeMapper resumes, JobMapper jobs, ResumeEvidenceService evidenceService,
                            JobV2ConfigurationService configurationService, AlgorithmGovernanceService governanceService,
                            MatchRunMapper runs, MatchRequirementResultMapper requirementResults,
                            RequirementEvidenceLinkMapper evidenceLinks, ObjectMapper mapper,
                            GraphProjectionTaskService graphTasks, RequirementInferenceQueueService inferenceQueue,
                            GraphSkillRelationService graphRelationService) {
        this.resumes = resumes;
        this.jobs = jobs;
        this.evidenceService = evidenceService;
        this.configurationService = configurationService;
        this.governanceService = governanceService;
        this.runs = runs;
        this.requirementResults = requirementResults;
        this.evidenceLinks = evidenceLinks;
        this.mapper = mapper;
        this.graphTasks = graphTasks;
        this.inferenceQueue = inferenceQueue;
        this.graphRelationService = graphRelationService;
    }

    @Transactional
    public Map<String, Object> run(Long resumeId, Long jobId) {
        Resume resume = resumes.findById(resumeId).orElseThrow(() -> new AppException(404, "简历不存在"));
        Job job = jobs.findById(jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        List<ResumeEvidence> evidences = evidenceService.latest(resumeId);
        if (evidences.isEmpty()) evidences = evidenceService.backfillManualIfMissing(resume);
        if (evidences.isEmpty()) throw new AppException(409, "该简历尚未生成V2证据，请重新解析简历");
        List<JobRequirement> requirements = configurationService.confirmedRequirements(jobId);
        if (requirements.isEmpty()) throw new AppException(409, "该岗位尚未确认V2岗位要求");
        JobWeightSnapshot weights = configurationService.confirmedWeights(jobId);
        AlgorithmGovernanceService.AlgorithmConfig algorithm = governanceService.activeConfig();
        FormulaProfile profile = algorithm.profile(weights.formulaProfile);

        MatchRun run = startRun(resume, job, evidences, requirements, weights, algorithm, profile);
        List<EvaluatedRequirement> evaluated = new ArrayList<>();
        for (JobRequirement requirement : requirements) {
            evaluated.add(evaluate(requirement, resume, job, evidences, algorithm, profile));
        }

        Map<String, DimensionScore> dimensions = aggregateDimensions(evaluated, weights);
        double baseScore = round(dimensions.values().stream().mapToDouble(DimensionScore::contribution).sum());
        double bonus = round(evaluated.stream()
                .filter(row -> "BONUS".equals(row.requirement().importance))
                .mapToDouble(row -> requirementContribution(row, dimensions, weights))
                .sum());
        double finalScore = round(Math.min(100, baseScore + bonus));
        AudienceEvaluation audience = evaluateAudience(weights, resume, evidences);
        String eligibility = eligibility(evaluated, audience);
        int coreGapCount = coreGapCount(evaluated, audience);
        String recommendationTier = recommendationTier(eligibility, coreGapCount);
        double confidence = round(weightedConfidence(evaluated, weights));
        double completeness = round(weightedCompleteness(evaluated, weights));

        persistResults(run.runId, evaluated, dimensions, weights);
        run.eligibilityStatus = eligibility;
        run.recommendationTier = recommendationTier;
        run.coreGapCount = coreGapCount;
        run.audienceStatus = audience.status();
        run.finalScore = finalScore;
        run.confidenceScore = confidence;
        run.completenessScore = completeness;
        run.status = "COMPLETED";
        run.completedAt = LocalDateTime.now();
        runs.updateById(run);
        graphTasks.enqueueMatchRun(run.runId, run.requirementVersion);
        return resultMap(run, resume, job, evaluated, dimensions, baseScore, bonus, weights, algorithm, profile, audience);
    }

    public Readiness readiness(Long resumeId, Long jobId) {
        Resume resume = resumeId == null ? null : resumes.findById(resumeId).orElse(null);
        List<ResumeEvidence> evidences = resume == null ? List.of() : evidenceService.latest(resumeId);
        if (evidences.isEmpty() && resume != null) evidences = evidenceService.backfillManualIfMissing(resume);
        boolean resumeReady = !evidences.isEmpty();
        boolean jobReady = jobId != null && configurationService.isReady(jobId);
        List<String> reasons = new ArrayList<>();
        if (!resumeReady) reasons.add("简历尚未生成V2证据");
        if (!jobReady) reasons.add("岗位尚未确认V2要求和权重");
        return new Readiness(resumeReady, jobReady, reasons);
    }

    public Map<String, Object> getRun(String runId) {
        MatchRun run = runs.selectById(runId);
        if (run == null) throw new AppException(404, "V2匹配运行记录不存在");
        Map<String, Object> result = runMap(run);
        result.put("requirementResults", requirementResults.findByRunId(runId).stream().map(this::resultMap).toList());
        result.put("evidenceLinks", evidenceLinks.findByRunId(runId).stream().map(this::linkMap).toList());
        return result;
    }

    private MatchRun startRun(Resume resume, Job job, List<ResumeEvidence> evidences, List<JobRequirement> requirements,
                              JobWeightSnapshot weights, AlgorithmGovernanceService.AlgorithmConfig algorithm,
                              FormulaProfile profile) {
        MatchRun run = new MatchRun();
        run.runId = "v2-" + UUID.randomUUID();
        run.resumeId = resume.id;
        run.jobId = job.id;
        run.engineVersion = ENGINE_VERSION;
        run.resumeVersion = resume.versionNo == null ? 1 : resume.versionNo;
        run.evidenceVersion = evidences.get(0).evidenceVersion;
        run.jobVersion = job.versionNo == null ? 1 : job.versionNo;
        run.requirementVersion = requirements.get(0).requirementVersion;
        run.weightVersion = weights.versionNo;
        run.algorithmVersion = algorithm.algorithmVersion();
        run.algorithmSnapshotJson = json(governanceService.selectedProfileSnapshot(algorithm, profile.code()));
        run.graphVersion = GraphProjectionV2Service.GRAPH_VERSION;
        run.modelVersion = firstNonBlank(evidences.get(0).modelVersion, requirements.get(0).modelVersion, "unknown");
        run.promptVersion = firstNonBlank(evidences.get(0).promptVersion, requirements.get(0).promptVersion, "unknown");
        run.eligibilityStatus = "PENDING";
        run.recommendationTier = "PENDING";
        run.coreGapCount = 0;
        run.audienceStatus = "PENDING";
        run.status = "RUNNING";
        run.createdAt = LocalDateTime.now();
        runs.insert(run);
        return run;
    }

    private EvaluatedRequirement evaluate(JobRequirement requirement, Resume resume, Job job,
                                           List<ResumeEvidence> evidences,
                                           AlgorithmGovernanceService.AlgorithmConfig algorithm,
                                           FormulaProfile profile) {
        RequirementFit fit = switch (requirement.category) {
            case "SKILL" -> skillFit(requirement, evidences, algorithm, profile);
            case "PRACTICE" -> practiceFit(requirement, evidences, algorithm, profile);
            case "EXPERIENCE" -> isDurationExperienceRequirement(requirement)
                    ? experienceFit(requirement, resume, job, evidences)
                    : practiceFit(requirement, evidences, algorithm, profile);
            case "EDUCATION" -> educationFit(requirement, resume, evidences);
            case "CITY" -> cityFit(requirement, resume, job, evidences);
            case "QUALIFICATION" -> qualificationFit(requirement, evidences, algorithm, profile);
            default -> RequirementFit.review("不支持的岗位要求类型", "unsupported category");
        };
        String status = requirementStatus(requirement, fit);
        return new EvaluatedRequirement(requirement, fit, status);
    }

    private RequirementFit skillFit(JobRequirement requirement, List<ResumeEvidence> evidences,
                                    AlgorithmGovernanceService.AlgorithmConfig algorithm, FormulaProfile profile) {
        String target = firstNonBlank(requirement.canonicalTarget, requirement.requirementText, "");
        List<EvidenceScore> scores = new ArrayList<>();
        Map<String, List<ResumeEvidence>> unresolved = new LinkedHashMap<>();
        for (ResumeEvidence evidence : evidences) {
            if (!allowsEvidence(requirement, evidence)) continue;
            Map<String, Object> structured = structured(evidence.structuredJson);
            Set<String> candidateSkills = new LinkedHashSet<>(stringList(structured.get("skills")));
            if ("SKILL_CLAIM".equals(evidence.evidenceType) && evidence.title != null) candidateSkills.add(evidence.title);
            if (candidateSkills.isEmpty()) candidateSkills.add(evidence.title == null ? "" : evidence.title);
            for (String candidate : candidateSkills) {
                SkillNormalizer.SkillRelation relation = V2SkillRelationPolicy.relation(target, candidate, profile);
                if (relation.type() == MatchType.NONE) {
                    if (value(requirement.allowRelatedSkill) == 1) {
                        unresolved.computeIfAbsent(SkillNormalizer.normalizeKey(candidate), ignored -> new ArrayList<>()).add(evidence);
                    }
                    continue;
                }
                if (value(requirement.allowRelatedSkill) == 0 && relation.type() != MatchType.EXACT && relation.type() != MatchType.ALIAS) continue;
                double coefficient = relation.score();
                double raw = evidenceQuality(evidence, structured, profile) * coefficient * 100;
                double score = Math.min(raw, sourceCap(evidence, algorithm, profile));
                scores.add(explicitScore(evidence, relation.type().name(), coefficient, round(score),
                        "证据“" + safe(evidence.title) + "”通过" + relation.type().name() + "关系支持" + target));
            }
        }
        if (scores.isEmpty() && !unresolved.isEmpty()) {
            graphRelationService.findBest(target, unresolved.keySet()).ifPresent(graph -> {
                List<ResumeEvidence> linked = unresolved.getOrDefault(graph.candidateKey(), List.of());
                for (ResumeEvidence evidence : linked) {
                    double coefficient = directedOrProfileCoefficient(profile, target, graph.candidateKey(),
                            graph.relationType(), graph.coefficient());
                    double raw = evidenceQuality(evidence, structured(evidence.structuredJson), profile) * coefficient * 100;
                    double score = Math.min(raw, sourceCap(evidence, algorithm, profile));
                    scores.add(explicitScore(evidence, graph.relationType(), coefficient, round(score),
                            "Neo4j关系路径有限支持技能要求“" + target + "”"));
                }
            });
        }
        return combineWithInference(requirement, evidences, algorithm, profile, scores,
                "技能证据质量 × 技能关系系数，并应用证据来源上限", "未找到支持该技能要求的可用证据", false);
    }

    private RequirementFit practiceFit(JobRequirement requirement, List<ResumeEvidence> evidences,
                                       AlgorithmGovernanceService.AlgorithmConfig algorithm, FormulaProfile profile) {
        String canonicalTarget = safe(requirement.canonicalTarget);
        String requirementText = safe(requirement.requirementText);
        String target = firstNonBlank(requirementText, canonicalTarget, "");
        List<EvidenceScore> scores = new ArrayList<>();
        for (ResumeEvidence evidence : evidences) {
            if (!Set.of("PROJECT", "COMPETITION", "PORTFOLIO", "COURSE", "INTERNSHIP", "WORK")
                    .contains(safe(evidence.evidenceType).toUpperCase(Locale.ROOT))) continue;
            if (!allowsEvidence(requirement, evidence)) continue;
            Map<String, Object> structured = structured(evidence.structuredJson);
            double relevance = relevance(target, evidence, structured, profile);
            if (!canonicalTarget.isBlank() && !canonicalTarget.equalsIgnoreCase(target)) {
                relevance = Math.max(relevance, relevance(canonicalTarget, evidence, structured, profile));
            }
            if (relevance <= 0) continue;
            double completeness = projectCompleteness(evidence, structured);
            double responsibility = responsibilityValue(evidence, structured);
            double complexity = projectComplexity(evidence, structured);
            double outcome = outcomeValue(evidence, structured);
            double raw = (relevance * 0.30 + completeness * 0.20 + responsibility * 0.20
                    + complexity * 0.15 + outcome * 0.15) * 100;
            double score = profile.practiceSourceCapEnabled()
                    ? Math.min(raw, sourceCap(evidence, algorithm, profile)) : raw;
            scores.add(explicitScore(evidence, relevance >= 0.9 ? "EXACT_CONTEXT" : "RELATED_CONTEXT", relevance,
                    round(score), "项目/实践证据“" + safe(evidence.title) + "”支持岗位实践要求"));
        }
        String formula = "项目相关性30%+完整度20%+个人职责20%+复杂度15%+成果15%"
                + (profile.practiceSourceCapEnabled() ? "，并应用项目来源上限" : "，不套用技能证据来源上限");
        return combineWithInference(requirement, evidences, algorithm, profile, scores, formula,
                "未找到与岗位要求相关的项目或实践证据", profile.practiceEvidenceStackingEnabled());
    }

    private RequirementFit experienceFit(JobRequirement requirement, Resume resume, Job job, List<ResumeEvidence> evidences) {
        Map<String, Object> structured = structured(requirement.structuredJson);
        int requiredMonths = intValue(structured.get("requiredMonths"), 0);
        if (requiredMonths <= 0 && job.workYearsRequirement != null) requiredMonths = Math.max(0, job.workYearsRequirement * 12);
        if (requiredMonths <= 0) requiredMonths = Math.max(1, (int) Math.round(value(requirement.threshold)));
        boolean allowInternship = boolValue(structured.get("allowInternship"), safe(requirement.requiredEvidenceType).contains("INTERNSHIP"));
        List<ResumeEvidence> relevant = evidences.stream()
                .filter(evidence -> "WORK".equals(evidence.evidenceType) || allowInternship && "INTERNSHIP".equals(evidence.evidenceType))
                .toList();
        int effectiveMonths = unionMonths(relevant);
        boolean durationKnown = !relevant.isEmpty() || resume.workMonths != null || resume.workYears != null;
        int resumeMonths = value(resume.workMonths) + value(resume.workYears) * 12;
        if (effectiveMonths <= 0 && resumeMonths > 0) {
            effectiveMonths = resumeMonths;
        }
        if (!durationKnown) return RequirementFit.review("缺少可计算的工作时间证据", "no dated work evidence");
        boolean maximum = isMaximumDurationRequirement(requirement);
        double score = maximum
                ? effectiveMonths <= requiredMonths ? 100 : round(Math.max(0, requiredMonths * 1.0 / effectiveMonths) * 100)
                : round(Math.min(effectiveMonths * 1.0 / requiredMonths, 1) * 100);
        List<EvidenceScore> links = relevant.stream().map(evidence -> explicitScore(evidence, "EXPERIENCE", 1,
                score, "工作经历时间计入有效月数")).toList();
        double confidence = links.stream().mapToDouble(EvidenceScore::confidence).average().orElse(0.6);
        String formula = maximum ? "有效工作月数不超过岗位上限则为100，否则按上限/实际月数递减"
                : "min(有效且不重叠工作月数/岗位要求月数,1)×100";
        String explanation = "有效工作月数" + effectiveMonths + "，岗位"
                + (maximum ? "上限" : "要求") + requiredMonths + "个月";
        return new RequirementFit(score, confidence, links, formula, explanation, "", false, "NOT_REQUIRED", null);
    }

    private RequirementFit educationFit(JobRequirement requirement, Resume resume, List<ResumeEvidence> evidences) {
        String actual = safe(resume.educationLevel);
        String required = firstNonBlank(requirement.canonicalTarget, extractEducation(requirement.requirementText), "");
        if (isMajorRequirement(requirement)) {
            return majorFit(requirement, resume, evidences);
        }
        if (actual.isBlank()) return RequirementFit.review("简历未提供可判断的学历信息", "education missing");
        int actualRank = educationRank(actual);
        int requiredRank = educationRank(required);
        if (requiredRank <= 0) return RequirementFit.review("岗位学历目标无法标准化", "education target unknown");
        double score = actualRank >= requiredRank ? 100 : actualRank == requiredRank - 1 ? 70 : 40;
        ResumeEvidence link = evidences.stream().filter(evidence -> "EDUCATION".equals(evidence.evidenceType)).findFirst().orElse(null);
        List<EvidenceScore> links = link == null ? List.of() : List.of(explicitScore(link, "EDUCATION", 1, score,
                "教育经历支持学历判断"));
        return new RequirementFit(score, link == null ? 0.8 : evidenceConfidence(link), links,
                "学历层级比较：达到=100，低一级=70，低两级及以上=40", "候选人学历" + actual + "，岗位要求" + required,
                score >= 60 ? "" : "学历层级低于岗位要求", false, "NOT_REQUIRED", null);
    }

    private RequirementFit cityFit(JobRequirement requirement, Resume resume, Job job, List<ResumeEvidence> evidences) {
        String target = firstNonBlank(requirement.canonicalTarget, job.city, "");
        if (target.isBlank()) return RequirementFit.review("岗位城市未明确", "job city missing");
        List<String> targets = cityTargets(target);
        String expected = safe(resume.expectedCity);
        String current = safe(resume.currentCity);
        double score;
        String explanation;
        if (targets.stream().anyMatch(city -> containsCity(expected, city))) {
            score = 100;
            explanation = "期望城市与岗位一致";
        } else if (targets.stream().anyMatch(city -> containsCity(current, city))) {
            score = 90;
            explanation = "当前城市与岗位一致";
        } else if (targets.stream().anyMatch(city -> acceptsRelocation(evidences, city))) {
            score = 85;
            explanation = "证据中明确接受搬迁或到岗";
        } else if (targets.stream().anyMatch(city -> commuteMatch(requirement, expected, current, city))) {
            return new RequirementFit(70, 0.75, List.of(),
                    "期望城市一致=100，当前城市一致=90，接受搬迁=85，同省或通勤圈=70并待确认，明确不一致=0",
                    "候选人城市与岗位属于同省或通勤圈，需要确认到岗意愿", "城市到岗意愿待确认", true,
                    "NOT_REQUIRED", null);
        } else if (expected.isBlank() && current.isBlank()) {
            return RequirementFit.review("候选人未填写城市意愿", "candidate city missing");
        } else {
            score = 0;
            explanation = "候选人当前城市或期望城市与岗位不一致";
        }
        return new RequirementFit(score, 0.9, List.of(),
                "期望城市一致=100，当前城市一致=90，接受搬迁=85，同省或通勤圈=70并待确认，明确不一致=0",
                explanation, score == 0 ? "城市意愿不匹配" : "", false, "NOT_REQUIRED", null);
    }

    private RequirementFit qualificationFit(JobRequirement requirement, List<ResumeEvidence> evidences,
                                            AlgorithmGovernanceService.AlgorithmConfig algorithm, FormulaProfile profile) {
        String target = firstNonBlank(requirement.canonicalTarget, requirement.requirementText, "");
        List<EvidenceScore> scores = new ArrayList<>();
        for (ResumeEvidence evidence : evidences) {
            if (!Set.of("CERTIFICATE", "AWARD", "ASSESSMENT").contains(safe(evidence.evidenceType).toUpperCase(Locale.ROOT))) continue;
            if (!allowsEvidence(requirement, evidence)) continue;
            Map<String, Object> structured = structured(evidence.structuredJson);
            boolean exactQualification = sameQualification(target,
                    safe(evidence.title) + " " + safe(evidence.description) + " " + safe(evidence.sourceText));
            double relevance = exactQualification ? 1 : relevance(target, evidence, structured, profile);
            if (relevance <= 0) continue;
            double level = qualificationLevel(evidence, structured);
            double score = exactQualification && !"AI_INFERRED".equals(evidence.sourceStatus)
                    ? 100
                    : Math.min((relevance * 0.4 + level * 0.3 + verificationValue(evidence) * 0.3) * 100,
                            sourceCap(evidence, algorithm, profile));
            scores.add(explicitScore(evidence, "QUALIFICATION", relevance, round(score),
                    "证书/奖项“" + safe(evidence.title) + "”与岗位要求相关"));
        }
        return combineWithInference(requirement, evidences, algorithm, profile, scores,
                "岗位相关性40%+证书或奖项级别30%+可验证程度30%", "未找到相关证书、奖项或测评证据", false);
    }

    private static boolean sameQualification(String target, String candidate) {
        String left = normalizeQualification(target);
        String right = normalizeQualification(candidate);
        return left.length() >= 2 && right.length() >= 2 && (left.contains(right) || right.contains(left));
    }

    private static String normalizeQualification(String value) {
        return safe(value).toLowerCase(Locale.ROOT)
                .replaceAll("(持有|注册有效|有效|专业技术|职业技能|资格证书|执业证书|执业证|证书|资格|职称|认证|的)", "")
                .replaceAll("[^a-z0-9\\u4e00-\\u9fa5]", "");
    }

    private RequirementFit combineWithInference(JobRequirement requirement, List<ResumeEvidence> evidences,
                                                AlgorithmGovernanceService.AlgorithmConfig algorithm,
                                                FormulaProfile profile, List<EvidenceScore> scores,
                                                String formula, String missingMessage, boolean stackingEnabled) {
        if (!scores.isEmpty()) return combineScores(scores, formula, missingMessage, stackingEnabled);
        InferenceScoreResolution inference = inferredScores(requirement, evidences, algorithm, profile);
        if (!inference.scores().isEmpty()) {
            return combineScores(inference.scores(), formula, missingMessage, stackingEnabled);
        }
        if (inference.pending()) {
            return RequirementFit.pending(missingMessage, inference.taskId());
        }
        if (inference.failed()) {
            return RequirementFit.inferenceFailed(missingMessage, inference.taskId());
        }
        if ("READY".equals(inference.status())) {
            return RequirementFit.reviewWithInference(missingMessage, "READY");
        }
        return RequirementFit.review(missingMessage, "无可评分证据");
    }

    private RequirementFit combineScores(List<EvidenceScore> scores, String formula, String missingMessage) {
        return combineScores(scores, formula, missingMessage, true);
    }

    private RequirementFit combineScores(List<EvidenceScore> scores, String formula, String missingMessage,
                                         boolean stackingEnabled) {
        if (scores.isEmpty()) return RequirementFit.review(missingMessage, "无可评分证据");
        Map<String, EvidenceScore> unique = new LinkedHashMap<>();
        for (EvidenceScore score : scores) {
            String sourceText = safe(score.evidence().sourceText).toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
            String key = !sourceText.isBlank() ? "text:" + sourceText
                    : score.evidence().evidenceId == null ? "title:" + safe(score.evidence().title).toLowerCase(Locale.ROOT)
                    : "id:" + score.evidence().evidenceId;
            EvidenceScore previous = unique.get(key);
            if (previous == null || score.score() > previous.score()) unique.put(key, score);
        }
        scores = new ArrayList<>(unique.values());
        scores.sort(Comparator.comparingDouble(EvidenceScore::score).reversed());
        double combined = scores.get(0).score();
        if (stackingEnabled && scores.size() > 1) combined += scores.get(1).score() * 0.2;
        if (stackingEnabled && scores.size() > 2) combined += scores.get(2).score() * 0.1;
        combined = round(Math.min(100, combined));
        boolean inferredOnly = scores.stream().allMatch(score -> "AI_INFERRED".equals(score.sourceStatus()));
        boolean weakRelationOnly = scores.stream().allMatch(score -> weakRelation(score.relationType()));
        if (inferredOnly || weakRelationOnly) combined = Math.min(combined, scores.get(0).score());
        double confidence = scores.stream().limit(3).mapToDouble(EvidenceScore::confidence).average().orElse(0);
        String effectiveFormula = inferredOnly ? formula + "；纯AI推断不叠加，整条要求受管理员上限约束"
                : weakRelationOnly ? formula + "；纯弱关系证据不叠加，只取最强一条"
                : stackingEnabled ? formula + "；最强证据+第二条20%+第三条10%" : formula + "；默认只取最佳项目";
        return new RequirementFit(combined, round(confidence * 100) / 100, scores.stream().limit(3).toList(), effectiveFormula,
                scores.get(0).explanation(), combined <= 0 ? missingMessage : "", false,
                inferredOnly ? "READY" : "NOT_REQUIRED", null);
    }

    private static boolean weakRelation(String relationType) {
        return "RELATED".equals(relationType) || "GRAPH_TRANSFERABLE".equals(relationType);
    }

    private String requirementStatus(JobRequirement requirement, RequirementFit fit) {
        if (fit.reviewRequired() || "缺少可评分证据".equals(fit.formula())) return "REVIEW";
        boolean inferredOnly = !fit.links().isEmpty() && fit.links().stream().allMatch(link -> "AI_INFERRED".equals(link.sourceStatus()));
        double threshold = effectiveThreshold(requirement);
        if ("HARD".equals(requirement.importance)) {
            if (inferredOnly) return "REVIEW";
            if ("EXPERIENCE".equals(requirement.category) || "EDUCATION".equals(requirement.category)) {
                return fit.score() >= 100 ? "PASS" : "FAIL";
            }
            return fit.score() >= threshold ? "PASS" : "FAIL";
        }
        if (fit.score() <= 0) return "REVIEW";
        return fit.score() >= threshold ? "SATISFIED" : "PARTIAL";
    }

    private Map<String, DimensionScore> aggregateDimensions(List<EvaluatedRequirement> evaluated, JobWeightSnapshot weights) {
        Map<String, Integer> dimensionWeights = dimensionWeights(weights);
        Map<String, DimensionScore> result = new LinkedHashMap<>();
        for (String category : DIMENSION_ORDER) {
            List<EvaluatedRequirement> base = evaluated.stream().filter(row -> category.equals(row.requirement().category))
                    .filter(row -> !"HARD".equals(row.requirement().importance) && !"BONUS".equals(row.requirement().importance)).toList();
            int localTotal = base.stream().mapToInt(row -> value(row.requirement().localWeight)).sum();
            double score = localTotal <= 0 ? 0 : base.stream()
                    .mapToDouble(row -> row.fit().score() * value(row.requirement().localWeight) / localTotal).sum();
            int dimensionWeight = dimensionWeights.get(category);
            result.put(category, new DimensionScore(category, round(score), dimensionWeight,
                    round(score * dimensionWeight / 100.0)));
        }
        return result;
    }

    private void persistResults(String runId, List<EvaluatedRequirement> evaluated, Map<String, DimensionScore> dimensions,
                                JobWeightSnapshot weights) {
        for (EvaluatedRequirement row : evaluated) {
            JobRequirement requirement = row.requirement();
            DimensionScore dimension = dimensions.get(requirement.category);
            double effectiveWeight = requirementEffectiveWeight(row, dimensions, weights);
            double contribution = requirementContribution(row, dimensions, weights);
            MatchRequirementResult result = new MatchRequirementResult();
            result.runId = runId;
            result.requirementId = requirement.requirementId;
            result.category = requirement.category;
            result.importance = requirement.importance;
            result.fitScore = row.fit().score();
            result.fitStatus = row.status();
            result.localWeight = "HARD".equals(requirement.importance) ? 0 : value(requirement.localWeight);
            result.dimensionWeight = dimension == null ? 0 : dimension.weight();
            result.effectiveWeight = round(effectiveWeight);
            result.contribution = round(contribution);
            result.confidence = row.fit().confidence();
            result.formulaJson = json(Map.of("formula", row.fit().formula(), "algorithm", ENGINE_VERSION));
            result.evidenceIdsJson = json(row.fit().links().stream().map(link -> link.evidence().evidenceId).toList());
            result.explanation = row.fit().explanation();
            result.gapDescription = row.fit().gap();
            result.inferenceStatus = row.fit().inferenceStatus();
            result.inferenceTaskId = row.fit().inferenceTaskId();
            requirementResults.insert(result);

            for (EvidenceScore link : row.fit().links()) {
                RequirementEvidenceLink entity = new RequirementEvidenceLink();
                entity.runId = runId;
                entity.requirementId = requirement.requirementId;
                entity.evidenceId = link.evidence().evidenceId;
                entity.relationType = link.relationType();
                entity.relationCoefficient = link.coefficient();
                entity.sourceStatus = link.sourceStatus();
                entity.confidence = link.confidence();
                entity.modelVersion = link.modelVersion();
                evidenceLinks.insert(entity);
            }
        }
    }

    private Map<String, Object> resultMap(MatchRun run, Resume resume, Job job, List<EvaluatedRequirement> evaluated,
                                          Map<String, DimensionScore> dimensions, double baseScore, double bonus,
                                          JobWeightSnapshot weights,
                                          AlgorithmGovernanceService.AlgorithmConfig algorithm,
                                          FormulaProfile profile, AudienceEvaluation audience) {
        Map<String, Object> result = runMap(run);
        result.put("candidateName", firstNonBlank(resume.parsedName, resume.name, "候选人"));
        result.put("jobName", job.jobName);
        result.put("baseScore", baseScore);
        result.put("bonus", bonus);
        result.put("diagnosticOnly", "FAIL".equals(run.eligibilityStatus));
        result.put("requiresReview", "REVIEW".equals(run.eligibilityStatus)
                || "REVIEW".equals(audience.status())
                || evaluated.stream().anyMatch(row -> !"BONUS".equals(row.requirement().importance)
                && "REVIEW".equals(row.status())));
        result.put("algorithmConfig", governanceService.selectedProfileSnapshot(algorithm, profile.code()));
        result.put("audienceEvaluation", audienceMap(audience));
        result.put("dimensionScores", dimensions.values().stream().map(this::dimensionMap).toList());
        result.put("requirementResults", evaluated.stream().map(row -> evaluatedMap(row, dimensions, weights, resume, job)).toList());
        result.put("missingRequirements", evaluated.stream()
                .filter(row -> !"BONUS".equals(row.requirement().importance))
                .filter(row -> "FAIL".equals(row.status()) || "REVIEW".equals(row.status())
                        || "CORE".equals(row.requirement().importance) && !"SATISFIED".equals(row.status()))
                .map(row -> evaluatedMap(row, dimensions, weights, resume, job)).toList());
        result.put("reviewItems", evaluated.stream()
                .filter(row -> !"BONUS".equals(row.requirement().importance) && "REVIEW".equals(row.status()))
                .map(row -> evaluatedMap(row, dimensions, weights, resume, job)).toList());
        List<Long> inferenceTaskIds = evaluated.stream()
                .filter(row -> List.of("PENDING", "RUNNING", "RETRY").contains(row.fit().inferenceStatus()))
                .map(row -> row.fit().inferenceTaskId())
                .filter(Objects::nonNull)
                .distinct().toList();
        long pendingInferenceCount = evaluated.stream()
                .filter(row -> List.of("PENDING", "RUNNING", "RETRY").contains(row.fit().inferenceStatus()))
                .count();
        boolean inferenceFailed = evaluated.stream().anyMatch(row -> "FAILED".equals(row.fit().inferenceStatus()));
        result.put("inferenceTaskIds", inferenceTaskIds);
        result.put("pendingInferenceCount", pendingInferenceCount);
        result.put("inferenceStatus", pendingInferenceCount > 0 ? "PENDING" : inferenceFailed ? "FAILED" : "READY");
        result.put("warnings", List.of("Neo4j只提供关系系数，不独立占总分"));
        result.put("isMock", false);
        return result;
    }

    private Map<String, Object> runMap(MatchRun run) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("runId", run.runId);
        result.put("resumeId", run.resumeId);
        result.put("jobId", run.jobId);
        result.put("engineVersion", run.engineVersion);
        result.put("resumeVersion", run.resumeVersion);
        result.put("evidenceVersion", run.evidenceVersion);
        result.put("jobVersion", run.jobVersion);
        result.put("requirementVersion", run.requirementVersion);
        result.put("weightVersion", run.weightVersion);
        result.put("algorithmVersion", run.algorithmVersion);
        result.put("algorithmSnapshotJson", run.algorithmSnapshotJson);
        result.put("graphVersion", run.graphVersion);
        result.put("eligibilityStatus", run.eligibilityStatus);
        result.put("recommendationTier", run.recommendationTier);
        result.put("coreGapCount", run.coreGapCount);
        result.put("audienceStatus", run.audienceStatus);
        result.put("finalScore", run.finalScore);
        result.put("confidenceScore", run.confidenceScore);
        result.put("completenessScore", run.completenessScore);
        result.put("status", run.status);
        result.put("createdAt", run.createdAt);
        result.put("completedAt", run.completedAt);
        return result;
    }

    private Map<String, Object> evaluatedMap(EvaluatedRequirement row, Map<String, DimensionScore> dimensions,
                                             JobWeightSnapshot weights, Resume resume, Job job) {
        JobRequirement requirement = row.requirement();
        DimensionScore dimension = dimensions.get(requirement.category);
        int localWeight = "HARD".equals(requirement.importance) ? 0 : value(requirement.localWeight);
        int dimensionWeight = dimension == null ? 0 : dimension.weight();
        double effectiveWeight = requirementEffectiveWeight(row, dimensions, weights);
        double contribution = requirementContribution(row, dimensions, weights);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("requirementId", requirement.requirementId);
        result.put("requirementText", requirement.requirementText);
        result.put("category", requirement.category);
        result.put("importance", requirement.importance);
        result.put("fitScore", row.fit().score());
        result.put("fitStatus", row.status());
        result.put("localWeight", localWeight);
        result.put("dimensionWeight", dimensionWeight);
        result.put("effectiveWeight", round(effectiveWeight));
        result.put("contribution", round(contribution));
        result.put("threshold", effectiveThreshold(requirement));
        result.put("canonicalTarget", firstNonBlank(requirement.canonicalTarget, requirement.requirementText, ""));
        result.put("confidence", row.fit().confidence());
        result.put("formula", row.fit().formula());
        result.put("explanation", row.fit().explanation());
        result.put("gapDescription", row.fit().gap());
        result.put("inferenceStatus", row.fit().inferenceStatus());
        result.put("inferenceTaskId", row.fit().inferenceTaskId());
        List<Map<String, Object>> evidenceRows = new ArrayList<>(row.fit().links().stream()
                .map(link -> evidenceMap(requirement, link))
                .toList());
        Map<String, Object> structuredConditionEvidence = structuredConditionEvidence(row, resume, job);
        if (evidenceRows.isEmpty() && !structuredConditionEvidence.isEmpty()) {
            evidenceRows.add(structuredConditionEvidence);
        }
        result.put("evidences", evidenceRows);
        return result;
    }

    private static double requirementEffectiveWeight(EvaluatedRequirement row,
                                                     Map<String, DimensionScore> dimensions,
                                                     JobWeightSnapshot weights) {
        JobRequirement requirement = row.requirement();
        if ("HARD".equals(requirement.importance)) return 0;
        if ("BONUS".equals(requirement.importance)) {
            return bonusCap(weights) * value(requirement.localWeight) / 100.0;
        }
        DimensionScore dimension = dimensions.get(requirement.category);
        return dimension == null ? 0 : dimension.weight() * value(requirement.localWeight) / 100.0;
    }

    private static double requirementContribution(EvaluatedRequirement row,
                                                  Map<String, DimensionScore> dimensions,
                                                  JobWeightSnapshot weights) {
        return round(row.fit().score() * requirementEffectiveWeight(row, dimensions, weights) / 100.0);
    }

    private static double bonusCap(JobWeightSnapshot weights) {
        return weights == null || value(weights.bonusCap) <= 0 ? 5 : Math.min(20, value(weights.bonusCap));
    }

    private Map<String, Object> structuredConditionEvidence(EvaluatedRequirement row, Resume resume, Job job) {
        if (!"CITY".equals(row.requirement().category)) return Map.of();
        String expected = safe(resume.expectedCity);
        String current = safe(resume.currentCity);
        if (expected.isBlank() && current.isBlank()) return Map.of();

        String explanation = safe(row.fit().explanation());
        String fieldLabel;
        String fieldValue;
        if (explanation.contains("期望城市") && !expected.isBlank()) {
            fieldLabel = "期望城市";
            fieldValue = expected;
        } else if (explanation.contains("当前城市") && !current.isBlank()) {
            fieldLabel = "当前城市";
            fieldValue = current;
        } else if (!expected.isBlank() && !current.isBlank()) {
            fieldLabel = "候选人城市";
            fieldValue = "期望 " + expected + "；当前 " + current;
        } else if (!expected.isBlank()) {
            fieldLabel = "期望城市";
            fieldValue = expected;
        } else {
            fieldLabel = "当前城市";
            fieldValue = current;
        }

        String target = firstNonBlank(row.requirement().canonicalTarget, job.city, row.requirement().requirementText, "");
        String relationType = row.fit().score() >= 85 ? "EXACT" : row.fit().score() > 0 ? "RELATED" : "NONE";
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("evidenceType", "PROFILE_CITY");
        evidence.put("title", fieldLabel + "：" + fieldValue);
        evidence.put("description", "用于与岗位工作城市“" + target + "”进行匹配");
        evidence.put("sourceText", "简历结构化字段记录：" + fieldLabel + "为" + fieldValue);
        evidence.put("sourceStatus", "STRUCTURED");
        evidence.put("relationType", relationType);
        evidence.put("relationCoefficient", round(row.fit().score() / 100.0));
        evidence.put("score", round(row.fit().score()));
        evidence.put("confidence", round(row.fit().confidence()));
        evidence.put("matchedSkill", fieldValue);
        evidence.put("matchField", "STRUCTURED_CONTEXT");
        evidence.put("matchFieldLabel", "简历结构化城市字段");
        evidence.put("structuredPath", fieldLabel);
        evidence.put("structuredSkills", List.of());
        evidence.put("explanation", explanation);
        return evidence;
    }

    private Map<String, Object> evidenceMap(JobRequirement requirement, EvidenceScore link) {
        ResumeEvidence evidence = link.evidence();
        Map<String, Object> structured = structured(evidence.structuredJson);
        List<String> structuredSkills = stringList(structured.get("skills"));
        String target = firstNonBlank(requirement.canonicalTarget, requirement.requirementText, "");
        String matchedSkill = matchedSkill(target, structuredSkills, evidence, link.relationType());
        String matchField = evidenceMatchField(target, matchedSkill, evidence, structuredSkills, link);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("evidenceId", evidence.evidenceId);
        result.put("evidenceType", safe(evidence.evidenceType));
        result.put("title", safe(evidence.title));
        result.put("description", safe(evidence.description));
        result.put("sourceText", safe(evidence.sourceText));
        result.put("sourcePage", value(evidence.sourcePage));
        result.put("sourceStatus", safe(link.sourceStatus()));
        result.put("relationType", safe(link.relationType()));
        result.put("relationCoefficient", round(link.coefficient()));
        result.put("score", round(link.score()));
        result.put("confidence", round(link.confidence()));
        result.put("matchedSkill", matchedSkill);
        result.put("matchField", matchField);
        result.put("matchFieldLabel", matchFieldLabel(matchField, evidence.evidenceType));
        result.put("structuredPath", "STRUCTURED_SKILLS".equals(matchField) ? structuredSkillPath(evidence.evidenceType) : "");
        result.put("structuredSkills", structuredSkills);
        result.put("explanation", safe(link.explanation()));
        return result;
    }

    private static String matchedSkill(String target, List<String> structuredSkills, ResumeEvidence evidence,
                                       String relationType) {
        String normalizedRelation = safe(relationType).toUpperCase(Locale.ROOT).replace("GRAPH_", "");
        List<String> candidates = new ArrayList<>(structuredSkills);
        if ("SKILL_CLAIM".equals(evidence.evidenceType) && !safe(evidence.title).isBlank()) candidates.add(evidence.title);
        SkillNormalizer.SkillRelation bestRelation = null;
        String bestCandidate = "";
        for (String candidate : candidates) {
            SkillNormalizer.SkillRelation relation = V2SkillRelationPolicy.relation(target, candidate);
            if (relation.type() == MatchType.NONE) continue;
            boolean sameRelation = normalizedRelation.equals(relation.type().name())
                    || "EXACT_CONTEXT".equals(normalizedRelation) && relation.type() == MatchType.EXACT;
            if (sameRelation) return candidate;
            if (bestRelation == null || relation.score() > bestRelation.score()) {
                bestRelation = relation;
                bestCandidate = candidate;
            }
        }
        return bestCandidate;
    }

    private static String evidenceMatchField(String target, String matchedSkill, ResumeEvidence evidence,
                                             List<String> structuredSkills, EvidenceScore link) {
        if ("AI_INFERRED".equals(link.sourceStatus())) return "AI_INFERENCE";
        if (safe(link.relationType()).startsWith("GRAPH_")) return "GRAPH_RELATION";
        String directTarget = firstNonBlank(matchedSkill, target, "");
        String source = safe(evidence.sourceText);
        if (containsIgnoreCase(source, directTarget) || containsIgnoreCase(source, target)) return "SOURCE_TEXT";
        if (structuredSkills.stream().anyMatch(skill -> sameSkill(skill, directTarget))) return "STRUCTURED_SKILLS";
        if (containsIgnoreCase(evidence.title, directTarget) || containsIgnoreCase(evidence.title, target)) return "EVIDENCE_TITLE";
        return "STRUCTURED_CONTEXT";
    }

    private static boolean sameSkill(String left, String right) {
        String normalizedLeft = SkillNormalizer.normalizeKey(left);
        String normalizedRight = SkillNormalizer.normalizeKey(right);
        return !normalizedLeft.isBlank() && normalizedLeft.equals(normalizedRight);
    }

    private static boolean containsIgnoreCase(String source, String target) {
        return source != null && target != null && !target.isBlank()
                && source.toLowerCase(Locale.ROOT).contains(target.toLowerCase(Locale.ROOT));
    }

    private static double effectiveThreshold(JobRequirement requirement) {
        double configured = value(requirement.threshold) <= 0 ? 60 : value(requirement.threshold);
        if (!"HARD".equals(requirement.importance)) return configured;
        if ("EXPERIENCE".equals(requirement.category) || "EDUCATION".equals(requirement.category)) return 100;
        if ("CITY".equals(requirement.category)) return Math.min(configured, 85);
        return configured;
    }

    private static String matchFieldLabel(String matchField, String evidenceType) {
        return switch (matchField) {
            case "SOURCE_TEXT" -> "原文明确出现";
            case "STRUCTURED_SKILLS" -> structuredSkillFieldLabel(evidenceType);
            case "EVIDENCE_TITLE" -> "结构化证据标题命中";
            case "AI_INFERENCE" -> "AI有限推断";
            case "GRAPH_RELATION" -> "Neo4j关系辅助";
            default -> "结构化上下文支持";
        };
    }

    private static String structuredSkillFieldLabel(String evidenceType) {
        return switch (safe(evidenceType).toUpperCase(Locale.ROOT)) {
            case "PROJECT", "COMPETITION", "PORTFOLIO", "COURSE" -> "项目技术栈字段命中";
            case "SKILL_CLAIM" -> "技能清单字段命中";
            case "WORK", "INTERNSHIP" -> "工作经历技能字段命中";
            default -> "结构化技能字段命中";
        };
    }

    private static String structuredSkillPath(String evidenceType) {
        return switch (safe(evidenceType).toUpperCase(Locale.ROOT)) {
            case "PROJECT", "COMPETITION", "PORTFOLIO", "COURSE" -> "项目技术栈（skills）";
            case "SKILL_CLAIM" -> "技能清单（skills）";
            case "WORK", "INTERNSHIP" -> "工作经历技能（skills）";
            default -> "结构化技能（skills）";
        };
    }

    private Map<String, Object> dimensionMap(DimensionScore row) {
        return Map.of("category", row.category(), "label", categoryLabel(row.category()), "score", row.score(),
                "weight", row.weight(), "contribution", row.contribution());
    }

    private static Map<String, Object> audienceMap(AudienceEvaluation row) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("candidateAudience", row.audience());
        result.put("importance", row.importance());
        result.put("status", row.status());
        result.put("formalWorkMonths", row.formalWorkMonths());
        result.put("graduationYear", row.graduationYear());
        result.put("explanation", row.explanation());
        return result;
    }

    private Map<String, Object> resultMap(MatchRequirementResult row) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("requirementId", row.requirementId);
        result.put("category", row.category);
        result.put("importance", row.importance);
        result.put("fitScore", row.fitScore);
        result.put("fitStatus", row.fitStatus);
        result.put("localWeight", row.localWeight);
        result.put("dimensionWeight", row.dimensionWeight);
        result.put("effectiveWeight", row.effectiveWeight);
        result.put("contribution", row.contribution);
        result.put("confidence", row.confidence);
        result.put("formulaJson", row.formulaJson);
        result.put("evidenceIdsJson", row.evidenceIdsJson);
        result.put("explanation", row.explanation);
        result.put("gapDescription", row.gapDescription);
        return result;
    }

    private Map<String, Object> linkMap(RequirementEvidenceLink row) {
        return Map.of("requirementId", row.requirementId, "evidenceId", row.evidenceId,
                "relationType", safe(row.relationType), "relationCoefficient", value(row.relationCoefficient),
                "sourceStatus", safe(row.sourceStatus), "confidence", value(row.confidence),
                "modelVersion", safe(row.modelVersion));
    }

    private static boolean allowsEvidence(JobRequirement requirement, ResumeEvidence evidence) {
        if (!"AI_INFERRED".equals(evidence.sourceStatus)) return true;
        if ("HARD".equals(requirement.importance)) return false;
        return value(requirement.allowAiInference) == 1;
    }

    private InferenceScoreResolution inferredScores(JobRequirement requirement, List<ResumeEvidence> evidences,
                                                     AlgorithmGovernanceService.AlgorithmConfig algorithm,
                                                     FormulaProfile profile) {
        RequirementInferenceQueueService.Resolution resolution = inferenceQueue.resolveOrEnqueue(requirement, evidences);
        List<EvidenceScore> scores = resolution.inference().map(inference -> {
            ResumeEvidence basis = inference.basisEvidence().stream()
                    .max(Comparator.comparingDouble(evidence -> evidenceQuality(evidence,
                            structured(evidence.structuredJson), profile)))
                    .orElse(null);
            if (basis == null) return List.<EvidenceScore>of();
            double quality = evidenceQuality(basis, structured(basis.structuredJson), profile);
            double raw = quality * inference.relationCoefficient() * inference.confidence() * 100;
            double score = Math.min(raw, profile.sourceCap(basis.evidenceType, "AI_INFERRED",
                    algorithm.inferredEvidenceMaxScore()));
            if (score <= 0) return List.<EvidenceScore>of();
            return List.of(new EvidenceScore(basis, inference.relationType(), inference.relationCoefficient(), round(score),
                    inference.confidence(), firstNonBlank(inference.explanation(), "AI根据原文证据建立有限关联"),
                    "AI_INFERRED", firstNonBlank(inference.modelVersion(), basis.modelVersion, "unknown")));
        }).orElseGet(List::of);
        return new InferenceScoreResolution(scores, resolution.taskId(), resolution.status());
    }

    private static EvidenceScore explicitScore(ResumeEvidence evidence, String relationType, double coefficient,
                                                double score, String explanation) {
        return new EvidenceScore(evidence, relationType, coefficient, score, evidenceConfidence(evidence), explanation,
                safe(evidence.sourceStatus), safe(evidence.modelVersion));
    }

    private double evidenceQuality(ResumeEvidence evidence, Map<String, Object> structured, FormulaProfile profile) {
        double useDepth = tagValue(structured.get("useDepthTag"), Map.of(
                "MENTIONED", 0.2, "COURSE_USED", 0.5, "PROJECT_COMPLETED", 0.75,
                "INDEPENDENT_OPTIMIZED", 0.9, "LEAD_STANDARDIZED", 1.0), defaultUseDepth(evidence));
        double responsibility = responsibilityValue(evidence, structured);
        double outcome = outcomeValue(evidence, structured);
        return (useDepth * profile.evidenceWeight("useDepth")
                + responsibility * profile.evidenceWeight("responsibility")
                + outcome * profile.evidenceWeight("outcome")
                + recency(evidence) * profile.evidenceWeight("recency")
                + verificationValue(evidence) * profile.evidenceWeight("verification")) / 100.0;
    }

    private static double responsibilityValue(ResumeEvidence evidence, Map<String, Object> structured) {
        return tagValue(structured.get("responsibilityTag"), Map.of(
                "UNSPECIFIED", 0.2, "PARTICIPATED", 0.45, "PARTIAL_RESPONSIBLE", 0.65,
                "INDEPENDENT_MODULE", 0.85, "TECHNICAL_LEAD", 1.0), defaultResponsibility(evidence));
    }

    private static double outcomeValue(ResumeEvidence evidence, Map<String, Object> structured) {
        return tagValue(structured.get("outcomeTag"), Map.of(
                "NO_OUTCOME", 0.2, "COMPLETED", 0.6, "QUANTIFIED", 0.8, "PRODUCTION_VERIFIED", 1.0),
                safe(evidence.description).isBlank() ? 0.2 : 0.6);
    }

    private static double projectCompleteness(ResumeEvidence evidence, Map<String, Object> structured) {
        double fallback = switch (safe(evidence.evidenceType)) {
            case "COURSE" -> 0.6;
            case "PROJECT", "COMPETITION", "PORTFOLIO" -> 0.75;
            case "INTERNSHIP" -> 0.75;
            case "WORK" -> 0.9;
            default -> 0.4;
        };
        return tagValue(structured.get("projectCompletenessTag"), Map.of(
                "IDEA_ONLY", 0.2, "PARTIAL_MODULE", 0.5, "RUNNABLE_COMPLETE", 0.75, "PRODUCTION_COMPLETE", 1.0), fallback);
    }

    private static double projectComplexity(ResumeEvidence evidence, Map<String, Object> structured) {
        String text = (safe(evidence.title) + " " + safe(evidence.description) + " " + safe(evidence.sourceText)).toLowerCase(Locale.ROOT);
        double fallback = containsAny(text, "分布式", "高并发", "微服务", "集群", "架构", "性能优化", "容灾", "生产环境") ? 0.85
                : containsAny(text, "接口", "数据库", "部署", "完整系统", "多模块") ? 0.6 : 0.3;
        return tagValue(structured.get("complexityTag"), Map.of(
                "SIMPLE", 0.3, "STANDARD", 0.6, "COMPLEX", 0.85, "HIGH_COMPLEXITY", 1.0), fallback);
    }

    private static double qualificationLevel(ResumeEvidence evidence, Map<String, Object> structured) {
        String text = (safe(evidence.title) + " " + safe(evidence.description) + " " + safe(evidence.sourceText)).toLowerCase(Locale.ROOT);
        double fallback = containsAny(text, "国际", "世界级") ? 1.0
                : containsAny(text, "国家级", "全国") ? 0.9
                : containsAny(text, "省级", "省赛") ? 0.8
                : containsAny(text, "市级", "行业认证") ? 0.65
                : containsAny(text, "校级", "院级") ? 0.5 : 0.4;
        return tagValue(structured.get("qualificationLevelTag"), Map.of(
                "GENERAL", 0.4, "SCHOOL", 0.5, "MUNICIPAL", 0.65,
                "PROVINCIAL", 0.8, "NATIONAL", 0.9, "INTERNATIONAL", 1.0), fallback);
    }

    private static double defaultUseDepth(ResumeEvidence evidence) {
        return switch (safe(evidence.evidenceType)) {
            case "SKILL_CLAIM" -> 0.2;
            case "COURSE" -> 0.5;
            case "PROJECT", "COMPETITION", "PORTFOLIO" -> 0.75;
            case "INTERNSHIP", "WORK" -> 0.85;
            case "ASSESSMENT" -> 0.9;
            default -> 0.5;
        };
    }

    private static double defaultResponsibility(ResumeEvidence evidence) {
        String description = (safe(evidence.title) + " " + safe(evidence.description)).toLowerCase(Locale.ROOT);
        if (containsAny(description, "主导", "负责人", "架构", "带队")) return 1;
        if (containsAny(description, "独立", "负责模块", "核心开发")) return 0.85;
        if (containsAny(description, "负责", "开发", "实现")) return 0.65;
        if (containsAny(description, "参与", "协助")) return 0.45;
        return 0.2;
    }

    private double sourceCap(ResumeEvidence evidence, AlgorithmGovernanceService.AlgorithmConfig algorithm,
                             FormulaProfile profile) {
        return profile.sourceCap(evidence.evidenceType, evidence.sourceStatus, algorithm.inferredEvidenceMaxScore());
    }

    private static double directedOrProfileCoefficient(FormulaProfile profile, String requiredSkill,
                                                       String candidateSkill, String relationType,
                                                       double fallback) {
        Double directed = profile.directedCoefficient(requiredSkill, candidateSkill);
        if (directed != null) return directed;
        String normalized = safe(relationType).toUpperCase(Locale.ROOT).replace("GRAPH_", "");
        if (normalized.contains("TRANSFER")) normalized = "TRANSFERABLE";
        return profile.relationCoefficient(normalized, fallback);
    }

    private double relevance(String target, ResumeEvidence evidence, Map<String, Object> structured,
                             FormulaProfile profile) {
        String candidateText = safe(evidence.title) + " " + safe(evidence.description) + " " + safe(evidence.sourceText)
                + " " + String.join(" ", stringList(structured.get("skills")));
        if (isGenericPracticeTarget(target)) return 1;
        if (candidateText.toLowerCase(Locale.ROOT).contains(target.toLowerCase(Locale.ROOT))) return 1;
        double practiceContext = practiceContextRelevance(target, candidateText, evidence.evidenceType, profile);
        if (practiceContext > 0) return practiceContext;
        double best = 0;
        for (String skill : stringList(structured.get("skills"))) {
            SkillNormalizer.SkillRelation relation = V2SkillRelationPolicy.relation(target, skill, profile);
            best = Math.max(best, relation.score());
        }
        return best;
    }

    private static double practiceContextRelevance(String target, String candidateText, String evidenceType,
                                                   FormulaProfile profile) {
        if (!Set.of("PROJECT", "COMPETITION", "PORTFOLIO", "COURSE", "INTERNSHIP", "WORK")
                .contains(safe(evidenceType).toUpperCase(Locale.ROOT))) {
            return 0;
        }
        String expected = target.toLowerCase(Locale.ROOT);
        String actual = candidateText.toLowerCase(Locale.ROOT);
        boolean genericPractice = isGenericPracticeTarget(expected);
        double industryRelevance = industryPracticeRelevance(profile.code(), expected, actual, genericPractice);
        if (industryRelevance > 0) return industryRelevance;
        if (!"TECHNOLOGY".equals(profile.code()) && !"GENERAL".equals(profile.code())) return 0;
        boolean expectsProduction = containsAny(expected, "生产", "上线", "投产", "production");
        boolean expectsBackend = containsAny(expected, "后端", "服务", "接口", "java", "spring", "backend", "service", "api");
        boolean expectsFrontend = containsAny(expected, "前端", "页面", "组件", "frontend", "web", "ui", "vue", "react");
        boolean expectsQuality = containsAny(expected, "测试", "质量", "自动化", "qa", "selenium", "pytest", "jmeter");
        boolean expectsData = containsAny(expected, "数据", "算法", "模型", "机器学习", "人工智能", "大语言模型",
                "知识库", "检索增强", "向量检索", "向量数据库", "rag", "llm", "langchain", "milvus", "faiss",
                "data", "algorithm", "machine learning", " ai ");
        boolean expectsOperations = containsAny(expected, "运维", "部署", "云原生", "devops", "kubernetes", "k8s");
        boolean expectsManagementSystem = containsAny(expected, "后台管理", "管理系统", "management system", "admin system");
        boolean expectsBusinessSystem = containsAny(expected, "企业管理", "管理平台", "业务系统", "资产", "工单", "权限", "business system");
        boolean hasProduction = containsAny(actual, "生产", "上线", "投产", "稳定运行", "production", "deployed");
        boolean hasBackend = containsAny(actual, "后端", "服务", "接口", "微服务", "backend", "service", "api",
                "java", "spring boot", "mysql", "redis");
        boolean hasFrontend = containsAny(actual, "前端", "页面", "组件", "frontend", "web", "ui", "vue",
                "react", "typescript", "javascript");
        boolean hasQuality = containsAny(actual, "测试", "质量", "回归", "缺陷", "qa", "selenium", "pytest", "jmeter");
        boolean hasData = containsAny(actual, "数据", "算法", "模型", "机器学习", "人工智能", "大语言模型",
                "知识库", "检索增强", "向量检索", "向量数据库", "rag", "llm", "langchain", "milvus", "faiss",
                "data", "algorithm", "machine learning");
        boolean hasOperations = containsAny(actual, "运维", "部署", "云原生", "devops", "kubernetes", "k8s");
        boolean hasManagementSystem = containsAny(actual, "后台管理", "管理后台", "管理系统", "management system", "admin system");
        boolean hasBusinessSystem = containsAny(actual, "企业管理", "管理平台", "业务系统", "资产", "工单", "权限", "business system");
        boolean domainExpected = expectsBackend || expectsFrontend || expectsQuality || expectsData || expectsOperations
                || expectsManagementSystem || expectsBusinessSystem;
        if (!domainExpected) return genericPractice ? 1 : 0;
        if (expectsBackend && !hasBackend || expectsFrontend && !hasFrontend || expectsQuality && !hasQuality
                || expectsData && !hasData || expectsOperations && !hasOperations || expectsManagementSystem && !hasManagementSystem
                || expectsBusinessSystem && !hasBusinessSystem) return 0;
        if (expectsProduction && !hasProduction) return 0.8;
        return 1;
    }

    private static double industryPracticeRelevance(String profileCode, String expected, String actual,
                                                    boolean genericPractice) {
        String resolvedProfile = practiceProfileForTarget(profileCode, expected);
        List<List<String>> groups = industryPracticeGroups(resolvedProfile);
        if (groups.isEmpty()) return 0;
        boolean actualInProfile = false;
        for (List<String> group : groups) {
            String[] terms = group.toArray(String[]::new);
            boolean actualMatch = containsAny(actual, terms);
            actualInProfile |= actualMatch;
            if (actualMatch && containsAny(expected, terms)) return 1;
        }
        return genericPractice && actualInProfile ? 0.85 : 0;
    }

    private static String practiceProfileForTarget(String profileCode, String expected) {
        String preferred = safe(profileCode).toUpperCase(Locale.ROOT);
        if (matchesIndustryTerms(preferred, expected)) return preferred;
        for (String candidate : List.of("SALES", "FINANCE", "MANUFACTURING", "HEALTHCARE", "EDUCATION", "LOGISTICS", "DESIGN")) {
            if (matchesIndustryTerms(candidate, expected)) return candidate;
        }
        return preferred;
    }

    private static boolean matchesIndustryTerms(String profileCode, String text) {
        for (List<String> group : industryPracticeGroups(profileCode)) {
            if (containsAny(text, group.toArray(String[]::new))) return true;
        }
        return false;
    }

    private static List<List<String>> industryPracticeGroups(String profileCode) {
        return switch (safe(profileCode).toUpperCase(Locale.ROOT)) {
            case "SALES" -> List.of(
                    List.of("销售", "商务", "客户", "大客户", "渠道", "拓客", "商机"),
                    List.of("业绩", "销售额", "回款", "签约", "合同", "转化", "续约"));
            case "FINANCE" -> List.of(
                    List.of("财务", "会计", "核算", "账务", "凭证", "报表", "结账"),
                    List.of("税务", "报税", "纳税", "发票"),
                    List.of("审计", "内控", "风控", "合规"));
            case "MANUFACTURING" -> List.of(
                    List.of("生产", "制造", "工艺", "产线", "设备", "机械", "加工"),
                    List.of("数控", "cnc", "机加工", "模具"),
                    List.of("质量", "质检", "良率", "缺陷", "iso", "安全生产"));
            case "HEALTHCARE" -> List.of(
                    List.of("护理", "护士", "病区", "患者", "临床", "急诊", "重症"),
                    List.of("医疗", "诊疗", "医生", "手术", "病历"),
                    List.of("药师", "药品", "处方", "用药"));
            case "EDUCATION" -> List.of(
                    List.of("教学", "教师", "课程", "课堂", "学生", "教研"),
                    List.of("培训", "授课", "备课", "学习成果"));
            case "LOGISTICS" -> List.of(
                    List.of("物流", "仓储", "仓库", "库存", "运输", "配送", "供应链"),
                    List.of("拣货", "入库", "出库", "盘点", "路线"));
            case "DESIGN" -> List.of(
                    List.of("设计", "视觉", "品牌", "作品", "排版", "交互", "ui"),
                    List.of("内容", "文案", "创意", "传播", "运营"));
            default -> List.of();
        };
    }

    private static boolean isGenericPracticeTarget(String target) {
        String compact = safe(target).toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        if (compact.isBlank() || compact.contains("岗位方向相关")) return true;
        return Set.of("项目", "项目实践", "相关项目", "相关实践", "岗位相关项目", "岗位相关实践",
                "project", "projectexperience", "portfolio").contains(compact);
    }

    private static double verificationValue(ResumeEvidence evidence) {
        if ("VERIFIED".equals(evidence.verificationStatus) || "ASSESSMENT_VERIFIED".equals(evidence.sourceStatus)) return 1;
        if ("USER_CONFIRMED".equals(evidence.sourceStatus)) return 0.9;
        if ("RESUME_EXPLICIT".equals(evidence.sourceStatus)) return 0.75;
        if ("AI_NORMALIZED".equals(evidence.sourceStatus)) return 0.7;
        if ("AI_INFERRED".equals(evidence.sourceStatus)) return 0.35;
        return 0.5;
    }

    private static double evidenceConfidence(ResumeEvidence evidence) {
        return evidence.aiConfidence == null ? verificationValue(evidence) : Math.max(0, Math.min(1, evidence.aiConfidence));
    }

    private static double recency(ResumeEvidence evidence) {
        YearMonth end = parseMonth(evidence.endDate);
        if (end == null && "至今".equals(evidence.endDate)) return 1;
        if (end == null) return 0.7;
        long years = Math.max(0, ChronoUnit.MONTHS.between(end, YearMonth.now()) / 12);
        if (years <= 2) return 1;
        if (years <= 5) return 0.8;
        return 0.6;
    }

    private AudienceEvaluation evaluateAudience(JobWeightSnapshot weights, Resume resume,
                                                List<ResumeEvidence> evidences) {
        String audience = firstNonBlank(weights.candidateAudience, "UNRESTRICTED").toUpperCase(Locale.ROOT);
        String importance = firstNonBlank(weights.audienceImportance, "HARD").toUpperCase(Locale.ROOT);
        List<ResumeEvidence> formalWork = evidences.stream()
                .filter(evidence -> "WORK".equals(safe(evidence.evidenceType).toUpperCase(Locale.ROOT))).toList();
        int formalMonths = unionMonths(formalWork);
        boolean formalMonthsKnown = !formalWork.isEmpty() || resume.workMonths != null || resume.workYears != null;
        int resumeMonths = value(resume.workMonths) + value(resume.workYears) * 12;
        if (formalMonths <= 0 && resumeMonths > 0) {
            formalMonths = resumeMonths;
            formalMonthsKnown = true;
        }
        Integer graduationYear = graduationYear(evidences);
        if ("UNRESTRICTED".equals(audience)) {
            return new AudienceEvaluation(audience, importance, "PASS", formalMonths, graduationYear,
                    "岗位未限制候选人阶段");
        }

        List<String> failures = new ArrayList<>();
        List<String> reviews = new ArrayList<>();
        boolean configured = weights.minFormalWorkMonths != null || weights.maxFormalWorkMonths != null
                || weights.graduationYearFrom != null || weights.graduationYearTo != null;
        if (!configured) reviews.add("岗位未配置可执行的工龄或毕业年份范围");
        if (weights.minFormalWorkMonths != null) {
            if (!formalMonthsKnown) reviews.add("缺少可确认的正式工作月数");
            else if (formalMonths < weights.minFormalWorkMonths) {
                failures.add("正式工作月数" + formalMonths + "低于要求" + weights.minFormalWorkMonths);
            }
        }
        if (weights.maxFormalWorkMonths != null) {
            if (!formalMonthsKnown && "EXPERIENCED".equals(audience)) reviews.add("缺少可确认的正式工作月数");
            else if (formalMonths > weights.maxFormalWorkMonths) {
                failures.add("正式工作月数" + formalMonths + "超过上限" + weights.maxFormalWorkMonths);
            }
        }
        if (weights.graduationYearFrom != null || weights.graduationYearTo != null) {
            if (graduationYear == null) {
                reviews.add("缺少可确认的毕业年份");
            } else {
                if (weights.graduationYearFrom != null && graduationYear < weights.graduationYearFrom) {
                    failures.add("毕业年份" + graduationYear + "早于范围" + weights.graduationYearFrom);
                }
                if (weights.graduationYearTo != null && graduationYear > weights.graduationYearTo) {
                    failures.add("毕业年份" + graduationYear + "晚于范围" + weights.graduationYearTo);
                }
            }
        }
        String status = !failures.isEmpty() ? "FAIL" : !reviews.isEmpty() ? "REVIEW" : "PASS";
        List<String> messages = !failures.isEmpty() ? failures : !reviews.isEmpty() ? reviews : List.of("候选人阶段符合岗位范围");
        return new AudienceEvaluation(audience, importance, status, formalMonths, graduationYear,
                String.join("；", messages));
    }

    private Integer graduationYear(List<ResumeEvidence> evidences) {
        return evidences.stream().filter(evidence -> "EDUCATION".equals(safe(evidence.evidenceType).toUpperCase(Locale.ROOT)))
                .map(this::graduationYear).filter(year -> year != null).max(Integer::compareTo).orElse(null);
    }

    private Integer graduationYear(ResumeEvidence evidence) {
        Map<String, Object> detail = structured(evidence.structuredJson);
        for (String key : List.of("graduationYear", "endYear", "graduationDate", "endDate")) {
            Integer year = extractYear(detail.get(key));
            if (year != null) return year;
        }
        Integer year = extractYear(evidence.endDate);
        if (year != null) return year;
        return extractYear(evidence.sourceText);
    }

    private static Integer extractYear(Object value) {
        if (value instanceof Number number) {
            int year = number.intValue();
            return year >= 1900 && year <= 2100 ? year : null;
        }
        Matcher matcher = YEAR_PATTERN.matcher(safe(value));
        if (!matcher.find()) return null;
        return Integer.parseInt(matcher.group());
    }

    private static int unionMonths(List<ResumeEvidence> evidences) {
        List<MonthRange> ranges = evidences.stream().map(evidence -> new MonthRange(parseMonth(evidence.startDate), parseEndMonth(evidence.endDate)))
                .filter(range -> range.start() != null && range.end() != null && !range.end().isBefore(range.start()))
                .sorted(Comparator.comparing(MonthRange::start)).toList();
        if (ranges.isEmpty()) return 0;
        int total = 0;
        YearMonth start = ranges.get(0).start();
        YearMonth end = ranges.get(0).end();
        for (int index = 1; index < ranges.size(); index++) {
            MonthRange next = ranges.get(index);
            if (!next.start().isAfter(end.plusMonths(1))) {
                if (next.end().isAfter(end)) end = next.end();
            } else {
                total += (int) ChronoUnit.MONTHS.between(start, end) + 1;
                start = next.start();
                end = next.end();
            }
        }
        return total + (int) ChronoUnit.MONTHS.between(start, end) + 1;
    }

    private static YearMonth parseMonth(String value) {
        String text = safe(value);
        if (text.isBlank()) return null;
        for (DateTimeFormatter formatter : List.of(DateTimeFormatter.ofPattern("yyyy-MM"), DateTimeFormatter.ofPattern("yyyy/M"), DateTimeFormatter.ofPattern("yyyy年M月"))) {
            try {
                return YearMonth.parse(text, formatter);
            } catch (DateTimeParseException ignored) {
            }
        }
        return null;
    }

    private static YearMonth parseEndMonth(String value) {
        String text = safe(value);
        if ("至今".equals(text) || "present".equalsIgnoreCase(text) || "current".equalsIgnoreCase(text)) return YearMonth.now();
        return parseMonth(text);
    }

    private Map<String, Object> structured(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return mapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (IOException ignored) {
            return Map.of();
        }
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (IOException ignored) {
            return "{}";
        }
    }

    private static String eligibility(List<EvaluatedRequirement> rows, AudienceEvaluation audience) {
        if (rows.stream().anyMatch(row -> "HARD".equals(row.requirement().importance) && "FAIL".equals(row.status()))) return "FAIL";
        if ("HARD".equals(audience.importance()) && "FAIL".equals(audience.status())) return "FAIL";
        if (rows.stream().anyMatch(row -> "HARD".equals(row.requirement().importance) && "REVIEW".equals(row.status()))) return "REVIEW";
        if ("HARD".equals(audience.importance()) && "REVIEW".equals(audience.status())) return "REVIEW";
        return "PASS";
    }

    private static int coreGapCount(List<EvaluatedRequirement> rows, AudienceEvaluation audience) {
        int count = (int) rows.stream().filter(row -> "CORE".equals(row.requirement().importance))
                .filter(row -> !"SATISFIED".equals(row.status())).count();
        if ("CORE".equals(audience.importance()) && !"PASS".equals(audience.status())) count++;
        return count;
    }

    private static String recommendationTier(String eligibility, int coreGapCount) {
        if ("FAIL".equals(eligibility)) return "HARD_FAIL";
        if ("REVIEW".equals(eligibility)) return "HARD_REVIEW";
        return coreGapCount > 0 ? "CORE_GAP" : "ELIGIBLE";
    }

    private static double weightedConfidence(List<EvaluatedRequirement> rows, JobWeightSnapshot weights) {
        Map<String, Integer> dimensions = dimensionWeights(weights);
        double numerator = 0;
        double denominator = 0;
        for (EvaluatedRequirement row : rows) {
            if ("HARD".equals(row.requirement().importance) || "BONUS".equals(row.requirement().importance)) continue;
            double effective = dimensions.get(row.requirement().category) * value(row.requirement().localWeight) / 100.0;
            numerator += row.fit().confidence() * 100 * effective;
            denominator += effective;
        }
        return denominator <= 0 ? 0 : numerator / denominator;
    }

    private static double weightedCompleteness(List<EvaluatedRequirement> rows, JobWeightSnapshot weights) {
        Map<String, Integer> dimensions = dimensionWeights(weights);
        double covered = 0;
        double total = 0;
        for (EvaluatedRequirement row : rows) {
            if ("HARD".equals(row.requirement().importance) || "BONUS".equals(row.requirement().importance)) continue;
            double effective = dimensions.get(row.requirement().category) * value(row.requirement().localWeight) / 100.0;
            total += effective;
            if (!row.fit().links().isEmpty() || row.fit().score() > 0) covered += effective;
        }
        return total <= 0 ? 0 : covered * 100 / total;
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

    private boolean commuteMatch(JobRequirement requirement, String expected, String current, String target) {
        Map<String, Object> configured = structured(requirement.structuredJson);
        List<String> accepted = new ArrayList<>();
        accepted.addAll(stringList(configured.get("commuteCities")));
        accepted.addAll(stringList(configured.get("sameProvinceCities")));
        for (String city : accepted) {
            if (containsCity(expected, city) || containsCity(current, city)) return true;
        }
        String normalizedTarget = normalizeCity(target);
        for (Set<String> group : DEFAULT_COMMUTE_GROUPS) {
            if (!group.stream().map(MatchingEngineV2::normalizeCity).toList().contains(normalizedTarget)) continue;
            for (String city : group) {
                if (containsCity(expected, city) || containsCity(current, city)) return true;
            }
        }
        return false;
    }

    private static boolean containsCity(String value, String target) {
        String left = normalizeCity(value);
        String right = normalizeCity(target);
        return !left.isBlank() && !right.isBlank() && (left.contains(right) || right.contains(left));
    }

    private static String normalizeCity(String value) {
        String normalized = safe(value).toLowerCase(Locale.ROOT).replace("市", "").replace("区", "").trim();
        return switch (normalized) {
            case "guangzhou", "canton" -> "广州";
            case "foshan" -> "佛山";
            case "shenzhen" -> "深圳";
            case "dongguan" -> "东莞";
            case "zhuhai" -> "珠海";
            case "beijing" -> "北京";
            case "shanghai" -> "上海";
            case "hangzhou" -> "杭州";
            case "nanjing" -> "南京";
            case "suzhou" -> "苏州";
            case "chengdu" -> "成都";
            case "wuhan" -> "武汉";
            default -> normalized;
        };
    }

    private static List<String> cityTargets(String value) {
        List<String> targets = Arrays.stream(safe(value).split("[/,，、;；|\\n]+"))
                .map(String::trim)
                .filter(text -> !text.isBlank())
                .map(MatchingEngineV2::normalizeCity)
                .filter(text -> !text.isBlank())
                .distinct()
                .toList();
        return targets.isEmpty() ? List.of(normalizeCity(value)) : targets;
    }

    private static boolean acceptsRelocation(List<ResumeEvidence> evidences, String target) {
        String text = evidences.stream().map(evidence -> safe(evidence.sourceText) + " " + safe(evidence.description))
                .reduce("", (left, right) -> left + " " + right).toLowerCase(Locale.ROOT);
        return containsAny(text, "接受搬迁", "接受异地", "可到岗", "服从地点", target.toLowerCase(Locale.ROOT));
    }

    private static String extractEducation(String value) {
        String text = safe(value);
        for (String level : List.of("博士", "硕士", "本科", "大专", "中专", "高中")) if (text.contains(level)) return level;
        return text;
    }

    private static int educationRank(String value) {
        String text = safe(value).toLowerCase(Locale.ROOT);
        if (text.contains("博士")) return 6;
        if (text.contains("硕士") || text.contains("研究生")) return 5;
        if (text.contains("本科")) return 4;
        if (text.contains("大专") || text.contains("专科")) return 3;
        if (text.contains("中专")) return 2;
        if (text.contains("高中")) return 1;
        if (containsAny(text, "doctor", "phd")) return 6;
        if (containsAny(text, "master", "postgraduate")) return 5;
        if (containsAny(text, "bachelor", "undergraduate")) return 4;
        if (containsAny(text, "college degree", "associate degree", "junior college", "diploma")) return 3;
        if (text.contains("high school")) return 1;
        return 0;
    }

    private RequirementFit majorFit(JobRequirement requirement, Resume resume, List<ResumeEvidence> evidences) {
        String actual = safe(resume.major);
        if (actual.isBlank()) return RequirementFit.review("简历未提供可判断的专业信息", "major missing");
        String expected = safe(requirement.requirementText) + " " + safe(requirement.canonicalTarget);
        boolean related = relatedMajor(actual, expected);
        double score = related ? 100 : 0;
        ResumeEvidence link = evidences.stream().filter(evidence -> "EDUCATION".equals(evidence.evidenceType)).findFirst().orElse(null);
        List<EvidenceScore> links = link == null ? List.of() : List.of(explicitScore(link, "EDUCATION_MAJOR", 1, score,
                "教育经历支持专业方向判断"));
        return new RequirementFit(score, link == null ? 0.8 : evidenceConfidence(link), links,
                "候选人专业与岗位专业族进行确定性归类比较", "候选人专业" + actual + "，岗位要求" + requirement.requirementText,
                related ? "" : "专业方向与岗位要求不一致", false, "NOT_REQUIRED", null);
    }

    private static boolean isMajorRequirement(JobRequirement requirement) {
        String text = (safe(requirement.requirementText) + " " + safe(requirement.canonicalTarget)).toLowerCase(Locale.ROOT);
        if (containsAny(text, "专业不限", "不限专业", "专业无要求", "不限制专业", "any major", "major unrestricted")) {
            return false;
        }
        return containsAny(text, "专业", "major", "computer science", "software engineering", "related field");
    }

    private static boolean relatedMajor(String actual, String expected) {
        String left = actual.toLowerCase(Locale.ROOT);
        String right = expected.toLowerCase(Locale.ROOT);
        List<List<String>> families = List.of(
                List.of("计算机", "软件", "网络工程", "信息工程", "信息技术", "computer", "software", "information technology", "it"),
                List.of("电子", "通信", "自动化", "物联网", "electronic", "communication", "automation", "iot"),
                List.of("财务", "会计", "金融", "审计", "finance", "accounting", "audit"),
                List.of("机械", "制造", "机电", "数控", "mechanical", "manufacturing"),
                List.of("医学", "临床", "护理", "药学", "medical", "nursing", "pharmacy"),
                List.of("教育", "师范", "教学", "education", "teaching"),
                List.of("设计", "视觉", "艺术", "design", "visual", "art")
        );
        for (List<String> family : families) {
            boolean actualInFamily = family.stream().anyMatch(left::contains);
            boolean expectedInFamily = family.stream().anyMatch(right::contains);
            if (actualInFamily && expectedInFamily) return true;
        }
        String compactActual = left.replaceAll("[^a-z0-9\\u4e00-\\u9fa5]", "");
        String compactExpected = right.replaceAll("[^a-z0-9\\u4e00-\\u9fa5]", "");
        return compactActual.length() >= 2 && compactExpected.contains(compactActual);
    }

    private boolean isDurationExperienceRequirement(JobRequirement requirement) {
        Map<String, Object> structured = structured(requirement.structuredJson);
        if (intValue(structured.get("requiredMonths"), 0) > 0) return true;
        String evidenceType = safe(requirement.requiredEvidenceType).toUpperCase(Locale.ROOT);
        if (evidenceType.contains("PROJECT") || evidenceType.contains("PORTFOLIO")) return false;
        String text = safe(requirement.requirementText) + " " + safe(requirement.canonicalTarget);
        return text.matches(".*\\d+\\s*(年|个月|月|years?|months?).*")
                || containsAny(text.toLowerCase(Locale.ROOT), "正式工作", "工作年限", "work experience", "employment duration");
    }

    private static boolean isMaximumDurationRequirement(JobRequirement requirement) {
        String text = (safe(requirement.requirementText) + " " + safe(requirement.canonicalTarget)).toLowerCase(Locale.ROOT);
        return containsAny(text, "不超过", "最多", "上限", "以内", "less than", "no more than", "maximum", "max ");
    }

    private static double tagValue(Object value, Map<String, Double> mapping, double fallback) {
        return mapping.getOrDefault(safe(value).toUpperCase(Locale.ROOT), fallback);
    }

    private static List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        return list.stream().map(String::valueOf).map(String::trim).filter(text -> !text.isBlank()).toList();
    }

    private static boolean boolValue(Object value, boolean fallback) {
        if (value instanceof Boolean bool) return bool;
        if (value instanceof Number number) return number.intValue() != 0;
        return value == null ? fallback : Boolean.parseBoolean(String.valueOf(value));
    }

    private static int intValue(Object value, int fallback) {
        if (value instanceof Number number) return number.intValue();
        try {
            return value == null ? fallback : Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static boolean containsAny(String text, String... values) {
        for (String value : values) if (!value.isBlank() && text.contains(value.toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) if (value != null && !value.isBlank()) return value.trim();
        return "";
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

    private static String safe(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static int value(Integer value) {
        return value == null ? 0 : value;
    }

    private static int value(Long value) {
        return value == null ? 0 : value.intValue();
    }

    private static double value(Double value) {
        return value == null ? 0 : value;
    }

    private static double round(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private record MonthRange(YearMonth start, YearMonth end) {}
    private record EvidenceScore(ResumeEvidence evidence, String relationType, double coefficient, double score,
                                 double confidence, String explanation, String sourceStatus, String modelVersion) {}
    private record RequirementFit(double score, double confidence, List<EvidenceScore> links, String formula,
                                  String explanation, String gap, boolean reviewRequired,
                                  String inferenceStatus, Long inferenceTaskId) {
        private static RequirementFit review(String explanation, String gap) {
            return new RequirementFit(0, 0, List.of(), "缺少可评分证据", explanation, gap, true,
                    "NOT_REQUIRED", null);
        }

        private static RequirementFit reviewWithInference(String explanation, String inferenceStatus) {
            return new RequirementFit(0, 0, List.of(), "缺少可评分证据", explanation, "无可评分证据", true,
                    inferenceStatus, null);
        }

        private static RequirementFit pending(String explanation, Long taskId) {
            return new RequirementFit(0, 0, List.of(), "缺少可评分证据", explanation + "，AI有限推断正在后台处理",
                    "inference pending", true, "PENDING", taskId);
        }

        private static RequirementFit inferenceFailed(String explanation, Long taskId) {
            return new RequirementFit(0, 0, List.of(), "缺少可评分证据", explanation + "，AI有限推断暂不可用",
                    "inference failed", true, "FAILED", taskId);
        }
    }

    private record InferenceScoreResolution(List<EvidenceScore> scores, Long taskId, String status) {
        private boolean pending() {
            return List.of("PENDING", "RUNNING", "RETRY").contains(status);
        }

        private boolean failed() {
            return "FAILED".equals(status);
        }
    }

    public record Readiness(boolean resumeReady, boolean jobReady, List<String> reasons) {
        public boolean ready() {
            return resumeReady && jobReady;
        }
    }
    private record EvaluatedRequirement(JobRequirement requirement, RequirementFit fit, String status) {}
    private record DimensionScore(String category, double score, int weight, double contribution) {}
    private record AudienceEvaluation(String audience, String importance, String status, int formalWorkMonths,
                                      Integer graduationYear, String explanation) {}
}
