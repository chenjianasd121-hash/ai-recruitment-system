package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.aimatch.pojo.entity.RequirementInferenceTask;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface RequirementInferenceTaskMapper extends BaseMapper<RequirementInferenceTask> {
    default RequirementInferenceTask findByIdentity(Long resumeId, Integer evidenceVersion, Long requirementId,
                                                    Integer requirementVersion) {
        return selectList(new QueryWrapper<RequirementInferenceTask>()
                .eq("resume_id", resumeId)
                .eq("evidence_version", evidenceVersion)
                .eq("requirement_id", requirementId)
                .eq("requirement_version", requirementVersion)
                .orderByDesc("task_id")).stream().findFirst().orElse(null);
    }

    default List<RequirementInferenceTask> findReady(int limit, LocalDateTime now) {
        return selectPage(new Page<>(1, Math.max(1, limit), false), new QueryWrapper<RequirementInferenceTask>()
                .in("status", "PENDING", "RETRY")
                .and(query -> query.isNull("next_retry_at").or().le("next_retry_at", now))
                .orderByDesc("priority")
                .orderByAsc("created_at")).getRecords();
    }

    default boolean claim(Long taskId) {
        return update(null, new UpdateWrapper<RequirementInferenceTask>()
                .eq("task_id", taskId)
                .in("status", "PENDING", "RETRY")
                .set("status", "RUNNING")
                .set("updated_at", LocalDateTime.now())
                .set("next_retry_at", null)) == 1;
    }

    default int recoverStaleRunning(LocalDateTime cutoff) {
        return update(null, new UpdateWrapper<RequirementInferenceTask>()
                .eq("status", "RUNNING")
                .and(query -> query.isNull("updated_at").or().le("updated_at", cutoff))
                .set("status", "RETRY")
                .set("next_retry_at", null)
                .set("updated_at", LocalDateTime.now())
                .set("error_message", "任务执行进程中断，已自动恢复"));
    }

    default List<RequirementInferenceTask> findByIds(Collection<Long> taskIds) {
        if (taskIds == null || taskIds.isEmpty()) return List.of();
        return selectList(new QueryWrapper<RequirementInferenceTask>().in("task_id", taskIds));
    }
}
