package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.aimatch.pojo.entity.MatchRun;
import java.util.List;

public interface MatchRunMapper extends BaseMapper<MatchRun> {
    default List<MatchRun> findCompletedByResumeId(Long resumeId) {
        return selectList(new QueryWrapper<MatchRun>()
                .eq("resume_id", resumeId)
                .eq("status", "COMPLETED")
                .orderByDesc("completed_at")
                .orderByDesc("created_at"));
    }
}
