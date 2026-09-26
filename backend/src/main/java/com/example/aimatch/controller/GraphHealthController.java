package com.example.aimatch.controller;

import org.neo4j.driver.Driver;
import org.neo4j.driver.Record;
import org.neo4j.driver.Session;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/graph")
public class GraphHealthController {
    private final Driver neo4jDriver;

    public GraphHealthController(Driver neo4jDriver) {
        this.neo4jDriver = neo4jDriver;
    }

    @GetMapping("/health")
    public ResponseEntity<String> health() {
        try (Session session = neo4jDriver.session()) {
            Record record = session.run("RETURN 1 AS ok").single();
            if (record.get("ok").asInt() == 1) {
                return ResponseEntity.ok("connected");
            }
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body("Neo4j health check returned unexpected result");
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(errorMessage(ex));
        }
    }

    private static String errorMessage(Exception ex) {
        String message = ex.getMessage();
        return message == null || message.isBlank() ? ex.getClass().getSimpleName() : message;
    }
}
