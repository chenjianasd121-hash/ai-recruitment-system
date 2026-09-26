package com.example.aimatch.service.matching.v2;

import com.example.aimatch.service.match.SkillNormalizer;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Result;
import org.neo4j.driver.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class GraphSkillRelationService {
    private static final Logger log = LoggerFactory.getLogger(GraphSkillRelationService.class);
    private final Driver driver;

    public GraphSkillRelationService(Driver driver) {
        this.driver = driver;
    }

    public Optional<GraphRelation> findBest(String target, Collection<String> candidates) {
        String targetKey = SkillNormalizer.normalizeKey(target);
        List<String> candidateKeys = new LinkedHashSet<>(candidates == null ? List.<String>of() : candidates).stream()
                .map(SkillNormalizer::normalizeKey).filter(value -> !value.isBlank()).toList();
        if (targetKey.isBlank() || candidateKeys.isEmpty()) return Optional.empty();
        try (Session session = driver.session()) {
            Result result = session.run("""
                    CALL {
                      WITH $candidateKeys AS candidateKeys, $targetKey AS targetKey
                      UNWIND candidateKeys AS candidateKey
                      MATCH (source:Skill), (target:Skill)
                      WHERE coalesce(source.normalizedName, source.canonicalKey, '') = candidateKey
                        AND coalesce(target.normalizedName, target.canonicalKey, '') = targetKey
                        AND elementId(source) = elementId(target)
                      RETURN candidateKey, 'GRAPH_EXACT' AS relationType, 1.0 AS coefficient, '' AS graphVersion
                      UNION ALL
                      WITH $candidateKeys AS candidateKeys, $targetKey AS targetKey
                      UNWIND candidateKeys AS candidateKey
                      MATCH (source:Skill)-[rel:ALIAS_OF]-(target:Skill)
                      WHERE coalesce(source.normalizedName, source.canonicalKey, '') = candidateKey
                        AND coalesce(target.normalizedName, target.canonicalKey, '') = targetKey
                      RETURN candidateKey, 'GRAPH_ALIAS' AS relationType, 1.0 AS coefficient,
                             coalesce(rel.graphVersion, '') AS graphVersion
                      UNION ALL
                      WITH $candidateKeys AS candidateKeys, $targetKey AS targetKey
                      UNWIND candidateKeys AS candidateKey
                      MATCH (source:Skill)-[:ALIAS_OF*0..1]->(sourceCanonical:Skill)-[sourceRel:BELONGS_TO]->(family:Skill)
                      MATCH (target:Skill)-[:ALIAS_OF*0..1]->(targetCanonical:Skill)-[targetRel:BELONGS_TO]->(family)
                      WHERE coalesce(source.normalizedName, source.canonicalKey, '') = candidateKey
                        AND coalesce(target.normalizedName, target.canonicalKey, '') = targetKey
                      RETURN candidateKey, 'GRAPH_FAMILY' AS relationType, 0.8 AS coefficient,
                             coalesce(sourceRel.graphVersion, targetRel.graphVersion, '') AS graphVersion
                      UNION ALL
                      WITH $candidateKeys AS candidateKeys, $targetKey AS targetKey
                      UNWIND candidateKeys AS candidateKey
                      MATCH (source:Skill)-[:ALIAS_OF*0..1]->(sourceCanonical:Skill)-[rel:TRANSFERABLE_TO]->(targetCanonical:Skill)
                      MATCH (target:Skill)-[:ALIAS_OF*0..1]->(targetCanonical)
                      WHERE coalesce(source.normalizedName, source.canonicalKey, '') = candidateKey
                        AND coalesce(target.normalizedName, target.canonicalKey, '') = targetKey
                      RETURN candidateKey, 'GRAPH_TRANSFERABLE' AS relationType, coalesce(rel.coefficient, 0.4) AS coefficient,
                             coalesce(rel.graphVersion, '') AS graphVersion
                    }
                    RETURN candidateKey, relationType, coefficient, graphVersion
                    ORDER BY coefficient DESC
                    """, Map.of("candidateKeys", candidateKeys, "targetKey", targetKey));
            while (result.hasNext()) {
                org.neo4j.driver.Record row = result.next();
                String candidateKey = row.get("candidateKey").asString();
                String relationType = row.get("relationType").asString();
                org.neo4j.driver.Value versionValue = row.get("graphVersion");
                String graphVersion = versionValue == null || versionValue.isNull() ? "" : versionValue.asString("");
                if (!generatedRelationAllowed(target, candidateKey, relationType, graphVersion)) continue;
                return Optional.of(new GraphRelation(candidateKey, relationType,
                        Math.max(0, Math.min(1, row.get("coefficient").asDouble()))));
            }
            return Optional.empty();
        } catch (RuntimeException ex) {
            log.warn("V2 graph relation lookup unavailable, target={}, message={}", target, ex.getMessage());
            return Optional.empty();
        }
    }

    static boolean generatedRelationAllowed(String target, String candidate, String relationType, String graphVersion) {
        boolean knownPair = V2SkillRelationPolicy.isKnownSkill(target) && V2SkillRelationPolicy.isKnownSkill(candidate);
        boolean generated = graphVersion != null && (graphVersion.startsWith("V2_GRAPH")
                || graphVersion.startsWith("neo4j-projection-v2."));
        SkillNormalizer.MatchType current = V2SkillRelationPolicy.relation(target, candidate).type();
        if (!generated) return !knownPair || current != SkillNormalizer.MatchType.NONE;
        return switch (relationType) {
            case "GRAPH_EXACT" -> current == SkillNormalizer.MatchType.EXACT;
            case "GRAPH_ALIAS" -> current == SkillNormalizer.MatchType.EXACT || current == SkillNormalizer.MatchType.ALIAS;
            case "GRAPH_FAMILY" -> current == SkillNormalizer.MatchType.FAMILY;
            case "GRAPH_TRANSFERABLE" -> current == SkillNormalizer.MatchType.RELATED;
            default -> false;
        };
    }

    public record GraphRelation(String candidateKey, String relationType, double coefficient) {
    }
}
