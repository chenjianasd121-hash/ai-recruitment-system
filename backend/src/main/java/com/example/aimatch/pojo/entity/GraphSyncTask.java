package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("graph_sync_task")
public class GraphSyncTask {
    @TableId(value = "task_id", type = IdType.AUTO)
    public Long taskId;
    public String ownerType;
    public Long ownerId;
    public String sourceKey;
    public Integer sourceVersion;
    public String status;
    public Integer retryCount;
    public String errorMessage;
    public LocalDateTime createdAt = LocalDateTime.now();
    public LocalDateTime completedAt;
}
