package com.example.aimatch.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.aimatch.mapper.DocumentMapper;
import com.example.aimatch.mapper.UserMapper;
import com.example.aimatch.pojo.entity.DocumentFile;
import com.example.aimatch.pojo.entity.User;
import com.example.aimatch.security.AuthSupport;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class AdminModelConfigService {
    private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final UserMapper users;
    private final DocumentMapper documents;
    private final AiParseClient aiParseClient;
    private final String documentParseModel;
    private final String matchExplanationModel;
    private final String ragModel;
    private final String embeddingModel;

    public AdminModelConfigService(UserMapper users,
                                   DocumentMapper documents,
                                   AiParseClient aiParseClient,
                                   @Value("${ai.models.document-parse:${QWEN_MODEL:qwen-plus}}") String documentParseModel,
                                   @Value("${ai.models.match-explanation:${QWEN_MODEL:qwen-plus}}") String matchExplanationModel,
                                   @Value("${ai.models.rag:${RAG_MODEL:qwen-plus}}") String ragModel,
                                   @Value("${ai.models.embedding:${EMBEDDING_MODEL:text-embedding-v4}}") String embeddingModel) {
        this.users = users;
        this.documents = documents;
        this.aiParseClient = aiParseClient;
        this.documentParseModel = documentParseModel;
        this.matchExplanationModel = matchExplanationModel;
        this.ragModel = ragModel;
        this.embeddingModel = embeddingModel;
    }

    public Map<String, Object> modelConfig(String auth) {
        requireAdmin(auth);
        Map<String, Object> health = aiParseClient.health();
        Map<String, Object> runtimeMetrics = aiParseClient.runtimeMetrics();
        DocumentFile latestTask = latestAiTask();

        String provider = firstText(health.get("provider"), "dashscope");
        String activeDocumentModel = firstText(health.get("documentParseModel"), health.get("qwenModel"), documentParseModel);
        String activeMatchModel = firstText(health.get("matchExplanationModel"), health.get("qwenModel"), matchExplanationModel);
        String activeRagModel = firstText(health.get("ragModel"), ragModel);
        String activeEmbeddingModel = firstText(health.get("embeddingModel"), embeddingModel);
        boolean serviceAvailable = bool(health.get("available"));
        boolean keyConfigured = bool(health.get("dashScopeKeyConfigured"));
        long todayRuntimeCalls = longValue(runtimeMetrics.get("todayCallCount"));
        long todayParseTasks = todayParseTaskCount();
        String lastCallStatus = latestCallStatus(runtimeMetrics, latestTask);
        Object averageResponseSeconds = runtimeMetrics.get("averageResponseSeconds");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("isMock", false);
        result.put("dataSource", "environment config, AI /health probe and documents runtime aggregation");
        result.put("generatedAt", LocalDateTime.now());
        result.put("backendStatus", "只读展示当前环境变量和 AI 服务状态；本接口不提供模型切换、参数保存、灰度、回滚或审计能力。");
        result.put("service", health);
        result.put("stats", runtimeStats(runtimeMetrics, latestTask, todayParseTasks));
        result.put("currentModels", Map.of(
                "documentParseModel", activeDocumentModel,
                "matchExplanationModel", activeMatchModel,
                "ragModel", activeRagModel,
                "embeddingModel", activeEmbeddingModel
        ));
        result.put("summary", List.of(
                summaryCard("FastAPI 服务状态", serviceAvailable ? "正常" : "异常", statusCaption(health), serviceAvailable ? "green" : "red", serviceAvailable ? 100 : 0),
                summaryCard("DashScope Key", keyConfigured ? "已配置" : "未配置", provider, keyConfigured ? "green" : "amber", keyConfigured ? 100 : 0),
                summaryCard("当前模型", activeDocumentModel, "文档解析/解释生成", "blue", 100),
                summaryCard("最近一次调用", lastCallStatus, lastCallCaption(runtimeMetrics, latestTask), statusTone(lastCallStatus), "成功".equals(lastCallStatus) ? 100 : 0),
                summaryCard("平均响应时间", formatAverageSeconds(averageResponseSeconds), "后端运行期统计", averageResponseSeconds == null ? "slate" : "green", averageResponseSeconds == null ? 0 : 100),
                summaryCard("今日调用次数", String.valueOf(Math.max(todayRuntimeCalls, todayParseTasks)), todayRuntimeCalls > 0 ? "AI 客户端统计" : "解析任务聚合", "emerald", Math.min(100, (int) Math.max(todayRuntimeCalls, todayParseTasks)))
        ));
        result.put("engines", List.of(
                engine("document-parse", "文档解析模型", provider, activeDocumentModel, serviceAvailable && keyConfigured, "生产使用",
                        "简历/JD 上传解析通过 FastAPI /ai/parse-document 与 /ai/parse-text 调用。"),
                engine("match-explanation", "匹配解释模型", provider, activeMatchModel, serviceAvailable && keyConfigured, "解释生成",
                        "候选人洞察、管理员报告等解释生成使用该模型；MatchService 打分仍使用后端规则权重。"),
                engine("rag-qa", "RAG 问答模型", provider, activeRagModel, false, "未接入",
                        "当前仅展示环境配置，RAG 检索链路和知识库问答后续接入。"),
                engine("embedding", "Embedding 模型", provider, activeEmbeddingModel, false, "未接入",
                        "当前仅展示环境配置，向量索引和 embedding 任务后续接入。")
        ));
        return result;
    }

    private void requireAdmin(String auth) {
        User user = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(user, "ADMIN");
    }

    private DocumentFile latestAiTask() {
        QueryWrapper<DocumentFile> wrapper = new QueryWrapper<DocumentFile>()
                .in("status", List.of("PARSING", "PARSED", "FAILED"))
                .orderByDesc("parsed_at")
                .orderByDesc("created_at");
        Page<DocumentFile> page = documents.selectPage(new Page<>(1, 1), wrapper);
        return page.getRecords().isEmpty() ? null : page.getRecords().get(0);
    }

    private long todayParseTaskCount() {
        return documents.selectCount(new QueryWrapper<DocumentFile>()
                .ge("created_at", LocalDate.now().atStartOfDay())
                .in("status", List.of("PARSING", "PARSED", "FAILED")));
    }

    private Map<String, Object> runtimeStats(Map<String, Object> runtimeMetrics, DocumentFile latestTask, long todayParseTasks) {
        Map<String, Object> result = new LinkedHashMap<>(runtimeMetrics);
        result.put("todayParseTaskCount", todayParseTasks);
        result.put("latestTaskStatus", latestTask == null ? "暂无任务" : parseStatusText(latestTask.status));
        result.put("latestTaskAt", latestTask == null ? null : firstTime(latestTask.parsedAt, latestTask.createdAt));
        result.put("latestTaskError", latestTask == null ? null : latestTask.parseError);
        return result;
    }

    private static Map<String, Object> summaryCard(String title, String value, String caption, String tone, int progress) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("title", title);
        row.put("value", value);
        row.put("caption", caption);
        row.put("tone", tone);
        row.put("progress", Math.max(0, Math.min(100, progress)));
        return row;
    }

    private static Map<String, Object> engine(String key, String title, String provider, String modelName,
                                              boolean enabled, String status, String desc) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("key", key);
        row.put("title", title);
        row.put("provider", provider);
        row.put("version", modelName);
        row.put("modelName", modelName);
        row.put("enabled", enabled);
        row.put("status", status);
        row.put("statusText", status);
        row.put("desc", desc);
        row.put("isConfigurable", false);
        return row;
    }

    private static String latestCallStatus(Map<String, Object> runtimeMetrics, DocumentFile latestTask) {
        String runtimeStatus = firstText(runtimeMetrics.get("lastCallStatus"), "");
        if (!runtimeStatus.isBlank() && !"暂无调用".equals(runtimeStatus)) return runtimeStatus;
        if (latestTask == null) return "暂无调用";
        return parseStatusText(latestTask.status);
    }

    private static String lastCallCaption(Map<String, Object> runtimeMetrics, DocumentFile latestTask) {
        Object runtimeAt = runtimeMetrics.get("lastCallAt");
        if (runtimeAt != null) return String.valueOf(runtimeAt);
        if (latestTask == null) return "后端运行期暂无记录";
        return formatDateTime(firstTime(latestTask.parsedAt, latestTask.createdAt));
    }

    private static String statusCaption(Map<String, Object> health) {
        Object latency = health.get("latencyMs");
        String serviceUrl = firstText(health.get("serviceUrl"), "");
        if (latency instanceof Number number) return serviceUrl + " / " + number.longValue() + " ms";
        return serviceUrl;
    }

    private static String statusTone(String status) {
        return switch (status == null ? "" : status) {
            case "成功", "正常" -> "green";
            case "失败", "异常" -> "red";
            case "解析中" -> "amber";
            default -> "slate";
        };
    }

    private static String parseStatusText(String status) {
        return switch (status == null ? "" : status.toUpperCase(Locale.ROOT)) {
            case "PARSED" -> "成功";
            case "FAILED" -> "失败";
            case "PARSING" -> "解析中";
            default -> "暂无调用";
        };
    }

    private static String formatAverageSeconds(Object value) {
        if (!(value instanceof Number number)) return "暂无";
        return number.doubleValue() + " 秒";
    }

    private static LocalDateTime firstTime(LocalDateTime first, LocalDateTime second) {
        return first == null ? second : first;
    }

    private static String formatDateTime(LocalDateTime time) {
        return time == null ? "" : DATE_TIME_FORMATTER.format(time);
    }

    private static String firstText(Object... values) {
        for (Object value : values) {
            if (value == null) continue;
            String text = String.valueOf(value).trim();
            if (!text.isBlank()) return text;
        }
        return "";
    }

    private static boolean bool(Object value) {
        if (value instanceof Boolean bool) return bool;
        if (value instanceof Number number) return number.intValue() != 0;
        if (value instanceof String text) return "true".equalsIgnoreCase(text) || "1".equals(text) || "已配置".equals(text);
        return false;
    }

    private static long longValue(Object value) {
        if (value instanceof Number number) return number.longValue();
        if (value instanceof String text && text.matches("\\d+")) return Long.parseLong(text);
        return 0;
    }
}
