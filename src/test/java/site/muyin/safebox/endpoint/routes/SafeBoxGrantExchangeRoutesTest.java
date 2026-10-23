package site.muyin.safebox.endpoint.routes;

import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import run.halo.app.extension.Metadata;
import site.muyin.safebox.model.SafeBoxGrantExchange;
import site.muyin.safebox.scheme.SafeBoxGrant;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.SafeBoxAttemptLimiter;
import site.muyin.safebox.service.SafeBoxCredentialService;
import site.muyin.safebox.service.SafeBoxGrantService;
import site.muyin.safebox.util.SafeBoxTokenService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SafeBoxGrantExchangeRoutesTest {
    private final SafeBoxGrantService grants = mock(SafeBoxGrantService.class);
    private SafeBoxTokenService tokens;
    private WebTestClient web;
    private SafeBoxRule rule;
    private SafeBoxGrant grant;

    @BeforeEach
    void setUp() {
        var credentials = mock(SafeBoxCredentialService.class);
        when(credentials.signingKey(any())).thenReturn(Mono.just("private-server-signing-key"));
        tokens = new SafeBoxTokenService(credentials);
        var routes = new SafeBoxGrantExchangeRoutes(grants, tokens, new SafeBoxAttemptLimiter());
        web = WebTestClient.bindToRouterFunction(RouterFunctions.route()
            .POST("/share", routes::share).POST("/code", routes::code).build()).build();
        rule = new SafeBoxRule();
        var ruleMetadata = new Metadata();
        ruleMetadata.setName("rule-a");
        rule.setMetadata(ruleMetadata);
        rule.setSpec(new SafeBoxRule.Spec().setAccessVersion("v1"));
        grant = new SafeBoxGrant();
        var grantMetadata = new Metadata();
        grantMetadata.setName("safebox-grant-0123456789abcdef01234567");
        grant.setMetadata(grantMetadata);
        grant.setSpec(new SafeBoxGrant.Spec().setRuleName("rule-a").setPath("/private/report.pdf")
            .setExpiresAt(Instant.now().plusSeconds(600)));
    }

    @Test
    void codeExchangeShouldUsePathForScopeAndPreserveQueryInLocalRedirect() {
        when(grants.exchangeCode("/private/report.pdf", "code-a"))
            .thenReturn(Mono.just(new SafeBoxGrantExchange(grant, rule)));

        var response = web.post().uri("https://site.example/code")
            .body(BodyInserters.fromFormData("path", "https://elsewhere.example/private/report.pdf?download=1")
                .with("code", "code-a")).exchange().expectStatus().isSeeOther()
            .expectHeader().valueEquals("Location", "/private/report.pdf?download=1")
            .expectHeader().valueEquals("Cache-Control", "no-store")
            .expectHeader().valueEquals("Referrer-Policy", "no-referrer")
            .expectBody().returnResult();
        var cookie = response.getResponseCookies().getFirst(tokens.grantCookieName(rule));

        assertThat(cookie).isNotNull();
        assertThat(cookie.isSecure()).isTrue();
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getSameSite()).isEqualTo("Lax");
        assertThat(tokens.verify(cookie.getValue(), rule).block()).isFalse();
        assertThat(tokens.verifyGrant(cookie.getValue(), rule).block()).contains(grant.getMetadata().getName());
    }

    @Test
    void invalidShareCredentialShouldNotIssueCookieAndShouldDisableCaching() {
        when(grants.exchangeShare("unknown", "invalid"))
            .thenReturn(Mono.error(new ResponseStatusException(HttpStatus.FORBIDDEN, "授权无效")));

        web.post().uri("/share").body(BodyInserters.fromFormData("name", "unknown").with("token", "invalid"))
            .exchange().expectStatus().isForbidden()
            .expectHeader().valueEquals("Cache-Control", "no-store")
            .expectHeader().valueEquals("Referrer-Policy", "no-referrer")
            .expectCookie().doesNotExist(tokens.grantCookieName(rule));
    }

    @Test
    void repeatedFailedCodeAttemptsShouldReturnTooManyRequests() {
        when(grants.exchangeCode(anyString(), anyString()))
            .thenReturn(Mono.error(new ResponseStatusException(HttpStatus.FORBIDDEN, "授权无效")));

        for (var index = 0; index < 5; index++) {
            web.post().uri("/code")
                .body(BodyInserters.fromFormData("path", "/private/report.pdf").with("code", "invalid"))
                .exchange().expectStatus().isForbidden();
        }
        web.post().uri("/code")
            .body(BodyInserters.fromFormData("path", "/private/report.pdf").with("code", "invalid"))
            .exchange().expectStatus().isEqualTo(HttpStatus.TOO_MANY_REQUESTS)
            .expectCookie().doesNotExist(tokens.grantCookieName(rule));
    }

    @Test
    void expiredAtResponseTimeShouldNotIssueAnAlreadyExpiredTicket() {
        grant.getSpec().setExpiresAt(Instant.now().minusSeconds(1));
        when(grants.exchangeShare("grant", "token"))
            .thenReturn(Mono.just(new SafeBoxGrantExchange(grant, rule)));

        web.post().uri("/share").body(BodyInserters.fromFormData("name", "grant").with("token", "token"))
            .exchange().expectStatus().isEqualTo(HttpStatus.GONE)
            .expectCookie().doesNotExist(tokens.grantCookieName(rule));
    }

    @Test
    void missingPathShouldBeRejectedBeforeRedeemingCode() {
        web.post().uri("/code").body(BodyInserters.fromFormData("code", "code-a"))
            .exchange().expectStatus().isBadRequest().expectCookie().doesNotExist(tokens.grantCookieName(rule));

        verify(grants, never()).exchangeCode(any(), any());
    }
}
