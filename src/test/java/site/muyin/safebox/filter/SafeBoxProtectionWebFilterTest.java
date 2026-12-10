package site.muyin.safebox.filter;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import run.halo.app.extension.Metadata;
import run.halo.app.plugin.ReactiveSettingFetcher;
import site.muyin.safebox.model.SafeBoxSetting;
import site.muyin.safebox.model.SafeBoxSkipAuthSetting;
import site.muyin.safebox.model.SafeBoxUrlPwdSetting;
import site.muyin.safebox.model.SafeBoxRuleTargetType;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.SafeBoxAttemptLimiter;
import site.muyin.safebox.service.SafeBoxGrantService;
import site.muyin.safebox.service.SafeBoxRuleService;
import site.muyin.safebox.service.SafeBoxSkipVerifyService;
import site.muyin.safebox.service.SafeBoxUrlPwdService;
import site.muyin.safebox.util.PathPatternMatcher;
import site.muyin.safebox.util.SafeBoxTokenService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static site.muyin.safebox.constant.SafeBoxConstants.PUBLIC_UNLOCK_PAGE_PATH;

class SafeBoxProtectionWebFilterTest {

    @ParameterizedTest
    @ValueSource(strings = {
        "/login",
        "/apis/console.safebox.muyin.site/v1alpha1/rules/list",
        "/safebox/unlock",
        "/console",
        "/uc",
        "/plugins/PluginSafeBox/assets/main.js"
    })
    void builtInExcludedRequestShouldBypassRuleMatching(String path) {
        var settingFetcher = Mockito.mock(ReactiveSettingFetcher.class);
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        var filter = filter(settingFetcher, ruleService);
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get(path).build());
        var chainInvoked = new AtomicBoolean(false);

        filter.filter(exchange, next -> {
            chainInvoked.set(true);
            return Mono.empty();
        }).block();

        assertThat(chainInvoked).isTrue();
        verifyNoInteractions(settingFetcher, ruleService);
    }

    @Test
    void attachmentRequestShouldStillUseRuleMatchingForLegacyAttachmentRules() {
        var settingFetcher = Mockito.mock(ReactiveSettingFetcher.class);
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        var filter = filter(settingFetcher, ruleService);
        var exchange = MockServerWebExchange.from(MockServerHttpRequest
            .get("/upload/private/report.pdf")
            .build());
        var chainInvoked = new AtomicBoolean(false);
        stubSettings(settingFetcher, SafeBoxSetting.defaults(), SafeBoxSkipAuthSetting.defaults(),
            SafeBoxUrlPwdSetting.defaults());
        Mockito.when(ruleService.findMatchedRule("/upload/private/report.pdf"))
            .thenReturn(Mono.empty());

        filter.filter(exchange, next -> {
            chainInvoked.set(true);
            return Mono.empty();
        }).block();

        assertThat(chainInvoked).isTrue();
        verify(settingFetcher).fetch(SafeBoxSetting.GROUP, SafeBoxSetting.class);
        verify(ruleService).findMatchedRule("/upload/private/report.pdf");
    }

    @Test
    void routeRequestShouldUseRuleMatching() {
        var settingFetcher = Mockito.mock(ReactiveSettingFetcher.class);
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        var filter = filter(settingFetcher, ruleService);
        var exchange = MockServerWebExchange.from(MockServerHttpRequest
            .get("/private-page")
            .build());
        var chainInvoked = new AtomicBoolean(false);
        stubSettings(settingFetcher, SafeBoxSetting.defaults(), SafeBoxSkipAuthSetting.defaults(),
            SafeBoxUrlPwdSetting.defaults());
        Mockito.when(ruleService.findMatchedRule("/private-page"))
            .thenReturn(Mono.empty());

        filter.filter(exchange, next -> {
            chainInvoked.set(true);
            return Mono.empty();
        }).block();

        assertThat(chainInvoked).isTrue();
        verify(settingFetcher).fetch(SafeBoxSetting.GROUP, SafeBoxSetting.class);
        verify(ruleService).findMatchedRule("/private-page");
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "HEAD"})
    void protectedRequestShouldRedirectToFixedUnlockPageWithoutInvokingHandler(String methodName) {
        var settingFetcher = Mockito.mock(ReactiveSettingFetcher.class);
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        var filter = filter(settingFetcher, ruleService);
        var rule = rule("private-page", SafeBoxRuleTargetType.ROUTE, "/private-page");
        var exchange = MockServerWebExchange.from(MockServerHttpRequest
            .method(HttpMethod.valueOf(methodName), "/private-page")
            .build());
        var handlerInvoked = new AtomicBoolean(false);
        stubSettings(settingFetcher, SafeBoxSetting.defaults(), SafeBoxSkipAuthSetting.defaults(),
            SafeBoxUrlPwdSetting.defaults());
        Mockito.when(ruleService.findMatchedRule("/private-page")).thenReturn(Mono.just(rule));

        filter.filter(exchange, next -> {
            handlerInvoked.set(true);
            next.getResponse().getHeaders().setContentType(MediaType.valueOf("image/svg+xml"));
            var buffer = next.getResponse().bufferFactory()
                .wrap("<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes(StandardCharsets.UTF_8));
            return next.getResponse().writeWith(Mono.just(buffer));
        }).block();

        assertThat(handlerInvoked).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SEE_OTHER);
        assertThat(exchange.getResponse().getHeaders().getLocation()).hasPath(PUBLIC_UNLOCK_PAGE_PATH);
        assertThat(exchange.getResponse().getHeaders().getLocation().getRawQuery())
            .contains("path=/private-page");
        assertThat(exchange.getResponse().getBodyAsString().block()).isEmpty();
    }

    @Test
    void protectedRequestShouldMatchOnlyPathAndPreserveReturnQuery() {
        var settingFetcher = Mockito.mock(ReactiveSettingFetcher.class);
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        stubSettings(settingFetcher, SafeBoxSetting.defaults(), SafeBoxSkipAuthSetting.defaults(),
            SafeBoxUrlPwdSetting.defaults());
        Mockito.when(ruleService.findMatchedRule("/private-page"))
            .thenReturn(Mono.just(rule("private-page", SafeBoxRuleTargetType.ROUTE, "/private-page")));
        var exchange = MockServerWebExchange.from(MockServerHttpRequest
            .get("/private-page?page=2&q=a+b&download=1").build());

        filter(settingFetcher, ruleService).filter(exchange, next -> Mono.error(new AssertionError("未解锁")))
            .block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SEE_OTHER);
        var query = exchange.getResponse().getHeaders().getLocation().getRawQuery();
        assertThat(URLDecoder.decode(query.substring("path=".length()), StandardCharsets.UTF_8))
            .isEqualTo("/private-page?page=2&q=a+b&download=1");
    }

    @Test
    void privilegedUserShouldBypassPasswordVerification() {
        var settingFetcher = Mockito.mock(ReactiveSettingFetcher.class);
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        stubSettings(settingFetcher, SafeBoxSetting.defaults(), SafeBoxSkipAuthSetting.defaults(),
            SafeBoxUrlPwdSetting.defaults());
        Mockito.when(ruleService.findMatchedRule("/private-page"))
            .thenReturn(Mono.just(rule("private-page", SafeBoxRuleTargetType.ROUTE, "/private-page")));
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/private-page").build());
        var chainInvoked = new AtomicBoolean(false);

        filter(settingFetcher, ruleService, Mockito.mock(SafeBoxTokenService.class), skipVerify(true),
            Mockito.mock(SafeBoxUrlPwdService.class), new SafeBoxAttemptLimiter())
            .filter(exchange, next -> {
                chainInvoked.set(true);
                return Mono.empty();
            }).block();

        assertThat(chainInvoked).isTrue();
        assertThat(exchange.getResponse().getStatusCode()).isNull();
    }

    @Test
    void skipResultFalseShouldNotBypass() {
        var settingFetcher = Mockito.mock(ReactiveSettingFetcher.class);
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        stubSettings(settingFetcher, SafeBoxSetting.defaults(), SafeBoxSkipAuthSetting.defaults(),
            SafeBoxUrlPwdSetting.defaults());
        Mockito.when(ruleService.findMatchedRule("/private-page"))
            .thenReturn(Mono.just(rule("private-page", SafeBoxRuleTargetType.ROUTE, "/private-page")));
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/private-page").build());
        var chainInvoked = new AtomicBoolean(false);

        filter(settingFetcher, ruleService, Mockito.mock(SafeBoxTokenService.class), skipVerify(false),
            Mockito.mock(SafeBoxUrlPwdService.class), new SafeBoxAttemptLimiter())
            .filter(exchange, next -> {
                chainInvoked.set(true);
                return Mono.empty();
            }).block();

        assertThat(chainInvoked).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SEE_OTHER);
    }

    @Test
    void urlPasswordShouldUnlockAndStripPasswordParam() {
        var settingFetcher = Mockito.mock(ReactiveSettingFetcher.class);
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        var tokenService = Mockito.mock(SafeBoxTokenService.class);
        var urlPwdService = Mockito.mock(SafeBoxUrlPwdService.class);
        var rule = rule("private-page", SafeBoxRuleTargetType.ROUTE, "/private-page");
        rule.getSpec().setTtlSeconds(600L);
        stubSettings(settingFetcher, SafeBoxSetting.defaults(), SafeBoxSkipAuthSetting.defaults(),
            urlPwdEnabled());
        Mockito.when(ruleService.findMatchedRule("/private-page")).thenReturn(Mono.just(rule));
        Mockito.when(ruleService.passwordHash(rule)).thenReturn(Mono.just("current-hash"));
        Mockito.when(urlPwdService.verify("signed-token", "private-page", "current-hash", "legacy"))
            .thenReturn(Mono.just(true));
        Mockito.when(tokenService.issue(rule, 600L)).thenReturn(Mono.just("token"));
        Mockito.when(tokenService.cookieName(rule)).thenReturn("safebox_auth_test");
        var exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/private-page?pwd=signed-token&page=2").build());

        filter(settingFetcher, ruleService, tokenService, skipVerify(false), urlPwdService,
            new SafeBoxAttemptLimiter())
            .filter(exchange, next -> Mono.error(new AssertionError("不应进入处理器"))).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SEE_OTHER);
        assertThat(exchange.getResponse().getHeaders().getLocation().toString()).isEqualTo("/private-page?page=2");
        var cookie = exchange.getResponse().getCookies().getFirst("safebox_auth_test");
        assertThat(cookie).isNotNull();
        assertThat(cookie.getValue()).isEqualTo("token");
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(exchange.getResponse().getHeaders().getFirst("Referrer-Policy")).isEqualTo("no-referrer");
    }

    @Test
    void permanentLinkShouldGrantWhenPasswordHashMatches() {
        var settingFetcher = Mockito.mock(ReactiveSettingFetcher.class);
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        var tokenService = Mockito.mock(SafeBoxTokenService.class);
        var urlPwdService = Mockito.mock(SafeBoxUrlPwdService.class);
        var rule = rule("private-page", SafeBoxRuleTargetType.ROUTE, "/private-page");
        stubSettings(settingFetcher, SafeBoxSetting.defaults(), SafeBoxSkipAuthSetting.defaults(),
            urlPwdEnabled());
        Mockito.when(ruleService.findMatchedRule("/private-page")).thenReturn(Mono.just(rule));
        Mockito.when(ruleService.passwordHash(rule)).thenReturn(Mono.just("current-hash"));
        Mockito.when(urlPwdService.verify("signed-token", "private-page", "current-hash", "legacy"))
            .thenReturn(Mono.just(true));
        Mockito.when(tokenService.issue(Mockito.eq(rule), Mockito.anyLong())).thenReturn(Mono.just("token"));
        Mockito.when(tokenService.cookieName(rule)).thenReturn("safebox_auth_test");
        var exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/private-page?pwd=signed-token").build());

        filter(settingFetcher, ruleService, tokenService, skipVerify(false), urlPwdService,
            new SafeBoxAttemptLimiter())
            .filter(exchange, next -> Mono.error(new AssertionError("不应进入处理器"))).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SEE_OTHER);
        verify(urlPwdService).verify("signed-token", "private-page", "current-hash", "legacy");
    }

    @Test
    void permanentLinkShouldBeRejectedAfterPasswordChanged() {
        var settingFetcher = Mockito.mock(ReactiveSettingFetcher.class);
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        var urlPwdService = Mockito.mock(SafeBoxUrlPwdService.class);
        var rule = rule("private-page", SafeBoxRuleTargetType.ROUTE, "/private-page");
        stubSettings(settingFetcher, SafeBoxSetting.defaults(), SafeBoxSkipAuthSetting.defaults(),
            urlPwdEnabled());
        Mockito.when(ruleService.findMatchedRule("/private-page")).thenReturn(Mono.just(rule));
        Mockito.when(ruleService.passwordHash(rule)).thenReturn(Mono.just("new-hash"));
        Mockito.when(urlPwdService.verify("signed-token", "private-page", "new-hash", "legacy"))
            .thenReturn(Mono.just(false));
        var exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/private-page?pwd=signed-token").build());

        filter(settingFetcher, ruleService, Mockito.mock(SafeBoxTokenService.class),
            skipVerify(false), urlPwdService, new SafeBoxAttemptLimiter())
            .filter(exchange, next -> Mono.error(new AssertionError("不应进入处理器"))).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SEE_OTHER);
        var query = exchange.getResponse().getHeaders().getLocation().getRawQuery();
        assertThat(query).contains("error=invalid-password");
    }

    @Test
    void tamperedEncryptedUrlPasswordShouldRedirectWithoutVerification() {
        var settingFetcher = Mockito.mock(ReactiveSettingFetcher.class);
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        var urlPwdService = Mockito.mock(SafeBoxUrlPwdService.class);
        var rule = rule("private-page", SafeBoxRuleTargetType.ROUTE, "/private-page");
        stubSettings(settingFetcher, SafeBoxSetting.defaults(), SafeBoxSkipAuthSetting.defaults(),
            urlPwdEnabled());
        Mockito.when(ruleService.findMatchedRule("/private-page")).thenReturn(Mono.just(rule));
        Mockito.when(ruleService.passwordHash(rule)).thenReturn(Mono.just("hash"));
        Mockito.when(urlPwdService.verify("bad-token", "private-page", "hash", "legacy"))
            .thenReturn(Mono.just(false));
        var exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/private-page?pwd=bad-token&page=2").build());

        filter(settingFetcher, ruleService, Mockito.mock(SafeBoxTokenService.class), skipVerify(false),
            urlPwdService, new SafeBoxAttemptLimiter())
            .filter(exchange, next -> Mono.error(new AssertionError("不应进入处理器"))).block();

        verify(urlPwdService).verify("bad-token", "private-page", "hash", "legacy");
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SEE_OTHER);
        var query = exchange.getResponse().getHeaders().getLocation().getRawQuery();
        assertThat(URLDecoder.decode(query.substring("path=".length(), query.indexOf("&error=")),
            StandardCharsets.UTF_8)).isEqualTo("/private-page?page=2");
    }

    @Test
    void urlPasswordWrongShouldRedirectWithoutLeakingSecret() {
        var settingFetcher = Mockito.mock(ReactiveSettingFetcher.class);
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        var urlPwdService = Mockito.mock(SafeBoxUrlPwdService.class);
        var rule = rule("private-page", SafeBoxRuleTargetType.ROUTE, "/private-page");
        stubSettings(settingFetcher, SafeBoxSetting.defaults(), SafeBoxSkipAuthSetting.defaults(),
            urlPwdEnabled());
        Mockito.when(ruleService.findMatchedRule("/private-page")).thenReturn(Mono.just(rule));
        Mockito.when(ruleService.passwordHash(rule)).thenReturn(Mono.just("hash"));
        Mockito.when(urlPwdService.verify("bad", "private-page", "hash", "legacy"))
            .thenReturn(Mono.just(false));
        var exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/private-page?pwd=bad&page=2").build());

        filter(settingFetcher, ruleService, Mockito.mock(SafeBoxTokenService.class), skipVerify(false),
            urlPwdService, new SafeBoxAttemptLimiter())
            .filter(exchange, next -> Mono.error(new AssertionError("不应进入处理器"))).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SEE_OTHER);
        var query = exchange.getResponse().getHeaders().getLocation().getRawQuery();
        var returnPath = URLDecoder.decode(
            query.substring("path=".length(), query.indexOf("&error=")), StandardCharsets.UTF_8);
        assertThat(returnPath).isEqualTo("/private-page?page=2");
        assertThat(query).doesNotContain("bad");
    }

    @Test
    void invalidUrlPasswordShouldNotBlockSkippedUser() {
        var settingFetcher = Mockito.mock(ReactiveSettingFetcher.class);
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        var urlPwdService = Mockito.mock(SafeBoxUrlPwdService.class);
        var rule = rule("private-page", SafeBoxRuleTargetType.ROUTE, "/private-page");
        stubSettings(settingFetcher, SafeBoxSetting.defaults(), SafeBoxSkipAuthSetting.defaults(),
            urlPwdEnabled());
        Mockito.when(ruleService.findMatchedRule("/private-page")).thenReturn(Mono.just(rule));
        Mockito.when(ruleService.passwordHash(rule)).thenReturn(Mono.just("hash"));
        Mockito.when(urlPwdService.verify("expired", "private-page", "hash", "legacy"))
            .thenReturn(Mono.just(false));
        var exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/private-page?pwd=expired&page=2").build());

        filter(settingFetcher, ruleService, Mockito.mock(SafeBoxTokenService.class),
            skipVerify(true), urlPwdService, new SafeBoxAttemptLimiter())
            .filter(exchange, next -> Mono.empty()).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SEE_OTHER);
        assertThat(exchange.getResponse().getHeaders().getLocation().toString())
            .isEqualTo("/private-page?page=2");
    }

    @Test
    void urlPasswordShouldBeIgnoredWhenDisabled() {
        var settingFetcher = Mockito.mock(ReactiveSettingFetcher.class);
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        stubSettings(settingFetcher, SafeBoxSetting.defaults(), SafeBoxSkipAuthSetting.defaults(),
            SafeBoxUrlPwdSetting.defaults());
        Mockito.when(ruleService.findMatchedRule("/private-page"))
            .thenReturn(Mono.just(rule("private-page", SafeBoxRuleTargetType.ROUTE, "/private-page")));
        var exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/private-page?pwd=secret").build());

        filter(settingFetcher, ruleService).filter(exchange, next -> Mono.empty()).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SEE_OTHER);
        verify(ruleService, Mockito.never()).verifyPassword(Mockito.any(), Mockito.anyString());
    }

    @Test
    void urlPasswordShouldSupportCustomParamName() {
        var settingFetcher = Mockito.mock(ReactiveSettingFetcher.class);
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        var tokenService = Mockito.mock(SafeBoxTokenService.class);
        var urlPwdService = Mockito.mock(SafeBoxUrlPwdService.class);
        var rule = rule("private-page", SafeBoxRuleTargetType.ROUTE, "/private-page");
        stubSettings(settingFetcher, SafeBoxSetting.defaults(), SafeBoxSkipAuthSetting.defaults(),
            urlPwdEnabled().setUrlPwdParam("k"));
        Mockito.when(ruleService.findMatchedRule("/private-page")).thenReturn(Mono.just(rule));
        Mockito.when(ruleService.passwordHash(rule)).thenReturn(Mono.just("hash"));
        Mockito.when(urlPwdService.verify("signed-token", "private-page", "hash", "legacy"))
            .thenReturn(Mono.just(true));
        Mockito.when(tokenService.issue(Mockito.eq(rule), Mockito.anyLong())).thenReturn(Mono.just("token"));
        Mockito.when(tokenService.cookieName(rule)).thenReturn("safebox_auth_test");
        var exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/private-page?k=signed-token&page=2").build());

        filter(settingFetcher, ruleService, tokenService, skipVerify(false), urlPwdService,
            new SafeBoxAttemptLimiter())
            .filter(exchange, next -> Mono.empty()).block();

        verify(urlPwdService).verify("signed-token", "private-page", "hash", "legacy");
        assertThat(exchange.getResponse().getHeaders().getLocation().toString()).isEqualTo("/private-page?page=2");
    }

    @Test
    void urlPasswordShouldRejectNonGetRequest() {
        var settingFetcher = Mockito.mock(ReactiveSettingFetcher.class);
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        stubSettings(settingFetcher, SafeBoxSetting.defaults(), SafeBoxSkipAuthSetting.defaults(),
            urlPwdEnabled());
        Mockito.when(ruleService.findMatchedRule("/private-page"))
            .thenReturn(Mono.just(rule("private-page", SafeBoxRuleTargetType.ROUTE, "/private-page")));
        var exchange = MockServerWebExchange.from(
            MockServerHttpRequest.post("/private-page?pwd=secret").build());

        filter(settingFetcher, ruleService, Mockito.mock(SafeBoxTokenService.class), skipVerify(false),
            Mockito.mock(SafeBoxUrlPwdService.class), new SafeBoxAttemptLimiter())
            .filter(exchange, next -> Mono.empty()).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(ruleService, Mockito.never()).verifyPassword(Mockito.any(), Mockito.anyString());
    }

    @Test
    void urlPasswordShouldRejectTooManyAttempts() {
        var settingFetcher = Mockito.mock(ReactiveSettingFetcher.class);
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        var urlPwdService = Mockito.mock(SafeBoxUrlPwdService.class);
        var rule = rule("private-page", SafeBoxRuleTargetType.ROUTE, "/private-page");
        stubSettings(settingFetcher, SafeBoxSetting.defaults(), SafeBoxSkipAuthSetting.defaults(),
            urlPwdEnabled());
        Mockito.when(ruleService.findMatchedRule("/private-page")).thenReturn(Mono.just(rule));
        Mockito.when(ruleService.passwordHash(rule)).thenReturn(Mono.just("hash"));
        Mockito.when(urlPwdService.verify("bad", "private-page", "hash", "legacy"))
            .thenReturn(Mono.just(false));
        var filter = filter(settingFetcher, ruleService, Mockito.mock(SafeBoxTokenService.class),
            skipVerify(false), urlPwdService, new SafeBoxAttemptLimiter());

        for (int i = 0; i < 6; i++) {
            var exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/private-page?pwd=bad").build());
            if (i < 5) {
                filter.filter(exchange, next -> Mono.empty()).block();
                assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SEE_OTHER);
            } else {
                assertThatThrownBy(() -> filter.filter(exchange, next -> Mono.empty()).block())
                    .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
            }
        }
    }

    private static SafeBoxUrlPwdSetting urlPwdEnabled() {
        return SafeBoxUrlPwdSetting.defaults().setEnabled(true);
    }

    private static void stubSettings(ReactiveSettingFetcher settingFetcher, SafeBoxSetting general,
        SafeBoxSkipAuthSetting skipAuth, SafeBoxUrlPwdSetting urlPwd) {
        Mockito.when(settingFetcher.fetch(SafeBoxSetting.GROUP, SafeBoxSetting.class))
            .thenReturn(Mono.just(general));
        Mockito.when(settingFetcher.fetch(SafeBoxSkipAuthSetting.GROUP, SafeBoxSkipAuthSetting.class))
            .thenReturn(Mono.just(skipAuth));
        Mockito.when(settingFetcher.fetch(SafeBoxUrlPwdSetting.GROUP, SafeBoxUrlPwdSetting.class))
            .thenReturn(Mono.just(urlPwd));
    }

    private static SafeBoxProtectionWebFilter filter(ReactiveSettingFetcher settingFetcher,
        SafeBoxRuleService ruleService) {
        return filter(settingFetcher, ruleService, Mockito.mock(SafeBoxTokenService.class),
            skipVerify(false), Mockito.mock(SafeBoxUrlPwdService.class), new SafeBoxAttemptLimiter());
    }

    private static SafeBoxProtectionWebFilter filter(ReactiveSettingFetcher settingFetcher,
        SafeBoxRuleService ruleService, SafeBoxTokenService tokenService,
        SafeBoxSkipVerifyService skipVerifyService, SafeBoxUrlPwdService urlPwdService,
        SafeBoxAttemptLimiter limiter) {
        return new SafeBoxProtectionWebFilter(settingFetcher, ruleService, tokenService,
            new PathPatternMatcher(), Mockito.mock(SafeBoxGrantService.class), skipVerifyService,
            urlPwdService, limiter);
    }

    private static SafeBoxSkipVerifyService skipVerify(boolean allowed) {
        var service = Mockito.mock(SafeBoxSkipVerifyService.class);
        Mockito.when(service.currentUsername(Mockito.any())).thenReturn(Mono.just("tester"));
        Mockito.when(service.canSkipPasswordVerify(Mockito.any(), Mockito.anyString()))
            .thenReturn(Mono.just(allowed));
        return service;
    }

    private static SafeBoxRule rule(String name, SafeBoxRuleTargetType targetType, String pathPattern) {
        var metadata = new Metadata();
        metadata.setName(name);
        var rule = new SafeBoxRule();
        rule.setMetadata(metadata);
        rule.setSpec(new SafeBoxRule.Spec()
            .setDisplayName(name)
            .setEnabled(true)
            .setTargetType(targetType)
            .setPathPatterns(List.of(pathPattern)));
        return rule;
    }
}
