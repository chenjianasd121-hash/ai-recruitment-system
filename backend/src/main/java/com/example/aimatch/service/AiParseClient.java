package com.example.aimatch.service;

import com.example.aimatch.common.AppException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class AiParseClient {
    private final ObjectMapper mapper;
    private final HttpClient http;
    private final String serviceUrl;
    private final Duration timeout;
    private final Object metricsLock = new Object();
    private LocalDate metricsDate = LocalDate.now();
    private long todayCallCount = 0;
    private long totalCallCount = 0;
    private long totalLatencyMs = 0;
    private LocalDateTime lastCallAt = null;
    private boolean lastCallSuccess = false;
    private long lastCallLatencyMs = 0;

    public AiParseClient(ObjectMapper mapper,
                         @Value("${ai.service-url}") String serviceUrl,
                         @Value("${ai.connect-timeout-seconds:15}") long connectTimeoutSeconds,
                         @Value("${ai.timeout-seconds:300}") long timeoutSeconds) {
        this.mapper = mapper;
        this.serviceUrl = serviceUrl.endsWith("/") ? serviceUrl.substring(0, serviceUrl.length() - 1) : serviceUrl;
        this.timeout = Duration.ofSeconds(timeoutSeconds);
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(connectTimeoutSeconds)).build();
    }

    public String serviceUrl() {
        return serviceUrl;
    }

    public Map<String, Object> health() {
        long started = System.nanoTime();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("serviceUrl", serviceUrl);
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(serviceUrl + "/health"))
                    .timeout(Duration.ofSeconds(3))
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
            long latencyMs = Duration.ofNanos(System.nanoTime() - started).toMillis();
            Map<String, Object> body = responseBody(response.body());
            boolean available = response.statusCode() >= 200 && response.statusCode() < 300
                    && !"error".equalsIgnoreCase(stringValue(body.get("status"), ""));
            result.put("available", available);
            result.put("status", available ? "正常" : "异常");
            result.put("statusCode", response.statusCode());
            result.put("latencyMs", latencyMs);
            result.put("message", available ? "OK" : "HTTP " + response.statusCode());
            result.put("provider", stringValue(body.get("provider"), "dashscope"));
            result.put("dashScopeKeyConfigured", booleanValue(body.get("dashScopeKeyConfigured")));
            result.put("qwenModel", stringValue(body.get("qwenModel"), ""));
            result.put("documentParseModel", stringValue(body.get("documentParseModel"), ""));
            result.put("matchExplanationModel", stringValue(body.get("matchExplanationModel"), ""));
            result.put("ragModel", stringValue(body.get("ragModel"), ""));
            result.put("embeddingModel", stringValue(body.get("embeddingModel"), ""));
            return result;
        } catch (Exception ex) {
            long latencyMs = Duration.ofNanos(System.nanoTime() - started).toMillis();
            result.put("available", false);
            result.put("status", "异常");
            result.put("statusCode", 0);
            result.put("latencyMs", latencyMs);
            result.put("message", ex.getMessage() == null ? "连接异常" : ex.getMessage());
            result.put("provider", "dashscope");
            result.put("dashScopeKeyConfigured", false);
            result.put("qwenModel", "");
            result.put("documentParseModel", "");
            result.put("matchExplanationModel", "");
            result.put("ragModel", "");
            result.put("embeddingModel", "");
            return result;
        }
    }

    public Map<String, Object> runtimeMetrics() {
        synchronized (metricsLock) {
            rotateMetricsDate();
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("todayCallCount", todayCallCount);
            result.put("totalCallCount", totalCallCount);
            result.put("averageLatencyMs", totalCallCount == 0 ? null : Math.round(totalLatencyMs * 10.0 / totalCallCount) / 10.0);
            result.put("averageResponseSeconds", totalCallCount == 0 ? null : Math.round(totalLatencyMs * 10.0 / totalCallCount) / 10000.0);
            result.put("lastCallAt", lastCallAt);
            result.put("lastCallSuccess", totalCallCount > 0 && lastCallSuccess);
            result.put("lastCallStatus", totalCallCount == 0 ? "暂无调用" : (lastCallSuccess ? "成功" : "失败"));
            result.put("lastCallLatencyMs", totalCallCount == 0 ? null : lastCallLatencyMs);
            result.put("metricScope", "后端运行期统计");
            return result;
        }
    }

    public Map<String, Object> parseDocument(Long documentId, String documentType, String filePath, String fileName) throws IOException {
        long started = System.nanoTime();
        boolean success = false;
        try {
            String normalizedType = documentType == null ? "" : documentType.toUpperCase();
            String normalizedPath = filePath == null ? "" : filePath.replace('\\', '/');
            Map<String, Object> body = Map.of(
                    "documentId", documentId,
                    "documentType", normalizedType,
                    "filePath", normalizedPath,
                    "fileName", fileName == null ? "" : fileName
            );
            String requestJson = mapper.writeValueAsString(body);
            System.out.println("AI parse request: " + requestJson);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(serviceUrl + "/ai/parse-document"))
                    .version(HttpClient.Version.HTTP_1_1)
                    .timeout(timeout)
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(requestJson, java.nio.charset.StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String message = "AI 文档解析服务调用失败: HTTP " + response.statusCode() + ", body=" + response.body();
                System.out.println(message);
                throw new AppException(1003, message);
            }
            Map<String, Object> parsed = mapper.readValue(response.body(), new TypeReference<>() {});
            int code = intValue(parsed.get("code"), 500);
            if (code != 200) {
                Object data = parsed.get("data");
                String reason = data instanceof Map<?, ?> map ? stringValue(map.get("reason"), "文档解析失败") : stringValue(parsed.get("message"), "文档解析失败");
                throw new AppException(code, reason);
            }
            Object data = parsed.get("data");
            if (!(data instanceof Map<?, ?> map)) {
                throw new AppException(1003, "AI 文档解析服务响应为空");
            }
            Map<String, Object> result = mapper.convertValue(map, new TypeReference<>() {});
            rejectMockFallback(result);
            success = true;
            return result;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AppException(1003, "AI 文档解析服务调用中断");
        } finally {
            recordCall(started, success);
        }
    }

    public Map<String, Object> parseText(String documentType, String text) throws IOException {
        long started = System.nanoTime();
        boolean success = false;
        try {
            String normalizedType = documentType == null ? "" : documentType.toUpperCase();
            Map<String, Object> body = Map.of(
                    "documentType", normalizedType,
                    "text", text == null ? "" : text
            );
            String requestJson = mapper.writeValueAsString(body);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(serviceUrl + "/ai/parse-text"))
                    .version(HttpClient.Version.HTTP_1_1)
                    .timeout(timeout)
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(requestJson, java.nio.charset.StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new AppException(1003, "AI 文本解析服务调用失败");
            }
            Map<String, Object> parsed = mapper.readValue(response.body(), new TypeReference<>() {});
            int code = intValue(parsed.get("code"), 500);
            if (code != 200) {
                Object data = parsed.get("data");
                String reason = data instanceof Map<?, ?> map ? stringValue(map.get("reason"), "文本解析失败") : stringValue(parsed.get("message"), "文本解析失败");
                throw new AppException(code, reason);
            }
            Object data = parsed.get("data");
            if (!(data instanceof Map<?, ?> map)) {
                throw new AppException(1003, "AI 文本解析服务响应为空");
            }
            Map<String, Object> result = mapper.convertValue(map, new TypeReference<>() {});
            rejectMockFallback(result);
            success = true;
            return result;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AppException(1003, "AI 文本解析服务调用中断");
        } finally {
            recordCall(started, success);
        }
    }

    public Map<String, Object> inferRequirementEvidence(Map<String, Object> context) throws IOException {
        long started = System.nanoTime();
        boolean success = false;
        try {
            String requestJson = mapper.writeValueAsString(context == null ? Map.of() : context);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(serviceUrl + "/ai/infer-requirement-evidence"))
                    .version(HttpClient.Version.HTTP_1_1)
                    .timeout(timeout)
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(requestJson, java.nio.charset.StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new AppException(1003, "AI 岗位要求证据推断服务调用失败");
            }
            Map<String, Object> parsed = mapper.readValue(response.body(), new TypeReference<>() {});
            int code = intValue(parsed.get("code"), 500);
            if (code != 200) {
                Object data = parsed.get("data");
                String reason = data instanceof Map<?, ?> map ? stringValue(map.get("reason"), "岗位要求证据推断失败")
                        : stringValue(parsed.get("message"), "岗位要求证据推断失败");
                throw new AppException(code, reason);
            }
            Object data = parsed.get("data");
            if (!(data instanceof Map<?, ?> map)) throw new AppException(1003, "AI 岗位要求证据推断响应为空");
            success = true;
            return mapper.convertValue(map, new TypeReference<>() {});
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AppException(1003, "AI 岗位要求证据推断调用中断");
        } finally {
            recordCall(started, success);
        }
    }

    public Map<String, Object> candidateInsight(Map<String, Object> context) throws IOException {
        long started = System.nanoTime();
        boolean success = false;
        try {
            String requestJson = mapper.writeValueAsString(context);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(serviceUrl + "/ai/candidate-insight"))
                    .version(HttpClient.Version.HTTP_1_1)
                    .timeout(timeout)
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(requestJson, java.nio.charset.StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new AppException(1003, "AI 候选人洞察服务调用失败");
            }
            Map<String, Object> parsed = mapper.readValue(response.body(), new TypeReference<>() {});
            int code = intValue(parsed.get("code"), 500);
            if (code != 200) {
                Object data = parsed.get("data");
                String reason = data instanceof Map<?, ?> map ? stringValue(map.get("reason"), "候选人洞察生成失败") : stringValue(parsed.get("message"), "候选人洞察生成失败");
                throw new AppException(code, reason);
            }
            Object data = parsed.get("data");
            if (!(data instanceof Map<?, ?> map)) {
                throw new AppException(1003, "AI 候选人洞察服务响应为空");
            }
            Map<String, Object> result = mapper.convertValue(map, new TypeReference<>() {});
            success = true;
            return result;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AppException(1003, "AI 候选人洞察服务调用中断");
        } finally {
            recordCall(started, success);
        }
    }

    public Map<String, Object> enterpriseProfilePolish(Map<String, Object> context) throws IOException {
        long started = System.nanoTime();
        boolean success = false;
        try {
            String requestJson = mapper.writeValueAsString(context);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(serviceUrl + "/ai/enterprise-profile-polish"))
                    .version(HttpClient.Version.HTTP_1_1)
                    .timeout(timeout)
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(requestJson, java.nio.charset.StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new AppException(1003, "AI 企业资料润色服务调用失败");
            }
            Map<String, Object> parsed = mapper.readValue(response.body(), new TypeReference<>() {});
            int code = intValue(parsed.get("code"), 500);
            if (code != 200) {
                Object data = parsed.get("data");
                String reason = data instanceof Map<?, ?> map ? stringValue(map.get("reason"), "企业资料润色失败") : stringValue(parsed.get("message"), "企业资料润色失败");
                throw new AppException(code, reason);
            }
            Object data = parsed.get("data");
            if (!(data instanceof Map<?, ?> map)) {
                throw new AppException(1003, "AI 企业资料润色服务响应为空");
            }
            Map<String, Object> result = mapper.convertValue(map, new TypeReference<>() {});
            rejectMockFallback(result);
            success = true;
            return result;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AppException(1003, "AI 企业资料润色服务调用中断");
        } finally {
            recordCall(started, success);
        }
    }

    public Map<String, Object> adminReport(String reportType, Map<String, Object> context) throws IOException {
        long started = System.nanoTime();
        boolean success = false;
        try {
            Map<String, Object> body = Map.of(
                    "reportType", reportType,
                    "context", context == null ? Map.of() : context
            );
            String requestJson = mapper.writeValueAsString(body);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(serviceUrl + "/ai/admin-report"))
                    .version(HttpClient.Version.HTTP_1_1)
                    .timeout(timeout)
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(requestJson, java.nio.charset.StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new AppException(1003, "AI 管理员报告服务调用失败");
            }
            Map<String, Object> parsed = mapper.readValue(response.body(), new TypeReference<>() {});
            int code = intValue(parsed.get("code"), 500);
            if (code != 200) {
                Object data = parsed.get("data");
                String reason = data instanceof Map<?, ?> map ? stringValue(map.get("reason"), "管理员报告生成失败") : stringValue(parsed.get("message"), "管理员报告生成失败");
                throw new AppException(code, reason);
            }
            Object data = parsed.get("data");
            if (!(data instanceof Map<?, ?> map)) {
                throw new AppException(1003, "AI 管理员报告服务响应为空");
            }
            Map<String, Object> result = mapper.convertValue(map, new TypeReference<>() {});
            success = true;
            return result;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AppException(1003, "AI 管理员报告服务调用中断");
        } finally {
            recordCall(started, success);
        }
    }

    private Map<String, Object> responseBody(String body) {
        try {
            return mapper.readValue(body == null ? "{}" : body, new TypeReference<>() {});
        } catch (Exception ignored) {
            return Map.of();
        }
    }

    private void recordCall(long started, boolean success) {
        long latencyMs = Duration.ofNanos(System.nanoTime() - started).toMillis();
        synchronized (metricsLock) {
            rotateMetricsDate();
            todayCallCount++;
            totalCallCount++;
            totalLatencyMs += Math.max(0, latencyMs);
            lastCallAt = LocalDateTime.now();
            lastCallSuccess = success;
            lastCallLatencyMs = Math.max(0, latencyMs);
        }
    }

    private void rotateMetricsDate() {
        LocalDate today = LocalDate.now();
        if (!today.equals(metricsDate)) {
            metricsDate = today;
            todayCallCount = 0;
        }
    }

    private static boolean booleanValue(Object value) {
        if (value instanceof Boolean bool) return bool;
        if (value instanceof String text) return "true".equalsIgnoreCase(text) || "1".equals(text);
        if (value instanceof Number number) return number.intValue() != 0;
        return false;
    }

    private static void rejectMockFallback(Map<String, Object> result) {
        if (Boolean.TRUE.equals(result.get("isMock"))) {
            throw new AppException(1003, "AI 服务返回 mock 数据，解析失败");
        }
        Object dnaScores = result.get("dnaScores");
        if (dnaScores instanceof Map<?, ?> dnaMap && Boolean.TRUE.equals(dnaMap.get("isMock"))) {
            throw new AppException(1003, "AI 服务返回 mock 数据，解析失败");
        }
        Object warnings = result.get("warnings");
        if (!(warnings instanceof Iterable<?> items)) {
            return;
        }
        for (Object item : items) {
            String text = stringValue(item, "").toLowerCase();
            if (text.contains("mock") || text.contains("未配置")) {
                throw new AppException(1003, "AI 文档解析服务未配置，解析失败");
            }
        }
    }

    private static int intValue(Object value, int fallback) {
        if (value instanceof Number number) return number.intValue();
        if (value instanceof String text && text.matches("\\d+")) return Integer.parseInt(text);
        return fallback;
    }

    private static String stringValue(Object value, String fallback) {
        return value == null ? fallback : String.valueOf(value);
    }
}
