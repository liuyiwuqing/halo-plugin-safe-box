package site.muyin.safebox.endpoint.routes;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import run.halo.app.extension.Metadata;
import run.halo.app.extension.Unstructured;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.SafeBoxRuleService;
import static org.assertj.core.api.Assertions.assertThat;

class SafeBoxRulePrivacyTest {
    @Test
    void detailAndThemeViewDoNotExposeCredentialMaterial() throws Exception {
        var rule = new SafeBoxRule();
        var metadata = new Metadata(); metadata.setName("private-rule"); rule.setMetadata(metadata);
        rule.setSpec(new SafeBoxRule.Spec().setDisplayName("Private")
            .setPasswordHash("sha256$legacy$private-hash").setCredentialSecretName("private-secret")
            .setPathPatterns(List.of("/private")));
        var service = Mockito.mock(SafeBoxRuleService.class);
        Mockito.when(service.getByName("private-rule")).thenReturn(Mono.just(rule));
        WebTestClient.bindToRouterFunction(new SafeBoxRuleRoutes(service).consoleRoutes()).build()
            .get().uri("/private-rule").exchange().expectStatus().isOk().expectBody(String.class)
            .value(json -> assertThat(json).doesNotContain("private-hash", "private-secret"));
        var view = site.muyin.safebox.model.SafeBoxRuleViews.publicView(rule);
        assertThat(view.getSpec().getPasswordHash()).isNull();
        assertThat(view.getSpec().getCredentialSecretName()).isNull();
        assertThat(rule.getSpec().getPasswordHash()).isEqualTo("sha256$legacy$private-hash");
        assertThat(Unstructured.OBJECT_MAPPER.writeValueAsString(rule)).doesNotContain("private-hash");
    }
}
