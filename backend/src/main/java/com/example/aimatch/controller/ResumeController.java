package com.example.aimatch.controller;

import com.example.aimatch.common.ApiResponse;
import com.example.aimatch.service.ResumeService;
import java.io.IOException;
import java.util.List;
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
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/resumes")
public class ResumeController {
    private final ResumeService resumeService;

    public ResumeController(ResumeService resumeService) {
        this.resumeService = resumeService;
    }

    @GetMapping("/my")
    public ApiResponse<List<Map<String, Object>>> my(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(resumeService.myResumes(auth));
    }

    @GetMapping("/recommendable")
    public ApiResponse<List<Map<String, Object>>> recommendable(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(resumeService.recommendableResumes(auth));
    }

    @GetMapping("/default")
    public ApiResponse<Map<String, Object>> defaultResume(@RequestHeader(value = "Authorization", required = false) String auth) throws IOException {
        return ApiResponse.ok(resumeService.defaultResume(auth));
    }

    @PutMapping("/my")
    public ApiResponse<Boolean> update(@RequestHeader(value = "Authorization", required = false) String auth,
                                       @RequestBody Map<String, Object> body) throws IOException {
        return ApiResponse.message("保存成功", resumeService.updateMyResume(auth, body));
    }

    @GetMapping("/{resumeId}")
    public ApiResponse<Map<String, Object>> detail(@RequestHeader(value = "Authorization", required = false) String auth,
                                                   @PathVariable Long resumeId) throws IOException {
        return ApiResponse.ok(resumeService.getMyResumeById(auth, resumeId));
    }

    @PutMapping("/{resumeId}")
    public ApiResponse<Boolean> updateById(@RequestHeader(value = "Authorization", required = false) String auth,
                                           @PathVariable Long resumeId,
                                           @RequestBody Map<String, Object> body) throws IOException {
        return ApiResponse.message("保存成功", resumeService.updateMyResumeById(auth, resumeId, body));
    }

    @PostMapping("/{resumeId}/default")
    public ApiResponse<Boolean> setDefault(@RequestHeader(value = "Authorization", required = false) String auth,
                                           @PathVariable Long resumeId) throws IOException {
        return ApiResponse.message("设置成功", resumeService.setDefaultResume(auth, resumeId));
    }

    @PatchMapping("/{resumeId}/owner-type")
    public ApiResponse<Map<String, Object>> updateOwnerType(@RequestHeader(value = "Authorization", required = false) String auth,
                                                            @PathVariable Long resumeId,
                                                            @RequestBody Map<String, Object> body) throws IOException {
        return ApiResponse.message("保存成功", resumeService.updateResumeOwnerType(auth, resumeId, body));
    }

    @DeleteMapping("/{resumeId}")
    public ApiResponse<Boolean> delete(@RequestHeader(value = "Authorization", required = false) String auth,
                                       @PathVariable Long resumeId) {
        return ApiResponse.message("删除成功", resumeService.deleteMyResume(auth, resumeId));
    }
}
