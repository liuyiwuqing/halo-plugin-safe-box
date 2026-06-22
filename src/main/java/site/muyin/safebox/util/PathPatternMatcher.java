package site.muyin.safebox.util;

import java.net.URI;
import java.util.Collection;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 附件路径匹配器，支持 Ant 风格通配符。
 *
 * @author Lywq
 * @since 1.0.0
 */
@Component
public class PathPatternMatcher {

    public record PathPatternMatch(String pattern, int specificity) {
    }

    public boolean matchesAny(Collection<String> patterns, String path) {
        return findBestMatch(patterns, path).isPresent();
    }

    public Optional<PathPatternMatch> findBestMatch(Collection<String> patterns, String path) {
        if (patterns == null || patterns.isEmpty() || !StringUtils.hasText(path)) {
            return Optional.empty();
        }
        return patterns.stream()
            .filter(StringUtils::hasText)
            .map(pattern -> matchPattern(pattern, path))
            .flatMap(Optional::stream)
            .max((left, right) -> Integer.compare(left.specificity(), right.specificity()));
    }

    public boolean matches(String pattern, String path) {
        return matchPattern(pattern, path).isPresent();
    }

    public Optional<PathPatternMatch> matchPattern(String pattern, String path) {
        if (!StringUtils.hasText(pattern) || !StringUtils.hasText(path)) {
            return Optional.empty();
        }
        var normalizedPattern = normalizePattern(pattern);
        var normalizedPath = normalizePath(path);
        if (!Pattern.compile(toRegex(normalizedPattern)).matcher(normalizedPath).matches()) {
            return Optional.empty();
        }
        return Optional.of(new PathPatternMatch(normalizedPattern, specificity(normalizedPattern)));
    }

    private String toRegex(String pattern) {
        if ("/".equals(pattern) || "/**".equals(pattern)) {
            return "^/.*$";
        }
        if (!containsWildcard(pattern)) {
            return "^" + Pattern.quote(pattern) + "(?:/.*)?$";
        }
        if (pattern.endsWith("/**")) {
            var prefix = pattern.substring(0, pattern.length() - 3);
            return "^" + Pattern.quote(prefix) + "(?:/.*)?$";
        }
        var regex = new StringBuilder("^");
        for (var i = 0; i < pattern.length(); i++) {
            char current = pattern.charAt(i);
            if (current == '*') {
                boolean doubleStar = i + 1 < pattern.length() && pattern.charAt(i + 1) == '*';
                if (doubleStar) {
                    regex.append(".*");
                    i++;
                } else {
                    regex.append("[^/]*");
                }
                continue;
            }
            if (current == '?') {
                regex.append("[^/]");
                continue;
            }
            if ("\\.[]{}()+-^$|".indexOf(current) >= 0) {
                regex.append('\\');
            }
            regex.append(current);
        }
        regex.append("$");
        return regex.toString();
    }

    public static String normalizePattern(String pattern) {
        return normalizeRouteValue(pattern);
    }

    public static String normalizePath(String path) {
        var normalized = normalizeRouteValue(stripQueryAndFragment(extractPath(path)));
        return normalized;
    }

    private static String normalizeRouteValue(String value) {
        var normalized = value.trim().replaceAll("/{2,}", "/");
        normalized = normalized.startsWith("/") ? normalized : "/" + normalized;
        while (normalized.length() > 1 && normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    private static String stripQueryAndFragment(String path) {
        var queryIndex = path.indexOf('?');
        var fragmentIndex = path.indexOf('#');
        var endIndex = path.length();
        if (queryIndex >= 0) {
            endIndex = Math.min(endIndex, queryIndex);
        }
        if (fragmentIndex >= 0) {
            endIndex = Math.min(endIndex, fragmentIndex);
        }
        return path.substring(0, endIndex);
    }

    private static String extractPath(String value) {
        var trimmed = value.trim();
        try {
            var uri = URI.create(trimmed);
            if (uri.isAbsolute() || uri.getRawAuthority() != null) {
                return StringUtils.hasText(uri.getRawPath()) ? uri.getRawPath() : "/";
            }
        } catch (IllegalArgumentException ignored) {
            return trimmed;
        }
        return trimmed;
    }

    private static boolean containsWildcard(String pattern) {
        return pattern.indexOf('*') >= 0 || pattern.indexOf('?') >= 0;
    }

    private static int specificity(String pattern) {
        var wildcardCount = 0;
        var literalLength = 0;
        var segmentCount = 0;
        var inSegment = false;
        var effectivePattern = pattern.endsWith("/**")
            ? pattern.substring(0, pattern.length() - 3)
            : pattern;
        for (var i = 0; i < effectivePattern.length(); i++) {
            var current = effectivePattern.charAt(i);
            if (current == '*' || current == '?') {
                wildcardCount++;
                inSegment = false;
                continue;
            }
            if (current == '/') {
                inSegment = false;
                continue;
            }
            literalLength++;
            if (!inSegment) {
                segmentCount++;
                inSegment = true;
            }
        }
        return segmentCount * 1000 + literalLength - wildcardCount * 100;
    }
}
