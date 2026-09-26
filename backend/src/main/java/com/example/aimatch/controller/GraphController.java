package com.example.aimatch.controller;

import com.example.aimatch.common.ApiResponse;
import com.example.aimatch.service.GraphService;
import java.io.IOException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/graphs")
public class GraphController {
    private final GraphService graphService;

    public GraphController(GraphService graphService) {
        this.graphService = graphService;
    }

    @GetMapping("/person/{resumeId}")
    public ApiResponse<Map<String, Object>> person(@RequestHeader(value = "Authorization", required = false) String auth,
                                                   @PathVariable Long resumeId) throws IOException {
        return ApiResponse.ok(graphService.personGraph(auth, resumeId));
    }

    @GetMapping("/job/{jobId}")
    public ApiResponse<Map<String, Object>> job(@RequestHeader(value = "Authorization", required = false) String auth,
                                                @PathVariable Long jobId) throws IOException {
        return ApiResponse.ok(graphService.jobGraph(auth, jobId));
    }
}
