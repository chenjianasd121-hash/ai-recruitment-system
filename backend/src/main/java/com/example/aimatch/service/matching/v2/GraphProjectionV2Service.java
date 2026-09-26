package com.example.aimatch.service.matching.v2;

import com.example.aimatch.mapper.JobRequirementMapper;
import com.example.aimatch.mapper.MatchRunMapper;
import com.example.aimatch.mapper.RequirementEvidenceLinkMapper;
import com.example.aimatch.mapper.ResumeEvidenceMapper;
import com.example.aimatch.pojo.entity.GraphSyncTask;
import com.example.aimatch.pojo.entity.JobRequirement;
import com.example.aimatch.pojo.entity.MatchRun;
import com.example.aimatch.pojo.entity.RequirementEvidenceLink;
import com.example.aimatch.pojo.entity.ResumeEvidence;
import com.example.aimatch.service.match.SkillNormalizer;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.neo4j.driver.TransactionContext;
import org.springframework.stereotype.Service;

@Service
public class GraphProjectionV2Service {
    public static final String GRAPH_VERSION = "neo4j-projection-v2.1";

    private final Driver neo4jDriver;
    private final ResumeEvidenceMapper evidences;
    private final JobRequirementMapper requirements;
    private final RequirementEvidenceLinkMapper evidenceLinks;
    private final MatchRunMapper runs;
    private final ObjectMapper mapper;

    public GraphProjectionV2Service(Driver neo4jDriver, ResumeEvidenceMapper evidences,
                                    JobRequirementMapper requirements, RequirementEvidenceLinkMapper evidenceLinks,
                                    MatchRunMapper runs, ObjectMapper mapper) {
        this.neo4jDriver = neo4jDriver;
        this.evidences = evidences;
        this.requirements = requirements;
        this.evidenceLinks = evidenceLinks;
        this.runs = runs;
        this.mapper = mapper;
    }

    public ProjectionResult project(GraphSyncTask task) {
        if (task == null || task.ownerType == null) throw new IllegalArgumentException("Graph projection task is invalid");
        return switch (task.ownerType) {
            case GraphProjectionTaskService.OWNER_RESUME -> projectResume(task);
            case GraphProjectionTaskService.OWNER_JOB -> projectJob(task);
            case GraphProjectionTaskService.OWNER_MATCH_RUN -> projectMatchRun(task);
            default -> throw new IllegalArgumentException("Unsupported graph projection owner type: " + task.ownerType);
        };
    }

    private ProjectionResult projectResume(GraphSyncTask task) {
        Long resumeId = requiredId(task.ownerId, "resumeId");
        int sourceVersion = requiredVersion(task.sourceVersion);
        int latestVersion = evidences.latestVersion(resumeId);
        if (latestVersion > sourceVersion) return ProjectionResult.SUPERSEDED;
        if (latestVersion != sourceVersion) throw new IllegalStateException("Resume evidence version is unavailable: " + sourceVersion);
        List<ResumeEvidence> rows = evidences.findByResumeIdAndVersion(resumeId, sourceVersion);
        if (rows.isEmpty()) throw new IllegalStateException("Resume evidence is empty for version: " + sourceVersion);

        try (Session session = neo4jDriver.session()) {
            session.executeWrite(tx -> {
                deactivateResumeVersion(tx, resumeId);
                mergeResume(tx, resumeId, sourceVersion);
                for (ResumeEvidence evidence : rows) upsertEvidence(tx, evidence, true, true);
                return null;
            });
        }
        return ProjectionResult.COMPLETED;
    }

    private ProjectionResult projectJob(GraphSyncTask task) {
        Long jobId = requiredId(task.ownerId, "jobId");
        int sourceVersion = requiredVersion(task.sourceVersion);
        List<JobRequirement> latest = requirements.findLatestConfirmedByJobId(jobId);
        int latestVersion = latest.isEmpty() ? 0 : value(latest.get(0).requirementVersion);
        if (latestVersion > sourceVersion) return ProjectionResult.SUPERSEDED;
        if (latestVersion != sourceVersion) throw new IllegalStateException("Confirmed job requirement version is unavailable: " + sourceVersion);
        List<JobRequirement> rows = requirements.findByJobIdAndVersion(jobId, sourceVersion).stream()
                .filter(row -> value(row.enterpriseConfirmed) == 1)
                .toList();
        if (rows.isEmpty()) throw new IllegalStateException("Confirmed job requirements are empty for version: " + sourceVersion);

        try (Session session = neo4jDriver.session()) {
            session.executeWrite(tx -> {
                deactivateJobVersion(tx, jobId);
                mergeJob(tx, jobId, sourceVersion);
                for (JobRequirement requirement : rows) upsertRequirement(tx, requirement, true, true);
                return null;
            });
        }
        return ProjectionResult.COMPLETED;
    }

    private ProjectionResult projectMatchRun(GraphSyncTask task) {
        String runId = requiredText(task.sourceKey, "runId");
        MatchRun run = runs.selectById(runId);
        if (run == null) throw new IllegalStateException("Match run does not exist: " + runId);
        if (!"COMPLETED".equals(run.status)) throw new IllegalStateException("Match run is not completed: " + runId);

        List<RequirementEvidenceLink> links = evidenceLinks.findByRunId(runId);
        Map<Long, ResumeEvidence> linkedEvidence = new LinkedHashMap<>();
        Map<Long, JobRequirement> linkedRequirements = new LinkedHashMap<>();
        for (RequirementEvidenceLink link : links) {
            if (link.evidenceId != null) {
                ResumeEvidence evidence = evidences.selectById(link.evidenceId);
                if (evidence != null) linkedEvidence.put(evidence.evidenceId, evidence);
            }
            JobRequirement requirement = requirements.selectById(link.requirementId);
            if (requirement != null) linkedRequirements.put(requirement.requirementId, requirement);
        }
        int latestEvidenceVersion = evidences.latestVersion(run.resumeId);
        List<JobRequirement> latestRequirements = requirements.findLatestConfirmedByJobId(run.jobId);
        int latestRequirementVersion = latestRequirements.isEmpty() ? 0 : value(latestRequirements.get(0).requirementVersion);

        try (Session session = neo4jDriver.session()) {
            session.executeWrite(tx -> {
                for (ResumeEvidence evidence : linkedEvidence.values()) {
                    upsertEvidence(tx, evidence, value(evidence.evidenceVersion) == latestEvidenceVersion, false);
                }
                for (JobRequirement requirement : linkedRequirements.values()) {
                    upsertRequirement(tx, requirement,
                            value(requirement.requirementVersion) == latestRequirementVersion, false);
                }
                tx.run("MATCH ()-[rel:SUPPORTS {runId: $runId}]->() DELETE rel", Map.of("runId", runId));
                for (RequirementEvidenceLink link : links) {
                    ResumeEvidence evidence = linkedEvidence.get(link.evidenceId);
                    JobRequirement requirement = linkedRequirements.get(link.requirementId);
                    if (evidence == null || requirement == null) continue;
                    tx.run("""
                                    MATCH (evidence:Evidence {projectionKey: $evidenceKey})
                                    MATCH (requirement:Requirement {projectionKey: $requirementKey})
                                    MERGE (evidence)-[rel:SUPPORTS {runId: $runId, requirementSourceId: $requirementSourceId}]->(requirement)
                                    SET rel.sourceId = $linkSourceId,
                                        rel.evidenceSourceId = $evidenceSourceId,
                                        rel.evidenceSourceVersion = $evidenceSourceVersion,
                                        rel.requirementSourceVersion = $requirementSourceVersion,
                                        rel.relationType = $relationType,
                                        rel.coefficient = $coefficient,
                                        rel.sourceStatus = $sourceStatus,
                                        rel.confidence = $confidence,
                                        rel.modelVersion = $modelVersion,
                                        rel.graphVersion = $graphVersion,
                                        rel.updatedAt = datetime()
                                    """, params(
                            "evidenceKey", evidenceKey(evidence),
                            "requirementKey", requirementKey(requirement),
                            "runId", runId,
                            "linkSourceId", value(link.id),
                            "requirementSourceId", value(link.requirementId),
                            "evidenceSourceId", value(link.evidenceId),
                            "evidenceSourceVersion", value(evidence.evidenceVersion),
                            "requirementSourceVersion", value(requirement.requirementVersion),
                            "relationType", text(link.relationType),
                            "coefficient", decimal(link.relationCoefficient),
                            "sourceStatus", text(link.sourceStatus),
                            "confidence", decimal(link.confidence),
                            "modelVersion", text(link.modelVersion),
                            "graphVersion", GRAPH_VERSION));
                }
                return null;
            });
        }
        run.graphVersion = GRAPH_VERSION;
        runs.updateById(run);
        return ProjectionResult.COMPLETED;
    }

    private void deactivateResumeVersion(TransactionContext tx, Long resumeId) {
        tx.run("MATCH (evidence:Evidence {resumeId: $resumeId}) SET evidence.isCurrent = false",
                Map.of("resumeId", resumeId));
        tx.run("MATCH (:Resume {id: $resumeNodeId})-[rel:HAS_EVIDENCE]->(:Evidence) DELETE rel",
                Map.of("resumeNodeId", resumeNodeId(resumeId)));
    }

    private void deactivateJobVersion(TransactionContext tx, Long jobId) {
        tx.run("MATCH (requirement:Requirement {jobId: $jobId}) SET requirement.isCurrent = false",
                Map.of("jobId", jobId));
        tx.run("MATCH (:Job {id: $jobNodeId})-[rel:HAS_REQUIREMENT]->(:Requirement) DELETE rel",
                Map.of("jobNodeId", jobNodeId(jobId)));
    }

    private void mergeResume(TransactionContext tx, Long resumeId, int sourceVersion) {
        tx.run("""
                        MERGE (resume:Resume {id: $resumeNodeId})
                        SET resume.resumeId = $resumeId,
                            resume.sourceId = $resumeId,
                            resume.evidenceVersion = $sourceVersion,
                            resume.graphVersion = $graphVersion,
                            resume.updatedAt = datetime()
                        """, params("resumeNodeId", resumeNodeId(resumeId), "resumeId", resumeId,
                "sourceVersion", sourceVersion, "graphVersion", GRAPH_VERSION));
    }

    private void mergeJob(TransactionContext tx, Long jobId, int sourceVersion) {
        tx.run("""
                        MERGE (job:Job {id: $jobNodeId})
                        SET job.jobId = $jobId,
                            job.sourceId = $jobId,
                            job.requirementVersion = $sourceVersion,
                            job.graphVersion = $graphVersion,
                            job.updatedAt = datetime()
                        """, params("jobNodeId", jobNodeId(jobId), "jobId", jobId,
                "sourceVersion", sourceVersion, "graphVersion", GRAPH_VERSION));
    }

    private void upsertEvidence(TransactionContext tx, ResumeEvidence evidence, boolean current, boolean attachToResume) {
        String extraLabel = evidenceLabel(evidence.evidenceType);
        String labelStatement = extraLabel.isBlank() ? "" : "SET evidence:" + extraLabel + "\n";
        String cypher = """
                        MERGE (evidence:Evidence {projectionKey: $projectionKey})
                        %sSET evidence.id = $projectionKey,
                            evidence.sourceId = $sourceId,
                            evidence.sourceVersion = $sourceVersion,
                            evidence.resumeId = $resumeId,
                            evidence.evidenceType = $evidenceType,
                            evidence.title = $title,
                            evidence.displayName = $displayName,
                            evidence.description = $description,
                            evidence.sourceText = $sourceText,
                            evidence.sourcePage = $sourcePage,
                            evidence.sourceStatus = $sourceStatus,
                            evidence.aiConfidence = $aiConfidence,
                            evidence.verificationStatus = $verificationStatus,
                            evidence.parserVersion = $parserVersion,
                            evidence.modelVersion = $modelVersion,
                            evidence.promptVersion = $promptVersion,
                            evidence.isCurrent = $isCurrent,
                            evidence.graphVersion = $graphVersion,
                            evidence.updatedAt = datetime()
                        """.formatted(labelStatement);
        tx.run(cypher, params(
                "projectionKey", evidenceKey(evidence),
                "sourceId", value(evidence.evidenceId),
                "sourceVersion", value(evidence.evidenceVersion),
                "resumeId", value(evidence.resumeId),
                "evidenceType", text(evidence.evidenceType),
                "title", text(evidence.title),
                "displayName", evidenceDisplayName(evidence),
                "description", text(evidence.description),
                "sourceText", text(evidence.sourceText),
                "sourcePage", value(evidence.sourcePage),
                "sourceStatus", text(evidence.sourceStatus),
                "aiConfidence", decimal(evidence.aiConfidence),
                "verificationStatus", text(evidence.verificationStatus),
                "parserVersion", text(evidence.parserVersion),
                "modelVersion", text(evidence.modelVersion),
                "promptVersion", text(evidence.promptVersion),
                "isCurrent", current,
                "graphVersion", GRAPH_VERSION));

        if (attachToResume) {
            tx.run("""
                            MATCH (resume:Resume {id: $resumeNodeId})
                            MATCH (evidence:Evidence {projectionKey: $projectionKey})
                            MERGE (resume)-[rel:HAS_EVIDENCE]->(evidence)
                            SET rel.sourceVersion = $sourceVersion,
                                rel.graphVersion = $graphVersion,
                                rel.updatedAt = datetime()
                            """, params("resumeNodeId", resumeNodeId(evidence.resumeId),
                    "projectionKey", evidenceKey(evidence), "sourceVersion", value(evidence.evidenceVersion),
                    "graphVersion", GRAPH_VERSION));
        }
        projectEvidenceSkills(tx, evidence);
        if ("PROJECT".equals(normalized(evidence.evidenceType))) projectEvidenceProject(tx, evidence);
    }

    private static String evidenceDisplayName(ResumeEvidence evidence) {
        String title = text(evidence.title);
        String prefix = switch (normalized(evidence.evidenceType)) {
            case "IDENTITY" -> "基本信息证据";
            case "EDUCATION" -> "教育证据";
            case "WORK" -> "工作证据";
            case "PROJECT" -> "项目证据";
            case "SKILL_CLAIM" -> "技能证据";
            case "CERTIFICATE" -> "证书证据";
            case "AWARD" -> "奖项证据";
            case "ASSESSMENT" -> "测评证据";
            default -> "简历证据";
        };
        if (title.isBlank() || title.equalsIgnoreCase(prefix)) return prefix;
        return prefix + "：" + title;
    }

    private void upsertRequirement(TransactionContext tx, JobRequirement requirement, boolean current, boolean attachToJob) {
        tx.run("""
                        MERGE (requirement:Requirement {projectionKey: $projectionKey})
                        SET requirement.id = $projectionKey,
                            requirement.sourceId = $sourceId,
                            requirement.sourceVersion = $sourceVersion,
                            requirement.jobId = $jobId,
                            requirement.requirementText = $requirementText,
                            requirement.title = $requirementText,
                            requirement.displayName = $requirementText,
                            requirement.category = $category,
                            requirement.importance = $importance,
                            requirement.localWeight = $localWeight,
                            requirement.threshold = $threshold,
                            requirement.canonicalTarget = $canonicalTarget,
                            requirement.allowRelatedSkill = $allowRelatedSkill,
                            requirement.allowAiInference = $allowAiInference,
                            requirement.enterpriseConfirmed = $enterpriseConfirmed,
                            requirement.sourceText = $sourceText,
                            requirement.sourceStatus = $sourceStatus,
                            requirement.confidence = $confidence,
                            requirement.requiredEvidenceType = $requiredEvidenceType,
                            requirement.parserVersion = $parserVersion,
                            requirement.modelVersion = $modelVersion,
                            requirement.promptVersion = $promptVersion,
                            requirement.isCurrent = $isCurrent,
                            requirement.graphVersion = $graphVersion,
                            requirement.updatedAt = datetime()
                        """, params(
                "projectionKey", requirementKey(requirement),
                "sourceId", value(requirement.requirementId),
                "sourceVersion", value(requirement.requirementVersion),
                "jobId", value(requirement.jobId),
                "requirementText", text(requirement.requirementText),
                "category", text(requirement.category),
                "importance", text(requirement.importance),
                "localWeight", value(requirement.localWeight),
                "threshold", decimal(requirement.threshold),
                "canonicalTarget", text(requirement.canonicalTarget),
                "allowRelatedSkill", value(requirement.allowRelatedSkill),
                "allowAiInference", value(requirement.allowAiInference),
                "enterpriseConfirmed", value(requirement.enterpriseConfirmed),
                "sourceText", text(requirement.sourceText),
                "sourceStatus", text(requirement.sourceStatus),
                "confidence", decimal(requirement.confidence),
                "requiredEvidenceType", text(requirement.requiredEvidenceType),
                "parserVersion", text(requirement.parserVersion),
                "modelVersion", text(requirement.modelVersion),
                "promptVersion", text(requirement.promptVersion),
                "isCurrent", current,
                "graphVersion", GRAPH_VERSION));

        if (attachToJob) {
            tx.run("""
                            MATCH (job:Job {id: $jobNodeId})
                            MATCH (requirement:Requirement {projectionKey: $projectionKey})
                            MERGE (job)-[rel:HAS_REQUIREMENT]->(requirement)
                            SET rel.sourceVersion = $sourceVersion,
                                rel.graphVersion = $graphVersion,
                                rel.updatedAt = datetime()
                            """, params("jobNodeId", jobNodeId(requirement.jobId),
                    "projectionKey", requirementKey(requirement), "sourceVersion", value(requirement.requirementVersion),
                    "graphVersion", GRAPH_VERSION));
        }
        projectRequirementSkills(tx, requirement);
    }

    private void projectEvidenceSkills(TransactionContext tx, ResumeEvidence evidence) {
        Set<String> skills = new LinkedHashSet<>(stringList(structured(evidence.structuredJson).get("skills")));
        if (skills.isEmpty() && "SKILL_CLAIM".equals(normalized(evidence.evidenceType))) skills.add(text(evidence.title));
        for (String skill : skills) {
            if (skill.isBlank()) continue;
            SkillNodes nodes = mergeSkillNodes(tx, skill);
            tx.run("""
                            MATCH (evidence:Evidence {projectionKey: $projectionKey})
                            MATCH (skill:Skill {id: $skillId})
                            MERGE (evidence)-[rel:USES_SKILL]->(skill)
                            SET rel.sourceId = $sourceId,
                                rel.sourceVersion = $sourceVersion,
                                rel.graphVersion = $graphVersion,
                                rel.updatedAt = datetime()
                            """, params("projectionKey", evidenceKey(evidence), "skillId", nodes.observedId(),
                    "sourceId", value(evidence.evidenceId), "sourceVersion", value(evidence.evidenceVersion),
                    "graphVersion", GRAPH_VERSION));
        }
    }

    private void projectRequirementSkills(TransactionContext tx, JobRequirement requirement) {
        if (!"SKILL".equals(normalized(requirement.category))) return;
        Set<String> skills = new LinkedHashSet<>();
        if (!text(requirement.canonicalTarget).isBlank()) skills.add(requirement.canonicalTarget);
        Map<String, Object> structured = structured(requirement.structuredJson);
        skills.addAll(stringList(structured.get("skills")));
        skills.addAll(stringList(structured.get("requiredSkills")));
        for (String skill : skills) {
            if (skill == null || skill.isBlank()) continue;
            SkillNodes nodes = mergeSkillNodes(tx, skill);
            tx.run("""
                            MATCH (requirement:Requirement {projectionKey: $projectionKey})
                            MATCH (skill:Skill {id: $skillId})
                            MERGE (requirement)-[rel:REQUIRES_SKILL]->(skill)
                            SET rel.sourceId = $sourceId,
                                rel.sourceVersion = $sourceVersion,
                                rel.graphVersion = $graphVersion,
                                rel.updatedAt = datetime()
                            """, params("projectionKey", requirementKey(requirement), "skillId", nodes.canonicalId(),
                    "sourceId", value(requirement.requirementId), "sourceVersion", value(requirement.requirementVersion),
                    "graphVersion", GRAPH_VERSION));
        }
    }

    private SkillNodes mergeSkillNodes(TransactionContext tx, String rawSkill) {
        String observedName = rawSkill.trim();
        String canonicalName = V2SkillRelationPolicy.canonical(observedName);
        if (canonicalName.isBlank()) canonicalName = observedName;
        String observedId = skillNodeId(observedName);
        String canonicalId = skillNodeId(canonicalName);
        tx.run("""
                        MERGE (skill:Skill {id: $skillId})
                        SET skill.name = $skillName,
                            skill.normalizedName = $normalizedName,
                            skill.nodeType = 'SKILL',
                            skill.graphVersion = $graphVersion,
                            skill.updatedAt = datetime()
                        """, params("skillId", observedId, "skillName", observedName,
                "normalizedName", SkillNormalizer.normalizeKey(observedName), "graphVersion", GRAPH_VERSION));
        if (!observedId.equals(canonicalId)) {
            tx.run("""
                            MERGE (canonical:Skill {id: $canonicalId})
                            SET canonical.name = $canonicalName,
                                canonical.normalizedName = $normalizedName,
                                canonical.nodeType = 'SKILL',
                                canonical.graphVersion = $graphVersion,
                                canonical.updatedAt = datetime()
                            WITH canonical
                            MATCH (observed:Skill {id: $observedId})
                            MERGE (observed)-[rel:ALIAS_OF]->(canonical)
                            SET rel.graphVersion = $graphVersion,
                                rel.updatedAt = datetime()
                            """, params("canonicalId", canonicalId, "canonicalName", canonicalName,
                    "normalizedName", SkillNormalizer.normalizeKey(canonicalName), "observedId", observedId,
                    "graphVersion", GRAPH_VERSION));
        }
        mergeFamilyAndTransferableSkills(tx, canonicalId, canonicalName);
        return new SkillNodes(observedId, canonicalId);
    }

    private void mergeFamilyAndTransferableSkills(TransactionContext tx, String canonicalId, String canonicalName) {
        tx.run("""
                        MATCH (skill:Skill {id: $skillId})-[rel:TRANSFERABLE_TO]-()
                        WHERE rel.graphVersion = $graphVersion
                        DELETE rel
                        """, params("skillId", canonicalId, "graphVersion", GRAPH_VERSION));
        SkillNormalizer.SkillFamily family = V2SkillRelationPolicy.familyOf(canonicalName);
        if (family != SkillNormalizer.SkillFamily.UNKNOWN) {
            String familyId = "skill-family:" + family.name().toLowerCase(Locale.ROOT);
            tx.run("""
                            MATCH (skill:Skill {id: $skillId})
                            MERGE (family:Skill {id: $familyId})
                            SET family.name = $familyName,
                                family.nodeType = 'FAMILY',
                                family.graphVersion = $graphVersion,
                                family.updatedAt = datetime()
                            MERGE (skill)-[rel:BELONGS_TO]->(family)
                            SET rel.graphVersion = $graphVersion,
                                rel.updatedAt = datetime()
                            """, params("skillId", canonicalId, "familyId", familyId,
                    "familyName", family.name(), "graphVersion", GRAPH_VERSION));
        }
        Collection<String> canonicalSkills = V2SkillRelationPolicy.canonicalSkills();
        for (String targetName : canonicalSkills) {
            String targetId = skillNodeId(targetName);
            if (canonicalId.equals(targetId)) continue;
            SkillNormalizer.SkillRelation relation = V2SkillRelationPolicy.relation(targetName, canonicalName);
            if (relation.type() != SkillNormalizer.MatchType.RELATED) continue;
            tx.run("""
                            MATCH (source:Skill {id: $sourceId})
                            MERGE (target:Skill {id: $targetId})
                            SET target.name = $targetName,
                                target.normalizedName = $normalizedName,
                                target.nodeType = 'SKILL',
                                target.graphVersion = $graphVersion,
                                target.updatedAt = datetime()
                            MERGE (source)-[rel:TRANSFERABLE_TO]->(target)
                            SET rel.coefficient = $coefficient,
                                rel.source = 'skill_dictionary',
                                rel.graphVersion = $graphVersion,
                                rel.updatedAt = datetime()
                            """, params("sourceId", canonicalId, "targetId", targetId, "targetName", targetName,
                    "normalizedName", SkillNormalizer.normalizeKey(targetName), "coefficient", relation.score(),
                    "graphVersion", GRAPH_VERSION));
        }
    }

    private void projectEvidenceProject(TransactionContext tx, ResumeEvidence evidence) {
        String projectId = "v2-project:" + value(evidence.evidenceId) + ":v" + value(evidence.evidenceVersion);
        tx.run("""
                        MATCH (evidence:Evidence {projectionKey: $projectionKey})
                        MERGE (project:Project {id: $projectId})
                        SET project.name = $name,
                            project.sourceId = $sourceId,
                            project.sourceVersion = $sourceVersion,
                            project.resumeId = $resumeId,
                            project.source = 'resume_evidence_v2',
                            project.graphVersion = $graphVersion,
                            project.updatedAt = datetime()
                        MERGE (evidence)-[rel:FROM_PROJECT]->(project)
                        SET rel.sourceId = $sourceId,
                            rel.sourceVersion = $sourceVersion,
                            rel.graphVersion = $graphVersion,
                            rel.updatedAt = datetime()
                        """, params("projectionKey", evidenceKey(evidence), "projectId", projectId,
                "name", text(evidence.title), "sourceId", value(evidence.evidenceId),
                "sourceVersion", value(evidence.evidenceVersion), "resumeId", value(evidence.resumeId),
                "graphVersion", GRAPH_VERSION));
    }

    private Map<String, Object> structured(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return mapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception ignored) {
            return Map.of();
        }
    }

    private static List<String> stringList(Object raw) {
        if (!(raw instanceof Collection<?> values)) return List.of();
        List<String> result = new ArrayList<>();
        for (Object value : values) {
            String text = text(value);
            if (!text.isBlank()) result.add(text);
        }
        return result;
    }

    private static String evidenceLabel(String type) {
        return switch (normalized(type)) {
            case "AWARD" -> "Award";
            case "CERTIFICATE" -> "Certificate";
            case "PORTFOLIO" -> "Portfolio";
            case "COMPETITION" -> "Competition";
            default -> "";
        };
    }

    private static String evidenceKey(ResumeEvidence evidence) {
        return "evidence:" + value(evidence.evidenceId) + ":v" + value(evidence.evidenceVersion);
    }

    private static String requirementKey(JobRequirement requirement) {
        return "requirement:" + value(requirement.requirementId) + ":v" + value(requirement.requirementVersion);
    }

    private static String resumeNodeId(Long resumeId) {
        return "resume:" + resumeId;
    }

    private static String jobNodeId(Long jobId) {
        return "job:" + jobId;
    }

    private static String skillNodeId(String name) {
        return "skill:" + normalizeText(name);
    }

    private static String normalizeText(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        normalized = normalized.replaceAll("\\s+", "_");
        normalized = normalized.replaceAll("[^a-z0-9_\\u4e00-\\u9fa5]", "_");
        return normalized.isBlank() ? "unknown" : normalized;
    }

    private static String normalized(String value) {
        return text(value).toUpperCase(Locale.ROOT);
    }

    private static String requiredText(String value, String field) {
        String text = text(value);
        if (text.isBlank()) throw new IllegalArgumentException(field + " is required");
        return text;
    }

    private static Long requiredId(Long value, String field) {
        if (value == null || value <= 0) throw new IllegalArgumentException(field + " is required");
        return value;
    }

    private static int requiredVersion(Integer value) {
        if (value == null || value <= 0) throw new IllegalArgumentException("sourceVersion is required");
        return value;
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static long value(Long value) {
        return value == null ? 0 : value;
    }

    private static int value(Integer value) {
        return value == null ? 0 : value;
    }

    private static double decimal(Double value) {
        return value == null ? 0 : value;
    }

    private static Map<String, Object> params(Object... entries) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index + 1 < entries.length; index += 2) {
            result.put(String.valueOf(entries[index]), entries[index + 1]);
        }
        return result;
    }

    public enum ProjectionResult {
        COMPLETED,
        SUPERSEDED
    }

    private record SkillNodes(String observedId, String canonicalId) {}
}
