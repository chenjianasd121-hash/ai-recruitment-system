package com.example.aimatch.service;

import com.example.aimatch.common.AppException;
import com.example.aimatch.mapper.EnterpriseMapper;
import com.example.aimatch.mapper.JobMapper;
import com.example.aimatch.mapper.ResumeMapper;
import com.example.aimatch.mapper.UserMapper;
import com.example.aimatch.pojo.entity.Enterprise;
import com.example.aimatch.pojo.entity.GraphEdge;
import com.example.aimatch.pojo.entity.GraphNode;
import com.example.aimatch.pojo.entity.Job;
import com.example.aimatch.pojo.entity.Resume;
import com.example.aimatch.pojo.entity.User;
import com.example.aimatch.security.AuthSupport;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class GraphService {
    private final ResumeMapper resumes;
    private final JobMapper jobs;
    private final UserMapper users;
    private final EnterpriseMapper enterprises;
    private final ObjectMapper mapper;
    private final GraphBuildService graphBuildService;

    public GraphService(ResumeMapper resumes, JobMapper jobs, UserMapper users, EnterpriseMapper enterprises,
                        ObjectMapper mapper, GraphBuildService graphBuildService) {
        this.resumes = resumes;
        this.jobs = jobs;
        this.users = users;
        this.enterprises = enterprises;
        this.mapper = mapper;
        this.graphBuildService = graphBuildService;
    }

    public Map<String, Object> personGraph(String auth, Long resumeId) throws IOException {
        User user = AuthSupport.requireUser(auth, users);
        Resume r = resumes.findById(resumeId).orElseThrow(() -> new AppException(404, "简历不存在"));
        if (!"ADMIN".equals(user.userRole) && !user.id.equals(r.userId)) {
            throw new AppException(403, "无权限查看该简历图谱");
        }
        String rootName = stringValue(r.name, "未命名人才");
        Map<String, Object> persisted = persistedGraph("PERSON", "RESUME", r.id, rootName, r.updatedAt);
        if (persisted != null) return persisted;
        return graph("PERSON", "RESUME", r.id, "person_" + r.id, rootName, "掌握", readSkills(r.skillsJson), r.updatedAt);
    }

    public Map<String, Object> jobGraph(String auth, Long jobId) throws IOException {
        User user = AuthSupport.requireUser(auth, users);
        Job j = jobs.findById(jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        if (!canViewJobGraph(user, j)) {
            throw new AppException(403, "无权限查看该职位图谱");
        }
        String rootName = stringValue(j.jobName, "未命名职位");
        Map<String, Object> persisted = persistedGraph("JOB", "JOB", j.id, rootName, j.createdAt);
        if (persisted != null) return persisted;
        return graph("JOB", "JOB", j.id, "job_" + j.id, rootName, "要求", readSkills(j.skillsJson), j.createdAt);
    }

    private Map<String, Object> persistedGraph(String graphType, String ownerType, Long ownerId, String rootName, LocalDateTime fallbackUpdatedAt) throws IOException {
        List<GraphNode> storedNodes = graphBuildService.findNodes(ownerType, ownerId);
        if (storedNodes.isEmpty()) return null;

        List<Map<String, Object>> nodes = new ArrayList<>();
        Set<String> categories = new LinkedHashSet<>();
        Map<String, Integer> nodeValues = new LinkedHashMap<>();
        Map<String, String> nodeCategories = new LinkedHashMap<>();
        String rootId = "";
        LocalDateTime updatedAt = fallbackUpdatedAt;
        for (GraphNode node : storedNodes) {
            Map<String, Object> properties = new LinkedHashMap<>(jsonMap(node.propertiesJson));
            int value = persistedNodeValue(graphType, node.nodeType, properties, node.graphValue);
            String category = persistedNodeCategory(graphType, node.nodeType, properties, value);
            if (isSkillCategory(category)) {
                properties.putIfAbsent("source", "graph_node");
                properties.putIfAbsent("importance", importanceLabel(category));
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", node.nodeKey);
            item.put("name", node.nodeName);
            item.put("category", category);
            item.put("symbolSize", symbolSize(node.symbolSize, category, value));
            item.put("value", value);
            item.put("draggable", true);
            item.put("properties", properties);
            nodes.add(item);
            categories.add(category);
            nodeValues.put(node.nodeKey, value);
            nodeCategories.put(node.nodeKey, category);
            if (graphType.equals(node.nodeType)) {
                rootId = node.nodeKey;
            }
            if (node.updatedAt != null && (updatedAt == null || node.updatedAt.isAfter(updatedAt))) {
                updatedAt = node.updatedAt;
            }
        }

        List<Map<String, Object>> links = new ArrayList<>();
        for (GraphEdge edge : graphBuildService.findEdges(ownerType, ownerId)) {
            Map<String, Object> properties = new LinkedHashMap<>(jsonMap(edge.propertiesJson));
            int value = score(edge.graphValue, 0);
            if (value <= 0) value = nodeValues.getOrDefault(edge.targetNodeKey, 60);
            String targetCategory = nodeCategories.get(edge.targetNodeKey);
            if (isSkillCategory(targetCategory)) {
                properties.putIfAbsent("importance", importanceLabel(targetCategory));
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("source", edge.sourceNodeKey);
            item.put("target", edge.targetNodeKey);
            item.put("name", edge.edgeName);
            item.put("value", value);
            item.put("properties", properties);
            links.add(item);
            if (edge.updatedAt != null && (updatedAt == null || edge.updatedAt.isAfter(updatedAt))) {
                updatedAt = edge.updatedAt;
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("graphType", graphType);
        result.put("ownerType", ownerType);
        result.put("ownerId", ownerId);
        result.put("rootId", rootId);
        result.put("rootName", rootName);
        result.put("nodes", nodes);
        result.put("links", links);
        result.put("categories", categories.stream().map(this::category).toList());
        result.put("competencies", competencies(graphType, nodes));
        result.put("summary", summary(graphType, nodes, links, "graph_node"));
        result.put("updatedAt", updatedAt);
        return result;
    }

    private Map<String, Object> graph(String type, String ownerType, Long ownerId, String rootId, String rootName, String edgeName,
                                      List<Map<String, Object>> skills, LocalDateTime updatedAt) {
        List<Map<String, Object>> nodes = new ArrayList<>();
        List<Map<String, Object>> links = new ArrayList<>();
        Set<String> categories = new LinkedHashSet<>();
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("id", rootId);
        root.put("name", rootName);
        root.put("category", type);
        root.put("symbolSize", 62);
        root.put("value", "JOB".equals(type) ? 100 : 1);
        root.put("draggable", true);
        root.put("properties", Map.of("kind", "ROOT"));
        nodes.add(root);
        categories.add(type);
        for (Map<String, Object> s : skills) {
            String name = skillName(s);
            String id = normalizeKey(name);
            int value = graphValue(type, s);
            String category = skillCategory(type, s, value);
            Map<String, Object> properties = new LinkedHashMap<>(s);
            if (!"JOB".equals(type)) {
                properties.remove("level");
                properties.remove("weight");
                properties.remove("requiredLevel");
            }
            properties.putIfAbsent("source", ownerType.equals("JOB") ? "jobs.skills_json" : "resumes.skills_json");
            properties.putIfAbsent("importance", importanceLabel(category));

            Map<String, Object> node = new LinkedHashMap<>();
            node.put("id", id);
            node.put("name", name);
            node.put("category", category);
            node.put("symbolSize", 28 + value / 4);
            node.put("value", value);
            node.put("draggable", true);
            node.put("properties", properties);
            nodes.add(node);
            categories.add(category);

            Map<String, Object> link = new LinkedHashMap<>();
            link.put("source", rootId);
            link.put("target", id);
            link.put("name", edgeName);
            link.put("value", value);
            link.put("properties", Map.of("skillName", name, "importance", importanceLabel(category)));
            links.add(link);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("graphType", type);
        result.put("ownerType", ownerType);
        result.put("ownerId", ownerId);
        result.put("rootId", rootId);
        result.put("rootName", rootName);
        result.put("nodes", nodes);
        result.put("links", links);
        result.put("categories", categories.stream().map(this::category).toList());
        result.put("competencies", competencies(type, nodes));
        result.put("summary", summary(type, nodes, links, ownerType.equals("JOB") ? "jobs.skills_json" : "resumes.skills_json"));
        result.put("updatedAt", updatedAt);
        return result;
    }

    private Map<String, Object> jsonMap(String json) throws IOException {
        if (json == null || json.isBlank()) return Map.of();
        return mapper.readValue(json, new TypeReference<Map<String, Object>>() {});
    }

    private List<Map<String, Object>> readSkills(String skillsJson) throws IOException {
        List<Object> rawSkills = mapper.readValue(ResumeService.nullToEmptyJson(skillsJson), new TypeReference<List<Object>>() {});
        List<Map<String, Object>> skills = new ArrayList<>();
        for (Object rawSkill : rawSkills) {
            if (rawSkill instanceof Map<?, ?> rawMap) {
                Map<String, Object> skill = new LinkedHashMap<>();
                rawMap.forEach((key, value) -> skill.put(String.valueOf(key), value));
                skills.add(skill);
            } else if (rawSkill != null && !String.valueOf(rawSkill).isBlank()) {
                Map<String, Object> skill = new LinkedHashMap<>();
                skill.put("skillName", String.valueOf(rawSkill));
                skills.add(skill);
            }
        }
        return skills;
    }

    private Map<String, Object> category(String name) {
        Map<String, Object> category = new LinkedHashMap<>();
        category.put("name", name);
        category.put("label", categoryLabel(name));
        return category;
    }

    private List<Map<String, Object>> competencies(String graphType, List<Map<String, Object>> nodes) {
        List<Map<String, Object>> competencies = new ArrayList<>();
        for (Map<String, Object> node : nodes) {
            if (!isSkillCategory(String.valueOf(node.get("category")))) continue;
            Map<String, Object> properties = node.get("properties") instanceof Map<?, ?> raw
                    ? copyMap(raw)
                    : Map.of();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", node.get("id"));
            item.put("name", node.get("name"));
            String evidence = stringValue(properties.get("evidence"), "");
            if ("JOB".equals(graphType)) {
                item.put("score", score(node.get("value"), 60));
            } else {
                item.put("evidenceCount", evidence.isBlank() ? 0 : 1);
                item.put("sourceStatus", evidence.isBlank() ? "UNSUPPORTED_CLAIM" : "RESUME_EXTRACTED");
            }
            item.put("skillType", stringValue(properties.getOrDefault("skillType", properties.getOrDefault("importance", properties.get("category"))), "能力"));
            item.put("evidence", evidence);
            item.put("source", "graph");
            competencies.add(item);
        }
        if ("JOB".equals(graphType)) {
            competencies.sort(Comparator.comparingInt(item -> -score(item.get("score"), 0)));
        } else {
            competencies.sort(Comparator
                    .comparingInt((Map<String, Object> item) -> -score(item.get("evidenceCount"), 0))
                    .thenComparing(item -> String.valueOf(item.get("name"))));
        }
        return competencies;
    }

    private Map<String, Object> summary(String graphType, List<Map<String, Object>> nodes, List<Map<String, Object>> links, String source) {
        List<Map<String, Object>> competencies = competencies(graphType, nodes);
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("nodeCount", nodes.size());
        summary.put("linkCount", links.size());
        summary.put("competencyCount", competencies.size());
        if ("JOB".equals(graphType)) {
            int average = competencies.isEmpty()
                    ? 0
                    : (int) Math.round(competencies.stream().mapToInt(item -> score(item.get("score"), 0)).average().orElse(0));
            summary.put("averageScore", average);
        } else {
            long documentedSkillCount = competencies.stream().filter(item -> score(item.get("evidenceCount"), 0) > 0).count();
            summary.put("skillCount", competencies.size());
            summary.put("documentedSkillCount", documentedSkillCount);
            summary.put("evidenceCount", documentedSkillCount);
        }
        summary.put("source", source);
        return summary;
    }

    private static Map<String, Object> copyMap(Map<?, ?> rawMap) {
        Map<String, Object> copied = new LinkedHashMap<>();
        rawMap.forEach((key, value) -> copied.put(String.valueOf(key), value));
        return copied;
    }

    private static String skillName(Map<String, Object> skill) {
        String name = stringValue(skill.get("skillName"), "");
        if (!name.isBlank()) return name;
        name = stringValue(skill.get("name"), "");
        if (!name.isBlank()) return name;
        name = stringValue(skill.get("title"), "");
        return name.isBlank() ? "未命名技能" : name;
    }

    private static int score(Object value, int fallback) {
        try {
            return Math.max(0, Math.min(100, ResumeService.intVal(value, fallback)));
        } catch (RuntimeException ex) {
            return fallback;
        }
    }

    private boolean canViewJobGraph(User user, Job job) {
        if ("ADMIN".equals(user.userRole) || "OPEN".equals(job.status)) return true;
        if (!"ENTERPRISE".equals(user.userRole)) return false;
        Enterprise enterprise = enterprises.findByUserId(user.id).orElse(null);
        return enterprise != null && enterprise.id.equals(job.enterpriseId);
    }

    private static int graphValue(String graphType, Map<String, Object> skill) {
        if ("JOB".equals(graphType)) {
            Object requiredLevel = skill.get("requiredLevel");
            if (requiredLevel != null) return score(requiredLevel, 60);
            int level = score(skill.get("level"), 0);
            if (level > 0) return level;
            return Math.max(55, Math.min(90, 45 + score(skill.get("weight"), 15)));
        }
        return stringValue(skill.get("evidence"), "").isBlank() ? 0 : 1;
    }

    private static int persistedNodeValue(String graphType, String nodeType, Map<String, Object> properties, Integer storedValue) {
        int stored = score(storedValue, 0);
        if (!"JOB".equals(graphType)) {
            if (isSkillCategory(nodeType)) return stringValue(properties.get("evidence"), "").isBlank() ? 0 : 1;
            return 1;
        }
        if (!isSkillCategory(nodeType)) return stored > 0 ? stored : 60;
        boolean hasSkillMetric = properties.containsKey("requiredLevel") || properties.containsKey("level") || properties.containsKey("weight");
        if (hasSkillMetric || stored <= 0) return graphValue(graphType, properties);
        return stored;
    }

    private static String persistedNodeCategory(String graphType, String nodeType, Map<String, Object> properties, int value) {
        if (!"JOB".equals(graphType) || !isSkillCategory(nodeType)) return nodeType;
        if (!"SKILL".equals(nodeType)) return nodeType;
        return skillCategory(graphType, properties, value);
    }

    private static int symbolSize(Integer storedSize, String category, int value) {
        if (isSkillCategory(category)) {
            int derived = 28 + value / 4;
            return storedSize == null || storedSize <= 28 ? derived : Math.max(storedSize, derived);
        }
        return storedSize == null || storedSize <= 0 ? 62 : storedSize;
    }

    private static String skillCategory(String graphType, Map<String, Object> skill, int value) {
        if (!"JOB".equals(graphType)) return "SKILL";
        String importance = stringValue(skill.get("importance"), "").trim().toUpperCase();
        if ("CORE".equals(importance) || "核心要求".equals(importance)) return "CORE_SKILL";
        if ("IMPORTANT".equals(importance) || "重要要求".equals(importance)) return "IMPORTANT_SKILL";
        if ("BONUS".equals(importance) || "加分要求".equals(importance)) return "BONUS_SKILL";
        String type = stringValue(skill.get("skillType"), "").toLowerCase();
        if (type.contains("核心") || type.contains("必须") || type.contains("required")) return "CORE_SKILL";
        if (type.contains("加分") || type.contains("优先") || type.contains("preferred") || type.contains("bonus")) return "BONUS_SKILL";
        if (value >= 80) return "CORE_SKILL";
        if (value >= 60) return "IMPORTANT_SKILL";
        return "BONUS_SKILL";
    }

    private static boolean isSkillCategory(String category) {
        return "SKILL".equals(category)
                || "CORE_SKILL".equals(category)
                || "IMPORTANT_SKILL".equals(category)
                || "BASE_SKILL".equals(category)
                || "BONUS_SKILL".equals(category);
    }

    private static String importanceLabel(String nodeType) {
        return switch (nodeType) {
            case "CORE_SKILL" -> "核心要求";
            case "IMPORTANT_SKILL" -> "重要要求";
            case "BONUS_SKILL" -> "加分要求";
            case "BASE_SKILL" -> "基础要求";
            default -> "能力";
        };
    }

    private static String normalizeKey(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase();
        normalized = normalized.replaceAll("\\s+", "_");
        normalized = normalized.replaceAll("[^a-z0-9_\\u4e00-\\u9fa5]", "_");
        return "skill_" + normalized;
    }

    private static String stringValue(Object value, String fallback) {
        if (value == null) return fallback;
        String text = String.valueOf(value);
        return text.isBlank() ? fallback : text;
    }

    private static String categoryLabel(String name) {
        return switch (name) {
            case "PERSON" -> "人才";
            case "JOB" -> "岗位";
            case "SKILL" -> "技能";
            case "CORE_SKILL" -> "核心要求";
            case "IMPORTANT_SKILL" -> "重要要求";
            case "BASE_SKILL" -> "基础要求";
            case "BONUS_SKILL" -> "加分要求";
            case "PROJECT" -> "项目";
            case "EDUCATION" -> "学历";
            default -> name;
        };
    }
}
