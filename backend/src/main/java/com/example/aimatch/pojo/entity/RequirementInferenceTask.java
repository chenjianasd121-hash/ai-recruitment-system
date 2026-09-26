package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("requirement_inference_task")
public class RequirementInferenceTask {
    @TableId(value = "task_id", type = IdType.AUTO)
    public Long taskId;
    public Long resumeId;
    public Integer evidenceVersion;
    public Long jobId;
    public Long requirementId;
    public Integer requirementVersion;
    public String status;
    public Integer priority;
    public Integer retryCount;
    public LocalDateTime nextRetryAt;
    public String errorMessage;
    public LocalDateTime createdAt = LocalDateTime.now();
    public LocalDateTime updatedAt = LocalDateTime.now();
    public LocalDateTime completedAt;
}
