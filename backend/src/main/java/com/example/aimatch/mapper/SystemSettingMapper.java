package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.aimatch.pojo.entity.SystemSetting;
import java.util.Optional;

public interface SystemSettingMapper extends BaseMapper<SystemSetting> {
    default Optional<SystemSetting> findByKey(String key) {
        return Optional.ofNullable(selectById(key));
    }

    default SystemSetting save(SystemSetting setting) {
        if (selectById(setting.settingKey) == null) insert(setting); else updateById(setting);
        return setting;
    }
}
