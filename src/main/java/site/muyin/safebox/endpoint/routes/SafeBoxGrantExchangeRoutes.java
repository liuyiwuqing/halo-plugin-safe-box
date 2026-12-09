package site.muyin.safebox.endpoint.routes;

import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Mono;
import site.muyin.safebox.model.SafeBoxGrantExchange;
import site.muyin.safebox.service.SafeBoxGrantService;
import site.muyin.safebox.service.SafeBoxAttemptLimiter;
import site.muyin.safebox.util.SafeBoxCookieUtils;
import site.muyin.safebox.util.SafeBoxTokenService;
import site.muyin.safebox.util.SafeBoxUrls;

@Component
@RequiredArgsConstructor
public class SafeBoxGrantExchangeRoutes {
    private final SafeBoxGrantService grants;
    private final SafeBoxTokenService tokens;
    private final SafeBoxAttemptLimiter limiter;

    public Mono<ServerResponse> share(ServerRequest request) {
        request.exchange().getResponse().getHeaders().setCacheControl("no-store");
        request.exchange().getResponse().getHeaders().set("Referrer-Policy", "no-referrer");
        return request.formData().flatMap(form -> {
            var key = SafeBoxAttemptLimiter.clientKey(request.remoteAddress()) + ":share";
            limiter.attempt(key);
            return grants.exchangeShare(form.getFirst("name"), form.getFirst("token"))
                .flatMap(exchange -> {
                    limiter.success(key);
                    return respond(request, exchange, exchange.grant().getSpec().getPath());
                });
        });
    }

    public Mono<ServerResponse> code(ServerRequest request) {
        request.exchange().getResponse().getHeaders().setCacheControl("no-store");
        request.exchange().getResponse().getHeaders().set("Referrer-Policy", "no-referrer");
        return request.formData().flatMap(form -> {
            var key = SafeBoxAttemptLimiter.clientKey(request.remoteAddress()) + ":code";
            limiter.attempt(key);
            var path = form.getFirst("path");
            if (!org.springframework.util.StringUtils.hasText(path)) {
                return Mono.error(new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少资源路径"));
            }
            var location = SafeBoxUrls.protectedLocation(path);
            return grants.exchangeCode(location.getRawPath(), form.getFirst("code"))
                .flatMap(exchange -> {
                    limiter.success(key);
                    return respond(request, exchange, path);
                });
        });
    }

    private Mono<ServerResponse> respond(ServerRequest request, SafeBoxGrantExchange exchange, String path) {
        long ttl = exchange.grant().getSpec().getExpiresAt().getEpochSecond() - Instant.now().getEpochSecond();
        if (ttl <= 0) { return ServerResponse.status(HttpStatus.GONE).build(); }
        return tokens.issueGrant(exchange.rule(), exchange.grant().getMetadata().getName(), ttl)
            .flatMap(token -> ServerResponse.status(HttpStatus.SEE_OTHER)
                .header("Cache-Control", "no-store").header("Referrer-Policy", "no-referrer")
                .location(SafeBoxUrls.protectedLocation(path))
                .cookie(SafeBoxCookieUtils.build(request, tokens.grantCookieName(exchange.rule()), token, ttl))
                .build());
    }
}
