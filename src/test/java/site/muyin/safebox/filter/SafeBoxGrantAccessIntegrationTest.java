package site.muyin.safebox.filter;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseCookie;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.extension.Secret;
import run.halo.app.extension.Unstructured;
import run.halo.app.plugin.ReactiveSettingFetcher;
import site.muyin.safebox.endpoint.routes.SafeBoxGrantExchangeRoutes;
import site.muyin.safebox.endpoint.routes.SafeBoxUnlockRoutes;
import site.muyin.safebox.model.SafeBoxGrantCreated;
import site.muyin.safebox.model.SafeBoxGrantRequest;
import site.muyin.safebox.model.SafeBoxGrantType;
import site.muyin.safebox.model.SafeBoxRuleRequest;
import site.muyin.safebox.model.SafeBoxRuleTargetType;
import site.muyin.safebox.model.SafeBoxSetting;
import site.muyin.safebox.model.SafeBoxSkipAuthSetting;
import site.muyin.safebox.model.SafeBoxUrlPwdSetting;
import site.muyin.safebox.scheme.SafeBoxGrant;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.SafeBoxAttemptLimiter;
import site.muyin.safebox.service.SafeBoxCredentialService;
import site.muyin.safebox.service.SafeBoxSkipVerifyService;
import site.muyin.safebox.service.SafeBoxUrlPwdService;
import run.halo.app.core.user.service.RoleService;
import site.muyin.safebox.service.impl.SafeBoxGrantServiceImpl;
import site.muyin.safebox.service.impl.SafeBoxRuleServiceImpl;
import site.muyin.safebox.util.PathPatternMatcher;
import site.muyin.safebox.util.SafeBoxTokenService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Real application services and WebFlux routes; only the Halo extension store/settings boundary is in memory. */
class SafeBoxGrantAccessIntegrationTest {
    private static final String SHARE = "/apis/public.safebox.muyin.site/v1alpha1/grants/share/exchange";
    private static final String CODE = "/apis/public.safebox.muyin.site/v1alpha1/grants/code/exchange";
    private static final String UNLOCK = "/apis/public.safebox.muyin.site/v1alpha1/unlock";
    private static final String PATH = "/private/report.pdf";
    private static final String LEGACY_HASH =
        "sha256$0000$af2f13b25459cfed4a4c95382cf7f491848737730f333dadc20c557b7d0a84a5";
    private final Map<String, SafeBoxRule> ruleStore = new ConcurrentHashMap<>();
    private final Map<String, SafeBoxGrant> grantStore = new ConcurrentHashMap<>();
    private final Map<String, Secret> secretStore = new ConcurrentHashMap<>();
    private SafeBoxRuleServiceImpl rules;
    private SafeBoxGrantServiceImpl grants;
    private SafeBoxTokenService tokens;
    private SafeBoxRule rule;
    private WebTestClient web;

    @BeforeEach
    void setUp() {
        var client = mock(ReactiveExtensionClient.class);
        when(client.create(any(Secret.class))).thenAnswer(call -> {
            Secret value = call.getArgument(0);
            secretStore.put(value.getMetadata().getName(), copy(value, Secret.class));
            return Mono.just(value);
        });
        when(client.update(any(Secret.class))).thenAnswer(call -> {
            Secret value = call.getArgument(0);
            secretStore.put(value.getMetadata().getName(), copy(value, Secret.class));
            return Mono.just(value);
        });
        when(client.delete(any(Secret.class))).thenAnswer(call -> {
            Secret value = call.getArgument(0);
            secretStore.remove(value.getMetadata().getName());
            return Mono.just(value);
        });
        when(client.fetch(eq(Secret.class), anyString()))
            .thenAnswer(call -> Mono.justOrEmpty(secretStore.get(call.getArgument(1))).map(value -> copy(value, Secret.class)));
        when(client.create(any(SafeBoxGrant.class))).thenAnswer(call -> {
            SafeBoxGrant value = call.getArgument(0);
            grantStore.put(value.getMetadata().getName(), copy(value, SafeBoxGrant.class));
            return Mono.just(value);
        });
        when(client.update(any(SafeBoxGrant.class))).thenAnswer(call -> {
            SafeBoxGrant value = call.getArgument(0);
            grantStore.put(value.getMetadata().getName(), copy(value, SafeBoxGrant.class));
            return Mono.just(value);
        });
        when(client.fetch(eq(SafeBoxGrant.class), anyString()))
            .thenAnswer(call -> Mono.justOrEmpty(grantStore.get(call.getArgument(1)))
                .map(value -> copy(value, SafeBoxGrant.class)));
        when(client.create(any(Unstructured.class))).thenAnswer(call -> saveRule(call.getArgument(0)));
        when(client.update(any(Unstructured.class))).thenAnswer(call -> saveRule(call.getArgument(0)));
        when(client.fetch(eq(SafeBoxRule.class), anyString()))
            .thenAnswer(call -> Mono.justOrEmpty(ruleStore.get(call.getArgument(1))).map(this::copyRule));
        when(client.listAll(eq(SafeBoxRule.class), any(), any(Sort.class)))
            .thenAnswer(call -> Flux.fromIterable(ruleStore.values()).filter(value -> Boolean.TRUE.equals(value.getSpec().getEnabled()))
                .map(this::copyRule));
        var settings = mock(ReactiveSettingFetcher.class);
        when(settings.fetch(SafeBoxSetting.GROUP, SafeBoxSetting.class)).thenReturn(Mono.just(SafeBoxSetting.defaults()));
        when(settings.fetch(SafeBoxSkipAuthSetting.GROUP, SafeBoxSkipAuthSetting.class))
            .thenReturn(Mono.just(SafeBoxSkipAuthSetting.defaults()));
        when(settings.fetch(SafeBoxUrlPwdSetting.GROUP, SafeBoxUrlPwdSetting.class))
            .thenReturn(Mono.just(SafeBoxUrlPwdSetting.defaults()));
        var matcher = new PathPatternMatcher();
        var credentials = new SafeBoxCredentialService(client);
        rules = new SafeBoxRuleServiceImpl(client, matcher, settings, credentials);
        grants = new SafeBoxGrantServiceImpl(client, rules);
        tokens = new SafeBoxTokenService(credentials);
        rule = rules.create(new SafeBoxRuleRequest().setName("private-files").setDisplayName("私密文件")
            .setTargetType(SafeBoxRuleTargetType.ROUTE).setPathPatterns(List.of("/private"))
            .setPassword("secret").setTtlSeconds(600L)).block();
        var limiter = new SafeBoxAttemptLimiter();
        var exchange = new SafeBoxGrantExchangeRoutes(grants, tokens, limiter);
        var unlock = new SafeBoxUnlockRoutes(rules, tokens, limiter);
        var router = RouterFunctions.route()
            .POST(SHARE, exchange::share).POST(CODE, exchange::code).POST(UNLOCK, unlock::unlock)
            .GET("/private/{file}", request -> ServerResponse.ok().bodyValue("private payload"))
            .GET("/private/{folder}/{file}", request -> ServerResponse.ok().bodyValue("private payload"))
            .HEAD("/private/{file}", request -> ServerResponse.ok().build())
            .POST("/private/{file}", request -> ServerResponse.ok().bodyValue("private mutation"))
            .build();
        web = WebTestClient.bindToRouterFunction(router)
            .webFilter(new SafeBoxProtectionWebFilter(settings, rules, tokens, matcher, grants,
                new SafeBoxSkipVerifyService(mock(RoleService.class)), mock(SafeBoxUrlPwdService.class), limiter))
            .configureClient().responseTimeout(Duration.ofSeconds(15)).build();
    }

    @Test
    void shareExchangeShouldAuthorizeOnlyItsResourceAndRevocationShouldTakeEffectImmediately() {
        var grant = createGrant(SafeBoxGrantType.SHARE, PATH, false);
        web.get().uri(PATH).exchange().expectStatus().isSeeOther();
        var cookie = exchangeShare(grant);

        web.get().uri(PATH).cookie(cookie.getName(), cookie.getValue()).exchange().expectStatus().isOk()
            .expectHeader().valueEquals("Cache-Control", "private, no-store")
            .expectBody(String.class).isEqualTo("private payload");
        web.get().uri("/private/other.pdf").cookie(cookie.getName(), cookie.getValue()).exchange()
            .expectStatus().isSeeOther();
        grants.revoke(grant.grant().getMetadata().getName()).block();
        web.get().uri(PATH).cookie(cookie.getName(), cookie.getValue()).exchange().expectStatus().isSeeOther();
        web.post().uri(SHARE).body(BodyInserters.fromFormData("name", grant.grant().getMetadata().getName())
            .with("token", grant.credential())).exchange().expectStatus().isForbidden();
    }

    @Test
    void subtreeGrantShouldStopAtResourcePathBoundary() {
        var cookie = exchangeShare(createGrant(SafeBoxGrantType.SHARE, "/private/reports", true));

        web.get().uri("/private/reports/2026.pdf").cookie(cookie.getName(), cookie.getValue())
            .exchange().expectStatus().isOk();
        web.get().uri("/private/reports-other/2026.pdf").cookie(cookie.getName(), cookie.getValue())
            .exchange().expectStatus().isSeeOther();
    }

    @Test
    void revokeAllShouldInvalidateBothPasswordAndShareCookiesAndPreventOldShareRedemption() {
        var password = unlockPassword();
        var grant = createGrant(SafeBoxGrantType.SHARE, PATH, false);
        var shared = exchangeShare(grant);

        rules.revokeAccess(rule.getMetadata().getName()).block();

        web.get().uri(PATH).cookie(password.getName(), password.getValue()).exchange().expectStatus().isSeeOther();
        web.get().uri(PATH).cookie(shared.getName(), shared.getValue()).exchange().expectStatus().isSeeOther();
        web.post().uri(SHARE).body(BodyInserters.fromFormData("name", grant.grant().getMetadata().getName())
            .with("token", grant.credential())).exchange().expectStatus().isForbidden();
    }

    @Test
    void codeExchangeShouldKeepReturnQueryAndIssueSecureScopedCookie() {
        var grant = createGrant(SafeBoxGrantType.CODE, PATH, false);
        var result = web.post().uri("https://site.example" + CODE)
            .body(BodyInserters.fromFormData("path", PATH + "?download=1&name=A%2BB")
                .with("code", grant.credential())).exchange().expectStatus().isSeeOther()
            .expectHeader().valueEquals("Location", PATH + "?download=1&name=A%2BB")
            .expectBody().returnResult();
        var cookie = result.getResponseCookies().getFirst(tokens.grantCookieName(rule));

        assertCookie(cookie);
        web.get().uri(PATH).cookie(cookie.getName(), cookie.getValue()).exchange().expectStatus().isOk();
    }

    @Test
    void shareCookieShouldAllowReadingButRequirePasswordForMutation() {
        var shared = exchangeShare(createGrant(SafeBoxGrantType.SHARE, PATH, false));
        web.head().uri(PATH).cookie(shared.getName(), shared.getValue()).exchange().expectStatus().isOk();
        web.post().uri(PATH).cookie(shared.getName(), shared.getValue()).exchange().expectStatus().isUnauthorized();

        var password = unlockPassword();
        web.post().uri(PATH).cookie(password.getName(), password.getValue()).exchange().expectStatus().isOk();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/private/report%2Epdf", "/private/report*.pdf"})
    void codeExchangeShouldApplyTheSameRawPathValidationAsLaterAccess(String path) {
        var grant = createGrant(SafeBoxGrantType.CODE, PATH, false);
        web.post().uri(CODE).body(BodyInserters.fromFormData("path", path)
            .with("code", grant.credential())).exchange().expectStatus().isBadRequest();
    }

    @Test
    void legacyRuleShouldUnlockAndMigrateWithoutExposingHashOrChangingLegacyGrantVersion() {
        var legacy = ruleStore.get(rule.getMetadata().getName());
        legacy.getSpec().setCredentialSecretName(null).setAccessVersion(null).setPasswordHash(LEGACY_HASH);
        var grant = createGrant(SafeBoxGrantType.SHARE, PATH, false);

        var password = unlockPassword();
        var shared = exchangeShare(grant);

        assertCookie(password);
        var stored = ruleStore.get(rule.getMetadata().getName());
        assertThat(stored.getSpec().getPasswordHash()).isNull();
        assertThat(stored.getSpec().getAccessVersion()).isNull();
        assertThat(new String(secretStore.get(stored.getSpec().getCredentialSecretName()).getData().get("passwordHash"),
            StandardCharsets.UTF_8)).startsWith("pbkdf2-sha256$");
        web.get().uri(PATH).cookie(password.getName(), password.getValue()).exchange().expectStatus().isOk();
        web.get().uri(PATH).cookie(shared.getName(), shared.getValue()).exchange().expectStatus().isOk();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/%70rivate/report.pdf", "/private;lang=en/report.pdf"})
    void alternateRouterPathRepresentationsMustStillRequireUnlock(String path) {
        web.get().uri(URI.create(path)).exchange().expectStatus().isSeeOther();
    }

    @Test
    void exclusionsMustNotMatchOnlyTheSuffixOfAnEncodedCharacter() {
        ruleStore.get(rule.getMetadata().getName()).getSpec().setExcludePathPatterns(List.of("/private/*F"));

        web.get().uri(URI.create("/private/file%3F")).exchange().expectStatus().isSeeOther();
        web.get().uri("/private/fileF").exchange().expectStatus().isOk();
    }

    private SafeBoxGrantCreated createGrant(SafeBoxGrantType type, String path, boolean children) {
        return grants.create(new SafeBoxGrantRequest().setRuleName(rule.getMetadata().getName())
            .setType(type).setPath(path).setIncludeChildren(children)).block();
    }

    private ResponseCookie exchangeShare(SafeBoxGrantCreated grant) {
        return web.post().uri("https://site.example" + SHARE)
            .body(BodyInserters.fromFormData("name", grant.grant().getMetadata().getName())
                .with("token", grant.credential())).exchange().expectStatus().isSeeOther()
            .expectHeader().valueEquals("Referrer-Policy", "no-referrer")
            .expectBody().returnResult().getResponseCookies().getFirst(tokens.grantCookieName(rule));
    }

    private ResponseCookie unlockPassword() {
        return web.post().uri("https://site.example" + UNLOCK)
            .body(BodyInserters.fromFormData("path", PATH).with("password", "secret"))
            .exchange().expectStatus().isSeeOther().expectBody().returnResult()
            .getResponseCookies().getFirst(tokens.cookieName(rule));
    }

    private static void assertCookie(ResponseCookie cookie) {
        assertThat(cookie).isNotNull();
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.isSecure()).isTrue();
        assertThat(cookie.getSameSite()).isEqualTo("Lax");
        assertThat(cookie.getPath()).isEqualTo("/");
        assertThat(cookie.getMaxAge()).isPositive();
    }

    private Mono<Unstructured> saveRule(Unstructured value) {
        var saved = copy(value, SafeBoxRule.class);
        ruleStore.put(saved.getMetadata().getName(), saved);
        return Mono.just(value);
    }

    private SafeBoxRule copyRule(SafeBoxRule source) {
        var value = copy(source, SafeBoxRule.class);
        value.getSpec().setPasswordHash(source.getSpec().getPasswordHash());
        return value;
    }

    private static <T> T copy(Object value, Class<T> type) {
        return Unstructured.OBJECT_MAPPER.convertValue(value, type);
    }
}
