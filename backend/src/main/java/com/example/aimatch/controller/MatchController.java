package com.example.aimatch.controller;

import com.example.aimatch.common.ApiResponse;
import com.example.aimatch.common.PageData;
import com.example.aimatch.service.MatchService;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/matches")
public class MatchController {
    private final MatchService matchService;

    public MatchController(MatchService matchService) {
        this.matchService = matchService;
    }

    @GetMapping("/jobs/recommend")
    public ApiResponse<PageData<Map<String, Object>>> jobs(@RequestHeader(value = "Authorization", required = false) String auth,
                                                           @RequestParam(required = false) Long resumeId,
                                                           @RequestParam(defaultValue = "") String city,
                                                           @RequestParam(defaultValue = "0") int minScore,
                                                           @RequestParam(required = false) Integer expectedSalaryK,
                                                           @RequestParam(defaultValue = "1") int pageNum,
                                                           @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(matchService.recommendedJobs(auth, resumeId, city, minScore, expectedSalaryK, pageNum, pageSize));
    }

    @PostMapping("/jobs/recommend")
    public ApiResponse<Map<String, Object>> recommendJobs(@RequestHeader(value = "Authorization", required = false) String auth,
                                                          @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(matchService.recommendJobs(auth, body));
    }

    @PostMapping("/jobs/recommend/tasks")
    public ApiResponse<Map<String, Object>> startRecommendJobsTask(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                   @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(matchService.startRecommendJobsTask(auth, body));
    }

    @GetMapping("/jobs/recommend/tasks/{taskId}")
    public ApiResponse<Map<String, Object>> recommendJobsTask(@RequestHeader(value = "Authorization", required = false) String auth,
                                                              @PathVariable String taskId) {
        return ApiResponse.ok(matchService.recommendJobsTask(auth, taskId));
    }

    @GetMapping("/candidates/recommend")
    public ApiResponse<PageData<Map<String, Object>>> candidates(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                 @RequestParam Long jobId,
                                                                 @RequestParam(defaultValue = "0") int minScore,
                                                                 @RequestParam(required = false) Integer minWorkYears,
                                                                 @RequestParam(required = false) Integer maxWorkYears,
                                                                 @RequestParam(defaultValue = "1") int pageNum,
                                                                 @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(matchService.recommendedCandidates(auth, jobId, minScore, minWorkYears, maxWorkYears, pageNum, pageSize));
    }

    @PostMapping("/candidates/recommend")
    public ApiResponse<Map<String, Object>> recommendCandidates(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(matchService.recommendCandidates(auth, body));
    }

    @PostMapping("/candidates/recommend/tasks")
    public ApiResponse<Map<String, Object>> startRecommendCandidatesTask(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                         @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(matchService.startRecommendCandidatesTask(auth, body));
    }

    @GetMapping("/candidates/recommend/tasks/{taskId}")
    public ApiResponse<Map<String, Object>> recommendCandidatesTask(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                    @PathVariable String taskId) {
        return ApiResponse.ok(matchService.recommendCandidatesTask(auth, taskId));
    }

    @PostMapping("/inference/tasks/status")
    public ApiResponse<Map<String, Object>> inferenceTasksStatus(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                 @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(matchService.inferenceTasksStatus(auth, body));
    }

    @GetMapping("/detail")
    public ApiResponse<Map<String, Object>> detail(@RequestHeader(value = "Authorization", required = false) String auth,
                                                   @RequestParam Long resumeId,
                                                   @RequestParam Long jobId) {
        return ApiResponse.ok(matchService.detail(auth, resumeId, jobId));
    }
}
