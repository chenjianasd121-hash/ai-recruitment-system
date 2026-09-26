package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("graph_node")
public class GraphNode {
    @TableId(type = IdType.AUTO)
    public Long id;
    public String graphType;
    public String ownerType;
    public Long ownerId;
    public String nodeKey;
    public String nodeName;
    public String nodeType;
    public Integer symbolSize;
    public Integer graphValue;
    public String propertiesJson = "{}";
    public LocalDateTime createdAt = LocalDateTime.now();
    public LocalDateTime updatedAt = LocalDateTime.now();
}
