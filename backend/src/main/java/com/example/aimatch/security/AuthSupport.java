package com.example.aimatch.security;

import com.example.aimatch.common.AppException;
import com.example.aimatch.mapper.UserMapper;
import com.example.aimatch.pojo.entity.User;

public class AuthSupport {
    public static User requireUser(String auth, UserMapper users) {
        if (auth == null || !auth.startsWith("Bearer ")) {
            throw new AppException(401, "未登录或 Token 无效");
        }
        Long userId = AuthTokens.requireUserId(auth.substring(7));
        User user = users.findById(userId).orElseThrow(() -> new AppException(401, "用户不存在"));
        if (!"ENABLED".equals(user.status)) {
            throw new AppException(403, "用户已被禁用");
        }
        return user;
    }

    public static void requireRole(User user, String role) {
        if (!role.equals(user.userRole)) {
            throw new AppException(403, "无权限访问");
        }
    }
}
