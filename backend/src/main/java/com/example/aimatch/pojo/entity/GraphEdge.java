package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("graph_edge")
public class GraphEdge {
    @TableId(type = IdType.AUTO)
    public Long id;
    public String graphType;
    public String ownerType;
    public Long ownerId;
    public String sourceNodeKey;
    public String targetNodeKey;
    public String edgeName;
    public Integer graphValue;
    public String propertiesJson = "{}";
    public LocalDateTime createdAt = LocalDateTime.now();
    public LocalDateTime updatedAt = LocalDateTime.now();
}
