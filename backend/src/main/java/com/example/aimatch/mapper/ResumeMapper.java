package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.aimatch.pojo.entity.Resume;
import java.util.List;
import java.util.Optional;

public interface ResumeMapper extends BaseMapper<Resume> {
    default Optional<Resume> findByUserId(Long userId) {
        return findDefaultByUserId(userId).or(() -> findLatestByUserId(userId));
    }

    default Optional<Resume> findDefaultByUserId(Long userId) {
        List<Resume> records = selectList(activeOwnedQuery(userId)
                .and(wrapper -> wrapper.eq("resume_owner_type", "SELF").or().isNull("resume_owner_type"))
                .eq("is_default", 1)
                .orderByDesc("updated_at")
                .orderByDesc("id")
                .last("limit 1"));
        return records.stream().findFirst();
    }

    default Optional<Resume> findLatestByUserId(Long userId) {
        List<Resume> records = selectList(activeOwnedQuery(userId)
                .and(wrapper -> wrapper.eq("resume_owner_type", "SELF").or().isNull("resume_owner_type"))
                .orderByDesc("updated_at")
                .orderByDesc("id")
                .last("limit 1"));
        return records.stream().findFirst();
    }

    default List<Resume> findProfileIncludedByUserId(Long userId) {
        return selectList(activeOwnedQuery(userId)
                .and(wrapper -> wrapper.eq("resume_owner_type", "SELF").or().isNull("resume_owner_type"))
                .and(wrapper -> wrapper.eq("include_in_profile", 1).or().isNull("include_in_profile"))
                .orderByDesc("is_default")
                .orderByDesc("updated_at")
                .orderByDesc("id"));
    }

    default List<Resume> findRecommendableByUserId(Long userId) {
        return selectList(activeOwnedQuery(userId)
                .and(wrapper -> wrapper.eq("resume_owner_type", "SELF").or().isNull("resume_owner_type"))
                .and(wrapper -> wrapper.eq("include_in_profile", 1).or().isNull("include_in_profile"))
                .and(wrapper -> wrapper.in("parse_status", List.of("SUCCESS", "PARSED")).or().isNull("parse_status"))
                .orderByDesc("is_default")
                .orderByDesc("updated_at")
                .orderByDesc("id"));
    }

    default List<Resume> findAllByUserId(Long userId) {
        return selectList(activeOwnedQuery(userId)
                .orderByDesc("is_default")
                .orderByDesc("updated_at")
                .orderByDesc("id"));
    }

    default long countByUserId(Long userId) {
        return selectCount(activeOwnedQuery(userId));
    }

    default int maxVersionNoByUserId(Long userId) {
        return findAllByUserId(userId).stream()
                .map(resume -> resume.versionNo == null ? 0 : resume.versionNo)
                .max(Integer::compareTo)
                .orElse(0);
    }

    default void clearDefaultByUserId(Long userId) {
        update(null, new UpdateWrapper<Resume>()
                .and(wrapper -> wrapper.eq("owner_user_id", userId).or().eq("user_id", userId))
                .eq("resume_owner_type", "SELF")
                .set("is_default", 0));
    }

    default Optional<Resume> findById(Long id) {
        return Optional.ofNullable(selectById(id)).filter(resume -> resume.deleted == null || resume.deleted == 0);
    }

    default Optional<Resume> findByDocumentId(Long documentId) {
        return Optional.ofNullable(selectOne(new QueryWrapper<Resume>()
                .eq("document_id", documentId)
                .and(wrapper -> wrapper.ne("deleted", 1).or().isNull("deleted"))
                .last("limit 1")));
    }

    default List<Resume> findAll() {
        return selectList(new QueryWrapper<Resume>()
                .and(wrapper -> wrapper.ne("deleted", 1).or().isNull("deleted"))
                .and(wrapper -> wrapper.eq("resume_owner_type", "SELF").or().isNull("resume_owner_type"))
                .and(wrapper -> wrapper.eq("include_in_profile", 1).or().isNull("include_in_profile"))
                .orderByDesc("updated_at"));
    }

    default Resume save(Resume resume) {
        if (resume.id == null) insert(resume); else updateById(resume);
        return resume;
    }

    private static QueryWrapper<Resume> activeOwnedQuery(Long userId) {
        return new QueryWrapper<Resume>()
                .and(wrapper -> wrapper.eq("owner_user_id", userId).or().eq("user_id", userId))
                .and(wrapper -> wrapper.ne("deleted", 1).or().isNull("deleted"));
    }
}
