package com.example.aimatch.service.matching.v2;

import com.example.aimatch.service.match.SkillNormalizer;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

final class V2SkillRelationPolicy {
    private static final Set<String> CACHE_KEYS = Set.of(
            "cache", "缓存", "本地缓存", "热点缓存", "缓存能力", "缓存中间件");
    private static final Set<String> REDIS_UNSUPPORTED_BACKEND_KEYS = Set.of("java", "spring", "springboot");

    private V2SkillRelationPolicy() {
    }

    static SkillNormalizer.SkillRelation relation(String requiredSkill, String candidateSkill) {
        String requiredRaw = SkillNormalizer.normalizeKey(requiredSkill);
        String candidateRaw = SkillNormalizer.normalizeKey(candidateSkill);
        boolean requiredCache = CACHE_KEYS.contains(requiredRaw);
        boolean candidateCache = CACHE_KEYS.contains(candidateRaw);
        String requiredCanonicalKey = SkillNormalizer.canonicalKey(requiredSkill);
        String candidateCanonicalKey = SkillNormalizer.canonicalKey(candidateSkill);

        if (requiredCache) {
            if (candidateCache) {
                return relation(requiredRaw.equals(candidateRaw) ? SkillNormalizer.MatchType.EXACT : SkillNormalizer.MatchType.ALIAS,
                        1.0, "缓存", "缓存", SkillNormalizer.SkillFamily.CACHE, SkillNormalizer.SkillFamily.CACHE);
            }
            if ("redis".equals(candidateCanonicalKey)) {
                return relation(SkillNormalizer.MatchType.ALIAS, 1.0, "缓存", "Redis",
                        SkillNormalizer.SkillFamily.CACHE, SkillNormalizer.SkillFamily.CACHE);
            }
            if (REDIS_UNSUPPORTED_BACKEND_KEYS.contains(candidateCanonicalKey)) return none("缓存", candidateSkill);
        }

        if (!requiredCache && "redis".equals(requiredCanonicalKey)) {
            if (candidateCache) {
                return relation(SkillNormalizer.MatchType.RELATED, 0.4, "Redis", "缓存",
                        SkillNormalizer.SkillFamily.CACHE, SkillNormalizer.SkillFamily.CACHE);
            }
            if (REDIS_UNSUPPORTED_BACKEND_KEYS.contains(candidateCanonicalKey)) return none("Redis", candidateSkill);
        }
        return SkillNormalizer.relation(requiredSkill, candidateSkill);
    }

    static SkillNormalizer.SkillRelation relation(String requiredSkill, String candidateSkill,
                                                   FormulaProfile profile) {
        SkillNormalizer.SkillRelation base = relation(requiredSkill, candidateSkill);
        if (profile == null) return base;
        Double directed = profile.directedCoefficient(requiredSkill, candidateSkill);
        if (directed != null) {
            SkillNormalizer.MatchType type = directed <= 0 ? SkillNormalizer.MatchType.NONE
                    : base.type() == SkillNormalizer.MatchType.NONE ? SkillNormalizer.MatchType.RELATED : base.type();
            return relation(type, directed, base.requiredCanonical(), base.candidateCanonical(),
                    base.requiredFamily(), base.candidateFamily());
        }
        double coefficient = profile.relationCoefficient(base.type().name(), base.score());
        return relation(coefficient <= 0 ? SkillNormalizer.MatchType.NONE : base.type(), coefficient,
                base.requiredCanonical(), base.candidateCanonical(), base.requiredFamily(), base.candidateFamily());
    }

    static String canonical(String value) {
        return CACHE_KEYS.contains(SkillNormalizer.normalizeKey(value)) ? "缓存" : SkillNormalizer.canonical(value);
    }

    static SkillNormalizer.SkillFamily familyOf(String value) {
        return CACHE_KEYS.contains(SkillNormalizer.normalizeKey(value))
                ? SkillNormalizer.SkillFamily.CACHE : SkillNormalizer.familyOf(value);
    }

    static Collection<String> canonicalSkills() {
        LinkedHashSet<String> skills = new LinkedHashSet<>(SkillNormalizer.canonicalSkills());
        skills.add("缓存");
        return skills;
    }

    static boolean isKnownSkill(String value) {
        return CACHE_KEYS.contains(SkillNormalizer.normalizeKey(value)) || SkillNormalizer.isKnownSkill(value);
    }

    private static SkillNormalizer.SkillRelation none(String required, String candidate) {
        return relation(SkillNormalizer.MatchType.NONE, 0, required, canonical(candidate),
                familyOf(required), familyOf(candidate));
    }

    private static SkillNormalizer.SkillRelation relation(SkillNormalizer.MatchType type, double score,
                                                            String requiredCanonical, String candidateCanonical,
                                                            SkillNormalizer.SkillFamily requiredFamily,
                                                            SkillNormalizer.SkillFamily candidateFamily) {
        return new SkillNormalizer.SkillRelation(type, score, requiredCanonical, candidateCanonical,
                requiredFamily, candidateFamily);
    }
}
