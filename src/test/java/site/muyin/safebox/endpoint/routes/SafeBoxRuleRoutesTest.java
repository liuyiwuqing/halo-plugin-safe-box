package site.muyin.safebox.endpoint.routes;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import site.muyin.safebox.model.SafeBoxRuleMatchPreview;
import site.muyin.safebox.model.SafeBoxRuleTargetType;
import site.muyin.safebox.service.SafeBoxRuleService;

import static org.mockito.Mockito.verify;

class SafeBoxRuleRoutesTest {

    @Test
    void matchPreviewShouldExposeReadOnlyDebugEndpointBeforeRuleDetailRoute() {
        var service = Mockito.mock(SafeBoxRuleService.class);
        Mockito.when(service.previewMatch("/upload/private/report.pdf", null))
            .thenReturn(Mono.just(new SafeBoxRuleMatchPreview()
                .setInput("/upload/private/report.pdf")
                .setNormalizedPath("/upload/private/report.pdf")
                .setMatched(false)
                .setMatches(List.of())));
        var client = WebTestClient.bindToRouterFunction(new SafeBoxRuleRoutes(service).consoleRoutes())
            .build();

        client.get()
            .uri("/match-preview?path=/upload/private/report.pdf")
            .exchange()
            .expectStatus().isOk()
            .expectBody()
            .jsonPath("$.normalizedPath").isEqualTo("/upload/private/report.pdf")
            .jsonPath("$.matched").isEqualTo(false);

        verify(service).previewMatch("/upload/private/report.pdf", null);
    }

    @Test
    void matchPreviewShouldForwardOptionalTargetTypeFilter() {
        var service = Mockito.mock(SafeBoxRuleService.class);
        Mockito.when(service.previewMatch("/private-page", SafeBoxRuleTargetType.ROUTE))
            .thenReturn(Mono.just(new SafeBoxRuleMatchPreview()
                .setInput("/private-page")
                .setNormalizedPath("/private-page")
                .setMatched(false)
                .setMatches(List.of())));
        var client = WebTestClient.bindToRouterFunction(new SafeBoxRuleRoutes(service).consoleRoutes())
            .build();

        client.get()
            .uri("/match-preview?path=/private-page&targetType=ROUTE")
            .exchange()
            .expectStatus().isOk()
            .expectBody()
            .jsonPath("$.normalizedPath").isEqualTo("/private-page");

        verify(service).previewMatch("/private-page", SafeBoxRuleTargetType.ROUTE);
    }
}
