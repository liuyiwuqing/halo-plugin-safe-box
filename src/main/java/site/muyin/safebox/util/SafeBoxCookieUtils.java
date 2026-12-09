package site.muyin.safebox.util;

import java.time.Duration;
import org.springframework.http.ResponseCookie;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.server.ServerWebExchange;

/**
 * 保险箱认证 Cookie 的统一构建入口。
 */
public final class SafeBoxCookieUtils {

    private SafeBoxCookieUtils() {
    }

    public static ResponseCookie build(ServerRequest request, String name, String value, long ttl) {
        return build(request.uri().getScheme(), name, value, ttl);
    }

    public static ResponseCookie build(ServerWebExchange exchange, String name, String value, long ttl) {
        return build(exchange.getRequest().getURI().getScheme(), name, value, ttl);
    }

    private static ResponseCookie build(String scheme, String name, String value, long ttl) {
        return ResponseCookie.from(name, value).httpOnly(true).sameSite("Lax").path("/")
            .maxAge(Duration.ofSeconds(ttl)).secure("https".equalsIgnoreCase(scheme)).build();
    }
}
