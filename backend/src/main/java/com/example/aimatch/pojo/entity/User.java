package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("users")
public class User {
    @TableId(type = IdType.AUTO)
    public Long id;
    public String username;
    public String password;
    public String phone;
    public String email;
    public String userRole;
    public String displayName;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public String avatarUrl;
    public String status = "ENABLED";
    public LocalDateTime createdAt = LocalDateTime.now();

    public static User of(String username, String password, String role, String displayName) {
        User u = new User();
        u.username = username;
        u.password = password;
        u.userRole = role;
        u.displayName = displayName;
        u.status = "ENABLED";
        u.createdAt = LocalDateTime.now();
        return u;
    }
}
