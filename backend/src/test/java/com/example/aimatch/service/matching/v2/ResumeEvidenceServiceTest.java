package com.example.aimatch.service.matching.v2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.aimatch.mapper.ResumeEvidenceMapper;
import com.example.aimatch.pojo.entity.Resume;
import com.example.aimatch.pojo.entity.ResumeEvidence;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ResumeEvidenceServiceTest {
    @Test
    void supplementsExplicitAiEvidenceWithStructuredSkillsWithoutDuplicatingProjects() throws Exception {
        ResumeEvidenceMapper mapper = mock(ResumeEvidenceMapper.class);
        GraphProjectionTaskService graphTasks = mock(GraphProjectionTaskService.class);
        when(mapper.latestVersion(8L)).thenReturn(2);
        when(mapper.insert(any(ResumeEvidence.class))).thenReturn(1);
        ResumeEvidenceService service = new ResumeEvidenceService(mapper, new ObjectMapper(), graphTasks);

        Resume resume = new Resume();
        resume.id = 8L;
        Map<String, Object> parsed = Map.of(
                "evidences", List.of(Map.of(
                        "evidenceType", "PROJECT", "title", "管理平台", "sourceText", "完成前端页面开发")),
                "projects", List.of(Map.of(
                        "projectName", "管理平台", "description", "完成前端页面开发")),
                "skills", List.of(
                        Map.of("skillName", "JavaScript", "evidence", "用于页面交互"),
                        Map.of("skillName", "Pinia", "evidence", "用于跨页面状态管理"))
        );

        int version = service.writeParsedEvidence(resume, parsed);

        ArgumentCaptor<ResumeEvidence> captor = ArgumentCaptor.forClass(ResumeEvidence.class);
        verify(mapper, org.mockito.Mockito.times(3)).insert(captor.capture());
        assertThat(version).isEqualTo(3);
        assertThat(captor.getAllValues()).extracting(row -> row.evidenceType + ":" + row.title)
                .containsExactly("PROJECT:管理平台", "SKILL_CLAIM:JavaScript", "SKILL_CLAIM:Pinia");
        assertThat(captor.getAllValues()).allMatch(row -> row.evidenceVersion == 3);
        verify(graphTasks).enqueueResume(8L, 3);
    }

    @Test
    void classifiesExplicitCampusResearchAsProjectInsteadOfFormalWork() throws Exception {
        ResumeEvidenceMapper mapper = mock(ResumeEvidenceMapper.class);
        GraphProjectionTaskService graphTasks = mock(GraphProjectionTaskService.class);
        when(mapper.latestVersion(9L)).thenReturn(0);
        when(mapper.insert(any(ResumeEvidence.class))).thenReturn(1);
        ResumeEvidenceService service = new ResumeEvidenceService(mapper, new ObjectMapper(), graphTasks);

        Resume resume = new Resume();
        resume.id = 9L;
        Map<String, Object> parsed = Map.of("evidences", List.of(Map.of(
                "evidenceType", "WORK",
                "title", "智能计算实验室校园科研实践",
                "experienceNature", "校园科研实践",
                "startDate", "2024-09",
                "endDate", "2026-05",
                "sourceText", "参与校企知识库项目，未作为正式员工参与商业交付"
        )));

        service.writeParsedEvidence(resume, parsed);

        ArgumentCaptor<ResumeEvidence> captor = ArgumentCaptor.forClass(ResumeEvidence.class);
        verify(mapper).insert(captor.capture());
        assertThat(captor.getValue().evidenceType).isEqualTo("PROJECT");
    }

    @Test
    void writesQuestionnaireEntriesAsUserConfirmedV2Evidence() throws Exception {
        ResumeEvidenceMapper evidenceMapper = mock(ResumeEvidenceMapper.class);
        GraphProjectionTaskService graphTasks = mock(GraphProjectionTaskService.class);
        when(evidenceMapper.latestVersion(10L)).thenReturn(0);
        when(evidenceMapper.insert(any(ResumeEvidence.class))).thenReturn(1);
        ResumeEvidenceService service = new ResumeEvidenceService(evidenceMapper, new ObjectMapper(), graphTasks);

        Resume resume = new Resume();
        resume.id = 10L;
        resume.skillsJson = """
                [{"skillName":"Spring Boot","evidence":"在项目中完成接口开发"}]
                """;
        resume.experiencesJson = """
                [
                  {"experienceType":"PROJECT","projectName":"招聘匹配系统","role":"后端开发",
                   "technologies":["Java","Spring Boot","Redis"],"description":"负责匹配接口开发"},
                  {"experienceType":"EDUCATION","schoolName":"示例大学","educationLevel":"本科","major":"软件工程"},
                  {"experienceType":"WORK","experienceNature":"实习","companyName":"示例科技","position":"开发实习生",
                   "startDate":"2025-01","endDate":"2025-06","description":"参与业务系统开发"}
                ]
                """;

        service.writeManualEvidence(resume);

        ArgumentCaptor<ResumeEvidence> captor = ArgumentCaptor.forClass(ResumeEvidence.class);
        verify(evidenceMapper, org.mockito.Mockito.times(4)).insert(captor.capture());
        assertThat(captor.getAllValues()).extracting(row -> row.evidenceType + ":" + row.title)
                .containsExactly("SKILL_CLAIM:Spring Boot", "PROJECT:招聘匹配系统", "EDUCATION:示例大学", "INTERNSHIP:开发实习生");
        assertThat(captor.getAllValues()).allMatch(row -> "USER_CONFIRMED".equals(row.sourceStatus));
        assertThat(captor.getAllValues()).allMatch(row -> "manual-profile-v2".equals(row.parserVersion));
        assertThat(captor.getAllValues().get(1).structuredJson).contains("Spring Boot", "Redis", "skills");
        verify(graphTasks).enqueueResume(10L, 1);
    }

    @Test
    void backfillsAnExistingManualResumeButNotAnUploadedResume() {
        ResumeEvidenceMapper evidenceMapper = mock(ResumeEvidenceMapper.class);
        GraphProjectionTaskService graphTasks = mock(GraphProjectionTaskService.class);
        AtomicBoolean inserted = new AtomicBoolean(false);
        ResumeEvidence stored = new ResumeEvidence();
        stored.resumeId = 11L;
        stored.evidenceVersion = 1;
        when(evidenceMapper.latestVersion(11L)).thenAnswer(ignored -> inserted.get() ? 1 : 0);
        when(evidenceMapper.findLatestByResumeId(11L)).thenAnswer(ignored -> inserted.get() ? List.of(stored) : List.of());
        when(evidenceMapper.insert(any(ResumeEvidence.class))).thenAnswer(invocation -> {
            inserted.set(true);
            return 1;
        });
        ResumeEvidenceService service = new ResumeEvidenceService(evidenceMapper, new ObjectMapper(), graphTasks);

        Resume manual = new Resume();
        manual.id = 11L;
        manual.name = "问卷用户";
        assertThat(service.backfillManualIfMissing(manual)).containsExactly(stored);

        Resume uploaded = new Resume();
        uploaded.id = 12L;
        uploaded.documentId = 99L;
        assertThat(service.backfillManualIfMissing(uploaded)).isEmpty();
    }
}
