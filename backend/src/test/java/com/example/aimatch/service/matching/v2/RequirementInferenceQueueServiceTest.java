package com.example.aimatch.service.matching.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.aimatch.mapper.RequirementInferenceCacheMapper;
import com.example.aimatch.mapper.RequirementInferenceTaskMapper;
import com.example.aimatch.pojo.entity.JobRequirement;
import com.example.aimatch.pojo.entity.RequirementInferenceCache;
import com.example.aimatch.pojo.entity.RequirementInferenceTask;
import com.example.aimatch.pojo.entity.ResumeEvidence;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class RequirementInferenceQueueServiceTest {
    private final RequirementInferenceCacheMapper caches = mock(RequirementInferenceCacheMapper.class);
    private final RequirementInferenceTaskMapper tasks = mock(RequirementInferenceTaskMapper.class);
    private final RequirementInferenceQueueService service =
            new RequirementInferenceQueueService(caches, tasks, new ObjectMapper());

    @Test
    void cacheMissEnqueuesPersistentTaskAndReturnsImmediately() {
        JobRequirement requirement = requirement();
        ResumeEvidence evidence = evidence();
        when(caches.find(1L, 3, 21L, 2)).thenReturn(null);
        when(tasks.findByIdentity(1L, 3, 21L, 2)).thenReturn(null);
        when(tasks.insert(any(RequirementInferenceTask.class))).thenAnswer(invocation -> {
            RequirementInferenceTask task = invocation.getArgument(0);
            task.taskId = 99L;
            return 1;
        });

        RequirementInferenceQueueService.Resolution resolution =
                service.resolveOrEnqueue(requirement, List.of(evidence));

        assertTrue(resolution.pending());
        assertEquals(99L, resolution.taskId());
        assertTrue(resolution.inference().isEmpty());
        ArgumentCaptor<RequirementInferenceTask> captor = ArgumentCaptor.forClass(RequirementInferenceTask.class);
        verify(tasks).insert(captor.capture());
        assertEquals("PENDING", captor.getValue().status);
        assertEquals(80, captor.getValue().priority);
    }

    @Test
    void supportedCacheIsReusedWithoutCreatingTask() {
        JobRequirement requirement = requirement();
        ResumeEvidence evidence = evidence();
        RequirementInferenceCache cache = new RequirementInferenceCache();
        cache.supported = 1;
        cache.relationType = "RELATED_CONTEXT";
        cache.relationCoefficient = 0.5;
        cache.confidence = 0.72;
        cache.explanation = "缓存治理经验有限支持Redis要求";
        cache.evidenceIdsJson = "[11]";
        cache.modelVersion = "qwen-plus";
        cache.promptVersion = "requirement-inference-v2.0.0";
        when(caches.find(1L, 3, 21L, 2)).thenReturn(cache);

        RequirementInferenceQueueService.Resolution resolution =
                service.resolveOrEnqueue(requirement, List.of(evidence));

        assertEquals("READY", resolution.status());
        assertTrue(resolution.inference().isPresent());
        assertEquals(List.of(evidence), resolution.inference().orElseThrow().basisEvidence());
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
        evidence.title = "热点缓存治理";
        return evidence;
    }
}
