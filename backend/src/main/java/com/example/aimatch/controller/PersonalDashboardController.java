package com.example.aimatch.controller;

import com.example.aimatch.common.ApiResponse;
import com.example.aimatch.service.PersonalDashboardService;
import java.io.IOException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/users/me/dashboard")
public class PersonalDashboardController {
    private final PersonalDashboardService dashboardService;

    public PersonalDashboardController(PersonalDashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping
    public ApiResponse<Map<String, Object>> myDashboard(@RequestHeader(value = "Authorization", required = false) String auth) throws IOException {
        return ApiResponse.ok(dashboardService.myDashboard(auth));
    }
}
