package com.example.aimatch.controller;

import com.example.aimatch.common.ApiResponse;
import com.example.aimatch.service.EnterpriseService;
import java.io.IOException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/enterprises")
public class EnterpriseController {
    private final EnterpriseService enterpriseService;

    public EnterpriseController(EnterpriseService enterpriseService) {
        this.enterpriseService = enterpriseService;
    }

    @GetMapping("/my")
    public ApiResponse<Map<String, Object>> my(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(enterpriseService.myEnterprise(auth));
    }

    @GetMapping("/me")
    public ApiResponse<Map<String, Object>> me(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(enterpriseService.myEnterprise(auth));
    }

    @PutMapping("/my")
    public ApiResponse<Boolean> update(@RequestHeader(value = "Authorization", required = false) String auth,
                                       @RequestBody Map<String, Object> body) {
        return ApiResponse.message("保存成功", enterpriseService.updateMyEnterprise(auth, body));
    }

    @PutMapping("/me")
    public ApiResponse<Boolean> updateMe(@RequestHeader(value = "Authorization", required = false) String auth,
                                         @RequestBody Map<String, Object> body) {
        return ApiResponse.message("保存成功", enterpriseService.updateMyEnterprise(auth, body));
    }

    @PostMapping("/me/brand-story-polish")
    public ApiResponse<Map<String, Object>> polishBrandStory(@RequestHeader(value = "Authorization", required = false) String auth,
                                                             @RequestBody Map<String, Object> body) throws IOException {
        return ApiResponse.message("生成成功", enterpriseService.polishBrandStory(auth, body));
    }
}
