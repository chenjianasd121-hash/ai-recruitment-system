package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.aimatch.pojo.entity.JobRequirement;
import java.util.Collection;
import java.util.List;

public interface JobRequirementMapper extends BaseMapper<JobRequirement> {
    default int latestVersion(Long jobId) {
        return selectList(new QueryWrapper<JobRequirement>().eq("job_id", jobId).orderByDesc("requirement_version"))
                .stream().findFirst().map(row -> row.requirementVersion == null ? 0 : row.requirementVersion).orElse(0);
    }

    default List<JobRequirement> findLatestByJobId(Long jobId) {
        int version = latestVersion(jobId);
        if (version <= 0) return List.of();
        return findByJobIdAndVersion(jobId, version);
    }

    default List<JobRequirement> findLatestConfirmedByJobId(Long jobId) {
        return selectList(new QueryWrapper<JobRequirement>()
                .eq("job_id", jobId)
                .eq("enterprise_confirmed", 1)
                .orderByDesc("requirement_version")
                .orderByAsc("requirement_id")).stream()
                .collect(java.util.stream.Collectors.groupingBy(row -> row.requirementVersion,
                        java.util.LinkedHashMap::new, java.util.stream.Collectors.toList()))
                .values().stream().findFirst().orElse(List.of());
    }

    default List<JobRequirement> findByJobIdAndVersion(Long jobId, int version) {
        return selectList(new QueryWrapper<JobRequirement>()
                .eq("job_id", jobId)
                .eq("requirement_version", version)
                .orderByAsc("requirement_id"));
    }

    default List<JobRequirement> findByIds(Collection<Long> requirementIds) {
        if (requirementIds == null || requirementIds.isEmpty()) return List.of();
        return selectList(new QueryWrapper<JobRequirement>().in("requirement_id", requirementIds));
    }
}
