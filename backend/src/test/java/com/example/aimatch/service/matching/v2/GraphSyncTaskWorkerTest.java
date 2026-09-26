package com.example.aimatch.service.matching.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.aimatch.mapper.GraphSyncTaskMapper;
import com.example.aimatch.pojo.entity.GraphSyncTask;
import org.junit.jupiter.api.Test;

class GraphSyncTaskWorkerTest {
    @Test
    void retriesThenFailsWithoutThrowingIntoBusinessFlow() {
        GraphSyncTaskMapper tasks = mock(GraphSyncTaskMapper.class);
        GraphProjectionV2Service projection = mock(GraphProjectionV2Service.class);
        GraphSyncTaskWorker worker = new GraphSyncTaskWorker(tasks, projection, 10, 1);
        GraphSyncTask task = new GraphSyncTask();
        task.taskId = 1L;
        task.ownerType = GraphProjectionTaskService.OWNER_RESUME;
        task.ownerId = 10L;
        task.sourceVersion = 1;
        task.retryCount = 0;
        when(projection.project(task)).thenThrow(new IllegalStateException("Neo4j unavailable"));

        worker.processClaimed(task);

        assertEquals("RETRY", task.status);
        assertEquals(1, task.retryCount);
        assertNull(task.completedAt);

        worker.processClaimed(task);

        assertEquals("FAILED", task.status);
        assertEquals(2, task.retryCount);
        assertNotNull(task.completedAt);
        verify(tasks, times(2)).updateById(task);
    }
}
