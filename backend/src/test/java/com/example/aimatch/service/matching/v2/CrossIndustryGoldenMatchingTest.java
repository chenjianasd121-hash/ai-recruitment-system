package com.example.aimatch.service.matching.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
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

class CrossIndustryGoldenMatchingTest {

    @Test
    void outcomeHeavyEvidenceScoresHigherInSalesThanTechnologyProfile() {
        ResumeEvidence evidence = workEvidence("区域客户经理",
                "负责企业客户开发，年度签约额1200万元，回款率98%",
                """
                        {"skills":["客户开发"],"useDepthTag":"MENTIONED",
                         "responsibilityTag":"PARTICIPATED","outcomeTag":"PRODUCTION_VERIFIED"}
                        """);
        JobRequirement requirement = requirement("SKILL", "客户开发");

        double sales = score(run("SALES", evidence, requirement));
        double technology = score(run("TECHNOLOGY", evidence, requirement));

        assertTrue(sales > technology + 15, "销售模板应明显提高量化成果的影响");
    }

    @Test
    void industryProfileSuggestionWinsOverGenericTechnologyWords() {
        Job sales = new Job();
        sales.jobName = "大客户销售经理";
        sales.department = "销售中心";
        sales.jobDescription = "负责客户开发、商务谈判和回款数据复盘";
        Job manufacturing = new Job();
        manufacturing.jobName = "数控工艺工程师";
        manufacturing.department = "生产技术部";
        manufacturing.jobDescription = "负责数控加工程序和设备改善";

        assertEquals("SALES", JobV2ConfigurationService.suggestedFormulaProfile(sales));
        assertEquals("MANUFACTURING", JobV2ConfigurationService.suggestedFormulaProfile(manufacturing));
    }

    @Test
    void targetedIndustryPracticeDoesNotDependOnFormulaProfileSelection() {
        JobRequirement requirement = requirement("PRACTICE", "大客户销售与回款实践");
        ResumeEvidence sales = workEvidence("大客户销售经理",
                "负责企业客户开发、商务谈判和回款，年度销售额1200万元", strongPracticeJson("客户开发"));
        ResumeEvidence finance = workEvidence("总账会计",
                "负责凭证审核、月末结账、财务报表和税务申报", strongPracticeJson("财务核算"));

        assertTrue(score(run("TECHNOLOGY", sales, requirement)) >= 80,
                "岗位要求中的销售语义应能识别销售工作证据");
        assertEquals(0.0, score(run("TECHNOLOGY", finance, requirement)), 0.01,
                "技术模板也不能把财务工作当成销售实践");
    }

    @Test
    void formalWorkPracticeProducesCorrectCrossIndustryGoldenRankings() {
        List<GoldenScenario> scenarios = List.of(
                new GoldenScenario("SALES", "大客户销售与回款实践", "大客户销售经理",
                        "负责华南企业客户开发、商务谈判和回款，年度销售额1200万元"),
                new GoldenScenario("FINANCE", "财务核算与税务申报实践", "总账会计",
                        "负责凭证审核、月末结账、财务报表和增值税申报，连续三年无重大差错"),
                new GoldenScenario("MANUFACTURING", "数控生产与工艺改善实践", "数控工艺工程师",
                        "负责CNC加工、生产工艺优化和设备改善，将产品不良率降低35%"),
                new GoldenScenario("HEALTHCARE", "临床护理实践", "临床护士",
                        "负责病区患者护理、用药核对和急诊配合，连续两年护理零差错")
        );
        ResumeEvidence unrelated = workEvidence("前端开发工程师",
                "负责Vue页面和组件库开发，优化前端构建速度", strongPracticeJson("Vue开发"));

        for (GoldenScenario scenario : scenarios) {
            JobRequirement requirement = requirement("PRACTICE", scenario.target());
            ResumeEvidence relevant = workEvidence(scenario.title(), scenario.description(),
                    strongPracticeJson(scenario.target()));

            Map<String, Object> relevantResult = run(scenario.profile(), relevant, requirement);
            Map<String, Object> unrelatedResult = run(scenario.profile(), unrelated, requirement);

            assertEquals("SATISFIED", firstRequirement(relevantResult).get("fitStatus"), scenario.profile());
            assertTrue(score(relevantResult) >= 90, scenario.profile() + "的强工作实践应获得高分");
            assertEquals("REVIEW", firstRequirement(unrelatedResult).get("fitStatus"), scenario.profile());
            assertEquals(0.0, score(unrelatedResult), 0.01, scenario.profile());
        }
    }

    private static String strongPracticeJson(String skill) {
        return """
                {"skills":["%s"],"projectCompletenessTag":"PRODUCTION_COMPLETE",
                 "responsibilityTag":"TECHNICAL_LEAD","complexityTag":"COMPLEX",
                 "outcomeTag":"PRODUCTION_VERIFIED"}
                """.formatted(skill);
    }

    private static Map<String, Object> run(String profile, ResumeEvidence evidence, JobRequirement requirement) {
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
        GraphSkillRelationService graph = mock(GraphSkillRelationService.class);

        Resume resume = new Resume();
        resume.id = 1L;
        resume.versionNo = 1;
        resume.parsedName = "黄金样本候选人";
        Job job = new Job();
        job.id = 2L;
        job.versionNo = 1;
        job.jobName = profile + "黄金岗位";
        JobWeightSnapshot weights = weights(profile, requirement.category);
        AlgorithmGovernanceService.AlgorithmConfig algorithm = new AlgorithmGovernanceService.AlgorithmConfig(1, 35);

        when(resumes.findById(1L)).thenReturn(Optional.of(resume));
        when(jobs.findById(2L)).thenReturn(Optional.of(job));
        when(evidenceService.latest(1L)).thenReturn(List.of(evidence));
        when(configuration.confirmedRequirements(2L)).thenReturn(List.of(requirement));
        when(configuration.confirmedWeights(2L)).thenReturn(weights);
        when(governance.activeConfig()).thenReturn(algorithm);
        when(governance.selectedProfileSnapshot(any(), any())).thenReturn(Map.of(
                "algorithmVersion", algorithm.algorithmVersion(), "profile", Map.of("code", profile)));
        when(runs.insert(any(MatchRun.class))).thenReturn(1);
        when(runs.updateById(any(MatchRun.class))).thenReturn(1);
        when(results.insert(any(MatchRequirementResult.class))).thenReturn(1);
        when(links.insert(any(RequirementEvidenceLink.class))).thenReturn(1);
        when(inferenceQueue.resolveOrEnqueue(any(), any()))
                .thenReturn(RequirementInferenceQueueService.Resolution.notRequired());
        when(graph.findBest(any(), any())).thenReturn(Optional.empty());

        return new MatchingEngineV2(resumes, jobs, evidenceService, configuration, governance, runs, results,
                links, new ObjectMapper(), graphTasks, inferenceQueue, graph).run(1L, 2L);
    }

    private static JobWeightSnapshot weights(String profile, String category) {
        JobWeightSnapshot row = new JobWeightSnapshot();
        row.id = 31L;
        row.jobId = 2L;
        row.versionNo = 1;
        row.skillWeight = "SKILL".equals(category) ? 100 : 0;
        row.projectWeight = "PRACTICE".equals(category) ? 100 : 0;
        row.experienceWeight = 0;
        row.educationWeight = 0;
        row.cityWeight = 0;
        row.qualificationWeight = 0;
        row.bonusCap = 0.0;
        row.formulaProfile = profile;
        row.candidateAudience = "UNRESTRICTED";
        row.audienceImportance = "HARD";
        row.status = "CONFIRMED";
        return row;
    }

    private static JobRequirement requirement(String category, String target) {
        JobRequirement row = new JobRequirement();
        row.requirementId = 21L;
        row.jobId = 2L;
        row.requirementText = target;
        row.category = category;
        row.importance = "NORMAL";
        row.localWeight = 100;
        row.threshold = 60.0;
        row.canonicalTarget = target;
        row.allowRelatedSkill = 1;
        row.allowAiInference = 0;
        row.enterpriseConfirmed = 1;
        row.requirementVersion = 1;
        row.modelVersion = "golden-test";
        row.promptVersion = "golden-test";
        return row;
    }

    private static ResumeEvidence workEvidence(String title, String description, String structuredJson) {
        ResumeEvidence row = new ResumeEvidence();
        row.evidenceId = 11L;
        row.resumeId = 1L;
        row.evidenceType = "WORK";
        row.title = title;
        row.description = description;
        row.sourceText = description;
        row.startDate = "2023-01";
        row.endDate = "至今";
        row.sourceStatus = "RESUME_EXPLICIT";
        row.aiConfidence = 0.95;
        row.verificationStatus = "UNVERIFIED";
        row.structuredJson = structuredJson;
        row.evidenceVersion = 1;
        row.modelVersion = "golden-test";
        row.promptVersion = "golden-test";
        return row;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> firstRequirement(Map<String, Object> result) {
        return ((List<Map<String, Object>>) result.get("requirementResults")).get(0);
    }

    private static double score(Map<String, Object> result) {
        return ((Number) firstRequirement(result).get("fitScore")).doubleValue();
    }

    private record GoldenScenario(String profile, String target, String title, String description) {}
}
