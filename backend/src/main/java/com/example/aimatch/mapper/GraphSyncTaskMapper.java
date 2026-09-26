package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.aimatch.pojo.entity.GraphSyncTask;
import java.util.List;

public interface GraphSyncTaskMapper extends BaseMapper<GraphSyncTask> {
    default List<GraphSyncTask> findReady(int limit) {
        return selectPage(new Page<>(1, Math.max(1, limit), false), new QueryWrapper<GraphSyncTask>()
                .in("status", "PENDING", "RETRY")
                .orderByAsc("created_at")).getRecords();
    }

    default GraphSyncTask findByIdentity(String ownerType, Long ownerId, String sourceKey, Integer sourceVersion) {
        QueryWrapper<GraphSyncTask> query = new QueryWrapper<GraphSyncTask>()
                .eq("owner_type", ownerType)
                .eq(sourceVersion != null, "source_version", sourceVersion)
                .in("status", "PENDING", "RUNNING", "RETRY", "COMPLETED");
        if (ownerId == null) query.isNull("owner_id");
        else query.eq("owner_id", ownerId);
        if (sourceKey == null || sourceKey.isBlank()) query.isNull("source_key");
        else query.eq("source_key", sourceKey);
        return selectList(query.orderByDesc("task_id")).stream().findFirst().orElse(null);
    }

    default boolean claim(Long taskId) {
        return update(null, new UpdateWrapper<GraphSyncTask>()
                .eq("task_id", taskId)
                .in("status", "PENDING", "RETRY")
                .set("status", "RUNNING")
                .set("completed_at", null)) == 1;
    }
}
