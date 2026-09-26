package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("applications")
public class JobApplication {
    @TableId(type = IdType.AUTO)
    public Long id;
    public Long jobId;
    public Long resumeId;
    public Long userId;
    public String status = "SUBMITTED";
    public String source = "CANDIDATE_APPLY";
    public String remark;
    public Double matchScore;
    public String matchRunId;
    public String engineVersion;
    public Integer weightVersion;
    public String eligibilityStatus;
    public LocalDateTime createdAt = LocalDateTime.now();
}
