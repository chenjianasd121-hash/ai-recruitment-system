package com.example.aimatch.controller;

import com.example.aimatch.common.ApiResponse;
import com.example.aimatch.common.PageData;
import com.example.aimatch.service.ApplicationService;
import com.example.aimatch.service.AuthService;
import java.util.Map;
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
@RequestMapping("/applications")
public class ApplicationController {
    private final ApplicationService applicationService;

    public ApplicationController(ApplicationService applicationService) {
        this.applicationService = applicationService;
    }

    @PostMapping
    public ApiResponse<Map<String, Object>> create(@RequestHeader(value = "Authorization", required = false) String auth,
                                                   @RequestBody Map<String, Object> body) {
        return ApiResponse.message("投递成功", applicationService.create(auth, body));
    }

    @PostMapping("/invite")
    public ApiResponse<Map<String, Object>> invite(@RequestHeader(value = "Authorization", required = false) String auth,
                                                   @RequestParam Long resumeId,
                                                   @RequestParam Long jobId) {
        return ApiResponse.message("邀约成功", applicationService.invite(auth, resumeId, jobId));
    }

    @GetMapping("/my")
    public ApiResponse<PageData<Map<String, Object>>> my(@RequestHeader(value = "Authorization", required = false) String auth,
                                                         @RequestParam(defaultValue = "1") int pageNum,
                                                         @RequestParam(required = false) Integer page,
                                                         @RequestParam(defaultValue = "10") int pageSize,
                                                         @RequestParam(required = false) Integer size) {
        return ApiResponse.ok(applicationService.myApplications(auth, resolvePage(pageNum, page), resolveSize(pageSize, size)));
    }

    @GetMapping("/my/summary")
    public ApiResponse<Map<String, Object>> mySummary(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(applicationService.myApplicationSummary(auth));
    }

    @GetMapping("/job/{jobId}")
    public ApiResponse<PageData<Map<String, Object>>> byJob(@RequestHeader(value = "Authorization", required = false) String auth,
                                                            @PathVariable Long jobId,
                                                            @RequestParam(defaultValue = "1") int pageNum,
                                                            @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(applicationService.jobApplications(auth, jobId, pageNum, pageSize));
    }

    @GetMapping("/company")
    public ApiResponse<PageData<Map<String, Object>>> company(@RequestHeader(value = "Authorization", required = false) String auth,
                                                              @RequestParam(defaultValue = "1") int pageNum,
                                                              @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(applicationService.companyApplications(auth, pageNum, pageSize));
    }

    @GetMapping("/{applicationId}")
    public ApiResponse<Map<String, Object>> detail(@RequestHeader(value = "Authorization", required = false) String auth,
                                                   @PathVariable Long applicationId) {
        return ApiResponse.ok(applicationService.detail(auth, applicationId));
    }

    @PostMapping("/{applicationId}/interviews")
    public ApiResponse<Map<String, Object>> createInterview(@RequestHeader(value = "Authorization", required = false) String auth,
                                                            @PathVariable Long applicationId,
                                                            @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.message("创建成功", applicationService.createInterview(auth, applicationId, body));
    }

    @PutMapping("/{applicationId}/status")
    public ApiResponse<Boolean> statusLegacy(@RequestHeader(value = "Authorization", required = false) String auth,
                                             @PathVariable Long applicationId,
                                             @RequestBody Map<String, Object> body) {
        return status(auth, applicationId, body);
    }

    @PatchMapping("/{applicationId}/status")
    public ApiResponse<Boolean> status(@RequestHeader(value = "Authorization", required = false) String auth,
                                       @PathVariable Long applicationId,
                                       @RequestBody Map<String, Object> body) {
        return ApiResponse.message("状态更新成功", applicationService.updateStatus(auth, applicationId, AuthService.str(body, "status")));
    }

    @PatchMapping("/{applicationId}/withdraw")
    public ApiResponse<Map<String, Object>> withdraw(@RequestHeader(value = "Authorization", required = false) String auth,
                                                     @PathVariable Long applicationId) {
        return ApiResponse.message("撤销成功", applicationService.withdraw(auth, applicationId));
    }

    private static int resolvePage(int pageNum, Integer page) {
        return page == null ? pageNum : page;
    }

    private static int resolveSize(int pageSize, Integer size) {
        return size == null ? pageSize : size;
    }
}
