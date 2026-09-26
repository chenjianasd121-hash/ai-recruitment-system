package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("resume_evidence")
public class ResumeEvidence {
    @TableId(value = "evidence_id", type = IdType.AUTO)
    public Long evidenceId;
    public Long resumeId;
    public String evidenceType;
    public String title;
    public String description;
    public String startDate;
    public String endDate;
    public String sourceText;
    public Integer sourcePage;
    public String sourceStatus;
    public Double aiConfidence;
    public String verificationStatus;
    public String structuredJson;
    public String parserVersion;
    public String modelVersion;
    public String promptVersion;
    public Integer evidenceVersion;
    public LocalDateTime createdAt = LocalDateTime.now();
    public LocalDateTime updatedAt = LocalDateTime.now();
}
