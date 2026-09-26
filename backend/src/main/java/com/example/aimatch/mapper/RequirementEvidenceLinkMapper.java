package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.aimatch.pojo.entity.RequirementEvidenceLink;
import java.util.List;

public interface RequirementEvidenceLinkMapper extends BaseMapper<RequirementEvidenceLink> {
    default List<RequirementEvidenceLink> findByRunId(String runId) {
        return selectList(new QueryWrapper<RequirementEvidenceLink>().eq("run_id", runId).orderByAsc("id"));
    }
}
