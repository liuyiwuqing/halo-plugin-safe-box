package site.muyin.safebox.endpoint;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.server.HandlerStrategies;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.result.view.View;
import org.springframework.web.reactive.result.view.ViewResolver;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import run.halo.app.extension.Metadata;
import run.halo.app.theme.TemplateNameResolver;
import site.muyin.safebox.constant.SafeBoxConstants;
import site.muyin.safebox.endpoint.routes.SafeBoxUnlockPageRoutes;
import site.muyin.safebox.endpoint.routes.SafeBoxUnlockRoutes;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.SafeBoxRuleService;
import site.muyin.safebox.util.SafeBoxTokenService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

class SafeBoxThemeRouterTest {

    @Test
    void fixedUnlockPageShouldRenderMatchedRuleWithTemplateVariables() {
        var service = Mockito.mock(SafeBoxRuleService.class);
        var rule = rule("private-files", "内部资料", "只给知道密码的人看", "/upload/private/**");
        Mockito.when(service.findMatchedRule("/upload/private/report.pdf"))
            .thenReturn(Mono.just(rule));
        var templateNameResolver = templateNameResolver();
        var client = client(service, templateNameResolver);

        client.get()
            .uri(SafeBoxConstants.PUBLIC_UNLOCK_PAGE_PATH + "?path=/upload/private/report.pdf")
            .exchange()
            .expectStatus().isOk()
            .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML)
            .expectBody(String.class)
            .value(body -> {
                assertThat(body)
                    .contains("data-template=\"safebox-unlock\"")
                    .contains("data-rule=\"private-files\"")
                    .contains("data-unlock-page=\"/safebox/unlock\"")
                    .contains("<h1>内部资料</h1>")
                    .contains("<p class=\"description\">只给知道密码的人看</p>")
                    .contains("action=\"/apis/public.safebox.muyin.site/v1alpha1/unlock\"")
                    .contains("name=\"path\" value=\"/upload/private/report.pdf\"");
                assertThat(body)
                    .doesNotContain("class=\"error\"");
            });

        verify(service).findMatchedRule("/upload/private/report.pdf");
        verify(templateNameResolver).resolveTemplateNameOrDefault(any(), eq("safebox-unlock"));
    }

    @Test
    void fixedUnlockPageShouldReturnBadRequestWhenPathIsMissing() {
        var service = Mockito.mock(SafeBoxRuleService.class);
        var client = client(service, templateNameResolver());

        client.get()
            .uri(SafeBoxConstants.PUBLIC_UNLOCK_PAGE_PATH)
            .exchange()
            .expectStatus().isBadRequest();

        Mockito.verifyNoInteractions(service);
    }

    @Test
    void fixedUnlockPageShouldReturnNotFoundWhenNoRuleMatchesPath() {
        var service = Mockito.mock(SafeBoxRuleService.class);
        Mockito.when(service.findMatchedRule("/upload/public/report.pdf"))
            .thenReturn(Mono.empty());
        var client = client(service, templateNameResolver());

        client.get()
            .uri(SafeBoxConstants.PUBLIC_UNLOCK_PAGE_PATH + "?path=/upload/public/report.pdf")
            .exchange()
            .expectStatus().isNotFound();

        verify(service).findMatchedRule("/upload/public/report.pdf");
    }

    @Test
    void wrongPasswordShouldRedirectBackToFixedUnlockPageAndRenderErrorMessage() {
        var service = Mockito.mock(SafeBoxRuleService.class);
        var rule = rule("private-files", "内部资料", "只给知道密码的人看", "/upload/private/**");
        Mockito.when(service.findMatchedRule("/upload/private/report.pdf"))
            .thenReturn(Mono.just(rule));
        Mockito.when(service.verifyPassword(rule, "wrong-password"))
            .thenReturn(Mono.just(false));
        var client = client(service, templateNameResolver());

        var location = client.post()
            .uri(SafeBoxConstants.PUBLIC_UNLOCK_PATH)
            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
            .bodyValue("path=/upload/private/report.pdf&password=wrong-password")
            .exchange()
            .expectStatus().isSeeOther()
            .expectHeader().valueMatches("Location",
                "/safebox/unlock\\?path=/upload/private/report\\.pdf&error=invalid-password")
            .returnResult(Void.class)
            .getResponseHeaders()
            .getLocation();

        assertThat(location).isNotNull();

        client.get()
            .uri(location)
            .exchange()
            .expectStatus().isOk()
            .expectBody(String.class)
            .value(body -> assertThat(body)
                .contains("<p class=\"error\">密码不正确。</p>")
                .contains("name=\"path\" value=\"/upload/private/report.pdf\""));

        verify(service).verifyPassword(rule, "wrong-password");
    }

    @Test
    void defaultUnlockTemplateShouldUseFixedUnlockPageVariables() throws IOException {
        var resource = new ClassPathResource("templates/safebox-unlock.html");
        assertThat(resource.exists()).isTrue();

        var html = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

        assertThat(html)
            .contains("th:text=\"${displayName}\"")
            .contains("th:text=\"${description}\"")
            .contains("th:if=\"${error != null and error != ''}\"")
            .contains("th:text=\"${error}\"")
            .contains("th:action=\"${unlockAction}\"")
            .contains("name=\"path\" th:value=\"${path}\"");
    }

    private static WebTestClient client(SafeBoxRuleService service, TemplateNameResolver templateNameResolver) {
        var pageRoutes = new SafeBoxUnlockPageRoutes(service, templateNameResolver);
        var unlockRoutes = new SafeBoxUnlockRoutes(service, testTokens(), new site.muyin.safebox.service.SafeBoxAttemptLimiter());
        RouterFunctions.Builder builder = RouterFunctions.route();
        builder.add(new SafeBoxThemeRouter().safeBoxThemeRouterFunction(pageRoutes, Mockito.mock(site.muyin.safebox.endpoint.routes.SafeBoxGrantPageRoutes.class)));
        builder.POST(SafeBoxConstants.PUBLIC_UNLOCK_PATH, unlockRoutes::unlock);
        return WebTestClient.bindToRouterFunction(builder.build())
            .handlerStrategies(HandlerStrategies.builder()
                .viewResolver(new ModelRenderingViewResolver())
                .build())
            .build();
    }

    private static TemplateNameResolver templateNameResolver() {
        var resolver = Mockito.mock(TemplateNameResolver.class);
        Mockito.when(resolver.resolveTemplateNameOrDefault(any(), eq(SafeBoxConstants.PUBLIC_UNLOCK_PAGE_TEMPLATE)))
            .thenReturn(Mono.just(SafeBoxConstants.PUBLIC_UNLOCK_PAGE_TEMPLATE));
        return resolver;
    }

    private static SafeBoxRule rule(String name, String displayName, String description, String pathPattern) {
        var metadata = new Metadata();
        metadata.setName(name);
        var rule = new SafeBoxRule();
        rule.setMetadata(metadata);
        rule.setSpec(new SafeBoxRule.Spec()
            .setDisplayName(displayName)
            .setDescription(description)
            .setEnabled(true)
            .setPathPatterns(List.of(pathPattern))
            .setTtlSeconds(3600L));
        return rule;
    }

    private static final class ModelRenderingViewResolver implements ViewResolver {

        @Override
        public Mono<View> resolveViewName(String viewName, Locale locale) {
            return Mono.just(new ModelRenderingView(viewName));
        }
    }

    private record ModelRenderingView(String viewName) implements View {

        @Override
        public List<MediaType> getSupportedMediaTypes() {
            return List.of(MediaType.TEXT_HTML);
        }

        @Override
        public Mono<Void> render(Map<String, ?> model, MediaType contentType, ServerWebExchange exchange) {
            exchange.getResponse().getHeaders().setContentType(MediaType.TEXT_HTML);
            var body = """
                <!doctype html>
                <html>
                <body data-template="%s" data-rule="%s" data-unlock-page="%s">
                  <h1>%s</h1>
                  <p class="description">%s</p>
                  %s
                  <form method="post" action="%s">
                    <input type="hidden" name="path" value="%s">
                  </form>
                </body>
                </html>
                """.formatted(
                escape(viewName),
                ruleName(model.get("rule")),
                escape(model.get("unlockPagePath")),
                escape(model.get("displayName")),
                escape(model.get("description")),
                error(model.get("error")),
                escape(model.get("unlockAction")),
                escape(model.get("path"))
            );
            DataBuffer buffer = exchange.getResponse().bufferFactory()
                .wrap(body.getBytes(StandardCharsets.UTF_8));
            return exchange.getResponse().writeWith(Mono.just(buffer));
        }

        private static String error(Object error) {
            if (error == null) {
                return "";
            }
            return "<p class=\"error\">%s</p>".formatted(escape(error));
        }

        private static String ruleName(Object rule) {
            if (rule instanceof SafeBoxRule safeBoxRule && safeBoxRule.getMetadata() != null) {
                return escape(safeBoxRule.getMetadata().getName());
            }
            return "";
        }

        private static String escape(Object value) {
            return HtmlUtils.htmlEscape(value == null ? "" : value.toString());
        }
    }
    private static SafeBoxTokenService testTokens() {
        var credentials = Mockito.mock(site.muyin.safebox.service.SafeBoxCredentialService.class);
        Mockito.when(credentials.signingKey(Mockito.any())).thenReturn(Mono.just("test-server-key"));
        return new SafeBoxTokenService(credentials);
    }

}
