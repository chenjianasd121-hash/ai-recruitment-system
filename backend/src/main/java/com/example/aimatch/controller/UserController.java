package com.example.aimatch.controller;

import com.example.aimatch.common.ApiResponse;
import com.example.aimatch.service.UserService;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.MediaType;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/users")
public class UserController {
    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/me")
    public ApiResponse<Map<String, Object>> me(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(userService.currentUser(auth));
    }

    @PutMapping("/me")
    public ApiResponse<Boolean> update(@RequestHeader(value = "Authorization", required = false) String auth,
                                       @RequestBody Map<String, Object> body) {
        return ApiResponse.message("修改成功", userService.updateCurrentUser(auth, body));
    }

    @PostMapping(value = "/me/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String, Object>> avatar(@RequestHeader(value = "Authorization", required = false) String auth,
                                                   @RequestParam("file") MultipartFile file) throws Exception {
        return ApiResponse.message("头像上传成功", userService.uploadAvatar(auth, file));
    }

    @DeleteMapping("/me/avatar")
    public ApiResponse<Map<String, Object>> removeAvatar(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.message("头像已移除", userService.removeAvatar(auth));
    }

    @PutMapping("/me/password")
    public ApiResponse<Boolean> password(@RequestHeader(value = "Authorization", required = false) String auth,
                                         @RequestBody Map<String, Object> body) {
        return ApiResponse.message("密码修改成功", userService.updatePassword(auth, body));
    }
}
