package site.muyin.safebox.util;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;
import site.muyin.safebox.constant.SafeBoxConstants;

/**
 * 保险箱公开访问地址工具。
 *
 * @author Lywq
 * @since 1.0.0
 */
public final class SafeBoxUrls {

    private SafeBoxUrls() {
    }

    public static URI unlockPageLocation(String path) {
        return unlockPageLocation(path, null);
    }

    public static URI unlockPageLocation(String path, String error) {
        var builder = UriComponentsBuilder.fromPath(SafeBoxConstants.PUBLIC_UNLOCK_PAGE_PATH)
            .queryParam("path", encodeQueryValue(path));
        if (StringUtils.hasText(error)) {
            builder.queryParam("error", encodeQueryValue(error));
        }
        return builder.build(true)
            .toUri();
    }

    public static URI protectedLocation(String path) {
        try {
            if (!StringUtils.hasText(path)) {
                throw new IllegalArgumentException("Missing path");
            }
            var source = URI.create(path.trim());
            if (source.isOpaque() || (source.getScheme() != null
                && !"http".equalsIgnoreCase(source.getScheme()) && !"https".equalsIgnoreCase(source.getScheme()))
                || containsUnsafeCharacters(source.getPath()) || containsUnsafeCharacters(source.getQuery())) {
                throw new IllegalArgumentException("Unsafe redirect");
            }
            var rawPath = StringUtils.hasText(source.getRawPath()) ? source.getRawPath() : "/";
            // Matching canonicalizes segments, while navigation must retain matrix parameters and raw encoding.
            var target = "/" + rawPath.replaceFirst("^/+", "");
            if (source.getRawQuery() != null) {
                target += "?" + source.getRawQuery();
            }
            // Only a local absolute path is returned, even when a submitted URL contains an authority.
            return URI.create(target);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "资源回跳地址无效", e);
        }
    }

    private static String encodeQueryValue(String value) {
        // Form/query decoding treats '+' as a space; preserve literal plus signs in the return URL.
        return UriUtils.encodeQueryParam(value, StandardCharsets.UTF_8).replace("+", "%2B");
    }

    private static boolean containsUnsafeCharacters(String value) {
        return value != null && value.chars().anyMatch(character -> character < 32 || character == 127
            || character == '\\');
    }
}
