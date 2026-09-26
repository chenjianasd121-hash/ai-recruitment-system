package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("user_profile_settings")
public class UserProfileSetting {
    @TableId(type = IdType.INPUT)
    public Long userId;
    public Integer parseEnabled = 1;
    public Integer recommendEnabled = 1;
    public Integer pushEnabled = 1;
    public String manualFieldsJson = "[]";
    public LocalDateTime updatedAt = LocalDateTime.now();
}
