package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.aimatch.pojo.entity.SystemSettingHistory;

public interface SystemSettingHistoryMapper extends BaseMapper<SystemSettingHistory> {
    default Page<SystemSettingHistory> findBySettingKey(String settingKey, int pageNum, int pageSize) {
        return selectPage(new Page<>(pageNum, pageSize), new QueryWrapper<SystemSettingHistory>()
                .eq("setting_key", settingKey)
                .orderByDesc("created_at")
                .orderByDesc("id"));
    }
}
