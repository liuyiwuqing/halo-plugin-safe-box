package site.muyin.safebox.endpoint.routes;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.server.HandlerStrategies;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.result.view.View;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import run.halo.app.extension.Metadata;
import run.halo.app.theme.TemplateNameResolver;
import site.muyin.safebox.model.SafeBoxGrantExchange;
import site.muyin.safebox.scheme.SafeBoxGrant;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.SafeBoxGrantService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.web.reactive.function.server.RequestPredicates.GET;

class SafeBoxGrantPageRoutesTest {
    @Test
    void getShouldOnlyDisplayConfirmationWithNoCredentialOrReferrerCaching() {
        var service = mock(SafeBoxGrantService.class);
        var templateResolver = mock(TemplateNameResolver.class);
        when(templateResolver.resolveTemplateNameOrDefault(any(), eq("safebox-share")))
            .thenReturn(Mono.just("safebox-share"));
        var grant = new SafeBoxGrant();
        var metadata = new Metadata();
        metadata.setName("grant-name");
        grant.setMetadata(metadata);
        grant.setSpec(new SafeBoxGrant.Spec().setPath("/private").setIncludeChildren(false)
            .setExpiresAt(Instant.parse("2026-10-14T08:00:00Z")));
        when(service.inspectShare("grant-name", "credential"))
            .thenReturn(Mono.just(new SafeBoxGrantExchange(grant, new SafeBoxRule())));
        var capturedModel = new AtomicReference<Map<String, ?>>();
        var routes = new SafeBoxGrantPageRoutes(service, templateResolver);
        var view = new View() {
            @Override
            public List<MediaType> getSupportedMediaTypes() {
                return List.of(MediaType.TEXT_HTML);
            }

            @Override
            public Mono<Void> render(Map<String, ?> model, MediaType contentType, ServerWebExchange exchange) {
                capturedModel.set(model);
                var buffer = exchange.getResponse().bufferFactory()
                    .wrap("confirmation".getBytes(StandardCharsets.UTF_8));
                return exchange.getResponse().writeWith(Mono.just(buffer));
            }
        };
        var client = WebTestClient.bindToRouterFunction(RouterFunctions.route(GET(SafeBoxGrantPageRoutes.PAGE_PATH), routes::render))
            .handlerStrategies(HandlerStrategies.builder().viewResolver((name, locale) -> Mono.just(view)).build())
            .build();

        client.get().uri("/safebox/share/grant-name?token=credential").exchange().expectStatus().isOk()
            .expectHeader().valueEquals("Cache-Control", "no-store")
            .expectHeader().valueEquals("Referrer-Policy", "no-referrer")
            .expectHeader().valueEquals("X-Robots-Tag", "noindex, nofollow")
            .expectHeader().doesNotExist("Set-Cookie");

        assertThat(capturedModel.get().get("path")).isEqualTo("/private");
        assertThat(capturedModel.get().get("exchangeAction")).isEqualTo(SafeBoxGrantPageRoutes.EXCHANGE_PATH);
        assertThat(capturedModel.get()).doesNotContainKeys("rule", "grant");
        verify(service, never()).exchangeShare(anyString(), anyString());
    }

    @Test
    void invalidLinkResponseShouldAlsoDisableCachingAndReferrers() {
        var service = mock(SafeBoxGrantService.class);
        when(service.inspectShare("invalid", "credential"))
            .thenReturn(Mono.error(new ResponseStatusException(HttpStatus.FORBIDDEN)));
        var routes = new SafeBoxGrantPageRoutes(service, mock(TemplateNameResolver.class));
        var client = WebTestClient.bindToRouterFunction(RouterFunctions.route(GET(SafeBoxGrantPageRoutes.PAGE_PATH), routes::render))
            .build();

        client.get().uri("/safebox/share/invalid?token=credential").exchange().expectStatus().isForbidden()
            .expectHeader().valueEquals("Cache-Control", "no-store")
            .expectHeader().valueEquals("Referrer-Policy", "no-referrer");
    }
}
