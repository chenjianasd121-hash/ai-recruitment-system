package com.example.aimatch.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.aimatch.service.match.SkillNormalizer;
import com.example.aimatch.service.matching.v2.GraphSkillRelationService;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.neo4j.driver.Session;

@EnabledIfSystemProperty(named = "neo4j.integration", matches = "true")
class Neo4jSkillRelationIntegrationTest {
    @Test
    void resolvesTransferableSkillAndRemovesTemporaryNodes() {
        String suffix = UUID.randomUUID().toString();
        String sourceId = "it-skill-source-" + suffix;
        String targetId = "it-skill-target-" + suffix;
        String sourceName = "candidate-skill-" + suffix;
        String targetName = "target-skill-" + suffix;
        try (Driver driver = GraphDatabase.driver(requiredProperty("neo4j.uri"),
                AuthTokens.basic(requiredProperty("neo4j.username"), requiredProperty("neo4j.password")))) {
            driver.verifyConnectivity();
            try {
                try (Session session = driver.session()) {
                    session.run("""
                            CREATE (source:Skill {id: $sourceId, normalizedName: $sourceKey})
                            CREATE (target:Skill {id: $targetId, normalizedName: $targetKey})
                            CREATE (source)-[:TRANSFERABLE_TO {coefficient: 0.55}]->(target)
                            """, Map.of(
                            "sourceId", sourceId,
                            "sourceKey", SkillNormalizer.normalizeKey(sourceName),
                            "targetId", targetId,
                            "targetKey", SkillNormalizer.normalizeKey(targetName))).consume();
                }

                GraphSkillRelationService.GraphRelation relation = new GraphSkillRelationService(driver)
                        .findBest(targetName, java.util.List.of(sourceName)).orElseThrow();

                assertEquals("GRAPH_TRANSFERABLE", relation.relationType());
                assertEquals(0.55, relation.coefficient(), 0.01);
            } finally {
                try (Session session = driver.session()) {
                    session.run("MATCH (node:Skill) WHERE node.id IN $ids DETACH DELETE node",
                            Map.of("ids", java.util.List.of(sourceId, targetId))).consume();
                }
            }
            try (Session session = driver.session()) {
                long remaining = session.run("MATCH (node:Skill) WHERE node.id IN $ids RETURN count(node) AS total",
                        Map.of("ids", java.util.List.of(sourceId, targetId))).single().get("total").asLong();
                assertEquals(0L, remaining);
            }
        }
    }

    @Test
    void ignoresGeneratedTransferableRelationRejectedByCurrentDictionary() {
        String suffix = UUID.randomUUID().toString();
        String sourceId = "it-stale-java-" + suffix;
        String targetId = "it-stale-redis-" + suffix;
        try (Driver driver = GraphDatabase.driver(requiredProperty("neo4j.uri"),
                AuthTokens.basic(requiredProperty("neo4j.username"), requiredProperty("neo4j.password")))) {
            try {
                try (Session session = driver.session()) {
                    session.run("""
                            CREATE (source:Skill {id: $sourceId, normalizedName: $sourceKey})
                            CREATE (target:Skill {id: $targetId, normalizedName: $targetKey})
                            CREATE (source)-[:TRANSFERABLE_TO {coefficient: 0.4, graphVersion: 'V2_GRAPH_1'}]->(target)
                            """, Map.of(
                            "sourceId", sourceId,
                            "sourceKey", SkillNormalizer.normalizeKey("Java"),
                            "targetId", targetId,
                            "targetKey", SkillNormalizer.normalizeKey("Redis"))).consume();
                }

                var relation = new GraphSkillRelationService(driver).findBest("Redis", java.util.List.of("Java"));
                assertTrue(relation.isEmpty(), "unexpected relation: " + relation.orElse(null));
            } finally {
                try (Session session = driver.session()) {
                    session.run("MATCH (node:Skill) WHERE node.id IN $ids DETACH DELETE node",
                            Map.of("ids", java.util.List.of(sourceId, targetId))).consume();
                }
            }
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "neo4j.cleanup.obsolete-relations", matches = "true")
    void removesObsoleteGeneratedRedisRelations() {
        try (Driver driver = GraphDatabase.driver(requiredProperty("neo4j.uri"),
                AuthTokens.basic(requiredProperty("neo4j.username"), requiredProperty("neo4j.password")));
             Session session = driver.session()) {
            session.run("""
                    MATCH (left:Skill)-[rel:TRANSFERABLE_TO]-(right:Skill)
                    WHERE rel.graphVersion STARTS WITH 'V2_GRAPH'
                      AND ((coalesce(left.normalizedName, '') = 'redis'
                            AND coalesce(right.normalizedName, '') IN ['java', 'spring', 'springboot'])
                        OR (coalesce(right.normalizedName, '') = 'redis'
                            AND coalesce(left.normalizedName, '') IN ['java', 'spring', 'springboot']))
                    DELETE rel
                    """).consume();
            session.run("""
                    MATCH (cache:Skill)-[rel:ALIAS_OF]-(redis:Skill)
                    WHERE rel.graphVersion STARTS WITH 'V2_GRAPH'
                      AND coalesce(cache.normalizedName, '') IN ['cache', '缓存', '本地缓存', '热点缓存', '缓存能力', '缓存中间件']
                      AND coalesce(redis.normalizedName, '') = 'redis'
                    DELETE rel
                    """).consume();

            long remaining = session.run("""
                    MATCH (left:Skill)-[rel:TRANSFERABLE_TO]-(right:Skill)
                    WHERE rel.graphVersion STARTS WITH 'V2_GRAPH'
                      AND ((coalesce(left.normalizedName, '') = 'redis'
                            AND coalesce(right.normalizedName, '') IN ['java', 'spring', 'springboot'])
                        OR (coalesce(right.normalizedName, '') = 'redis'
                            AND coalesce(left.normalizedName, '') IN ['java', 'spring', 'springboot']))
                    RETURN count(rel) AS total
                    """).single().get("total").asLong();
            assertEquals(0L, remaining);
        }
    }

    private static String requiredProperty(String key) {
        String value = System.getProperty(key);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing required system property: " + key);
        return value;
    }
}
