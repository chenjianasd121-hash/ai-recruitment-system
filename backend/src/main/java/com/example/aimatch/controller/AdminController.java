package com.example.aimatch.controller;

import com.example.aimatch.common.ApiResponse;
import com.example.aimatch.common.PageData;
import com.example.aimatch.service.AdminModelConfigService;
import com.example.aimatch.service.AdminService;
import com.example.aimatch.service.AuthService;
import com.example.aimatch.service.MonitoringService;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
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
@RequestMapping("/admin")
public class AdminController {
    private final AdminService adminService;
    private final MonitoringService monitoringService;
    private final AdminModelConfigService modelConfigService;

    public AdminController(AdminService adminService, MonitoringService monitoringService, AdminModelConfigService modelConfigService) {
        this.adminService = adminService;
        this.monitoringService = monitoringService;
        this.modelConfigService = modelConfigService;
    }

    @GetMapping("/users")
    public ApiResponse<PageData<Map<String, Object>>> users(@RequestHeader(value = "Authorization", required = false) String auth,
                                                            @RequestParam(defaultValue = "") String keyword,
                                                            @RequestParam(defaultValue = "") String userRole,
                                                            @RequestParam(defaultValue = "") String status,
                                                            @RequestParam(defaultValue = "1") int pageNum,
                                                            @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(adminService.users(auth, keyword, userRole, status, pageNum, pageSize));
    }

    @PostMapping("/users")
    public ApiResponse<Map<String, Object>> createUser(@RequestHeader(value = "Authorization", required = false) String auth,
                                                       @RequestBody Map<String, Object> body) {
        return ApiResponse.message("用户创建成功", adminService.createUser(auth, body));
    }

    @PatchMapping("/users/{userId}")
    public ApiResponse<Map<String, Object>> updateUser(@RequestHeader(value = "Authorization", required = false) String auth,
                                                       @PathVariable Long userId,
                                                       @RequestBody Map<String, Object> body) {
        return ApiResponse.message("用户更新成功", adminService.updateUser(auth, userId, body));
    }

    @DeleteMapping("/users/{userId}")
    public ApiResponse<Boolean> deleteUser(@RequestHeader(value = "Authorization", required = false) String auth,
                                           @PathVariable Long userId) {
        return ApiResponse.message("用户删除成功", adminService.deleteUser(auth, userId));
    }

    @PutMapping("/users/{userId}/status")
    public ApiResponse<Boolean> statusLegacy(@RequestHeader(value = "Authorization", required = false) String auth,
                                             @PathVariable Long userId,
                                             @RequestBody Map<String, Object> body) {
        return status(auth, userId, body);
    }

    @PatchMapping("/users/{userId}/status")
    public ApiResponse<Boolean> status(@RequestHeader(value = "Authorization", required = false) String auth,
                                       @PathVariable Long userId,
                                       @RequestBody Map<String, Object> body) {
        return ApiResponse.message("操作成功", adminService.updateUserStatus(auth, userId, AuthService.str(body, "status")));
    }

    @GetMapping("/documents")
    public ApiResponse<PageData<Map<String, Object>>> docs(@RequestHeader(value = "Authorization", required = false) String auth,
                                                           @RequestParam(defaultValue = "1") int pageNum,
                                                           @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(adminService.documents(auth, pageNum, pageSize));
    }

    @GetMapping("/jobs")
    public ApiResponse<PageData<Map<String, Object>>> jobs(@RequestHeader(value = "Authorization", required = false) String auth,
                                                           @RequestParam(defaultValue = "") String keyword,
                                                           @RequestParam(defaultValue = "") String department,
                                                           @RequestParam(defaultValue = "") String city,
                                                           @RequestParam(defaultValue = "") String status,
                                                           @RequestParam(defaultValue = "1") int pageNum,
                                                           @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(adminService.jobs(auth, keyword, department, city, status, pageNum, pageSize));
    }

    @GetMapping("/jobs/summary")
    public ApiResponse<Map<String, Object>> jobSummary(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(adminService.jobSummary(auth));
    }

    @GetMapping("/jobs/{jobId}")
    public ApiResponse<Map<String, Object>> jobDetail(@RequestHeader(value = "Authorization", required = false) String auth,
                                                      @PathVariable Long jobId) {
        return ApiResponse.ok(adminService.jobDetail(auth, jobId));
    }

    @PatchMapping("/jobs/{jobId}")
    public ApiResponse<Map<String, Object>> updateJob(@RequestHeader(value = "Authorization", required = false) String auth,
                                                      @PathVariable Long jobId,
                                                      @RequestBody Map<String, Object> body) throws IOException {
        return ApiResponse.message("职位更新成功", adminService.updateJob(auth, jobId, body));
    }

    @PatchMapping("/jobs/{jobId}/status")
    public ApiResponse<Boolean> updateJobStatus(@RequestHeader(value = "Authorization", required = false) String auth,
                                                @PathVariable Long jobId,
                                                @RequestBody Map<String, Object> body) {
        return ApiResponse.message("职位状态已更新", adminService.updateJobStatus(auth, jobId, AuthService.str(body, "status")));
    }

    @GetMapping("/resumes")
    public ApiResponse<PageData<Map<String, Object>>> resumes(@RequestHeader(value = "Authorization", required = false) String auth,
                                                              @RequestParam(defaultValue = "") String keyword,
                                                              @RequestParam(defaultValue = "") String educationLevel,
                                                              @RequestParam(defaultValue = "") String experience,
                                                              @RequestParam(defaultValue = "") String expectedCity,
                                                              @RequestParam(defaultValue = "") String parseStatus,
                                                              @RequestParam(defaultValue = "1") int pageNum,
                                                              @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(adminService.resumes(auth, keyword, educationLevel, experience, expectedCity, parseStatus, pageNum, pageSize));
    }

    @GetMapping("/resumes/summary")
    public ApiResponse<Map<String, Object>> resumeSummary(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(adminService.resumeSummary(auth));
    }

    @GetMapping("/resumes/{resumeId}")
    public ApiResponse<Map<String, Object>> resumeDetail(@RequestHeader(value = "Authorization", required = false) String auth,
                                                         @PathVariable Long resumeId) {
        return ApiResponse.ok(adminService.resumeDetail(auth, resumeId));
    }

    @PatchMapping("/resumes/{resumeId}")
    public ApiResponse<Map<String, Object>> updateResume(@RequestHeader(value = "Authorization", required = false) String auth,
                                                         @PathVariable Long resumeId,
                                                         @RequestBody Map<String, Object> body) throws IOException {
        return ApiResponse.message("简历更新成功", adminService.updateResume(auth, resumeId, body));
    }

    @DeleteMapping("/resumes/{resumeId}")
    public ApiResponse<Boolean> deleteResume(@RequestHeader(value = "Authorization", required = false) String auth,
                                             @PathVariable Long resumeId) {
        return ApiResponse.message("简历删除成功", adminService.deleteResume(auth, resumeId));
    }

    @GetMapping("/enterprises")
    public ApiResponse<PageData<Map<String, Object>>> enterprises(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                  @RequestParam(defaultValue = "") String authStatus,
                                                                  @RequestParam(defaultValue = "1") int pageNum,
                                                                  @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(adminService.enterprises(auth, authStatus, pageNum, pageSize));
    }

    @PatchMapping("/enterprises/{enterpriseId}/audit")
    public ApiResponse<Boolean> auditEnterprise(@RequestHeader(value = "Authorization", required = false) String auth,
                                                @PathVariable Long enterpriseId,
                                                @RequestBody Map<String, Object> body) {
        return ApiResponse.message("审核操作成功", adminService.auditEnterprise(auth, enterpriseId, AuthService.str(body, "authStatus")));
    }

    @GetMapping("/enterprise-audits")
    public ApiResponse<PageData<Map<String, Object>>> enterpriseAudits(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                       @RequestParam(defaultValue = "") String authStatus,
                                                                       @RequestParam(defaultValue = "1") int pageNum,
                                                                       @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(adminService.enterpriseAudits(auth, authStatus, pageNum, pageSize));
    }

    @GetMapping("/enterprise-audits/summary")
    public ApiResponse<Map<String, Object>> enterpriseAuditSummary(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(adminService.enterpriseAuditSummary(auth));
    }

    @GetMapping("/security-logs")
    public ApiResponse<PageData<Map<String, Object>>> securityLogs(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                   @RequestParam(defaultValue = "") String keyword,
                                                                   @RequestParam(defaultValue = "") String actionType,
                                                                   @RequestParam(defaultValue = "") String status,
                                                                   @RequestParam(defaultValue = "") String riskLevel,
                                                                   @RequestParam(defaultValue = "7D") String dateRange,
                                                                   @RequestParam(defaultValue = "1") int pageNum,
                                                                   @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(adminService.securityLogs(auth, keyword, actionType, status, riskLevel, dateRange, pageNum, pageSize));
    }

    @GetMapping("/security-logs/summary")
    public ApiResponse<Map<String, Object>> securityLogSummary(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(adminService.securityLogSummary(auth));
    }

    @GetMapping("/dashboard/overview")
    public ApiResponse<Map<String, Object>> overview(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(adminService.overview(auth));
    }

    @GetMapping({"/dashboard/trends", "/dashboard/summary/trends", "/dashboard/supplements"})
    public ApiResponse<Map<String, Object>> dashboardTrends(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(adminService.dashboardTrends(auth));
    }

    @PostMapping("/dashboard/reports/operation")
    public ApiResponse<Map<String, Object>> operationReport(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(adminService.operationReport(auth));
    }

    @PostMapping("/dashboard/reports/graph")
    public ApiResponse<Map<String, Object>> graphReport(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(adminService.graphReport(auth));
    }

    @GetMapping("/ai-tasks")
    public ApiResponse<PageData<Map<String, Object>>> aiTasks(@RequestHeader(value = "Authorization", required = false) String auth,
                                                              @RequestParam(defaultValue = "") String status,
                                                              @RequestParam(defaultValue = "") String documentType,
                                                              @RequestParam(defaultValue = "1") int pageNum,
                                                              @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(adminService.aiTasks(auth, status, documentType, pageNum, pageSize));
    }

    @GetMapping("/ai-tasks/summary")
    public ApiResponse<Map<String, Object>> aiTaskSummary(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(adminService.aiTaskSummary(auth));
    }

    @GetMapping("/ai-tasks/{taskId}")
    public ApiResponse<Map<String, Object>> aiTaskDetail(@RequestHeader(value = "Authorization", required = false) String auth,
                                                         @PathVariable String taskId) {
        return ApiResponse.ok(adminService.aiTaskDetail(auth, taskId));
    }

    @PostMapping("/ai-tasks/{taskId}/retry")
    public ApiResponse<Map<String, Object>> retryAiTask(@RequestHeader(value = "Authorization", required = false) String auth,
                                                        @PathVariable String taskId) throws IOException {
        return ApiResponse.message("解析任务已重新触发", adminService.retryAiTask(auth, taskId));
    }

    @GetMapping("/match-traces/overview")
    public ApiResponse<Map<String, Object>> matchTraceOverview(@RequestHeader(value = "Authorization", required = false) String auth,
                                                               @RequestParam(defaultValue = "3") int limit) {
        return ApiResponse.ok(adminService.matchTraceOverview(auth, limit));
    }

    @GetMapping("/match-traces/v2-algorithm")
    public ApiResponse<Map<String, Object>> v2AlgorithmConfig(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(adminService.v2AlgorithmConfig(auth));
    }

    @PutMapping("/match-traces/v2-algorithm")
    public ApiResponse<Map<String, Object>> updateV2AlgorithmConfig(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                    @RequestBody Map<String, Object> body) {
        return ApiResponse.message("V2算法配置已保存", adminService.updateV2AlgorithmConfig(auth, body));
    }

    @PostMapping("/match-traces/v2-algorithm/reset")
    public ApiResponse<Map<String, Object>> resetV2AlgorithmConfig(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.message("V2算法配置已恢复默认", adminService.resetV2AlgorithmConfig(auth));
    }

    @PostMapping("/match-traces/tuning-suggestions")
    public ApiResponse<Map<String, Object>> matchTraceTuningSuggestions(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(adminService.matchTraceTuningSuggestions(auth));
    }

    @GetMapping("/match-traces/{traceId}")
    public ApiResponse<Map<String, Object>> matchTraceDetail(@RequestHeader(value = "Authorization", required = false) String auth,
                                                             @PathVariable String traceId) {
        return ApiResponse.ok(adminService.matchTraceDetail(auth, traceId));
    }

    @GetMapping({"/monitoring/overview", "/monitoring/summary"})
    public ApiResponse<Map<String, Object>> monitoringOverview(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(monitoringService.overview(auth));
    }

    @GetMapping("/monitoring/services")
    public ApiResponse<PageData<Map<String, Object>>> monitoringServices(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                         @RequestParam(defaultValue = "1") int pageNum,
                                                                         @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(monitoringService.services(auth, pageNum, pageSize));
    }

    @GetMapping({"/model-config", "/models/configs"})
    public ApiResponse<Map<String, Object>> modelConfig(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(modelConfigService.modelConfig(auth));
    }

    @GetMapping("/dashboard/parse-tasks")
    public ApiResponse<List<Map<String, Object>>> parseTasks(@RequestHeader(value = "Authorization", required = false) String auth,
                                                             @RequestParam(defaultValue = "10") int limit) {
        return ApiResponse.ok(adminService.parseTasks(auth, limit));
    }
}
