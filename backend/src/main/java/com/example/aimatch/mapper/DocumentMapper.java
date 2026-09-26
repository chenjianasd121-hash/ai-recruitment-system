package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.aimatch.pojo.entity.DocumentFile;
import java.util.Optional;

public interface DocumentMapper extends BaseMapper<DocumentFile> {
    default Page<DocumentFile> findByOwnerUserId(Long ownerUserId, int pageNum, int pageSize) {
        return selectPage(new Page<>(pageNum, pageSize), new QueryWrapper<DocumentFile>().eq("owner_user_id", ownerUserId).orderByDesc("created_at"));
    }

    default Optional<DocumentFile> findLatestByOwnerUserIdAndType(Long ownerUserId, String documentType) {
        return selectPage(new Page<>(1, 1), new QueryWrapper<DocumentFile>()
                .eq("owner_user_id", ownerUserId)
                .eq("document_type", documentType)
                .orderByDesc("created_at")
                .orderByDesc("id")).getRecords().stream().findFirst();
    }

    default Optional<DocumentFile> findById(Long id) {
        return Optional.ofNullable(selectById(id));
    }

    default DocumentFile save(DocumentFile document) {
        if (document.id == null) insert(document); else updateById(document);
        return document;
    }
}
