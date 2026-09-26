package com.example.aimatch.service;

import com.example.aimatch.pojo.entity.Job;
import com.example.aimatch.pojo.entity.Resume;
import com.example.aimatch.service.match.SkillNormalizer;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class MatchReasoningService {
    private static final List<String> DIMENSION_KEYS = List.of("skill", "project", "education", "experience", "city", "certificate");
    private static final Map<String, String> DIMENSION_LABELS = Map.of(
            "skill", "技能匹配",
            "project", "项目经验",
            "education", "学历背景",
            "experience", "工作年限",
            "city", "城市匹配",
            "certificate", "证书资质"
    );

    private final ObjectMapper mapper;

    public MatchReasoningService(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public Map<String, Object> build(Map<String, Object> record, Resume resume, Job job) {
        Map<String, Object> graphMatch = map(record.get("graphMatch"));
        boolean graphEnabled = Boolean.TRUE.equals(graphMatch.get("enabled"));
        double ruleBlend = graphEnabled ? 0.85 : 1.0;
        double graphBlend = graphEnabled ? 0.15 : 0.0;
        double finalScore = number(record.get("matchScore"));
        double ruleScore = number(record.get("ruleScore"));
        double graphScore = number(record.get("graphScore"));
        Map<String, Object> dimensionScores = map(record.get("dimensionScores"));

        List<Map<String, Object>> dimensions = buildDimensions(dimensionScores, graphEnabled, ruleBlend, graphBlend, graphScore);
        List<Map<String, Object>> resumeSkills = readList(resume == null ? null : resume.skillsJson);
        List<Map<String, Object>> experiences = readList(resume == null ? null : resume.experiencesJson);
        List<Map<String, Object>> jobSkills = readList(job == null ? null : job.skillsJson);
        List<Map<String, Object>> matchedDetails = copyMaps(record.get("matchedSkillDetails"));
        List<Map<String, Object>> missingDetails = copyMaps(record.get("missingSkillDetails"));
        fillFallbackDetails(matchedDetails, strings(record.get("matchedSkills")), false);
        fillFallbackDetails(missingDetails, strings(record.get("missingSkills")), true);

        double skillShare = number(map(dimensionScores.get("skill")).get("weight"));
        if (skillShare <= 0) skillShare = 0.45;
        double totalSkillWeight = skillWeightTotal(matchedDetails, missingDetails);
        List<String> graphAbilities = strings(map(record.get("scoreFactors")).get("matchedAbilityNames"));
        List<Map<String, Object>> skillPaths = new ArrayList<>();
        int index = 0;
        for (Map<String, Object> detail : matchedDetails) {
            skillPaths.add(skillPath(++index, detail, false, resumeSkills, experiences, jobSkills, record, job,
                    graphAbilities, totalSkillWeight, skillShare, ruleBlend));
        }
        for (Map<String, Object> detail : missingDetails) {
            skillPaths.add(skillPath(++index, detail, true, resumeSkills, experiences, jobSkills, record, job,
                    graphAbilities, totalSkillWeight, skillShare, ruleBlend));
        }
        skillPaths.sort(Comparator
                .comparingInt((Map<String, Object> path) -> statusRank(text(path.get("status"), "MISSING")))
                .thenComparing(path -> -number(path.get("potentialContribution"))));

        List<Map<String, Object>> conditionPaths = buildConditionPaths(dimensions, resume, job, experiences,
                copyMaps(record.get("evidences")));
        List<Map<String, Object>> graphPaths = buildGraphPaths(copyMaps(record.get("pathEvidences")),
                text(record.get("jobName"), job == null ? "目标岗位" : text(job.jobName, "目标岗位")),
                graphEnabled, graphScore, graphBlend);
        List<Map<String, Object>> paths = new ArrayList<>(skillPaths);
        paths.addAll(conditionPaths);
        paths.addAll(graphPaths);

        long exactCount = paths.stream().filter(path -> "MATCHED".equals(path.get("status"))).count();
        long relatedCount = paths.stream().filter(path -> "RELATED".equals(path.get("status"))).count();
        long missingCount = paths.stream().filter(path -> "MISSING".equals(path.get("status"))).count();
        Map<String, Object> factors = map(record.get("scoreFactors"));

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("finalScore", round(finalScore));
        summary.put("ruleScore", round(ruleScore));
        summary.put("graphScore", round(graphScore));
        summary.put("ruleContribution", round(ruleScore * ruleBlend));
        summary.put("graphContribution", round(graphScore * graphBlend));
        summary.put("matchedCount", exactCount);
        summary.put("relatedCount", relatedCount);
        summary.put("missingCount", missingCount);
        summary.put("pathCount", paths.size());
        summary.put("evidenceCount", Math.max(intNumber(factors.get("evidenceCount"), paths.size()), paths.size()));
        summary.put("skillPathCount", skillPaths.size());
        summary.put("conditionPathCount", conditionPaths.size());
        summary.put("graphPathCount", graphPaths.size());
        summary.put("graphEnabled", graphEnabled);
        summary.put("formula", graphEnabled
                ? "规则评分 " + format(ruleScore) + " x 85% + Neo4j 路径分 " + format(graphScore) + " x 15% = " + format(finalScore)
                : "规则评分 " + format(ruleScore) + " = 最终匹配度 " + format(finalScore) + "（Neo4j 增强不可用，未改变规则分）");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("traceId", "match:" + id(resume == null ? null : resume.id) + ":" + id(job == null ? null : job.id));
        result.put("modelVersion", "match-reasoning-v1");
        result.put("candidateName", firstNonBlank(
                resume == null ? null : resume.parsedName,
                resume == null ? null : resume.name,
                text(record.get("candidateName"), ""),
                text(record.get("name"), ""),
                "候选人"));
        result.put("jobName", text(record.get("jobName"), job == null ? "目标岗位" : text(job.jobName, "目标岗位")));
        result.put("stages", stages());
        result.put("summary", summary);
        result.put("dimensions", dimensions);
        result.put("paths", paths);
        return result;
    }

    private List<Map<String, Object>> buildDimensions(Map<String, Object> source, boolean graphEnabled,
                                                       double ruleBlend, double graphBlend, double graphScore) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (String key : DIMENSION_KEYS) {
            Map<String, Object> raw = map(source.get(key));
            double score = number(raw.get("score"));
            double weightShare = number(raw.get("weight"));
            double weightedScore = number(raw.get("weightedScore"));
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", key);
            item.put("label", text(raw.get("name"), DIMENSION_LABELS.get(key)));
            item.put("score", round(score));
            item.put("weight", round(weightShare * 100));
            item.put("rawContribution", round(weightedScore));
            item.put("contribution", round(weightedScore * ruleBlend));
            item.put("maxContribution", round(weightShare * 100 * ruleBlend));
            item.put("status", score >= 85 ? "MATCHED" : score >= 60 ? "RELATED" : "MISSING");
            item.put("formula", format(score) + " x " + format(weightShare * 100) + "% x " + format(ruleBlend * 100) + "%");
            result.add(item);
        }
        if (graphEnabled) {
            Map<String, Object> graph = new LinkedHashMap<>();
            graph.put("key", "graph");
            graph.put("label", "Neo4j 路径增强");
            graph.put("score", round(graphScore));
            graph.put("weight", 15);
            graph.put("rawContribution", round(graphScore * graphBlend));
            graph.put("contribution", round(graphScore * graphBlend));
            graph.put("maxContribution", 15);
            graph.put("status", graphScore >= 70 ? "MATCHED" : graphScore >= 35 ? "RELATED" : "MISSING");
            graph.put("formula", format(graphScore) + " x 15%");
            result.add(graph);
        }
        return result;
    }

    private Map<String, Object> skillPath(int index, Map<String, Object> detail, boolean missing,
                                          List<Map<String, Object>> resumeSkills, List<Map<String, Object>> experiences,
                                          List<Map<String, Object>> jobSkills, Map<String, Object> record, Job job,
                                          List<String> graphAbilities, double totalSkillWeight,
                                          double skillShare, double ruleBlend) {
        String requiredSkill = text(detail.get("skillName"), text(detail.get("name"), "岗位技能"));
        String candidateSkill = text(detail.get("matchedSkillName"), requiredSkill);
        String matchType = text(detail.get("matchType"), missing ? "NONE" : "EXACT").toUpperCase(Locale.ROOT);
        int personLevel = intNumber(detail.get("personLevel"), missing ? 0 : 60);
        int requiredLevel = intNumber(detail.get("requiredLevel"), 60);
        double itemScore = missing ? 0 : number(detail.get("score"));
        double itemWeight = Math.max(number(detail.get("weight")), 1);
        double potential = round(itemWeight / Math.max(totalSkillWeight, 1) * skillShare * 100 * ruleBlend);
        double contribution = round(potential * itemScore / 100);
        double lost = round(Math.max(potential - contribution, 0));
        String status = missing ? "MISSING" : related(matchType, personLevel, requiredLevel) ? "RELATED" : "MATCHED";
        ProjectEvidence project = findProject(experiences, candidateSkill, requiredSkill);
        String pathEvidence = findPathEvidence(record, candidateSkill, requiredSkill);
        String skillEvidence = findSkillEvidence(resumeSkills, candidateSkill);
        String rawEvidence = firstNonBlank(project.evidence(), skillEvidence, pathEvidence,
                missing ? "简历技能清单与项目经历中均未发现可验证证据" : "简历结构化技能中识别到 " + candidateSkill);
        String ability = abilityName(candidateSkill, requiredSkill, graphAbilities);
        Map<String, Object> requirement = findJobSkill(jobSkills, requiredSkill);
        String importance = text(detail.get("importance"), text(requirement.get("importance"), "岗位技能"));
        String missingReason = missing
                ? text(detail.get("suggestion"), "岗位要求 " + requiredSkill + "，但简历没有项目或技能证据，因此该项未得分")
                : lost > 0 ? "候选能力等级或技能关联度未达到岗位要求，未获得该项全部分值" : "候选能力证据达到岗位要求";
        String formula = missing
                ? "该技能可贡献 " + format(potential) + " 分；因无有效证据，本项贡献 0 分"
                : format(itemScore) + "% 匹配度 x 技能项权重 " + format(itemWeight) + " / " + format(totalSkillWeight)
                + " x 技能维度 " + format(skillShare * 100) + "% x 规则占比 " + format(ruleBlend * 100) + "% = " + format(contribution) + " 分";
        String pathId = "skill-path-" + index;

        List<Map<String, Object>> nodes = new ArrayList<>();
        nodes.add(node(pathId + "-evidence", "evidence", "EVIDENCE", shortText(rawEvidence, 42), "简历原文证据",
                "SOURCE", "这段原始内容支撑后续项目与技能判断", rawEvidence, contribution, formula,
                Map.of("source", project.found() ? "简历项目/工作经历" : "简历技能清单")));
        nodes.add(node(pathId + "-project", "project", "PROJECT", project.name(), project.found() ? "项目经历" : "技能清单",
                "SOURCE", project.found() ? "项目场景为技能提供可验证上下文" : "该技能暂未绑定到具体项目经历", project.evidence(),
                contribution, formula, Map.of("found", project.found())));
        nodes.add(node(pathId + "-skill", "skill", "SKILL", candidateSkill,
                missing ? "简历未命中" : "候选能力 " + personLevel + " 分", status,
                missing ? "候选人没有可用于匹配的技能节点" : matchDescription(matchType, candidateSkill, requiredSkill),
                rawEvidence, contribution, formula, properties(
                        "candidateLevel", personLevel,
                        "requiredLevel", requiredLevel,
                        "matchType", matchType,
                        "itemScore", round(itemScore)
                )));
        nodes.add(node(pathId + "-ability", "ability", "ABILITY", ability, "能力方向", status,
                "技能被归入该能力方向，并参与岗位方向匹配", pathEvidence, contribution, formula,
                Map.of("abilityName", ability)));
        nodes.add(node(pathId + "-requirement", "requirement", "REQUIREMENT", requiredSkill,
                importance + " · 要求 " + requiredLevel + " 分", missing ? "MISSING" : status,
                jobRequirementText(job, requirement, requiredSkill), text(requirement.get("evidence"), text(job == null ? null : job.requirements, "岗位技能要求")),
                contribution, formula, properties("requiredLevel", requiredLevel, "importance", importance)));
        nodes.add(node(pathId + "-contribution", "contribution", "CONTRIBUTION",
                missing ? "-" + format(potential) + " 分未获得" : "+" + format(contribution) + " 分",
                missing ? "缺失影响" : lost > 0 ? "部分贡献" : "最终贡献", status,
                missingReason, rawEvidence, contribution, formula, properties(
                        "contribution", contribution,
                        "potentialContribution", potential,
                        "lostContribution", lost,
                        "missingReason", missingReason
                )));

        Map<String, Object> path = new LinkedHashMap<>();
        path.put("id", pathId);
        path.put("group", "skill");
        path.put("label", requiredSkill);
        path.put("status", status);
        path.put("matchType", matchType);
        path.put("contribution", contribution);
        path.put("potentialContribution", potential);
        path.put("lostContribution", lost);
        path.put("formula", formula);
        path.put("nodes", nodes);
        return path;
    }

    private List<Map<String, Object>> buildConditionPaths(List<Map<String, Object>> dimensions, Resume resume, Job job,
                                                           List<Map<String, Object>> experiences,
                                                           List<Map<String, Object>> evidences) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> dimension : dimensions) {
            String key = text(dimension.get("key"), "");
            if ("skill".equals(key) || "graph".equals(key)) continue;
            String label = text(dimension.get("label"), DIMENSION_LABELS.getOrDefault(key, "综合条件"));
            String status = text(dimension.get("status"), "RELATED");
            double contribution = number(dimension.get("contribution"));
            double potential = number(dimension.get("maxContribution"));
            double lost = round(Math.max(0, potential - contribution));
            String formula = text(dimension.get("formula"), "");
            Map<String, Object> evidence = findDimensionEvidence(evidences, key);
            String candidateValue = conditionCandidateValue(key, resume, experiences);
            String requiredValue = conditionRequiredValue(key, job);
            String evidenceText = text(evidence.get("snippet"), conditionEvidenceText(key, candidateValue, requiredValue));
            String pathId = "condition-path-" + key;

            List<Map<String, Object>> nodes = new ArrayList<>();
            nodes.add(node(pathId + "-evidence", "evidence", "CONDITION_EVIDENCE", shortText(evidenceText, 48),
                    "评分依据", "SOURCE", "该信息是综合条件评分的直接依据", evidenceText, contribution, formula,
                    Map.of("source", conditionSourceLabel(key))));
            nodes.add(node(pathId + "-candidate", "candidate", "CANDIDATE_CONDITION", candidateValue,
                    "候选人条件", status, "从简历结构化信息中提取的候选人条件", evidenceText, contribution, formula,
                    properties("candidateValue", candidateValue, "dimensionScore", dimension.get("score"))));
            nodes.add(node(pathId + "-requirement", "requirement", "JOB_CONDITION", requiredValue,
                    "岗位条件", status, "岗位在该评分维度上的要求或评价基准", text(job == null ? null : job.requirements, requiredValue),
                    contribution, formula, properties("requiredValue", requiredValue, "weight", dimension.get("weight"))));
            nodes.add(node(pathId + "-contribution", "contribution", "CONTRIBUTION", "+" + format(contribution) + " 分",
                    lost > 0 ? "部分贡献" : "最终贡献", status,
                    lost > 0 ? "该条件贡献 " + format(contribution) + " 分，仍有 " + format(lost) + " 分未获得" : "该条件已获得维度全部贡献",
                    evidenceText, contribution, formula, properties(
                            "contribution", contribution,
                            "potentialContribution", potential,
                            "lostContribution", lost
                    )));

            Map<String, Object> path = new LinkedHashMap<>();
            path.put("id", pathId);
            path.put("group", "condition");
            path.put("label", label);
            path.put("status", status);
            path.put("contribution", contribution);
            path.put("potentialContribution", potential);
            path.put("lostContribution", lost);
            path.put("formula", formula);
            path.put("nodes", nodes);
            result.add(path);
        }
        return result;
    }

    private List<Map<String, Object>> buildGraphPaths(List<Map<String, Object>> evidences, String jobName,
                                                       boolean graphEnabled, double graphScore, double graphBlend) {
        if (!graphEnabled || evidences.isEmpty()) return List.of();
        List<Map<String, Object>> result = new ArrayList<>();
        double totalContribution = round(graphScore * graphBlend);
        double potentialPerPath = round(15.0 / evidences.size());
        double allocated = 0;
        for (int index = 0; index < evidences.size(); index++) {
            Map<String, Object> evidence = evidences.get(index);
            Map<String, Object> sourceProperties = map(evidence.get("properties"));
            String field = text(evidence.get("field"), "graph").toLowerCase(Locale.ROOT);
            String snippet = text(evidence.get("snippet"), "Neo4j 发现候选人与岗位之间存在有效关联路径");
            String sourceTitle = graphSourceTitle(field, sourceProperties);
            String targetTitle = graphTargetTitle(field, sourceProperties, jobName);
            String relationTitle = graphRelationTitle(field, sourceProperties);
            String status = graphScore >= 70 ? "MATCHED" : "RELATED";
            double contribution = index == evidences.size() - 1
                    ? round(Math.max(0, totalContribution - allocated))
                    : round(totalContribution / evidences.size());
            allocated = round(allocated + contribution);
            double lost = round(Math.max(0, potentialPerPath - contribution));
            String formula = format(graphScore) + " x 15% ÷ " + evidences.size() + " 条有效图谱路径 = " + format(contribution) + " 分";
            String pathId = "graph-path-" + (index + 1);

            List<Map<String, Object>> nodes = new ArrayList<>();
            nodes.add(node(pathId + "-evidence", "evidence", "GRAPH_EVIDENCE", shortText(snippet, 48),
                    "Neo4j 路径证据", "SOURCE", "该证据来自知识图谱中的真实关联路径", snippet, contribution, formula,
                    Map.of("source", "Neo4j 知识图谱")));
            nodes.add(node(pathId + "-source", "source", "GRAPH_SOURCE", sourceTitle,
                    graphSourceSubtitle(field), status, "候选人侧参与图谱匹配的节点", snippet, contribution, formula,
                    sourceProperties));
            nodes.add(node(pathId + "-relation", "relation", "GRAPH_RELATION", relationTitle,
                    "图谱关系", status, "Neo4j 用该关系连接候选人证据与岗位要求", snippet, contribution, formula,
                    properties("relationType", text(sourceProperties.get("relationType"), field))));
            nodes.add(node(pathId + "-requirement", "requirement", "GRAPH_TARGET", targetTitle,
                    "岗位关联节点", status, "图谱路径最终命中的岗位技能、能力方向或城市条件", snippet, contribution, formula,
                    properties("jobName", jobName)));
            nodes.add(node(pathId + "-contribution", "contribution", "CONTRIBUTION", "+" + format(contribution) + " 分",
                    "图谱贡献", status, "该有效路径参与 Neo4j 路径增强分的拆解", snippet, contribution, formula,
                    properties("contribution", contribution, "potentialContribution", potentialPerPath, "lostContribution", lost)));

            Map<String, Object> path = new LinkedHashMap<>();
            path.put("id", pathId);
            path.put("group", "graph");
            path.put("label", graphPathLabel(field, sourceTitle, targetTitle));
            path.put("status", status);
            path.put("contribution", contribution);
            path.put("potentialContribution", potentialPerPath);
            path.put("lostContribution", lost);
            path.put("formula", formula);
            path.put("nodes", nodes);
            result.add(path);
        }
        return result;
    }

    private static Map<String, Object> findDimensionEvidence(List<Map<String, Object>> evidences, String key) {
        String targetField = switch (key) {
            case "project" -> "experiences";
            case "education" -> "education";
            case "experience" -> "experience";
            case "city" -> "city";
            case "certificate" -> "certificate";
            default -> key;
        };
        for (Map<String, Object> evidence : evidences) {
            if ("GRAPH_PATH".equalsIgnoreCase(text(evidence.get("type"), ""))) continue;
            if (targetField.equalsIgnoreCase(text(evidence.get("field"), ""))) return evidence;
        }
        return Map.of();
    }

    private static String conditionCandidateValue(String key, Resume resume, List<Map<String, Object>> experiences) {
        return switch (key) {
            case "project" -> projectSummary(experiences);
            case "education" -> text(resume == null ? null : resume.educationLevel, "简历未填写学历");
            case "experience" -> resume != null && resume.workYears != null ? resume.workYears + " 年工作经验" : "简历未填写工作年限";
            case "city" -> firstNonBlank(
                    resume == null ? null : resume.expectedCity == null ? null : "期望 " + resume.expectedCity,
                    resume == null ? null : resume.currentCity == null ? null : "当前 " + resume.currentCity,
                    "简历未填写城市");
            case "certificate" -> certificateSummary(experiences);
            default -> "候选人综合条件";
        };
    }

    private static String conditionRequiredValue(String key, Job job) {
        return switch (key) {
            case "project" -> shortText(firstNonBlank(job == null ? null : job.requirements,
                    job == null ? null : job.jobDescription, "岗位项目经验要求"), 80);
            case "education" -> text(job == null ? null : job.educationRequirement, "岗位未限定学历");
            case "experience" -> job != null && job.workYearsRequirement != null && job.workYearsRequirement > 0
                    ? "要求 " + job.workYearsRequirement + " 年工作经验" : "岗位未限定工作年限";
            case "city" -> text(job == null ? null : job.city, "岗位城市未明确");
            case "certificate" -> jobMentionsCertificate(job)
                    ? shortText(firstNonBlank(job == null ? null : job.requirements, job == null ? null : job.jobDescription, "岗位证书要求"), 80)
                    : "岗位未明确证书要求";
            default -> "岗位综合条件";
        };
    }

    private static String conditionEvidenceText(String key, String candidateValue, String requiredValue) {
        return switch (key) {
            case "project" -> "项目经历评分依据：" + candidateValue;
            case "education" -> "学历对比：" + candidateValue + " / " + requiredValue;
            case "experience" -> "工作年限对比：" + candidateValue + " / " + requiredValue;
            case "city" -> "城市条件对比：" + candidateValue + " / 岗位 " + requiredValue;
            case "certificate" -> "证书条件对比：" + candidateValue + " / " + requiredValue;
            default -> candidateValue + " / " + requiredValue;
        };
    }

    private static String conditionSourceLabel(String key) {
        return switch (key) {
            case "project" -> "简历项目/工作经历";
            case "education" -> "简历教育背景";
            case "experience" -> "简历工作经历";
            case "city" -> "简历求职偏好";
            case "certificate" -> "简历证书与认证";
            default -> "简历结构化信息";
        };
    }

    private static String projectSummary(List<Map<String, Object>> experiences) {
        List<String> names = new ArrayList<>();
        for (Map<String, Object> experience : experiences) {
            String type = text(experience.get("experienceType"), text(experience.get("type"), "")).toUpperCase(Locale.ROOT);
            if (!type.isBlank() && !"PROJECT".equals(type) && !"WORK".equals(type)) continue;
            String name = projectName(experience);
            if (!name.isBlank() && !names.contains(name)) names.add(name);
        }
        if (names.isEmpty()) return "未发现明确项目经历";
        String preview = String.join("、", names.stream().limit(2).toList());
        return names.size() > 2 ? names.size() + " 段经历：" + preview + " 等" : names.size() + " 段经历：" + preview;
    }

    private static String certificateSummary(List<Map<String, Object>> experiences) {
        List<String> names = new ArrayList<>();
        for (Map<String, Object> experience : experiences) {
            String type = text(experience.get("experienceType"), text(experience.get("type"), "")).toUpperCase(Locale.ROOT);
            if (!"CERTIFICATE".equals(type)) continue;
            String name = firstNonBlank(text(experience.get("certificateName"), ""), text(experience.get("name"), ""),
                    text(experience.get("title"), ""), "证书记录");
            if (!names.contains(name)) names.add(name);
        }
        return names.isEmpty() ? "未发现明确证书记录" : String.join("、", names.stream().limit(3).toList());
    }

    private static boolean jobMentionsCertificate(Job job) {
        String text = firstNonBlank(job == null ? null : job.requirements, job == null ? null : job.jobDescription, "").toLowerCase(Locale.ROOT);
        return text.contains("证书") || text.contains("认证") || text.contains("pmp") || text.contains("hcia")
                || text.contains("hcip") || text.contains("aws") || text.contains("软考");
    }

    private static String graphSourceTitle(String field, Map<String, Object> properties) {
        return switch (field) {
            case "project" -> firstNonBlank(text(properties.get("projectName"), ""), text(properties.get("skillName"), ""), "项目经历");
            case "skill" -> text(properties.get("skillName"), "简历技能");
            case "city" -> text(properties.get("cityName"), "候选城市");
            case "ability" -> firstNonBlank(text(properties.get("skillName"), ""), text(properties.get("abilityName"), ""), "候选能力");
            default -> firstNonBlank(text(properties.get("skillName"), ""), text(properties.get("projectName"), ""), "候选人简历");
        };
    }

    private static String graphTargetTitle(String field, Map<String, Object> properties, String jobName) {
        return switch (field) {
            case "project", "skill" -> firstNonBlank(text(properties.get("jobSkillName"), ""), text(properties.get("canonicalName"), ""), jobName);
            case "city" -> firstNonBlank(text(properties.get("cityName"), ""), jobName);
            case "ability" -> firstNonBlank(text(properties.get("abilityName"), ""), jobName);
            default -> jobName;
        };
    }

    private static String graphRelationTitle(String field, Map<String, Object> properties) {
        return switch (field) {
            case "project" -> "项目使用技能并命中岗位";
            case "skill" -> "简历技能直接命中岗位";
            case "city" -> "候选城市与岗位城市相连";
            case "ability" -> "技能归属同一能力方向";
            default -> text(properties.get("relationType"), "图谱关联");
        };
    }

    private static String graphSourceSubtitle(String field) {
        return switch (field) {
            case "project" -> "候选项目节点";
            case "skill" -> "候选技能节点";
            case "city" -> "候选城市节点";
            case "ability" -> "候选能力来源";
            default -> "候选人侧节点";
        };
    }

    private static String graphPathLabel(String field, String sourceTitle, String targetTitle) {
        String prefix = switch (field) {
            case "project" -> "项目路径";
            case "skill" -> "技能路径";
            case "city" -> "城市路径";
            case "ability" -> "能力路径";
            default -> "图谱路径";
        };
        return prefix + " · " + sourceTitle + " → " + targetTitle;
    }

    private static Map<String, Object> node(String id, String stage, String type, String title, String subtitle,
                                             String status, String description, String evidence, double contribution,
                                             String formula, Map<String, Object> properties) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", id);
        result.put("stage", stage);
        result.put("type", type);
        result.put("title", text(title, "待补充"));
        result.put("subtitle", subtitle);
        result.put("status", status);
        result.put("description", description);
        result.put("evidence", evidence);
        result.put("contribution", contribution);
        result.put("formula", formula);
        result.put("properties", properties);
        return result;
    }

    private static List<Map<String, Object>> stages() {
        return List.of(
                stage("evidence", "简历原文证据"),
                stage("project", "项目经历"),
                stage("skill", "技能节点"),
                stage("ability", "能力方向"),
                stage("requirement", "岗位要求"),
                stage("contribution", "分数贡献")
        );
    }

    private static Map<String, Object> stage(String key, String label) {
        return Map.of("key", key, "label", label);
    }

    private static void fillFallbackDetails(List<Map<String, Object>> details, List<String> names, boolean missing) {
        Set<String> existing = new LinkedHashSet<>();
        details.forEach(detail -> existing.add(SkillNormalizer.canonicalKey(text(detail.get("skillName"), text(detail.get("name"), "")))));
        for (String name : names) {
            if (!existing.add(SkillNormalizer.canonicalKey(name))) continue;
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("skillName", name);
            detail.put("matchedSkillName", missing ? null : name);
            detail.put("personLevel", missing ? 0 : 60);
            detail.put("requiredLevel", 60);
            detail.put("score", missing ? 0 : 100);
            detail.put("weight", 10);
            detail.put("status", missing ? "MISSING" : "MATCHED");
            details.add(detail);
        }
    }

    private static double skillWeightTotal(List<Map<String, Object>> matched, List<Map<String, Object>> missing) {
        double total = 0;
        for (Map<String, Object> detail : matched) total += Math.max(number(detail.get("weight")), 1);
        for (Map<String, Object> detail : missing) total += Math.max(number(detail.get("weight")), 1);
        return Math.max(total, matched.size() + missing.size());
    }

    private static ProjectEvidence findProject(List<Map<String, Object>> experiences, String candidateSkill, String requiredSkill) {
        for (Map<String, Object> experience : experiences) {
            String type = text(experience.get("experienceType"), text(experience.get("type"), "")).toUpperCase(Locale.ROOT);
            if (!type.isBlank() && !"PROJECT".equals(type) && !"WORK".equals(type)) continue;
            String flattened = flatten(experience);
            if (!containsSkill(flattened, candidateSkill) && !containsSkill(flattened, requiredSkill)) continue;
            return new ProjectEvidence(projectName(experience), evidenceText(experience), true);
        }
        return new ProjectEvidence("技能清单", "该技能来自简历结构化解析，暂未绑定到具体项目描述", false);
    }

    private static String findSkillEvidence(List<Map<String, Object>> skills, String skillName) {
        String target = SkillNormalizer.canonicalKey(skillName);
        for (Map<String, Object> skill : skills) {
            String name = text(skill.get("skillName"), text(skill.get("name"), ""));
            if (!target.equals(SkillNormalizer.canonicalKey(name))) continue;
            String evidence = text(skill.get("evidence"), "");
            if (!evidence.isBlank()) return evidence;
            return "简历技能清单记录了 " + name + "，能力等级 " + intNumber(skill.get("level"), 60);
        }
        return "";
    }

    private static String findPathEvidence(Map<String, Object> record, String candidateSkill, String requiredSkill) {
        List<Map<String, Object>> evidences = copyMaps(record.get("pathEvidences"));
        for (Map<String, Object> evidence : evidences) {
            String snippet = text(evidence.get("snippet"), "");
            if (containsSkill(snippet, candidateSkill) || containsSkill(snippet, requiredSkill)) return snippet;
        }
        return evidences.stream().map(item -> text(item.get("snippet"), "")).filter(value -> !value.isBlank()).findFirst().orElse("");
    }

    private static Map<String, Object> findJobSkill(List<Map<String, Object>> skills, String requiredSkill) {
        String target = SkillNormalizer.canonicalKey(requiredSkill);
        for (Map<String, Object> skill : skills) {
            String name = text(skill.get("skillName"), text(skill.get("name"), text(skill.get("title"), "")));
            if (target.equals(SkillNormalizer.canonicalKey(name))) return skill;
        }
        return Map.of();
    }

    private static String abilityName(String candidateSkill, String requiredSkill, List<String> graphAbilities) {
        SkillNormalizer.SkillFamily family = SkillNormalizer.familyOf(firstNonBlank(candidateSkill, requiredSkill));
        String familyLabel = switch (family) {
            case JAVA_BACKEND -> "Java 后端开发";
            case FRONTEND -> "前端工程";
            case DATABASE -> "数据库开发";
            case CACHE -> "缓存设计";
            case MESSAGE_QUEUE -> "消息与异步架构";
            case DEVOPS -> "工程化与运维";
            case AI -> "人工智能与数据";
            case UNKNOWN -> "岗位通用能力";
        };
        if (graphAbilities.contains(familyLabel)) return familyLabel;
        return graphAbilities.stream().filter(value -> containsSkill(value, candidateSkill) || containsSkill(value, requiredSkill)).findFirst().orElse(familyLabel);
    }

    private static String jobRequirementText(Job job, Map<String, Object> skill, String requiredSkill) {
        String evidence = text(skill.get("evidence"), "");
        if (!evidence.isBlank()) return evidence;
        String requirements = text(job == null ? null : job.requirements, "");
        if (!requirements.isBlank()) return shortText(requirements, 180);
        return "岗位技能要求包含 " + requiredSkill;
    }

    private static String matchDescription(String matchType, String candidateSkill, String requiredSkill) {
        return switch (matchType) {
            case "EXACT" -> candidateSkill + " 与岗位要求完全匹配";
            case "ALIAS" -> candidateSkill + " 与 " + requiredSkill + " 归一化后完全匹配";
            case "FAMILY" -> candidateSkill + " 与 " + requiredSkill + " 属于同一技术能力族";
            case "RELATED" -> candidateSkill + " 可关联支撑岗位要求 " + requiredSkill;
            default -> candidateSkill + " 参与岗位技能匹配";
        };
    }

    private static boolean related(String matchType, int personLevel, int requiredLevel) {
        return "FAMILY".equals(matchType) || "RELATED".equals(matchType) || personLevel < requiredLevel;
    }

    private static int statusRank(String status) {
        return switch (status) {
            case "MATCHED" -> 0;
            case "RELATED" -> 1;
            default -> 2;
        };
    }

    private List<Map<String, Object>> readList(String json) {
        if (json == null || json.isBlank()) return new ArrayList<>();
        try {
            return mapper.readValue(json, new TypeReference<List<Map<String, Object>>>() {});
        } catch (Exception ignored) {
            return new ArrayList<>();
        }
    }

    private static List<Map<String, Object>> copyMaps(Object value) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (!(value instanceof Collection<?> collection)) return result;
        for (Object item : collection) {
            if (!(item instanceof Map<?, ?> source)) continue;
            Map<String, Object> copied = new LinkedHashMap<>();
            source.forEach((key, entry) -> copied.put(String.valueOf(key), entry));
            result.add(copied);
        }
        return result;
    }

    private static List<String> strings(Object value) {
        if (!(value instanceof Collection<?> collection)) return List.of();
        return collection.stream().map(String::valueOf).map(String::trim).filter(item -> !item.isBlank()).distinct().toList();
    }

    private static Map<String, Object> map(Object value) {
        if (!(value instanceof Map<?, ?> source)) return Map.of();
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, entry) -> result.put(String.valueOf(key), entry));
        return result;
    }

    private static Map<String, Object> properties(Object... values) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index < values.length; index += 2) result.put(String.valueOf(values[index]), values[index + 1]);
        return result;
    }

    private static String projectName(Map<String, Object> project) {
        for (String key : List.of("projectName", "name", "title", "companyName", "company", "position")) {
            String value = text(project.get(key), "");
            if (!value.isBlank()) return value;
        }
        return "项目经历";
    }

    private static String evidenceText(Map<String, Object> project) {
        List<String> parts = new ArrayList<>();
        for (String key : List.of("description", "content", "responsibility", "summary")) {
            String value = text(project.get(key), "");
            if (!value.isBlank()) parts.add(value);
        }
        Object points = project.get("points");
        if (points instanceof Collection<?> collection) {
            collection.stream().map(String::valueOf).map(String::trim).filter(value -> !value.isBlank()).limit(3).forEach(parts::add);
        }
        String evidence = String.join("；", parts);
        return evidence.isBlank() ? shortText(flatten(project), 220) : shortText(evidence, 220);
    }

    private static String flatten(Map<String, Object> values) {
        return values.values().stream().map(MatchReasoningService::flattenValue).filter(value -> !value.isBlank()).reduce((left, right) -> left + " " + right).orElse("");
    }

    private static String flattenValue(Object value) {
        if (value == null) return "";
        if (value instanceof Collection<?> collection) {
            return collection.stream().map(MatchReasoningService::flattenValue).filter(item -> !item.isBlank()).reduce((left, right) -> left + " " + right).orElse("");
        }
        if (value instanceof Map<?, ?> source) {
            return source.values().stream().map(MatchReasoningService::flattenValue).filter(item -> !item.isBlank()).reduce((left, right) -> left + " " + right).orElse("");
        }
        return String.valueOf(value);
    }

    private static boolean containsSkill(String text, String skill) {
        String normalizedText = SkillNormalizer.normalizeKey(text);
        String key = SkillNormalizer.canonicalKey(skill);
        return !key.isBlank() && normalizedText.contains(key);
    }

    private static String shortText(String value, int maxLength) {
        String clean = text(value, "").replaceAll("\\s+", " ");
        if (clean.length() <= maxLength) return clean;
        return clean.substring(0, Math.max(0, maxLength - 1)) + "…";
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) if (value != null && !value.isBlank()) return value;
        return "";
    }

    private static String text(Object value, String fallback) {
        String result = value == null ? "" : String.valueOf(value).trim();
        return result.isBlank() ? fallback : result;
    }

    private static double number(Object value) {
        if (value instanceof Number number) return number.doubleValue();
        try {
            return value == null ? 0 : Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static int intNumber(Object value, int fallback) {
        double number = number(value);
        return number == 0 && value == null ? fallback : (int) Math.round(number);
    }

    private static String id(Object value) {
        return value == null ? "unknown" : String.valueOf(value);
    }

    private static double round(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private static String format(double value) {
        double rounded = round(value);
        return rounded == Math.rint(rounded) ? String.valueOf((int) rounded) : String.valueOf(rounded);
    }

    private record ProjectEvidence(String name, String evidence, boolean found) {
    }
}
