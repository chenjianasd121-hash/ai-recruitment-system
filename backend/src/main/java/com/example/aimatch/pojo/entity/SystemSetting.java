package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("system_settings")
public class SystemSetting {
    @TableId(value = "setting_key", type = IdType.INPUT)
    public String settingKey;
    public String settingValue;
    public String description;
    public Long updatedBy;
    public LocalDateTime updatedAt = LocalDateTime.now();
}
