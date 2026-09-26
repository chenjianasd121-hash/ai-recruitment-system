package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.aimatch.pojo.entity.UserProfileSetting;
import java.util.Optional;

public interface UserProfileSettingMapper extends BaseMapper<UserProfileSetting> {
    default Optional<UserProfileSetting> findByUserId(Long userId) {
        return Optional.ofNullable(selectById(userId));
    }

    default UserProfileSetting save(UserProfileSetting setting) {
        if (selectById(setting.userId) == null) insert(setting); else updateById(setting);
        return setting;
    }
}
