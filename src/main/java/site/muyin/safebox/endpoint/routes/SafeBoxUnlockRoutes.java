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
import site.muyin.safebox.util.SafeBoxTokenService;
import site.muyin.safebox.util.SafeBoxUrls;

/**
 * 受保护资源解锁公开路由。
 *
 * @author Lywq
 * @since 1.0.0
 */
@Component
@RequiredArgsConstructor
public class SafeBoxUnlockRoutes {

    private final SafeBoxRuleService safeBoxRuleService;
    private final SafeBoxTokenService tokenService;

    public Mono<ServerResponse> unlock(ServerRequest request) {
        return request.formData()
            .flatMap(formData -> {
                var path = formData.getFirst("path");
                var password = formData.getFirst("password");
                if (!StringUtils.hasText(path)) {
                    return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少资源路径"));
                }
                return safeBoxRuleService.findMatchedRule(path)
                    .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "没有匹配的保险箱规则")))
                    .flatMap(rule -> {
                        if (!safeBoxRuleService.verifyPassword(rule, password)) {
                            return ServerResponse.status(HttpStatus.SEE_OTHER)
                                .location(SafeBoxUrls.unlockPageLocation(path, "invalid-password"))
                                .build();
                        }
                        var ttl = rule.getSpec().getTtlSeconds();
                        var cookie = ResponseCookie.from(tokenService.cookieName(rule), tokenService.issue(rule, ttl))
                            .httpOnly(true)
                            .sameSite("Lax")
                            .path("/")
                            .maxAge(Duration.ofSeconds(ttl))
                            .secure("https".equals(request.uri().getScheme()))
                            .build();
                        return ServerResponse.status(HttpStatus.SEE_OTHER)
                            .location(SafeBoxUrls.protectedLocation(path))
                            .cookie(cookie)
                            .build();
                    });
            });
    }
}
