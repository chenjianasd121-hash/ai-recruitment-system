package com.example.aimatch.service.matching.v2;

import com.example.aimatch.mapper.RequirementInferenceCacheMapper;
import com.example.aimatch.mapper.RequirementInferenceTaskMapper;
import com.example.aimatch.pojo.entity.JobRequirement;
import com.example.aimatch.pojo.entity.RequirementInferenceCache;
import com.example.aimatch.pojo.entity.RequirementInferenceTask;
import com.example.aimatch.pojo.entity.ResumeEvidence;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RequirementInferenceQueueService {
    private final RequirementInferenceCacheMapper caches;
    private final RequirementInferenceTaskMapper tasks;
    private final ObjectMapper mapper;

    public RequirementInferenceQueueService(RequirementInferenceCacheMapper caches,
                                            RequirementInferenceTaskMapper tasks,
                                            ObjectMapper mapper) {
        this.caches = caches;
        this.tasks = tasks;
        this.mapper = mapper;
    }

    @Transactional
    public Resolution resolveOrEnqueue(JobRequirement requirement, List<ResumeEvidence> evidences) {
        if (!supportsInference(requirement) || evidences == null || evidences.isEmpty()) {
            return Resolution.notRequired();
        }
        ResumeEvidence versionSource = evidences.stream()
                .filter(evidence -> evidence.resumeId != null && evidence.evidenceVersion != null)
                .findFirst().orElse(null);
        if (versionSource == null || requirement.requirementId == null || requirement.requirementVersion == null) {
            return Resolution.notRequired();
        }

        RequirementInferenceCache cached = caches.find(versionSource.resumeId, versionSource.evidenceVersion,
                requirement.requirementId, requirement.requirementVersion);
        if (cached != null) return cachedResolution(cached, evidences);

        RequirementInferenceTask task = tasks.findByIdentity(versionSource.resumeId, versionSource.evidenceVersion,
                requirement.requirementId, requirement.requirementVersion);
        if (task == null) {
            task = new RequirementInferenceTask();
            task.resumeId = versionSource.resumeId;
            task.evidenceVersion = versionSource.evidenceVersion;
            task.jobId = requirement.jobId;
            task.requirementId = requirement.requirementId;
            task.requirementVersion = requirement.requirementVersion;
            task.status = "PENDING";
            task.priority = priority(requirement.importance);
            task.retryCount = 0;
            task.createdAt = LocalDateTime.now();
            task.updatedAt = task.createdAt;
            try {
                tasks.insert(task);
            } catch (RuntimeException ex) {
                RequirementInferenceTask concurrent = tasks.findByIdentity(versionSource.resumeId,
                        versionSource.evidenceVersion, requirement.requirementId, requirement.requirementVersion);
                if (concurrent == null) throw ex;
                task = concurrent;
            }
        }
        String status = normalizeStatus(task.status);
        if ("COMPLETED".equals(status)) {
            task.status = "PENDING";
            task.retryCount = 0;
            task.nextRetryAt = null;
            task.errorMessage = null;
            task.completedAt = null;
            task.updatedAt = LocalDateTime.now();
            tasks.updateById(task);
            status = "PENDING";
        }
        return new Resolution(Optional.empty(), task.taskId, status);
    }

    public List<RequirementInferenceTask> ready(int limit, LocalDateTime now) {
        return tasks.findReady(limit, now);
    }

    public boolean claim(Long taskId) {
        return taskId != null && tasks.claim(taskId);
    }

    public int recoverStaleRunning(LocalDateTime cutoff) {
        return tasks.recoverStaleRunning(cutoff);
    }

    public List<RequirementInferenceTask> findByIds(Collection<Long> taskIds) {
        return tasks.findByIds(taskIds);
    }

    @Transactional
    public void complete(RequirementInferenceTask task,
                         Optional<RequirementInferenceService.InferenceResult> inference) {
        RequirementInferenceCache cache = caches.find(task.resumeId, task.evidenceVersion,
                task.requirementId, task.requirementVersion);
        if (cache == null) {
            cache = new RequirementInferenceCache();
            cache.resumeId = task.resumeId;
            cache.evidenceVersion = task.evidenceVersion;
            cache.jobId = task.jobId;
            cache.requirementId = task.requirementId;
            cache.requirementVersion = task.requirementVersion;
            cache.createdAt = LocalDateTime.now();
        }
        RequirementInferenceService.InferenceResult result = inference.orElse(null);
        cache.supported = result == null ? 0 : 1;
        cache.relationType = result == null ? "NONE" : result.relationType();
        cache.relationCoefficient = result == null ? 0 : result.relationCoefficient();
        cache.confidence = result == null ? 0 : result.confidence();
        cache.explanation = result == null ? "现有证据不足以建立有限推断" : result.explanation();
        cache.evidenceIdsJson = json(result == null ? List.of() : result.basisEvidence().stream()
                .map(evidence -> evidence.evidenceId).toList());
        cache.modelVersion = result == null ? "" : result.modelVersion();
        cache.promptVersion = result == null ? "" : result.promptVersion();
        cache.updatedAt = LocalDateTime.now();
        if (cache.id == null) caches.insert(cache); else caches.updateById(cache);

        task.status = "COMPLETED";
        task.errorMessage = null;
        task.nextRetryAt = null;
        task.updatedAt = LocalDateTime.now();
        task.completedAt = task.updatedAt;
        tasks.updateById(task);
    }

    public void retry(RequirementInferenceTask task, int retryCount, LocalDateTime nextRetryAt,
                      String errorMessage, boolean terminal) {
        task.retryCount = retryCount;
        task.status = terminal ? "FAILED" : "RETRY";
        task.nextRetryAt = terminal ? null : nextRetryAt;
        task.errorMessage = abbreviate(errorMessage, 2000);
        task.updatedAt = LocalDateTime.now();
        task.completedAt = terminal ? task.updatedAt : null;
        tasks.updateById(task);
    }

    public void supersede(RequirementInferenceTask task, String reason) {
        task.status = "SUPERSEDED";
        task.errorMessage = abbreviate(reason, 2000);
        task.nextRetryAt = null;
        task.updatedAt = LocalDateTime.now();
        task.completedAt = task.updatedAt;
        tasks.updateById(task);
    }

    private Resolution cachedResolution(RequirementInferenceCache cache, List<ResumeEvidence> evidences) {
        if (value(cache.supported) == 0) return new Resolution(Optional.empty(), null, "READY");
        List<Long> evidenceIds = longList(cache.evidenceIdsJson);
        List<ResumeEvidence> basis = evidences.stream()
                .filter(evidence -> evidence.evidenceId != null && evidenceIds.contains(evidence.evidenceId))
                .limit(3).toList();
        if (basis.isEmpty()) return new Resolution(Optional.empty(), null, "READY");
        RequirementInferenceService.InferenceResult inference = new RequirementInferenceService.InferenceResult(
                basis, text(cache.relationType), decimal(cache.relationCoefficient), decimal(cache.confidence),
                text(cache.explanation), text(cache.modelVersion), text(cache.promptVersion));
        return new Resolution(Optional.of(inference), null, "READY");
    }

    private List<Long> longList(String value) {
        if (value == null || value.isBlank()) return List.of();
        try {
            return mapper.readValue(value, new TypeReference<>() {});
        } catch (JsonProcessingException ignored) {
            return List.of();
        }
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("无法保存推断证据ID", ex);
        }
    }

    private static boolean supportsInference(JobRequirement requirement) {
        if (requirement == null || "HARD".equals(requirement.importance)
                || "BONUS".equals(requirement.importance) || value(requirement.allowAiInference) == 0) return false;
        return List.of("SKILL", "PRACTICE", "QUALIFICATION").contains(requirement.category);
    }

    private static int priority(String importance) {
        return switch (text(importance).toUpperCase(Locale.ROOT)) {
            case "CORE" -> 80;
            case "NORMAL" -> 50;
            default -> 20;
        };
    }

    private static String normalizeStatus(String value) {
        String status = text(value).toUpperCase(Locale.ROOT);
        return status.isBlank() ? "PENDING" : status;
    }

    private static int value(Integer value) {
        return value == null ? 0 : value;
    }

    private static double decimal(Double value) {
        return value == null ? 0 : value;
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static String abbreviate(String value, int maxLength) {
        String text = value == null || value.isBlank() ? "推断任务执行失败" : value;
        return text.length() <= maxLength ? text : text.substring(0, maxLength);
    }

    public record Resolution(Optional<RequirementInferenceService.InferenceResult> inference,
                             Long taskId, String status) {
        public static Resolution notRequired() {
            return new Resolution(Optional.empty(), null, "NOT_REQUIRED");
        }

        public boolean pending() {
            return List.of("PENDING", "RUNNING", "RETRY").contains(status);
        }

        public boolean failed() {
            return "FAILED".equals(status);
        }
    }
}
