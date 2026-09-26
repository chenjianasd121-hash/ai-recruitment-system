package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.aimatch.pojo.entity.RequirementInferenceCache;

public interface RequirementInferenceCacheMapper extends BaseMapper<RequirementInferenceCache> {
    default RequirementInferenceCache find(Long resumeId, Integer evidenceVersion, Long requirementId,
                                           Integer requirementVersion) {
        return selectList(new QueryWrapper<RequirementInferenceCache>()
                .eq("resume_id", resumeId)
                .eq("evidence_version", evidenceVersion)
                .eq("requirement_id", requirementId)
                .eq("requirement_version", requirementVersion)
                .orderByDesc("id")).stream().findFirst().orElse(null);
    }
}
