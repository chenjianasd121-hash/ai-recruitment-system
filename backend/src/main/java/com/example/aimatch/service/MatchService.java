package com.example.aimatch.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.aimatch.common.AppException;
import com.example.aimatch.common.PageData;
import com.example.aimatch.mapper.ApplicationMapper;
import com.example.aimatch.mapper.EnterpriseMapper;
import com.example.aimatch.mapper.JobMapper;
import com.example.aimatch.mapper.JobRequirementMapper;
import com.example.aimatch.mapper.MatchRequirementResultMapper;
import com.example.aimatch.mapper.MatchRunMapper;
import com.example.aimatch.mapper.ResumeMapper;
import com.example.aimatch.mapper.UserMapper;
import com.example.aimatch.mapper.UserProfileSettingMapper;
import com.example.aimatch.pojo.entity.Enterprise;
import com.example.aimatch.pojo.entity.Job;
import com.example.aimatch.pojo.entity.JobApplication;
import com.example.aimatch.pojo.entity.JobRequirement;
import com.example.aimatch.pojo.entity.MatchRequirementResult;
import com.example.aimatch.pojo.entity.MatchRun;
import com.example.aimatch.pojo.entity.RequirementInferenceTask;
import com.example.aimatch.pojo.entity.Resume;
import com.example.aimatch.pojo.entity.User;
import com.example.aimatch.security.AuthSupport;
import com.example.aimatch.service.matching.MatchResultDTO;
import com.example.aimatch.service.matching.MatchingFacade;
import com.example.aimatch.service.matching.RecommendationEligibilityPolicy;
import com.example.aimatch.service.matching.v2.MatchingEngineV2;
import com.example.aimatch.service.matching.v2.RequirementInferenceQueueService;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class MatchService {
    private static final Logger log = LoggerFactory.getLogger(MatchService.class);
    private static final Set<String> HIDDEN_APPLICATION_STATUSES = Set.of("REJECTED", "WITHDRAWN", "HIRED");
    private static final int DIAGNOSTIC_RESULT_LIMIT = 5;
    private static final int DIAGNOSTIC_CONTRACT_VERSION = 1;
    private static final AtomicInteger RECOMMEND_THREAD_INDEX = new AtomicInteger();
    private static final AtomicLong RECOMMEND_DATA_VERSION = new AtomicLong();
    private static final ConcurrentHashMap<String, RecommendationTaskState> RECOMMEND_TASKS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<RecommendJobsCacheKey, RecommendationCacheEntry> RECOMMEND_JOB_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<RecommendJobsCacheKey, String> ACTIVE_JOB_RECOMMENDATIONS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<RecommendCandidatesCacheKey, CandidateRecommendationCacheEntry> RECOMMEND_CANDIDATE_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<RecommendCandidatesCacheKey, String> ACTIVE_CANDIDATE_RECOMMENDATIONS = new ConcurrentHashMap<>();

    private final UserMapper users;
    private final ResumeMapper resumes;
    private final JobMapper jobs;
    private final EnterpriseMapper enterprises;
    private final ApplicationMapper applications;
    private final MatchRunMapper matchRuns;
    private final MatchRequirementResultMapper matchRequirementResults;
    private final JobRequirementMapper jobRequirements;
    private final UserProfileSettingMapper profileSettings;
    private final RequirementInferenceQueueService inferenceQueue;
    private final MatchingFacade matchingFacade;
    private final GraphMatchReasoningService graphMatchReasoningService;
    private final ExecutorService recommendationExecutor = Executors.newFixedThreadPool(2, recommendationThreadFactory());

    public MatchService(UserMapper users, ResumeMapper resumes, JobMapper jobs, EnterpriseMapper enterprises,
                        ApplicationMapper applications,
                        MatchRunMapper matchRuns,
                        MatchRequirementResultMapper matchRequirementResults,
                        JobRequirementMapper jobRequirements,
                        UserProfileSettingMapper profileSettings,
                        RequirementInferenceQueueService inferenceQueue,
                        MatchingEngineV2 matchingEngineV2,
                        GraphMatchReasoningService graphMatchReasoningService) {
        this.users = users;
        this.resumes = resumes;
        this.jobs = jobs;
        this.enterprises = enterprises;
        this.applications = applications;
        this.matchRuns = matchRuns;
        this.matchRequirementResults = matchRequirementResults;
        this.jobRequirements = jobRequirements;
        this.profileSettings = profileSettings;
        this.inferenceQueue = inferenceQueue;
        this.matchingFacade = new MatchingFacade(matchingEngineV2);
        this.graphMatchReasoningService = graphMatchReasoningService;
    }

    @PreDestroy
    public void shutdownRecommendationExecutor() {
        recommendationExecutor.shutdownNow();
    }

    public PageData<Map<String, Object>> recommendedJobs(String auth, String city, int minScore, Integer expectedSalaryK, int pageNum, int pageSize) {
        return recommendedJobs(auth, null, city, minScore, expectedSalaryK, pageNum, pageSize);
    }

    public PageData<Map<String, Object>> recommendedJobs(String auth, Long resumeId, String city, int minScore, Integer expectedSalaryK, int pageNum, int pageSize) {
        User u = AuthSupport.requireUser(auth, users);
        return recommendedJobsForUser(u, resumeId, city, minScore, expectedSalaryK, pageNum, pageSize, null);
    }

    private PageData<Map<String, Object>> recommendedJobsForUser(User u, Long resumeId, String city, int minScore,
                                                                 Integer expectedSalaryK, int pageNum, int pageSize,
                                                                 RecommendationTaskState taskState) {
        JobRecommendationBatch batch = recommendedJobBatchForUser(u, resumeId, city, minScore, expectedSalaryK, taskState);
        return PageData.fromList(batch.recommendations(), pageNum, pageSize);
    }

    private JobRecommendationBatch recommendedJobBatchForUser(User u, Long resumeId, String city, int minScore,
                                                               Integer expectedSalaryK, RecommendationTaskState taskState) {
        if ("PERSONAL".equals(u.userRole) && !recommendEnabled(u.id)) {
            throw new AppException(403, "请先开启高优岗位双向推荐授权");
        }
        updateRecommendationTask(taskState, "RESOLVING_RESUME", "正在读取简历画像与技能标签", 12);
        Resume r = resolveRecommendableResume(u, resumeId);
        List<Job> openJobs = enabledEnterpriseJobs(jobs.findByStatus("OPEN"));
        updateRecommendationTask(taskState, "LOADING_JOBS", "已读取 " + openJobs.size() + " 个开放岗位", 18);

        List<Map<String, Object>> records = new ArrayList<>();
        List<Map<String, Object>> diagnostics = new ArrayList<>();
        Set<Long> inferenceTaskIds = new LinkedHashSet<>();
        int total = openJobs.size();
        for (int index = 0; index < total; index++) {
            ensureRecommendationTaskActive(taskState);
            Job job = openJobs.get(index);
            updateRecommendationTask(taskState, "MATCHING_JOBS", "正在计算岗位 " + (index + 1) + "/" + total + "：" + valueOrDefault(job.jobName, "未命名岗位"),
                    progressBetween(20, 86, index, Math.max(total, 1)));
            Map<String, Object> record = enrichJob(recommendationRecord(u, r, job));
            collectInferenceTaskIds(record, inferenceTaskIds);
            if (RecommendationEligibilityPolicy.isEligible(record)
                    && (isVisibleApplication(record) || matchesRecommendationFilters(record, city, minScore, expectedSalaryK))) {
                records.add(record);
            } else if (RecommendationEligibilityPolicy.isDiagnosticOnly(record) && number(record.get("matchScore")) > 0) {
                record.put("diagnosticOnly", true);
                diagnostics.add(record);
            }
            updateRecommendationTask(taskState, "MATCHING_JOBS", "已完成岗位 " + (index + 1) + "/" + total,
                    progressBetween(20, 86, index + 1, Math.max(total, 1)));
        }
        updateRecommendationTask(taskState, "SORTING_RESULTS", "正在排序筛选推荐结果", 90);
        records = records.stream()
                .sorted(Comparator
                    .comparing((Map<String, Object> m) -> !isVisibleApplication(m))
                    .thenComparingInt(RecommendationEligibilityPolicy::sortRank)
                    .thenComparingDouble(m -> -((Number) m.get("matchScore")).doubleValue()))
                .toList();
        diagnostics = diagnostics.stream()
                .sorted(Comparator.comparingDouble(record -> -number(record.get("matchScore"))))
                .limit(DIAGNOSTIC_RESULT_LIMIT)
                .toList();
        updateRecommendationTask(taskState, "BUILDING_RESPONSE", "正在整理推荐理由与路径证据", 94);
        return new JobRecommendationBatch(records, diagnostics, inferenceTaskIds.stream().toList());
    }

    public Map<String, Object> recommendJobs(String auth, Map<String, Object> body) {
        User u = AuthSupport.requireUser(auth, users);
        return recommendJobsForUser(u, recommendJobsRequest(body), null);
    }

    private Map<String, Object> recommendJobsForUser(User user, RecommendJobsRequest request, RecommendationTaskState taskState) {
        JobRecommendationBatch batch = recommendedJobBatchForUser(user, request.resumeId(), request.city(), request.minScore(),
                request.expectedSalaryK(), taskState);
        Long resolvedResumeId = batch.recommendations().stream()
                .findFirst()
                .map(record -> longValue(record.get("resumeId")))
                .or(() -> batch.diagnostics().stream().findFirst().map(record -> longValue(record.get("resumeId"))))
                .orElseGet(() -> resolveRecommendableResume(user, request.resumeId()).id);
        Resume resume = resumes.findById(resolvedResumeId).orElseThrow(() -> new AppException(404, "简历不存在"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("resumeId", resume.id);
        result.put("resumeTitle", resumeTitle(resume));
        result.put("diagnosticContractVersion", DIAGNOSTIC_CONTRACT_VERSION);
        List<Map<String, Object>> items = batch.recommendations().stream().limit(request.limit()).map(this::recommendationItem).toList();
        List<Map<String, Object>> diagnosticItems = batch.diagnostics().stream().map(this::recommendationItem).toList();
        result.put("items", items);
        result.put("diagnosticItems", diagnosticItems);
        attachInferenceSummary(result, Stream.concat(items.stream(), diagnosticItems.stream()).toList(), batch.inferenceTaskIds());
        return result;
    }

    public Map<String, Object> startRecommendJobsTask(String auth, Map<String, Object> body) {
        purgeExpiredRecommendationTasks();
        User user = AuthSupport.requireUser(auth, users);
        boolean forceRefresh = body != null && Boolean.parseBoolean(String.valueOf(body.getOrDefault("forceRefresh", false)));
        return startRecommendJobsTask(user, recommendJobsRequest(body), forceRefresh);
    }

    public Map<String, Object> savedRecommendationSummary(String auth, Long resumeId, int recommendedMinScore,
                                                           int highMatchMinScore) {
        User user = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(user, "PERSONAL");
        if (!recommendEnabled(user.id)) {
            return Map.of("total", 0, "highMatchCount", 0, "topJobs", List.of(), "disabled", true);
        }
        Resume resume = resolveRecommendableResume(user, resumeId);
        List<Map<String, Object>> recommendations = savedRecommendationRows(resume, "", recommendedMinScore, null, false);
        long highMatchCount = recommendations.stream()
                .filter(row -> number(row.get("matchScore")) >= highMatchMinScore)
                .count();
        return Map.of(
                "total", recommendations.size(),
                "highMatchCount", highMatchCount,
                "topJobs", recommendations.stream().limit(3).toList()
        );
    }

    private Map<String, Object> savedRecommendationsResult(User user, RecommendJobsRequest request) {
        Resume resume = resolveRecommendableResume(user, request.resumeId());
        List<Map<String, Object>> rows = savedRecommendationRows(resume, request.city(), request.minScore(),
                request.expectedSalaryK(), false);
        List<Map<String, Object>> diagnosticRows = savedRecommendationRows(resume, "", 0, null, true).stream()
                .limit(DIAGNOSTIC_RESULT_LIMIT)
                .toList();
        if (rows.isEmpty() && diagnosticRows.isEmpty()) return Map.of();
        List<Map<String, Object>> recommendations = enrichSavedRecommendationRows(rows, resume.id);
        List<Map<String, Object>> diagnostics = enrichSavedRecommendationRows(diagnosticRows, resume.id);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("resumeId", resume.id);
        result.put("resumeTitle", resumeTitle(resume));
        result.put("diagnosticContractVersion", DIAGNOSTIC_CONTRACT_VERSION);
        result.put("items", recommendations.stream().limit(request.limit()).toList());
        result.put("diagnosticItems", diagnostics);
        attachInferenceSummary(result, Stream.concat(recommendations.stream(), diagnostics.stream()).toList(), List.of());
        result.put("generatedAt", Stream.concat(recommendations.stream(), diagnostics.stream())
                .map(row -> row.get("completedAt"))
                .filter(LocalDateTime.class::isInstance)
                .map(LocalDateTime.class::cast)
                .max(LocalDateTime::compareTo)
                .orElse(LocalDateTime.now()));
        return result;
    }

    private List<Map<String, Object>> savedRecommendationRows(Resume resume, String city, int minScore,
                                                              Integer expectedSalaryK, boolean diagnosticsOnly) {
        Map<Long, MatchRun> latestByJob = new LinkedHashMap<>();
        for (MatchRun run : matchRuns.findCompletedByResumeId(resume.id)) {
            if (run.jobId == null || latestByJob.containsKey(run.jobId)) continue;
            latestByJob.put(run.jobId, run);
        }

        Map<Long, Job> openJobsById = enabledEnterpriseJobs(jobs.findByStatus("OPEN")).stream()
                .filter(job -> job.id != null)
                .collect(Collectors.toMap(job -> job.id, job -> job, (left, right) -> left));
        List<Map<String, Object>> recommendations = new ArrayList<>();
        for (MatchRun run : latestByJob.values()) {
            Job job = openJobsById.get(run.jobId);
            if (!savedRunIsCurrent(run, resume, job)) continue;
            if (diagnosticsOnly ? !savedRunIsDiagnostic(run) : !savedRunIsEligible(run)) continue;
            double score = run.finalScore == null ? 0 : run.finalScore;
            if ((diagnosticsOnly && score <= 0) || score < minScore || !cityMatches(city, job.city)
                    || !salaryMatches(job.salaryMin, job.salaryMax, expectedSalaryK)) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("resumeId", resume.id);
            row.put("jobId", job.id);
            row.put("enterpriseId", job.enterpriseId);
            row.put("jobName", job.jobName);
            row.put("title", job.jobName);
            row.put("city", job.city);
            row.put("salaryMin", job.salaryMin);
            row.put("salaryMax", job.salaryMax);
            row.put("salary", formatSalary(job.salaryMin, job.salaryMax));
            row.put("matchScore", score);
            row.put("matchRate", Math.round(score));
            row.put("score", Math.round(score));
            row.put("matchLevelText", matchLevelText(score));
            row.put("level", matchLevelText(score));
            row.put("engineVersion", "V2");
            row.put("weightVersion", run.weightVersion);
            row.put("eligibilityStatus", run.eligibilityStatus);
            row.put("recommendationTier", run.recommendationTier);
            row.put("coreGapCount", run.coreGapCount);
            row.put("audienceStatus", run.audienceStatus);
            row.put("confidenceScore", run.confidenceScore);
            row.put("completenessScore", run.completenessScore);
            row.put("algorithmVersion", run.algorithmVersion);
            row.put("runId", run.runId);
            row.put("matchRunId", run.runId);
            row.put("completedAt", run.completedAt);
            row.put("diagnosticOnly", diagnosticsOnly);
            recommendations.add(row);
        }
        recommendations.sort(Comparator
                .comparingInt(RecommendationEligibilityPolicy::sortRank)
                .thenComparingDouble(row -> -number(row.get("matchScore"))));
        return recommendations;
    }

    private List<Map<String, Object>> enrichSavedRecommendationRows(List<Map<String, Object>> rows, Long resumeId) {
        Set<Long> enterpriseIds = rows.stream()
                .map(row -> longValue(row.get("enterpriseId")))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, Enterprise> enterpriseById = enterpriseIds.isEmpty() ? Map.of() : enterprises.selectList(
                        new QueryWrapper<Enterprise>().in("id", enterpriseIds)).stream()
                .filter(enterprise -> enterprise.id != null)
                .collect(Collectors.toMap(enterprise -> enterprise.id, enterprise -> enterprise, (left, right) -> left));
        Set<Long> jobIds = rows.stream()
                .map(row -> longValue(row.get("jobId")))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, JobApplication> applicationByJob = jobIds.isEmpty() ? Map.of() : applications.selectList(
                        new QueryWrapper<JobApplication>().eq("resume_id", resumeId).in("job_id", jobIds)
                                .orderByDesc("created_at")).stream()
                .filter(application -> application.jobId != null)
                .collect(Collectors.toMap(application -> application.jobId, application -> application, (latest, ignored) -> latest));
        Set<String> runIds = rows.stream()
                .map(row -> stringValue(row.get("runId"), ""))
                .filter(value -> !value.isBlank())
                .collect(Collectors.toSet());
        List<MatchRequirementResult> storedResults = matchRequirementResults.findByRunIds(runIds);
        Map<String, List<MatchRequirementResult>> resultsByRun = storedResults.stream()
                .collect(Collectors.groupingBy(resultRow -> resultRow.runId));
        Set<Long> requirementIds = storedResults.stream()
                .map(resultRow -> resultRow.requirementId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, JobRequirement> requirementById = jobRequirements.findByIds(requirementIds).stream()
                .filter(requirement -> requirement.requirementId != null)
                .collect(Collectors.toMap(requirement -> requirement.requirementId, requirement -> requirement, (left, right) -> left));

        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> source : rows) {
            Map<String, Object> row = new LinkedHashMap<>(source);
            Enterprise enterprise = enterpriseById.get(longValue(row.get("enterpriseId")));
            if (enterprise != null) {
                row.put("enterpriseName", enterprise.enterpriseName);
                row.put("company", enterprise.enterpriseName);
                row.put("enterprise", EnterpriseService.toMap(enterprise));
            }
            JobApplication application = applicationByJob.get(longValue(row.get("jobId")));
            if (application != null) {
                String status = normalizeStatus(application.status);
                row.put("applicationId", application.id);
                row.put("applicationStatus", status);
                row.put("applicationStatusText", statusText(status));
                row.put("applied", !"WITHDRAWN".equals(status));
            }
            attachSavedRequirementPresentation(row,
                    resultsByRun.getOrDefault(stringValue(row.get("runId"), ""), List.of()), requirementById);
            result.add(recommendationItem(row));
        }
        return result;
    }

    private void attachSavedRequirementPresentation(Map<String, Object> row, List<MatchRequirementResult> storedResults,
                                                      Map<Long, JobRequirement> requirementById) {
        List<Map<String, Object>> requirements = new ArrayList<>();
        List<String> matchedSkills = new ArrayList<>();
        List<String> missingSkills = new ArrayList<>();
        List<String> weaknesses = new ArrayList<>();
        List<String> projectEvidence = new ArrayList<>();
        Map<String, List<MatchRequirementResult>> dimensionRows = storedResults.stream()
                .filter(result -> !"HARD".equals(result.importance) && !"BONUS".equals(result.importance))
                .collect(Collectors.groupingBy(result -> valueOrDefault(result.category, "OTHER"), LinkedHashMap::new, Collectors.toList()));

        for (MatchRequirementResult stored : storedResults) {
            JobRequirement requirement = requirementById.get(stored.requirementId);
            String requirementText = requirement == null
                    ? "岗位要求 " + (stored.requirementId == null ? "" : stored.requirementId)
                    : valueOrDefault(requirement.requirementText, requirement.canonicalTarget);
            String status = valueOrDefault(stored.fitStatus, "REVIEW").toUpperCase(Locale.ROOT);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("requirementId", stored.requirementId);
            item.put("requirementText", requirementText);
            item.put("category", stored.category);
            item.put("importance", stored.importance);
            item.put("fitScore", stored.fitScore);
            item.put("fitStatus", status);
            item.put("localWeight", stored.localWeight);
            item.put("dimensionWeight", stored.dimensionWeight);
            item.put("effectiveWeight", stored.effectiveWeight);
            item.put("contribution", stored.contribution);
            item.put("threshold", requirement == null || requirement.threshold == null ? 60 : requirement.threshold);
            item.put("canonicalTarget", requirement == null
                    ? requirementText : firstNonBlank(requirement.canonicalTarget, requirementText));
            item.put("confidence", stored.confidence);
            item.put("formula", stored.formulaJson);
            item.put("explanation", stored.explanation);
            item.put("gapDescription", stored.gapDescription);
            item.put("inferenceStatus", valueOrDefault(stored.inferenceStatus, "NOT_REQUIRED"));
            item.put("inferenceTaskId", stored.inferenceTaskId);
            item.put("evidences", List.of());
            requirements.add(item);

            boolean bonusRequirement = "BONUS".equals(stored.importance);
            if ("SKILL".equals(stored.category)) {
                if (Set.of("PASS", "SATISFIED").contains(status)) matchedSkills.add(requirementText);
                else if (!bonusRequirement && Set.of("FAIL", "REVIEW", "MISSING", "PARTIAL").contains(status)) missingSkills.add(requirementText);
            }
            if (!bonusRequirement && Set.of("FAIL", "REVIEW", "MISSING", "PARTIAL").contains(status)) {
                weaknesses.add(firstNonBlank(stored.gapDescription, requirementText));
            }
            if ("PRACTICE".equals(stored.category) && Set.of("PASS", "SATISFIED").contains(status)
                    && stored.explanation != null && !stored.explanation.isBlank()) {
                projectEvidence.add(stored.explanation);
            }
        }

        List<Map<String, Object>> dimensionScores = new ArrayList<>();
        for (Map.Entry<String, List<MatchRequirementResult>> entry : dimensionRows.entrySet()) {
            int dimensionWeight = entry.getValue().stream()
                    .map(result -> result.dimensionWeight)
                    .filter(Objects::nonNull)
                    .findFirst().orElse(0);
            double contribution = entry.getValue().stream().mapToDouble(result -> result.contribution == null ? 0 : result.contribution).sum();
            double score = dimensionWeight <= 0 ? 0 : Math.min(100, contribution * 100 / dimensionWeight);
            dimensionScores.add(Map.of(
                    "category", entry.getKey(),
                    "label", savedDimensionLabel(entry.getKey()),
                    "score", Math.round(score * 10) / 10.0,
                    "weight", dimensionWeight,
                    "contribution", Math.round(contribution * 10) / 10.0
            ));
        }
        List<String> reasons = matchedSkills.stream().limit(3)
                .map(skill -> "岗位要求已获得证据支持：" + skill)
                .collect(Collectors.toCollection(ArrayList::new));
        if (reasons.isEmpty()) reasons.add("已按企业确认的岗位要求和权重完成 V2 评分");

        row.put("requirementResults", requirements);
        row.put("baseScore", Math.round(storedResults.stream()
                .filter(result -> !"HARD".equals(result.importance) && !"BONUS".equals(result.importance))
                .mapToDouble(result -> result.contribution == null ? 0 : result.contribution).sum() * 10) / 10.0);
        row.put("bonus", Math.round(storedResults.stream()
                .filter(result -> "BONUS".equals(result.importance))
                .mapToDouble(result -> result.contribution == null ? 0 : result.contribution).sum() * 10) / 10.0);
        row.put("missingRequirements", requirements.stream()
                .filter(item -> !"BONUS".equals(item.get("importance")))
                .filter(item -> Set.of("FAIL", "REVIEW", "MISSING", "PARTIAL").contains(String.valueOf(item.get("fitStatus"))))
                .toList());
        row.put("reviewItems", requirements.stream()
                .filter(item -> !"BONUS".equals(item.get("importance")))
                .filter(item -> "REVIEW".equals(item.get("fitStatus"))).toList());
        row.put("dimensionScores", dimensionScores);
        row.put("matchedSkills", matchedSkills.stream().distinct().toList());
        row.put("missingSkills", missingSkills.stream().distinct().toList());
        row.put("weaknesses", weaknesses.stream().filter(value -> !value.isBlank()).distinct().limit(6).toList());
        row.put("projectEvidence", projectEvidence.stream().distinct().limit(3).toList());
        row.put("recommendationReasons", reasons);
        row.put("reason", reasons.get(0));
        List<Long> inferenceTaskIds = storedResults.stream()
                .filter(stored -> Set.of("PENDING", "RUNNING", "RETRY")
                        .contains(valueOrDefault(stored.inferenceStatus, "NOT_REQUIRED")))
                .map(stored -> stored.inferenceTaskId)
                .filter(Objects::nonNull).distinct().toList();
        long pendingInferenceCount = storedResults.stream()
                .filter(stored -> Set.of("PENDING", "RUNNING", "RETRY")
                        .contains(valueOrDefault(stored.inferenceStatus, "NOT_REQUIRED")))
                .count();
        boolean inferenceFailed = storedResults.stream()
                .anyMatch(stored -> "FAILED".equals(valueOrDefault(stored.inferenceStatus, "NOT_REQUIRED")));
        row.put("inferenceTaskIds", inferenceTaskIds);
        row.put("pendingInferenceCount", pendingInferenceCount);
        row.put("inferenceStatus", pendingInferenceCount > 0 ? "PENDING" : inferenceFailed ? "FAILED" : "READY");
    }

    private static String savedDimensionLabel(String category) {
        return switch (valueOrDefault(category, "").toUpperCase(Locale.ROOT)) {
            case "SKILL" -> "专业技能";
            case "PRACTICE" -> "项目实践";
            case "EXPERIENCE" -> "工作经历";
            case "EDUCATION" -> "学历背景";
            case "CITY" -> "城市适配";
            case "QUALIFICATION" -> "证书奖项";
            default -> category;
        };
    }

    private boolean savedRunIsCurrent(MatchRun run, Resume resume, Job job) {
        if (run == null || resume == null || job == null) return false;
        if (!"OPEN".equals(job.status)) return false;
        return MatchingEngineV2.currentEngineVersion().equals(run.engineVersion)
                && run.resumeVersion != null && run.resumeVersion.equals(resume.versionNo)
                && run.jobVersion != null && run.jobVersion.equals(job.versionNo);
    }

    private static boolean savedRunIsEligible(MatchRun run) {
        return run != null && !"FAIL".equalsIgnoreCase(valueOrDefault(run.eligibilityStatus, "REVIEW"));
    }

    private static boolean savedRunIsDiagnostic(MatchRun run) {
        return run != null && "FAIL".equalsIgnoreCase(valueOrDefault(run.eligibilityStatus, "REVIEW"));
    }

    private static double number(Object value) {
        if (value instanceof Number number) return number.doubleValue();
        if (value == null) return 0;
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static String matchLevelText(double score) {
        if (score >= 90) return "非常匹配";
        if (score >= 80) return "高匹配";
        if (score >= 70) return "一般匹配";
        return "可尝试";
    }

    private Map<String, Object> startRecommendJobsTask(User user, RecommendJobsRequest requested, boolean forceRefresh) {
        Resume resolvedResume = resolveRecommendableResume(user, requested.resumeId());
        RecommendJobsRequest request = new RecommendJobsRequest(resolvedResume.id, requested.city(), requested.minScore(),
                requested.expectedSalaryK(), requested.limit());
        JobDatasetVersion datasetVersion = jobDatasetVersion();
        RecommendJobsCacheKey cacheKey = new RecommendJobsCacheKey(RECOMMEND_DATA_VERSION.get(), user.id, resolvedResume.id, resolvedResume.updatedAt,
                datasetVersion.jobCount(), datasetVersion.latestJobUpdatedAt(), request.city(), request.minScore(),
                request.expectedSalaryK(), request.limit());
        RecommendationCacheEntry cached = RECOMMEND_JOB_CACHE.get(cacheKey);
        if (!forceRefresh && cached != null && !cached.expired(LocalDateTime.now())) {
            RecommendationTaskState state = RecommendationTaskState.cached(UUID.randomUUID().toString(), user.id,
                    cacheKey, cached.result(), cached.createdAt());
            RECOMMEND_TASKS.put(state.taskId, state);
            return state.toMap();
        }
        synchronized (ACTIVE_JOB_RECOMMENDATIONS) {
            String activeTaskId = ACTIVE_JOB_RECOMMENDATIONS.get(cacheKey);
            RecommendationTaskState active = activeTaskId == null ? null : RECOMMEND_TASKS.get(activeTaskId);
            if (active != null && "RUNNING".equals(active.status)) return active.toMap();

            RecommendationTaskState state = RecommendationTaskState.started(UUID.randomUUID().toString(), user.id, cacheKey);
            RECOMMEND_TASKS.put(state.taskId, state);
            ACTIVE_JOB_RECOMMENDATIONS.put(cacheKey, state.taskId);
            Future<?> future = recommendationExecutor.submit(() -> runRecommendJobsTask(user, request, state, !forceRefresh));
            state.setFuture(future);
            return state.toMap();
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void prewarmDefaultRecommendations(RecommendationPrewarmEvent event) {
        if (event == null || event.userId() == null || event.resumeId() == null) return;
        try {
            User user = users.findById(event.userId()).orElse(null);
            if (user == null || !"ENABLED".equals(user.status) || !"PERSONAL".equals(user.userRole) || !recommendEnabled(user.id)) return;
            purgeExpiredRecommendationTasks();
            startRecommendJobsTask(user, new RecommendJobsRequest(event.resumeId(), "", 80, null, 20), false);
        } catch (Exception ex) {
            log.warn("Default resume recommendation prewarm skipped, userId={}, resumeId={}, message={}",
                    event.userId(), event.resumeId(), ex.getMessage());
        }
    }

    public Map<String, Object> recommendJobsTask(String auth, String taskId) {
        purgeExpiredRecommendationTasks();
        User user = AuthSupport.requireUser(auth, users);
        RecommendationTaskState state = RECOMMEND_TASKS.get(taskId);
        if (state == null) throw new AppException(404, "推荐任务不存在或已过期");
        if (!Objects.equals(state.userId, user.id) && !"ADMIN".equals(user.userRole)) {
            throw new AppException(403, "无权限访问该推荐任务");
        }
        return state.toMap();
    }

    private void runRecommendJobsTask(User user, RecommendJobsRequest request, RecommendationTaskState state,
                                      boolean allowSavedResult) {
        try {
            ensureRecommendationTaskActive(state);
            if (allowSavedResult) {
                state.update("CHECKING_SAVED_RESULTS", "正在检查最近生成的推荐结果", 8);
                Map<String, Object> saved = savedRecommendationsResult(user, request);
                ensureRecommendationTaskActive(state);
                if (!saved.isEmpty()) {
                    LocalDateTime generatedAt = saved.get("generatedAt") instanceof LocalDateTime value
                            ? value
                            : LocalDateTime.now();
                    if (state.jobCacheKey != null) {
                        RECOMMEND_JOB_CACHE.put(state.jobCacheKey, new RecommendationCacheEntry(saved, generatedAt));
                    }
                    state.completeCached(saved, generatedAt);
                    return;
                }
            }
            state.update("STARTED", "推荐任务已启动", 8);
            Map<String, Object> result = recommendJobsForUser(user, request, state);
            ensureRecommendationTaskActive(state);
            LocalDateTime generatedAt = LocalDateTime.now();
            result.put("generatedAt", generatedAt);
            if (state.jobCacheKey != null) {
                RECOMMEND_JOB_CACHE.put(state.jobCacheKey, new RecommendationCacheEntry(result, generatedAt));
            }
            state.complete(result);
        } catch (RecommendationTaskCancelledException ex) {
            log.info("Recommendation task cancelled, taskId={}", state.taskId);
        } catch (AppException ex) {
            state.fail(ex.getMessage());
            log.warn("Recommendation task failed, taskId={}, message={}", state.taskId, ex.getMessage());
        } catch (Exception ex) {
            state.fail("请求失败");
            log.warn("Recommendation task failed, taskId={}", state.taskId, ex);
        } finally {
            if (state.jobCacheKey != null) ACTIVE_JOB_RECOMMENDATIONS.remove(state.jobCacheKey, state.taskId);
        }
    }

    public PageData<Map<String, Object>> recommendedCandidates(String auth, Long jobId, int minScore,
                                                               Integer minWorkYears, Integer maxWorkYears,
                                                               int pageNum, int pageSize) {
        User u = AuthSupport.requireUser(auth, users);
        return recommendedCandidatesForUser(u, jobId, minScore, minWorkYears, maxWorkYears, pageNum, pageSize, null, null);
    }

    private PageData<Map<String, Object>> recommendedCandidatesForUser(User u, Long jobId, int minScore,
                                                                       Integer minWorkYears, Integer maxWorkYears,
                                                                       int pageNum, int pageSize,
                                                                       RecommendationTaskState taskState,
                                                                       Set<Long> inferenceTaskIds) {
        updateRecommendationTask(taskState, "RESOLVING_JOB", "正在读取岗位画像与技能要求", 12);
        Job j = resolveRecommendableJob(u, jobId);
        Map<Long, JobApplication> applicationByResumeId = applications.findByJobId(jobId, 1, 1000).getRecords().stream()
                .filter(application -> application.resumeId != null)
                .collect(Collectors.toMap(application -> application.resumeId, application -> application, (left, right) -> left));
        List<Resume> recommendableResumes = enabledCandidateResumes(resumes.findAll()).stream()
                .filter(resume -> resume.id != null)
                .filter(resume -> recommendEnabled(ResumeService.ownerUserId(resume)))
                .filter(MatchService::parseSucceeded)
                .filter(resume -> workYearsMatches(resume, minWorkYears, maxWorkYears))
                .toList();
        updateRecommendationTask(taskState, "LOADING_RESUMES", "已读取 " + recommendableResumes.size() + " 份可推荐简历", 18);

        Map<Long, Map<String, Object>> bestByUser = new LinkedHashMap<>();
        int total = recommendableResumes.size();
        for (int index = 0; index < total; index++) {
            ensureRecommendationTaskActive(taskState);
            Resume resume = recommendableResumes.get(index);
            updateRecommendationTask(taskState, "MATCHING_CANDIDATES",
                    "正在计算候选人 " + (index + 1) + "/" + total + "：" + valueOrDefault(resume.name, "候选人"),
                    progressBetween(20, 86, index, Math.max(total, 1)));
            Map<String, Object> record = candidateRecord(u, resume, j, applicationByResumeId.get(resume.id));
            if (inferenceTaskIds != null) collectInferenceTaskIds(record, inferenceTaskIds);
            Object status = record.get("status");
            boolean visible = status == null || !HIDDEN_APPLICATION_STATUSES.contains(normalizeStatus(String.valueOf(status)));
            if (visible && RecommendationEligibilityPolicy.isEligible(record)
                    && ((Number) record.get("matchScore")).doubleValue() >= minScore) {
                Long candidateUserId = longValue(record.get("candidateUserId"));
                Map<String, Object> current = bestByUser.get(candidateUserId);
                if (current == null || ((Number) record.get("matchScore")).doubleValue() > ((Number) current.get("matchScore")).doubleValue()) {
                    bestByUser.put(candidateUserId, record);
                }
            }
            updateRecommendationTask(taskState, "MATCHING_CANDIDATES", "已完成候选人 " + (index + 1) + "/" + total,
                    progressBetween(20, 86, index + 1, Math.max(total, 1)));
        }
        updateRecommendationTask(taskState, "SORTING_RESULTS", "正在排序筛选推荐候选人", 90);
        List<Map<String, Object>> records = bestByUser.values().stream()
                .sorted(Comparator.comparingInt(RecommendationEligibilityPolicy::sortRank)
                        .thenComparingDouble(m -> -((Number) m.get("matchScore")).doubleValue()))
                .toList();
        updateRecommendationTask(taskState, "BUILDING_RESPONSE", "正在整理推荐理由与路径证据", 94);
        return PageData.fromList(records, pageNum, pageSize);
    }

    public Map<String, Object> recommendCandidates(String auth, Map<String, Object> body) {
        User u = AuthSupport.requireUser(auth, users);
        return recommendCandidatesForUser(u, recommendCandidatesRequest(body), null);
    }

    private Map<String, Object> recommendCandidatesForUser(User user, RecommendCandidatesRequest request, RecommendationTaskState taskState) {
        Set<Long> inferenceTaskIds = new LinkedHashSet<>();
        PageData<Map<String, Object>> page = recommendedCandidatesForUser(user, request.jobId(), request.minScore(),
                request.minWorkYears(), request.maxWorkYears(), 1, request.limit(), taskState, inferenceTaskIds);
        Job job = jobs.findById(request.jobId()).orElseThrow(() -> new AppException(404, "职位不存在"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("jobId", job.id);
        result.put("jobName", job.jobName);
        List<Map<String, Object>> items = page.records().stream().map(this::candidateItem).toList();
        result.put("items", items);
        attachInferenceSummary(result, items, inferenceTaskIds.stream().toList());
        return result;
    }

    public Map<String, Object> startRecommendCandidatesTask(String auth, Map<String, Object> body) {
        purgeExpiredRecommendationTasks();
        User user = AuthSupport.requireUser(auth, users);
        boolean forceRefresh = body != null && Boolean.parseBoolean(String.valueOf(body.getOrDefault("forceRefresh", false)));
        RecommendCandidatesRequest request = recommendCandidatesRequest(body);
        return startRecommendCandidatesTask(user, request, forceRefresh);
    }

    private Map<String, Object> startRecommendCandidatesTask(User user, RecommendCandidatesRequest request,
                                                              boolean forceRefresh) {
        Job job = resolveRecommendableJob(user, request.jobId());
        CandidateDatasetVersion datasetVersion = candidateDatasetVersion();
        RecommendCandidatesCacheKey cacheKey = new RecommendCandidatesCacheKey(RECOMMEND_DATA_VERSION.get(), user.id, job.id, job.updatedAt,
                datasetVersion.resumeCount(), datasetVersion.latestResumeUpdatedAt(), request.minScore(),
                request.minWorkYears(), request.maxWorkYears(), request.limit());
        CandidateRecommendationCacheEntry cached = RECOMMEND_CANDIDATE_CACHE.get(cacheKey);
        if (!forceRefresh && cached != null && !cached.expired(LocalDateTime.now())) {
            RecommendationTaskState state = RecommendationTaskState.cached(UUID.randomUUID().toString(), user.id,
                    cached.result(), cached.createdAt());
            RECOMMEND_TASKS.put(state.taskId, state);
            return state.toMap();
        }

        synchronized (ACTIVE_CANDIDATE_RECOMMENDATIONS) {
            String activeTaskId = ACTIVE_CANDIDATE_RECOMMENDATIONS.get(cacheKey);
            RecommendationTaskState active = activeTaskId == null ? null : RECOMMEND_TASKS.get(activeTaskId);
            if (active != null && "RUNNING".equals(active.status)) return active.toMap();

            RecommendationTaskState state = RecommendationTaskState.started(UUID.randomUUID().toString(), user.id);
            RECOMMEND_TASKS.put(state.taskId, state);
            ACTIVE_CANDIDATE_RECOMMENDATIONS.put(cacheKey, state.taskId);
            Future<?> future = recommendationExecutor.submit(() -> runRecommendCandidatesTask(user, request, state, cacheKey));
            state.setFuture(future);
            return state.toMap();
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void prewarmCandidateRecommendations(CandidateRecommendationPrewarmEvent event) {
        if (event == null || event.userId() == null || event.jobId() == null) return;
        try {
            User user = users.findById(event.userId()).orElse(null);
            if (user == null || !"ENABLED".equals(user.status) || !"ENTERPRISE".equals(user.userRole)) return;
            purgeExpiredRecommendationTasks();
            startRecommendCandidatesTask(user, new RecommendCandidatesRequest(event.jobId(), 0, null, null, 100), true);
        } catch (Exception ex) {
            log.warn("Candidate recommendation prewarm skipped, userId={}, jobId={}, message={}",
                    event.userId(), event.jobId(), ex.getMessage());
        }
    }

    public Map<String, Object> recommendCandidatesTask(String auth, String taskId) {
        return recommendJobsTask(auth, taskId);
    }

    public Map<String, Object> inferenceTasksStatus(String auth, Map<String, Object> body) {
        User user = AuthSupport.requireUser(auth, users);
        List<Long> taskIds = body != null && body.get("taskIds") instanceof Collection<?> values
                ? values.stream().map(MatchService::longValue).filter(Objects::nonNull).distinct().limit(1000).toList()
                : List.of();
        List<RequirementInferenceTask> rows = inferenceQueue.findByIds(taskIds);
        for (RequirementInferenceTask task : rows) assertCanViewInferenceTask(user, task);

        Map<String, Long> counts = rows.stream().collect(Collectors.groupingBy(
                task -> valueOrDefault(task.status, "PENDING").toUpperCase(Locale.ROOT),
                LinkedHashMap::new, Collectors.counting()));
        long active = Stream.of("PENDING", "RUNNING", "RETRY")
                .mapToLong(status -> counts.getOrDefault(status, 0L)).sum();
        long completed = counts.getOrDefault("COMPLETED", 0L);
        long failed = counts.getOrDefault("FAILED", 0L);
        long superseded = counts.getOrDefault("SUPERSEDED", 0L);
        LocalDateTime updatedAt = rows.stream()
                .map(task -> task.updatedAt)
                .filter(Objects::nonNull)
                .max(LocalDateTime::compareTo)
                .orElse(null);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("taskIds", rows.stream().map(task -> task.taskId).filter(Objects::nonNull).toList());
        result.put("total", rows.size());
        result.put("active", active);
        result.put("completed", completed);
        result.put("failed", failed);
        result.put("superseded", superseded);
        result.put("settled", active == 0);
        result.put("hasEnhancedResult", completed > 0);
        result.put("hasTerminalUpdate", completed + failed + superseded > 0);
        result.put("updatedAt", updatedAt);
        result.put("counts", counts);
        return result;
    }

    private void assertCanViewInferenceTask(User user, RequirementInferenceTask task) {
        if ("ADMIN".equals(user.userRole)) return;
        if ("PERSONAL".equals(user.userRole)) {
            Resume resume = resumes.findById(task.resumeId).orElseThrow(() -> new AppException(404, "简历不存在"));
            if (Objects.equals(user.id, ResumeService.ownerUserId(resume))) return;
        } else if ("ENTERPRISE".equals(user.userRole)) {
            Enterprise enterprise = enterprises.findByUserId(user.id)
                    .orElseThrow(() -> new AppException(404, "企业信息不存在"));
            Job job = jobs.findById(task.jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
            if (Objects.equals(enterprise.id, job.enterpriseId)) return;
        }
        throw new AppException(403, "无权限查看该推断任务");
    }

    private void runRecommendCandidatesTask(User user, RecommendCandidatesRequest request, RecommendationTaskState state,
                                             RecommendCandidatesCacheKey cacheKey) {
        try {
            ensureRecommendationTaskActive(state);
            state.update("STARTED", "推荐任务已启动", 8);
            Map<String, Object> result = recommendCandidatesForUser(user, request, state);
            ensureRecommendationTaskActive(state);
            LocalDateTime generatedAt = LocalDateTime.now();
            result.put("generatedAt", generatedAt);
            RECOMMEND_CANDIDATE_CACHE.put(cacheKey, new CandidateRecommendationCacheEntry(result, generatedAt));
            state.complete(result);
        } catch (RecommendationTaskCancelledException ex) {
            log.info("Candidate recommendation task cancelled, taskId={}", state.taskId);
        } catch (AppException ex) {
            state.fail(ex.getMessage());
            log.warn("Candidate recommendation task failed, taskId={}, message={}", state.taskId, ex.getMessage());
        } catch (Exception ex) {
            state.fail("请求失败");
            log.warn("Candidate recommendation task failed, taskId={}", state.taskId, ex);
        } finally {
            ACTIVE_CANDIDATE_RECOMMENDATIONS.remove(cacheKey, state.taskId);
        }
    }

    private CandidateDatasetVersion candidateDatasetVersion() {
        List<Resume> currentResumes = enabledCandidateResumes(resumes.findAll());
        LocalDateTime latestResumeUpdatedAt = currentResumes.stream()
                .map(resume -> resume.updatedAt)
                .filter(Objects::nonNull)
                .max(LocalDateTime::compareTo)
                .orElse(null);
        return new CandidateDatasetVersion(currentResumes.size(), latestResumeUpdatedAt);
    }

    private JobDatasetVersion jobDatasetVersion() {
        List<Job> currentJobs = enabledEnterpriseJobs(jobs.findByStatus("OPEN"));
        LocalDateTime latestJobUpdatedAt = currentJobs.stream()
                .map(job -> job.updatedAt)
                .filter(Objects::nonNull)
                .max(LocalDateTime::compareTo)
                .orElse(null);
        return new JobDatasetVersion(currentJobs.size(), latestJobUpdatedAt);
    }

    private List<Resume> enabledCandidateResumes(List<Resume> source) {
        Set<Long> enabledUserIds = users.findEnabledIds(source.stream()
                .map(ResumeService::ownerUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));
        return source.stream()
                .filter(resume -> enabledUserIds.contains(ResumeService.ownerUserId(resume)))
                .toList();
    }

    private List<Job> enabledEnterpriseJobs(List<Job> source) {
        Set<Long> enterpriseIds = source.stream()
                .map(job -> job.enterpriseId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (enterpriseIds.isEmpty()) return List.of();
        Map<Long, Long> ownerByEnterpriseId = enterprises.selectList(new QueryWrapper<Enterprise>().in("id", enterpriseIds)).stream()
                .filter(enterprise -> enterprise.id != null && enterprise.userId != null)
                .collect(Collectors.toMap(enterprise -> enterprise.id, enterprise -> enterprise.userId, (left, right) -> left));
        Set<Long> enabledOwnerIds = users.findEnabledIds(ownerByEnterpriseId.values());
        return source.stream()
                .filter(job -> enabledOwnerIds.contains(ownerByEnterpriseId.get(job.enterpriseId)))
                .toList();
    }

    private boolean enabledUser(Long userId) {
        return userId != null && users.findById(userId)
                .map(user -> "ENABLED".equals(user.status))
                .orElse(false);
    }

    private boolean enabledEnterpriseJob(Job job) {
        if (job == null || job.enterpriseId == null) return false;
        return enterprises.findById(job.enterpriseId)
                .map(enterprise -> enabledUser(enterprise.userId))
                .orElse(false);
    }

    public void invalidateRecommendationCachesAfterCommit() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    invalidateRecommendationCaches();
                }
            });
            return;
        }
        invalidateRecommendationCaches();
    }

    private void invalidateRecommendationCaches() {
        RECOMMEND_DATA_VERSION.incrementAndGet();
        RECOMMEND_JOB_CACHE.clear();
        RECOMMEND_CANDIDATE_CACHE.clear();
        RECOMMEND_TASKS.values().forEach(RecommendationTaskState::invalidateForDatasetChange);
        ACTIVE_JOB_RECOMMENDATIONS.clear();
        ACTIVE_CANDIDATE_RECOMMENDATIONS.clear();
    }

    private static boolean workYearsMatches(Resume resume, Integer minWorkYears, Integer maxWorkYears) {
        if (minWorkYears == null && maxWorkYears == null) return true;
        if (resume.workYears == null) return false;
        if (minWorkYears != null && resume.workYears < minWorkYears) return false;
        return maxWorkYears == null || resume.workYears <= maxWorkYears;
    }

    private boolean recommendEnabled(Long userId) {
        if (userId == null) return false;
        return profileSettings.findByUserId(userId)
                .map(setting -> enabled(setting.recommendEnabled))
                .orElse(true);
    }

    private Resume resolveRecommendableResume(User user, Long resumeId) {
        if (resumeId != null) {
            Resume resume = resumes.findById(resumeId).orElseThrow(() -> new AppException(404, "简历不存在"));
            validateRecommendableResume(user, resume);
            return resume;
        }
        return resumes.findRecommendableByUserId(user.id).stream()
                .findFirst()
                .orElseThrow(() -> new AppException(404, "请先上传并解析简历"));
    }

    private void validateRecommendableResume(User user, Resume resume) {
        if (!"ADMIN".equals(user.userRole) && !user.id.equals(ResumeService.ownerUserId(resume))) {
            throw new AppException(403, "无权限使用该简历进行推荐");
        }
        if (ResumeService.deleted(resume)) {
            throw new AppException(400, "该简历已删除，不能用于岗位推荐");
        }
        if (!ResumeService.isSelfResume(resume)) {
            throw new AppException(400, "样例简历不能用于岗位推荐");
        }
        if (!ResumeService.includeInProfile(resume)) {
            throw new AppException(400, "该简历未纳入个人档案，不能用于岗位推荐");
        }
        if (!parseSucceeded(resume)) {
            throw new AppException(400, "该简历尚未解析成功，不能用于岗位推荐");
        }
    }

    private static boolean parseSucceeded(Resume resume) {
        String status = stringValue(resume.parseStatus, "PARSED").trim().toUpperCase(Locale.ROOT);
        return status.isBlank() || "SUCCESS".equals(status) || "PARSED".equals(status);
    }

    private static boolean enabled(Integer value) {
        return value == null || value != 0;
    }

    public Map<String, Object> detail(String auth, Long resumeId, Long jobId) {
        User u = AuthSupport.requireUser(auth, users);
        Resume r = resumes.findById(resumeId).orElseThrow(() -> new AppException(404, "简历不存在"));
        Job j = jobs.findById(jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        assertCanViewMatch(u, r, j);
        Map<String, Object> result = enrichJob(new LinkedHashMap<>(match(r, j, true).payload()));
        attachGraphDetail(result, r, j);
        return result;
    }

    public Map<String, Object> score(Resume r, Job j) {
        return new LinkedHashMap<>(match(r, j, false).payload());
    }

    public MatchResultDTO match(Resume resume, Job job) {
        return match(resume, job, false);
    }

    private MatchResultDTO match(Resume resume, Job job, boolean detail) {
        return matchingFacade.match(resume, job);
    }

    private void attachGraphDetail(Map<String, Object> result, Resume resume, Job job) {
        try {
            GraphMatchReasoningService.GraphMatchReasoning graph = graphMatchReasoningService.buildDetailReasoning(result, resume, job);
            result.put("recommendationReasons", mergeTextLists(result.get("recommendationReasons"), graph.recommendationReasons()));
            result.put("graphPathEvidences", graph.pathEvidences());
            result.put("gapAnalysis", graph.gapAnalysis());
            result.put("scoreFactors", graph.scoreFactors());
            result.put("matchPathGraph", graph.matchPathGraph());
            result.put("graphReasoningAvailable", !graph.pathEvidences().isEmpty());
        } catch (Exception ex) {
            result.put("graphPathEvidences", List.of());
            result.put("scoreFactors", Map.of("pathCount", 0, "evidenceCount", 0));
            result.put("matchPathGraph", Map.of());
            result.put("graphReasoningAvailable", false);
            log.warn("Neo4j match detail unavailable, resumeId={}, jobId={}, message={}", resume.id, job.id, ex.getMessage());
        }
    }

    private Map<String, Object> recommendationRecord(User user, Resume resume, Job job) {
        return new LinkedHashMap<>(match(resume, job, false).payload());
    }

    private Map<String, Object> candidateRecord(User enterpriseUser, Resume resume, Job job, JobApplication application) {
        return enrichCandidate(new LinkedHashMap<>(match(resume, job, false).payload()), resume, job, application);
    }

    private Map<String, Object> recommendationItem(Map<String, Object> record) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("resumeId", record.get("resumeId"));
        item.put("jobId", record.get("jobId"));
        item.put("jobName", record.get("jobName"));
        item.put("title", record.get("title"));
        item.put("companyName", record.get("enterpriseName"));
        item.put("company", record.get("company"));
        item.put("enterpriseName", record.get("enterpriseName"));
        item.put("enterprise", record.get("enterprise"));
        item.put("city", record.get("city"));
        item.put("salary", record.get("salary"));
        item.put("salaryMin", record.get("salaryMin"));
        item.put("salaryMax", record.get("salaryMax"));
        item.put("score", record.get("score"));
        item.put("matchScore", record.get("matchScore"));
        item.put("ruleScore", record.get("ruleScore"));
        item.put("graphScore", record.get("graphScore"));
        item.put("graphMatch", record.get("graphMatch"));
        item.put("matchRate", record.get("matchRate"));
        item.put("level", record.get("level"));
        item.put("matchLevel", record.get("matchLevel"));
        item.put("matchLevelText", record.get("matchLevelText"));
        copyV2ResultFields(record, item);
        item.put("matchedSkills", record.getOrDefault("matchedSkills", List.of()));
        item.put("missingSkills", record.getOrDefault("missingSkills", List.of()));
        item.put("missingSkillDetails", record.getOrDefault("missingSkillDetails", List.of()));
        item.put("dimensionScores", record.getOrDefault("dimensionScores", Map.of()));
        item.put("scoreBreakdown", record.getOrDefault("scoreBreakdown", Map.of()));
        item.put("weaknesses", record.getOrDefault("weaknesses", List.of()));
        item.put("projectEvidence", record.getOrDefault("projectEvidence", List.of()));
        item.put("reason", record.get("reason"));
        item.put("suggestions", record.getOrDefault("suggestions", List.of()));
        item.put("recommendationReasons", record.getOrDefault("recommendationReasons", List.of()));
        item.put("gapAnalysis", record.getOrDefault("gapAnalysis", List.of()));
        item.put("scoreFactors", record.getOrDefault("scoreFactors", Map.of()));
        item.put("pathEvidences", record.getOrDefault("pathEvidences", List.of()));
        item.put("applicationId", record.get("applicationId"));
        item.put("applicationStatus", record.get("applicationStatus"));
        item.put("applicationStatusText", record.get("applicationStatusText"));
        item.put("applied", record.get("applied"));
        item.put("warnings", record.getOrDefault("warnings", List.of()));
        return item;
    }

    private static List<String> projectEvidence(Map<String, Object> record) {
        List<String> result = new ArrayList<>();
        Object evidences = record.get("evidences");
        if (evidences instanceof Collection<?> collection) {
            for (Object evidence : collection) {
                if (evidence instanceof Map<?, ?> map && "experiences".equals(String.valueOf(map.get("field")))) {
                    String snippet = stringValue(map.get("snippet"), "");
                    if (!snippet.isBlank()) result.add(snippet);
                }
            }
        }
        return result.stream().distinct().limit(3).toList();
    }

    private static List<String> mergeTextLists(Object existing, Collection<String> additional) {
        Stream<String> left = existing instanceof Collection<?> values
                ? values.stream().map(String::valueOf)
                : Stream.empty();
        Stream<String> right = additional == null ? Stream.empty() : additional.stream();
        return Stream.concat(left, right)
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .distinct()
                .toList();
    }

    private Job requireOwnedJob(User user, Long jobId) {
        AuthSupport.requireRole(user, "ENTERPRISE");
        Enterprise enterprise = enterprises.findByUserId(user.id).orElseThrow(() -> new AppException(404, "企业信息不存在"));
        Job job = jobs.findById(jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        if (!enterprise.id.equals(job.enterpriseId)) {
            throw new AppException(403, "无权限操作该职位");
        }
        return job;
    }

    private Job resolveRecommendableJob(User user, Long jobId) {
        Job job = requireOwnedJob(user, jobId);
        if (JobService.deleted(job)) {
            throw new AppException(400, "该岗位已删除，不能用于候选人推荐");
        }
        if (!JobService.isActive(job)) {
            throw new AppException(400, "该岗位未启用，不能用于候选人推荐");
        }
        if (!JobService.parseSucceeded(job)) {
            throw new AppException(400, "该岗位尚未解析成功，不能用于候选人推荐");
        }
        return job;
    }

    private Map<String, Object> candidateItem(Map<String, Object> record) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("candidateUserId", record.get("candidateUserId"));
        item.put("candidateName", record.get("candidateName"));
        item.put("resumeId", record.get("resumeId"));
        item.put("resumeTitle", record.get("resumeTitle"));
        item.put("score", record.get("score"));
        item.put("matchScore", record.get("matchScore"));
        item.put("ruleScore", record.get("ruleScore"));
        item.put("graphScore", record.get("graphScore"));
        item.put("graphMatch", record.get("graphMatch"));
        item.put("level", record.get("level"));
        item.put("matchLevel", record.get("matchLevel"));
        item.put("matchLevelText", record.get("matchLevelText"));
        copyV2ResultFields(record, item);
        item.put("matchedSkills", record.getOrDefault("matchedSkills", List.of()));
        item.put("missingSkills", record.getOrDefault("missingSkills", List.of()));
        item.put("missingSkillDetails", record.getOrDefault("missingSkillDetails", List.of()));
        item.put("dimensionScores", record.getOrDefault("dimensionScores", Map.of()));
        item.put("scoreBreakdown", record.getOrDefault("scoreBreakdown", Map.of()));
        item.put("weaknesses", record.getOrDefault("weaknesses", List.of()));
        item.put("projectEvidence", record.getOrDefault("projectEvidence", List.of()));
        item.put("reason", record.get("reason"));
        item.put("suggestions", record.getOrDefault("suggestions", List.of()));
        item.put("recommendationReasons", record.getOrDefault("recommendationReasons", List.of()));
        item.put("gapAnalysis", record.getOrDefault("gapAnalysis", List.of()));
        item.put("scoreFactors", record.getOrDefault("scoreFactors", Map.of()));
        item.put("pathEvidences", record.getOrDefault("pathEvidences", List.of()));
        item.put("applicationId", record.get("applicationId"));
        item.put("status", record.get("status"));
        item.put("statusText", record.get("statusText"));
        item.put("phone", record.get("phone"));
        item.put("email", record.get("email"));
        item.put("current", record.get("current"));
        item.put("expectedPosition", record.get("expectedPosition"));
        item.put("city", record.get("city"));
        item.put("experience", record.get("experience"));
        item.put("workYears", record.get("workYears"));
        item.put("tags", record.getOrDefault("tags", List.of()));
        return item;
    }

    private static void copyV2ResultFields(Map<String, Object> source, Map<String, Object> target) {
        target.put("baseScore", source.get("baseScore"));
        target.put("bonus", source.get("bonus"));
        target.put("runId", source.get("runId"));
        target.put("matchRunId", source.get("matchRunId"));
        target.put("engineVersion", source.get("engineVersion"));
        target.put("weightVersion", source.get("weightVersion"));
        target.put("eligibilityStatus", source.getOrDefault("eligibilityStatus", "REVIEW"));
        target.put("recommendationTier", source.get("recommendationTier"));
        target.put("coreGapCount", source.get("coreGapCount"));
        target.put("audienceStatus", source.get("audienceStatus"));
        target.put("requiresReview", RecommendationEligibilityPolicy.requiresReview(source));
        target.put("diagnosticOnly", source.getOrDefault("diagnosticOnly", false));
        target.put("confidenceScore", source.get("confidenceScore"));
        target.put("completenessScore", source.get("completenessScore"));
        target.put("requirementResults", source.getOrDefault("requirementResults", List.of()));
        target.put("missingRequirements", source.getOrDefault("missingRequirements", List.of()));
        target.put("reviewItems", source.getOrDefault("reviewItems", List.of()));
        target.put("inferenceStatus", source.getOrDefault("inferenceStatus", "READY"));
        target.put("pendingInferenceCount", source.getOrDefault("pendingInferenceCount", 0));
        target.put("inferenceTaskIds", source.getOrDefault("inferenceTaskIds", List.of()));
        target.put("v2Ready", source.get("v2Ready"));
        target.put("v2Readiness", source.getOrDefault("v2Readiness", Map.of()));
    }

    private static void attachInferenceSummary(Map<String, Object> target, Collection<Map<String, Object>> items,
                                               Collection<Long> additionalTaskIds) {
        Set<Long> taskIds = items.stream()
                .flatMap(item -> item.get("inferenceTaskIds") instanceof Collection<?> values
                        ? values.stream() : Stream.empty())
                .map(MatchService::longValue)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (additionalTaskIds != null) taskIds.addAll(additionalTaskIds);
        long pending = Math.max(taskIds.size(), items.stream()
                .mapToLong(item -> Math.max(0, Math.round(number(item.get("pendingInferenceCount"))))).sum());
        boolean failed = items.stream().anyMatch(item -> "FAILED".equals(String.valueOf(item.get("inferenceStatus"))));
        target.put("inferenceTaskIds", taskIds.stream().toList());
        target.put("pendingInferenceCount", pending);
        target.put("inferenceStatus", pending > 0 ? "PENDING" : failed ? "FAILED" : "READY");
    }

    private static void collectInferenceTaskIds(Map<String, Object> source, Set<Long> target) {
        if (source.get("inferenceTaskIds") instanceof Collection<?> values) {
            values.stream().map(MatchService::longValue).filter(Objects::nonNull).forEach(target::add);
        }
    }

    private void assertCanViewMatch(User user, Resume resume, Job job) {
        if ("ADMIN".equals(user.userRole)) return;
        Long resumeOwnerUserId = ResumeService.ownerUserId(resume);
        if (!enabledUser(resumeOwnerUserId) || !enabledEnterpriseJob(job)) {
            throw new AppException(403, "匹配对象账号已停用");
        }
        if ("PERSONAL".equals(user.userRole) && user.id.equals(ResumeService.ownerUserId(resume))
                && ResumeService.isMatchEligible(resume) && "OPEN".equals(job.status)) return;
        if ("ENTERPRISE".equals(user.userRole)) {
            Enterprise enterprise = enterprises.findByUserId(user.id).orElseThrow(() -> new AppException(404, "企业信息不存在"));
            if (!enterprise.id.equals(job.enterpriseId)) throw new AppException(403, "无权限查看该匹配详情");
            if (applications.findByResumeIdAndJobId(resume.id, job.id).isPresent()) return;
            if (resume.id != null && resumeOwnerUserId != null && ResumeService.isMatchEligible(resume) && recommendEnabled(resumeOwnerUserId)
                    && parseSucceeded(resume) && JobService.isActive(job) && JobService.parseSucceeded(job)) return;
        }
        throw new AppException(403, "无权限查看该匹配详情");
    }

    private static boolean cityMatches(String selectedCity, String jobCity) {
        String selected = normalizeCityText(selectedCity);
        if (selected.isBlank() || "全国".equals(selected)) return true;
        String actual = normalizeCityText(jobCity);
        return !actual.isBlank() && (actual.equals(selected) || actual.contains(selected) || selected.contains(actual));
    }

    private static String normalizeCityText(String city) {
        if (city == null) return "";
        return repairPossiblyMojibake(city).trim()
                .replace(" ", "")
                .replace("　", "")
                .replace("特别行政区", "")
                .replace("自治州", "")
                .replace("地区", "")
                .replace("省", "")
                .replace("市", "")
                .replace("区", "")
                .replace("县", "");
    }

    private static String repairPossiblyMojibake(String value) {
        if (value == null || value.isBlank() || !looksMojibake(value)) return value == null ? "" : value;
        String restored = tryDecode(value, StandardCharsets.ISO_8859_1);
        if (containsCjk(restored)) return restored;
        restored = tryDecode(value, Charset.forName("Windows-1252"));
        return containsCjk(restored) ? restored : value;
    }

    private static String tryDecode(String value, Charset sourceCharset) {
        try {
            return new String(value.getBytes(sourceCharset), StandardCharsets.UTF_8);
        } catch (RuntimeException ignored) {
            return value;
        }
    }

    private static boolean looksMojibake(String value) {
        return value.chars().anyMatch(ch -> (ch >= 0x80 && ch <= 0xFF) || ch == 0xFFFD);
    }

    private static boolean containsCjk(String value) {
        return value != null && value.chars().anyMatch(ch -> ch >= 0x4E00 && ch <= 0x9FFF);
    }

    private static Integer salaryAmount(Object value) {
        if (value == null) return null;
        int number;
        if (value instanceof Number n) {
            number = n.intValue();
        } else {
            try {
                number = Integer.parseInt(String.valueOf(value));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        if (number <= 0) return null;
        return number >= 1000 ? number : number * 1000;
    }

    private static Integer integerValue(Object value) {
        if (value == null || String.valueOf(value).isBlank()) return null;
        if (value instanceof Number number) return number.intValue();
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static Long longValue(Object value) {
        if (value == null || String.valueOf(value).isBlank()) return null;
        if (value instanceof Number number) return number.longValue();
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static RecommendJobsRequest recommendJobsRequest(Map<String, Object> body) {
        Long resumeId = longValue(body == null ? null : body.get("resumeId"));
        String city = stringValue(body == null ? null : body.get("city"), "");
        int minScore = ResumeService.intVal(body == null ? null : body.get("minScore"), 0);
        Integer expectedSalaryK = integerValue(body == null ? null : body.get("expectedSalaryK"));
        int limit = Math.max(1, Math.min(ResumeService.intVal(body == null ? null : body.getOrDefault("limit", 20), 20), 100));
        return new RecommendJobsRequest(resumeId, city, minScore, expectedSalaryK, limit);
    }

    private static RecommendCandidatesRequest recommendCandidatesRequest(Map<String, Object> body) {
        Long jobId = longValue(body == null ? null : body.get("jobId"));
        if (jobId == null) throw new AppException(400, "请选择用于匹配的岗位");
        int minScore = ResumeService.intVal(body == null ? null : body.get("minScore"), 0);
        Integer minWorkYears = integerValue(body == null ? null : body.get("minWorkYears"));
        Integer maxWorkYears = integerValue(body == null ? null : body.get("maxWorkYears"));
        int limit = Math.max(1, Math.min(ResumeService.intVal(body == null ? null : body.getOrDefault("limit", 20), 20), 100));
        return new RecommendCandidatesRequest(jobId, minScore, minWorkYears, maxWorkYears, limit);
    }

    private static void updateRecommendationTask(RecommendationTaskState taskState, String stage, String message, int progress) {
        if (taskState != null) taskState.update(stage, message, progress);
    }

    private static void ensureRecommendationTaskActive(RecommendationTaskState taskState) {
        if (taskState != null && taskState.isCancelled()) throw new RecommendationTaskCancelledException();
        if (Thread.currentThread().isInterrupted()) throw new RecommendationTaskCancelledException();
    }

    private static int progressBetween(int start, int end, int current, int total) {
        if (total <= 0) return end;
        double ratio = Math.max(0, Math.min(1, current * 1.0 / total));
        return (int) Math.round(start + (end - start) * ratio);
    }

    private static void purgeExpiredRecommendationTasks() {
        LocalDateTime now = LocalDateTime.now();
        RECOMMEND_TASKS.entrySet().removeIf(entry -> entry.getValue().expired(now));
        RECOMMEND_JOB_CACHE.entrySet().removeIf(entry -> entry.getValue().expired(now));
        RECOMMEND_CANDIDATE_CACHE.entrySet().removeIf(entry -> entry.getValue().expired(now));
        ACTIVE_JOB_RECOMMENDATIONS.entrySet().removeIf(entry -> {
            RecommendationTaskState state = RECOMMEND_TASKS.get(entry.getValue());
            return state == null || !"RUNNING".equals(state.status);
        });
        ACTIVE_CANDIDATE_RECOMMENDATIONS.entrySet().removeIf(entry -> {
            RecommendationTaskState state = RECOMMEND_TASKS.get(entry.getValue());
            return state == null || !"RUNNING".equals(state.status);
        });
    }

    private static ThreadFactory recommendationThreadFactory() {
        return task -> {
            Thread thread = new Thread(task, "recommendation-task-" + RECOMMEND_THREAD_INDEX.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }

    private Map<String, Object> enrichCandidate(Map<String, Object> m, Resume r, Job j, JobApplication application) {
        String candidateName = firstNonBlank(r.parsedName, r.name, "候选人");
        m.put("id", r.id);
        m.put("candidateId", r.id);
        m.put("candidateUserId", ResumeService.ownerUserId(r));
        m.put("candidateName", candidateName);
        m.put("resumeId", r.id);
        m.put("resumeTitle", resumeTitle(r));
        if (application != null) {
            m.put("applicationId", application.id);
            m.put("status", normalizeStatus(application.status));
            m.put("statusText", statusText(application.status));
            m.put("source", normalizeSource(application.source));
            m.put("createdAt", application.createdAt);
        }
        m.put("name", candidateName);
        m.put("phone", r.phone);
        m.put("email", r.email);
        m.put("experience", formatExperience(r));
        m.put("current", valueOrDefault(r.expectedPosition, valueOrDefault(j.jobName, "候选人")));
        m.put("city", firstNonBlank(r.currentCity, r.expectedCity, j.city, "未填写"));
        m.put("expectedSalary", "面议");
        m.put("match", Math.round(((Number) m.get("matchScore")).doubleValue()));
        m.put("score", Math.round(((Number) m.get("matchScore")).doubleValue()));
        m.put("matchRate", Math.round(((Number) m.get("matchScore")).doubleValue()));
        m.put("level", m.get("matchLevelText"));
        m.put("tags", ((List<?>) m.getOrDefault("matchedSkills", List.of())).stream().limit(4).toList());
        m.put("risk", ((List<?>) m.getOrDefault("weaknesses", List.of())).stream().findFirst().map(String::valueOf).orElse("暂无明显风险"));
        m.put("jobTitle", j.jobName);
        m.put("jobCity", j.city);
        m.put("jobSalary", formatSalary(j.salaryMin, j.salaryMax));
        return m;
    }

    private Map<String, Object> enrichJob(Map<String, Object> m) {
        Long jobId = ((Number) m.get("jobId")).longValue();
        Job j = jobs.findById(jobId).orElseThrow();
        Enterprise e = enterprises.findById(j.enterpriseId).orElse(new Enterprise());
        m.put("enterpriseId", e.id);
        m.put("enterpriseName", e.enterpriseName);
        m.put("company", e.enterpriseName);
        m.put("enterprise", EnterpriseService.toMap(e));
        m.put("title", j.jobName);
        m.put("salary", formatSalary(j.salaryMin, j.salaryMax));
        m.put("matchRate", Math.round(((Number) m.get("matchScore")).doubleValue()));
        m.put("tags", m.getOrDefault("matchedSkills", List.of()));
        m.put("gaps", m.getOrDefault("missingSkills", List.of()));
        m.put("level", m.get("matchLevelText"));
        m.put("status", j.status);
        Object resumeIdValue = m.get("resumeId");
        if (resumeIdValue instanceof Number resumeId) {
            applications.findByResumeIdAndJobId(resumeId.longValue(), jobId).ifPresent(application -> {
                String status = normalizeStatus(application.status);
                m.put("applicationId", application.id);
                m.put("applicationStatus", status);
                m.put("applicationStatusText", statusText(status));
                m.put("applied", !"WITHDRAWN".equals(status));
            });
        }
        return m;
    }

    private static boolean matchesRecommendationFilters(Map<String, Object> job, String city, int minScore, Integer expectedSalaryK) {
        double matchScore = ((Number) job.get("matchScore")).doubleValue();
        if (matchScore < minScore) return false;
        if (!cityMatches(city, String.valueOf(job.getOrDefault("city", "")))) return false;
        return salaryMatches(job.get("salaryMin"), job.get("salaryMax"), expectedSalaryK);
    }

    private static boolean isVisibleApplication(Map<String, Object> job) {
        Object applicationId = job.get("applicationId");
        if (applicationId == null) return false;
        String status = normalizeStatus(String.valueOf(job.get("applicationStatus")));
        return !HIDDEN_APPLICATION_STATUSES.contains(status);
    }

    private static boolean salaryMatches(Object salaryMin, Object salaryMax, Integer expectedSalaryK) {
        if (expectedSalaryK == null || expectedSalaryK <= 0) return true;
        int expectedAmount = expectedSalaryK * 1000;
        Integer max = salaryAmount(salaryMax);
        Integer min = salaryAmount(salaryMin);
        if (min != null && max != null && min > max) {
            int temp = min;
            min = max;
            max = temp;
        }
        if (max != null) return max >= expectedAmount;
        if (min != null) return min >= expectedAmount;
        return false;
    }

    private static String formatSalary(Integer min, Integer max) {
        String minText = formatSalaryValue(min);
        String maxText = formatSalaryValue(max);
        if (!minText.isBlank() && !maxText.isBlank()) return minText + "-" + maxText;
        if (!minText.isBlank()) return minText + " 起";
        if (!maxText.isBlank()) return maxText + " 以内";
        return "";
    }

    private static String formatSalaryValue(Integer value) {
        if (value == null || value <= 0) return "";
        int k = value >= 1000 ? Math.round(value / 1000.0f) : value;
        return k + "k";
    }

    private static String formatExperience(Resume resume) {
        List<String> parts = new ArrayList<>();
        if (resume.workYears != null && resume.workYears > 0) parts.add(resume.workYears + "年经验");
        if (resume.educationLevel != null && !resume.educationLevel.isBlank()) parts.add(resume.educationLevel);
        if (parts.isEmpty()) return "经验未填写";
        return String.join(" · ", parts);
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value;
        }
        return "";
    }

    private static String valueOrDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String resumeTitle(Resume resume) {
        if (resume.title != null && !resume.title.isBlank()) return resume.title;
        if (resume.name != null && !resume.name.isBlank()) return resume.name + "的简历";
        return "简历" + resume.id;
    }

    private static String normalizeStatus(String status) {
        String value = status == null || status.isBlank() ? "SUBMITTED" : status.trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case "APPLIED" -> "SUBMITTED";
            case "INVITE" -> "INVITED";
            case "CONTACTING" -> "INTERESTED";
            case "OFFER" -> "HIRED";
            case "NOT_FIT" -> "REJECTED";
            case "CANCELED", "CANCELLED", "WITHDRAW", "WITHDRAWED" -> "WITHDRAWN";
            default -> value;
        };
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
        String value = source == null || source.isBlank() ? "CANDIDATE_APPLY" : source.trim().toUpperCase(Locale.ROOT);
        if ("INVITE".equals(value) || "ENTERPRISE_INVITE".equals(value)) return "COMPANY_INVITE";
        return value;
    }

    private static String stringValue(Object value, String fallback) {
        if (value == null) return fallback;
        String text = String.valueOf(value);
        return text.isBlank() ? fallback : text;
    }

    private record RecommendJobsRequest(Long resumeId, String city, int minScore, Integer expectedSalaryK, int limit) {
    }

    private record RecommendJobsCacheKey(long dataVersion, Long userId, Long resumeId, LocalDateTime resumeUpdatedAt,
                                         int jobCount, LocalDateTime latestJobUpdatedAt, String city,
                                         int minScore, Integer expectedSalaryK, int limit) {
    }

    private record RecommendationCacheEntry(Map<String, Object> result, LocalDateTime createdAt) {
        private static final long EXPIRE_MINUTES = 30;

        boolean expired(LocalDateTime now) {
            return Duration.between(createdAt, now).toMinutes() >= EXPIRE_MINUTES;
        }
    }

    private record RecommendCandidatesRequest(Long jobId, int minScore, Integer minWorkYears, Integer maxWorkYears, int limit) {
    }

    private record CandidateDatasetVersion(int resumeCount, LocalDateTime latestResumeUpdatedAt) {
    }

    private record JobDatasetVersion(int jobCount, LocalDateTime latestJobUpdatedAt) {
    }

    private record JobRecommendationBatch(List<Map<String, Object>> recommendations,
                                          List<Map<String, Object>> diagnostics,
                                          List<Long> inferenceTaskIds) {
    }

    private record RecommendCandidatesCacheKey(long dataVersion, Long userId, Long jobId, LocalDateTime jobUpdatedAt,
                                                int resumeCount, LocalDateTime latestResumeUpdatedAt,
                                                int minScore, Integer minWorkYears, Integer maxWorkYears, int limit) {
    }

    private record CandidateRecommendationCacheEntry(Map<String, Object> result, LocalDateTime createdAt) {
        private static final long EXPIRE_MINUTES = 60;

        boolean expired(LocalDateTime now) {
            return Duration.between(createdAt, now).toMinutes() >= EXPIRE_MINUTES;
        }
    }

    private static class RecommendationTaskCancelledException extends RuntimeException {
    }

    private static class RecommendationTaskState {
        private static final long EXPIRE_MINUTES = 30;
        private final String taskId;
        private final Long userId;
        private final LocalDateTime startedAt;
        private final RecommendJobsCacheKey jobCacheKey;
        private final long dataVersion;
        private volatile LocalDateTime updatedAt;
        private volatile String status;
        private volatile String stage;
        private volatile String message;
        private volatile int progress;
        private volatile boolean cancelled;
        private volatile Future<?> future;
        private volatile Map<String, Object> result;
        private volatile String error;
        private volatile boolean cacheHit;
        private volatile LocalDateTime cachedAt;

        private RecommendationTaskState(String taskId, Long userId, LocalDateTime startedAt, RecommendJobsCacheKey jobCacheKey) {
            this.taskId = taskId;
            this.userId = userId;
            this.startedAt = startedAt;
            this.jobCacheKey = jobCacheKey;
            this.dataVersion = RECOMMEND_DATA_VERSION.get();
            this.updatedAt = startedAt;
            this.status = "RUNNING";
            this.stage = "QUEUED";
            this.message = "推荐任务已创建";
            this.progress = 5;
            this.result = Map.of();
        }

        static RecommendationTaskState started(String taskId, Long userId) {
            return new RecommendationTaskState(taskId, userId, LocalDateTime.now(), null);
        }

        static RecommendationTaskState started(String taskId, Long userId, RecommendJobsCacheKey jobCacheKey) {
            return new RecommendationTaskState(taskId, userId, LocalDateTime.now(), jobCacheKey);
        }

        static RecommendationTaskState cached(String taskId, Long userId, RecommendJobsCacheKey jobCacheKey,
                                              Map<String, Object> result, LocalDateTime cachedAt) {
            RecommendationTaskState state = new RecommendationTaskState(taskId, userId, LocalDateTime.now(), jobCacheKey);
            state.cacheHit = true;
            state.cachedAt = cachedAt;
            state.complete(result);
            state.message = "已加载最近生成的推荐结果";
            return state;
        }

        static RecommendationTaskState cached(String taskId, Long userId, Map<String, Object> result, LocalDateTime cachedAt) {
            RecommendationTaskState state = new RecommendationTaskState(taskId, userId, LocalDateTime.now(), null);
            state.cacheHit = true;
            state.cachedAt = cachedAt;
            state.complete(result);
            state.message = "已加载最近生成的推荐结果";
            return state;
        }

        void setFuture(Future<?> future) {
            this.future = future;
        }

        boolean isCancelled() {
            return cancelled || dataVersion != RECOMMEND_DATA_VERSION.get();
        }

        synchronized void update(String stage, String message, int progress) {
            if (!"RUNNING".equals(status)) return;
            this.stage = stage;
            this.message = message;
            this.progress = Math.max(this.progress, clampProgress(progress));
            this.updatedAt = LocalDateTime.now();
        }

        synchronized void complete(Map<String, Object> result) {
            if (isCancelled()) return;
            this.status = "COMPLETED";
            this.stage = "COMPLETED";
            this.message = "推荐结果已生成";
            this.progress = 100;
            this.result = result == null ? Map.of() : result;
            this.error = null;
            this.updatedAt = LocalDateTime.now();
        }

        synchronized void completeCached(Map<String, Object> result, LocalDateTime cachedAt) {
            if (isCancelled()) return;
            this.cacheHit = true;
            this.cachedAt = cachedAt;
            complete(result);
            if ("COMPLETED".equals(status)) this.message = "已加载最近生成的推荐结果";
        }

        synchronized void fail(String message) {
            this.status = "FAILED";
            this.stage = "FAILED";
            this.message = "请求失败";
            this.progress = 100;
            this.error = message == null || message.isBlank() ? "请求失败" : message;
            this.updatedAt = LocalDateTime.now();
        }

        void cancel() {
            cancelled = true;
            Future<?> currentFuture = future;
            if (currentFuture != null) currentFuture.cancel(true);
        }

        synchronized void invalidateForDatasetChange() {
            cancelled = true;
            status = "FAILED";
            stage = "FAILED";
            message = "匹配数据已更新，请重新匹配";
            progress = 100;
            result = Map.of();
            error = "匹配数据已更新，请重新匹配";
            updatedAt = LocalDateTime.now();
            Future<?> currentFuture = future;
            if (currentFuture != null) currentFuture.cancel(true);
        }

        synchronized Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("taskId", taskId);
            map.put("status", status);
            map.put("stage", stage);
            map.put("message", message);
            map.put("progress", progress);
            map.put("startedAt", startedAt);
            map.put("updatedAt", updatedAt);
            map.put("cacheHit", cacheHit);
            map.put("cachedAt", cachedAt);
            map.put("error", error);
            if ("COMPLETED".equals(status)) map.put("result", result);
            return map;
        }

        boolean expired(LocalDateTime now) {
            if ("RUNNING".equals(status)) return false;
            return Duration.between(updatedAt, now).toMinutes() >= EXPIRE_MINUTES;
        }

        private static int clampProgress(int value) {
            return Math.max(0, Math.min(100, value));
        }
    }

    private enum JobDirection {
        BACKEND("后端开发"),
        FRONTEND("前端开发"),
        FULL_STACK("全栈开发"),
        JAVA("Java开发"),
        DEVOPS("运维/部署"),
        DATABASE("数据库/数据开发"),
        AI("AI/算法"),
        UNKNOWN("通用岗位");

        private final String label;

        JobDirection(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }
}
