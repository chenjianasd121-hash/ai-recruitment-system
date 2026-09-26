package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.aimatch.pojo.entity.User;
import java.util.List;
import java.util.Optional;
import java.util.Collection;
import java.util.Set;
import java.util.stream.Collectors;

public interface UserMapper extends BaseMapper<User> {
    default Optional<User> findByUsername(String username) {
        return Optional.ofNullable(selectOne(new QueryWrapper<User>().eq("username", username)));
    }

    default Optional<User> findByUsernameOrEmail(String identifier, String userRole) {
        QueryWrapper<User> query = new QueryWrapper<User>()
                .and(wrapper -> wrapper.eq("username", identifier).or().eq("email", identifier))
                .orderByAsc("id");
        if (userRole != null && !userRole.isBlank()) {
            query.eq("user_role", userRole);
        }
        List<User> matches = selectList(query);
        return matches.stream()
                .filter(user -> identifier.equals(user.username))
                .findFirst()
                .or(() -> matches.stream().findFirst());
    }

    default boolean existsByUsername(String username) {
        return selectCount(new QueryWrapper<User>().eq("username", username)) > 0;
    }

    default Set<Long> findEnabledIds(Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) return Set.of();
        return selectList(new QueryWrapper<User>()
                .select("id")
                .in("id", userIds)
                .eq("status", "ENABLED"))
                .stream()
                .map(user -> user.id)
                .collect(Collectors.toSet());
    }

    default Optional<User> findById(Long id) {
        return Optional.ofNullable(selectById(id));
    }

    default User save(User user) {
        if (user.id == null) insert(user); else updateById(user);
        return user;
    }
}
