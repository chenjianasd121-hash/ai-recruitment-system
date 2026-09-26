package com.example.aimatch.service.matching.v2;

import com.example.aimatch.mapper.GraphSyncTaskMapper;
import com.example.aimatch.pojo.entity.GraphSyncTask;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "app.matching.graph-v2.enabled", havingValue = "true", matchIfMissing = true)
public class GraphSyncTaskWorker {
    private static final Logger log = LoggerFactory.getLogger(GraphSyncTaskWorker.class);

    private final GraphSyncTaskMapper tasks;
    private final GraphProjectionV2Service projectionService;
    private final int batchSize;
    private final int maxRetries;

    public GraphSyncTaskWorker(GraphSyncTaskMapper tasks, GraphProjectionV2Service projectionService,
                               @Value("${app.matching.graph-v2.batch-size:20}") int batchSize,
                               @Value("${app.matching.graph-v2.max-retries:3}") int maxRetries) {
        this.tasks = tasks;
        this.projectionService = projectionService;
        this.batchSize = Math.max(1, batchSize);
        this.maxRetries = Math.max(0, maxRetries);
    }

    @Scheduled(initialDelayString = "${app.matching.graph-v2.initial-delay-ms:5000}",
            fixedDelayString = "${app.matching.graph-v2.retry-delay-ms:15000}")
    public void processReadyTasks() {
        for (GraphSyncTask task : tasks.findReady(batchSize)) {
            if (task.taskId == null || !tasks.claim(task.taskId)) continue;
            processClaimed(task);
        }
    }

    void processClaimed(GraphSyncTask task) {
        try {
            GraphProjectionV2Service.ProjectionResult result = projectionService.project(task);
            task.status = result == GraphProjectionV2Service.ProjectionResult.SUPERSEDED
                    ? "SUPERSEDED" : "COMPLETED";
            task.errorMessage = null;
            task.completedAt = LocalDateTime.now();
            tasks.updateById(task);
        } catch (RuntimeException ex) {
            int retryCount = value(task.retryCount) + 1;
            task.retryCount = retryCount;
            task.errorMessage = abbreviate(ex.getMessage(), 2000);
            task.status = retryCount <= maxRetries ? "RETRY" : "FAILED";
            task.completedAt = "FAILED".equals(task.status) ? LocalDateTime.now() : null;
            tasks.updateById(task);
            log.warn("V2 graph projection failed, taskId={}, ownerType={}, retryCount={}, status={}",
                    task.taskId, task.ownerType, retryCount, task.status, ex);
        }
    }

    private static int value(Integer value) {
        return value == null ? 0 : value;
    }

    private static String abbreviate(String value, int maxLength) {
        String text = value == null || value.isBlank() ? "Neo4j projection failed" : value;
        return text.length() <= maxLength ? text : text.substring(0, maxLength);
    }
}
