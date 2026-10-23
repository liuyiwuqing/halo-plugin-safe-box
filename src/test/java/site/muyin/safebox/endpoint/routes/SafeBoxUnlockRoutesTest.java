package site.muyin.safebox.endpoint.routes;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.server.RouterFunctions;
import reactor.core.publisher.Mono;
import run.halo.app.extension.Metadata;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.SafeBoxRuleService;
import site.muyin.safebox.util.SafeBoxTokenService;

import static org.mockito.Mockito.verify;
import static org.springframework.web.reactive.function.server.RequestPredicates.POST;
import static site.muyin.safebox.constant.SafeBoxConstants.PUBLIC_UNLOCK_PAGE_PATH;

class SafeBoxUnlockRoutesTest {

    @Test
    void unlockShouldRedirectBackToFixedUnlockPageWhenPasswordIsInvalid() {
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        var rule = rule("private-files", "/upload/private/**");
        Mockito.when(ruleService.findMatchedRule("/upload/private/report.pdf"))
            .thenReturn(Mono.just(rule));
        Mockito.when(ruleService.verifyPassword(rule, "wrong-password"))
            .thenReturn(Mono.just(false));
        var routes = new SafeBoxUnlockRoutes(
            ruleService,
            testTokens(), new site.muyin.safebox.service.SafeBoxAttemptLimiter()
        );
        var client = WebTestClient
            .bindToRouterFunction(RouterFunctions.route(POST("/unlock"), routes::unlock))
            .build();

        client.post()
            .uri("/unlock")
            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
            .bodyValue("path=/upload/private/report.pdf&password=wrong-password")
            .exchange()
            .expectStatus().isSeeOther()
            .expectHeader().valueMatches("Location",
                PUBLIC_UNLOCK_PAGE_PATH + "\\?path=/upload/private/report\\.pdf&error=invalid-password");

        verify(ruleService).verifyPassword(rule, "wrong-password");
    }

    @Test
    void unlockShouldRedirectOnlyToNormalizedAttachmentPathWhenSubmittedPathIsAbsolute() {
        var ruleService = Mockito.mock(SafeBoxRuleService.class);
        var rule = rule("private-files", "/upload/private/**");
        Mockito.when(ruleService.findMatchedRule("https://evil.example/upload/private/report.pdf?download=1"))
            .thenReturn(Mono.just(rule));
        Mockito.when(ruleService.verifyPassword(rule, "correct-password"))
            .thenReturn(Mono.just(true));
        var routes = new SafeBoxUnlockRoutes(ruleService, testTokens(), new site.muyin.safebox.service.SafeBoxAttemptLimiter());
        var client = WebTestClient
            .bindToRouterFunction(RouterFunctions.route(POST("/unlock"), routes::unlock))
            .build();

        client.post()
            .uri("/unlock")
            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
            .body(BodyInserters.fromFormData("path", "https://evil.example/upload/private/report.pdf?download=1")
                .with("password", "correct-password"))
            .exchange()
            .expectStatus().isSeeOther()
            .expectHeader().valueEquals("Location", "/upload/private/report.pdf?download=1")
            .expectCookie().exists(testTokens().cookieName(rule));

        verify(ruleService).verifyPassword(rule, "correct-password");
    }

    private static SafeBoxRule rule(String name, String pathPattern) {
        var metadata = new Metadata();
        metadata.setName(name);
        var rule = new SafeBoxRule();
        rule.setMetadata(metadata);
        rule.setSpec(new SafeBoxRule.Spec()
            .setDisplayName(name)
            .setEnabled(true)
            .setPathPatterns(List.of(pathPattern))
            .setTtlSeconds(3600L));
        return rule;
    }
    private static SafeBoxTokenService testTokens() {
        var credentials = Mockito.mock(site.muyin.safebox.service.SafeBoxCredentialService.class);
        Mockito.when(credentials.signingKey(Mockito.any())).thenReturn(Mono.just("test-server-key"));
        return new SafeBoxTokenService(credentials);
    }

}
