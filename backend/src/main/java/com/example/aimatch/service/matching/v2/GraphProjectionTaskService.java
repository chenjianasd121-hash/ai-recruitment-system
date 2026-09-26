package com.example.aimatch.service.matching.v2;

import com.example.aimatch.mapper.GraphSyncTaskMapper;
import com.example.aimatch.pojo.entity.GraphSyncTask;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class GraphProjectionTaskService {
    public static final String OWNER_RESUME = "RESUME";
    public static final String OWNER_JOB = "JOB";
    public static final String OWNER_MATCH_RUN = "MATCH_RUN";

    private static final Logger log = LoggerFactory.getLogger(GraphProjectionTaskService.class);
    private final GraphSyncTaskMapper tasks;

    public GraphProjectionTaskService(GraphSyncTaskMapper tasks) {
        this.tasks = tasks;
    }

    public GraphSyncTask enqueueResume(Long resumeId, int evidenceVersion) {
        return enqueue(OWNER_RESUME, resumeId, null, evidenceVersion);
    }

    public GraphSyncTask enqueueJob(Long jobId, int requirementVersion) {
        return enqueue(OWNER_JOB, jobId, null, requirementVersion);
    }

    public GraphSyncTask enqueueJobRefresh(Long jobId, int requirementVersion, String refreshKey) {
        return enqueue(OWNER_JOB, jobId, refreshKey, requirementVersion);
    }

    public GraphSyncTask enqueueMatchRun(String runId, int requirementVersion) {
        return enqueue(OWNER_MATCH_RUN, null, runId, requirementVersion);
    }

    private GraphSyncTask enqueue(String ownerType, Long ownerId, String sourceKey, int sourceVersion) {
        try {
            GraphSyncTask existing = tasks.findByIdentity(ownerType, ownerId, sourceKey, sourceVersion);
            if (existing != null) return existing;
            GraphSyncTask task = new GraphSyncTask();
            task.ownerType = ownerType;
            task.ownerId = ownerId;
            task.sourceKey = sourceKey;
            task.sourceVersion = sourceVersion;
            task.status = "PENDING";
            task.retryCount = 0;
            task.createdAt = LocalDateTime.now();
            tasks.insert(task);
            return task;
        } catch (RuntimeException ex) {
            log.warn("V2 graph projection task enqueue failed, ownerType={}, ownerId={}, sourceKey={}, sourceVersion={}",
                    ownerType, ownerId, sourceKey, sourceVersion, ex);
            return null;
        }
    }
}
