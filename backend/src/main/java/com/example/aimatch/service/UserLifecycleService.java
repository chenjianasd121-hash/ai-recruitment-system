package com.example.aimatch.service;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.example.aimatch.common.AppException;
import com.example.aimatch.mapper.UserMapper;
import com.example.aimatch.pojo.entity.User;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserLifecycleService {
    private static final String DELETED_STATUS = "DELETED";

    private final UserMapper users;

    public UserLifecycleService(UserMapper users) {
        this.users = users;
    }

    @Transactional
    public void ensureUsernameAvailable(String username, Long currentUserId) {
        users.findByUsername(username).ifPresent(existing -> {
            if (currentUserId != null && currentUserId.equals(existing.id)) return;
            if (DELETED_STATUS.equals(existing.status)) {
                markDeleted(existing);
                return;
            }
            throw new AppException(409, "用户名已存在");
        });
    }

    @Transactional
    public void markDeleted(User user) {
        if (user == null || user.id == null) {
            throw new AppException(404, "用户不存在");
        }
        String username = deletedUsername(user.id);
        String password = "__deleted__" + UUID.randomUUID().toString().replace("-", "");
        int updated = users.update(null, new UpdateWrapper<User>()
                .eq("id", user.id)
                .set("username", username)
                .set("password", password)
                .set("phone", null)
                .set("email", null)
                .set("display_name", null)
                .set("avatar_url", null)
                .set("status", DELETED_STATUS));
        if (updated != 1) {
            throw new AppException(500, "用户删除失败");
        }
        user.username = username;
        user.password = password;
        user.phone = null;
        user.email = null;
        user.displayName = null;
        user.avatarUrl = null;
        user.status = DELETED_STATUS;
    }

    private static String deletedUsername(Long userId) {
        return "__deleted__" + userId + "_" + UUID.randomUUID().toString().replace("-", "");
    }
}
