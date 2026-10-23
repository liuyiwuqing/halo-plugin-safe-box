package site.muyin.safebox.endpoint.routes;

import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import site.muyin.safebox.service.SafeBoxRuleService;
import site.muyin.safebox.service.SafeBoxAttemptLimiter;
import site.muyin.safebox.util.SafeBoxTokenService;
import site.muyin.safebox.util.SafeBoxUrls;

@Component
@RequiredArgsConstructor
public class SafeBoxUnlockRoutes {
    private final SafeBoxRuleService safeBoxRuleService;
    private final SafeBoxTokenService tokenService;
    private final SafeBoxAttemptLimiter limiter;

    public Mono<ServerResponse> unlock(ServerRequest request) {
        return request.formData().flatMap(form -> {
            var path = form.getFirst("path");
            if (!StringUtils.hasText(path)) {
                return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少资源路径"));
            }
            SafeBoxUrls.protectedLocation(path);
            return safeBoxRuleService.findMatchedRule(path)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "没有匹配的保险箱规则")))
                .flatMap(rule -> {
                    var key = clientKey(request) + ":password:" + rule.getMetadata().getName();
                    limiter.attempt(key);
                    return safeBoxRuleService.verifyPassword(rule, form.getFirst("password")).flatMap(valid -> {
                        if (!valid) {
                            return ServerResponse.status(HttpStatus.SEE_OTHER).header("Cache-Control", "no-store")
                                .location(SafeBoxUrls.unlockPageLocation(path, "invalid-password")).build();
                        }
                        limiter.success(key);
                        var ttl = rule.getSpec().getTtlSeconds();
                        return tokenService.issue(rule, ttl).flatMap(token -> ServerResponse.status(HttpStatus.SEE_OTHER)
                            .header("Cache-Control", "no-store")
                            .location(SafeBoxUrls.protectedLocation(path))
                            .cookie(cookie(request, tokenService.cookieName(rule), token, ttl)).build());
                    });
                });
        });
    }

    public Mono<ServerResponse> logout(ServerRequest request) {
        return request.formData().flatMap(form -> {
            var path = form.getFirst("path");
            if (!StringUtils.hasText(path)) {
                return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少资源路径"));
            }
            return safeBoxRuleService.findMatchedRule(path)
                .flatMap(rule -> ServerResponse.status(HttpStatus.SEE_OTHER)
                    .header("Cache-Control", "no-store").location(SafeBoxUrls.unlockPageLocation(path))
                    .cookie(cookie(request, tokenService.cookieName(rule), "", 0))
                    .cookie(cookie(request, tokenService.grantCookieName(rule), "", 0)).build())
                .switchIfEmpty(ServerResponse.notFound().build());
        });
    }

    static ResponseCookie cookie(ServerRequest request, String name, String value, long ttl) {
        return ResponseCookie.from(name, value).httpOnly(true).sameSite("Lax").path("/")
            .maxAge(Duration.ofSeconds(ttl)).secure("https".equals(request.uri().getScheme())).build();
    }

    static String clientKey(ServerRequest request) {
        return request.remoteAddress().map(address -> address.getAddress() == null
            ? address.getHostString() : address.getAddress().getHostAddress()).orElse("unknown");
    }
}
