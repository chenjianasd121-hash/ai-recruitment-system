package com.example.aimatch.service.matching.v2;

import com.example.aimatch.common.AppException;
import com.example.aimatch.mapper.SystemSettingHistoryMapper;
import com.example.aimatch.mapper.SystemSettingMapper;
import com.example.aimatch.pojo.entity.SystemSetting;
import com.example.aimatch.pojo.entity.SystemSettingHistory;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class AlgorithmGovernanceService {
    private static final String SETTING_KEY = "matching.v2.algorithm.config";
    private static final String FORMULA_REVISION = "FORMULA_4_PRACTICE_BUSINESS_SYSTEM_SEMANTICS";
    private static final String DEFAULT_PROFILE = "TECHNOLOGY";
    private final SystemSettingMapper settings;
    private final SystemSettingHistoryMapper histories;
    private final ObjectMapper mapper;
    private volatile AlgorithmConfig cached;

    public AlgorithmGovernanceService(SystemSettingMapper settings, SystemSettingHistoryMapper histories, ObjectMapper mapper) {
        this.settings = settings;
        this.histories = histories;
        this.mapper = mapper;
    }

    public AlgorithmConfig activeConfig() {
        AlgorithmConfig current = cached;
        if (current != null) return current;
        synchronized (this) {
            if (cached == null) cached = load();
            return cached;
        }
    }

    public Map<String, Object> currentConfig() {
        return configMap(activeConfig());
    }

    public Map<String, Object> snapshot(AlgorithmConfig config) {
        return configMap(config == null ? activeConfig() : config);
    }

    public Map<String, Object> selectedProfileSnapshot(AlgorithmConfig config, String profileCode) {
        AlgorithmConfig source = config == null ? activeConfig() : config;
        FormulaProfile profile = source.profile(profileCode);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("algorithmVersion", source.algorithmVersion());
        result.put("formulaRevision", FORMULA_REVISION);
        result.put("inferredEvidenceMaxScore", source.inferredEvidenceMaxScore());
        result.put("profile", profileMap(profile));
        return result;
    }

    public synchronized Map<String, Object> update(Map<String, Object> body, Long updatedBy) {
        AlgorithmConfig previous = activeConfig();
        int inferredMax = intValue(body == null ? null : body.get("inferredEvidenceMaxScore"), previous.inferredEvidenceMaxScore());
        if (inferredMax < 0 || inferredMax > 100) {
            throw new AppException(400, "AI推断证据最高得分必须在0-100之间");
        }
        String defaultProfileCode = text(body == null ? null : body.get("defaultProfileCode"), previous.defaultProfileCode()).toUpperCase(Locale.ROOT);
        Map<String, FormulaProfile> profiles = parseProfiles(body == null ? null : body.get("profiles"), previous.profiles());
        if (!profiles.containsKey(defaultProfileCode)) throw new AppException(400, "默认公式模板不存在: " + defaultProfileCode);
        validateProfiles(profiles);
        AlgorithmConfig next = new AlgorithmConfig(previous.version() + 1, inferredMax, defaultProfileCode, profiles);
        save(next, "UPDATE", updatedBy);
        return configMap(next);
    }

    public synchronized Map<String, Object> reset(Long updatedBy) {
        AlgorithmConfig previous = activeConfig();
        AlgorithmConfig next = new AlgorithmConfig(previous.version() + 1, 35, DEFAULT_PROFILE, defaultProfiles());
        save(next, "RESET_DEFAULT", updatedBy);
        return configMap(next);
    }

    private AlgorithmConfig load() {
        SystemSetting setting = settings.findByKey(SETTING_KEY).orElse(null);
        if (setting == null || setting.settingValue == null || setting.settingValue.isBlank()) return defaults(1, 35);
        try {
            Map<String, Object> value = mapper.readValue(setting.settingValue, new TypeReference<Map<String, Object>>() {});
            int version = Math.max(1, intValue(value.get("version"), 1));
            int inferredMax = clamp(intValue(value.get("inferredEvidenceMaxScore"), 35), 0, 100);
            String defaultProfileCode = text(value.get("defaultProfileCode"), DEFAULT_PROFILE).toUpperCase(Locale.ROOT);
            Map<String, FormulaProfile> profiles = parseProfiles(value.get("profiles"), defaultProfiles());
            if (!profiles.containsKey(defaultProfileCode)) defaultProfileCode = DEFAULT_PROFILE;
            validateProfiles(profiles);
            return new AlgorithmConfig(version, inferredMax, defaultProfileCode, profiles);
        } catch (IOException | RuntimeException ignored) {
            return defaults(1, 35);
        }
    }

    private void save(AlgorithmConfig config, String action, Long updatedBy) {
        try {
            String json = mapper.writeValueAsString(configMap(config));
            SystemSetting setting = settings.findByKey(SETTING_KEY).orElseGet(SystemSetting::new);
            setting.settingKey = SETTING_KEY;
            setting.settingValue = json;
            setting.description = "Person-job matching V2 versioned formula profiles";
            setting.updatedBy = updatedBy;
            setting.updatedAt = LocalDateTime.now();
            settings.save(setting);

            SystemSettingHistory history = new SystemSettingHistory();
            history.settingKey = SETTING_KEY;
            history.settingValue = json;
            history.action = action;
            history.updatedBy = updatedBy;
            history.createdAt = LocalDateTime.now();
            histories.insert(history);
            cached = config;
        } catch (IOException e) {
            throw new AppException(500, "V2算法配置保存失败");
        }
    }

    private Map<String, Object> configMap(AlgorithmConfig config) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("algorithmVersion", config.algorithmVersion());
        result.put("formulaRevision", FORMULA_REVISION);
        result.put("version", config.version());
        result.put("inferredEvidenceMaxScore", config.inferredEvidenceMaxScore());
        result.put("defaultProfileCode", config.defaultProfileCode());
        result.put("profiles", config.profiles().values().stream().map(AlgorithmGovernanceService::profileMap).toList());
        result.put("description", "底层公式由平台管理员按岗位族治理；企业只选择模板并配置岗位业务要求");
        result.put("isMock", false);
        return result;
    }

    private static Map<String, Object> profileMap(FormulaProfile profile) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("code", profile.code());
        result.put("name", profile.name());
        result.put("description", profile.description());
        result.put("evidenceQualityWeights", profile.evidenceQualityWeights());
        result.put("sourceCaps", profile.sourceCaps());
        result.put("relationCoefficients", profile.relationCoefficients());
        result.put("directedRelationOverrides", profile.directedRelationOverrides());
        result.put("recommendedDimensionWeights", profile.recommendedDimensionWeights());
        result.put("practiceSourceCapEnabled", profile.practiceSourceCapEnabled());
        result.put("practiceEvidenceStackingEnabled", profile.practiceEvidenceStackingEnabled());
        return result;
    }

    private static Map<String, FormulaProfile> parseProfiles(Object raw, Map<String, FormulaProfile> fallback) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) return new LinkedHashMap<>(fallback);
        Map<String, FormulaProfile> profiles = new LinkedHashMap<>(fallback);
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> source)) continue;
            String code = text(source.get("code"), "").toUpperCase(Locale.ROOT);
            if (code.isBlank()) continue;
            FormulaProfile base = profiles.getOrDefault(code, fallback.getOrDefault(DEFAULT_PROFILE, defaultProfiles().get(DEFAULT_PROFILE)));
            FormulaProfile profile = new FormulaProfile(
                    code,
                    text(source.get("name"), base.name()),
                    text(source.get("description"), base.description()),
                    intMap(source.get("evidenceQualityWeights"), base.evidenceQualityWeights()),
                    intMap(source.get("sourceCaps"), base.sourceCaps()),
                    doubleMap(source.get("relationCoefficients"), base.relationCoefficients()),
                    doubleMap(source.get("directedRelationOverrides"), base.directedRelationOverrides()),
                    intMap(source.get("recommendedDimensionWeights"), base.recommendedDimensionWeights()),
                    bool(source.get("practiceSourceCapEnabled"), base.practiceSourceCapEnabled()),
                    bool(source.get("practiceEvidenceStackingEnabled"), base.practiceEvidenceStackingEnabled()));
            profiles.put(code, profile);
        }
        return profiles;
    }

    private static void validateProfiles(Map<String, FormulaProfile> profiles) {
        if (profiles.isEmpty()) throw new AppException(400, "至少保留一个公式模板");
        for (FormulaProfile profile : profiles.values()) {
            if (!profile.code().matches("[A-Z0-9_]{2,32}")) throw new AppException(400, "公式模板编码不合法: " + profile.code());
            if (profile.evidenceQualityWeights().values().stream().mapToInt(Integer::intValue).sum() != 100) {
                throw new AppException(400, profile.name() + "的证据质量占比必须合计100%");
            }
            if (profile.recommendedDimensionWeights().values().stream().mapToInt(Integer::intValue).sum() != 100) {
                throw new AppException(400, profile.name() + "的推荐维度权重必须合计100%");
            }
            if (profile.evidenceQualityWeights().values().stream().anyMatch(value -> value < 0 || value > 100)
                    || profile.sourceCaps().values().stream().anyMatch(value -> value < 0 || value > 100)) {
                throw new AppException(400, profile.name() + "的占比或来源上限必须在0-100之间");
            }
            if (profile.relationCoefficients().values().stream().anyMatch(value -> value < 0 || value > 1)
                    || profile.directedRelationOverrides().values().stream().anyMatch(value -> value < 0 || value > 1)) {
                throw new AppException(400, profile.name() + "的技能关系系数必须在0-1之间");
            }
        }
    }

    private static AlgorithmConfig defaults(int version, int inferredMax) {
        return new AlgorithmConfig(version, inferredMax, DEFAULT_PROFILE, defaultProfiles());
    }

    public static Map<String, FormulaProfile> defaultProfiles() {
        Map<String, FormulaProfile> result = new LinkedHashMap<>();
        result.put("GENERAL", profile("GENERAL", "通用岗位", "适合尚未建立专属行业规则的岗位",
                weights(30, 25, 20, 10, 15), dimensions(35, 25, 15, 10, 10, 5), Map.of()));
        result.put("TECHNOLOGY", profile("TECHNOLOGY", "技术研发", "强调实际使用深度、个人职责和项目证据",
                weights(35, 25, 15, 10, 15), dimensions(45, 25, 10, 5, 5, 10), technologyRelations()));
        result.put("SALES", profile("SALES", "销售商务", "提高量化成果和近期业绩的影响",
                weights(15, 20, 40, 10, 15), dimensions(25, 20, 20, 5, 10, 20), Map.of()));
        result.put("MANUFACTURING", profile("MANUFACTURING", "制造技术", "兼顾技能熟练度、职责和安全可验证性",
                weights(30, 25, 15, 10, 20), dimensions(35, 25, 15, 5, 10, 10), Map.of()));
        result.put("FINANCE", profile("FINANCE", "财务金融", "提高资格、准确性和可验证经历的影响",
                weights(25, 20, 20, 10, 25), dimensions(25, 15, 20, 10, 5, 25), Map.of()));
        result.put("HEALTHCARE", profile("HEALTHCARE", "医疗护理", "强调资格验证、规范执行和近期实践",
                weights(25, 20, 10, 10, 35), dimensions(20, 15, 20, 10, 10, 25), Map.of()));
        result.put("EDUCATION", profile("EDUCATION", "教育培训", "兼顾教学实践、个人职责和成果",
                weights(25, 25, 20, 10, 20), dimensions(25, 25, 15, 15, 5, 15), Map.of()));
        result.put("LOGISTICS", profile("LOGISTICS", "物流仓储", "强调操作经验、责任范围和近期经历",
                weights(25, 25, 20, 15, 15), dimensions(30, 20, 25, 5, 15, 5), Map.of()));
        result.put("DESIGN", profile("DESIGN", "设计内容", "强调作品完成度、个人职责和成果质量",
                weights(25, 25, 25, 10, 15), dimensions(25, 50, 5, 5, 5, 10), Map.of()));
        return result;
    }

    private static FormulaProfile profile(String code, String name, String description,
                                          Map<String, Integer> evidenceWeights,
                                          Map<String, Integer> dimensionWeights,
                                          Map<String, Double> directedRelations) {
        return new FormulaProfile(code, name, description, evidenceWeights, defaultSourceCaps(),
                defaultRelationCoefficients(), directedRelations, dimensionWeights, false, false);
    }

    private static Map<String, Integer> weights(int useDepth, int responsibility, int outcome, int recency, int verification) {
        Map<String, Integer> result = new LinkedHashMap<>();
        result.put("useDepth", useDepth);
        result.put("responsibility", responsibility);
        result.put("outcome", outcome);
        result.put("recency", recency);
        result.put("verification", verification);
        return result;
    }

    private static Map<String, Integer> dimensions(int skill, int practice, int experience, int education, int city, int qualification) {
        Map<String, Integer> result = new LinkedHashMap<>();
        result.put("SKILL", skill);
        result.put("PRACTICE", practice);
        result.put("EXPERIENCE", experience);
        result.put("EDUCATION", education);
        result.put("CITY", city);
        result.put("QUALIFICATION", qualification);
        return result;
    }

    private static Map<String, Integer> defaultSourceCaps() {
        Map<String, Integer> result = new LinkedHashMap<>();
        result.put("AI_INFERRED", 35);
        result.put("SKILL_CLAIM", 45);
        result.put("COURSE", 60);
        result.put("PROJECT", 85);
        result.put("WORK", 95);
        result.put("ASSESSMENT", 100);
        result.put("DEFAULT", 80);
        return result;
    }

    private static Map<String, Double> defaultRelationCoefficients() {
        Map<String, Double> result = new LinkedHashMap<>();
        result.put("EXACT", 1.0);
        result.put("ALIAS", 1.0);
        result.put("FAMILY", 0.8);
        result.put("TRANSFERABLE", 0.6);
        result.put("RELATED", 0.4);
        result.put("NONE", 0.0);
        return result;
    }

    private static Map<String, Double> technologyRelations() {
        Map<String, Double> result = new LinkedHashMap<>();
        result.put(FormulaProfile.relationKey("Redis", "缓存"), 0.4);
        result.put(FormulaProfile.relationKey("缓存", "Redis"), 1.0);
        result.put(FormulaProfile.relationKey("PostgreSQL", "MySQL"), 0.6);
        result.put(FormulaProfile.relationKey("MySQL", "PostgreSQL"), 0.6);
        result.put(FormulaProfile.relationKey("Vue", "React"), 0.4);
        result.put(FormulaProfile.relationKey("React", "Vue"), 0.4);
        return result;
    }

    private static Map<String, Integer> intMap(Object raw, Map<String, Integer> fallback) {
        if (!(raw instanceof Map<?, ?> source)) return new LinkedHashMap<>(fallback);
        Map<String, Integer> result = new LinkedHashMap<>(fallback);
        source.forEach((key, value) -> result.put(String.valueOf(key), intValue(value, result.getOrDefault(String.valueOf(key), 0))));
        return result;
    }

    private static Map<String, Double> doubleMap(Object raw, Map<String, Double> fallback) {
        if (!(raw instanceof Map<?, ?> source)) return new LinkedHashMap<>(fallback);
        Map<String, Double> result = new LinkedHashMap<>(fallback);
        source.forEach((key, value) -> result.put(String.valueOf(key), decimal(value, result.getOrDefault(String.valueOf(key), 0.0))));
        return result;
    }

    private static boolean bool(Object value, boolean fallback) {
        if (value instanceof Boolean bool) return bool;
        return value == null ? fallback : Boolean.parseBoolean(String.valueOf(value));
    }

    private static int intValue(Object value, int fallback) {
        if (value instanceof Number number) return number.intValue();
        if (value == null) return fallback;
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static double decimal(Object value, double fallback) {
        if (value instanceof Number number) return number.doubleValue();
        if (value == null) return fallback;
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String text(Object value, String fallback) {
        String result = value == null ? "" : String.valueOf(value).trim();
        return result.isBlank() ? fallback : result;
    }

    public record AlgorithmConfig(int version, int inferredEvidenceMaxScore, String defaultProfileCode,
                                  Map<String, FormulaProfile> profiles) {
        public AlgorithmConfig(int version, int inferredEvidenceMaxScore) {
            this(version, inferredEvidenceMaxScore, DEFAULT_PROFILE, defaultProfiles());
        }

        public AlgorithmConfig {
            defaultProfileCode = text(defaultProfileCode, DEFAULT_PROFILE).toUpperCase(Locale.ROOT);
            profiles = Map.copyOf(profiles == null || profiles.isEmpty() ? defaultProfiles() : new LinkedHashMap<>(profiles));
        }

        public String algorithmVersion() {
            return "v2.3." + version;
        }

        public FormulaProfile profile(String code) {
            String normalized = text(code, defaultProfileCode).toUpperCase(Locale.ROOT);
            return profiles.getOrDefault(normalized, profiles.getOrDefault(defaultProfileCode, defaultProfiles().get(DEFAULT_PROFILE)));
        }
    }
}
