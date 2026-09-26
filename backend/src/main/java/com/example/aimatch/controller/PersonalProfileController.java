package com.example.aimatch.controller;

import com.example.aimatch.common.ApiResponse;
import com.example.aimatch.service.PersonalProfileService;
import java.io.IOException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PersonalProfileController {
    private final PersonalProfileService profileService;

    public PersonalProfileController(PersonalProfileService profileService) {
        this.profileService = profileService;
    }

    @GetMapping({"/users/me/profile", "/profile"})
    public ApiResponse<Map<String, Object>> profile(@RequestHeader(value = "Authorization", required = false) String auth) throws IOException {
        return ApiResponse.ok(profileService.profile(auth));
    }

    @PutMapping({"/users/me/profile", "/profile"})
    public ApiResponse<Map<String, Object>> updateProfile(@RequestHeader(value = "Authorization", required = false) String auth,
                                                          @RequestBody Map<String, Object> body) throws IOException {
        return ApiResponse.message("保存成功", profileService.updateProfile(auth, body));
    }

    @PostMapping("/users/me/profile/infer-skills")
    public ApiResponse<Map<String, Object>> inferSkills(@RequestHeader(value = "Authorization", required = false) String auth,
                                                        @RequestBody Map<String, Object> body) throws IOException {
        return ApiResponse.message("识别成功", profileService.inferSkills(auth, body));
    }

    @PutMapping({"/users/me/profile/settings", "/profile/settings"})
    public ApiResponse<Map<String, Object>> updateSettings(@RequestHeader(value = "Authorization", required = false) String auth,
                                                           @RequestBody Map<String, Object> body) throws IOException {
        return ApiResponse.message("保存成功", profileService.updateSettings(auth, body));
    }
}
