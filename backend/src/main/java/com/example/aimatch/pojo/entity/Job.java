package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("jobs")
public class Job {
    @TableId(type = IdType.AUTO)
    public Long id;
    public Long enterpriseId;
    public Long documentId;
    public String jobName;
    public String department;
    public String city;
    public Integer salaryMin;
    public Integer salaryMax;
    public String educationRequirement;
    public Integer workYearsRequirement;
    public String jobDescription;
    public String requirements;
    public String skillsJson = "[]";
    public String status = "OPEN";
    public Integer versionNo;
    public String parseStatus;
    public String jobType;
    public Integer deleted;
    public LocalDateTime createdAt = LocalDateTime.now();
    public LocalDateTime updatedAt = LocalDateTime.now();
}
