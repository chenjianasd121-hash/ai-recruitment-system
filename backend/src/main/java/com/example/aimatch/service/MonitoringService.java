package com.example.aimatch.service;

import com.example.aimatch.common.PageData;
import com.example.aimatch.mapper.UserMapper;
import com.example.aimatch.pojo.entity.User;
import com.example.aimatch.security.AuthSupport;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class MonitoringService {
    private static final int SAMPLE_LIMIT = 24;
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");

    private final UserMapper users;
    private final DataSource dataSource;
    private final HttpClient httpClient;
    private final String aiServiceUrl;
    private final ArrayDeque<Map<String, Object>> samples = new ArrayDeque<>();

    public MonitoringService(UserMapper users,
                             DataSource dataSource,
                             @Value("${ai.service-url:http://localhost:8000}") String aiServiceUrl) {
        this.users = users;
        this.dataSource = dataSource;
        this.aiServiceUrl = stripTrailingSlash(aiServiceUrl);
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    }

    public Map<String, Object> overview(String auth) {
        requireAdmin(auth);
        SystemSnapshot system = systemSnapshot();
        DatabaseHealth database = databaseHealth();
        ServiceHealth ai = aiServiceHealth();
        appendSample(system);

        List<Map<String, Object>> alerts = alerts(system, database, ai);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("isMock", false);
        result.put("dataSource", "JDK runtime, datasource validation and AI /health probe");
        result.put("generatedAt", LocalDateTime.now());
        result.put("os", osInfo(system));
        result.put("indicators", List.of(
                indicator("后端运行时长", formatDuration(system.uptimeMillis), "PID " + system.pid, "green"),
                indicator("JVM 内存", formatBytes(system.jvmUsedBytes) + " / " + formatBytes(system.jvmMaxBytes), system.jvmUsedPercent + "%", tone(system.jvmUsedPercent, 80, 90)),
                indicator("磁盘剩余", formatBytes(system.diskUsableBytes), "可用 " + system.diskFreePercent + "%", tone(100 - system.diskFreePercent, 80, 90)),
                indicator("数据库连接", database.ok ? "可用" : "异常", database.ok ? database.product : "连接失败", database.ok ? "green" : "red")
        ));
        result.put("trendSeries", trendSeries());
        result.put("alerts", alerts);
        result.put("unreadAlertCount", alerts.size());
        result.put("backendStatus", "第一版真实采集当前后端所在主机/JVM/磁盘，并探测数据库与 AI 服务连通性；历史留存和宿主机 agent 后续接入。");
        return result;
    }

    public PageData<Map<String, Object>> services(String auth, int pageNum, int pageSize) {
        requireAdmin(auth);
        SystemSnapshot system = systemSnapshot();
        DatabaseHealth database = databaseHealth();
        ServiceHealth ai = aiServiceHealth();
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(serviceRow("后端服务", healthStatus(tone(system.jvmUsedPercent, 80, 90)), system.pid,
                "CPU " + system.processCpuPercent + "% / MEM " + formatBytes(system.jvmUsedBytes),
                tone(system.jvmUsedPercent, 80, 90),
                "Spring Boot JVM 进程，运行于 " + system.osName + " " + system.osVersion));
        rows.add(serviceRow("数据库服务", database.ok ? "连接正常" : "连接异常", "-",
                database.ok ? "响应 " + database.latencyMs + " ms" : database.message,
                database.ok ? "green" : "red",
                database.product));
        rows.add(serviceRow("AI 服务", ai.ok ? "连接正常" : "连接异常", "-",
                ai.ok ? "HTTP " + ai.statusCode + " / " + ai.latencyMs + " ms" : ai.message,
                ai.ok ? "green" : "amber",
                aiServiceUrl + "/health"));
        return PageData.fromList(rows, Math.max(1, pageNum), Math.max(1, Math.min(pageSize, 100)));
    }

    private void requireAdmin(String auth) {
        User user = AuthSupport.requireUser(auth, users);
        AuthSupport.requireRole(user, "ADMIN");
    }

    private SystemSnapshot systemSnapshot() {
        Object osBean = ManagementFactory.getOperatingSystemMXBean();
        MemoryMXBean memoryBean = ManagementFactory.getMemoryMXBean();
        MemoryUsage heap = memoryBean.getHeapMemoryUsage();
        Runtime runtime = Runtime.getRuntime();

        long jvmMax = heap.getMax() > 0 ? heap.getMax() : runtime.maxMemory();
        long jvmUsed = Math.max(0, heap.getUsed());
        long totalMemory = longMetric(osBean, "getTotalMemorySize", "getTotalPhysicalMemorySize");
        long freeMemory = longMetric(osBean, "getFreeMemorySize", "getFreePhysicalMemorySize");
        DiskUsage disk = diskUsage();

        double cpuLoad = doubleMetric(osBean, "getCpuLoad", "getSystemCpuLoad") * 100;
        double processCpu = doubleMetric(osBean, "getProcessCpuLoad") * 100;
        if (cpuLoad < 0) cpuLoad = 0;
        if (processCpu < 0) processCpu = 0;

        return new SystemSnapshot(
                ProcessHandle.current().pid(),
                ManagementFactory.getRuntimeMXBean().getUptime(),
                ManagementFactory.getOperatingSystemMXBean().getName(),
                ManagementFactory.getOperatingSystemMXBean().getVersion(),
                ManagementFactory.getOperatingSystemMXBean().getArch(),
                round(cpuLoad),
                round(processCpu),
                jvmUsed,
                jvmMax,
                percent(jvmUsed, jvmMax),
                totalMemory,
                freeMemory,
                percent(totalMemory - freeMemory, totalMemory),
                disk.totalBytes,
                disk.usableBytes,
                percent(disk.usableBytes, disk.totalBytes)
        );
    }

    private DatabaseHealth databaseHealth() {
        long started = System.nanoTime();
        try (Connection connection = dataSource.getConnection()) {
            boolean valid = connection.isValid(2);
            long latencyMs = Duration.ofNanos(System.nanoTime() - started).toMillis();
            String product = connection.getMetaData().getDatabaseProductName();
            return new DatabaseHealth(valid, product == null ? "数据库" : product, latencyMs, valid ? "OK" : "连接校验失败");
        } catch (Exception ex) {
            long latencyMs = Duration.ofNanos(System.nanoTime() - started).toMillis();
            return new DatabaseHealth(false, "数据库", latencyMs, ex.getMessage() == null ? "连接异常" : ex.getMessage());
        }
    }

    private ServiceHealth aiServiceHealth() {
        long started = System.nanoTime();
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(aiServiceUrl + "/health"))
                    .timeout(Duration.ofSeconds(3))
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            long latencyMs = Duration.ofNanos(System.nanoTime() - started).toMillis();
            boolean ok = response.statusCode() >= 200 && response.statusCode() < 300;
            return new ServiceHealth(ok, response.statusCode(), latencyMs, ok ? "OK" : "HTTP " + response.statusCode());
        } catch (Exception ex) {
            long latencyMs = Duration.ofNanos(System.nanoTime() - started).toMillis();
            return new ServiceHealth(false, 0, latencyMs, ex.getMessage() == null ? "连接异常" : ex.getMessage());
        }
    }

    private List<Map<String, Object>> alerts(SystemSnapshot system, DatabaseHealth database, ServiceHealth ai) {
        List<Map<String, Object>> rows = new ArrayList<>();
        if (system.cpuPercent >= 90) {
            rows.add(alert("CRITICAL", "CPU 负载过高", "当前 CPU 负载 " + system.cpuPercent + "%，建议检查高占用进程。", "red"));
        } else if (system.cpuPercent >= 75) {
            rows.add(alert("WARNING", "CPU 负载偏高", "当前 CPU 负载 " + system.cpuPercent + "%，请持续观察。", "amber"));
        }
        if (system.jvmUsedPercent >= 90) {
            rows.add(alert("CRITICAL", "JVM 内存压力过高", "当前 JVM 堆内存使用率 " + system.jvmUsedPercent + "%。", "red"));
        } else if (system.jvmUsedPercent >= 80) {
            rows.add(alert("WARNING", "JVM 内存偏高", "当前 JVM 堆内存使用率 " + system.jvmUsedPercent + "%。", "amber"));
        }
        int diskUsedPercent = 100 - system.diskFreePercent;
        if (diskUsedPercent >= 90) {
            rows.add(alert("CRITICAL", "磁盘空间不足", "当前磁盘使用率 " + diskUsedPercent + "%，请清理日志或扩容。", "red"));
        } else if (diskUsedPercent >= 80) {
            rows.add(alert("WARNING", "磁盘空间偏高", "当前磁盘使用率 " + diskUsedPercent + "%。", "amber"));
        }
        if (!database.ok) {
            rows.add(alert("CRITICAL", "数据库连接异常", database.message, "red"));
        }
        if (!ai.ok) {
            rows.add(alert("WARNING", "AI 服务不可达", ai.message, "amber"));
        }
        return rows;
    }

    private static Map<String, Object> indicator(String title, String value, String status, String tone) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("title", title);
        row.put("value", value);
        row.put("status", status);
        row.put("tone", tone);
        return row;
    }

    private static Map<String, Object> serviceRow(String name, String status, Object pid, String resource, String tone, String detail) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", name);
        row.put("status", status);
        row.put("pid", pid);
        row.put("resource", resource);
        row.put("tone", tone);
        row.put("detail", detail);
        row.put("checkedAt", LocalDateTime.now());
        return row;
    }

    private static Map<String, Object> osInfo(SystemSnapshot system) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", safeText(system.osName, "未知系统"));
        row.put("version", safeText(system.osVersion, "-"));
        row.put("arch", safeText(system.osArch, "-"));
        return row;
    }

    private static Map<String, Object> alert(String level, String title, String detail, String tone) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("level", level);
        row.put("title", title);
        row.put("detail", detail);
        row.put("tone", tone);
        row.put("time", LocalDateTime.now().format(TIME_FORMATTER));
        return row;
    }

    private synchronized void appendSample(SystemSnapshot system) {
        Map<String, Object> sample = new LinkedHashMap<>();
        sample.put("time", LocalDateTime.now().format(TIME_FORMATTER));
        sample.put("cpu", system.cpuPercent);
        sample.put("memory", system.jvmUsedPercent);
        if (samples.size() >= SAMPLE_LIMIT) {
            samples.removeFirst();
        }
        samples.addLast(sample);
    }

    private synchronized List<Map<String, Object>> trendSeries() {
        return new ArrayList<>(samples);
    }

    private static DiskUsage diskUsage() {
        long total = 0;
        long usable = 0;
        File[] roots = File.listRoots();
        if (roots != null) {
            for (File root : roots) {
                total += Math.max(0, root.getTotalSpace());
                usable += Math.max(0, root.getUsableSpace());
            }
        }
        if (total == 0) {
            File root = new File(".").getAbsoluteFile();
            total = Math.max(0, root.getTotalSpace());
            usable = Math.max(0, root.getUsableSpace());
        }
        return new DiskUsage(total, usable);
    }

    private static long longMetric(Object bean, String... names) {
        for (String name : names) {
            Object value = invoke(bean, name);
            if (value instanceof Number number) {
                return Math.max(0, number.longValue());
            }
        }
        return 0;
    }

    private static double doubleMetric(Object bean, String... names) {
        for (String name : names) {
            Object value = invoke(bean, name);
            if (value instanceof Number number) {
                return number.doubleValue();
            }
        }
        return 0;
    }

    private static Object invoke(Object target, String methodName) {
        try {
            Method method = target.getClass().getMethod(methodName);
            return method.invoke(target);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static int percent(long numerator, long denominator) {
        if (denominator <= 0) return 0;
        return (int) Math.max(0, Math.min(100, Math.round(numerator * 100.0 / denominator)));
    }

    private static int round(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return 0;
        return (int) Math.max(0, Math.min(100, Math.round(value)));
    }

    private static String tone(int value, int warning, int critical) {
        if (value >= critical) return "red";
        if (value >= warning) return "amber";
        return "green";
    }

    private static String healthStatus(String tone) {
        return "red".equals(tone) ? "资源异常" : "amber".equals(tone) ? "资源受限" : "运行中";
    }

    private static String formatDuration(long millis) {
        long seconds = Math.max(0, millis / 1000);
        long days = seconds / 86400;
        long hours = (seconds % 86400) / 3600;
        long minutes = (seconds % 3600) / 60;
        if (days > 0) return days + "天" + hours + "小时";
        if (hours > 0) return hours + "小时" + minutes + "分";
        if (minutes > 0) return minutes + "分钟";
        return seconds + "秒";
    }

    private static String formatBytes(long bytes) {
        if (bytes <= 0) return "0 B";
        String[] units = {"B", "KB", "MB", "GB", "TB"};
        double value = bytes;
        int unit = 0;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        return String.format(Locale.ROOT, value >= 10 ? "%.0f %s" : "%.1f %s", value, units[unit]);
    }

    private static String stripTrailingSlash(String value) {
        if (value == null || value.isBlank()) return "http://localhost:8000";
        String normalized = value.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    private static String safeText(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private record SystemSnapshot(long pid, long uptimeMillis, String osName, String osVersion, String osArch,
                                  int cpuPercent, int processCpuPercent, long jvmUsedBytes, long jvmMaxBytes,
                                  int jvmUsedPercent, long totalMemoryBytes, long freeMemoryBytes,
                                  int memoryUsedPercent, long diskTotalBytes, long diskUsableBytes,
                                  int diskFreePercent) {
    }

    private record DatabaseHealth(boolean ok, String product, long latencyMs, String message) {
    }

    private record ServiceHealth(boolean ok, int statusCode, long latencyMs, String message) {
    }

    private record DiskUsage(long totalBytes, long usableBytes) {
    }
}
