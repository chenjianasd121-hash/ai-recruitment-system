package com.example.aimatch.service;

import com.example.aimatch.mapper.GraphEdgeMapper;
import com.example.aimatch.mapper.GraphNodeMapper;
import com.example.aimatch.pojo.entity.GraphEdge;
import com.example.aimatch.pojo.entity.GraphNode;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GraphBuildService {
    private final GraphNodeMapper nodes;
    private final GraphEdgeMapper edges;
    private final ObjectMapper mapper;

    public GraphBuildService(GraphNodeMapper nodes, GraphEdgeMapper edges, ObjectMapper mapper) {
        this.nodes = nodes;
        this.edges = edges;
        this.mapper = mapper;
    }

    @Transactional
    public void rebuildResumeGraph(Long resumeId, String rootName, String skillsJson) throws IOException {
        rebuildGraph("PERSON", "RESUME", resumeId, "person_" + resumeId, rootName, "掌握", skillsJson);
    }

    @Transactional
    public void rebuildJobGraph(Long jobId, String rootName, String skillsJson) throws IOException {
        rebuildGraph("JOB", "JOB", jobId, "job_" + jobId, rootName, "要求", skillsJson);
    }

    @Transactional
    public void deleteGraph(String ownerType, Long ownerId) {
        nodes.deleteByOwner(ownerType, ownerId);
        edges.deleteByOwner(ownerType, ownerId);
    }

    @Transactional
    public void rebuildGraph(String graphType, String ownerType, Long ownerId, String rootKey, String rootName, String edgeName, String skillsJson) throws IOException {
        nodes.deleteByOwner(ownerType, ownerId);
        edges.deleteByOwner(ownerType, ownerId);

        GraphNode root = new GraphNode();
        root.graphType = graphType;
        root.ownerType = ownerType;
        root.ownerId = ownerId;
        root.nodeKey = rootKey;
        root.nodeName = stringValue(rootName, "未命名图谱");
        root.nodeType = graphType;
        root.symbolSize = 62;
        root.graphValue = "JOB".equals(graphType) ? 100 : 1;
        root.propertiesJson = mapper.writeValueAsString(Map.of("kind", "ROOT"));
        root.createdAt = LocalDateTime.now();
        root.updatedAt = LocalDateTime.now();
        nodes.save(root);

        List<Object> skills = mapper.readValue(ResumeService.nullToEmptyJson(skillsJson), new TypeReference<List<Object>>() {});
        for (Object rawSkill : skills) {
            Map<String, Object> skill = skillMap(rawSkill);
            String skillName = skillName(skill);
            String skillKey = normalizeKey(skillName);
            int value = graphValue(graphType, skill);
            String nodeType = skillCategory(graphType, skill, value);
            Map<String, Object> properties = new LinkedHashMap<>(skill);
            if (!"JOB".equals(graphType)) {
                properties.remove("level");
                properties.remove("weight");
                properties.remove("requiredLevel");
            }
            properties.putIfAbsent("source", "skills_json");
            properties.putIfAbsent("importance", importanceLabel(nodeType));

            GraphNode node = new GraphNode();
            node.graphType = graphType;
            node.ownerType = ownerType;
            node.ownerId = ownerId;
            node.nodeKey = skillKey;
            node.nodeName = skillName;
            node.nodeType = nodeType;
            node.symbolSize = 28 + value / 4;
            node.graphValue = value;
            node.propertiesJson = mapper.writeValueAsString(properties);
            node.createdAt = LocalDateTime.now();
            node.updatedAt = LocalDateTime.now();
            nodes.save(node);

            GraphEdge edge = new GraphEdge();
            edge.graphType = graphType;
            edge.ownerType = ownerType;
            edge.ownerId = ownerId;
            edge.sourceNodeKey = rootKey;
            edge.targetNodeKey = skillKey;
            edge.edgeName = edgeName;
            edge.graphValue = value;
            edge.propertiesJson = mapper.writeValueAsString(Map.of("skillName", skillName, "importance", importanceLabel(nodeType)));
            edge.createdAt = LocalDateTime.now();
            edge.updatedAt = LocalDateTime.now();
            edges.save(edge);
        }
    }

    public List<GraphNode> findNodes(String ownerType, Long ownerId) {
        return nodes.findByOwner(ownerType, ownerId);
    }

    public List<GraphEdge> findEdges(String ownerType, Long ownerId) {
        return edges.findByOwner(ownerType, ownerId);
    }

    private static Map<String, Object> skillMap(Object rawSkill) {
        if (rawSkill instanceof Map<?, ?> rawMap) {
            Map<String, Object> skill = new LinkedHashMap<>();
            rawMap.forEach((key, value) -> skill.put(String.valueOf(key), value));
            return skill;
        }
        Map<String, Object> skill = new LinkedHashMap<>();
        skill.put("skillName", stringValue(rawSkill, "未命名技能"));
        return skill;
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
}
