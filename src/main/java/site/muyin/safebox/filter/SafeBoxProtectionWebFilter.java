package site.muyin.safebox.filter;

import static site.muyin.safebox.constant.SafeBoxConstants.INVALID_PASSWORD_ERROR;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import run.halo.app.plugin.ReactiveSettingFetcher;
import run.halo.app.security.AdditionalWebFilter;
import site.muyin.safebox.model.SafeBoxSetting;
import site.muyin.safebox.model.SafeBoxSkipAuthSetting;
import site.muyin.safebox.model.SafeBoxUrlPwdSetting;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.SafeBoxAttemptLimiter;
import site.muyin.safebox.service.SafeBoxGrantService;
import site.muyin.safebox.service.SafeBoxRuleService;
import site.muyin.safebox.service.SafeBoxSkipVerifyService;
import site.muyin.safebox.service.SafeBoxUrlPwdService;
import site.muyin.safebox.util.PathPatternMatcher;
import site.muyin.safebox.util.SafeBoxCookieUtils;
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
    private final SafeBoxSkipVerifyService skipVerifyService;
    private final SafeBoxUrlPwdService urlPwdService;
    private final SafeBoxAttemptLimiter limiter;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        var path = exchange.getRequest().getURI().getRawPath();
        if (SafeBoxProtectedPaths.isBuiltInExcludedPath(pathPatternMatcher, path)) {
            return chain.filter(exchange);
        }
        return Mono.zip(
                settingFetcher.fetch(SafeBoxSetting.GROUP, SafeBoxSetting.class)
                    .defaultIfEmpty(SafeBoxSetting.defaults()),
                settingFetcher.fetch(SafeBoxSkipAuthSetting.GROUP, SafeBoxSkipAuthSetting.class)
                    .defaultIfEmpty(SafeBoxSkipAuthSetting.defaults()),
                settingFetcher.fetch(SafeBoxUrlPwdSetting.GROUP, SafeBoxUrlPwdSetting.class)
                    .defaultIfEmpty(SafeBoxUrlPwdSetting.defaults()))
            .flatMap(settings -> {
                var setting = settings.getT1();
                var skipAuth = settings.getT2();
                var urlPwd = settings.getT3();
                if (!setting.enabledOrDefault()) {
                    return chain.filter(exchange);
                }
                var canSkip = skipVerifyService.currentUsername(exchange)
                    .flatMap(username -> skipVerifyService.canSkipPasswordVerify(skipAuth, username))
                    .onErrorReturn(false)
                    .cache();
                return safeBoxRuleService.findMatchedRule(path)
                    .flatMap(rule -> filterMatchedRule(exchange, chain, rule, path, setting, urlPwd, canSkip)
                        .thenReturn(Boolean.TRUE))
                    .switchIfEmpty(Mono.defer(() -> chain.filter(exchange).thenReturn(Boolean.FALSE)))
                    .then();
            });
    }

    private Mono<Void> filterMatchedRule(ServerWebExchange exchange, WebFilterChain chain, SafeBoxRule rule,
        String path, SafeBoxSetting setting, SafeBoxUrlPwdSetting urlPwd, Mono<Boolean> canSkip) {
        exchange.getResponse().getHeaders().setCacheControl("private, no-store");
        exchange.getResponse().getHeaders().add("Vary", "Cookie");
        var urlPwdKey = urlPwd.keyOrDefault();
        if (urlPwd.enabledOrDefault()) {
            var pwd = exchange.getRequest().getQueryParams().getFirst(urlPwdKey);
            if (StringUtils.hasText(pwd)) {
                // 先处理 URL 密码，以便把密码参数从最终地址中清除。
                return handleUrlPassword(exchange, rule, path, setting, urlPwdKey, pwd, canSkip);
            }
        }
        return canSkip.flatMap(allowed -> allowed ? chain.filter(exchange)
            : verifyAccess(exchange, chain, rule, path));
    }

    private Mono<Void> verifyAccess(ServerWebExchange exchange, WebFilterChain chain, SafeBoxRule rule,
        String path) {
        var cookie = exchange.getRequest().getCookies().getFirst(tokenService.cookieName(rule));
        var ticket = exchange.getRequest().getCookies().getFirst(tokenService.grantCookieName(rule));
        Mono<Boolean> passwordAccess = cookie == null ? Mono.just(false) : tokenService.verify(cookie.getValue(), rule);
        return passwordAccess.flatMap(valid -> {
            if (valid) {
                return chain.filter(exchange);
            }
            var readable = isReadable(exchange.getRequest().getMethod());
            Mono<Boolean> grantAccess = ticket == null || !readable ? Mono.just(false)
                : tokenService.verifyGrant(ticket.getValue(), rule).flatMap(grant -> grant
                    .filter(name -> !"-".equals(name))
                    .map(name -> grantService.validate(name, rule, path)).orElseGet(() -> Mono.just(false)));
            return grantAccess.flatMap(allowed -> allowed ? chain.filter(exchange) : deny(exchange, path));
        });
    }

    private Mono<Void> handleUrlPassword(ServerWebExchange exchange, SafeBoxRule rule, String path,
        SafeBoxSetting setting, String urlPwdKey, String password, Mono<Boolean> canSkip) {
        var request = exchange.getRequest();
        var cleaned = SafeBoxUrls.stripQueryParam(path, request.getURI().getRawQuery(), urlPwdKey);
        if (!isReadable(request.getMethod())) {
            return deny(exchange, cleaned);
        }
        var key = SafeBoxAttemptLimiter.clientKey(request.getRemoteAddress())
            + ":password:" + rule.getMetadata().getName();
        limiter.attempt(key);
        var ruleName = rule.getMetadata().getName();
        var configuredVersion = rule.getSpec().getAccessVersion();
        var accessVersion = configuredVersion == null || configuredVersion.isBlank()
            ? "legacy" : configuredVersion;
        // 凭据由当前签名密钥签发，绑定规则名、密码哈希与授权版本，任一变化即失效。
        return safeBoxRuleService.passwordHash(rule)
            .flatMap(hash -> urlPwdService.verify(password, ruleName, hash, accessVersion)
                .flatMap(valid -> valid
                    ? grantUrlPasswordAccess(exchange, rule, setting, cleaned, key)
                    : urlPasswordFailure(exchange, cleaned, canSkip)))
            .switchIfEmpty(Mono.defer(() -> urlPasswordFailure(exchange, cleaned, canSkip)));
    }

    /** 凭据无效时：有跳过权限的已登录用户直接放行（并去掉密码参数），否则回解锁页。 */
    private Mono<Void> urlPasswordFailure(ServerWebExchange exchange, String cleaned, Mono<Boolean> canSkip) {
        return canSkip.flatMap(allowed -> allowed
            ? redirect(exchange, SafeBoxUrls.protectedLocation(cleaned))
            : redirect(exchange, SafeBoxUrls.unlockPageLocation(cleaned, INVALID_PASSWORD_ERROR)));
    }

    private Mono<Void> grantUrlPasswordAccess(ServerWebExchange exchange, SafeBoxRule rule,
        SafeBoxSetting setting, String cleaned, String key) {
        limiter.success(key);
        var ttl = ttl(rule, setting);
        return tokenService.issue(rule, ttl).flatMap(token -> {
            exchange.getResponse().addCookie(
                SafeBoxCookieUtils.build(exchange, tokenService.cookieName(rule), token, ttl));
            return redirect(exchange, SafeBoxUrls.protectedLocation(cleaned));
        });
    }

    private Mono<Void> deny(ServerWebExchange exchange, String path) {
        if (isReadable(exchange.getRequest().getMethod())) {
            return redirectToUnlockPage(exchange, path);
        }
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        exchange.getResponse().getHeaders().setContentType(MediaType.TEXT_PLAIN);
        var buffer = exchange.getResponse().bufferFactory()
            .wrap("SafeBox verification required".getBytes(StandardCharsets.UTF_8));
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    private Mono<Void> redirectToUnlockPage(ServerWebExchange exchange, String path) {
        var query = exchange.getRequest().getURI().getRawQuery();
        var returnPath = query == null ? path : path + "?" + query;
        return redirect(exchange, SafeBoxUrls.unlockPageLocation(returnPath));
    }

    private Mono<Void> redirect(ServerWebExchange exchange, URI location) {
        var response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.empty();
        }
        response.setStatusCode(HttpStatus.SEE_OTHER);
        response.getHeaders().setLocation(location);
        response.getHeaders().setCacheControl("private, no-store");
        response.getHeaders().set("Referrer-Policy", "no-referrer");
        return response.setComplete();
    }

    private static boolean isReadable(HttpMethod method) {
        return HttpMethod.GET.equals(method) || HttpMethod.HEAD.equals(method);
    }

    private static long ttl(SafeBoxRule rule, SafeBoxSetting setting) {
        var configured = rule.getSpec().getTtlSeconds();
        return configured == null || configured < 60 ? setting.defaultTtlSecondsOrDefault() : configured;
    }

    @Override
    public int getOrder() {
        return SecurityWebFiltersOrder.AUTHORIZATION.getOrder();
    }

}
