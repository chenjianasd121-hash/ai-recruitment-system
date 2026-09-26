package com.example.aimatch.service;

import com.example.aimatch.common.AppException;
import com.example.aimatch.mapper.EnterpriseMapper;
import com.example.aimatch.mapper.UserMapper;
import com.example.aimatch.pojo.entity.Enterprise;
import com.example.aimatch.pojo.entity.User;
import com.example.aimatch.security.AuthSupport;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class EnterpriseService {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final UserMapper users;
    private final EnterpriseMapper enterprises;
    private final AiParseClient aiParseClient;

    public EnterpriseService(UserMapper users, EnterpriseMapper enterprises, AiParseClient aiParseClient) {
        this.users = users;
        this.enterprises = enterprises;
        this.aiParseClient = aiParseClient;
    }

    public Map<String, Object> myEnterprise(String auth) {
        User u = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(u, "ENTERPRISE");
        Map<String, Object> result = toMap(enterprises.findByUserId(u.id).orElseThrow(() -> new AppException(404, "企业信息不存在")));
        result.put("authStatus", enterpriseAuthStatus(u.status));
        result.put("authStatusText", enterpriseAuthStatusText(u.status));
        return result;
    }

    public boolean updateMyEnterprise(String auth, Map<String, Object> body) {
        User u = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(u, "ENTERPRISE");
        Enterprise e = enterprises.findByUserId(u.id).orElseGet(Enterprise::new);
        e.userId = u.id;
        assignString(body, e, "enterpriseName", "name");
        assignString(body, e, "creditCode");
        assignString(body, e, "industry");
        assignString(body, e, "city");
        assignString(body, e, "scale");
        assignString(body, e, "address");
        assignString(body, e, "contactName", "contact");
        assignString(body, e, "contactPhone", "phone");
        assignString(body, e, "contactEmail", "email");
        assignString(body, e, "logoUrl");
        assignString(body, e, "description", "brandStory", "story");
        assignString(body, e, "brandStorySource");
        assignJson(body, e, "tagsJson", "tagsJson", "tags");
        assignJson(body, e, "dnaScoresJson", "dnaScoresJson", "dnaScores", "radarScores");
        e.updatedAt = LocalDateTime.now();
        enterprises.save(e);
        return true;
    }

    public Map<String, Object> polishBrandStory(String auth, Map<String, Object> body) throws IOException {
        User u = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(u, "ENTERPRISE");
        Enterprise e = enterprises.findByUserId(u.id).orElseThrow(() -> new AppException(404, "企业信息不存在"));
        String text = AuthService.str(body, "text").trim();
        if (text.isBlank()) {
            throw new AppException(400, "企业资料文本不能为空");
        }

        Map<String, Object> context = new LinkedHashMap<>();
        context.put("text", text);
        context.put("profile", toMap(e));
        context.put("draftProfile", mapValue(body.get("profile")));
        return aiParseClient.enterpriseProfilePolish(context);
    }

    public static Map<String, Object> toMap(Enterprise e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enterpriseId", e.id);
        m.put("userId", e.userId);
        m.put("enterpriseName", e.enterpriseName);
        m.put("creditCode", e.creditCode);
        m.put("industry", e.industry);
        m.put("city", e.city);
        m.put("scale", e.scale);
        m.put("address", e.address);
        m.put("contactName", e.contactName);
        m.put("contactPhone", e.contactPhone);
        m.put("contactEmail", e.contactEmail);
        m.put("logoUrl", e.logoUrl);
        m.put("description", e.description);
        m.put("brandStory", e.description);
        m.put("story", e.description);
        m.put("tagsJson", e.tagsJson);
        m.put("tags", parseJson(e.tagsJson));
        m.put("dnaScoresJson", e.dnaScoresJson);
        m.put("dnaScores", parseJson(e.dnaScoresJson));
        m.put("brandStorySource", e.brandStorySource);
        m.put("completion", completion(e));
        m.put("updatedAt", e.updatedAt);
        return m;
    }

    private static void assignString(Map<String, Object> body, Enterprise enterprise, String... keys) {
        Value value = firstPresent(body, keys);
        if (!value.present) return;
        String text = value.value == null ? "" : String.valueOf(value.value).trim();
        switch (keys[0]) {
            case "enterpriseName" -> enterprise.enterpriseName = text;
            case "creditCode" -> enterprise.creditCode = text;
            case "industry" -> enterprise.industry = text;
            case "city" -> enterprise.city = text;
            case "scale" -> enterprise.scale = text;
            case "address" -> enterprise.address = text;
            case "contactName" -> enterprise.contactName = text;
            case "contactPhone" -> enterprise.contactPhone = text;
            case "contactEmail" -> enterprise.contactEmail = text;
            case "logoUrl" -> enterprise.logoUrl = text;
            case "description" -> enterprise.description = text;
            case "brandStorySource" -> enterprise.brandStorySource = text;
            default -> {
            }
        }
    }

    private static void assignJson(Map<String, Object> body, Enterprise enterprise, String targetKey, String... keys) {
        Value value = firstPresent(body, keys);
        if (!value.present) return;
        String json = toJsonText(value.value);
        if ("tagsJson".equals(targetKey)) enterprise.tagsJson = json;
        if ("dnaScoresJson".equals(targetKey)) enterprise.dnaScoresJson = json;
    }

    private static Value firstPresent(Map<String, Object> body, String... keys) {
        for (String key : keys) {
            if (body.containsKey(key)) return new Value(true, body.get(key));
        }
        return new Value(false, null);
    }

    private static String toJsonText(Object value) {
        if (value == null) return "";
        if (value instanceof String text) return text.trim();
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new AppException(400, "企业资料 JSON 字段格式错误");
        }
    }

    private static Object parseJson(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            return JSON.readValue(json, Object.class);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static int completion(Enterprise e) {
        int total = 8;
        int filled = 0;
        if (hasText(e.enterpriseName)) filled++;
        if (hasText(e.creditCode)) filled++;
        if (hasText(e.industry)) filled++;
        if (hasText(e.city)) filled++;
        if (hasText(e.scale)) filled++;
        if (hasText(e.contactName)) filled++;
        if (hasText(e.contactPhone) || hasText(e.contactEmail)) filled++;
        if (hasText(e.description)) filled++;
        return Math.round((filled * 100f) / total);
    }

    private static Map<String, Object> mapValue(Object value) {
        if (!(value instanceof Map<?, ?> source)) return Map.of();
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, item) -> {
            if (key != null) result.put(String.valueOf(key), item);
        });
        return result;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String enterpriseAuthStatus(String status) {
        return switch (status == null ? "" : status) {
            case "ENABLED" -> "APPROVED";
            case "DISABLED" -> "REJECTED";
            default -> "PENDING";
        };
    }

    private static String enterpriseAuthStatusText(String status) {
        return switch (enterpriseAuthStatus(status)) {
            case "APPROVED" -> "已认证";
            case "REJECTED" -> "认证未通过";
            default -> "待审核";
        };
    }

    private record Value(boolean present, Object value) {
    }
}
