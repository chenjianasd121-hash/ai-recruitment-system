package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("job_requirement")
public class JobRequirement {
    @TableId(value = "requirement_id", type = IdType.AUTO)
    public Long requirementId;
    public Long jobId;
    public String requirementText;
    public String category;
    public String importance;
    public Integer localWeight;
    public Double threshold;
    public String canonicalTarget;
    public Integer allowRelatedSkill;
    public Integer allowAiInference;
    public Integer enterpriseConfirmed;
    public Integer requirementVersion;
    public String sourceText;
    public String sourceStatus;
    public Double confidence;
    public String requiredEvidenceType;
    public String structuredJson;
    public String parserVersion;
    public String modelVersion;
    public String promptVersion;
    public LocalDateTime createdAt = LocalDateTime.now();
    public LocalDateTime updatedAt = LocalDateTime.now();
}
