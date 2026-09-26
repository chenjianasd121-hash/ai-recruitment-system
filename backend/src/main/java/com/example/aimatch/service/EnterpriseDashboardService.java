package com.example.aimatch.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.aimatch.common.AppException;
import com.example.aimatch.mapper.ApplicationMapper;
import com.example.aimatch.mapper.EnterpriseMapper;
import com.example.aimatch.mapper.JobMapper;
import com.example.aimatch.mapper.ResumeMapper;
import com.example.aimatch.mapper.UserMapper;
import com.example.aimatch.pojo.entity.Enterprise;
import com.example.aimatch.pojo.entity.Job;
import com.example.aimatch.pojo.entity.JobApplication;
import com.example.aimatch.pojo.entity.Resume;
import com.example.aimatch.pojo.entity.User;
import com.example.aimatch.security.AuthSupport;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class EnterpriseDashboardService {
    private static final Set<String> ACTIVE_APPLICATION_STATUSES = Set.of("SUBMITTED", "VIEWED", "INTERESTED");
    private static final Set<String> INTERVIEW_STATUSES = Set.of("INVITED", "INTERVIEW");
    private static final DateTimeFormatter TREND_DATE = DateTimeFormatter.ofPattern("MM/dd");

    private final UserMapper users;
    private final EnterpriseMapper enterprises;
    private final JobMapper jobs;
    private final ApplicationMapper applications;
    private final ResumeMapper resumes;
    private final ObjectMapper mapper;

    public EnterpriseDashboardService(UserMapper users, EnterpriseMapper enterprises, JobMapper jobs,
                                      ApplicationMapper applications, ResumeMapper resumes, ObjectMapper mapper) {
        this.users = users;
        this.enterprises = enterprises;
        this.jobs = jobs;
        this.applications = applications;
        this.resumes = resumes;
        this.mapper = mapper;
    }

    public Map<String, Object> myDashboard(String auth) throws IOException {
        User user = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(user, "ENTERPRISE");
        Enterprise enterprise = enterprises.findByUserId(user.id)
                .orElseThrow(() -> new AppException(404, "企业信息不存在"));

        List<Job> enterpriseJobs = jobs.findByEnterpriseId(enterprise.id, 1, 1000).getRecords();
        List<Long> jobIds = enterpriseJobs.stream().map(job -> job.id).filter(Objects::nonNull).toList();
        List<JobApplication> rows = jobIds.isEmpty()
                ? List.of()
                : applications.selectList(new QueryWrapper<JobApplication>()
                        .in("job_id", jobIds)
                        .orderByDesc("created_at"));

        LocalDate today = LocalDate.now();
        long openJobCount = enterpriseJobs.stream().filter(job -> "OPEN".equalsIgnoreCase(value(job.status))).count();
        long todayApplications = rows.stream().filter(row -> inRange(row.createdAt, today, today.plusDays(1))).count();
        long yesterdayApplications = rows.stream().filter(row -> inRange(row.createdAt, today.minusDays(1), today)).count();
        long highMatchCount = rows.stream().filter(row -> number(row.matchScore) >= 80).count();
        long interviewCount = rows.stream().filter(row -> INTERVIEW_STATUSES.contains(normalizeStatus(row.status))).count();
        long pendingCount = rows.stream().filter(row -> ACTIVE_APPLICATION_STATUSES.contains(normalizeStatus(row.status))).count();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("isMock", false);
        result.put("generatedAt", LocalDateTime.now());
        result.put("dataSource", "enterprises/jobs/applications/resumes realtime aggregation");
        result.put("profile", EnterpriseService.toMap(enterprise));
        result.put("welcomeText", "欢迎回来，今日已有 " + highMatchCount + " 位候选人通过 AI 初筛，待处理 " + pendingCount + " 个。");
        result.put("stats", stats(openJobCount, enterpriseJobs.size(), todayApplications, yesterdayApplications,
                rows.size(), highMatchCount, interviewCount, pendingCount));
        result.put("activityTrend", activityTrend(rows, today));
        result.put("hotJobs", hotJobs(enterpriseJobs, rows));
        result.put("candidates", candidates(rows, enterpriseJobs));
        result.put("summary", Map.of(
                "applicationTotal", rows.size(),
                "highMatchCount", highMatchCount,
                "pendingCount", pendingCount,
                "interviewCount", interviewCount
        ));
        return result;
    }

    public Map<String, Object> myDashboardReport(String auth) throws IOException {
        Map<String, Object> dashboard = myDashboard(auth);
        Map<String, Object> profile = mapValue(dashboard.get("profile"));
        Map<String, Object> summary = mapValue(dashboard.get("summary"));
        List<Map<String, Object>> stats = mapList(dashboard.get("stats"));
        List<Map<String, Object>> trend = mapList(dashboard.get("activityTrend"));
        List<Map<String, Object>> hotJobs = mapList(dashboard.get("hotJobs"));
        List<Map<String, Object>> candidates = mapList(dashboard.get("candidates"));

        long applicationTotal = longValue(summary.get("applicationTotal"));
        long highMatchCount = longValue(summary.get("highMatchCount"));
        long pendingCount = longValue(summary.get("pendingCount"));
        long interviewCount = longValue(summary.get("interviewCount"));
        long openJobs = longValue(statValue(stats, "openJobs"));
        long todayApplications = longValue(statValue(stats, "todayApplications"));
        String passRate = String.valueOf(statValue(stats, "aiPassRate"));
        long trendTotal = trend.stream().mapToLong(item -> longValue(item.get("count"))).sum();

        Map<String, Object> topJob = hotJobs.isEmpty() ? Map.of() : hotJobs.get(0);
        Map<String, Object> topCandidate = candidates.isEmpty() ? Map.of() : candidates.get(0);

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("title", "企业人才库活跃趋势报告");
        report.put("period", "近 30 日");
        report.put("generatedAt", LocalDateTime.now());
        report.put("source", "实时数据统计");
        report.put("enterpriseName", valueOrDefault(String.valueOf(profile.getOrDefault("enterpriseName", "")), "当前企业"));
        report.put("overview", overview(applicationTotal, highMatchCount, pendingCount, interviewCount, passRate));
        report.put("metrics", List.of(
                reportMetric("在招职位", openJobs + " 个", "当前开放招聘岗位规模"),
                reportMetric("今日收到简历", todayApplications + " 份", "当日新增候选人供给"),
                reportMetric("AI 初筛通过率", passRate, "匹配度大于等于 80 的候选人占比"),
                reportMetric("面试安排", interviewCount + " 个", "已进入面试或邀约阶段的候选流程")
        ));
        report.put("insights", insights(applicationTotal, highMatchCount, pendingCount, trendTotal, topJob, topCandidate));
        report.put("risks", risks(openJobs, applicationTotal, pendingCount, passRate));
        report.put("actions", actions(applicationTotal, highMatchCount, pendingCount, hotJobs, candidates));
        report.put("trend", trend);
        report.put("hotJobs", hotJobs);
        report.put("candidates", candidates);
        return report;
    }

    private List<Map<String, Object>> stats(long openJobCount, long totalJobCount, long todayApplications,
                                            long yesterdayApplications, long applicationTotal, long highMatchCount,
                                            long interviewCount, long pendingCount) {
        double passRate = applicationTotal == 0 ? 0 : (highMatchCount * 1000.0 / applicationTotal) / 10.0;
        return List.of(
                stat("openJobs", "在招职位数", openJobCount, totalJobCount + " 个职位总数", "当前企业", "primary"),
                stat("todayApplications", "今日收到简历", todayApplications, signed(todayApplications - yesterdayApplications), "较昨日", "success"),
                stat("aiPassRate", "AI初筛通过率", formatPercent(passRate), highMatchCount + " 人", "匹配 >=80", "success"),
                stat("interviews", "面试安排数", interviewCount, pendingCount + " 待处理", "候选流程", "success")
        );
    }

    private Map<String, Object> stat(String key, String label, Object value, String change, String compare, String tone) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("key", key);
        row.put("label", label);
        row.put("value", value);
        row.put("change", change);
        row.put("compare", compare);
        row.put("tone", tone);
        return row;
    }

    private String overview(long applicationTotal, long highMatchCount, long pendingCount, long interviewCount, String passRate) {
        if (applicationTotal == 0) {
            return "近 30 日暂未产生新的投递数据，建议优先检查职位曝光、岗位描述完整度和候选人触达渠道。";
        }
        return "近 30 日共收到 " + applicationTotal + " 份投递，其中 " + highMatchCount
                + " 位候选人达到 AI 初筛高匹配标准，通过率为 " + passRate
                + "；当前待处理 " + pendingCount + " 个流程，已安排面试 " + interviewCount + " 个。";
    }

    private Map<String, Object> reportMetric(String label, String value, String note) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("label", label);
        row.put("value", value);
        row.put("note", note);
        return row;
    }

    private List<String> insights(long applicationTotal, long highMatchCount, long pendingCount, long trendTotal,
                                  Map<String, Object> topJob, Map<String, Object> topCandidate) {
        List<String> rows = new ArrayList<>();
        if (applicationTotal > 0) {
            rows.add("人才库近 30 日保持有效流入，累计投递 " + applicationTotal + " 份，趋势统计覆盖 " + trendTotal + " 次新增记录。");
        } else {
            rows.add("近 30 日人才库新增偏低，当前报告以岗位和历史候选数据为主。");
        }
        if (highMatchCount > 0) {
            rows.add("AI 初筛识别出 " + highMatchCount + " 位高匹配候选人，可优先安排 HR 初沟或技术预筛。");
        } else {
            rows.add("暂未识别到高匹配候选人，建议优化岗位能力标签或扩大候选来源。");
        }
        if (!topJob.isEmpty()) {
            rows.add("投递最集中的岗位是「" + topJob.get("name") + "」，当前投递量 " + topJob.get("count") + "，建议优先保证该岗位处理时效。");
        }
        if (!topCandidate.isEmpty()) {
            rows.add("当前匹配度最高候选人为「" + topCandidate.get("name") + "」，匹配度 " + topCandidate.get("match") + "%，可进入重点跟进名单。");
        }
        if (pendingCount > 0) {
            rows.add("仍有 " + pendingCount + " 个流程待处理，应避免候选人长时间停留在筛选阶段。");
        }
        return rows;
    }

    private List<String> risks(long openJobs, long applicationTotal, long pendingCount, String passRate) {
        List<String> rows = new ArrayList<>();
        if (openJobs == 0) {
            rows.add("当前没有开放岗位，人才库后续增长可能停滞。");
        }
        if (applicationTotal == 0) {
            rows.add("投递量不足，无法形成稳定的人才漏斗判断。");
        }
        if (pendingCount > 5) {
            rows.add("待处理流程较多，可能影响候选人体验和面试转化率。");
        }
        if ("0%".equals(passRate)) {
            rows.add("AI 初筛通过率为 0%，岗位要求与候选人技能可能存在明显错配。");
        }
        if (rows.isEmpty()) {
            rows.add("当前未发现明显流程风险，建议继续跟踪投递增长与面试转化。");
        }
        return rows;
    }

    private List<String> actions(long applicationTotal, long highMatchCount, long pendingCount,
                                 List<Map<String, Object>> hotJobs, List<Map<String, Object>> candidates) {
        List<String> rows = new ArrayList<>();
        if (!candidates.isEmpty()) {
            rows.add("优先处理高匹配候选人，完成简历复核、初沟和面试邀约。");
        }
        if (!hotJobs.isEmpty()) {
            rows.add("围绕热门岗位补充招聘资源，复核 JD 关键技能和薪资区间表达。");
        }
        if (pendingCount > 0) {
            rows.add("清理待处理流程，将已查看、感兴趣候选人推进到面试或淘汰状态。");
        }
        if (applicationTotal == 0 || highMatchCount == 0) {
            rows.add("优化职位标签和岗位描述，提升推荐系统识别候选人的准确度。");
        }
        if (rows.isEmpty()) {
            rows.add("保持当前招聘节奏，按周复盘投递量、通过率和面试安排数。");
        }
        return rows;
    }

    private List<Map<String, Object>> activityTrend(List<JobApplication> rows, LocalDate today) {
        List<Map<String, Object>> trend = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            LocalDate start = today.minusDays(28L - i * 7L);
            LocalDate end = i == 4 ? today.plusDays(1) : start.plusDays(7);
            long count = rows.stream().filter(row -> inRange(row.createdAt, start, end)).count();
            trend.add(Map.of("date", start.format(TREND_DATE), "count", count));
        }
        return trend;
    }

    private List<Map<String, Object>> hotJobs(List<Job> enterpriseJobs, List<JobApplication> rows) {
        Map<Long, Job> jobMap = enterpriseJobs.stream()
                .filter(job -> job.id != null)
                .collect(Collectors.toMap(job -> job.id, Function.identity(), (left, right) -> left));
        Map<Long, Long> counts = rows.stream()
                .filter(row -> row.jobId != null)
                .collect(Collectors.groupingBy(row -> row.jobId, LinkedHashMap::new, Collectors.counting()));
        long max = counts.values().stream().mapToLong(Long::longValue).max().orElse(0);
        return counts.entrySet().stream()
                .sorted(Map.Entry.<Long, Long>comparingByValue().reversed())
                .limit(3)
                .map(entry -> {
                    Job job = jobMap.get(entry.getKey());
                    long count = entry.getValue();
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("jobId", entry.getKey());
                    row.put("name", job == null ? "未命名岗位" : valueOrDefault(job.jobName, "未命名岗位"));
                    row.put("count", count);
                    row.put("percent", max == 0 ? 0 : Math.max(8, Math.round(count * 100.0 / max)));
                    return row;
                })
                .toList();
    }

    private List<Map<String, Object>> candidates(List<JobApplication> rows, List<Job> enterpriseJobs) throws IOException {
        Map<Long, Job> jobMap = enterpriseJobs.stream()
                .filter(job -> job.id != null)
                .collect(Collectors.toMap(job -> job.id, Function.identity(), (left, right) -> left));
        List<Map<String, Object>> candidates = new ArrayList<>();
        List<JobApplication> sorted = rows.stream()
                .sorted(Comparator
                        .comparingDouble((JobApplication row) -> number(row.matchScore)).reversed()
                        .thenComparing(row -> row.createdAt == null ? LocalDateTime.MIN : row.createdAt, Comparator.reverseOrder()))
                .limit(3)
                .toList();
        for (JobApplication application : sorted) {
            Resume resume = resumes.findById(application.resumeId).orElse(null);
            Job job = jobMap.get(application.jobId);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("applicationId", application.id);
            row.put("resumeId", application.resumeId);
            row.put("jobId", application.jobId);
            row.put("name", resume == null ? "候选人" : valueOrDefault(resume.name, "候选人"));
            row.put("role", resume == null
                    ? (job == null ? "未关联岗位" : valueOrDefault(job.jobName, "未关联岗位"))
                    : valueOrDefault(resume.expectedPosition, job == null ? "未关联岗位" : valueOrDefault(job.jobName, "未关联岗位")));
            row.put("match", Math.round(number(application.matchScore)));
            row.put("status", normalizeStatus(application.status));
            row.put("statusText", statusText(application.status));
            row.put("deliveredAt", relativeTime(application.createdAt));
            row.put("tags", resume == null ? List.of() : skillNames(resume.skillsJson).stream().limit(4).toList());
            candidates.add(row);
        }
        return candidates;
    }

    private List<String> skillNames(String skillsJson) throws IOException {
        List<Object> rawSkills = mapper.readValue(ResumeService.nullToEmptyJson(skillsJson), new TypeReference<List<Object>>() {});
        List<String> names = new ArrayList<>();
        for (Object rawSkill : rawSkills) {
            String name = "";
            if (rawSkill instanceof Map<?, ?> skill) {
                Object value = firstValue(skill, "skillName", "name", "skill", "label");
                if (value != null) name = String.valueOf(value);
            } else if (rawSkill != null) {
                name = String.valueOf(rawSkill);
            }
            if (!name.isBlank()) names.add(name.trim());
        }
        return names;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> mapValue(Object value) {
        return value instanceof Map<?, ?> ? (Map<String, Object>) value : Map.of();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> mapList(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        return list.stream()
                .filter(Map.class::isInstance)
                .map(item -> (Map<String, Object>) item)
                .toList();
    }

    private Object statValue(List<Map<String, Object>> stats, String key) {
        return stats.stream()
                .filter(item -> key.equals(item.get("key")))
                .map(item -> item.get("value"))
                .findFirst()
                .orElse(0);
    }

    private Object firstValue(Map<?, ?> map, String... keys) {
        for (String key : keys) {
            if (map.containsKey(key) && map.get(key) != null) return map.get(key);
        }
        return null;
    }

    private static boolean inRange(LocalDateTime time, LocalDate start, LocalDate end) {
        if (time == null) return false;
        LocalDate date = time.toLocalDate();
        return !date.isBefore(start) && date.isBefore(end);
    }

    private static String normalizeStatus(String status) {
        String value = status == null || status.isBlank() ? "SUBMITTED" : status.trim().toUpperCase();
        return switch (value) {
            case "APPLIED" -> "SUBMITTED";
            case "INVITE" -> "INVITED";
            case "CONTACTING" -> "INTERESTED";
            case "OFFER" -> "HIRED";
            case "NOT_FIT" -> "REJECTED";
            case "CANCELED", "CANCELLED", "WITHDRAW", "WITHDRAWED" -> "WITHDRAWN";
            default -> value;
        };
    }

    private static String statusText(String status) {
        return switch (normalizeStatus(status)) {
            case "INVITED" -> "企业邀请";
            case "VIEWED" -> "已查看";
            case "INTERESTED" -> "感兴趣";
            case "INTERVIEW" -> "邀面试";
            case "REJECTED" -> "不合适";
            case "HIRED" -> "录用";
            case "WITHDRAWN" -> "已撤销";
            default -> "已投递";
        };
    }

    private static String relativeTime(LocalDateTime time) {
        if (time == null) return "未知时间";
        Duration duration = Duration.between(time, LocalDateTime.now());
        if (duration.toMinutes() < 1) return "刚刚";
        if (duration.toMinutes() < 60) return duration.toMinutes() + "分钟前";
        if (duration.toHours() < 24) return duration.toHours() + "小时前";
        return duration.toDays() + "天前";
    }

    private static double number(Object value) {
        if (value instanceof Number number) return number.doubleValue();
        if (value == null || String.valueOf(value).isBlank()) return 0;
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static long longValue(Object value) {
        return Math.round(number(value));
    }

    private static String signed(long value) {
        return value > 0 ? "+" + value : String.valueOf(value);
    }

    private static String formatPercent(double value) {
        if (Math.rint(value) == value) return (int) value + "%";
        return String.format("%.1f%%", value);
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }

    private static String valueOrDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
