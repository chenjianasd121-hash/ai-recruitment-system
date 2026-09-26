package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.aimatch.pojo.entity.JobApplication;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ApplicationMapper extends BaseMapper<JobApplication> {
    default Page<JobApplication> findByUserId(Long userId, int pageNum, int pageSize) {
        return selectPage(new Page<>(pageNum, pageSize), new QueryWrapper<JobApplication>().eq("user_id", userId).orderByDesc("created_at"));
    }

    default Page<JobApplication> findByJobId(Long jobId, int pageNum, int pageSize) {
        return selectPage(new Page<>(pageNum, pageSize), new QueryWrapper<JobApplication>().eq("job_id", jobId).orderByDesc("created_at"));
    }

    default Page<JobApplication> findByJobIds(List<Long> jobIds, int pageNum, int pageSize) {
        if (jobIds == null || jobIds.isEmpty()) return new Page<>(pageNum, pageSize);
        return selectPage(new Page<>(pageNum, pageSize), new QueryWrapper<JobApplication>().in("job_id", jobIds).orderByDesc("created_at"));
    }

    default Optional<JobApplication> findByUserIdAndJobId(Long userId, Long jobId) {
        return selectList(new QueryWrapper<JobApplication>().eq("user_id", userId).eq("job_id", jobId).orderByDesc("created_at")).stream().findFirst();
    }

    default Optional<JobApplication> findByResumeIdAndJobId(Long resumeId, Long jobId) {
        return selectList(new QueryWrapper<JobApplication>().eq("resume_id", resumeId).eq("job_id", jobId).orderByDesc("created_at")).stream().findFirst();
    }

    default Optional<JobApplication> findById(Long id) {
        return Optional.ofNullable(selectById(id));
    }

    default long countByUserId(Long userId) {
        return selectCount(new QueryWrapper<JobApplication>().eq("user_id", userId));
    }

    default long countByUserIdAndStatuses(Long userId, Collection<String> statuses) {
        if (statuses == null || statuses.isEmpty()) return 0;
        return selectCount(new QueryWrapper<JobApplication>().eq("user_id", userId).in("status", statuses));
    }

    default JobApplication save(JobApplication application) {
        if (application.id == null) insert(application); else updateById(application);
        return application;
    }
}
