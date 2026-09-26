package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("requirement_inference_cache")
public class RequirementInferenceCache {
    @TableId(type = IdType.AUTO)
    public Long id;
    public Long resumeId;
    public Integer evidenceVersion;
    public Long jobId;
    public Long requirementId;
    public Integer requirementVersion;
    public Integer supported;
    public String relationType;
    public Double relationCoefficient;
    public Double confidence;
    public String explanation;
    public String evidenceIdsJson;
    public String modelVersion;
    public String promptVersion;
    public LocalDateTime createdAt = LocalDateTime.now();
    public LocalDateTime updatedAt = LocalDateTime.now();
}
