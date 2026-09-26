package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.aimatch.pojo.entity.Job;
import java.util.List;
import java.util.Optional;

public interface JobMapper extends BaseMapper<Job> {
    default long countAll() {
        return selectCount(null);
    }

    default Optional<Job> findById(Long id) {
        return Optional.ofNullable(selectById(id));
    }

    default Optional<Job> findByDocumentId(Long documentId) {
        return selectList(new QueryWrapper<Job>()
                .eq("document_id", documentId)
                .and(q -> q.isNull("deleted").or().ne("deleted", 1))
                .and(q -> q.isNull("status").or().ne("status", "DELETED"))
                .orderByDesc("created_at")).stream().findFirst();
    }

    default List<Job> findByStatus(String status) {
        return selectList(new QueryWrapper<Job>()
                .eq("status", status)
                .and(q -> q.isNull("deleted").or().ne("deleted", 1))
                .orderByDesc("created_at"));
    }

    default List<Job> findRecommendableByEnterpriseId(Long enterpriseId) {
        return selectList(activeEnterpriseQuery(enterpriseId)
                .eq("status", "OPEN")
                .and(q -> q.in("parse_status", List.of("SUCCESS", "PARSED")).or().isNull("parse_status"))
                .orderByDesc("updated_at")
                .orderByDesc("created_at")
                .orderByDesc("id"));
    }

    default List<Job> findActiveByEnterpriseId(Long enterpriseId) {
        return selectList(activeEnterpriseQuery(enterpriseId)
                .eq("status", "OPEN")
                .orderByDesc("updated_at")
                .orderByDesc("created_at")
                .orderByDesc("id"));
    }

    default Page<Job> findByEnterpriseId(Long enterpriseId, int pageNum, int pageSize) {
        return selectPage(new Page<>(pageNum, pageSize), activeEnterpriseQuery(enterpriseId)
                .orderByDesc("created_at"));
    }

    default Job save(Job job) {
        if (job.id == null) insert(job); else updateById(job);
        return job;
    }

    private static QueryWrapper<Job> activeEnterpriseQuery(Long enterpriseId) {
        return new QueryWrapper<Job>()
                .eq("enterprise_id", enterpriseId)
                .and(q -> q.isNull("deleted").or().ne("deleted", 1))
                .and(q -> q.isNull("status").or().ne("status", "DELETED"));
    }
}
