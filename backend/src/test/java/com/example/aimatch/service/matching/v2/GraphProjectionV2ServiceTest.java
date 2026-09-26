package com.example.aimatch.service.matching.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.example.aimatch.mapper.JobRequirementMapper;
import com.example.aimatch.mapper.MatchRunMapper;
import com.example.aimatch.mapper.RequirementEvidenceLinkMapper;
import com.example.aimatch.mapper.ResumeEvidenceMapper;
import com.example.aimatch.pojo.entity.GraphSyncTask;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.Driver;

class GraphProjectionV2ServiceTest {
    @Test
    void supersedesResumeTaskWhenANewerEvidenceVersionExists() {
        Driver driver = mock(Driver.class);
        ResumeEvidenceMapper evidences = mock(ResumeEvidenceMapper.class);
        when(evidences.latestVersion(10L)).thenReturn(3);
        GraphProjectionV2Service service = new GraphProjectionV2Service(driver, evidences,
                mock(JobRequirementMapper.class), mock(RequirementEvidenceLinkMapper.class),
                mock(MatchRunMapper.class), new ObjectMapper());
        GraphSyncTask task = new GraphSyncTask();
        task.ownerType = GraphProjectionTaskService.OWNER_RESUME;
        task.ownerId = 10L;
        task.sourceVersion = 2;

        assertEquals(GraphProjectionV2Service.ProjectionResult.SUPERSEDED, service.project(task));
        verifyNoInteractions(driver);
    }
}
