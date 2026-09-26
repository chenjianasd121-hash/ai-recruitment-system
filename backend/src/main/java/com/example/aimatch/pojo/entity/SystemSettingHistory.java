package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("system_setting_histories")
public class SystemSettingHistory {
    @TableId(type = IdType.AUTO)
    public Long id;
    public String settingKey;
    public String settingValue;
    public String action;
    public Long updatedBy;
    public LocalDateTime createdAt = LocalDateTime.now();
}
