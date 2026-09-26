package com.example.aimatch.service;

import com.example.aimatch.common.AppException;
import com.example.aimatch.mapper.EnterpriseMapper;
import com.example.aimatch.mapper.ResumeMapper;
import com.example.aimatch.mapper.SecurityLogMapper;
import com.example.aimatch.mapper.UserMapper;
import com.example.aimatch.mapper.UserProfileSettingMapper;
import com.example.aimatch.pojo.entity.Enterprise;
import com.example.aimatch.pojo.entity.SecurityLog;
import com.example.aimatch.pojo.entity.User;
import com.example.aimatch.pojo.entity.UserProfileSetting;
import com.example.aimatch.security.AuthTokens;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {
    private final UserMapper users;
    private final EnterpriseMapper enterprises;
    private final PasswordEncoder passwordEncoder;
    private final SecurityLogMapper securityLogs;
    private final UserLifecycleService userLifecycle;
    private final UserProfileSettingMapper profileSettings;
    private final ObjectMapper mapper;
    private final ResumeMapper resumes;
    private final ApplicationEventPublisher events;

    public AuthService(UserMapper users, EnterpriseMapper enterprises, PasswordEncoder passwordEncoder,
                       SecurityLogMapper securityLogs, UserLifecycleService userLifecycle,
                       UserProfileSettingMapper profileSettings, ObjectMapper mapper,
                       ResumeMapper resumes, ApplicationEventPublisher events) {
        this.users = users;
        this.enterprises = enterprises;
        this.passwordEncoder = passwordEncoder;
        this.securityLogs = securityLogs;
        this.userLifecycle = userLifecycle;
        this.profileSettings = profileSettings;
        this.mapper = mapper;
        this.resumes = resumes;
        this.events = events;
    }

    @Transactional
    public Map<String, Object> register(Map<String, Object> body) {
        String username = str(body, "username");
        userLifecycle.ensureUsernameAvailable(username, null);
        String role = normalizeRole(str(body, "userRole"));
        String displayName = str(body, "displayName").trim();
        if ("PERSONAL".equals(role) && username.equals(displayName)) displayName = "";
        User u = User.of(username, passwordEncoder.encode(str(body, "password")), role, displayName);
        u.phone = str(body, "phone");
        u.email = str(body, "email");
        users.save(u);
        if ("PERSONAL".equals(u.userRole)) saveRegistrationFieldSources(u);
        if ("ENTERPRISE".equals(u.userRole)) {
            Enterprise e = new Enterprise();
            e.userId = u.id;
            e.enterpriseName = str(body, "enterpriseName");
            e.contactName = u.displayName;
            e.contactPhone = u.phone;
            enterprises.save(e);
        }
        return Map.of("userId", u.id, "userRole", u.userRole);
    }

    private void saveRegistrationFieldSources(User user) {
        List<String> manualFields = new ArrayList<>();
        if (filled(user.displayName) && !user.displayName.equals(user.username)) manualFields.add("name");
        if (filled(user.phone)) manualFields.add("phone");
        if (filled(user.email)) manualFields.add("email");
        UserProfileSetting setting = new UserProfileSetting();
        setting.userId = user.id;
        setting.manualFieldsJson = json(manualFields);
        setting.updatedAt = LocalDateTime.now();
        profileSettings.save(setting);
    }

    private String json(List<String> values) {
        try {
            return mapper.writeValueAsString(values);
        } catch (JsonProcessingException ex) {
            throw new AppException(500, "注册资料保存失败");
        }
    }

    private static boolean filled(String value) {
        return value != null && !value.isBlank();
    }

    public Map<String, Object> login(Map<String, Object> body) {
        return login(body, "", "");
    }

    public Map<String, Object> login(Map<String, Object> body, String ipAddress, String clientEnv) {
        String identifier = str(body, "username").trim();
        if (identifier.isEmpty()) identifier = str(body, "email").trim();
        String requestedRole = normalizeRole(str(body, "userRole"));
        User u = null;
        try {
            u = users.findByUsernameOrEmail(identifier, requestedRole).orElseThrow(() -> new AppException(401, "账号或邮箱/密码错误"));
            String password = str(body, "password");
            boolean legacyPassword = !isBcrypt(u.password) && u.password.equals(password);
            if (!legacyPassword && !passwordEncoder.matches(password, u.password)) {
                throw new AppException(401, "账号或邮箱/密码错误");
            }
            if (!requestedRole.isEmpty() && !requestedRole.equals(u.userRole)) {
                throw new AppException(403, "账号角色与当前选择不一致");
            }
            if (!"ENABLED".equals(u.status)) {
                throw new AppException(403, "用户已被禁用");
            }
            if (legacyPassword) {
                u.password = passwordEncoder.encode(password);
                users.save(u);
            }
            recordSecurityLog(u.id, displayName(u), "AUTH", "系统登录", ipAddress, clientEnv, "SUCCESS", "LOW", "登录成功");
            publishLoginRecommendationPrewarm(u);
            String token = AuthTokens.generate(u);
            return Map.of("accessToken", token, "tokenType", "Bearer", "expiresIn", AuthTokens.expiresInSeconds(), "userInfo", userMap(u));
        } catch (AppException ex) {
            recordSecurityLog(u == null ? null : u.id, u == null ? identifier : displayName(u), "AUTH", "登录失败",
                    ipAddress, clientEnv, "FAILED", ex.getCode() == 403 ? "HIGH" : "MEDIUM", ex.getMessage());
            throw ex;
        }
    }

    private void publishLoginRecommendationPrewarm(User user) {
        if (user == null || !"PERSONAL".equals(user.userRole)) return;
        try {
            resumes.findRecommendableByUserId(user.id).stream()
                    .findFirst()
                    .ifPresent(resume -> events.publishEvent(new RecommendationPrewarmEvent(user.id, resume.id)));
        } catch (Exception ignored) {
            // Recommendation prewarming must never prevent a successful login.
        }
    }

    public Map<String, Object> userMap(User u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("userId", u.id);
        m.put("username", u.username);
        m.put("displayName", u.displayName);
        m.put("phone", u.phone);
        m.put("email", u.email);
        m.put("userRole", u.userRole);
        m.put("avatarUrl", u.avatarUrl);
        m.put("status", u.status);
        m.put("createdAt", u.createdAt);
        return m;
    }

    public static String str(Map<String, Object> body, String key) {
        Object v = body.get(key);
        return v == null ? "" : String.valueOf(v);
    }

    public static String normalizeRole(String role) {
        if ("PERSON".equals(role)) return "PERSONAL";
        if ("COMPANY".equals(role)) return "ENTERPRISE";
        return role == null ? "" : role;
    }

    private static boolean isBcrypt(String password) {
        return password != null && (password.startsWith("$2a$") || password.startsWith("$2b$") || password.startsWith("$2y$"));
    }

    private void recordSecurityLog(Long operatorId, String operatorName, String actionType, String action,
                                   String ipAddress, String clientEnv, String status, String riskLevel, String detail) {
        try {
            securityLogs.insert(SecurityLog.of(operatorId, operatorName, actionType, action, ipAddress, clientEnv, status, riskLevel, detail));
        } catch (Exception ignored) {
        }
    }

    private static String displayName(User user) {
        if (user.displayName != null && !user.displayName.isBlank()) return user.displayName;
        return user.username;
    }
}
