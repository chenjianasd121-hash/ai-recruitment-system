package com.example.aimatch.service.matching.v2;

import com.example.aimatch.mapper.JobRequirementMapper;
import com.example.aimatch.mapper.ResumeEvidenceMapper;
import com.example.aimatch.pojo.entity.JobRequirement;
import com.example.aimatch.pojo.entity.RequirementInferenceTask;
import com.example.aimatch.pojo.entity.ResumeEvidence;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "app.matching.inference-queue.enabled", havingValue = "true", matchIfMissing = true)
public class RequirementInferenceTaskWorker {
    private static final Logger log = LoggerFactory.getLogger(RequirementInferenceTaskWorker.class);

    private final RequirementInferenceQueueService queue;
    private final RequirementInferenceService inferenceService;
    private final ResumeEvidenceMapper evidences;
    private final JobRequirementMapper requirements;
    private final int batchSize;
    private final int maxRetries;
    private final int baseRetrySeconds;
    private final int maxRetrySeconds;
    private final int circuitSeconds;
    private final int staleRunningSeconds;
    private volatile LocalDateTime circuitOpenUntil;

    public RequirementInferenceTaskWorker(RequirementInferenceQueueService queue,
                                          RequirementInferenceService inferenceService,
                                          ResumeEvidenceMapper evidences,
                                          JobRequirementMapper requirements,
                                          @Value("${app.matching.inference-queue.batch-size:2}") int batchSize,
                                          @Value("${app.matching.inference-queue.max-retries:4}") int maxRetries,
                                          @Value("${app.matching.inference-queue.base-retry-seconds:60}") int baseRetrySeconds,
                                          @Value("${app.matching.inference-queue.max-retry-seconds:900}") int maxRetrySeconds,
                                          @Value("${app.matching.inference-queue.circuit-seconds:120}") int circuitSeconds,
                                          @Value("${app.matching.inference-queue.stale-running-seconds:600}") int staleRunningSeconds) {
        this.queue = queue;
        this.inferenceService = inferenceService;
        this.evidences = evidences;
        this.requirements = requirements;
        this.batchSize = Math.max(1, batchSize);
        this.maxRetries = Math.max(1, maxRetries);
        this.baseRetrySeconds = Math.max(5, baseRetrySeconds);
        this.maxRetrySeconds = Math.max(this.baseRetrySeconds, maxRetrySeconds);
        this.circuitSeconds = Math.max(30, circuitSeconds);
        this.staleRunningSeconds = Math.max(60, staleRunningSeconds);
    }

    @Scheduled(initialDelayString = "${app.matching.inference-queue.initial-delay-ms:5000}",
            fixedDelayString = "${app.matching.inference-queue.poll-delay-ms:2000}")
    public void processReadyTasks() {
        LocalDateTime now = LocalDateTime.now();
        queue.recoverStaleRunning(now.minusSeconds(staleRunningSeconds));
        if (circuitOpenUntil != null && now.isBefore(circuitOpenUntil)) return;
        for (RequirementInferenceTask task : queue.ready(batchSize, now)) {
            if (!queue.claim(task.taskId)) continue;
            if (!processClaimed(task)) break;
        }
    }

    boolean processClaimed(RequirementInferenceTask task) {
        try {
            if (evidences.latestVersion(task.resumeId) != value(task.evidenceVersion)) {
                queue.supersede(task, "简历证据版本已经更新");
                return true;
            }
            JobRequirement requirement = requirements.selectById(task.requirementId);
            if (!currentRequirement(task, requirement)) {
                queue.supersede(task, "岗位要求版本已经更新或不再允许AI推断");
                return true;
            }
            List<ResumeEvidence> evidenceRows = evidences.findByResumeIdAndVersion(task.resumeId,
                    value(task.evidenceVersion));
            Optional<RequirementInferenceService.InferenceResult> inference =
                    inferenceService.inferNow(requirement, evidenceRows);
            queue.complete(task, inference);
            circuitOpenUntil = null;
            return true;
        } catch (Exception ex) {
            int retryCount = value(task.retryCount) + 1;
            boolean terminal = retryCount >= maxRetries;
            int delaySeconds = retryDelaySeconds(retryCount, ex.getMessage());
            queue.retry(task, retryCount, LocalDateTime.now().plusSeconds(delaySeconds), ex.getMessage(), terminal);
            circuitOpenUntil = LocalDateTime.now().plusSeconds(circuitDelaySeconds(ex.getMessage()));
            log.warn("Requirement inference task failed, taskId={}, retryCount={}, status={}, message={}",
                    task.taskId, retryCount, terminal ? "FAILED" : "RETRY", ex.getMessage());
            return false;
        }
    }

    private boolean currentRequirement(RequirementInferenceTask task, JobRequirement requirement) {
        if (requirement == null || requirement.requirementVersion == null
                || value(requirement.requirementVersion) != value(task.requirementVersion)
                || value(requirement.enterpriseConfirmed) != 1
                || value(requirement.allowAiInference) != 1
                || "HARD".equals(requirement.importance) || "BONUS".equals(requirement.importance)) return false;
        List<JobRequirement> latest = requirements.findLatestConfirmedByJobId(requirement.jobId);
        return !latest.isEmpty() && value(latest.get(0).requirementVersion) == value(task.requirementVersion);
    }

    private int retryDelaySeconds(int retryCount, String message) {
        if (quotaOrConfigurationError(message)) return maxRetrySeconds;
        long delay = (long) baseRetrySeconds << Math.max(0, retryCount - 1);
        return (int) Math.min(maxRetrySeconds, delay);
    }

    private int circuitDelaySeconds(String message) {
        return quotaOrConfigurationError(message) ? maxRetrySeconds : circuitSeconds;
    }

    private static boolean quotaOrConfigurationError(String message) {
        String text = message == null ? "" : message.toLowerCase(Locale.ROOT);
        return text.contains("额度") || text.contains("quota") || text.contains("429")
                || text.contains("未配置") || text.contains("api key") || text.contains("apikey");
    }

    private static int value(Integer value) {
        return value == null ? 0 : value;
    }
}
