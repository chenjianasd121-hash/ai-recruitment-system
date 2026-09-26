package com.example.aimatch.controller;

import com.example.aimatch.common.ApiResponse;
import com.example.aimatch.service.GraphSyncService;
import java.io.IOException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/graph")
public class Neo4jGraphController {
    private final GraphSyncService graphSyncService;

    public Neo4jGraphController(GraphSyncService graphSyncService) {
        this.graphSyncService = graphSyncService;
    }

    @PostMapping("/resume/{resumeId}/sync")
    public ApiResponse<Map<String, Object>> syncResume(@RequestHeader(value = "Authorization", required = false) String auth,
                                                       @PathVariable Long resumeId,
                                                       @RequestParam(defaultValue = "false") boolean includeAbility) throws IOException {
        return ApiResponse.ok(graphSyncService.syncResumeGraph(auth, resumeId, includeAbility));
    }

    @GetMapping("/resume/{resumeId}")
    public ApiResponse<Map<String, Object>> resumeGraph(@RequestHeader(value = "Authorization", required = false) String auth,
                                                        @PathVariable Long resumeId,
                                                        @RequestParam(defaultValue = "false") boolean includeAbility) {
        return ApiResponse.ok(graphSyncService.getResumeGraph(auth, resumeId, includeAbility));
    }

    @GetMapping("/person/current")
    public ApiResponse<Map<String, Object>> currentPersonGraph(@RequestHeader(value = "Authorization", required = false) String auth,
                                                               @RequestParam(defaultValue = "false") boolean includeAbility) {
        return ApiResponse.ok(graphSyncService.getCurrentPersonGraph(auth, includeAbility));
    }

    @PostMapping("/job/{jobId}/sync")
    public ApiResponse<Map<String, Object>> syncJob(@RequestHeader(value = "Authorization", required = false) String auth,
                                                    @PathVariable Long jobId) throws IOException {
        return ApiResponse.ok(graphSyncService.syncJobGraph(auth, jobId));
    }

    @GetMapping("/job/{jobId}")
    public ApiResponse<Map<String, Object>> jobGraph(@RequestHeader(value = "Authorization", required = false) String auth,
                                                     @PathVariable Long jobId) {
        return ApiResponse.ok(graphSyncService.getJobGraph(auth, jobId));
    }

    @GetMapping("/company/current")
    public ApiResponse<Map<String, Object>> currentCompanyGraph(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(graphSyncService.getCurrentCompanyGraph(auth));
    }
}
