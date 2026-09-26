package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.aimatch.pojo.entity.MatchRequirementResult;
import java.util.Collection;
import java.util.List;

public interface MatchRequirementResultMapper extends BaseMapper<MatchRequirementResult> {
    default List<MatchRequirementResult> findByRunId(String runId) {
        return selectList(new QueryWrapper<MatchRequirementResult>().eq("run_id", runId).orderByAsc("id"));
    }

    default List<MatchRequirementResult> findByRunIds(Collection<String> runIds) {
        if (runIds == null || runIds.isEmpty()) return List.of();
        return selectList(new QueryWrapper<MatchRequirementResult>().in("run_id", runIds).orderByAsc("id"));
    }
}
