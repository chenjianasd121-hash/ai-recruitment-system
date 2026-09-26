package com.example.aimatch.service;

import com.example.aimatch.pojo.entity.GraphSyncTask;
import com.example.aimatch.pojo.entity.Job;
import com.example.aimatch.pojo.entity.Resume;
import com.example.aimatch.service.matching.v2.GraphProjectionTaskService;
import com.example.aimatch.service.matching.v2.GraphProjectionV2Service;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.springframework.stereotype.Service;

@Service
public class GraphMatchReasoningService {
    private final Driver neo4jDriver;
    private final GraphProjectionV2Service graphProjectionV2Service;

    public GraphMatchReasoningService(Driver neo4jDriver, GraphProjectionV2Service graphProjectionV2Service) {
        this.neo4jDriver = neo4jDriver;
        this.graphProjectionV2Service = graphProjectionV2Service;
    }

    public record GraphMatchReasoning(
            List<String> recommendationReasons,
            List<Map<String, Object>> pathEvidences,
            List<Map<String, Object>> gapAnalysis,
            Map<String, Object> scoreFactors,
            Map<String, Object> matchPathGraph
    ) {
    }

    private record SupportPath(
            String evidenceKey,
            long evidenceId,
            String evidenceName,
            String evidenceType,
            String evidenceSourceText,
            String evidenceSourceStatus,
            String requirementKey,
            long requirementId,
            String requirementName,
            String requirementCategory,
            String requirementImportance,
            String canonicalTarget,
            String relationType,
            double relationCoefficient,
            double confidence
    ) {
    }

    private record PathNode(String id, String name, String category, Map<String, Object> properties) {
    }

    private record PathEdge(String source, String target, String type, Map<String, Object> properties) {
    }

    public GraphMatchReasoning buildDetailReasoning(Map<String, Object> matchResult, Resume resume, Job job) {
        if (matchResult == null || resume == null || resume.id == null || job == null || job.id == null) {
            return emptyReasoning();
        }
        String runId = firstNonBlank(text(matchResult.get("runId")), text(matchResult.get("matchRunId")));
        if (runId.isBlank()) return emptyReasoning();

        boolean projected = projectRun(runId, integer(matchResult.get("requirementVersion"), 0));
        List<SupportPath> paths = readProjectedPaths(runId, resume.id, job.id);
        String projectionSource = "NEO4J_V2";
        if (paths.isEmpty()) {
            paths = fallbackPaths(matchResult, runId);
            projectionSource = "V2_MATCH_RESULT";
        }

        List<Map<String, Object>> evidences = paths.stream().map(path -> pathEvidence(runId, path)).toList();
        List<Map<String, Object>> gaps = gapAnalysis(matchResult);
        Map<String, Object> factors = scoreFactors(paths, gaps, projectionSource, projected);
        Map<String, Object> graph = paths.isEmpty() ? Map.of() : pathGraph(runId, resume, job, paths, factors);
        return new GraphMatchReasoning(
                recommendationReasons(paths, gaps, projectionSource),
                evidences,
                gaps,
                factors,
                graph
        );
    }

    private boolean projectRun(String runId, int requirementVersion) {
        if (requirementVersion <= 0) return false;
        GraphSyncTask task = new GraphSyncTask();
        task.ownerType = GraphProjectionTaskService.OWNER_MATCH_RUN;
        task.sourceKey = runId;
        task.sourceVersion = requirementVersion;
        try {
            return graphProjectionV2Service.project(task) == GraphProjectionV2Service.ProjectionResult.COMPLETED;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private List<SupportPath> readProjectedPaths(String runId, Long resumeId, Long jobId) {
        try (Session session = neo4jDriver.session()) {
            return session.run("""
                            MATCH (evidence:Evidence)-[support:SUPPORTS {runId: $runId}]->(requirement:Requirement)
                            WHERE evidence.resumeId = $resumeId AND requirement.jobId = $jobId
                            RETURN evidence.projectionKey AS evidenceKey,
                                   evidence.sourceId AS evidenceId,
                                   coalesce(evidence.displayName, evidence.title, '简历证据') AS evidenceName,
                                   coalesce(evidence.evidenceType, 'EVIDENCE') AS evidenceType,
                                   coalesce(evidence.sourceText, evidence.description, '') AS evidenceSourceText,
                                   coalesce(evidence.sourceStatus, support.sourceStatus, '') AS evidenceSourceStatus,
                                   requirement.projectionKey AS requirementKey,
                                   requirement.sourceId AS requirementId,
                                   coalesce(requirement.requirementText, requirement.displayName, '岗位要求') AS requirementName,
                                   coalesce(requirement.category, 'REQUIREMENT') AS requirementCategory,
                                   coalesce(requirement.importance, 'NORMAL') AS requirementImportance,
                                   coalesce(requirement.canonicalTarget, requirement.requirementText, '') AS canonicalTarget,
                                   coalesce(support.relationType, 'SUPPORTS') AS relationType,
                                   coalesce(support.coefficient, 0) AS relationCoefficient,
                                   coalesce(support.confidence, 0) AS confidence
                            ORDER BY requirement.sourceId, evidence.sourceId
                            """, Map.of("runId", runId, "resumeId", resumeId, "jobId", jobId))
                    .list(row -> new SupportPath(
                            row.get("evidenceKey").asString(""),
                            row.get("evidenceId").asLong(0),
                            row.get("evidenceName").asString("简历证据"),
                            row.get("evidenceType").asString("EVIDENCE"),
                            row.get("evidenceSourceText").asString(""),
                            row.get("evidenceSourceStatus").asString(""),
                            row.get("requirementKey").asString(""),
                            row.get("requirementId").asLong(0),
                            row.get("requirementName").asString("岗位要求"),
                            row.get("requirementCategory").asString("REQUIREMENT"),
                            row.get("requirementImportance").asString("NORMAL"),
                            row.get("canonicalTarget").asString(""),
                            row.get("relationType").asString("SUPPORTS"),
                            row.get("relationCoefficient").asDouble(0),
                            row.get("confidence").asDouble(0)
                    ));
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    private List<SupportPath> fallbackPaths(Map<String, Object> matchResult, String runId) {
        List<SupportPath> paths = new ArrayList<>();
        int fallbackIndex = 0;
        for (Map<String, Object> requirement : maps(matchResult.get("requirementResults"))) {
            long requirementId = longNumber(requirement.get("requirementId"));
            String requirementKey = requirementId > 0
                    ? "requirement:" + requirementId + ":run:" + runId
                    : "requirement:fallback:" + (++fallbackIndex) + ":run:" + runId;
            for (Map<String, Object> evidence : maps(requirement.get("evidences"))) {
                long evidenceId = longNumber(evidence.get("evidenceId"));
                String evidenceKey = evidenceId > 0
                        ? "evidence:" + evidenceId + ":run:" + runId
                        : "evidence:fallback:" + (++fallbackIndex) + ":run:" + runId;
                paths.add(new SupportPath(
                        evidenceKey,
                        evidenceId,
                        firstNonBlank(text(evidence.get("title")), "简历证据"),
                        firstNonBlank(text(evidence.get("evidenceType")), "EVIDENCE"),
                        firstNonBlank(text(evidence.get("sourceText")), text(evidence.get("description"))),
                        text(evidence.get("sourceStatus")),
                        requirementKey,
                        requirementId,
                        firstNonBlank(text(requirement.get("requirementText")), "岗位要求"),
                        firstNonBlank(text(requirement.get("category")), "REQUIREMENT"),
                        firstNonBlank(text(requirement.get("importance")), "NORMAL"),
                        firstNonBlank(text(requirement.get("canonicalTarget")), text(requirement.get("requirementText"))),
                        firstNonBlank(text(evidence.get("relationType")), "SUPPORTS"),
                        number(evidence.get("relationCoefficient")),
                        number(evidence.get("confidence"))
                ));
            }
        }
        return paths;
    }

    private Map<String, Object> pathGraph(String runId, Resume resume, Job job, List<SupportPath> paths,
                                          Map<String, Object> factors) {
        List<PathNode> sourceNodes = new ArrayList<>();
        List<PathEdge> sourceEdges = new ArrayList<>();
        sourceNodes.add(new PathNode(resumeGraphId(resume.id),
                firstNonBlank(resume.parsedName, resume.name, resume.title, "候选人简历"),
                "RESUME", Map.of("resumeId", resume.id, "runId", runId)));
        sourceNodes.add(new PathNode(jobGraphId(job.id), firstNonBlank(job.jobName, "目标岗位"),
                "JOB", Map.of("jobId", job.id, "runId", runId)));

        for (SupportPath path : paths) {
            Map<String, Object> evidenceProperties = new LinkedHashMap<>();
            evidenceProperties.put("evidenceId", path.evidenceId());
            evidenceProperties.put("evidenceType", path.evidenceType());
            evidenceProperties.put("sourceStatus", path.evidenceSourceStatus());
            evidenceProperties.put("sourceText", path.evidenceSourceText());
            evidenceProperties.put("runId", runId);
            sourceNodes.add(new PathNode(path.evidenceKey(), path.evidenceName(), "EVIDENCE", evidenceProperties));

            Map<String, Object> requirementProperties = new LinkedHashMap<>();
            requirementProperties.put("requirementId", path.requirementId());
            requirementProperties.put("category", path.requirementCategory());
            requirementProperties.put("importance", path.requirementImportance());
            requirementProperties.put("canonicalTarget", path.canonicalTarget());
            requirementProperties.put("runId", runId);
            sourceNodes.add(new PathNode(path.requirementKey(), path.requirementName(), "REQUIREMENT", requirementProperties));

            sourceEdges.add(new PathEdge(resumeGraphId(resume.id), path.evidenceKey(), "HAS_EVIDENCE", Map.of()));
            sourceEdges.add(new PathEdge(path.evidenceKey(), path.requirementKey(), "SUPPORTS", Map.of(
                    "runId", runId,
                    "relationType", path.relationType(),
                    "relationCoefficient", path.relationCoefficient(),
                    "confidence", path.confidence()
            )));
            sourceEdges.add(new PathEdge(jobGraphId(job.id), path.requirementKey(), "HAS_REQUIREMENT", Map.of()));
        }

        Map<String, PathNode> uniqueNodes = new LinkedHashMap<>();
        for (PathNode node : sourceNodes) {
            if (!node.id().isBlank()) uniqueNodes.putIfAbsent(node.id(), node);
        }
        Map<String, PathEdge> uniqueEdges = new LinkedHashMap<>();
        for (PathEdge edge : sourceEdges) {
            if (edge.source().isBlank() || edge.target().isBlank()) continue;
            uniqueEdges.putIfAbsent(edge.source() + "->" + edge.target() + ":" + edge.type(), edge);
        }

        List<Map<String, Object>> nodes = uniqueNodes.values().stream().map(this::node).toList();
        List<Map<String, Object>> links = uniqueEdges.values().stream().map(this::link).toList();
        Map<String, Object> summary = new LinkedHashMap<>(factors);
        summary.put("nodeCount", nodes.size());
        summary.put("linkCount", links.size());

        Map<String, Object> graph = new LinkedHashMap<>();
        graph.put("graphType", "MATCH_PATH_V2");
        graph.put("graphVersion", GraphProjectionV2Service.GRAPH_VERSION);
        graph.put("ownerType", "MATCH_RUN");
        graph.put("ownerId", runId);
        graph.put("resumeId", resume.id);
        graph.put("jobId", job.id);
        graph.put("rootId", resumeGraphId(resume.id));
        graph.put("rootName", firstNonBlank(resume.parsedName, resume.name, resume.title, "候选人简历"));
        graph.put("nodes", nodes);
        graph.put("links", links);
        graph.put("categories", categories());
        graph.put("summary", summary);
        return graph;
    }

    private List<String> recommendationReasons(List<SupportPath> paths, List<Map<String, Object>> gaps,
                                               String projectionSource) {
        List<String> reasons = new ArrayList<>();
        if (!paths.isEmpty()) {
            long requirementCount = paths.stream().map(SupportPath::requirementKey).distinct().count();
            reasons.add("V2 图谱发现 " + paths.size() + " 条证据支持关系，覆盖 " + requirementCount + " 项岗位要求");
            paths.stream().map(SupportPath::canonicalTarget).filter(value -> !value.isBlank()).distinct().limit(4)
                    .forEach(target -> reasons.add("可追溯证据支持岗位要求：" + target));
        }
        if (!gaps.isEmpty()) reasons.add("仍有 " + gaps.size() + " 项岗位要求缺少有效证据支持");
        if (paths.isEmpty()) reasons.add("本次 V2 匹配没有生成可展示的证据支持关系");
        if ("V2_MATCH_RESULT".equals(projectionSource) && !paths.isEmpty()) {
            reasons.add("当前按本次 V2 匹配结果展示，Neo4j 投影任务将在后台补齐");
        }
        return reasons.stream().distinct().toList();
    }

    private Map<String, Object> scoreFactors(List<SupportPath> paths, List<Map<String, Object>> gaps,
                                             String projectionSource, boolean projected) {
        Set<String> evidenceKeys = new LinkedHashSet<>();
        Set<String> requirementKeys = new LinkedHashSet<>();
        Set<String> matchedTargets = new LinkedHashSet<>();
        for (SupportPath path : paths) {
            evidenceKeys.add(path.evidenceKey());
            requirementKeys.add(path.requirementKey());
            if (!path.canonicalTarget().isBlank()) matchedTargets.add(path.canonicalTarget());
        }
        Map<String, Object> factors = new LinkedHashMap<>();
        factors.put("pathCount", paths.size());
        factors.put("evidenceCount", evidenceKeys.size());
        factors.put("requirementCount", requirementKeys.size());
        factors.put("gapCount", gaps.size());
        factors.put("matchedRequirementNames", List.copyOf(matchedTargets));
        factors.put("projectionSource", projectionSource);
        factors.put("projectedSynchronously", projected);
        factors.put("graphVersion", GraphProjectionV2Service.GRAPH_VERSION);
        return factors;
    }

    private List<Map<String, Object>> gapAnalysis(Map<String, Object> matchResult) {
        List<Map<String, Object>> gaps = new ArrayList<>();
        for (Map<String, Object> requirement : maps(matchResult.get("requirementResults"))) {
            if ("BONUS".equalsIgnoreCase(text(requirement.get("importance")))) continue;
            String status = text(requirement.get("fitStatus")).toUpperCase(Locale.ROOT);
            if ("SATISFIED".equals(status) || "PASS".equals(status)) continue;
            if (!maps(requirement.get("evidences")).isEmpty() && !"REVIEW".equals(status) && !"MISSING".equals(status)) continue;
            String requirementName = firstNonBlank(text(requirement.get("requirementText")), "岗位要求");
            Map<String, Object> gap = new LinkedHashMap<>();
            gap.put("requirementId", requirement.get("requirementId"));
            gap.put("name", requirementName);
            gap.put("requirementText", requirementName);
            gap.put("importance", firstNonBlank(text(requirement.get("importance")), "NORMAL"));
            gap.put("reason", firstNonBlank(text(requirement.get("gapDescription")), "本次匹配未找到有效证据支持"));
            gap.put("suggestion", "补充能够直接证明“" + requirementName + "”的项目、工作或测评证据");
            gaps.add(gap);
        }
        return gaps;
    }

    private Map<String, Object> pathEvidence(String runId, SupportPath path) {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("runId", runId);
        properties.put("evidenceId", path.evidenceId());
        properties.put("evidenceName", path.evidenceName());
        properties.put("evidenceType", path.evidenceType());
        properties.put("requirementId", path.requirementId());
        properties.put("requirementName", path.requirementName());
        properties.put("requirementCategory", path.requirementCategory());
        properties.put("canonicalTarget", path.canonicalTarget());
        properties.put("relationType", path.relationType());
        properties.put("relationCoefficient", path.relationCoefficient());
        properties.put("confidence", path.confidence());
        properties.put("graphVersion", GraphProjectionV2Service.GRAPH_VERSION);

        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("type", "V2_GRAPH_PATH");
        evidence.put("field", graphField(path.requirementCategory()));
        evidence.put("snippet", "证据「" + path.evidenceName() + "」通过" + relationLabel(path.relationType())
                + "支撑岗位要求「" + path.requirementName() + "」");
        evidence.put("weight", 0);
        evidence.put("properties", properties);
        return evidence;
    }

    private Map<String, Object> node(PathNode source) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("id", source.id());
        node.put("name", source.name());
        node.put("category", source.category());
        node.put("label", categoryLabel(source.category()));
        node.put("value", nodeValue(source.category()));
        node.put("symbolSize", nodeSize(source.category()));
        node.put("draggable", true);
        node.put("properties", source.properties());
        return node;
    }

    private Map<String, Object> link(PathEdge source) {
        Map<String, Object> link = new LinkedHashMap<>();
        link.put("source", source.source());
        link.put("target", source.target());
        link.put("type", source.type());
        link.put("relation", source.type());
        link.put("name", relationLabel(source.type()));
        link.put("label", relationLabel(source.type()));
        link.put("value", relationValue(source.type()));
        link.put("properties", source.properties());
        return link;
    }

    private GraphMatchReasoning emptyReasoning() {
        return new GraphMatchReasoning(List.of(), List.of(), List.of(), Map.of(), Map.of());
    }

    private static List<Map<String, Object>> categories() {
        return List.of(category("RESUME"), category("EVIDENCE"), category("REQUIREMENT"), category("JOB"));
    }

    private static Map<String, Object> category(String name) {
        return Map.of("name", name, "label", categoryLabel(name));
    }

    private static String categoryLabel(String category) {
        return switch (text(category).toUpperCase(Locale.ROOT)) {
            case "RESUME" -> "简历";
            case "EVIDENCE" -> "评分证据";
            case "REQUIREMENT" -> "岗位要求";
            case "JOB" -> "岗位";
            default -> "节点";
        };
    }

    private static int nodeValue(String category) {
        return switch (text(category).toUpperCase(Locale.ROOT)) {
            case "RESUME" -> 90;
            case "JOB" -> 88;
            case "EVIDENCE" -> 72;
            case "REQUIREMENT" -> 68;
            default -> 50;
        };
    }

    private static int nodeSize(String category) {
        return switch (text(category).toUpperCase(Locale.ROOT)) {
            case "RESUME" -> 58;
            case "JOB" -> 56;
            case "EVIDENCE" -> 44;
            case "REQUIREMENT" -> 46;
            default -> 38;
        };
    }

    private static String relationLabel(String type) {
        return switch (text(type).toUpperCase(Locale.ROOT)) {
            case "HAS_EVIDENCE" -> "包含评分证据";
            case "SUPPORTS" -> "证据支持要求";
            case "HAS_REQUIREMENT" -> "岗位包含要求";
            case "EXACT", "ALIAS", "EXACT_CONTEXT" -> "完全匹配";
            case "FAMILY" -> "同族能力匹配";
            case "RELATED", "RELATED_CONTEXT" -> "关联匹配";
            case "GRAPH_ALIAS" -> "图谱别名匹配";
            case "GRAPH_FAMILY" -> "图谱同族匹配";
            case "GRAPH_TRANSFERABLE" -> "图谱可迁移匹配";
            case "AI_INFERRED" -> "AI有限推断";
            default -> "关联支持";
        };
    }

    private static int relationValue(String type) {
        return switch (text(type).toUpperCase(Locale.ROOT)) {
            case "SUPPORTS" -> 76;
            case "HAS_EVIDENCE", "HAS_REQUIREMENT" -> 62;
            default -> 50;
        };
    }

    private static String graphField(String category) {
        return switch (text(category).toUpperCase(Locale.ROOT)) {
            case "SKILL" -> "skill";
            case "PRACTICE" -> "project";
            case "EXPERIENCE" -> "experience";
            case "EDUCATION" -> "education";
            case "CITY" -> "city";
            case "QUALIFICATION" -> "qualification";
            default -> "requirement";
        };
    }

    private static String resumeGraphId(Long resumeId) {
        return "resume:" + resumeId;
    }

    private static String jobGraphId(Long jobId) {
        return "job:" + jobId;
    }

    private static List<Map<String, Object>> maps(Object value) {
        if (!(value instanceof Collection<?> collection)) return List.of();
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : collection) {
            if (!(item instanceof Map<?, ?> source)) continue;
            Map<String, Object> copy = new LinkedHashMap<>();
            source.forEach((key, child) -> copy.put(String.valueOf(key), child));
            result.add(copy);
        }
        return result;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) if (value != null && !value.isBlank()) return value.trim();
        return "";
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static int integer(Object value, int fallback) {
        if (value instanceof Number number) return number.intValue();
        try {
            return value == null ? fallback : Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static long longNumber(Object value) {
        if (value instanceof Number number) return number.longValue();
        try {
            return value == null ? 0 : Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static double number(Object value) {
        if (value instanceof Number number) return number.doubleValue();
        try {
            return value == null ? 0 : Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }
}
