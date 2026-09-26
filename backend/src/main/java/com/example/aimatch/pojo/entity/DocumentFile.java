package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("documents")
public class DocumentFile {
    @TableId(type = IdType.AUTO)
    public Long id;
    public Long ownerUserId;
    public String documentType;
    public String title;
    public String fileName;
    public Long fileSize;
    public String fileUrl;
    public String status;
    public String parseError;
    public LocalDateTime createdAt = LocalDateTime.now();
    public LocalDateTime parsedAt;
}
