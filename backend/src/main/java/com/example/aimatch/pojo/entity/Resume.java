package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("resumes")
public class Resume {
    @TableId(type = IdType.AUTO)
    public Long id;
    public Long userId;
    public Long ownerUserId;
    public Long documentId;
    public String title;
    public Integer versionNo;
    public Integer isDefault;
    public String parsedName;
    public String resumeOwnerType;
    public Integer includeInProfile;
    public Integer deleted;
    public String parseStatus;
    public String name;
    public String gender;
    public Integer age;
    public String phone;
    public String email;
    public String currentCity;
    public String expectedCity;
    public String educationLevel;
    public String major;
    public Integer workYears;
    public Integer workMonths;
    public String expectedPosition;
    public String skillsJson = "[]";
    public String experiencesJson = "[]";
    public LocalDateTime createdAt = LocalDateTime.now();
    public LocalDateTime updatedAt = LocalDateTime.now();
}
