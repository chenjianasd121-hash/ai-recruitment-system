package com.example.aimatch.service.matching.v2;

import com.example.aimatch.mapper.JobRequirementMapper;
import com.example.aimatch.pojo.entity.JobRequirement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Order(100)
public class JobRequirementWeightMigrationRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(JobRequirementWeightMigrationRunner.class);
    private final JobRequirementMapper requirements;
    private final GraphProjectionTaskService graphTasks;

    public JobRequirementWeightMigrationRunner(JobRequirementMapper requirements, GraphProjectionTaskService graphTasks) {
        this.requirements = requirements;
        this.graphTasks = graphTasks;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        List<JobRequirement> all = requirements.selectList(null);
        Set<Long> jobIds = new LinkedHashSet<>();
        for (JobRequirement row : all) if (row.jobId != null) jobIds.add(row.jobId);

        Map<Long, JobRequirement> candidates = new LinkedHashMap<>();
        for (Long jobId : jobIds) {
            addRows(candidates, requirements.findLatestByJobId(jobId));
            addRows(candidates, requirements.findLatestConfirmedByJobId(jobId));
        }

        Map<String, List<JobRequirement>> versions = new LinkedHashMap<>();
        candidates.values().stream()
                .sorted(Comparator.comparing((JobRequirement row) -> row.jobId)
                        .thenComparing(row -> row.requirementVersion == null ? 0 : row.requirementVersion)
                        .thenComparing(row -> row.requirementId == null ? 0 : row.requirementId))
                .forEach(row -> versions.computeIfAbsent(row.jobId + ":" + row.requirementVersion,
                        ignored -> new ArrayList<>()).add(row));

        int repaired = 0;
        for (List<JobRequirement> rows : versions.values()) {
            Map<Long, Integer> before = new LinkedHashMap<>();
            for (JobRequirement row : rows) before.put(row.requirementId, value(row.localWeight));
            JobV2ConfigurationService.normalizeLocalWeights(rows);
            boolean versionChanged = false;
            for (JobRequirement row : rows) {
                if (before.getOrDefault(row.requirementId, 0) == value(row.localWeight)) continue;
                row.updatedAt = LocalDateTime.now();
                requirements.updateById(row);
                repaired++;
                versionChanged = true;
            }
            if (versionChanged && rows.stream().anyMatch(row -> value(row.enterpriseConfirmed) == 1)) {
                JobRequirement first = rows.get(0);
                graphTasks.enqueueJobRefresh(first.jobId, value(first.requirementVersion), "requirement-weight-minimum-v1");
            }
        }
        if (repaired > 0) log.info("Repaired {} V2 job requirement weights that were zero or unbalanced", repaired);
    }

    private static void addRows(Map<Long, JobRequirement> target, List<JobRequirement> rows) {
        for (JobRequirement row : rows) {
            if (row.requirementId != null) target.put(row.requirementId, row);
        }
    }

    private static int value(Integer input) {
        return input == null ? 0 : input;
    }
}
