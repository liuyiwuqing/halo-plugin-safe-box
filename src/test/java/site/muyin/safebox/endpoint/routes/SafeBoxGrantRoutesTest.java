package site.muyin.safebox.endpoint.routes;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import run.halo.app.extension.Metadata;
import site.muyin.safebox.model.SafeBoxGrantCreated;
import site.muyin.safebox.model.SafeBoxGrantRequest;
import site.muyin.safebox.model.SafeBoxGrantType;
import site.muyin.safebox.scheme.SafeBoxGrant;
import site.muyin.safebox.service.SafeBoxGrantService;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SafeBoxGrantRoutesTest {
    @Test
    void createResponseMustNotBeCached() {
        var service = mock(SafeBoxGrantService.class);
        var grant = grant();
        when(service.create(any())).thenReturn(Mono.just(new SafeBoxGrantCreated(grant, "one-time-secret", "/share")));
        var client = WebTestClient.bindToRouterFunction(new SafeBoxGrantRoutes(service).consoleRoutes()).build();

        client.post().uri("/create").bodyValue(new SafeBoxGrantRequest().setRuleName("rule")
                .setPath("/private").setType(SafeBoxGrantType.SHARE))
            .exchange().expectStatus().isOk().expectHeader().valueEquals("Cache-Control", "no-store")
            .expectBody().jsonPath("$.credential").isEqualTo("one-time-secret")
            .jsonPath("$.grant.spec.path").isEqualTo("/private");
    }

    @Test
    void revokeShouldForwardTheSpecificGrantName() {
        var service = mock(SafeBoxGrantService.class);
        var grant = grant();
        grant.getSpec().setRevoked(true);
        when(service.revoke("grant-name")).thenReturn(Mono.just(grant));
        var client = WebTestClient.bindToRouterFunction(new SafeBoxGrantRoutes(service).consoleRoutes()).build();

        client.post().uri("/grant-name/revoke").exchange().expectStatus().isOk()
            .expectBody().jsonPath("$.spec.revoked").isEqualTo(true)
            .jsonPath("$.credential").doesNotExist();

        verify(service).revoke("grant-name");
    }

    @Test
    void deleteShouldForwardTheSpecificGrantName() {
        var service = mock(SafeBoxGrantService.class);
        when(service.delete("grant-name")).thenReturn(Mono.empty());
        var client = WebTestClient.bindToRouterFunction(new SafeBoxGrantRoutes(service).consoleRoutes()).build();

        client.delete().uri("/grant-name/delete").exchange().expectStatus().isNoContent();

        verify(service).delete("grant-name");
    }

    @Test
    void missingCreateBodyShouldReturnBadRequest() {
        var client = WebTestClient.bindToRouterFunction(new SafeBoxGrantRoutes(mock(SafeBoxGrantService.class))
            .consoleRoutes()).build();

        client.post().uri("/create").exchange().expectStatus().isBadRequest();
    }

    private static SafeBoxGrant grant() {
        var grant = new SafeBoxGrant();
        var metadata = new Metadata();
        metadata.setName("grant-name");
        grant.setMetadata(metadata);
        grant.setSpec(new SafeBoxGrant.Spec().setPath("/private").setRuleName("rule").setType(SafeBoxGrantType.SHARE));
        return grant;
    }
}
