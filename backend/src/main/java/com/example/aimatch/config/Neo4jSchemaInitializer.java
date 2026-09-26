package com.example.aimatch.config;

import jakarta.annotation.PostConstruct;
import java.util.List;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class Neo4jSchemaInitializer {
    private static final Logger log = LoggerFactory.getLogger(Neo4jSchemaInitializer.class);
    private static final List<String> CONSTRAINTS = List.of(
            "CREATE CONSTRAINT person_id_unique IF NOT EXISTS FOR (node:Person) REQUIRE node.id IS UNIQUE",
            "CREATE CONSTRAINT resume_id_unique IF NOT EXISTS FOR (node:Resume) REQUIRE node.id IS UNIQUE",
            "CREATE CONSTRAINT project_id_unique IF NOT EXISTS FOR (node:Project) REQUIRE node.id IS UNIQUE",
            "CREATE CONSTRAINT company_id_unique IF NOT EXISTS FOR (node:Company) REQUIRE node.id IS UNIQUE",
            "CREATE CONSTRAINT job_id_unique IF NOT EXISTS FOR (node:Job) REQUIRE node.id IS UNIQUE",
            "CREATE CONSTRAINT ability_id_unique IF NOT EXISTS FOR (node:Ability) REQUIRE node.id IS UNIQUE",
            "CREATE CONSTRAINT skill_id_unique IF NOT EXISTS FOR (node:Skill) REQUIRE node.id IS UNIQUE",
            "CREATE CONSTRAINT city_id_unique IF NOT EXISTS FOR (node:City) REQUIRE node.id IS UNIQUE",
            "CREATE CONSTRAINT evidence_projection_key_unique IF NOT EXISTS FOR (node:Evidence) REQUIRE node.projectionKey IS UNIQUE",
            "CREATE CONSTRAINT requirement_projection_key_unique IF NOT EXISTS FOR (node:Requirement) REQUIRE node.projectionKey IS UNIQUE",
            "CREATE CONSTRAINT award_id_unique IF NOT EXISTS FOR (node:Award) REQUIRE node.id IS UNIQUE",
            "CREATE CONSTRAINT certificate_id_unique IF NOT EXISTS FOR (node:Certificate) REQUIRE node.id IS UNIQUE",
            "CREATE CONSTRAINT portfolio_id_unique IF NOT EXISTS FOR (node:Portfolio) REQUIRE node.id IS UNIQUE",
            "CREATE CONSTRAINT competition_id_unique IF NOT EXISTS FOR (node:Competition) REQUIRE node.id IS UNIQUE",
            "CREATE INDEX evidence_source_lookup IF NOT EXISTS FOR (node:Evidence) ON (node.sourceId, node.sourceVersion)",
            "CREATE INDEX requirement_source_lookup IF NOT EXISTS FOR (node:Requirement) ON (node.sourceId, node.sourceVersion)"
    );

    private final Driver neo4jDriver;

    public Neo4jSchemaInitializer(Driver neo4jDriver) {
        this.neo4jDriver = neo4jDriver;
    }

    @PostConstruct
    public void initialize() {
        try (Session session = neo4jDriver.session()) {
            int initialized = 0;
            for (String statement : CONSTRAINTS) {
                try {
                    session.run(statement).consume();
                    initialized++;
                } catch (RuntimeException ex) {
                    log.warn("Neo4j constraint initialization skipped for statement [{}]: {}", statement, ex.getMessage());
                }
            }
            log.info("Neo4j V2 schema statements ready: {}/{}", initialized, CONSTRAINTS.size());
        } catch (RuntimeException ex) {
            log.warn("Neo4j schema initialization unavailable; matching continues without graph projection: {}", ex.getMessage());
        }
    }
}
