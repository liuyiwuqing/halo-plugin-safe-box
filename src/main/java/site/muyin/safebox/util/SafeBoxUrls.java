package site.muyin.safebox.util;

import java.net.URI;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriComponentsBuilder;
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
            .queryParam("path", path);
        if (StringUtils.hasText(error)) {
            builder.queryParam("error", error);
        }
        return builder.build()
            .encode()
            .toUri();
    }

    public static URI attachmentLocation(String path) {
        return URI.create(PathPatternMatcher.normalizePath(path));
    }
}
