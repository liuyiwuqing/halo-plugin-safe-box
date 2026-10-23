package site.muyin.safebox.filter;

import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import run.halo.app.plugin.ReactiveSettingFetcher;
import run.halo.app.security.AdditionalWebFilter;
import site.muyin.safebox.model.SafeBoxSetting;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.SafeBoxGrantService;
import site.muyin.safebox.service.SafeBoxRuleService;
import site.muyin.safebox.util.PathPatternMatcher;
import site.muyin.safebox.util.SafeBoxProtectedPaths;
import site.muyin.safebox.util.SafeBoxTokenService;
import site.muyin.safebox.util.SafeBoxUrls;

/**
 * 资源访问保护过滤器。
 *
 * @author Lywq
 * @since 1.0.0
 */
@Component
@RequiredArgsConstructor
public class SafeBoxProtectionWebFilter implements AdditionalWebFilter {

    private final ReactiveSettingFetcher settingFetcher;
    private final SafeBoxRuleService safeBoxRuleService;
    private final SafeBoxTokenService tokenService;
    private final PathPatternMatcher pathPatternMatcher;
    private final SafeBoxGrantService grantService;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        var path = exchange.getRequest().getURI().getRawPath();
        if (SafeBoxProtectedPaths.isBuiltInExcludedPath(pathPatternMatcher, path)) {
            return chain.filter(exchange);
        }
        return settingFetcher.fetch(SafeBoxSetting.GROUP, SafeBoxSetting.class)
            .defaultIfEmpty(SafeBoxSetting.defaults())
            .flatMap(setting -> {
                if (!setting.enabledOrDefault()) {
                    return chain.filter(exchange);
                }
                return safeBoxRuleService.findMatchedRule(path)
                    .flatMap(rule -> filterMatchedRule(exchange, chain, rule, path).thenReturn(Boolean.TRUE))
                    .switchIfEmpty(Mono.defer(() -> chain.filter(exchange).thenReturn(Boolean.FALSE)))
                    .then();
            });
    }

    private Mono<Void> filterMatchedRule(ServerWebExchange exchange, WebFilterChain chain, SafeBoxRule rule,
        String path) {
        exchange.getResponse().getHeaders().setCacheControl("private, no-store");
        exchange.getResponse().getHeaders().add("Vary", "Cookie");
        var cookie = exchange.getRequest().getCookies().getFirst(tokenService.cookieName(rule));
        var ticket = exchange.getRequest().getCookies().getFirst(tokenService.grantCookieName(rule));
        Mono<Boolean> passwordAccess = cookie == null ? Mono.just(false) : tokenService.verify(cookie.getValue(), rule);
        return passwordAccess.flatMap(valid -> {
            if (valid) { return chain.filter(exchange); }
            var method = exchange.getRequest().getMethod();
            var readable = HttpMethod.GET.equals(method) || HttpMethod.HEAD.equals(method);
            Mono<Boolean> grantAccess = ticket == null || !readable ? Mono.just(false)
                : tokenService.verifyGrant(ticket.getValue(), rule).flatMap(grant -> grant
                    .filter(name -> !"-".equals(name))
                    .map(name -> grantService.validate(name, rule, path)).orElseGet(() -> Mono.just(false)));
            return grantAccess.flatMap(allowed -> allowed ? chain.filter(exchange) : deny(exchange, path));
        });
    }

    private Mono<Void> deny(ServerWebExchange exchange, String path) {
        if (HttpMethod.GET.equals(exchange.getRequest().getMethod())
            || HttpMethod.HEAD.equals(exchange.getRequest().getMethod())) {
            return redirectToUnlockPage(exchange, path);
        }
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        exchange.getResponse().getHeaders().setContentType(MediaType.TEXT_PLAIN);
        var buffer = exchange.getResponse().bufferFactory()
            .wrap("SafeBox verification required".getBytes(StandardCharsets.UTF_8));
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    private Mono<Void> redirectToUnlockPage(ServerWebExchange exchange, String path) {
        var response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.empty();
        }
        response.setStatusCode(HttpStatus.SEE_OTHER);
        var query = exchange.getRequest().getURI().getRawQuery();
        var returnPath = query == null ? path : path + "?" + query;
        response.getHeaders().setLocation(SafeBoxUrls.unlockPageLocation(returnPath));
        return response.setComplete();
    }

    @Override
    public int getOrder() {
        return SecurityWebFiltersOrder.AUTHORIZATION.getOrder();
    }

}
