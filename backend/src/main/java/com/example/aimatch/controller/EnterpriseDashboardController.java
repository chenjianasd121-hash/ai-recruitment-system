package com.example.aimatch.controller;

import com.example.aimatch.common.ApiResponse;
import com.example.aimatch.service.EnterpriseDashboardService;
import java.io.IOException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/enterprises/me/dashboard")
public class EnterpriseDashboardController {
    private final EnterpriseDashboardService dashboardService;

    public EnterpriseDashboardController(EnterpriseDashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping
    public ApiResponse<Map<String, Object>> myDashboard(@RequestHeader(value = "Authorization", required = false) String auth) throws IOException {
        return ApiResponse.ok(dashboardService.myDashboard(auth));
    }

    @GetMapping("/report")
    public ApiResponse<Map<String, Object>> myDashboardReport(@RequestHeader(value = "Authorization", required = false) String auth) throws IOException {
        return ApiResponse.ok(dashboardService.myDashboardReport(auth));
    }
}
