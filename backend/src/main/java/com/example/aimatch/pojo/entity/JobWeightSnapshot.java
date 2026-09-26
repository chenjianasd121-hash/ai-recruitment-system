package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("job_weight_snapshot")
public class JobWeightSnapshot {
    @TableId(type = IdType.AUTO)
    public Long id;
    public Long jobId;
    public Integer versionNo;
    public Integer skillWeight;
    public Integer projectWeight;
    public Integer experienceWeight;
    public Integer educationWeight;
    public Integer cityWeight;
    public Integer qualificationWeight;
    public Double bonusCap;
    public String formulaProfile;
    public String candidateAudience;
    public String audienceImportance;
    public Integer minFormalWorkMonths;
    public Integer maxFormalWorkMonths;
    public Integer graduationYearFrom;
    public Integer graduationYearTo;
    public String status;
    public Long confirmedBy;
    public LocalDateTime confirmedAt;
    public LocalDateTime createdAt = LocalDateTime.now();
}
