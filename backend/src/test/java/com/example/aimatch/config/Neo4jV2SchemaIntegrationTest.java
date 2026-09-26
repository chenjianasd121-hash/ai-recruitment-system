package com.example.aimatch.config;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.example.aimatch.mapper.JobRequirementMapper;
import com.example.aimatch.mapper.MatchRunMapper;
import com.example.aimatch.mapper.RequirementEvidenceLinkMapper;
import com.example.aimatch.mapper.ResumeEvidenceMapper;
import com.example.aimatch.pojo.entity.GraphSyncTask;
import com.example.aimatch.pojo.entity.JobRequirement;
import com.example.aimatch.pojo.entity.MatchRun;
import com.example.aimatch.pojo.entity.RequirementEvidenceLink;
import com.example.aimatch.pojo.entity.ResumeEvidence;
import com.example.aimatch.service.matching.v2.GraphProjectionTaskService;
import com.example.aimatch.service.matching.v2.GraphProjectionV2Service;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.neo4j.driver.Session;

@EnabledIfSystemProperty(named = "neo4j.integration", matches = "true")
class Neo4jV2SchemaIntegrationTest {
    private static final Set<String> EXPECTED_CONSTRAINTS = Set.of(
            "evidence_projection_key_unique",
            "requirement_projection_key_unique",
            "award_id_unique",
            "certificate_id_unique",
            "portfolio_id_unique",
            "competition_id_unique");

    @Test
    void createsV2ProjectionConstraintsOnConfiguredNeo4j() {
        try (Driver driver = GraphDatabase.driver(requiredProperty("neo4j.uri"),
                AuthTokens.basic(requiredProperty("neo4j.username"), requiredProperty("neo4j.password")))) {
            new Neo4jSchemaInitializer(driver).initialize();
            Set<String> actual = new LinkedHashSet<>();
            try (Session session = driver.session()) {
                session.run("SHOW CONSTRAINTS YIELD name RETURN name").list(row -> row.get("name").asString())
                        .stream().filter(EXPECTED_CONSTRAINTS::contains).forEach(actual::add);
            }
            assertTrue(actual.containsAll(EXPECTED_CONSTRAINTS), "Missing Neo4j V2 constraints: " + expectedMissing(actual));
        }
    }

    @Test
    void projectsVersionedEvidenceRequirementAndSupportPath() {
        long suffix = System.currentTimeMillis() % 1_000_000_000L;
        long resumeId = 8_000_000_000L + suffix;
        long evidenceId = resumeId + 1;
        long jobId = resumeId + 2;
        long requirementId = resumeId + 3;
        String runId = "neo4j-it-" + suffix;
        String resumeNodeId = "resume:" + resumeId;
        String jobNodeId = "job:" + jobId;
        String evidenceKey = "evidence:" + evidenceId + ":v1";
        String requirementKey = "requirement:" + requirementId + ":v1";
        String projectId = "v2-project:" + evidenceId + ":v1";

        try (Driver driver = configuredDriver()) {
            ResumeEvidenceMapper evidences = mock(ResumeEvidenceMapper.class);
            JobRequirementMapper requirements = mock(JobRequirementMapper.class);
            RequirementEvidenceLinkMapper links = mock(RequirementEvidenceLinkMapper.class);
            MatchRunMapper runs = mock(MatchRunMapper.class);
            ResumeEvidence evidence = evidence(evidenceId, resumeId);
            JobRequirement requirement = requirement(requirementId, jobId);
            RequirementEvidenceLink link = link(runId, evidenceId, requirementId);
            MatchRun run = run(runId, resumeId, jobId);
            when(evidences.latestVersion(resumeId)).thenReturn(1);
            when(evidences.findByResumeIdAndVersion(resumeId, 1)).thenReturn(List.of(evidence));
            when(evidences.selectById(evidenceId)).thenReturn(evidence);
            when(requirements.findLatestConfirmedByJobId(jobId)).thenReturn(List.of(requirement));
            when(requirements.findByJobIdAndVersion(jobId, 1)).thenReturn(List.of(requirement));
            when(requirements.selectById(requirementId)).thenReturn(requirement);
            when(links.findByRunId(runId)).thenReturn(List.of(link));
            when(runs.selectById(runId)).thenReturn(run);
            GraphProjectionV2Service projection = new GraphProjectionV2Service(driver, evidences, requirements,
                    links, runs, new ObjectMapper());

            projection.project(task(GraphProjectionTaskService.OWNER_RESUME, resumeId, null));
            projection.project(task(GraphProjectionTaskService.OWNER_JOB, jobId, null));
            projection.project(task(GraphProjectionTaskService.OWNER_MATCH_RUN, null, runId));

            try (Session session = driver.session()) {
                long pathCount = session.run("""
                                MATCH (:Resume {id: $resumeNodeId})-[:HAS_EVIDENCE]->
                                      (evidence:Evidence {projectionKey: $evidenceKey})-[:FROM_PROJECT]->(:Project {id: $projectId})
                                MATCH (evidence)-[:USES_SKILL]->(:Skill)
                                MATCH (:Job {id: $jobNodeId})-[:HAS_REQUIREMENT]->
                                      (requirement:Requirement {projectionKey: $requirementKey})-[:REQUIRES_SKILL]->(:Skill)
                                MATCH (evidence)-[support:SUPPORTS {runId: $runId}]->(requirement)
                                WHERE evidence.sourceId = $evidenceSourceId
                                  AND requirement.sourceId = $requirementSourceId
                                  AND support.evidenceSourceId = $evidenceSourceId
                                RETURN count(*) AS total
                                """, Map.of(
                        "resumeNodeId", resumeNodeId,
                        "evidenceKey", evidenceKey,
                        "projectId", projectId,
                        "jobNodeId", jobNodeId,
                        "requirementKey", requirementKey,
                        "runId", runId,
                        "evidenceSourceId", evidenceId,
                        "requirementSourceId", requirementId)).single().get("total").asLong();
                assertEquals(1, pathCount);
            } finally {
                cleanup(driver, List.of(resumeNodeId, jobNodeId, projectId), List.of(evidenceKey, requirementKey));
            }
        }
    }

    private static Driver configuredDriver() {
        return GraphDatabase.driver(requiredProperty("neo4j.uri"),
                AuthTokens.basic(requiredProperty("neo4j.username"), requiredProperty("neo4j.password")));
    }

    private static GraphSyncTask task(String ownerType, Long ownerId, String sourceKey) {
        GraphSyncTask task = new GraphSyncTask();
        task.ownerType = ownerType;
        task.ownerId = ownerId;
        task.sourceKey = sourceKey;
        task.sourceVersion = 1;
        return task;
    }

    private static ResumeEvidence evidence(long evidenceId, long resumeId) {
        ResumeEvidence evidence = new ResumeEvidence();
        evidence.evidenceId = evidenceId;
        evidence.resumeId = resumeId;
        evidence.evidenceVersion = 1;
        evidence.evidenceType = "PROJECT";
        evidence.title = "Neo4j V2 integration project";
        evidence.description = "Versioned projection integration test";
        evidence.sourceText = evidence.description;
        evidence.sourceStatus = "RESUME_EXPLICIT";
        evidence.aiConfidence = 1.0;
        evidence.verificationStatus = "VERIFIED";
        evidence.parserVersion = "integration";
        evidence.modelVersion = "integration";
        evidence.promptVersion = "integration";
        evidence.structuredJson = "{\"skills\":[\"springboot3\"]}";
        return evidence;
    }

    private static JobRequirement requirement(long requirementId, long jobId) {
        JobRequirement requirement = new JobRequirement();
        requirement.requirementId = requirementId;
        requirement.jobId = jobId;
        requirement.requirementVersion = 1;
        requirement.requirementText = "Spring Boot integration requirement";
        requirement.category = "SKILL";
        requirement.importance = "CORE";
        requirement.localWeight = 100;
        requirement.threshold = 60.0;
        requirement.canonicalTarget = "Spring Boot";
        requirement.allowRelatedSkill = 1;
        requirement.allowAiInference = 0;
        requirement.enterpriseConfirmed = 1;
        requirement.sourceStatus = "ENTERPRISE_CONFIRMED";
        requirement.confidence = 1.0;
        requirement.parserVersion = "integration";
        requirement.modelVersion = "integration";
        requirement.promptVersion = "integration";
        return requirement;
    }

    private static RequirementEvidenceLink link(String runId, long evidenceId, long requirementId) {
        RequirementEvidenceLink link = new RequirementEvidenceLink();
        link.id = evidenceId + 100;
        link.runId = runId;
        link.evidenceId = evidenceId;
        link.requirementId = requirementId;
        link.relationType = "ALIAS";
        link.relationCoefficient = 1.0;
        link.sourceStatus = "RESUME_EXPLICIT";
        link.confidence = 1.0;
        link.modelVersion = "integration";
        return link;
    }

    private static MatchRun run(String runId, long resumeId, long jobId) {
        MatchRun run = new MatchRun();
        run.runId = runId;
        run.resumeId = resumeId;
        run.jobId = jobId;
        run.evidenceVersion = 1;
        run.requirementVersion = 1;
        run.status = "COMPLETED";
        return run;
    }

    private static void cleanup(Driver driver, List<String> nodeIds, List<String> projectionKeys) {
        try (Session session = driver.session()) {
            session.run("""
                            MATCH (node)
                            WHERE node.id IN $nodeIds OR node.projectionKey IN $projectionKeys
                            DETACH DELETE node
                            """, Map.of("nodeIds", nodeIds, "projectionKeys", projectionKeys)).consume();
        }
    }

    private static Set<String> expectedMissing(Set<String> actual) {
        Set<String> missing = new LinkedHashSet<>(EXPECTED_CONSTRAINTS);
        missing.removeAll(actual);
        return missing;
    }

    private static String requiredProperty(String key) {
        String value = System.getProperty(key);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing required system property: " + key);
        return value;
    }
}
