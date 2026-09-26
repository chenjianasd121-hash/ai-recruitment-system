package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.aimatch.pojo.entity.ChatMessage;
import java.util.Optional;

public interface MessageMapper extends BaseMapper<ChatMessage> {
    default Page<ChatMessage> findByConversationId(String conversationId, int pageNum, int pageSize) {
        return selectPage(new Page<>(pageNum, pageSize),
                new QueryWrapper<ChatMessage>().eq("conversation_id", conversationId).orderByAsc("created_at").orderByAsc("id"));
    }

    default Optional<ChatMessage> findLatestByConversationId(String conversationId) {
        return selectList(new QueryWrapper<ChatMessage>().eq("conversation_id", conversationId).orderByDesc("created_at").orderByDesc("id")).stream().findFirst();
    }

    default long countUnread(String conversationId, Long receiverUserId) {
        return selectCount(new QueryWrapper<ChatMessage>()
                .eq("conversation_id", conversationId)
                .eq("receiver_user_id", receiverUserId)
                .eq("read_status", "unread"));
    }

    default int markRead(String conversationId, Long receiverUserId) {
        ChatMessage message = new ChatMessage();
        message.readStatus = "read";
        return update(message, new UpdateWrapper<ChatMessage>()
                .eq("conversation_id", conversationId)
                .eq("receiver_user_id", receiverUserId)
                .eq("read_status", "unread"));
    }

    default ChatMessage save(ChatMessage message) {
        if (message.id == null) insert(message); else updateById(message);
        return message;
    }
}
