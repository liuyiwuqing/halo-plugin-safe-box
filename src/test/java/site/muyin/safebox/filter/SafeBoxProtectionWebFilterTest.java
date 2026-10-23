package site.muyin.safebox.filter;

import java.nio.charset.StandardCharsets;
import java.net.URLDecoder;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.mockito.Mockito;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;
import run.halo.app.plugin.ReactiveSettingFetcher;
import run.halo.app.extension.Metadata;
import site.muyin.safebox.model.SafeBoxSetting;
import site.muyin.safebox.model.SafeBoxRuleTargetType;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.SafeBoxRuleService;
import site.muyin.safebox.util.PathPatternMatcher;
import site.muyin.safebox.util.SafeBoxTokenService;

import static org.assertj.core.api.Assertions.assertThat;
import static site.muyin.safebox.constant.SafeBoxConstants.PUBLIC_UNLOCK_PAGE_PATH;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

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
        Mockito.when(settingFetcher.fetch(SafeBoxSetting.GROUP, SafeBoxSetting.class))
            .thenReturn(Mono.just(SafeBoxSetting.defaults()));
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
        Mockito.when(settingFetcher.fetch(SafeBoxSetting.GROUP, SafeBoxSetting.class))
            .thenReturn(Mono.just(SafeBoxSetting.defaults()));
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
    void protectedRequestShouldRedirectToFixedUnlockPageWithoutInvokingHandler(
        String methodName) {
        var settingFetcher = Mockito.mock(ReactiveSettingFetcher.class);
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        var filter = new SafeBoxProtectionWebFilter(
            settingFetcher,
            ruleService,
            new SafeBoxTokenService(Mockito.mock(site.muyin.safebox.service.SafeBoxCredentialService.class)),
            new PathPatternMatcher(), Mockito.mock(site.muyin.safebox.service.SafeBoxGrantService.class)
        );
        var rule = rule("private-page", SafeBoxRuleTargetType.ROUTE, "/private-page");
        var exchange = MockServerWebExchange.from(MockServerHttpRequest
            .method(HttpMethod.valueOf(methodName), "/private-page")
            .build());
        var handlerInvoked = new AtomicBoolean(false);
        Mockito.when(settingFetcher.fetch(SafeBoxSetting.GROUP, SafeBoxSetting.class))
            .thenReturn(Mono.just(SafeBoxSetting.defaults()));
        Mockito.when(ruleService.findMatchedRule("/private-page"))
            .thenReturn(Mono.just(rule));

        filter.filter(exchange, next -> {
            handlerInvoked.set(true);
            next.getResponse().getHeaders().setContentType(MediaType.valueOf("image/svg+xml"));
            var buffer = next.getResponse().bufferFactory()
                .wrap("<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes(StandardCharsets.UTF_8));
            return next.getResponse().writeWith(Mono.just(buffer));
        }).block();

        assertThat(handlerInvoked).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SEE_OTHER);
        assertThat(exchange.getResponse().getHeaders().getLocation())
            .hasPath(PUBLIC_UNLOCK_PAGE_PATH);
        assertThat(exchange.getResponse().getHeaders().getLocation().getRawQuery())
            .contains("path=/private-page");
        assertThat(exchange.getResponse().getBodyAsString().block()).isEmpty();
    }

    @Test
    void protectedRequestShouldMatchOnlyPathAndPreserveReturnQuery() {
        var settingFetcher = Mockito.mock(ReactiveSettingFetcher.class);
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        Mockito.when(settingFetcher.fetch(SafeBoxSetting.GROUP, SafeBoxSetting.class))
            .thenReturn(Mono.just(SafeBoxSetting.defaults()));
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

    private static SafeBoxProtectionWebFilter filter(ReactiveSettingFetcher settingFetcher,
        SafeBoxRuleService ruleService) {
        return new SafeBoxProtectionWebFilter(
            settingFetcher,
            ruleService,
            Mockito.mock(SafeBoxTokenService.class),
            new PathPatternMatcher(), Mockito.mock(site.muyin.safebox.service.SafeBoxGrantService.class)
        );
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
