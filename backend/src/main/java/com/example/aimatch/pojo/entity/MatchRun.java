package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("match_run")
public class MatchRun {
    @TableId(value = "run_id", type = IdType.INPUT)
    public String runId;
    public Long resumeId;
    public Long jobId;
    public String engineVersion;
    public Integer resumeVersion;
    public Integer evidenceVersion;
    public Integer jobVersion;
    public Integer requirementVersion;
    public Integer weightVersion;
    public String algorithmVersion;
    public String algorithmSnapshotJson;
    public String graphVersion;
    public String modelVersion;
    public String promptVersion;
    public String eligibilityStatus;
    public String recommendationTier;
    public Integer coreGapCount;
    public String audienceStatus;
    public Double finalScore;
    public Double confidenceScore;
    public Double completenessScore;
    public String status;
    public String errorMessage;
    public LocalDateTime createdAt = LocalDateTime.now();
    public LocalDateTime completedAt;
}
