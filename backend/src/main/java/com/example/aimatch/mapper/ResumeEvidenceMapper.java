package com.example.aimatch.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.aimatch.pojo.entity.ResumeEvidence;
import java.util.List;

public interface ResumeEvidenceMapper extends BaseMapper<ResumeEvidence> {
    default int latestVersion(Long resumeId) {
        return selectList(new QueryWrapper<ResumeEvidence>().eq("resume_id", resumeId).orderByDesc("evidence_version"))
                .stream().findFirst().map(row -> row.evidenceVersion == null ? 0 : row.evidenceVersion).orElse(0);
    }

    default List<ResumeEvidence> findLatestByResumeId(Long resumeId) {
        int version = latestVersion(resumeId);
        if (version <= 0) return List.of();
        return findByResumeIdAndVersion(resumeId, version);
    }

    default List<ResumeEvidence> findByResumeIdAndVersion(Long resumeId, int version) {
        return selectList(new QueryWrapper<ResumeEvidence>()
                .eq("resume_id", resumeId)
                .eq("evidence_version", version)
                .orderByAsc("evidence_id"));
    }
}
