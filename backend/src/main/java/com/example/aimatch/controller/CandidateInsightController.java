package com.example.aimatch.controller;

import com.example.aimatch.common.ApiResponse;
import com.example.aimatch.service.CandidateInsightService;
import java.io.IOException;
import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/candidates")
public class CandidateInsightController {
    private final CandidateInsightService candidateInsightService;

    public CandidateInsightController(CandidateInsightService candidateInsightService) {
        this.candidateInsightService = candidateInsightService;
    }

    @PostMapping("/{candidateId}/insights")
    public ApiResponse<Map<String, Object>> generate(@RequestHeader(value = "Authorization", required = false) String auth,
                                                     @PathVariable Long candidateId,
                                                     @RequestBody(required = false) Map<String, Object> body) throws IOException {
        return ApiResponse.message("生成成功", candidateInsightService.generate(auth, candidateId, body));
    }
}
