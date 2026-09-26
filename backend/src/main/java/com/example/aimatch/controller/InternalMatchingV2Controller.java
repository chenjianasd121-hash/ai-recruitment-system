package com.example.aimatch.controller;

import com.example.aimatch.common.ApiResponse;
import com.example.aimatch.common.AppException;
import com.example.aimatch.mapper.UserMapper;
import com.example.aimatch.pojo.entity.User;
import com.example.aimatch.security.AuthSupport;
import com.example.aimatch.service.ResumeService;
import com.example.aimatch.service.matching.v2.MatchingEngineV2;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/matching-v2")
public class InternalMatchingV2Controller {
    private final UserMapper users;
    private final MatchingEngineV2 engine;

    public InternalMatchingV2Controller(UserMapper users, MatchingEngineV2 engine) {
        this.users = users;
        this.engine = engine;
    }

    @PostMapping("/preview")
    public ApiResponse<Map<String, Object>> preview(@RequestHeader(value = "Authorization", required = false) String auth,
                                                    @RequestBody Map<String, Object> body) {
        requireAdmin(auth);
        Long resumeId = Long.valueOf(ResumeService.intVal(body.get("resumeId"), 0));
        Long jobId = Long.valueOf(ResumeService.intVal(body.get("jobId"), 0));
        if (resumeId <= 0 || jobId <= 0) throw new AppException(400, "resumeId和jobId必须为有效ID");
        return ApiResponse.message("V2内部匹配计算完成", engine.run(resumeId, jobId));
    }

    @GetMapping("/runs/{runId}")
    public ApiResponse<Map<String, Object>> run(@RequestHeader(value = "Authorization", required = false) String auth,
                                                @PathVariable String runId) {
        requireAdmin(auth);
        return ApiResponse.ok(engine.getRun(runId));
    }

    private void requireAdmin(String auth) {
        User user = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(user, "ADMIN");
    }
}
