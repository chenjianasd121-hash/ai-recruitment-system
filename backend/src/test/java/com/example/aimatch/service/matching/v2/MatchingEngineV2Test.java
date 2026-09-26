package com.example.aimatch.service.matching.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.aimatch.mapper.JobMapper;
import com.example.aimatch.mapper.MatchRequirementResultMapper;
import com.example.aimatch.mapper.MatchRunMapper;
import com.example.aimatch.mapper.RequirementEvidenceLinkMapper;
import com.example.aimatch.mapper.ResumeMapper;
import com.example.aimatch.pojo.entity.Job;
import com.example.aimatch.pojo.entity.JobRequirement;
import com.example.aimatch.pojo.entity.JobWeightSnapshot;
import com.example.aimatch.pojo.entity.MatchRequirementResult;
import com.example.aimatch.pojo.entity.MatchRun;
import com.example.aimatch.pojo.entity.RequirementEvidenceLink;
import com.example.aimatch.pojo.entity.Resume;
import com.example.aimatch.pojo.entity.ResumeEvidence;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class MatchingEngineV2Test {
    @Test
    void readinessBackfillsEvidenceForAnExistingManualResume() {
        ResumeMapper resumes = mock(ResumeMapper.class);
        JobMapper jobs = mock(JobMapper.class);
        ResumeEvidenceService evidenceService = mock(ResumeEvidenceService.class);
        JobV2ConfigurationService configuration = mock(JobV2ConfigurationService.class);
        Resume resume = new Resume();
        resume.id = 1L;
        ResumeEvidence evidence = new ResumeEvidence();
        evidence.resumeId = 1L;
        evidence.evidenceVersion = 1;
        when(resumes.findById(1L)).thenReturn(Optional.of(resume));
        when(evidenceService.latest(1L)).thenReturn(List.of());
        when(evidenceService.backfillManualIfMissing(resume)).thenReturn(List.of(evidence));
        when(configuration.isReady(2L)).thenReturn(true);

        MatchingEngineV2 engine = new MatchingEngineV2(resumes, jobs, evidenceService, configuration,
                mock(AlgorithmGovernanceService.class), mock(MatchRunMapper.class),
                mock(MatchRequirementResultMapper.class), mock(RequirementEvidenceLinkMapper.class),
                new ObjectMapper(), mock(GraphProjectionTaskService.class),
                mock(RequirementInferenceQueueService.class), mock(GraphSkillRelationService.class));

        MatchingEngineV2.Readiness readiness = engine.readiness(1L, 2L);

        assertTrue(readiness.resumeReady());
        assertTrue(readiness.jobReady());
        verify(evidenceService).backfillManualIfMissing(resume);
    }

    @Test
    void inferredEvidenceIsCappedByAdminConfiguration() {
        Fixture fixture = fixture("NORMAL", true);

        Map<String, Object> result = fixture.engine.run(1L, 2L);

        assertEquals("PASS", result.get("eligibilityStatus"));
        assertEquals(GraphProjectionV2Service.GRAPH_VERSION, result.get("graphVersion"));
        assertTrue(number(result.get("finalScore")) <= 35.0);
        Map<String, Object> requirement = firstRequirement(result);
        assertEquals(35.0, number(requirement.get("fitScore")), 0.01);
        assertEquals("SATISFIED", requirement.get("fitStatus"));
    }

    @Test
    void inferredEvidenceCannotPassHardRequirement() {
        Fixture fixture = fixture("HARD", true);

        Map<String, Object> result = fixture.engine.run(1L, 2L);

        assertEquals("REVIEW", result.get("eligibilityStatus"));
        Map<String, Object> requirement = firstRequirement(result);
        assertEquals("REVIEW", requirement.get("fitStatus"));
        assertEquals(0.0, number(requirement.get("fitScore")), 0.01);
        assertTrue(((List<?>) requirement.get("evidences")).isEmpty());
        assertEquals(0.0, number(result.get("finalScore")), 0.01);
    }

    @Test
    void explicitEquivalentProfessionalCertificatePassesHardRequirement() {
        Fixture fixture = fixture("HARD", false, "QUALIFICATION", "持有初级会计专业技术资格证书", "初级会计职称",
                certificateEvidence("初级会计专业技术资格"));

        Map<String, Object> result = fixture.engine.run(1L, 2L);

        assertEquals("PASS", result.get("eligibilityStatus"));
        Map<String, Object> requirement = firstRequirement(result);
        assertEquals(100.0, number(requirement.get("fitScore")), 0.01);
        assertEquals("PASS", requirement.get("fitStatus"));
    }

    @Test
    void knownZeroFormalWorkPassesGraduateAudienceMaximum() {
        Fixture fixture = fixture("NORMAL", false);
        Resume resume = fixture.resume();
        resume.workYears = 0;
        resume.workMonths = 0;
        JobWeightSnapshot weights = fixture.weights();
        weights.candidateAudience = "GRADUATE";
        weights.audienceImportance = "HARD";
        weights.minFormalWorkMonths = 0;
        weights.maxFormalWorkMonths = 12;

        Map<String, Object> result = fixture.engine.run(1L, 2L);

        assertEquals("PASS", result.get("audienceStatus"));
        @SuppressWarnings("unchecked")
        Map<String, Object> audience = (Map<String, Object>) result.get("audienceEvaluation");
        assertEquals(0, ((Number) audience.get("formalWorkMonths")).intValue());
    }

    @Test
    void unrestrictedMajorDoesNotTurnEducationRequirementIntoMajorFilter() {
        ResumeEvidence education = educationEvidence();
        Fixture fixture = fixture("NORMAL", false, "EDUCATION", "本科及以上学历，专业不限", "本科", education);
        fixture.resume().educationLevel = "本科";

        Map<String, Object> result = fixture.engine.run(1L, 2L);

        Map<String, Object> requirement = firstRequirement(result);
        assertEquals(100.0, number(requirement.get("fitScore")), 0.01);
        assertEquals("SATISFIED", requirement.get("fitStatus"));
    }

    private static Fixture fixture(String importance, boolean allowInference) {
        return fixture(importance, allowInference, "SKILL", "具备Java开发能力", "Java", inferredJavaEvidence());
    }

    private static Fixture fixture(String importance, boolean allowInference, String category,
                                   String requirementText, String canonicalTarget, ResumeEvidence evidence) {
        ResumeMapper resumes = mock(ResumeMapper.class);
        JobMapper jobs = mock(JobMapper.class);
        ResumeEvidenceService evidenceService = mock(ResumeEvidenceService.class);
        JobV2ConfigurationService configuration = mock(JobV2ConfigurationService.class);
        AlgorithmGovernanceService governance = mock(AlgorithmGovernanceService.class);
        MatchRunMapper runs = mock(MatchRunMapper.class);
        MatchRequirementResultMapper results = mock(MatchRequirementResultMapper.class);
        RequirementEvidenceLinkMapper links = mock(RequirementEvidenceLinkMapper.class);
        GraphProjectionTaskService graphTasks = mock(GraphProjectionTaskService.class);
        RequirementInferenceQueueService inferenceQueue = mock(RequirementInferenceQueueService.class);
        GraphSkillRelationService graphRelationService = mock(GraphSkillRelationService.class);

        Resume resume = new Resume();
        resume.id = 1L;
        resume.versionNo = 1;
        resume.parsedName = "测试候选人";
        Job job = new Job();
        job.id = 2L;
        job.versionNo = 1;
        job.jobName = "Java开发";

        ResumeEvidence secondEvidence = new ResumeEvidence();
        secondEvidence.evidenceId = 12L;
        secondEvidence.resumeId = evidence.resumeId;
        secondEvidence.evidenceType = evidence.evidenceType;
        secondEvidence.title = "Java支付系统";
        secondEvidence.description = "主导Java支付模块设计并投产";
        secondEvidence.sourceText = secondEvidence.description;
        secondEvidence.sourceStatus = evidence.sourceStatus;
        secondEvidence.aiConfidence = evidence.aiConfidence;
        secondEvidence.verificationStatus = evidence.verificationStatus;
        secondEvidence.endDate = evidence.endDate;
        secondEvidence.evidenceVersion = evidence.evidenceVersion;
        secondEvidence.modelVersion = evidence.modelVersion;
        secondEvidence.promptVersion = evidence.promptVersion;
        secondEvidence.structuredJson = evidence.structuredJson;

        JobRequirement requirement = new JobRequirement();
        requirement.requirementId = 21L;
        requirement.jobId = 2L;
        requirement.requirementText = requirementText;
        requirement.category = category;
        requirement.importance = importance;
        requirement.localWeight = 100;
        requirement.threshold = "QUALIFICATION".equals(category) ? 60.0 : 30.0;
        requirement.canonicalTarget = canonicalTarget;
        requirement.allowRelatedSkill = 1;
        requirement.allowAiInference = allowInference ? 1 : 0;
        requirement.enterpriseConfirmed = 1;
        requirement.requirementVersion = 1;
        requirement.modelVersion = "qwen-test";
        requirement.promptVersion = "job-v2-test";

        JobWeightSnapshot weights = new JobWeightSnapshot();
        weights.id = 31L;
        weights.jobId = 2L;
        weights.versionNo = 1;
        weights.skillWeight = 100;
        weights.projectWeight = 0;
        weights.experienceWeight = 0;
        weights.educationWeight = 0;
        weights.cityWeight = 0;
        weights.qualificationWeight = 0;
        weights.bonusCap = 5.0;
        weights.status = "CONFIRMED";

        when(resumes.findById(1L)).thenReturn(Optional.of(resume));
        when(jobs.findById(2L)).thenReturn(Optional.of(job));
        when(evidenceService.latest(1L)).thenReturn(List.of(evidence, secondEvidence));
        when(configuration.confirmedRequirements(2L)).thenReturn(List.of(requirement));
        when(configuration.confirmedWeights(2L)).thenReturn(weights);
        when(governance.activeConfig()).thenReturn(new AlgorithmGovernanceService.AlgorithmConfig(1, 35));
        when(runs.insert(any(MatchRun.class))).thenReturn(1);
        when(runs.updateById(any(MatchRun.class))).thenReturn(1);
        when(results.insert(any(MatchRequirementResult.class))).thenReturn(1);
        when(links.insert(any(RequirementEvidenceLink.class))).thenReturn(1);
        when(inferenceQueue.resolveOrEnqueue(any(), any()))
                .thenReturn(RequirementInferenceQueueService.Resolution.notRequired());
        when(graphRelationService.findBest(any(), any())).thenReturn(Optional.empty());

        MatchingEngineV2 engine = new MatchingEngineV2(resumes, jobs, evidenceService, configuration, governance,
                runs, results, links, new ObjectMapper(), graphTasks, inferenceQueue, graphRelationService);
        return new Fixture(engine, resume, weights);
    }

    private static ResumeEvidence inferredJavaEvidence() {
        ResumeEvidence evidence = new ResumeEvidence();
        evidence.evidenceId = 11L;
        evidence.resumeId = 1L;
        evidence.evidenceType = "PROJECT";
        evidence.title = "Java订单系统";
        evidence.description = "独立完成Java订单模块并上线";
        evidence.sourceText = evidence.description;
        evidence.sourceStatus = "AI_INFERRED";
        evidence.aiConfidence = 0.9;
        evidence.verificationStatus = "UNVERIFIED";
        evidence.endDate = "至今";
        evidence.evidenceVersion = 1;
        evidence.modelVersion = "qwen-test";
        evidence.promptVersion = "resume-v2-test";
        evidence.structuredJson = """
                {"skills":["Java"],"useDepthTag":"LEAD_STANDARDIZED","responsibilityTag":"TECHNICAL_LEAD","outcomeTag":"PRODUCTION_VERIFIED"}
                """;
        return evidence;
    }

    private static ResumeEvidence certificateEvidence(String title) {
        ResumeEvidence evidence = new ResumeEvidence();
        evidence.evidenceId = 11L;
        evidence.resumeId = 1L;
        evidence.evidenceType = "CERTIFICATE";
        evidence.title = title;
        evidence.description = "持证信息在简历中明确列出";
        evidence.sourceText = title + "，2020-09";
        evidence.sourceStatus = "RESUME_EXPLICIT";
        evidence.aiConfidence = 1.0;
        evidence.verificationStatus = "UNVERIFIED";
        evidence.evidenceVersion = 1;
        evidence.modelVersion = "qwen-test";
        evidence.promptVersion = "resume-v2-test";
        evidence.structuredJson = "{}";
        return evidence;
    }

    private static ResumeEvidence educationEvidence() {
        ResumeEvidence evidence = new ResumeEvidence();
        evidence.evidenceId = 11L;
        evidence.resumeId = 1L;
        evidence.evidenceType = "EDUCATION";
        evidence.title = "本科教育经历";
        evidence.description = "成都信息工程大学，本科，软件工程专业";
        evidence.sourceText = evidence.description;
        evidence.sourceStatus = "RESUME_EXPLICIT";
        evidence.aiConfidence = 1.0;
        evidence.verificationStatus = "UNVERIFIED";
        evidence.evidenceVersion = 1;
        evidence.modelVersion = "qwen-test";
        evidence.promptVersion = "resume-v2-test";
        evidence.structuredJson = "{}";
        return evidence;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> firstRequirement(Map<String, Object> result) {
        return ((List<Map<String, Object>>) result.get("requirementResults")).get(0);
    }

    private static double number(Object value) {
        return ((Number) value).doubleValue();
    }

    private record Fixture(MatchingEngineV2 engine, Resume resume, JobWeightSnapshot weights) {}
}
