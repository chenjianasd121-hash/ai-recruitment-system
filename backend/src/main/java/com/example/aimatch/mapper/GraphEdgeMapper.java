package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.aimatch.pojo.entity.GraphEdge;
import java.util.List;

public interface GraphEdgeMapper extends BaseMapper<GraphEdge> {
    default List<GraphEdge> findByOwner(String ownerType, Long ownerId) {
        return selectList(new QueryWrapper<GraphEdge>()
                .eq("owner_type", ownerType)
                .eq("owner_id", ownerId)
                .orderByAsc("id"));
    }

    default void deleteByOwner(String ownerType, Long ownerId) {
        delete(new QueryWrapper<GraphEdge>().eq("owner_type", ownerType).eq("owner_id", ownerId));
    }

    default GraphEdge save(GraphEdge edge) {
        if (edge.id == null) insert(edge); else updateById(edge);
        return edge;
    }
}
