package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("security_logs")
public class SecurityLog {
    @TableId(type = IdType.AUTO)
    public Long id;
    public Long operatorId;
    public String operatorName;
    public String actionType;
    public String action;
    public String ipAddress;
    public String clientEnv;
    public String status;
    public String riskLevel;
    public String detail;
    public LocalDateTime occurredAt = LocalDateTime.now();
    public LocalDateTime createdAt = LocalDateTime.now();

    public static SecurityLog of(Long operatorId, String operatorName, String actionType, String action,
                                 String ipAddress, String clientEnv, String status, String riskLevel, String detail) {
        SecurityLog log = new SecurityLog();
        log.operatorId = operatorId;
        log.operatorName = operatorName;
        log.actionType = actionType;
        log.action = action;
        log.ipAddress = ipAddress;
        log.clientEnv = clientEnv;
        log.status = status;
        log.riskLevel = riskLevel;
        log.detail = detail;
        log.occurredAt = LocalDateTime.now();
        log.createdAt = LocalDateTime.now();
        return log;
    }
}
