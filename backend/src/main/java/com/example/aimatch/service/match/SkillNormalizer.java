package com.example.aimatch.service.match;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class SkillNormalizer {
    private static final Map<String, String> ALIAS_MAP = new LinkedHashMap<>();
    private static final Map<String, String> DISPLAY_MAP = new LinkedHashMap<>();
    private static final Map<String, SkillFamily> FAMILY_MAP = new HashMap<>();
    private static final Set<String> RELATED_PAIRS = new HashSet<>();

    static {
        // Java 后端与主流框架
        alias("Java", "java", "java8", "java11", "java17", "jdk", "java programming", "java programing");
        alias("Spring", "spring");
        alias("Spring Boot", "springboot", "springboot2", "springboot3", "spring boot", "spring-boot", "spring_boot", "spring framework");
        alias("Spring MVC", "springmvc", "spring mvc", "spring-mvc", "spring_mvc");
        alias("Spring Cloud", "springcloud", "spring cloud", "spring-cloud");
        alias("MyBatis", "mybatis", "mybatis plus", "mybatisplus", "mybatis-plus", "mybatis_plus", "mybatisplus3");
        alias("MyBatis-Plus", "mybatisplus", "mybatis plus", "mybatis-plus", "mybatis_plus");
        alias("Maven", "maven");
        alias("JWT", "jwt", "json web token", "jsonwebtoken");
        alias("Git", "git", "github", "gitlab");
        alias("Go", "go", "golang");

        // 前端技能
        alias("Vue", "vue", "vue2", "vue3", "vue.js", "vuejs", "vue js");
        alias("Element Plus", "elementplus", "element plus", "element-plus", "element_plus", "elementui", "element ui", "element-ui");
        alias("JavaScript", "javascript", "js", "ecmascript", "es6", "es2015");
        alias("TypeScript", "typescript", "ts");
        alias("HTML", "html", "html5");
        alias("CSS", "css", "css3");
        alias("React", "react", "reactjs", "react.js");
        alias("Node.js", "node", "nodejs", "node.js");

        // 数据库与数据访问
        alias("SQL", "sql", "结构化查询语言");
        alias("MySQL", "mysql");
        alias("PostgreSQL", "postgresql", "postgres", "pg");
        alias("达梦数据库", "dameng", "dm", "dm8", "达梦", "达梦数据库");
        alias("Oracle", "oracle");
        alias("MongoDB", "mongodb", "mongo");

        // 中间件与基础设施
        alias("Redis", "redis", "cache", "缓存", "缓存中间件");
        alias("消息队列", "mq", "messagequeue", "message queue", "消息队列", "rabbitmq", "kafka", "rocketmq");
        alias("RabbitMQ", "rabbitmq");
        alias("Kafka", "kafka");
        alias("RocketMQ", "rocketmq");
        alias("Nacos", "nacos", "注册中心", "配置中心");
        alias("Nginx", "nginx", "web服务器", "web server");
        alias("Docker", "docker", "dockerfile", "docker-compose", "dockercompose");
        alias("Kubernetes", "kubernetes", "k8s");
        alias("Linux/国产操作系统", "linux", "centos", "ubuntu", "kylin", "银河麒麟", "麒麟系统", "国产操作系统");
        alias("CI/CD", "cicd", "ci/cd", "ci", "cd", "jenkins");

        // 业务能力与国产化/图数据库
        alias("RESTful 接口开发", "rest", "restful", "restfulapi", "restapi", "接口开发", "api开发", "api");
        alias("图数据库", "tugraph", "图数据库", "graphdatabase", "graph database");
        alias("Python", "python", "py");
        alias("机器学习", "机器学习", "machinelearning", "machine learning", "ml");
        alias("深度学习", "深度学习", "deeplearning", "deep learning", "dl");

        family(SkillFamily.JAVA_BACKEND, "Java", "Spring", "Spring Boot", "Spring MVC", "Spring Cloud", "MyBatis", "MyBatis-Plus", "Maven", "JWT", "RESTful 接口开发");
        family(SkillFamily.FRONTEND, "Vue", "Element Plus", "JavaScript", "TypeScript", "HTML", "CSS", "React", "Node.js");
        family(SkillFamily.DATABASE, "SQL", "MySQL", "PostgreSQL", "达梦数据库", "Oracle", "MongoDB");
        family(SkillFamily.CACHE, "Redis");
        family(SkillFamily.MESSAGE_QUEUE, "消息队列", "RabbitMQ", "Kafka", "RocketMQ");
        family(SkillFamily.DEVOPS, "Docker", "Kubernetes", "Linux/国产操作系统", "Nginx", "CI/CD", "Git");
        family(SkillFamily.AI, "Python", "机器学习", "深度学习", "图数据库");

        related("Java", "Spring Boot", "Spring MVC", "Spring Cloud", "MyBatis", "RESTful 接口开发");
        related("Spring", "Spring Boot", "Spring MVC", "Spring Cloud");
        related("Spring Boot", "Spring MVC", "Spring Cloud", "MyBatis", "Java", "RESTful 接口开发");
        related("JWT", "Java", "Spring Boot", "Spring MVC", "RESTful 接口开发");
        related("SQL", "MySQL", "PostgreSQL", "达梦数据库", "Oracle");
        related("MySQL", "PostgreSQL", "达梦数据库", "Oracle", "SQL");
        related("Redis", "Java", "Spring Boot");
        related("消息队列", "RabbitMQ", "Kafka", "RocketMQ", "Spring Boot");
        related("Docker", "Kubernetes", "Linux/国产操作系统", "Nginx", "CI/CD");
        related("Vue", "JavaScript", "TypeScript", "HTML", "CSS", "Element Plus");
        related("RESTful 接口开发", "Java", "Spring Boot", "Spring MVC", "Node.js");
        related("达梦数据库", "MySQL", "PostgreSQL", "SQL");
        related("图数据库", "Python", "机器学习");
    }

    private SkillNormalizer() {
    }

    public static String normalizeKey(String value) {
        if (value == null) return "";
        String normalized = value.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        normalized = normalized.replaceAll("[-_./\\\\]", "");
        normalized = normalized.replaceAll("(?<=[a-z\\u4e00-\\u9fa5])(?:v)?\\d+$", "");
        return normalized;
    }

    public static String canonical(String value) {
        String key = normalizeKey(value);
        if (key.isBlank()) return "";
        return ALIAS_MAP.getOrDefault(key, displayNameFromKey(key));
    }

    public static String canonicalKey(String value) {
        return normalizeKey(canonical(value));
    }

    public static Collection<String> canonicalSkills() {
        return DISPLAY_MAP.values();
    }

    public static SkillFamily familyOf(String value) {
        String key = canonicalKey(value);
        return FAMILY_MAP.getOrDefault(key, SkillFamily.UNKNOWN);
    }

    public static SkillRelation relation(String requiredSkill, String candidateSkill) {
        String requiredRawKey = normalizeKey(requiredSkill);
        String candidateRawKey = normalizeKey(candidateSkill);
        String requiredCanonical = canonical(requiredSkill);
        String candidateCanonical = canonical(candidateSkill);
        String requiredKey = normalizeKey(requiredCanonical);
        String candidateKey = normalizeKey(candidateCanonical);
        SkillFamily requiredFamily = familyOf(requiredCanonical);
        SkillFamily candidateFamily = familyOf(candidateCanonical);

        if (requiredKey.isBlank() || candidateKey.isBlank()) {
            return new SkillRelation(MatchType.NONE, 0, requiredCanonical, candidateCanonical, requiredFamily, candidateFamily);
        }
        if (requiredRawKey.equals(candidateRawKey) && !requiredRawKey.isBlank()) {
            return new SkillRelation(MatchType.EXACT, 1.0, requiredCanonical, candidateCanonical, requiredFamily, candidateFamily);
        }
        if (requiredKey.equals(candidateKey)) {
            return new SkillRelation(MatchType.ALIAS, 1.0, requiredCanonical, candidateCanonical, requiredFamily, candidateFamily);
        }
        if (containsEither(requiredKey, candidateKey) && sameOrKnownFamily(requiredFamily, candidateFamily)) {
            return new SkillRelation(MatchType.FAMILY, 0.7, requiredCanonical, candidateCanonical, requiredFamily, candidateFamily);
        }
        if (requiredFamily != SkillFamily.UNKNOWN && requiredFamily == candidateFamily && transferableFamily(requiredFamily)) {
            return new SkillRelation(MatchType.FAMILY, 0.7, requiredCanonical, candidateCanonical, requiredFamily, candidateFamily);
        }
        if (isRelated(requiredKey, candidateKey)) {
            return new SkillRelation(MatchType.RELATED, 0.4, requiredCanonical, candidateCanonical, requiredFamily, candidateFamily);
        }
        return new SkillRelation(MatchType.NONE, 0, requiredCanonical, candidateCanonical, requiredFamily, candidateFamily);
    }

    public static boolean isKnownSkill(String value) {
        return DISPLAY_MAP.containsKey(canonicalKey(value));
    }

    private static void alias(String displayName, String... aliases) {
        String canonicalKey = normalizeKey(displayName);
        DISPLAY_MAP.put(canonicalKey, displayName);
        ALIAS_MAP.put(canonicalKey, displayName);
        for (String alias : aliases) {
            ALIAS_MAP.put(normalizeKey(alias), displayName);
        }
    }

    private static void family(SkillFamily family, String... displayNames) {
        for (String displayName : displayNames) {
            FAMILY_MAP.put(canonicalKey(displayName), family);
        }
    }

    private static void related(String source, String... targets) {
        List<String> skills = new ArrayList<>();
        skills.add(source);
        skills.addAll(Arrays.asList(targets));
        for (int i = 0; i < skills.size(); i++) {
            for (int j = i + 1; j < skills.size(); j++) {
                String a = canonicalKey(skills.get(i));
                String b = canonicalKey(skills.get(j));
                RELATED_PAIRS.add(pairKey(a, b));
            }
        }
    }

    private static boolean isRelated(String a, String b) {
        return RELATED_PAIRS.contains(pairKey(a, b));
    }

    private static String pairKey(String a, String b) {
        return a.compareTo(b) <= 0 ? a + "|" + b : b + "|" + a;
    }

    private static boolean containsEither(String a, String b) {
        return a.length() >= 3 && b.length() >= 3 && (a.contains(b) || b.contains(a));
    }

    private static boolean sameOrKnownFamily(SkillFamily a, SkillFamily b) {
        return a != SkillFamily.UNKNOWN && a == b;
    }

    private static boolean transferableFamily(SkillFamily family) {
        return family == SkillFamily.JAVA_BACKEND || family == SkillFamily.DATABASE || family == SkillFamily.DEVOPS;
    }

    private static String displayNameFromKey(String key) {
        return DISPLAY_MAP.getOrDefault(key, key);
    }

    public enum MatchType {
        EXACT, ALIAS, FAMILY, RELATED, NONE
    }

    public enum SkillFamily {
        JAVA_BACKEND, FRONTEND, DATABASE, CACHE, MESSAGE_QUEUE, DEVOPS, AI, UNKNOWN
    }

    public record SkillRelation(
            MatchType type,
            double score,
            String requiredCanonical,
            String candidateCanonical,
            SkillFamily requiredFamily,
            SkillFamily candidateFamily
    ) {
    }
}
