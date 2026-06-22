package site.muyin.safebox.util;

import java.util.Collection;
import java.util.List;
import site.muyin.safebox.model.SafeBoxRuleTargetType;

/**
 * 保险箱路径保护边界。
 *
 * @author Lywq
 * @since 1.0.0
 */
public final class SafeBoxProtectedPaths {

    public static final String ATTACHMENT_PATH_PREFIX = "/upload";

    public static final List<String> BUILT_IN_EXCLUDE_PATH_PATTERNS = List.of(
        "/safebox/**",
        "/apis/**",
        "/console/**",
        "/uc/**",
        "/login",
        "/logout",
        "/oauth2/**",
        "/actuator/**",
        "/plugins/**",
        "/themes/**",
        "/assets/**"
    );

    private SafeBoxProtectedPaths() {
    }

    public static boolean isAttachmentPath(String path) {
        if (path == null || path.isBlank()) {
            return false;
        }
        var normalizedPath = PathPatternMatcher.normalizePath(path);
        return ATTACHMENT_PATH_PREFIX.equals(normalizedPath)
            || normalizedPath.startsWith(ATTACHMENT_PATH_PREFIX + "/");
    }

    public static boolean isBuiltInExcludedPath(PathPatternMatcher matcher, String path) {
        return matcher.matchesAny(BUILT_IN_EXCLUDE_PATH_PATTERNS, path);
    }

    public static boolean isProtectedPathForTarget(PathPatternMatcher matcher,
        SafeBoxRuleTargetType targetType, String path) {
        return switch (SafeBoxRuleTargetType.orDefault(targetType)) {
            case ATTACHMENT -> isAttachmentPath(path);
            case ROUTE, SITE -> !isBuiltInExcludedPath(matcher, path);
        };
    }

    public static boolean isExcludedByRule(PathPatternMatcher matcher, Collection<String> excludePatterns,
        String path) {
        return matcher.matchesAny(excludePatterns, path);
    }
}
