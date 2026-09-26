package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.aimatch.pojo.entity.GraphNode;
import java.util.List;

public interface GraphNodeMapper extends BaseMapper<GraphNode> {
    default List<GraphNode> findByOwner(String ownerType, Long ownerId) {
        return selectList(new QueryWrapper<GraphNode>()
                .eq("owner_type", ownerType)
                .eq("owner_id", ownerId)
                .orderByAsc("id"));
    }

    default void deleteByOwner(String ownerType, Long ownerId) {
        delete(new QueryWrapper<GraphNode>().eq("owner_type", ownerType).eq("owner_id", ownerId));
    }

    default GraphNode save(GraphNode node) {
        if (node.id == null) insert(node); else updateById(node);
        return node;
    }
}
