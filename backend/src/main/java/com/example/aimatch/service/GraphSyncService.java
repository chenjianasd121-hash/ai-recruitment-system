package com.example.aimatch.service;

import com.example.aimatch.common.AppException;
import com.example.aimatch.mapper.EnterpriseMapper;
import com.example.aimatch.mapper.JobMapper;
import com.example.aimatch.mapper.ResumeMapper;
import com.example.aimatch.mapper.UserMapper;
import com.example.aimatch.pojo.entity.Enterprise;
import com.example.aimatch.pojo.entity.Job;
import com.example.aimatch.pojo.entity.Resume;
import com.example.aimatch.pojo.entity.User;
import com.example.aimatch.security.AuthSupport;
import com.example.aimatch.service.match.SkillNormalizer;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Result;
import org.neo4j.driver.Session;
import org.springframework.stereotype.Service;

@Service
public class GraphSyncService {
    private static final Map<String, String> SKILL_ABILITY_MAP = Map.ofEntries(
            Map.entry(normalizeText("Java"), "Java后端开发"),
            Map.entry(normalizeText("Spring Boot"), "Java后端开发"),
            Map.entry(normalizeText("SpringBoot"), "Java后端开发"),
            Map.entry(normalizeText("SpringBoot3"), "Java后端开发"),
            Map.entry(normalizeText("Spring"), "Java后端开发"),
            Map.entry(normalizeText("Spring MVC"), "Java后端开发"),
            Map.entry(normalizeText("SpringMVC"), "Java后端开发"),
            Map.entry(normalizeText("MyBatis"), "Java后端开发"),
            Map.entry(normalizeText("MyBatis-Plus"), "Java后端开发"),
            Map.entry(normalizeText("RESTful 接口开发"), "Java后端开发"),
            Map.entry(normalizeText("JWT"), "权限认证"),
            Map.entry(normalizeText("Maven"), "后端工程化"),
            Map.entry(normalizeText("Vue3"), "前端开发"),
            Map.entry(normalizeText("Vue"), "前端开发"),
            Map.entry(normalizeText("ElementPlus"), "前端开发"),
            Map.entry(normalizeText("Element Plus"), "前端开发"),
            Map.entry(normalizeText("JavaScript"), "前端开发"),
            Map.entry(normalizeText("TypeScript"), "前端开发"),
            Map.entry(normalizeText("CSS"), "前端开发"),
            Map.entry(normalizeText("HTML"), "前端开发"),
            Map.entry(normalizeText("Python"), "AI应用开发"),
            Map.entry(normalizeText("FastAPI"), "AI服务"),
            Map.entry(normalizeText("通义千问"), "大模型应用"),
            Map.entry(normalizeText("大模型"), "大模型应用"),
            Map.entry(normalizeText("大语言模型"), "大模型应用"),
            Map.entry(normalizeText("MySQL"), "数据库"),
            Map.entry(normalizeText("SQL"), "数据库"),
            Map.entry(normalizeText("达梦数据库"), "国产数据库"),
            Map.entry(normalizeText("达梦"), "国产数据库"),
            Map.entry(normalizeText("DM"), "国产数据库"),
            Map.entry(normalizeText("Docker"), "容器化部署"),
            Map.entry(normalizeText("Linux"), "运维部署"),
            Map.entry(normalizeText("Nginx"), "运维部署"),
            Map.entry(normalizeText("Neo4j"), "图数据库"),
            Map.entry(normalizeText("Cypher"), "图数据库"),
            Map.entry(normalizeText("国产化适配"), "国产化适配"),
            Map.entry(normalizeText("麒麟"), "国产化适配"),
            Map.entry(normalizeText("统信"), "国产化适配"),
            Map.entry(normalizeText("人大金仓"), "国产化适配")
    );

    private final Driver neo4jDriver;
    private final ResumeMapper resumes;
    private final UserMapper users;
    private final JobMapper jobs;
    private final EnterpriseMapper enterprises;
    private final ObjectMapper mapper;

    public GraphSyncService(Driver neo4jDriver, ResumeMapper resumes, UserMapper users, JobMapper jobs, EnterpriseMapper enterprises, ObjectMapper mapper) {
        this.neo4jDriver = neo4jDriver;
        this.resumes = resumes;
        this.users = users;
        this.jobs = jobs;
        this.enterprises = enterprises;
        this.mapper = mapper;
    }

    public Map<String, Object> syncResumeGraph(String auth, Long resumeId) throws IOException {
        return syncResumeGraph(auth, resumeId, false);
    }

    public Map<String, Object> syncResumeGraph(String auth, Long resumeId, boolean includeAbility) throws IOException {
        User user = AuthSupport.requireUser(auth, users);
        Resume resume = requireOwnedResume(user, resumeId);
        return syncResumeGraph(resume.id, includeAbility);
    }

    public Map<String, Object> syncResumeGraph(Long resumeId) throws IOException {
        return syncResumeGraph(resumeId, false);
    }

    public Map<String, Object> syncResumeGraph(Long resumeId, boolean includeAbility) throws IOException {
        Resume resume = resumes.findById(resumeId).orElseThrow(() -> new AppException(404, "简历不存在"));
        User user = users.findById(resume.userId).orElseThrow(() -> new AppException(404, "简历所属用户不存在"));
        String resumeNodeId = resumeNodeId(resume.id);
        String personNodeId = personNodeId(user.id);
        List<SkillData> skills = readSkills(resume.skillsJson);
        List<ProjectData> projects = readProjects(resume.id, resume.experiencesJson, skills);
        List<String> currentCities = readCities(resume.currentCity);
        List<String> expectedCities = readCities(resume.expectedCity);

        try (Session session = neo4jDriver.session()) {
            session.executeWrite(tx -> {
                cleanupResumeGraph(tx, resumeNodeId);
                tx.run("""
                                MERGE (person:Person {id: $personId})
                                SET person.userId = $userId,
                                    person.username = $username,
                                    person.displayName = $displayName,
                                    person.name = $personName,
                                    person.source = 'users',
                                    person.updatedAt = datetime()
                                MERGE (resume:Resume {id: $resumeId})
                                SET resume.resumeId = $rawResumeId,
                                    resume.userId = $userId,
                                    resume.name = $resumeName,
                                    resume.title = $resumeTitle,
                                    resume.versionNo = $versionNo,
                                    resume.documentId = $documentId,
                                    resume.educationLevel = $educationLevel,
                                    resume.major = $major,
                                    resume.expectedPosition = $expectedPosition,
                                    resume.workYears = $workYears,
                                    resume.ownerType = $resumeOwnerType,
                                    resume.includeInProfile = $includeInProfile,
                                    resume.source = 'resumes',
                                    resume.updatedAt = datetime()
                                MERGE (person)-[rel:HAS_RESUME]->(resume)
                                SET rel.updatedAt = datetime()
                                """,
                        params(
                                "personId", personNodeId,
                                "userId", user.id,
                                "username", value(user.username, ""),
                                "displayName", value(user.displayName, ""),
                                "personName", personName(user, resume),
                                "resumeId", resumeNodeId,
                                "rawResumeId", resume.id,
                                "resumeName", resumeName(resume),
                                "resumeTitle", value(resume.title, resumeName(resume)),
                                "versionNo", resume.versionNo,
                                "documentId", resume.documentId,
                                "educationLevel", value(resume.educationLevel, ""),
                                "major", value(resume.major, ""),
                                "expectedPosition", value(resume.expectedPosition, ""),
                                "workYears", resume.workYears,
                                "resumeOwnerType", ResumeService.resumeOwnerType(resume),
                                "includeInProfile", ResumeService.includeInProfile(resume)
                        ));

                for (SkillData skill : skills) {
                    tx.run("""
                                    MATCH (resume:Resume {id: $resumeId})
                                    MERGE (skill:Skill {id: $skillId})
                                    SET skill.name = $skillName,
                                        skill.normalizedName = $normalizedName,
                                        skill.canonicalName = $canonicalName,
                                        skill.canonicalKey = $canonicalKey,
                                        skill.skillType = $skillType,
                                        skill.evidence = $evidence,
                                        skill.evidenceCount = $evidenceCount,
                                        skill.sourceStatus = $sourceStatus,
                                        skill.source = 'resumes.skills_json',
                                        skill.updatedAt = datetime()
                                    REMOVE skill.level, skill.weight, skill.requiredLevel
                                    MERGE (resume)-[rel:HAS_SKILL]->(skill)
                                    SET rel.evidence = $evidence,
                                        rel.evidenceCount = $evidenceCount,
                                        rel.sourceStatus = $sourceStatus,
                                        rel.updatedAt = datetime()
                                    REMOVE rel.level, rel.weight, rel.requiredLevel
                                    """,
                            params(
                                    "resumeId", resumeNodeId,
                                    "skillId", skill.id(),
                                    "skillName", skill.name(),
                                    "normalizedName", normalizeText(skill.name()),
                                    "canonicalName", SkillNormalizer.canonical(skill.name()),
                                    "canonicalKey", SkillNormalizer.canonicalKey(skill.name()),
                                    "skillType", value(skill.properties().get("skillType"), ""),
                                    "evidence", value(skill.properties().get("evidence"), ""),
                                    "evidenceCount", value(skill.properties().get("evidence"), "").isBlank() ? 0 : 1,
                                    "sourceStatus", value(skill.properties().get("evidence"), "").isBlank() ? "UNSUPPORTED_CLAIM" : "RESUME_EXTRACTED"
                            ));
                    mergeSkillAbility(tx, skill.name());
                }

                for (ProjectData project : projects) {
                    tx.run("""
                                    MATCH (resume:Resume {id: $resumeId})
                                    MERGE (project:Project {id: $projectId})
                                    SET project.name = $projectName,
                                        project.description = $description,
                                        project.role = $role,
                                        project.source = 'resumes.experiences_json',
                                        project.updatedAt = datetime()
                                    MERGE (resume)-[rel:HAS_PROJECT]->(project)
                                    SET rel.updatedAt = datetime()
                                    """,
                            params(
                                    "resumeId", resumeNodeId,
                                    "projectId", project.id(),
                                    "projectName", project.name(),
                                    "description", project.description(),
                                    "role", value(project.properties().get("role"), "")
                            ));
                    for (String skillName : project.usedSkills()) {
                        tx.run("""
                                        MATCH (project:Project {id: $projectId})
                                        MERGE (skill:Skill {id: $skillId})
                                        SET skill.name = $skillName,
                                            skill.normalizedName = $normalizedName,
                                            skill.canonicalName = $canonicalName,
                                            skill.canonicalKey = $canonicalKey,
                                            skill.source = coalesce(skill.source, 'resumes.experiences_json'),
                                            skill.updatedAt = datetime()
                                        MERGE (project)-[rel:USED_SKILL]->(skill)
                                        SET rel.source = 'resumes.experiences_json',
                                            rel.updatedAt = datetime()
                                        """,
                                params(
                                        "projectId", project.id(),
                                        "skillId", skillNodeId(skillName),
                                        "skillName", skillName,
                                        "normalizedName", normalizeText(skillName),
                                        "canonicalName", SkillNormalizer.canonical(skillName),
                                        "canonicalKey", SkillNormalizer.canonicalKey(skillName)
                                    ));
                        mergeSkillAbility(tx, skillName);
                    }
                }

                for (String city : currentCities) {
                    mergeCity(tx, resumeNodeId, city, "CURRENT_CITY");
                }
                for (String city : expectedCities) {
                    mergeCity(tx, resumeNodeId, city, "EXPECT_CITY");
                }
                return null;
            });
        }
        return getResumeGraph(resumeId, true, includeAbility);
    }

    public Map<String, Object> getResumeGraph(Long resumeId) {
        return getResumeGraph(resumeId, false, false);
    }

    public Map<String, Object> getResumeGraph(String auth, Long resumeId) {
        return getResumeGraph(auth, resumeId, false);
    }

    public Map<String, Object> getResumeGraph(String auth, Long resumeId, boolean includeAbility) {
        User user = AuthSupport.requireUser(auth, users);
        Resume resume = requireOwnedResume(user, resumeId);
        if (includeAbility) {
            try {
                ensureResumeSynced(resume, true);
            } catch (IOException ex) {
                throw new AppException(1004, "图谱同步失败");
            }
        }
        return getResumeGraph(resume.id, false, includeAbility);
    }

    public Map<String, Object> getCurrentPersonGraph(String auth) {
        return getCurrentPersonGraph(auth, false);
    }

    public Map<String, Object> getCurrentPersonGraph(String auth, boolean includeAbility) {
        User user = AuthSupport.requireUser(auth, users);
        List<Resume> userResumes = resumes.findProfileIncludedByUserId(user.id);
        if (userResumes.isEmpty()) {
            throw new AppException(404, "暂无可纳入综合图谱的本人简历");
        }
        userResumes.forEach(resume -> {
            try {
                ensureResumeSynced(resume, includeAbility);
            } catch (IOException ex) {
                throw new AppException(1004, "图谱同步失败");
            }
        });
        String personNodeId = personNodeId(user.id);
        List<String> resumeNodeIds = userResumes.stream().map(resume -> resumeNodeId(resume.id)).toList();
        Map<String, Object> graphParams = Map.of("personId", personNodeId, "resumeIds", resumeNodeIds);
        try (Session session = neo4jDriver.session()) {
            Result nodesResult = session.run("""
                            MATCH (node:Person {id: $personId})
                            RETURN node.id AS id,
                                   coalesce(node.name, node.displayName, node.username, node.id) AS name,
                                   labels(node)[0] AS category,
                                   properties(node) AS properties,
                                   0 AS weight
                            UNION
                            MATCH (:Person {id: $personId})-[:HAS_RESUME]->(node:Resume)
                            WHERE node.id IN $resumeIds
                            RETURN node.id AS id,
                                   coalesce(node.name, node.displayName, node.title, node.requirementText, node.id) AS name,
                                   labels(node)[0] AS category,
                                   properties(node) AS properties,
                                   0 AS weight
                            UNION
                            MATCH (:Person {id: $personId})-[:HAS_RESUME]->(resume:Resume)-->(node)
                            WHERE resume.id IN $resumeIds
                            RETURN node.id AS id,
                                   coalesce(node.name, node.displayName, node.title, node.requirementText, node.id) AS name,
                                   labels(node)[0] AS category,
                                   properties(node) AS properties,
                                   0 AS weight
                            UNION
                            MATCH (:Person {id: $personId})-[:HAS_RESUME]->(resume:Resume)-[:HAS_PROJECT]->(:Project)-[:USED_SKILL]->(node:Skill)
                            WHERE resume.id IN $resumeIds
                            RETURN node.id AS id,
                                   coalesce(node.name, node.displayName, node.title, node.requirementText, node.id) AS name,
                                   labels(node)[0] AS category,
                                   properties(node) AS properties,
                                   0 AS weight
                            """, graphParams);
            Result linksResult = session.run("""
                            MATCH (:Person {id: $personId})-[rel:HAS_RESUME]->(resume:Resume)
                            WHERE resume.id IN $resumeIds
                            RETURN startNode(rel).id AS source,
                                   resume.id AS target,
                                   type(rel) AS type
                            UNION
                            MATCH (:Person {id: $personId})-[:HAS_RESUME]->(resume:Resume)-[rel]->(target)
                            WHERE resume.id IN $resumeIds
                            RETURN startNode(rel).id AS source,
                                   target.id AS target,
                                   type(rel) AS type
                            UNION
                            MATCH (:Person {id: $personId})-[:HAS_RESUME]->(resume:Resume)-[:HAS_PROJECT]->(:Project)-[rel:USED_SKILL]->(skill:Skill)
                            WHERE resume.id IN $resumeIds
                            RETURN startNode(rel).id AS source,
                                   skill.id AS target,
                                   type(rel) AS type
                            """, graphParams);
            List<Map<String, Object>> linkRows = new ArrayList<>(linksResult.list(row -> link(row.get("source").isNull() ? "" : row.get("source").asString(),
                    row.get("target").isNull() ? "" : row.get("target").asString(),
                    row.get("type").isNull() ? "" : row.get("type").asString())));
            if (includeAbility) {
                Result abilityLinksResult = session.run("""
                                MATCH (:Person {id: $personId})-[:HAS_RESUME]->(resume:Resume)
                                WHERE resume.id IN $resumeIds
                                MATCH (resume)-[:HAS_SKILL|HAS_PROJECT|USED_SKILL*1..2]->(skill:Skill)-[rel:BELONGS_TO]->(ability:Ability)
                                RETURN skill.id AS source,
                                       ability.id AS target,
                                       type(rel) AS type
                                """, graphParams);
                linkRows.addAll(abilityLinksResult.list(row -> link(row.get("source").isNull() ? "" : row.get("source").asString(),
                        row.get("target").isNull() ? "" : row.get("target").asString(),
                        row.get("type").isNull() ? "" : row.get("type").asString())));
            }
            List<Map<String, Object>> links = linkRows.stream()
                    .filter(link -> !String.valueOf(link.get("source")).isBlank() && !String.valueOf(link.get("target")).isBlank())
                    .distinct()
                    .toList();
            Map<String, Integer> skillWeights = skillWeights(links);
            List<Map<String, Object>> nodeRows = new ArrayList<>(nodesResult.list(row -> {
                Map<String, Object> properties = row.get("properties").isNull() ? Map.of() : row.get("properties").asMap();
                String category = normalizeCategory(row.get("category").isNull() ? "" : row.get("category").asString());
                int value = nodeValue(category, properties);
                Map<String, Object> node = new LinkedHashMap<>();
                String id = row.get("id").isNull() ? "" : row.get("id").asString();
                node.put("id", id);
                node.put("name", row.get("name").isNull() ? "未命名节点" : row.get("name").asString());
                node.put("category", category);
                node.put("label", categoryLabel(category));
                node.put("value", value);
                node.put("weight", skillWeights.getOrDefault(id, 1));
                node.put("importance", aggregateImportance(category));
                node.put("symbolSize", aggregateNodeSize(category, skillWeights.getOrDefault(id, 1)));
                node.put("draggable", true);
                node.put("properties", properties);
                return node;
            }));
            if (includeAbility) {
                Result abilityNodesResult = session.run("""
                                MATCH (:Person {id: $personId})-[:HAS_RESUME]->(resume:Resume)
                                WHERE resume.id IN $resumeIds
                                MATCH (resume)-[:HAS_SKILL|HAS_PROJECT|USED_SKILL*1..2]->(:Skill)-[:BELONGS_TO]->(node:Ability)
                                RETURN node.id AS id,
                                       coalesce(node.name, node.displayName, node.title, node.requirementText, node.id) AS name,
                                       labels(node)[0] AS category,
                                       properties(node) AS properties,
                                       0 AS weight
                                """, graphParams);
                nodeRows.addAll(abilityNodesResult.list(row -> {
                    Map<String, Object> properties = row.get("properties").isNull() ? Map.of() : row.get("properties").asMap();
                    String category = normalizeCategory(row.get("category").isNull() ? "" : row.get("category").asString());
                    int value = nodeValue(category, properties);
                    Map<String, Object> node = new LinkedHashMap<>();
                    String id = row.get("id").isNull() ? "" : row.get("id").asString();
                    node.put("id", id);
                    node.put("name", row.get("name").isNull() ? "未命名节点" : row.get("name").asString());
                    node.put("category", category);
                    node.put("label", categoryLabel(category));
                    node.put("value", value);
                    node.put("weight", 1);
                    node.put("importance", aggregateImportance(category));
                    node.put("symbolSize", aggregateNodeSize(category, 1));
                    node.put("draggable", true);
                    node.put("properties", properties);
                    return node;
                }));
            }
            List<Map<String, Object>> nodes = dedupeNodes(nodeRows);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("synced", true);
            result.put("graphType", "PERSON");
            result.put("ownerType", "PERSON");
            result.put("ownerId", user.id);
            result.put("rootId", personNodeId);
            result.put("rootName", personName(user, userResumes.get(0)));
            result.put("nodes", nodes);
            result.put("links", links);
            result.put("categories", graphCategories(includeAbility));
            result.put("includeAbility", includeAbility);
            result.put("summary", aggregateSummary(nodes, links));
            result.put("updatedAt", userResumes.stream().map(resume -> resume.updatedAt).filter(value -> value != null).findFirst().orElse(null));
            return result;
        }
    }

    public Map<String, Object> syncJobGraph(String auth, Long jobId) throws IOException {
        User user = AuthSupport.requireUser(auth, users);
        Job job = requireOwnedJob(user, jobId);
        Enterprise enterprise = enterprises.findById(job.enterpriseId).orElseThrow(() -> new AppException(404, "企业信息不存在"));
        return syncJobGraph(job, enterprise);
    }

    public Map<String, Object> syncJobGraph(Long jobId) throws IOException {
        Job job = jobs.findById(jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        if (isDeletedJob(job)) {
            deleteJobGraph(jobId);
            return Map.of("synced", false, "deleted", true, "jobId", jobId);
        }
        Enterprise enterprise = enterprises.findById(job.enterpriseId).orElseThrow(() -> new AppException(404, "企业信息不存在"));
        return syncJobGraph(job, enterprise);
    }

    public Map<String, Object> getJobGraph(String auth, Long jobId) {
        User user = AuthSupport.requireUser(auth, users);
        Job job = requireOwnedJob(user, jobId);
        Enterprise enterprise = enterprises.findById(job.enterpriseId).orElseThrow(() -> new AppException(404, "企业信息不存在"));
        ensureJobSynced(job, enterprise);
        return getJobGraph(job, enterprise);
    }

    public Map<String, Object> getCurrentCompanyGraph(String auth) {
        User user = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(user, "ENTERPRISE");
        Enterprise enterprise = enterprises.findByUserId(user.id).orElseThrow(() -> new AppException(404, "企业信息不存在"));
        List<Job> companyJobs = jobs.findActiveByEnterpriseId(enterprise.id);
        if (companyJobs.isEmpty()) {
            throw new AppException(404, "请先上传或发布岗位");
        }
        companyJobs.forEach(job -> ensureJobSynced(job, enterprise));
        String companyNodeId = companyNodeId(enterprise.id);
        List<String> jobNodeIds = companyJobs.stream().map(job -> jobNodeId(job.id)).toList();
        Map<String, Object> graphParams = Map.of("companyId", companyNodeId, "jobIds", jobNodeIds);
        try (Session session = neo4jDriver.session()) {
            Result nodesResult = session.run("""
                            MATCH (node:Company {id: $companyId})
                            RETURN node.id AS id,
                                   coalesce(node.name, node.enterpriseName, node.id) AS name,
                                   labels(node)[0] AS category,
                                   properties(node) AS properties
                            UNION
                            MATCH (:Company {id: $companyId})-[:PUBLISHES]->(node:Job)
                            WHERE node.id IN $jobIds
                            RETURN node.id AS id,
                                   coalesce(node.name, node.jobName, node.id) AS name,
                                   labels(node)[0] AS category,
                                   properties(node) AS properties
                            UNION
                            MATCH (:Company {id: $companyId})-[:PUBLISHES]->(job:Job)-[]->(node)
                            WHERE job.id IN $jobIds
                            RETURN node.id AS id,
                                   coalesce(node.name, node.displayName, node.title, node.requirementText, node.id) AS name,
                                   labels(node)[0] AS category,
                                   properties(node) AS properties
                            """, graphParams);
            Result linksResult = session.run("""
                            MATCH (:Company {id: $companyId})-[rel:PUBLISHES]->(job:Job)
                            WHERE job.id IN $jobIds
                            RETURN startNode(rel).id AS source,
                                   job.id AS target,
                                   type(rel) AS type
                            UNION
                            MATCH (:Company {id: $companyId})-[:PUBLISHES]->(job:Job)-[rel]->(target)
                            WHERE job.id IN $jobIds
                            RETURN startNode(rel).id AS source,
                                   target.id AS target,
                                   type(rel) AS type
                            """, graphParams);
            List<Map<String, Object>> links = linksResult.list(row -> link(
                            row.get("source").isNull() ? "" : row.get("source").asString(),
                            row.get("target").isNull() ? "" : row.get("target").asString(),
                            row.get("type").isNull() ? "" : row.get("type").asString()))
                    .stream()
                    .filter(link -> !String.valueOf(link.get("source")).isBlank() && !String.valueOf(link.get("target")).isBlank())
                    .distinct()
                    .toList();
            Map<String, Integer> weights = jobSkillWeights(links);
            List<Map<String, Object>> nodes = dedupeNodes(nodesResult.list(row -> companyNode(row, companyImportance(row), weights)));
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("synced", true);
            result.put("graphType", "COMPANY");
            result.put("ownerType", "COMPANY");
            result.put("ownerId", enterprise.id);
            result.put("rootId", companyNodeId);
            result.put("rootName", value(enterprise.enterpriseName, "未命名企业"));
            result.put("nodes", nodes);
            result.put("links", links);
            result.put("categories", companyGraphCategories());
            result.put("summary", companyGraphSummary(nodes, links, enterprise));
            result.put("updatedAt", enterprise.updatedAt);
            return result;
        }
    }

    public void deleteJobGraph(Long jobId) {
        String jobNodeId = jobNodeId(jobId);
        try (Session session = neo4jDriver.session()) {
            session.executeWrite(tx -> {
                tx.run("""
                                MATCH (job:Job {id: $jobId})
                                DETACH DELETE job
                                """, Map.of("jobId", jobNodeId));
                return null;
            });
        }
    }

    private Map<String, Object> syncJobGraph(Job job, Enterprise enterprise) throws IOException {
        String jobNodeId = jobNodeId(job.id);
        String companyNodeId = companyNodeId(enterprise.id);
        List<SkillData> skills = readSkills(job.skillsJson);
        List<String> cities = readCities(job.city);
        String direction = value(job.jobType, jobDirection(job));
        try (Session session = neo4jDriver.session()) {
            session.executeWrite(tx -> {
                cleanupJobGraph(tx, jobNodeId);
                tx.run("""
                                MERGE (company:Company {id: $companyId})
                                SET company.companyId = $rawCompanyId,
                                    company.name = $companyName,
                                    company.enterpriseName = $companyName,
                                    company.industry = $industry,
                                    company.city = $companyCity,
                                    company.source = 'enterprises',
                                    company.updatedAt = datetime()
                                MERGE (job:Job {id: $jobId})
                                SET job.jobId = $rawJobId,
                                    job.name = $jobName,
                                    job.jobName = $jobName,
                                    job.enterpriseId = $rawCompanyId,
                                    job.companyName = $companyName,
                                    job.city = $city,
                                    job.direction = $direction,
                                    job.status = $status,
                                    job.parseStatus = $parseStatus,
                                    job.versionNo = $versionNo,
                                    job.source = 'jobs',
                                    job.updatedAt = datetime()
                                MERGE (company)-[rel:PUBLISHES]->(job)
                                SET rel.updatedAt = datetime()
                                """,
                        params(
                                "companyId", companyNodeId,
                                "rawCompanyId", enterprise.id,
                                "companyName", value(enterprise.enterpriseName, "未命名企业"),
                                "industry", value(enterprise.industry, ""),
                                "companyCity", value(enterprise.city, ""),
                                "jobId", jobNodeId,
                                "rawJobId", job.id,
                                "jobName", value(job.jobName, "未命名岗位"),
                                "city", value(job.city, ""),
                                "direction", direction,
                                "status", value(job.status, "OPEN"),
                                "parseStatus", value(job.parseStatus, "PARSED"),
                                "versionNo", job.versionNo == null ? 1 : job.versionNo
                        ));
                if (!direction.isBlank()) {
                    mergeJobAbility(tx, jobNodeId, direction);
                }
                for (SkillData skill : skills) {
                    String relationType = isBonusSkill(skill) ? "PREFERS_SKILL" : "REQUIRES_SKILL";
                    mergeJobSkill(tx, jobNodeId, skill, relationType);
                    mergeSkillAbility(tx, skill.name());
                }
                for (String city : cities) {
                    mergeJobCity(tx, jobNodeId, city);
                }
                return null;
            });
        }
        return getJobGraph(job, enterprise);
    }

    private Map<String, Object> getJobGraph(Job job, Enterprise enterprise) {
        String jobNodeId = jobNodeId(job.id);
        try (Session session = neo4jDriver.session()) {
            Result nodesResult = session.run("""
                            MATCH (node:Job {id: $jobId})
                            RETURN node.id AS id,
                                   coalesce(node.name, node.jobName, node.id) AS name,
                                   labels(node)[0] AS category,
                                   properties(node) AS properties
                            UNION
                            MATCH (:Job {id: $jobId})<-[:PUBLISHES]-(node:Company)
                            RETURN node.id AS id,
                                   coalesce(node.name, node.enterpriseName, node.id) AS name,
                                   labels(node)[0] AS category,
                                   properties(node) AS properties
                            UNION
                            MATCH (:Job {id: $jobId})-->(node)
                            RETURN node.id AS id,
                                   coalesce(node.name, node.displayName, node.title, node.requirementText, node.id) AS name,
                                   labels(node)[0] AS category,
                                   properties(node) AS properties
                            """, Map.of("jobId", jobNodeId));
            Result linksResult = session.run("""
                            MATCH (company:Company)-[rel:PUBLISHES]->(:Job {id: $jobId})
                            RETURN company.id AS source,
                                   endNode(rel).id AS target,
                                   type(rel) AS type
                            UNION
                            MATCH (:Job {id: $jobId})-[rel]->(target)
                            RETURN startNode(rel).id AS source,
                                   target.id AS target,
                                   type(rel) AS type
                            """, Map.of("jobId", jobNodeId));
            List<Map<String, Object>> links = linksResult.list(row -> link(
                            row.get("source").isNull() ? "" : row.get("source").asString(),
                            row.get("target").isNull() ? "" : row.get("target").asString(),
                            row.get("type").isNull() ? "" : row.get("type").asString()))
                    .stream()
                    .filter(link -> !String.valueOf(link.get("source")).isBlank() && !String.valueOf(link.get("target")).isBlank())
                    .distinct()
                    .toList();
            List<Map<String, Object>> nodes = dedupeNodes(nodesResult.list(row -> companyNode(row, singleJobImportance(row), Map.of())));
            Map<String, Object> root = nodes.stream().filter(node -> "JOB".equals(node.get("category"))).findFirst().orElse(Map.of());
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("jobId", job.id);
            result.put("synced", true);
            result.put("graphType", "JOB");
            result.put("ownerType", "JOB");
            result.put("ownerId", job.id);
            result.put("rootId", root.getOrDefault("id", jobNodeId));
            result.put("rootName", root.getOrDefault("name", value(job.jobName, "未命名岗位")));
            result.put("nodes", nodes);
            result.put("links", links);
            result.put("categories", companyGraphCategories());
            result.put("summary", jobGraphSummary(nodes, links, job, enterprise));
            result.put("updatedAt", job.updatedAt == null ? job.createdAt : job.updatedAt);
            return result;
        }
    }

    private void ensureJobSynced(Job job, Enterprise enterprise) {
        String jobNodeId = jobNodeId(job.id);
        boolean shouldSync;
        try (Session session = neo4jDriver.session()) {
            Result result = session.run("MATCH (job:Job {id: $jobId}) RETURN job.id AS id", Map.of("jobId", jobNodeId));
            shouldSync = !result.hasNext();
            if (!shouldSync) {
                Result canonicalResult = session.run("""
                                MATCH (job:Job {id: $jobId})-[:REQUIRES_SKILL|PREFERS_SKILL]->(skill:Skill)
                                WHERE skill.canonicalKey IS NULL
                                RETURN 1 AS ok
                                LIMIT 1
                                """, Map.of("jobId", jobNodeId));
                shouldSync = canonicalResult.hasNext();
            }
        }
        if (shouldSync) {
            try {
                syncJobGraph(job, enterprise);
            } catch (IOException ex) {
                throw new AppException(1004, "岗位图谱同步失败");
            }
        }
    }

    private void cleanupJobGraph(org.neo4j.driver.TransactionContext tx, String jobNodeId) {
        tx.run("""
                        MATCH (job:Job {id: $jobId})-[rel:PUBLISHES|REQUIRES_SKILL|PREFERS_SKILL|LOCATED_IN|BELONGS_TO]-()
                        DELETE rel
                        """, Map.of("jobId", jobNodeId));
    }

    private Job requireOwnedJob(User user, Long jobId) {
        Job job = jobs.findById(jobId).orElseThrow(() -> new AppException(404, "职位不存在"));
        if (isDeletedJob(job)) throw new AppException(404, "职位不存在");
        if ("ADMIN".equals(user.userRole)) return job;
        AuthSupport.requireRole(user, "ENTERPRISE");
        Enterprise enterprise = enterprises.findByUserId(user.id).orElseThrow(() -> new AppException(404, "企业信息不存在"));
        if (!enterprise.id.equals(job.enterpriseId)) {
            throw new AppException(403, "无权限访问该岗位");
        }
        return job;
    }

    private void mergeJobSkill(org.neo4j.driver.TransactionContext tx, String jobNodeId, SkillData skill, String relationType) {
        String cypher = "PREFERS_SKILL".equals(relationType)
                ? """
                MATCH (job:Job {id: $jobId})
                MERGE (skill:Skill {id: $skillId})
                SET skill.name = $skillName,
                    skill.normalizedName = $normalizedName,
                    skill.canonicalName = $canonicalName,
                    skill.canonicalKey = $canonicalKey,
                    skill.source = 'jobs.skills_json',
                    skill.updatedAt = datetime()
                MERGE (job)-[rel:PREFERS_SKILL]->(skill)
                SET rel.weight = $weight,
                    rel.requiredLevel = $requiredLevel,
                    rel.updatedAt = datetime()
                """
                : """
                MATCH (job:Job {id: $jobId})
                MERGE (skill:Skill {id: $skillId})
                SET skill.name = $skillName,
                    skill.normalizedName = $normalizedName,
                    skill.canonicalName = $canonicalName,
                    skill.canonicalKey = $canonicalKey,
                    skill.source = 'jobs.skills_json',
                    skill.updatedAt = datetime()
                MERGE (job)-[rel:REQUIRES_SKILL]->(skill)
                SET rel.weight = $weight,
                    rel.requiredLevel = $requiredLevel,
                    rel.updatedAt = datetime()
                """;
        tx.run(cypher, params(
                "jobId", jobNodeId,
                "skillId", skill.id(),
                "skillName", skill.name(),
                "normalizedName", normalizeText(skill.name()),
                "canonicalName", SkillNormalizer.canonical(skill.name()),
                "canonicalKey", SkillNormalizer.canonicalKey(skill.name()),
                "weight", intValue(skill.properties().get("weight"), 20),
                "requiredLevel", intValue(skill.properties().get("requiredLevel"), 70)
        ));
    }

    private void mergeJobAbility(org.neo4j.driver.TransactionContext tx, String jobNodeId, String abilityName) {
        tx.run("""
                        MATCH (job:Job {id: $jobId})
                        MERGE (ability:Ability {id: $abilityId})
                        SET ability.name = $abilityName,
                            ability.source = 'jobs.direction',
                            ability.updatedAt = datetime()
                        MERGE (job)-[rel:BELONGS_TO]->(ability)
                        SET rel.updatedAt = datetime()
                        """, params("jobId", jobNodeId, "abilityId", abilityNodeId(abilityName), "abilityName", abilityName));
    }

    private void mergeSkillToAbility(org.neo4j.driver.TransactionContext tx, String skillName, String abilityName) {
        tx.run("""
                        MATCH (skill:Skill {id: $skillId})
                        MERGE (ability:Ability {id: $abilityId})
                        SET ability.name = $abilityName,
                            ability.updatedAt = datetime()
                        MERGE (skill)-[rel:BELONGS_TO]->(ability)
                        SET rel.updatedAt = datetime()
                        """, params("skillId", skillNodeId(skillName), "abilityId", abilityNodeId(abilityName), "abilityName", abilityName));
    }

    private void mergeJobCity(org.neo4j.driver.TransactionContext tx, String jobNodeId, String city) {
        tx.run("""
                        MATCH (job:Job {id: $jobId})
                        MERGE (city:City {id: $cityId})
                        SET city.name = $cityName,
                            city.source = 'jobs.city',
                            city.updatedAt = datetime()
                        MERGE (job)-[rel:LOCATED_IN]->(city)
                        SET rel.updatedAt = datetime()
                        """, params("jobId", jobNodeId, "cityName", city, "cityId", cityNodeId(city)));
    }

    private Map<String, Object> companyNode(org.neo4j.driver.Record row, String importance, Map<String, Integer> weights) {
        Map<String, Object> properties = row.get("properties").isNull() ? Map.of() : row.get("properties").asMap();
        String category = normalizeCategory(row.get("category").isNull() ? "" : row.get("category").asString());
        String id = row.get("id").isNull() ? "" : row.get("id").asString();
        int weight = weights.getOrDefault(id, 1);
        int value = nodeValue(category, properties);
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("id", id);
        node.put("name", row.get("name").isNull() ? "未命名节点" : row.get("name").asString());
        node.put("category", category);
        node.put("label", categoryLabel(category));
        node.put("value", value);
        node.put("weight", weight);
        node.put("importance", importance);
        node.put("symbolSize", companyNodeSize(category, importance, weight));
        node.put("draggable", true);
        node.put("properties", properties);
        return node;
    }

    private static String singleJobImportance(org.neo4j.driver.Record row) {
        String category = normalizeCategory(row.get("category").isNull() ? "" : row.get("category").asString());
        if ("JOB".equals(category)) return "primary";
        if ("COMPANY".equals(category)) return "secondary";
        return "normal";
    }

    private static String companyImportance(org.neo4j.driver.Record row) {
        String category = normalizeCategory(row.get("category").isNull() ? "" : row.get("category").asString());
        if ("COMPANY".equals(category)) return "primary";
        if ("JOB".equals(category)) return "secondary";
        return "normal";
    }

    private static Map<String, Integer> jobSkillWeights(List<Map<String, Object>> links) {
        Map<String, Set<String>> jobIdsBySkill = new LinkedHashMap<>();
        for (Map<String, Object> link : links) {
            if (!Set.of("REQUIRES_SKILL", "PREFERS_SKILL").contains(String.valueOf(link.get("type")))) continue;
            String skillId = String.valueOf(link.get("target"));
            String jobId = String.valueOf(link.get("source"));
            jobIdsBySkill.computeIfAbsent(skillId, ignored -> new LinkedHashSet<>()).add(jobId);
        }
        Map<String, Integer> weights = new LinkedHashMap<>();
        jobIdsBySkill.forEach((skillId, jobIds) -> weights.put(skillId, Math.max(1, jobIds.size())));
        return weights;
    }

    private static int companyNodeSize(String category, String importance, int weight) {
        if ("primary".equals(importance)) return 74;
        if ("secondary".equals(importance)) return 52;
        return switch (normalizeCategory(category)) {
            case "SKILL" -> 34 + Math.min(24, Math.max(1, weight) * 6);
            case "ABILITY" -> 44;
            case "CITY" -> 40;
            default -> 38;
        };
    }

    private static boolean isBonusSkill(SkillData skill) {
        String importance = value(skill.properties().get("importance"), "").toUpperCase();
        String skillType = value(skill.properties().get("skillType"), "").toLowerCase();
        return "BONUS".equals(importance) || skillType.contains("加分") || skillType.contains("优先") || skillType.contains("bonus");
    }

    private static boolean isDeletedJob(Job job) {
        return job.deleted != null && job.deleted != 0 || "DELETED".equalsIgnoreCase(value(job.status, ""));
    }

    private static String jobDirection(Job job) {
        String text = (value(job.jobName, "") + " " + value(job.requirements, "") + " " + value(job.skillsJson, "")).toLowerCase();
        if (text.contains("前端") || text.contains("vue") || text.contains("react")) return "前端开发";
        if (text.contains("ai") || text.contains("大模型") || text.contains("python")) return "AI应用开发";
        if (text.contains("测试")) return "测试工程";
        if (text.contains("产品")) return "产品经理";
        return "后端开发";
    }

    private static Map<String, Object> jobGraphSummary(List<Map<String, Object>> nodes, List<Map<String, Object>> links, Job job, Enterprise enterprise) {
        Map<String, Object> summary = companyBaseSummary(nodes, links);
        summary.put("jobName", value(job.jobName, "未命名岗位"));
        summary.put("companyName", value(enterprise.enterpriseName, "未命名企业"));
        summary.put("city", value(job.city, ""));
        summary.put("parseStatus", value(job.parseStatus, "PARSED"));
        summary.put("updatedAt", job.updatedAt == null ? job.createdAt : job.updatedAt);
        return summary;
    }

    private static Map<String, Object> companyGraphSummary(List<Map<String, Object>> nodes, List<Map<String, Object>> links, Enterprise enterprise) {
        Map<String, Object> summary = companyBaseSummary(nodes, links);
        summary.put("companyName", value(enterprise.enterpriseName, "未命名企业"));
        summary.put("industry", value(enterprise.industry, ""));
        return summary;
    }

    private static Map<String, Object> companyBaseSummary(List<Map<String, Object>> nodes, List<Map<String, Object>> links) {
        long jobCount = nodes.stream().filter(node -> "JOB".equals(node.get("category"))).count();
        long skillCount = nodes.stream().filter(node -> "SKILL".equals(node.get("category"))).count();
        long cityCount = nodes.stream().filter(node -> "CITY".equals(node.get("category"))).count();
        long abilityCount = nodes.stream().filter(node -> "ABILITY".equals(node.get("category"))).count();
        List<String> coreSkills = nodes.stream()
                .filter(node -> "SKILL".equals(node.get("category")))
                .sorted((left, right) -> Integer.compare(intValue(right.get("weight"), 1), intValue(left.get("weight"), 1)))
                .limit(5)
                .map(node -> String.valueOf(node.get("name")))
                .toList();
        List<String> coreAbilities = nodes.stream()
                .filter(node -> "ABILITY".equals(node.get("category")))
                .limit(5)
                .map(node -> String.valueOf(node.get("name")))
                .toList();
        long requiredSkillCount = links.stream().filter(link -> "REQUIRES_SKILL".equals(link.get("type"))).count();
        long bonusSkillCount = links.stream().filter(link -> "PREFERS_SKILL".equals(link.get("type"))).count();
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("jobCount", jobCount);
        summary.put("skillCount", skillCount);
        summary.put("cityCount", cityCount);
        summary.put("abilityCount", abilityCount);
        summary.put("requiredSkillCount", requiredSkillCount);
        summary.put("bonusSkillCount", bonusSkillCount);
        summary.put("coreSkills", coreSkills);
        summary.put("coreAbilities", coreAbilities);
        summary.put("nodeCount", nodes.size());
        summary.put("linkCount", links.size());
        return summary;
    }

    private static List<Map<String, Object>> companyGraphCategories() {
        return List.of(category("COMPANY"), category("JOB"), category("SKILL"), category("ABILITY"), category("CITY"));
    }

    private void ensureResumeSynced(Resume resume) throws IOException {
        ensureResumeSynced(resume, false);
    }

    private void ensureResumeSynced(Resume resume, boolean includeAbility) throws IOException {
        String resumeNodeId = resumeNodeId(resume.id);
        boolean shouldSync = false;
        try (Session session = neo4jDriver.session()) {
            Result result = session.run("MATCH (resume:Resume {id: $resumeId}) RETURN resume.id AS id", Map.of("resumeId", resumeNodeId));
            shouldSync = !result.hasNext();
            if (!shouldSync) {
                Result canonicalResult = session.run("""
                                MATCH (resume:Resume {id: $resumeId})-[:HAS_SKILL|HAS_PROJECT|USED_SKILL*1..2]->(skill:Skill)
                                WHERE skill.canonicalKey IS NULL
                                RETURN 1 AS ok
                                LIMIT 1
                                """, Map.of("resumeId", resumeNodeId));
                shouldSync = canonicalResult.hasNext();
            }
            if (!shouldSync) {
                Result legacyScoreResult = session.run("""
                                MATCH (resume:Resume {id: $resumeId})-[rel:HAS_SKILL]->(skill:Skill)
                                WHERE skill.level IS NOT NULL
                                   OR skill.weight IS NOT NULL
                                   OR skill.requiredLevel IS NOT NULL
                                   OR rel.level IS NOT NULL
                                   OR rel.weight IS NOT NULL
                                   OR rel.requiredLevel IS NOT NULL
                                RETURN 1 AS ok
                                LIMIT 1
                                """, Map.of("resumeId", resumeNodeId));
                shouldSync = legacyScoreResult.hasNext();
            }
            if (!shouldSync && includeAbility && resumeHasClassifiableSkill(resume)) {
                Result abilityResult = session.run("""
                                MATCH (resume:Resume {id: $resumeId})-[:HAS_SKILL|HAS_PROJECT|USED_SKILL*1..2]->(:Skill)-[:BELONGS_TO]->(:Ability)
                                RETURN 1 AS ok
                                LIMIT 1
                                """, Map.of("resumeId", resumeNodeId));
                shouldSync = !abilityResult.hasNext();
            }
        }
        if (shouldSync) {
            syncResumeGraph(resume.id, includeAbility);
        }
    }

    private Map<String, Object> getResumeGraph(Long resumeId, boolean synced, boolean includeAbility) {
        Resume resume = resumes.findById(resumeId).orElse(null);
        String fallbackPersonName = resume == null ? "" : value(resume.name, "");
        String resumeNodeId = resumeNodeId(resumeId);
        try (Session session = neo4jDriver.session()) {
            Result resumeResult = session.run("""
                            MATCH (resume:Resume {id: $resumeId})
                            RETURN resume.id AS id
                            """, Map.of("resumeId", resumeNodeId));
            if (!resumeResult.hasNext()) {
                throw new AppException(404, "简历图谱尚未同步");
            }

            Result nodesResult = session.run("""
                            MATCH (node:Resume {id: $resumeId})
                            RETURN node.id AS id,
                                   coalesce(node.name, node.displayName, node.username, node.id) AS name,
                                   labels(node)[0] AS category,
                                   properties(node) AS properties
                            UNION
                            MATCH (:Resume {id: $resumeId})<-[:HAS_RESUME]-(node:Person)
                            RETURN node.id AS id,
                                   coalesce(node.name, node.displayName, node.username, node.id) AS name,
                                   labels(node)[0] AS category,
                                   properties(node) AS properties
                            UNION
                            MATCH (:Resume {id: $resumeId})--(node)
                            RETURN node.id AS id,
                                   coalesce(node.name, node.displayName, node.username, node.id) AS name,
                                   labels(node)[0] AS category,
                                   properties(node) AS properties
                            UNION
                            MATCH (:Resume {id: $resumeId})-[:HAS_PROJECT]->(:Project)-[:USED_SKILL]->(node:Skill)
                            RETURN node.id AS id,
                                   coalesce(node.name, node.displayName, node.username, node.id) AS name,
                                   labels(node)[0] AS category,
                                   properties(node) AS properties
                            """, Map.of("resumeId", resumeNodeId));
            Result linksResult = session.run("""
                            MATCH (person:Person)-[rel:HAS_RESUME]->(:Resume {id: $resumeId})
                            RETURN person.id AS source,
                                   endNode(rel).id AS target,
                                   type(rel) AS type
                            UNION
                            MATCH (:Resume {id: $resumeId})-[rel]->(target)
                            RETURN startNode(rel).id AS source,
                                   target.id AS target,
                                   type(rel) AS type
                            UNION
                            MATCH (:Resume {id: $resumeId})-[:HAS_PROJECT]->(:Project)-[rel:USED_SKILL]->(skill:Skill)
                            RETURN startNode(rel).id AS source,
                                   skill.id AS target,
                                   type(rel) AS type
                            """, Map.of("resumeId", resumeNodeId));

            List<Map<String, Object>> nodeRows = new ArrayList<>(nodesResult.list(row -> {
                Map<String, Object> properties = row.get("properties").isNull() ? Map.of() : row.get("properties").asMap();
                String category = normalizeCategory(row.get("category").isNull() ? "" : row.get("category").asString());
                int value = nodeValue(category, properties);
                Map<String, Object> node = new LinkedHashMap<>();
                node.put("id", row.get("id").isNull() ? "" : row.get("id").asString());
                node.put("name", displayName(category, row.get("name").isNull() ? "未命名节点" : row.get("name").asString(), fallbackPersonName));
                node.put("category", category);
                node.put("label", categoryLabel(category));
                node.put("value", value);
                node.put("symbolSize", nodeSize(category, value));
                node.put("draggable", true);
                node.put("properties", properties);
                return node;
            }));
            if (includeAbility) {
                Result abilityNodesResult = session.run("""
                                MATCH (resume:Resume {id: $resumeId})-[:HAS_SKILL|HAS_PROJECT|USED_SKILL*1..2]->(:Skill)-[:BELONGS_TO]->(node:Ability)
                                RETURN node.id AS id,
                                       coalesce(node.name, node.displayName, node.title, node.requirementText, node.id) AS name,
                                       labels(node)[0] AS category,
                                       properties(node) AS properties
                                """, Map.of("resumeId", resumeNodeId));
                nodeRows.addAll(abilityNodesResult.list(row -> {
                    Map<String, Object> properties = row.get("properties").isNull() ? Map.of() : row.get("properties").asMap();
                    String category = normalizeCategory(row.get("category").isNull() ? "" : row.get("category").asString());
                    int value = nodeValue(category, properties);
                    Map<String, Object> node = new LinkedHashMap<>();
                    node.put("id", row.get("id").isNull() ? "" : row.get("id").asString());
                    node.put("name", displayName(category, row.get("name").isNull() ? "未命名节点" : row.get("name").asString(), fallbackPersonName));
                    node.put("category", category);
                    node.put("label", categoryLabel(category));
                    node.put("value", value);
                    node.put("symbolSize", nodeSize(category, value));
                    node.put("draggable", true);
                    node.put("properties", properties);
                    return node;
                }));
            }
            List<Map<String, Object>> nodes = dedupeNodes(nodeRows);
            List<Map<String, Object>> linkRows = new ArrayList<>(linksResult.list(row -> {
                String type = row.get("type").isNull() ? "" : row.get("type").asString();
                String label = relationLabel(type);
                Map<String, Object> link = new LinkedHashMap<>();
                link.put("source", row.get("source").isNull() ? "" : row.get("source").asString());
                link.put("target", row.get("target").isNull() ? "" : row.get("target").asString());
                link.put("type", type);
                link.put("name", label);
                link.put("label", label);
                link.put("value", relationValue(type));
                return link;
            }));
            if (includeAbility) {
                Result abilityLinksResult = session.run("""
                                MATCH (resume:Resume {id: $resumeId})-[:HAS_SKILL|HAS_PROJECT|USED_SKILL*1..2]->(skill:Skill)-[rel:BELONGS_TO]->(ability:Ability)
                                RETURN skill.id AS source,
                                       ability.id AS target,
                                       type(rel) AS type
                                """, Map.of("resumeId", resumeNodeId));
                linkRows.addAll(abilityLinksResult.list(row -> {
                    String type = row.get("type").isNull() ? "" : row.get("type").asString();
                    String label = relationLabel(type);
                    Map<String, Object> link = new LinkedHashMap<>();
                    link.put("source", row.get("source").isNull() ? "" : row.get("source").asString());
                    link.put("target", row.get("target").isNull() ? "" : row.get("target").asString());
                    link.put("type", type);
                    link.put("name", label);
                    link.put("label", label);
                    link.put("value", relationValue(type));
                    return link;
                }));
            }
            List<Map<String, Object>> links = linkRows.stream()
                    .filter(link -> !String.valueOf(link.get("source")).isBlank() && !String.valueOf(link.get("target")).isBlank())
                    .distinct()
                    .toList();
            nodes.forEach(GraphSyncService::applySingleResumeImportance);
            Map<String, Object> root = nodes.stream()
                    .filter(node -> "RESUME".equals(node.get("category")))
                    .findFirst()
                    .orElseGet(() -> nodes.stream().filter(node -> "PERSON".equals(node.get("category"))).findFirst().orElse(Map.of()));
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("resumeId", resumeId);
            result.put("synced", synced);
            result.put("graphType", "RESUME");
            result.put("ownerType", "RESUME");
            result.put("ownerId", resumeId);
            result.put("rootId", root.getOrDefault("id", resumeNodeId));
            result.put("rootName", root.getOrDefault("name", "未命名人才"));
            result.put("nodes", nodes);
            result.put("links", links);
            result.put("categories", graphCategories(includeAbility));
            result.put("includeAbility", includeAbility);
            result.put("summary", graphSummary(nodes, links, resume));
            if (resume != null && resume.updatedAt != null) {
                result.put("updatedAt", resume.updatedAt);
            }
            return result;
        }
    }

    public void deleteResumeGraph(Long resumeId) {
        String resumeNodeId = resumeNodeId(resumeId);
        try (Session session = neo4jDriver.session()) {
            session.executeWrite(tx -> {
                tx.run("""
                                MATCH (resume:Resume {id: $resumeId})-[:HAS_PROJECT]->(project:Project)
                                DETACH DELETE project
                                """, Map.of("resumeId", resumeNodeId));
                tx.run("""
                                MATCH (resume:Resume {id: $resumeId})
                                DETACH DELETE resume
                                """, Map.of("resumeId", resumeNodeId));
                return null;
            });
        }
    }

    public record GraphMatchScore(
            double score,
            int skillOverlap,
            int projectSkillOverlap,
            int cityOverlap,
            int abilityOverlap,
            List<String> matchedSkills,
            List<String> matchedProjectSkills,
            List<String> matchedCities,
            List<String> matchedAbilities
    ) {
    }

    public GraphMatchScore calculateGraphMatchScore(Resume resume, Job job) throws IOException {
        if (resume == null || resume.id == null || job == null || job.id == null) {
            return new GraphMatchScore(0, 0, 0, 0, 0, List.of(), List.of(), List.of(), List.of());
        }
        ensureResumeSynced(resume, true);
        Enterprise enterprise = enterprises.findById(job.enterpriseId).orElseThrow(() -> new AppException(404, "企业信息不存在"));
        ensureJobSynced(job, enterprise);
        try (Session session = neo4jDriver.session()) {
            Result result = session.run("""
                            MATCH (resume:Resume {id: $resumeId})
                            WITH resume
                            ORDER BY elementId(resume)
                            LIMIT 1
                            MATCH (job:Job {id: $jobId})
                            WITH resume, job
                            ORDER BY elementId(job)
                            LIMIT 1
                            CALL {
                                WITH resume, job
                                MATCH (resume)-[:HAS_SKILL]->(resumeSkill:Skill)
                                MATCH (job)-[:REQUIRES_SKILL|PREFERS_SKILL]->(jobSkill:Skill)
                                WHERE coalesce(resumeSkill.canonicalKey, resumeSkill.normalizedName, resumeSkill.name) = coalesce(jobSkill.canonicalKey, jobSkill.normalizedName, jobSkill.name)
                                RETURN collect(DISTINCT coalesce(jobSkill.name, resumeSkill.name)) AS matchedSkills
                            }
                            CALL {
                                WITH resume, job
                                MATCH (resume)-[:HAS_PROJECT]->(:Project)-[:USED_SKILL]->(projectSkill:Skill)
                                MATCH (job)-[:REQUIRES_SKILL|PREFERS_SKILL]->(jobSkill:Skill)
                                WHERE coalesce(projectSkill.canonicalKey, projectSkill.normalizedName, projectSkill.name) = coalesce(jobSkill.canonicalKey, jobSkill.normalizedName, jobSkill.name)
                                RETURN collect(DISTINCT coalesce(jobSkill.name, projectSkill.name)) AS matchedProjectSkills
                            }
                            CALL {
                                WITH resume, job
                                OPTIONAL MATCH (resume)-[:CURRENT_CITY|EXPECT_CITY]->(city:City)<-[:LOCATED_IN]-(job)
                                RETURN collect(DISTINCT city.name) AS matchedCities
                            }
                            CALL {
                                WITH resume, job
                                OPTIONAL MATCH (job)-[:BELONGS_TO]->(jobAbility:Ability)
                                OPTIONAL MATCH (resume)-[:HAS_SKILL|HAS_PROJECT|USED_SKILL*1..2]->(:Skill)-[:BELONGS_TO]->(resumeAbility:Ability)
                                WITH jobAbility, resumeAbility WHERE jobAbility.name = resumeAbility.name
                                RETURN collect(DISTINCT jobAbility.name) AS matchedAbilities
                            }
                            CALL {
                                WITH job
                                OPTIONAL MATCH (job)-[:REQUIRES_SKILL|PREFERS_SKILL]->(skill:Skill)
                                RETURN count(DISTINCT skill) AS jobSkillCount
                            }
                            CALL {
                                WITH job
                                OPTIONAL MATCH (job)-[:LOCATED_IN]->(city:City)
                                RETURN count(DISTINCT city) AS jobCityCount
                            }
                            CALL {
                                WITH job
                                OPTIONAL MATCH (job)-[:BELONGS_TO]->(ability:Ability)
                                RETURN count(DISTINCT ability) AS jobAbilityCount
                            }
                            RETURN matchedSkills, matchedProjectSkills, matchedCities, matchedAbilities,
                                   jobSkillCount, jobCityCount, jobAbilityCount
                            """, Map.of("resumeId", resumeNodeId(resume.id), "jobId", jobNodeId(job.id)));
            if (!result.hasNext()) {
                return new GraphMatchScore(0, 0, 0, 0, 0, List.of(), List.of(), List.of(), List.of());
            }
            org.neo4j.driver.Record row = result.next();
            List<String> matchedSkills = stringList(row.get("matchedSkills"));
            List<String> matchedProjectSkills = stringList(row.get("matchedProjectSkills"));
            List<String> matchedCities = stringList(row.get("matchedCities"));
            List<String> matchedAbilities = stringList(row.get("matchedAbilities"));
            long jobSkillCount = row.get("jobSkillCount").asLong(0);
            long jobCityCount = row.get("jobCityCount").asLong(0);
            long jobAbilityCount = row.get("jobAbilityCount").asLong(0);
            double skillPart = ratio(matchedSkills.size(), jobSkillCount);
            double projectPart = ratio(matchedProjectSkills.size(), jobSkillCount);
            double cityPart = jobCityCount == 0 ? 0.8 : ratio(matchedCities.size(), jobCityCount);
            double abilityPart = jobAbilityCount == 0 ? 0.6 : ratio(matchedAbilities.size(), jobAbilityCount);
            double score = Math.round((skillPart * 0.45 + projectPart * 0.25 + cityPart * 0.15 + abilityPart * 0.15) * 100);
            return new GraphMatchScore(score, matchedSkills.size(), matchedProjectSkills.size(), matchedCities.size(), matchedAbilities.size(),
                    matchedSkills, matchedProjectSkills, matchedCities, matchedAbilities);
        }
    }

    private static double ratio(int matched, long total) {
        if (total <= 0) return 0;
        return Math.min(1.0, matched * 1.0 / total);
    }

    private static List<String> stringList(org.neo4j.driver.Value value) {
        if (value == null || value.isNull()) return List.of();
        return value.asList(item -> item.isNull() ? "" : item.asString()).stream()
                .filter(item -> item != null && !item.isBlank())
                .distinct()
                .toList();
    }

    public void syncJobMatch(Resume resume, Job job, double score, String level, String reason, String enterpriseName) {
        if (resume == null || resume.id == null || job == null || job.id == null) return;
        try {
            ensureResumeSynced(resume, false);
        } catch (IOException ex) {
            throw new AppException(1004, "图谱同步失败");
        }
        try (Session session = neo4jDriver.session()) {
            session.executeWrite(tx -> {
                tx.run("""
                                MATCH (resume:Resume {id: $resumeId})
                                MERGE (job:Job {id: $jobId})
                                SET job.jobId = $rawJobId,
                                    job.name = $jobName,
                                    job.jobName = $jobName,
                                    job.enterpriseId = $enterpriseId,
                                    job.enterpriseName = $enterpriseName,
                                    job.city = $city,
                                    job.salaryMin = $salaryMin,
                                    job.salaryMax = $salaryMax,
                                    job.status = $status,
                                    job.source = 'jobs',
                                    job.updatedAt = datetime()
                                MERGE (resume)-[rel:MATCHES]->(job)
                                SET rel.score = $score,
                                    rel.level = $level,
                                    rel.reason = $reason,
                                    rel.createdAt = datetime(),
                                    rel.updatedAt = datetime()
                                """,
                        params(
                                "resumeId", resumeNodeId(resume.id),
                                "jobId", jobNodeId(job.id),
                                "rawJobId", job.id,
                                "jobName", value(job.jobName, "未命名岗位"),
                                "enterpriseId", job.enterpriseId,
                                "enterpriseName", value(enterpriseName, ""),
                                "city", value(job.city, ""),
                                "salaryMin", job.salaryMin == null ? 0 : job.salaryMin,
                                "salaryMax", job.salaryMax == null ? 0 : job.salaryMax,
                                "status", value(job.status, ""),
                                "score", score,
                                "level", value(level, ""),
                                "reason", value(reason, "")
                        ));
                return null;
            });
        }
    }

    private void cleanupResumeGraph(org.neo4j.driver.TransactionContext tx, String resumeNodeId) {
        tx.run("""
                        MATCH (resume:Resume {id: $resumeId})-[:HAS_PROJECT]->(project:Project)
                        DETACH DELETE project
                        """, Map.of("resumeId", resumeNodeId));
        tx.run("""
                        MATCH (resume:Resume {id: $resumeId})-[rel:HAS_SKILL|CURRENT_CITY|EXPECT_CITY]->()
                        DELETE rel
                        """, Map.of("resumeId", resumeNodeId));
    }

    private Resume requireOwnedResume(User user, Long resumeId) {
        Resume resume = resumes.findById(resumeId).orElseThrow(() -> new AppException(404, "简历不存在"));
        Long ownerUserId = ResumeService.ownerUserId(resume);
        if (!"ADMIN".equals(user.userRole) && !user.id.equals(ownerUserId)) {
            throw new AppException(403, "无权限访问该简历");
        }
        return resume;
    }

    private void mergeCity(org.neo4j.driver.TransactionContext tx, String resumeNodeId, String city, String relationType) {
        tx.run("""
                        MATCH (resume:Resume {id: $resumeId})
                        MERGE (city:City {id: $cityId})
                        SET city.name = $cityName,
                            city.source = 'resumes',
                            city.updatedAt = datetime()
                        """, Map.of("resumeId", resumeNodeId, "cityName", city, "cityId", cityNodeId(city)));
        String cypher = "CURRENT_CITY".equals(relationType)
                ? """
                MATCH (resume:Resume {id: $resumeId})
                MATCH (city:City {id: $cityId})
                MERGE (resume)-[rel:CURRENT_CITY]->(city)
                SET rel.updatedAt = datetime()
                """
                : """
                MATCH (resume:Resume {id: $resumeId})
                MATCH (city:City {id: $cityId})
                MERGE (resume)-[rel:EXPECT_CITY]->(city)
                SET rel.updatedAt = datetime()
                """;
        tx.run(cypher, Map.of("resumeId", resumeNodeId, "cityId", cityNodeId(city)));
    }

    private void mergeSkillAbility(org.neo4j.driver.TransactionContext tx, String skillName) {
        String abilityName = abilityNameForSkill(skillName);
        if (abilityName.isBlank()) return;
        tx.run("""
                        MATCH (skill:Skill {id: $skillId})-[oldRel:BELONGS_TO]->(oldAbility:Ability)
                        WHERE oldAbility.id <> $abilityId
                        DELETE oldRel
                        """,
                params(
                        "skillId", skillNodeId(skillName),
                        "abilityId", abilityNodeId(abilityName)
                ));
        tx.run("""
                        MATCH (skill:Skill {id: $skillId})
                        MERGE (ability:Ability {id: $abilityId})
                        SET ability.name = $abilityName,
                            ability.source = 'static_skill_dictionary',
                            ability.updatedAt = datetime()
                        MERGE (skill)-[rel:BELONGS_TO]->(ability)
                        SET rel.source = 'static_skill_dictionary',
                            rel.updatedAt = datetime()
                        """,
                params(
                        "skillId", skillNodeId(skillName),
                        "abilityId", abilityNodeId(abilityName),
                        "abilityName", abilityName
                ));
    }

    private List<SkillData> readSkills(String skillsJson) throws IOException {
        List<Object> rawSkills = mapper.readValue(ResumeService.nullToEmptyJson(skillsJson), new TypeReference<List<Object>>() {});
        Map<String, SkillData> skills = new LinkedHashMap<>();
        for (Object rawSkill : rawSkills) {
            Map<String, Object> properties = new LinkedHashMap<>();
            if (rawSkill instanceof Map<?, ?> rawMap) {
                rawMap.forEach((key, value) -> properties.put(String.valueOf(key), value));
            } else if (rawSkill != null && !String.valueOf(rawSkill).isBlank()) {
                properties.put("skillName", String.valueOf(rawSkill));
                properties.put("level", 60);
            }
            String name = skillName(properties);
            if (name.isBlank()) continue;
            properties.putIfAbsent("level", 60);
            skills.putIfAbsent(name, new SkillData(skillNodeId(name), name, properties));
        }
        return new ArrayList<>(skills.values());
    }

    private List<ProjectData> readProjects(Long resumeId, String experiencesJson, List<SkillData> skills) throws IOException {
        List<Object> rawProjects = mapper.readValue(ResumeService.nullToEmptyJson(experiencesJson), new TypeReference<List<Object>>() {});
        List<ProjectData> projects = new ArrayList<>();
        for (int i = 0; i < rawProjects.size(); i++) {
            Object rawProject = rawProjects.get(i);
            Map<String, Object> properties = new LinkedHashMap<>();
            if (rawProject instanceof Map<?, ?> rawMap) {
                rawMap.forEach((key, value) -> properties.put(String.valueOf(key), value));
            } else if (rawProject != null && !String.valueOf(rawProject).isBlank()) {
                properties.put("description", String.valueOf(rawProject));
            }
            if (properties.isEmpty()) continue;
            if (!isProjectEvidenceEntry(properties)) continue;
            String name = projectName(properties, i + 1);
            String description = projectDescription(properties);
            String text = flattenText(properties);
            Set<String> usedSkills = new LinkedHashSet<>(explicitSkillNames(properties));
            for (SkillData skill : skills) {
                if (!skill.name().isBlank() && text.contains(skill.name())) {
                    usedSkills.add(skill.name());
                }
            }
            projects.add(new ProjectData("resume:" + resumeId + ":project:" + i, name, description, properties, usedSkills));
        }
        return projects;
    }

    private static boolean isProjectEvidenceEntry(Map<String, Object> properties) {
        String type = String.valueOf(properties.getOrDefault("experienceType", properties.getOrDefault("type", ""))).trim().toUpperCase();
        return type.isBlank() || "WORK".equals(type) || "PROJECT".equals(type);
    }

    private boolean resumeHasClassifiableSkill(Resume resume) throws IOException {
        List<SkillData> skills = readSkills(resume.skillsJson);
        if (skills.stream().anyMatch(skill -> !abilityNameForSkill(skill.name()).isBlank())) return true;
        return readProjects(resume.id, resume.experiencesJson, skills).stream()
                .flatMap(project -> project.usedSkills().stream())
                .anyMatch(skillName -> !abilityNameForSkill(skillName).isBlank());
    }

    private List<String> readCities(String value) {
        if (value == null || value.isBlank()) return List.of();
        Set<String> cities = new LinkedHashSet<>();
        for (String city : value.split("[,，/、;；]")) {
            String trimmed = city.trim();
            if (!trimmed.isBlank()) cities.add(trimmed);
        }
        return new ArrayList<>(cities);
    }

    private List<String> explicitSkillNames(Map<String, Object> project) {
        List<String> names = new ArrayList<>();
        for (String key : List.of("skills", "skillNames", "technologies", "technologyStack", "techStack", "tools")) {
            Object value = project.get(key);
            if (value instanceof Collection<?> collection) {
                for (Object item : collection) {
                    if (item instanceof Map<?, ?> rawMap) {
                        names.add(skillName(copyMap(rawMap)));
                    } else if (item != null && !String.valueOf(item).isBlank()) {
                        names.add(String.valueOf(item).trim());
                    }
                }
            } else if (value != null && !String.valueOf(value).isBlank()) {
                for (String item : String.valueOf(value).split("[,，/、;；]")) {
                    if (!item.trim().isBlank()) names.add(item.trim());
                }
            }
        }
        return names.stream().filter(name -> !name.isBlank()).distinct().toList();
    }

    private static Map<String, Object> copyMap(Map<?, ?> rawMap) {
        Map<String, Object> copied = new LinkedHashMap<>();
        rawMap.forEach((key, value) -> copied.put(String.valueOf(key), value));
        return copied;
    }

    private static Map<String, Object> params(Object... values) {
        Map<String, Object> params = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i += 2) {
            params.put(String.valueOf(values[i]), values[i + 1] == null ? "" : values[i + 1]);
        }
        return params;
    }

    private static String skillName(Map<String, Object> skill) {
        for (String key : List.of("skillName", "name", "title")) {
            String name = value(skill.get(key), "").trim();
            if (!name.isBlank()) return name;
        }
        return "未命名技能";
    }

    private static String projectName(Map<String, Object> project, int index) {
        for (String key : List.of("projectName", "name", "title", "companyName", "company", "position")) {
            String name = value(project.get(key), "").trim();
            if (!name.isBlank()) return name;
        }
        return "项目" + index;
    }

    private static String projectDescription(Map<String, Object> project) {
        for (String key : List.of("description", "content", "responsibility", "summary")) {
            String description = value(project.get(key), "").trim();
            if (!description.isBlank()) return description;
        }
        return "";
    }

    private static String flattenText(Map<String, Object> values) {
        StringBuilder text = new StringBuilder();
        values.values().forEach(value -> text.append(' ').append(value));
        return text.toString();
    }

    private static int intValue(Object value, int fallback) {
        if (value == null) return fallback;
        if (value instanceof Number number) return number.intValue();
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static String value(Object value, String fallback) {
        if (value == null) return fallback;
        String text = String.valueOf(value);
        return text.isBlank() ? fallback : text;
    }

    private static String personName(User user, Resume resume) {
        String displayName = value(user.displayName, "");
        if (!displayName.isBlank()) return displayName;
        return value(user.username, "未命名人才");
    }

    private static String resumeName(Resume resume) {
        String name = value(resume.name, "");
        return name.isBlank() ? "简历" + resume.id : name + "的简历";
    }

    private static String resumeNodeId(Long resumeId) {
        return "resume:" + resumeId;
    }

    private static String personNodeId(Long userId) {
        return "user:" + userId;
    }

    private static String companyNodeId(Long companyId) {
        return "company:" + companyId;
    }

    private static String skillNodeId(String name) {
        return "skill:" + normalizeText(name);
    }

    private static String abilityNodeId(String name) {
        return "ability:" + normalizeText(name);
    }

    private static String jobNodeId(Long jobId) {
        return "job:" + jobId;
    }

    private static String cityNodeId(String name) {
        return "city:" + normalizeText(name);
    }

    private static String abilityNameForSkill(String skillName) {
        String direct = SKILL_ABILITY_MAP.getOrDefault(normalizeText(skillName), "");
        if (!direct.isBlank()) return direct;
        return SKILL_ABILITY_MAP.getOrDefault(normalizeText(SkillNormalizer.canonical(skillName)), "");
    }

    private static String normalizeText(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase();
        normalized = normalized.replaceAll("\\s+", "_");
        normalized = normalized.replaceAll("[^a-z0-9_\\u4e00-\\u9fa5]", "_");
        return normalized.isBlank() ? "unknown" : normalized;
    }

    private static String displayName(String category, String name, String fallbackPersonName) {
        if ("PERSON".equals(normalizeCategory(category)) && !value(fallbackPersonName, "").isBlank()) return fallbackPersonName;
        return name;
    }

    private static String normalizeCategory(String category) {
        return switch (value(category, "").toUpperCase()) {
            case "PERSON" -> "PERSON";
            case "COMPANY" -> "COMPANY";
            case "RESUME" -> "RESUME";
            case "SKILL" -> "SKILL";
            case "ABILITY" -> "ABILITY";
            case "PROJECT" -> "PROJECT";
            case "CITY" -> "CITY";
            case "JOB" -> "JOB";
            case "EVIDENCE" -> "EVIDENCE";
            case "REQUIREMENT" -> "REQUIREMENT";
            default -> "UNKNOWN";
        };
    }

    private static String categoryLabel(String category) {
        return switch (normalizeCategory(category)) {
            case "PERSON" -> "人才";
            case "RESUME" -> "简历";
            case "SKILL" -> "技能";
            case "ABILITY" -> "能力方向";
            case "PROJECT" -> "项目";
            case "CITY" -> "城市";
            case "JOB" -> "岗位";
            case "EVIDENCE" -> "简历证据";
            case "REQUIREMENT" -> "岗位要求";
            case "COMPANY" -> "企业";
            default -> "节点";
        };
    }

    private static List<Map<String, Object>> graphCategories(boolean includeAbility) {
        List<Map<String, Object>> categories = new ArrayList<>(List.of(
                category("PERSON"),
                category("RESUME"),
                category("SKILL"),
                category("PROJECT"),
                category("CITY"),
                category("EVIDENCE")
        ));
        if (includeAbility) categories.add(category("ABILITY"));
        return categories;
    }

    private static Map<String, Object> category(String name) {
        Map<String, Object> category = new LinkedHashMap<>();
        category.put("name", name);
        category.put("label", categoryLabel(name));
        return category;
    }

    private static String relationLabel(String type) {
        return switch (value(type, "")) {
            case "HAS_RESUME" -> "拥有简历";
            case "HAS_SKILL" -> "掌握技能";
            case "HAS_PROJECT" -> "项目经历";
            case "USED_SKILL" -> "使用技术";
            case "BELONGS_TO" -> "能力方向";
            case "MATCHES" -> "岗位匹配";
            case "EXPECT_CITY" -> "意向城市";
            case "CURRENT_CITY" -> "当前城市";
            case "HAS_EVIDENCE" -> "包含证据";
            case "USES_SKILL" -> "证明技能";
            case "HAS_REQUIREMENT" -> "包含要求";
            case "SUPPORTS" -> "支持要求";
            case "PUBLISHES" -> "发布岗位";
            case "REQUIRES_SKILL" -> "必需技能";
            case "PREFERS_SKILL" -> "加分技能";
            case "LOCATED_IN" -> "工作城市";
            default -> "关联";
        };
    }

    private static int relationValue(String type) {
        return switch (value(type, "")) {
            case "HAS_RESUME" -> 90;
            case "HAS_SKILL" -> 70;
            case "HAS_PROJECT" -> 65;
            case "USED_SKILL" -> 60;
            case "BELONGS_TO" -> 58;
            case "MATCHES" -> 72;
            case "PUBLISHES" -> 82;
            case "REQUIRES_SKILL" -> 72;
            case "PREFERS_SKILL" -> 58;
            case "LOCATED_IN" -> 55;
            case "EXPECT_CITY", "CURRENT_CITY" -> 55;
            case "HAS_EVIDENCE", "HAS_REQUIREMENT" -> 52;
            case "USES_SKILL", "SUPPORTS" -> 48;
            default -> 40;
        };
    }

    private static int nodeValue(String category, Map<String, Object> properties) {
        return switch (normalizeCategory(category)) {
            case "PERSON", "RESUME", "ABILITY", "PROJECT", "CITY", "EVIDENCE" -> 1;
            case "SKILL" -> Math.max(intValue(properties.get("evidenceCount"), 0), value(properties.get("evidence"), "").isBlank() ? 0 : 1);
            case "JOB" -> intValue(properties.get("score"), 66);
            case "REQUIREMENT" -> 60;
            default -> 1;
        };
    }

    private static int nodeSize(String category, int value) {
        return switch (normalizeCategory(category)) {
            case "PERSON" -> 62;
            case "RESUME" -> 48;
            case "SKILL" -> 34 + Math.max(0, Math.min(100, value)) / 4;
            case "ABILITY" -> 42;
            case "PROJECT" -> 48;
            case "CITY" -> 40;
            case "JOB" -> 46;
            case "EVIDENCE" -> 34;
            case "REQUIREMENT" -> 40;
            default -> 36;
        };
    }

    private static void applySingleResumeImportance(Map<String, Object> node) {
        String category = normalizeCategory(String.valueOf(node.get("category")));
        if ("RESUME".equals(category)) {
            node.put("importance", "primary");
            node.put("value", 1);
            node.put("symbolSize", 68);
        } else if ("PERSON".equals(category)) {
            node.put("importance", "secondary");
            node.put("value", 1);
            node.put("symbolSize", 44);
        } else {
            node.put("importance", "normal");
            node.put("symbolSize", nodeSize(category, intValue(node.get("value"), 60)));
        }
    }

    private static Map<String, Object> link(String source, String target, String type) {
        String label = relationLabel(type);
        Map<String, Object> link = new LinkedHashMap<>();
        link.put("source", source);
        link.put("target", target);
        link.put("type", type);
        link.put("relation", type);
        link.put("name", label);
        link.put("label", label);
        link.put("value", relationValue(type));
        return link;
    }

    private static List<Map<String, Object>> dedupeNodes(List<Map<String, Object>> nodes) {
        Map<String, Map<String, Object>> unique = new LinkedHashMap<>();
        for (Map<String, Object> node : nodes) {
            String id = String.valueOf(node.get("id"));
            if (!id.isBlank()) unique.putIfAbsent(id, node);
        }
        return new ArrayList<>(unique.values());
    }

    private static Map<String, Integer> skillWeights(List<Map<String, Object>> links) {
        Map<String, Set<String>> resumeIdsBySkill = new LinkedHashMap<>();
        for (Map<String, Object> link : links) {
            if (!"HAS_SKILL".equals(link.get("type"))) continue;
            String skillId = String.valueOf(link.get("target"));
            String resumeId = String.valueOf(link.get("source"));
            resumeIdsBySkill.computeIfAbsent(skillId, ignored -> new LinkedHashSet<>()).add(resumeId);
        }
        Map<String, Integer> weights = new LinkedHashMap<>();
        resumeIdsBySkill.forEach((skillId, resumeIds) -> weights.put(skillId, Math.max(1, resumeIds.size())));
        return weights;
    }

    private static String aggregateImportance(String category) {
        return switch (normalizeCategory(category)) {
            case "PERSON" -> "primary";
            case "RESUME" -> "secondary";
            default -> "normal";
        };
    }

    private static int aggregateNodeSize(String category, int weight) {
        return switch (normalizeCategory(category)) {
            case "PERSON" -> 72;
            case "RESUME" -> 50;
            case "SKILL" -> 36 + Math.min(20, Math.max(1, weight) * 6);
            case "ABILITY" -> 40;
            case "PROJECT" -> 44;
            case "CITY" -> 36;
            case "JOB" -> 44;
            default -> 34;
        };
    }

    private static Map<String, Object> aggregateSummary(List<Map<String, Object>> nodes, List<Map<String, Object>> links) {
        long resumeCount = nodes.stream().filter(node -> "RESUME".equals(node.get("category"))).count();
        long skillCount = nodes.stream().filter(node -> "SKILL".equals(node.get("category"))).count();
        long abilityCount = nodes.stream().filter(node -> "ABILITY".equals(node.get("category"))).count();
        long projectCount = nodes.stream().filter(node -> "PROJECT".equals(node.get("category"))).count();
        long cityCount = nodes.stream().filter(node -> "CITY".equals(node.get("category"))).count();
        long jobCount = nodes.stream().filter(node -> "JOB".equals(node.get("category"))).count();
        List<String> coreSkills = nodes.stream()
                .filter(node -> "SKILL".equals(node.get("category")))
                .sorted((left, right) -> Integer.compare(intValue(right.get("weight"), 1), intValue(left.get("weight"), 1)))
                .limit(5)
                .map(node -> String.valueOf(node.get("name")))
                .toList();
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("resumeCount", resumeCount);
        summary.put("skillCount", skillCount);
        summary.put("abilityCount", abilityCount);
        summary.put("competencyCount", skillCount);
        summary.put("projectCount", projectCount);
        summary.put("cityCount", cityCount);
        summary.put("jobCount", jobCount);
        summary.put("coreSkills", coreSkills);
        summary.put("documentedSkillCount", documentedSkillCount(nodes));
        summary.put("evidenceCount", evidenceCount(nodes));
        summary.put("projectSkillLinkCount", projectSkillLinkCount(links));
        summary.put("nodeCount", nodes.size());
        summary.put("linkCount", links.size());
        return summary;
    }

    private static Map<String, Object> graphSummary(List<Map<String, Object>> nodes, List<Map<String, Object>> links, Resume resume) {
        long skillCount = nodes.stream().filter(node -> "SKILL".equals(node.get("category"))).count();
        long abilityCount = nodes.stream().filter(node -> "ABILITY".equals(node.get("category"))).count();
        long projectCount = nodes.stream().filter(node -> "PROJECT".equals(node.get("category"))).count();
        long cityCount = nodes.stream().filter(node -> "CITY".equals(node.get("category"))).count();
        long jobCount = nodes.stream().filter(node -> "JOB".equals(node.get("category"))).count();
        Set<String> categories = new LinkedHashSet<>();
        nodes.forEach(node -> categories.add(String.valueOf(node.get("category"))));
        int completeness = (int) Math.round(categories.stream()
                .filter(category -> Set.of("PERSON", "RESUME", "SKILL", "PROJECT", "CITY").contains(category))
                .count() * 100.0 / 5);
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("nodeCount", nodes.size());
        summary.put("linkCount", links.size());
        summary.put("skillCount", skillCount);
        summary.put("abilityCount", abilityCount);
        summary.put("competencyCount", skillCount);
        summary.put("projectCount", projectCount);
        summary.put("cityCount", cityCount);
        summary.put("jobCount", jobCount);
        if (resume != null) {
            summary.put("resumeTitle", value(resume.title, resumeName(resume)));
            summary.put("personName", value(resume.name, "未命名人才"));
            summary.put("updatedAt", resume.updatedAt);
        }
        summary.put("graphCompleteness", completeness);
        summary.put("documentedSkillCount", documentedSkillCount(nodes));
        summary.put("evidenceCount", evidenceCount(nodes));
        summary.put("projectSkillLinkCount", projectSkillLinkCount(links));
        return summary;
    }

    private static long documentedSkillCount(List<Map<String, Object>> nodes) {
        return nodes.stream()
                .filter(node -> "SKILL".equals(node.get("category")))
                .filter(node -> !nodeProperty(node, "evidence").isBlank())
                .count();
    }

    private static long evidenceCount(List<Map<String, Object>> nodes) {
        long evidenceNodes = nodes.stream().filter(node -> "EVIDENCE".equals(node.get("category"))).count();
        return evidenceNodes > 0 ? evidenceNodes : documentedSkillCount(nodes);
    }

    private static long projectSkillLinkCount(List<Map<String, Object>> links) {
        return links.stream().filter(link -> "USED_SKILL".equals(link.get("type"))).count();
    }

    private static String nodeProperty(Map<String, Object> node, String key) {
        if (!(node.get("properties") instanceof Map<?, ?> properties)) return "";
        return value(properties.get(key), "");
    }

    private record SkillData(String id, String name, Map<String, Object> properties) {}

    private record ProjectData(String id, String name, String description, Map<String, Object> properties, Set<String> usedSkills) {}
}
