package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.aimatch.pojo.entity.JobWeightSnapshot;
import java.util.Optional;

public interface JobWeightSnapshotMapper extends BaseMapper<JobWeightSnapshot> {
    default Optional<JobWeightSnapshot> findLatest(Long jobId) {
        return selectList(new QueryWrapper<JobWeightSnapshot>().eq("job_id", jobId).orderByDesc("version_no"))
                .stream().findFirst();
    }

    default Optional<JobWeightSnapshot> findLatestConfirmed(Long jobId) {
        return selectList(new QueryWrapper<JobWeightSnapshot>()
                .eq("job_id", jobId)
                .eq("status", "CONFIRMED")
                .orderByDesc("version_no")).stream().findFirst();
    }
}
