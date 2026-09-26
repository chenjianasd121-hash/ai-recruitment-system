package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("messages")
public class ChatMessage {
    @TableId(type = IdType.AUTO)
    public Long id;
    public String conversationId;
    public Long applicationId;
    public Long senderUserId;
    public String senderType;
    public Long receiverUserId;
    public Long enterpriseId;
    public String content;
    public String readStatus = "unread";
    public Integer aiGenerated = 0;
    public LocalDateTime createdAt = LocalDateTime.now();
}
