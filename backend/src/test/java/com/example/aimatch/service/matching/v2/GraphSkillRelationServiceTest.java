package com.example.aimatch.service.matching.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Result;
import org.neo4j.driver.Session;
import org.neo4j.driver.Value;

class GraphSkillRelationServiceTest {
    @Test
    void returnsBestGraphRelationAndNormalizesLookupKeys() {
        Driver driver = mock(Driver.class);
        Session session = mock(Session.class);
        Result result = mock(Result.class);
        org.neo4j.driver.Record record = mock(org.neo4j.driver.Record.class);
        Value candidate = mock(Value.class);
        Value relation = mock(Value.class);
        Value coefficient = mock(Value.class);
        when(driver.session()).thenReturn(session);
        when(session.run(anyString(), anyMap())).thenReturn(result);
        when(result.hasNext()).thenReturn(true, false);
        when(result.next()).thenReturn(record);
        when(record.get("candidateKey")).thenReturn(candidate);
        when(record.get("relationType")).thenReturn(relation);
        when(record.get("coefficient")).thenReturn(coefficient);
        when(candidate.asString()).thenReturn("springcloud");
        when(relation.asString()).thenReturn("GRAPH_TRANSFERABLE");
        when(coefficient.asDouble()).thenReturn(1.4);
        GraphSkillRelationService service = new GraphSkillRelationService(driver);

        GraphSkillRelationService.GraphRelation found = service.findBest("Spring Boot", List.of("Spring Cloud"))
                .orElseThrow();

        assertEquals("springcloud", found.candidateKey());
        assertEquals("GRAPH_TRANSFERABLE", found.relationType());
        assertEquals(1.0, found.coefficient(), 0.01);
        ArgumentCaptor<Map<String, Object>> params = ArgumentCaptor.forClass(Map.class);
        verify(session).run(anyString(), params.capture());
        assertEquals("springboot", params.getValue().get("targetKey"));
        assertEquals(List.of("springcloud"), params.getValue().get("candidateKeys"));
    }

    @Test
    void graphFailureFallsBackWithoutBreakingMatching() {
        Driver driver = mock(Driver.class);
        when(driver.session()).thenThrow(new IllegalStateException("neo4j unavailable"));

        assertTrue(new GraphSkillRelationService(driver).findBest("Java", List.of("Kotlin")).isEmpty());
    }
}
