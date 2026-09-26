package com.example.aimatch.controller;

import com.example.aimatch.common.ApiResponse;
import com.example.aimatch.common.PageData;
import com.example.aimatch.service.AuthService;
import com.example.aimatch.service.JobService;
import com.example.aimatch.service.matching.v2.JobV2ConfigurationService;
import java.io.IOException;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/jobs")
public class JobController {
    private final JobService jobService;
    private final JobV2ConfigurationService v2ConfigurationService;

    public JobController(JobService jobService, JobV2ConfigurationService v2ConfigurationService) {
        this.jobService = jobService;
        this.v2ConfigurationService = v2ConfigurationService;
    }

    @PostMapping
    public ApiResponse<Map<String, Object>> create(@RequestHeader(value = "Authorization", required = false) String auth,
                                                   @RequestBody Map<String, Object> body) throws IOException {
        return ApiResponse.message("创建成功", jobService.create(auth, body));
    }

    @PostMapping("/parse-jd-text")
    public ApiResponse<Map<String, Object>> parseJdText(@RequestHeader(value = "Authorization", required = false) String auth,
                                                        @RequestBody Map<String, Object> body) throws IOException {
        return ApiResponse.message("解析成功", jobService.parseJdText(auth, body));
    }

    @GetMapping("/{jobId}/requirements")
    public ApiResponse<Map<String, Object>> requirements(@RequestHeader(value = "Authorization", required = false) String auth,
                                                         @PathVariable Long jobId) {
        return ApiResponse.ok(v2ConfigurationService.getRequirements(auth, jobId));
    }

    @PutMapping("/{jobId}/requirements")
    public ApiResponse<Map<String, Object>> updateRequirements(@RequestHeader(value = "Authorization", required = false) String auth,
                                                               @PathVariable Long jobId,
                                                               @RequestBody Map<String, Object> body) throws IOException {
        return ApiResponse.message("V2岗位要求草稿已保存", v2ConfigurationService.saveRequirements(auth, jobId, body));
    }

    @GetMapping("/{jobId}/weights")
    public ApiResponse<Map<String, Object>> weights(@RequestHeader(value = "Authorization", required = false) String auth,
                                                    @PathVariable Long jobId) {
        return ApiResponse.ok(v2ConfigurationService.getWeights(auth, jobId));
    }

    @PutMapping("/{jobId}/weights")
    public ApiResponse<Map<String, Object>> updateWeights(@RequestHeader(value = "Authorization", required = false) String auth,
                                                          @PathVariable Long jobId,
                                                          @RequestBody Map<String, Object> body) {
        return ApiResponse.message("V2岗位权重草稿已保存", v2ConfigurationService.saveWeights(auth, jobId, body));
    }

    @PostMapping("/{jobId}/requirements/confirm")
    public ApiResponse<Map<String, Object>> confirmRequirements(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                @PathVariable Long jobId) {
        return ApiResponse.message("V2岗位标准已确认", v2ConfigurationService.confirm(auth, jobId));
    }

    @GetMapping("/{jobId}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable Long jobId) throws IOException {
        return ApiResponse.ok(jobService.detail(jobId));
    }

    @GetMapping("/my")
    public ApiResponse<PageData<Map<String, Object>>> my(@RequestHeader(value = "Authorization", required = false) String auth,
                                                         @RequestParam(defaultValue = "1") int pageNum,
                                                         @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(jobService.myJobs(auth, pageNum, pageSize));
    }

    @GetMapping("/recommendable")
    public ApiResponse<java.util.List<Map<String, Object>>> recommendable(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(jobService.recommendableJobs(auth));
    }

    @GetMapping
    public ApiResponse<PageData<Map<String, Object>>> list(@RequestParam(defaultValue = "") String keyword,
                                                           @RequestParam(defaultValue = "") String city,
                                                           @RequestParam(defaultValue = "1") int pageNum,
                                                           @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(jobService.list(keyword, city, pageNum, pageSize));
    }

    @PutMapping("/{jobId}")
    public ApiResponse<Boolean> update(@RequestHeader(value = "Authorization", required = false) String auth,
                                       @PathVariable Long jobId,
                                       @RequestBody Map<String, Object> body) throws IOException {
        return ApiResponse.message("修改成功", jobService.update(auth, jobId, body));
    }

    @DeleteMapping("/{jobId}")
    public ApiResponse<Boolean> delete(@RequestHeader(value = "Authorization", required = false) String auth,
                                       @PathVariable Long jobId) {
        return ApiResponse.message("删除成功", jobService.delete(auth, jobId));
    }

    @PutMapping("/{jobId}/close")
    public ApiResponse<Boolean> closeLegacy(@RequestHeader(value = "Authorization", required = false) String auth,
                                            @PathVariable Long jobId) {
        return ApiResponse.message("职位已关闭", jobService.updateStatus(auth, jobId, "CLOSED"));
    }

    @PatchMapping("/{jobId}/status")
    public ApiResponse<Boolean> status(@RequestHeader(value = "Authorization", required = false) String auth,
                                       @PathVariable Long jobId,
                                       @RequestBody Map<String, Object> body) {
        return ApiResponse.message("职位状态已更新", jobService.updateStatus(auth, jobId, AuthService.str(body, "status")));
    }
}
