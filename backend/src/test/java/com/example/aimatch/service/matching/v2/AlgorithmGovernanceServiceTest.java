package com.example.aimatch.service.matching.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.aimatch.common.AppException;
import com.example.aimatch.mapper.SystemSettingHistoryMapper;
import com.example.aimatch.mapper.SystemSettingMapper;
import com.example.aimatch.pojo.entity.SystemSetting;
import com.example.aimatch.pojo.entity.SystemSettingHistory;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AlgorithmGovernanceServiceTest {

    @Test
    void builtInProfilesCoverMultipleIndustriesWithValidWeights() {
        Map<String, FormulaProfile> profiles = AlgorithmGovernanceService.defaultProfiles();

        for (String code : List.of("TECHNOLOGY", "SALES", "MANUFACTURING", "FINANCE", "HEALTHCARE",
                "EDUCATION", "LOGISTICS", "DESIGN")) {
            assertTrue(profiles.containsKey(code));
            assertEquals(100, profiles.get(code).evidenceQualityWeights().values().stream().mapToInt(Integer::intValue).sum());
            assertEquals(100, profiles.get(code).recommendedDimensionWeights().values().stream().mapToInt(Integer::intValue).sum());
        }
    }

    @Test
    void completeProfileUpdateCreatesANewAlgorithmVersion() {
        SystemSettingMapper settings = mock(SystemSettingMapper.class);
        SystemSettingHistoryMapper histories = mock(SystemSettingHistoryMapper.class);
        when(settings.findByKey(any())).thenReturn(Optional.empty());
        AlgorithmGovernanceService service = new AlgorithmGovernanceService(settings, histories, new ObjectMapper());
        Map<String, Object> body = editableConfig(service.currentConfig());
        body.put("inferredEvidenceMaxScore", 30);

        Map<String, Object> updated = service.update(body, 7L);

        assertEquals("v2.3.2", updated.get("algorithmVersion"));
        assertEquals(30, updated.get("inferredEvidenceMaxScore"));
        verify(settings).save(any(SystemSetting.class));
        verify(histories).insert(any(SystemSettingHistory.class));
        assertEquals("v2.3.2", service.activeConfig().algorithmVersion());
    }

    @Test
    void evidenceWeightsMustAddUpToOneHundred() {
        SystemSettingMapper settings = mock(SystemSettingMapper.class);
        SystemSettingHistoryMapper histories = mock(SystemSettingHistoryMapper.class);
        when(settings.findByKey(any())).thenReturn(Optional.empty());
        AlgorithmGovernanceService service = new AlgorithmGovernanceService(settings, histories, new ObjectMapper());
        Map<String, Object> body = editableConfig(service.currentConfig());
        List<Map<String, Object>> profiles = profileList(body);
        Map<String, Object> technology = profiles.stream()
                .filter(profile -> "TECHNOLOGY".equals(profile.get("code"))).findFirst().orElseThrow();
        @SuppressWarnings("unchecked")
        Map<String, Integer> weights = (Map<String, Integer>) technology.get("evidenceQualityWeights");
        weights.put("useDepth", 34);

        AppException error = assertThrows(AppException.class, () -> service.update(body, 7L));

        assertTrue(error.getMessage().contains("100%"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> editableConfig(Map<String, Object> source) {
        Map<String, Object> result = new LinkedHashMap<>(source);
        List<Map<String, Object>> profiles = new ArrayList<>();
        for (Map<String, Object> profile : (List<Map<String, Object>>) source.get("profiles")) {
            Map<String, Object> copy = new LinkedHashMap<>(profile);
            copy.put("evidenceQualityWeights", new LinkedHashMap<>((Map<String, Integer>) profile.get("evidenceQualityWeights")));
            copy.put("sourceCaps", new LinkedHashMap<>((Map<String, Integer>) profile.get("sourceCaps")));
            copy.put("relationCoefficients", new LinkedHashMap<>((Map<String, Double>) profile.get("relationCoefficients")));
            copy.put("directedRelationOverrides", new LinkedHashMap<>((Map<String, Double>) profile.get("directedRelationOverrides")));
            copy.put("recommendedDimensionWeights", new LinkedHashMap<>((Map<String, Integer>) profile.get("recommendedDimensionWeights")));
            profiles.add(copy);
        }
        result.put("profiles", profiles);
        return result;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> profileList(Map<String, Object> body) {
        return (List<Map<String, Object>>) body.get("profiles");
    }
}
