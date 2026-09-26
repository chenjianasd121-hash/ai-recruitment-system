package com.example.aimatch.security;

import com.example.aimatch.common.AppException;
import org.springframework.stereotype.Component;

@Component
public class AuthTokens {
    private static JwtService jwtService;

    public AuthTokens(JwtService jwtService) {
        AuthTokens.jwtService = jwtService;
    }

    public static String generate(com.example.aimatch.pojo.entity.User user) {
        return service().generate(user);
    }

    public static Long requireUserId(String token) {
        return service().requireUserId(token);
    }

    public static long expiresInSeconds() {
        return service().expiresInSeconds();
    }

    private static JwtService service() {
        if (jwtService == null) {
            throw new AppException(500, "JWT 服务未初始化");
        }
        return jwtService;
    }
}
