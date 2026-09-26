package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.aimatch.pojo.entity.Enterprise;
import java.util.Optional;

public interface EnterpriseMapper extends BaseMapper<Enterprise> {
    default Optional<Enterprise> findByUserId(Long userId) {
        return Optional.ofNullable(selectOne(new QueryWrapper<Enterprise>().eq("user_id", userId)));
    }

    default Optional<Enterprise> findById(Long id) {
        return Optional.ofNullable(selectById(id));
    }

    default Enterprise save(Enterprise enterprise) {
        if (enterprise.id == null) insert(enterprise); else updateById(enterprise);
        return enterprise;
    }
}
