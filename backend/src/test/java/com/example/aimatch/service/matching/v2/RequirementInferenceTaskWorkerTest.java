package com.example.aimatch.service.matching.v2;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.aimatch.mapper.JobRequirementMapper;
import com.example.aimatch.mapper.ResumeEvidenceMapper;
import com.example.aimatch.pojo.entity.JobRequirement;
import com.example.aimatch.pojo.entity.RequirementInferenceTask;
import com.example.aimatch.pojo.entity.ResumeEvidence;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class RequirementInferenceTaskWorkerTest {
    private final RequirementInferenceQueueService queue = mock(RequirementInferenceQueueService.class);
    private final RequirementInferenceService inference = mock(RequirementInferenceService.class);
    private final ResumeEvidenceMapper evidences = mock(ResumeEvidenceMapper.class);
    private final JobRequirementMapper requirements = mock(JobRequirementMapper.class);
    private final RequirementInferenceTaskWorker worker = new RequirementInferenceTaskWorker(
            queue, inference, evidences, requirements, 2, 4, 60, 900, 120, 600);

    @Test
    void completedInferenceIsPersistedThroughQueueService() throws Exception {
        RequirementInferenceTask task = task();
        JobRequirement requirement = requirement();
        ResumeEvidence evidence = evidence();
        when(evidences.latestVersion(1L)).thenReturn(3);
        when(evidences.findByResumeIdAndVersion(1L, 3)).thenReturn(List.of(evidence));
        when(requirements.selectById(21L)).thenReturn(requirement);
        when(requirements.findLatestConfirmedByJobId(2L)).thenReturn(List.of(requirement));
        RequirementInferenceService.InferenceResult result = new RequirementInferenceService.InferenceResult(
                List.of(evidence), "RELATED_CONTEXT", 0.5, 0.72, "有限支持", "qwen-plus", "prompt-v2");
        when(inference.inferNow(requirement, List.of(evidence))).thenReturn(Optional.of(result));

        assertTrue(worker.processClaimed(task));

        verify(queue).complete(task, Optional.of(result));
    }

    @Test
    void aiFailureUsesBackoffAndStopsCurrentBatch() throws Exception {
        RequirementInferenceTask task = task();
        JobRequirement requirement = requirement();
        ResumeEvidence evidence = evidence();
        when(evidences.latestVersion(1L)).thenReturn(3);
        when(evidences.findByResumeIdAndVersion(1L, 3)).thenReturn(List.of(evidence));
        when(requirements.selectById(21L)).thenReturn(requirement);
        when(requirements.findLatestConfirmedByJobId(2L)).thenReturn(List.of(requirement));
        when(inference.inferNow(requirement, List.of(evidence))).thenThrow(new IOException("模型额度不足"));

        assertFalse(worker.processClaimed(task));

        verify(queue).retry(eq(task), eq(1), any(LocalDateTime.class), eq("模型额度不足"), eq(false));
    }

    private static RequirementInferenceTask task() {
        RequirementInferenceTask task = new RequirementInferenceTask();
        task.taskId = 99L;
        task.resumeId = 1L;
        task.evidenceVersion = 3;
        task.jobId = 2L;
        task.requirementId = 21L;
        task.requirementVersion = 2;
        task.status = "RUNNING";
        task.retryCount = 0;
        return task;
    }

    private static JobRequirement requirement() {
        JobRequirement requirement = new JobRequirement();
        requirement.requirementId = 21L;
        requirement.jobId = 2L;
        requirement.requirementVersion = 2;
        requirement.category = "SKILL";
        requirement.importance = "CORE";
        requirement.allowAiInference = 1;
        requirement.enterpriseConfirmed = 1;
        return requirement;
    }

    private static ResumeEvidence evidence() {
        ResumeEvidence evidence = new ResumeEvidence();
        evidence.evidenceId = 11L;
        evidence.resumeId = 1L;
        evidence.evidenceVersion = 3;
        evidence.evidenceType = "PROJECT";
        return evidence;
    }
}
