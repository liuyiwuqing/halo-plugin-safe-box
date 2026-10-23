package site.muyin.safebox.util;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriUtils;

/**
 * 路径匹配器，支持 Ant 风格通配符。
 *
 * @author Lywq
 * @since 1.0.0
 */
@Component
public class PathPatternMatcher {

    // Canonical paths encode reserved characters and UTF-8. A '?' still consumes one decoded character.
    private static final String ONE_SEGMENT_CHARACTER =
        "(?:%(?:C[2-F]|D[0-9A-F])%[89AB][0-9A-F]"
            + "|%E[0-9A-F](?:%[89AB][0-9A-F]){2}"
            + "|%F[0-4](?:%[89AB][0-9A-F]){3}|%[0-7][0-9A-F]|[^/%])";
    private static final String ANY_PATH_CHARACTERS = "(?:/|" + ONE_SEGMENT_CHARACTER + ")*";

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
        var includeDescendants = pattern.endsWith("/**");
        var wildcardPattern = includeDescendants ? pattern.substring(0, pattern.length() - 3) : pattern;
        var regex = new StringBuilder("^");
        for (var i = 0; i < wildcardPattern.length(); i++) {
            char current = wildcardPattern.charAt(i);
            if (current == '*') {
                boolean doubleStar = i + 1 < wildcardPattern.length() && wildcardPattern.charAt(i + 1) == '*';
                if (doubleStar) {
                    if (i > 0 && wildcardPattern.charAt(i - 1) == '/'
                        && i + 2 < wildcardPattern.length() && wildcardPattern.charAt(i + 2) == '/') {
                        regex.append("(?:").append(ANY_PATH_CHARACTERS).append("/)?");
                        i += 2;
                    } else {
                        regex.append(ANY_PATH_CHARACTERS);
                        i++;
                    }
                } else {
                    regex.append(ONE_SEGMENT_CHARACTER).append('*');
                }
                continue;
            }
            if (current == '?') {
                regex.append(ONE_SEGMENT_CHARACTER);
                continue;
            }
            if ("\\.[]{}()+-^$|".indexOf(current) >= 0) {
                regex.append('\\');
            }
            regex.append(current);
        }
        regex.append(includeDescendants ? "(?:/.*)?$" : "$");
        return regex.toString();
    }

    public static String normalizePattern(String pattern) {
        var result = new StringBuilder();
        for (var element : PathContainer.parsePath(normalizeRouteValue(pattern)).elements()) {
            if (element instanceof PathContainer.PathSegment segment) {
                var raw = segment.value().split(";", 2)[0];
                var literalStart = 0;
                for (var index = 0; index < raw.length(); index++) {
                    if (raw.charAt(index) == '*' || raw.charAt(index) == '?') {
                        result.append(encodeSegment(UriUtils.decode(raw.substring(literalStart, index),
                            StandardCharsets.UTF_8)));
                        result.append(raw.charAt(index));
                        literalStart = index + 1;
                    }
                }
                result.append(encodeSegment(UriUtils.decode(raw.substring(literalStart), StandardCharsets.UTF_8)));
            } else {
                result.append(element.value());
            }
        }
        return normalizeRouteValue(result.toString());
    }

    public static String normalizePath(String path) {
        var rawPath = normalizeRouteValue(stripQueryAndFragment(extractPath(path)));
        var result = new StringBuilder();
        for (var element : PathContainer.parsePath(rawPath).elements()) {
            result.append(element instanceof PathContainer.PathSegment segment
                ? encodeSegment(segment.valueToMatch()) : element.value());
        }
        return normalizeRouteValue(result.toString());
    }

    private static String encodeSegment(String segment) {
        // Keep encoded '/' inside its segment and preserve literal '*', ';', '?' across repeated normalization.
        return UriUtils.encodePathSegment(segment, StandardCharsets.UTF_8).replace("*", "%2A").replace(";", "%3B");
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
