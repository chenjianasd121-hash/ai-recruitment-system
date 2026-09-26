package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("enterprises")
public class Enterprise {
    @TableId(type = IdType.AUTO)
    public Long id;
    public Long userId;
    public String enterpriseName;
    public String creditCode;
    public String industry;
    public String city;
    public String scale;
    public String address;
    public String contactName;
    public String contactPhone;
    public String contactEmail;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public String logoUrl;
    public String description;
    public String tagsJson;
    public String dnaScoresJson;
    public String brandStorySource;
    public LocalDateTime updatedAt = LocalDateTime.now();
}
