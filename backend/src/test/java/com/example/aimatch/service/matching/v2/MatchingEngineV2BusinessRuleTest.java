package com.example.aimatch.service.matching.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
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
import com.example.aimatch.service.match.SkillNormalizer;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;

class MatchingEngineV2BusinessRuleTest {

    @Test
    void structuredProjectSkillReportsTheActualMatchedField() {
        ResumeEvidence evidence = evidence("PROJECT", "智能人岗匹配平台前端开发", "2025-01", "至今", """
                {"skills":["Vue 3","TypeScript","Element Plus"],
                 "useDepthTag":"INDEPENDENT_OPTIMIZED","responsibilityTag":"INDEPENDENT_MODULE"}
                """);
        evidence.description = "负责岗位推荐页面、匹配推理弹窗和状态管理开发";
        evidence.sourceText = evidence.description;
        JobRequirement requirement = requirement("SKILL", "NORMAL", 60, "Vue 3", "{}");
        requirement.requirementText = "具备 Vue 3 开发能力，能独立开发中等复杂度业务页面与组件";

        Map<String, Object> result = engine(resume(), job(), evidence, requirement, weights(100, 0)).run(1L, 2L);
        Map<String, Object> requirementResult = firstRequirement(result);
        Map<String, Object> matchedEvidence = firstEvidence(requirementResult);

        assertEquals("SATISFIED", requirementResult.get("fitStatus"));
        assertEquals("Vue 3", requirementResult.get("canonicalTarget"));
        assertEquals("STRUCTURED_SKILLS", matchedEvidence.get("matchField"));
        assertEquals("Vue 3", matchedEvidence.get("matchedSkill"));
        assertEquals("项目技术栈字段命中", matchedEvidence.get("matchFieldLabel"));
        assertFalse(String.valueOf(matchedEvidence.get("sourceText")).contains("Vue 3"));
        assertTrue(((List<?>) matchedEvidence.get("structuredSkills")).contains("Vue 3"));
        assertEquals(100.0, number(requirementResult.get("effectiveWeight")), 0.01);
        assertEquals(number(requirementResult.get("fitScore")), number(requirementResult.get("contribution")), 0.01);
    }

    @Test
    void hardExperienceRequiresTheFullRequestedDuration() {
        Resume resume = resume();
        resume.workYears = 1;
        Job job = job();
        job.workYearsRequirement = 3;
        ResumeEvidence evidence = evidence("WORK", "初级后端工程师", "2025-07", "至今", "{}");
        JobRequirement requirement = requirement("EXPERIENCE", "HARD", 36, "后端工作经验", "{\"requiredMonths\":36}");

        Map<String, Object> result = engine(resume, job, evidence, requirement, weights(0, 0)).run(1L, 2L);

        assertEquals("FAIL", result.get("eligibilityStatus"));
        assertEquals("FAIL", firstRequirement(result).get("fitStatus"));
        assertTrue(number(firstRequirement(result).get("fitScore")) < 100);
    }

    @Test
    void hardEducationRequiresTheRequestedLevel() {
        Resume resume = resume();
        resume.educationLevel = "大专";
        ResumeEvidence evidence = evidence("EDUCATION", "大专教育", "2022-09", "2025-06", "{}");
        JobRequirement requirement = requirement("EDUCATION", "HARD", 60, "本科", "{}");

        Map<String, Object> result = engine(resume, job(), evidence, requirement, weights(0, 0)).run(1L, 2L);

        assertEquals("FAIL", result.get("eligibilityStatus"));
        assertEquals("FAIL", firstRequirement(result).get("fitStatus"));
        assertEquals(70.0, number(firstRequirement(result).get("fitScore")), 0.01);
    }

    @Test
    void englishEducationTargetIsNormalizedForHardGate() {
        Resume resume = resume();
        resume.educationLevel = "大专";
        ResumeEvidence evidence = evidence("EDUCATION", "软件技术专业", "2024-09", "2027-06", "{}");
        JobRequirement requirement = requirement("EDUCATION", "HARD", 100, "College Degree or Above", "{}");
        requirement.requirementText = "大专及以上学历";

        Map<String, Object> result = engine(resume, job(), evidence, requirement, weights(0, 0)).run(1L, 2L);

        assertEquals("PASS", result.get("eligibilityStatus"));
        assertEquals("PASS", firstRequirement(result).get("fitStatus"));
    }

    @Test
    void relatedComputerMajorPassesHardMajorRequirement() {
        Resume resume = resume();
        resume.educationLevel = "大专";
        resume.major = "软件技术专业";
        ResumeEvidence evidence = evidence("EDUCATION", "软件技术专业", "2024-09", "2027-06", "{}");
        JobRequirement requirement = requirement("EDUCATION", "HARD", 100, "Computer Science Related Major", "{}");
        requirement.requirementText = "计算机、软件技术、软件工程等相关专业";

        Map<String, Object> result = engine(resume, job(), evidence, requirement, weights(0, 0)).run(1L, 2L);

        assertEquals("PASS", result.get("eligibilityStatus"));
        assertEquals("PASS", firstRequirement(result).get("fitStatus"));
    }

    @Test
    void genericProductionProjectRequirementUsesProjectContext() {
        ResumeEvidence evidence = evidence("PROJECT", "订单平台重构", "2024-01", "至今", """
                {"skills":["Java","Spring Boot"],"useDepthTag":"LEAD_STANDARDIZED",
                 "responsibilityTag":"TECHNICAL_LEAD","outcomeTag":"PRODUCTION_VERIFIED"}
                """);
        evidence.description = "主导后端微服务建设并在生产环境上线";
        evidence.sourceText = evidence.description;
        JobRequirement requirement = requirement("PRACTICE", "NORMAL", 60, "生产环境后端项目", "{}");

        Map<String, Object> result = engine(resume(), job(), evidence, requirement, weights(0, 100)).run(1L, 2L);

        assertEquals("PASS", result.get("eligibilityStatus"));
        assertEquals("SATISFIED", firstRequirement(result).get("fitStatus"));
        assertEquals(92.8, number(firstRequirement(result).get("fitScore")), 0.01);
        assertTrue(number(firstRequirement(result).get("fitScore")) > 85);
    }

    @Test
    void enterpriseAssetAndWorkOrderProjectMatchesBusinessSystemPractice() {
        ResumeEvidence evidence = evidence("PROJECT", "企业资产与工单管理平台", "2023-03", "至今", """
                {"skills":["Java","Spring Boot","MySQL","JWT"],
                 "projectCompletenessTag":"PRODUCTION_COMPLETE",
                 "responsibilityTag":"TECHNICAL_LEAD","complexityTag":"STANDARD",
                 "outcomeTag":"QUANTIFIED"}
                """);
        evidence.description = "负责资产台账、领用归还、维修工单和角色权限模块，服务已投入企业使用";
        evidence.sourceText = evidence.description;
        JobRequirement requirement = requirement("PRACTICE", "CORE", 60, "Java 企业管理系统", "{}");
        requirement.requirementText = "具备企业管理、资产或工单平台的完整Java项目实践";

        Map<String, Object> result = engine(resume(), job(), evidence, requirement, weights(0, 100)).run(1L, 2L);

        assertEquals("SATISFIED", firstRequirement(result).get("fitStatus"));
        assertTrue(number(firstRequirement(result).get("fitScore")) >= 80);
    }

    @Test
    void ragPracticeUsesCanonicalTargetAndProjectEvidence() {
        ResumeEvidence evidence = evidence("PROJECT", "企业制度知识库问答系统", "2024-09", "2026-05", """
                {"skills":["Python","RAG","LangChain","Milvus","FastAPI"],
                 "projectCompletenessTag":"RUNNABLE_COMPLETE",
                 "responsibilityTag":"TECHNICAL_LEAD","complexityTag":"COMPLEX",
                 "outcomeTag":"QUANTIFIED"}
                """);
        evidence.description = "完成文档分块、向量化、混合检索、重排与引用展示，构建120条评测集，可用率由72%提升至86%";
        evidence.sourceText = evidence.description;
        JobRequirement requirement = requirement("PRACTICE", "NORMAL", 85, "有完整RAG知识库项目经验", "{}");
        requirement.canonicalTarget = "RAG";
        requirement.allowAiInference = 0;

        Map<String, Object> result = engine(resume(), job(), evidence, requirement, weights(0, 100)).run(1L, 2L);

        assertEquals("SATISFIED", firstRequirement(result).get("fitStatus"));
        assertTrue(number(firstRequirement(result).get("fitScore")) >= 80);
    }

    @Test
    void unrelatedFrontendProjectDoesNotSatisfyRagPractice() {
        ResumeEvidence evidence = evidence("PROJECT", "企业管理后台", "2024-09", "2026-05", """
                {"skills":["Vue","TypeScript","Element Plus"],
                 "projectCompletenessTag":"PRODUCTION_COMPLETE",
                 "responsibilityTag":"TECHNICAL_LEAD","complexityTag":"COMPLEX",
                 "outcomeTag":"PRODUCTION_VERIFIED"}
                """);
        evidence.description = "负责页面组件、权限路由和前端性能优化并完成上线";
        evidence.sourceText = evidence.description;
        JobRequirement requirement = requirement("PRACTICE", "NORMAL", 85, "有完整RAG知识库项目经验", "{}");
        requirement.canonicalTarget = "RAG";
        requirement.allowAiInference = 0;

        Map<String, Object> result = engine(resume(), job(), evidence, requirement, weights(0, 100)).run(1L, 2L);

        assertEquals("REVIEW", firstRequirement(result).get("fitStatus"));
        assertEquals(0.0, number(firstRequirement(result).get("fitScore")), 0.01);
    }

    @Test
    void additionalProjectsDoNotStackByDefault() {
        ResumeEvidence first = evidence("PROJECT", "生产订单平台", "2024-01", "至今", """
                {"skills":["Java"],"projectCompletenessTag":"PRODUCTION_COMPLETE",
                 "responsibilityTag":"TECHNICAL_LEAD","complexityTag":"HIGH_COMPLEXITY",
                 "outcomeTag":"PRODUCTION_VERIFIED"}
                """);
        first.description = "主导后端系统并在生产环境上线";
        first.sourceText = first.description;
        ResumeEvidence second = evidence("PROJECT", "生产支付平台", "2023-01", "2024-12", first.structuredJson);
        second.evidenceId = 12L;
        second.description = "主导后端系统并在生产环境上线";
        second.sourceText = second.description;
        JobRequirement requirement = requirement("PRACTICE", "NORMAL", 60, "生产环境后端项目", "{}");

        Map<String, Object> single = engine(resume(), job(), first, requirement, weights(0, 100)).run(1L, 2L);
        Map<String, Object> combined = fixture(resume(), job(), List.of(first, second), requirement,
                weights(0, 100)).engine().run(1L, 2L);

        assertEquals(number(firstRequirement(single).get("fitScore")),
                number(firstRequirement(combined).get("fitScore")), 0.01);
    }

    @Test
    void coreGapCreatesASeparateRecommendationTierWithoutHardFailure() {
        ResumeEvidence evidence = evidence("SKILL_CLAIM", "Java", "", "", """
                {"skills":["Java"],"useDepthTag":"MENTIONED"}
                """);
        JobRequirement requirement = requirement("SKILL", "CORE", 80, "Java", "{}");

        Map<String, Object> result = engine(resume(), job(), evidence, requirement, weights(100, 0)).run(1L, 2L);

        assertEquals("PASS", result.get("eligibilityStatus"));
        assertEquals("CORE_GAP", result.get("recommendationTier"));
        assertEquals(1, result.get("coreGapCount"));
        assertEquals("PARTIAL", firstRequirement(result).get("fitStatus"));
    }

    @Test
    void completedRunPersistsFormulaSnapshotAndRecommendationTier() {
        ResumeEvidence evidence = evidence("SKILL_CLAIM", "Java", "", "", """
                {"skills":["Java"],"useDepthTag":"INDEPENDENT_OPTIMIZED"}
                """);
        JobRequirement requirement = requirement("SKILL", "NORMAL", 60, "Java", "{}");
        EngineFixture fixture = fixture(resume(), job(), List.of(evidence), requirement, weights(100, 0));

        fixture.engine().run(1L, 2L);

        ArgumentCaptor<MatchRun> captor = ArgumentCaptor.forClass(MatchRun.class);
        verify(fixture.runs()).updateById(captor.capture());
        MatchRun run = captor.getValue();
        assertEquals("V2_FORMULA_4", run.engineVersion);
        assertEquals("v2.3.1", run.algorithmVersion);
        assertEquals("ELIGIBLE", run.recommendationTier);
        assertTrue(run.algorithmSnapshotJson.contains("TECHNOLOGY"));
    }

    @Test
    void graduateHardPolicyRejectsCandidateAboveMaximumFormalExperience() {
        Resume resume = resume();
        resume.workYears = 3;
        ResumeEvidence evidence = evidence("WORK", "Java工程师", "2023-01", "至今", """
                {"skills":["Java"],"useDepthTag":"INDEPENDENT_OPTIMIZED"}
                """);
        JobRequirement requirement = requirement("SKILL", "NORMAL", 60, "Java", "{}");
        JobWeightSnapshot weights = weights(100, 0);
        weights.candidateAudience = "GRADUATE";
        weights.audienceImportance = "HARD";
        weights.maxFormalWorkMonths = 12;

        Map<String, Object> result = engine(resume, job(), evidence, requirement, weights).run(1L, 2L);

        assertEquals("FAIL", result.get("eligibilityStatus"));
        assertEquals("HARD_FAIL", result.get("recommendationTier"));
        assertEquals("FAIL", result.get("audienceStatus"));
    }

    @Test
    void missingGraduationYearRequiresReviewForGraduateHardPolicy() {
        ResumeEvidence evidence = evidence("SKILL_CLAIM", "Java", "", "", """
                {"skills":["Java"],"useDepthTag":"INDEPENDENT_OPTIMIZED"}
                """);
        JobRequirement requirement = requirement("SKILL", "NORMAL", 60, "Java", "{}");
        JobWeightSnapshot weights = weights(100, 0);
        weights.candidateAudience = "GRADUATE";
        weights.audienceImportance = "HARD";
        weights.graduationYearFrom = 2025;
        weights.graduationYearTo = 2027;

        Map<String, Object> result = engine(resume(), job(), evidence, requirement, weights).run(1L, 2L);

        assertEquals("REVIEW", result.get("eligibilityStatus"));
        assertEquals("HARD_REVIEW", result.get("recommendationTier"));
        assertEquals("REVIEW", result.get("audienceStatus"));
    }

    @Test
    void practiceDomainTargetDoesNotNeedToRepeatProjectKeyword() {
        ResumeEvidence evidence = evidence("PROJECT", "核心交易平台", "2021-01", "至今", """
                {"skills":["Java","Spring Boot"],"useDepthTag":"LEAD_STANDARDIZED",
                 "responsibilityTag":"TECHNICAL_LEAD","outcomeTag":"PRODUCTION_VERIFIED"}
                """);
        evidence.description = "担任技术负责人，完成系统设计和稳定性治理";
        evidence.sourceText = evidence.description;
        JobRequirement requirement = requirement("PRACTICE", "NORMAL", 60, "后端系统", "{}");

        Map<String, Object> result = engine(resume(), job(), evidence, requirement, weights(0, 100)).run(1L, 2L);

        assertEquals("SATISFIED", firstRequirement(result).get("fitStatus"));
        assertTrue(number(firstRequirement(result).get("fitScore")) > 0, result.toString());
        assertFalse(((List<?>) firstRequirement(result).get("evidences")).isEmpty());
    }

    @Test
    void qualityPracticeTargetUsesTestingSignalsFromProjectEvidence() {
        ResumeEvidence evidence = evidence("PROJECT", "持续质量平台", "2022-01", "至今", """
                {"skills":["Python","Selenium","Pytest"],"useDepthTag":"INDEPENDENT_STANDARDIZED",
                 "responsibilityTag":"CORE_CONTRIBUTOR","outcomeTag":"MEASURABLE_RESULT"}
                """);
        evidence.description = "担任质量负责人，将回归周期缩短60%";
        evidence.sourceText = evidence.description;
        JobRequirement requirement = requirement("PRACTICE", "NORMAL", 60, "自动化测试", "{}");

        Map<String, Object> result = engine(resume(), job(), evidence, requirement, weights(0, 100)).run(1L, 2L);

        assertEquals("SATISFIED", firstRequirement(result).get("fitStatus"));
        assertTrue(number(firstRequirement(result).get("fitScore")) > 0, result.toString());
    }

    @Test
    void practiceDomainDoesNotMatchAnUnrelatedProject() {
        ResumeEvidence evidence = evidence("PROJECT", "订单服务", "2022-01", "至今", """
                {"skills":["Java","Spring Boot"],"responsibilityTag":"CORE_CONTRIBUTOR"}
                """);
        evidence.description = "负责后端接口和数据库设计";
        evidence.sourceText = evidence.description;
        JobRequirement requirement = requirement("PRACTICE", "NORMAL", 60, "自动化测试", "{}");
        requirement.allowAiInference = 0;

        Map<String, Object> result = engine(resume(), job(), evidence, requirement, weights(0, 100)).run(1L, 2L);

        assertEquals("REVIEW", firstRequirement(result).get("fitStatus"));
        assertEquals(0.0, number(firstRequirement(result).get("fitScore")), 0.01);
    }

    @Test
    void commuteCircleForHardCityRequiresReviewInsteadOfPassing() {
        Resume resume = resume();
        resume.currentCity = "佛山";
        Job job = job();
        job.city = "广州";
        ResumeEvidence evidence = evidence("IDENTITY", "测试候选人", "", "", "{}");
        JobRequirement requirement = requirement("CITY", "HARD", 60, "广州", "{}");

        Map<String, Object> result = engine(resume, job, evidence, requirement, weights(0, 0)).run(1L, 2L);

        assertEquals("REVIEW", result.get("eligibilityStatus"));
        assertEquals("REVIEW", firstRequirement(result).get("fitStatus"));
        assertEquals(70.0, number(firstRequirement(result).get("fitScore")), 0.01);
    }

    @Test
    void multiCityEnglishTargetMatchesCandidateCurrentCity() {
        Resume resume = resume();
        resume.currentCity = "广东佛山";
        JobRequirement requirement = requirement("CITY", "HARD", 100, "Guangzhou/Foshan/Shenzhen", "{}");

        Map<String, Object> result = engine(resume, job(), evidence("IDENTITY", "测试候选人", "", "", "{}"),
                requirement, weights(0, 0)).run(1L, 2L);

        assertEquals("PASS", result.get("eligibilityStatus"));
        assertEquals("PASS", firstRequirement(result).get("fitStatus"));
        assertEquals(90.0, number(firstRequirement(result).get("fitScore")), 0.01);
        List<?> cityEvidences = (List<?>) firstRequirement(result).get("evidences");
        assertFalse(cityEvidences.isEmpty());
        Map<?, ?> cityEvidence = (Map<?, ?>) cityEvidences.get(0);
        assertEquals("PROFILE_CITY", cityEvidence.get("evidenceType"));
        assertEquals("当前城市：广东佛山", cityEvidence.get("title"));
        assertEquals("简历结构化城市字段", cityEvidence.get("matchFieldLabel"));
    }

    @Test
    void englishTechnologyTargetUsesKnownSkillAlias() {
        ResumeEvidence evidence = evidence("SKILL_CLAIM", "Java", "", "", "{\"skills\":[\"Java\"]}");
        JobRequirement requirement = requirement("SKILL", "CORE", 70, "Java Programming", "{}");
        requirement.allowRelatedSkill = 0;

        Map<String, Object> result = engine(resume(), job(), evidence, requirement, weights(100, 0)).run(1L, 2L);

        assertTrue(number(firstRequirement(result).get("fitScore")) > 0);
    }

    @Test
    void projectExperienceRequirementUsesProjectEvidenceInsteadOfWorkDuration() {
        ResumeEvidence evidence = evidence("PROJECT", "后台管理系统", "", "", """
                {"skills":["JWT","Docker"],"projectCompletenessTag":"PRODUCTION_COMPLETE",
                 "responsibilityTag":"INDEPENDENT_OWNER","outcomeTag":"PRODUCTION_VERIFIED"}
                """);
        evidence.description = "独立完成后台管理系统的JWT认证和Docker部署";
        evidence.sourceText = evidence.description;
        JobRequirement requirement = requirement("EXPERIENCE", "BONUS", 50, "Backend Management System Project", "{}");
        requirement.requirementText = "有完整后台管理系统等项目经验";
        requirement.requiredEvidenceType = "Portfolio/GitHub";

        Map<String, Object> result = engine(resume(), job(), evidence, requirement, weights(0, 0)).run(1L, 2L);

        assertTrue(number(firstRequirement(result).get("fitScore")) > 0, result.toString());
    }

    @Test
    void matchedBonusRequirementAddsScoreWithinConfiguredCap() {
        ResumeEvidence evidence = evidence("SKILL_CLAIM", "Java", "", "", """
                {"skills":["Java"],"useDepthTag":"INDEPENDENT_OPTIMIZED"}
                """);
        JobRequirement requirement = requirement("SKILL", "BONUS", 40, "Java", "{}");
        JobWeightSnapshot weights = weights(0, 0);
        weights.bonusCap = 5.0;

        Map<String, Object> result = engine(resume(), job(), evidence, requirement, weights).run(1L, 2L);

        double fitScore = number(firstRequirement(result).get("fitScore"));
        double expectedBonus = Math.round(fitScore * 5 / 100.0 * 10) / 10.0;
        assertTrue(fitScore > 0, result.toString());
        assertEquals(expectedBonus, number(result.get("bonus")), 0.01);
        assertEquals(expectedBonus, number(result.get("finalScore")), 0.01);
        assertEquals(5.0, number(firstRequirement(result).get("effectiveWeight")), 0.01);
        assertEquals(expectedBonus, number(firstRequirement(result).get("contribution")), 0.01);
        assertEquals(false, result.get("requiresReview"));
    }

    @Test
    void normalRequirementWithoutEvidenceIsReviewAndContributesZero() {
        ResumeEvidence evidence = evidence("IDENTITY", "测试候选人", "", "", "{}");
        JobRequirement requirement = requirement("SKILL", "NORMAL", 60, "不存在的岗位技能", "{}");
        requirement.allowAiInference = 0;

        Map<String, Object> result = engine(resume(), job(), evidence, requirement, weights(100, 0)).run(1L, 2L);

        assertEquals("PASS", result.get("eligibilityStatus"));
        assertEquals("REVIEW", firstRequirement(result).get("fitStatus"));
        assertEquals(0.0, number(firstRequirement(result).get("fitScore")), 0.01);
        assertEquals(0.0, number(result.get("finalScore")), 0.01);
    }

    @Test
    void exactExplicitQualificationReceivesFullScore() {
        ResumeEvidence evidence = evidence("ASSESSMENT", "云原生能力认证", "", "", """
                {"qualificationLevelTag":"NATIONAL"}
                """);
        evidence.verificationStatus = "VERIFIED";
        evidence.sourceStatus = "ASSESSMENT_VERIFIED";
        JobRequirement requirement = requirement("QUALIFICATION", "NORMAL", 60, "云原生能力认证", "{}");

        Map<String, Object> result = engine(resume(), job(), evidence, requirement, qualificationWeights()).run(1L, 2L);

        assertEquals("SATISFIED", firstRequirement(result).get("fitStatus"));
        assertEquals(100.0, number(firstRequirement(result).get("fitScore")), 0.01);
    }

    @Test
    void duplicateSourceTextDoesNotStackQualificationScore() {
        ResumeEvidence first = evidence("ASSESSMENT", "云原生能力认证", "", "", """
                {"qualificationLevelTag":"NATIONAL"}
                """);
        first.verificationStatus = "VERIFIED";
        first.sourceStatus = "ASSESSMENT_VERIFIED";
        ResumeEvidence second = evidence("ASSESSMENT", "云原生能力认证副本", "", "", first.structuredJson);
        second.evidenceId = 12L;
        second.sourceText = first.sourceText;
        second.verificationStatus = first.verificationStatus;
        second.sourceStatus = first.sourceStatus;
        JobRequirement requirement = requirement("QUALIFICATION", "NORMAL", 60, "云原生能力认证", "{}");

        Map<String, Object> result = fixture(resume(), job(), List.of(first, second), requirement,
                qualificationWeights()).engine().run(1L, 2L);

        assertEquals(100.0, number(firstRequirement(result).get("fitScore")), 0.01);
        assertEquals(1, ((List<?>) firstRequirement(result).get("evidences")).size());
    }

    @Test
    void graphRelationPreventsAiInferenceFallback() {
        ResumeEvidence evidence = evidence("SKILL_CLAIM", "候选技能", "", "", """
                {"skills":["候选技能"]}
                """);
        JobRequirement requirement = requirement("SKILL", "NORMAL", 5, "目标技能", "{}");
        EngineFixture fixture = fixture(resume(), job(), List.of(evidence), requirement, weights(100, 0));
        when(fixture.graph().findBest(any(), any()))
                .thenReturn(Optional.of(new GraphSkillRelationService.GraphRelation(
                        SkillNormalizer.normalizeKey("候选技能"), "GRAPH_TRANSFERABLE", 0.5)));

        Map<String, Object> result = fixture.engine().run(1L, 2L);

        assertEquals("GRAPH_TRANSFERABLE", firstEvidence(firstRequirement(result)).get("relationType"));
        verify(fixture.inferenceQueue(), never()).resolveOrEnqueue(any(), any());
    }

    @Test
    void cacheSupportsRedisAsRelatedEvidenceWithoutWeakEvidenceStacking() {
        ResumeEvidence first = evidence("SKILL_CLAIM", "缓存", "", "", """
                {"skills":["缓存"]}
                """);
        first.sourceText = "使用本地缓存降低数据库压力";
        ResumeEvidence second = evidence("PROJECT", "热点数据治理", "", "", """
                {"skills":["缓存"]}
                """);
        second.evidenceId = 12L;
        second.sourceText = "通过热点缓存改善接口响应时间";
        JobRequirement requirement = requirement("SKILL", "NORMAL", 60, "Redis", "{}");

        Map<String, Object> single = engine(resume(), job(), first, requirement, weights(100, 0)).run(1L, 2L);
        Map<String, Object> secondSingle = engine(resume(), job(), second, requirement, weights(100, 0)).run(1L, 2L);
        Map<String, Object> combined = fixture(resume(), job(), List.of(first, second), requirement,
                weights(100, 0)).engine().run(1L, 2L);

        assertEquals(SkillNormalizer.MatchType.RELATED, V2SkillRelationPolicy.relation("Redis", "缓存").type());
        assertEquals("RELATED", firstEvidence(firstRequirement(combined)).get("relationType"));
        assertEquals(Math.max(number(firstRequirement(single).get("fitScore")),
                        number(firstRequirement(secondSingle).get("fitScore"))),
                number(firstRequirement(combined).get("fitScore")), 0.01);
        assertTrue(number(firstRequirement(combined).get("fitScore")) <= 40);
    }

    @Test
    void technologySkillRelationsAreDirectional() {
        FormulaProfile profile = AlgorithmGovernanceService.defaultProfiles().get("TECHNOLOGY");

        assertEquals(0.4, V2SkillRelationPolicy.relation("Redis", "缓存", profile).score(), 0.001);
        assertEquals(1.0, V2SkillRelationPolicy.relation("缓存", "Redis", profile).score(), 0.001);
    }

    @Test
    void javaAloneDoesNotSupportRedisRequirement() {
        ResumeEvidence evidence = evidence("SKILL_CLAIM", "Java", "", "", """
                {"skills":["Java","Spring Boot"]}
                """);
        JobRequirement requirement = requirement("SKILL", "NORMAL", 60, "Redis", "{}");
        requirement.allowAiInference = 0;

        Map<String, Object> result = engine(resume(), job(), evidence, requirement, weights(100, 0)).run(1L, 2L);

        assertEquals(SkillNormalizer.MatchType.NONE, V2SkillRelationPolicy.relation("Redis", "Java").type());
        assertEquals("REVIEW", firstRequirement(result).get("fitStatus"));
        assertEquals(0.0, number(firstRequirement(result).get("fitScore")), 0.01);
    }

    @Test
    void generatedGraphRelationsMustStillMatchTheCurrentDictionary() {
        assertFalse(GraphSkillRelationService.generatedRelationAllowed(
                "Redis", "java", "GRAPH_TRANSFERABLE", "V2_GRAPH_1"));
        assertTrue(GraphSkillRelationService.generatedRelationAllowed(
                "Redis", "缓存", "GRAPH_TRANSFERABLE", "V2_GRAPH_1"));
        assertTrue(GraphSkillRelationService.generatedRelationAllowed(
                "Redis", "缓存", "GRAPH_TRANSFERABLE", GraphProjectionV2Service.GRAPH_VERSION));
        assertTrue(GraphSkillRelationService.generatedRelationAllowed(
                "目标技能", "候选技能", "GRAPH_TRANSFERABLE", ""));
    }

    private static MatchingEngineV2 engine(Resume resume, Job job, ResumeEvidence evidence,
                                           JobRequirement requirement, JobWeightSnapshot weights) {
        return fixture(resume, job, List.of(evidence), requirement, weights).engine();
    }

    private static EngineFixture fixture(Resume resume, Job job, List<ResumeEvidence> evidenceRows,
                                         JobRequirement requirement, JobWeightSnapshot weights) {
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

        when(resumes.findById(1L)).thenReturn(Optional.of(resume));
        when(jobs.findById(2L)).thenReturn(Optional.of(job));
        when(evidenceService.latest(1L)).thenReturn(evidenceRows);
        when(configuration.confirmedRequirements(2L)).thenReturn(List.of(requirement));
        when(configuration.confirmedWeights(2L)).thenReturn(weights);
        AlgorithmGovernanceService.AlgorithmConfig algorithm = new AlgorithmGovernanceService.AlgorithmConfig(1, 35);
        when(governance.activeConfig()).thenReturn(algorithm);
        when(governance.selectedProfileSnapshot(any(), any())).thenReturn(Map.of(
                "algorithmVersion", algorithm.algorithmVersion(), "profile", Map.of("code", "TECHNOLOGY")));
        when(runs.insert(any(MatchRun.class))).thenReturn(1);
        when(runs.updateById(any(MatchRun.class))).thenReturn(1);
        when(results.insert(any(MatchRequirementResult.class))).thenReturn(1);
        when(links.insert(any(RequirementEvidenceLink.class))).thenReturn(1);
        when(inferenceQueue.resolveOrEnqueue(any(), any()))
                .thenReturn(RequirementInferenceQueueService.Resolution.notRequired());
        when(graphRelationService.findBest(any(), any())).thenReturn(Optional.empty());

        MatchingEngineV2 engine = new MatchingEngineV2(resumes, jobs, evidenceService, configuration, governance,
                runs, results, links, new ObjectMapper(), graphTasks, inferenceQueue, graphRelationService);
        return new EngineFixture(engine, inferenceQueue, graphRelationService, runs);
    }

    private static Resume resume() {
        Resume resume = new Resume();
        resume.id = 1L;
        resume.versionNo = 1;
        resume.parsedName = "测试候选人";
        return resume;
    }

    private static Job job() {
        Job job = new Job();
        job.id = 2L;
        job.versionNo = 1;
        job.jobName = "测试岗位";
        return job;
    }

    private static ResumeEvidence evidence(String type, String title, String startDate, String endDate,
                                            String structuredJson) {
        ResumeEvidence evidence = new ResumeEvidence();
        evidence.evidenceId = 11L;
        evidence.resumeId = 1L;
        evidence.evidenceType = type;
        evidence.title = title;
        evidence.description = title;
        evidence.sourceText = title;
        evidence.startDate = startDate;
        evidence.endDate = endDate;
        evidence.sourceStatus = "RESUME_EXPLICIT";
        evidence.aiConfidence = 1.0;
        evidence.verificationStatus = "UNVERIFIED";
        evidence.structuredJson = structuredJson;
        evidence.evidenceVersion = 1;
        evidence.modelVersion = "test";
        evidence.promptVersion = "test";
        return evidence;
    }

    private static JobRequirement requirement(String category, String importance, double threshold,
                                              String target, String structuredJson) {
        JobRequirement requirement = new JobRequirement();
        requirement.requirementId = 21L;
        requirement.jobId = 2L;
        requirement.requirementText = target;
        requirement.category = category;
        requirement.importance = importance;
        requirement.localWeight = 100;
        requirement.threshold = threshold;
        requirement.canonicalTarget = target;
        requirement.allowRelatedSkill = 1;
        requirement.allowAiInference = 1;
        requirement.enterpriseConfirmed = 1;
        requirement.requirementVersion = 1;
        requirement.structuredJson = structuredJson;
        requirement.modelVersion = "test";
        requirement.promptVersion = "test";
        return requirement;
    }

    private static JobWeightSnapshot weights(int skillWeight, int projectWeight) {
        JobWeightSnapshot weights = new JobWeightSnapshot();
        weights.id = 31L;
        weights.jobId = 2L;
        weights.versionNo = 1;
        weights.skillWeight = skillWeight;
        weights.projectWeight = projectWeight;
        weights.experienceWeight = 0;
        weights.educationWeight = 0;
        weights.cityWeight = 0;
        weights.qualificationWeight = 0;
        weights.bonusCap = 0.0;
        weights.formulaProfile = "TECHNOLOGY";
        weights.candidateAudience = "UNRESTRICTED";
        weights.audienceImportance = "HARD";
        weights.status = "CONFIRMED";
        return weights;
    }

    private static JobWeightSnapshot qualificationWeights() {
        JobWeightSnapshot weights = weights(0, 0);
        weights.qualificationWeight = 100;
        return weights;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> firstRequirement(Map<String, Object> result) {
        return ((List<Map<String, Object>>) result.get("requirementResults")).get(0);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> firstEvidence(Map<String, Object> requirement) {
        return ((List<Map<String, Object>>) requirement.get("evidences")).get(0);
    }

    private static double number(Object value) {
        return ((Number) value).doubleValue();
    }

    private record EngineFixture(MatchingEngineV2 engine, RequirementInferenceQueueService inferenceQueue,
                                 GraphSkillRelationService graph, MatchRunMapper runs) {
    }
}
