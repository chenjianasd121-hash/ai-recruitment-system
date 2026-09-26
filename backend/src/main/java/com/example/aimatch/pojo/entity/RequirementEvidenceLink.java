package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("requirement_evidence_link")
public class RequirementEvidenceLink {
    @TableId(type = IdType.AUTO)
    public Long id;
    public String runId;
    public Long requirementId;
    public Long evidenceId;
    public String relationType;
    public Double relationCoefficient;
    public String sourceStatus;
    public Double confidence;
    public String modelVersion;
}
