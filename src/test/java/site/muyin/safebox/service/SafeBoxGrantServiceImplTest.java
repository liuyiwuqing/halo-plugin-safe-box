package site.muyin.safebox.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import run.halo.app.extension.Metadata;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.extension.Secret;
import run.halo.app.extension.Unstructured;
import site.muyin.safebox.model.SafeBoxGrantRequest;
import site.muyin.safebox.model.SafeBoxGrantType;
import site.muyin.safebox.scheme.SafeBoxGrant;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.impl.SafeBoxGrantServiceImpl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SafeBoxGrantServiceImplTest {
    private static final Instant NOW = Instant.parse("2026-10-13T08:00:00Z");
    private static final String NAME = "safebox-grant-0123456789abcdef01234567";
    private static final String TOKEN = "abcdefghijklmnopqrstuvwxyz012345";
    private static final String PATH = "/upload/private/report.pdf";
    private ReactiveExtensionClient client;
    private SafeBoxRuleService ruleService;
    private SafeBoxGrantServiceImpl service;
    private SafeBoxRule rule;

    @BeforeEach
    void setUp() {
        client = mock(ReactiveExtensionClient.class);
        ruleService = mock(SafeBoxRuleService.class);
        service = new SafeBoxGrantServiceImpl(client, ruleService, Clock.fixed(NOW, ZoneOffset.UTC));
        rule = new SafeBoxRule();
        var metadata = new Metadata();
        metadata.setName("private-files");
        rule.setMetadata(metadata);
        rule.setSpec(new SafeBoxRule.Spec().setEnabled(true).setAccessVersion("version-a"));
    }

    @Test
    void createShouldReturnCredentialOnceAndOnlyStoreDigestInSecret() throws Exception {
        when(ruleService.findMatchedRule(PATH)).thenReturn(Mono.just(rule));
        when(client.create(any(Secret.class))).thenAnswer(call -> Mono.just(call.getArgument(0)));
        when(client.create(any(SafeBoxGrant.class))).thenAnswer(call -> Mono.just(call.getArgument(0)));

        var created = service.create(request(SafeBoxGrantType.SHARE)).block();

        assertThat(created).isNotNull();
        assertThat(created.credential()).matches("[A-Za-z0-9_-]{32}");
        assertThat(created.sharePath()).isEqualTo("/safebox/share/" + created.grant().getMetadata().getName()
            + "?token=" + created.credential());
        assertThat(created.grant().getSpec().getExpiresAt()).isEqualTo(NOW.plusSeconds(86400));
        assertThat(created.grant().getSpec().getAccessVersion()).isEqualTo("version-a");
        var secretCaptor = ArgumentCaptor.forClass(Secret.class);
        verify(client).create(secretCaptor.capture());
        var secret = secretCaptor.getValue();
        assertThat(secret.getData().get("credential-hash")).isEqualTo(
            MessageDigest.getInstance("SHA-256").digest(created.credential().getBytes(StandardCharsets.UTF_8)));
        assertThat(Unstructured.OBJECT_MAPPER.writeValueAsString(created.grant()))
            .doesNotContain(created.credential(), "credential-hash", "passwordHash");
        assertThat(Unstructured.OBJECT_MAPPER.writeValueAsString(secret)).doesNotContain(created.credential());
    }

    @Test
    void createCodeShouldReturnLocatorAndRandomCredentialWithNoShareUrl() {
        when(ruleService.findMatchedRule(PATH)).thenReturn(Mono.just(rule));
        when(client.create(any(Secret.class))).thenAnswer(call -> Mono.just(call.getArgument(0)));
        when(client.create(any(SafeBoxGrant.class))).thenAnswer(call -> Mono.just(call.getArgument(0)));

        var created = service.create(request(SafeBoxGrantType.CODE)).block();

        assertThat(created.credential()).matches("safebox-grant-[0-9a-f]{24}\\.[A-Za-z0-9_-]{32}");
        assertThat(created.sharePath()).isNull();
    }

    @Test
    void createShouldRejectResourceThatCurrentlyMatchesAnotherRule() {
        when(ruleService.findMatchedRule(PATH)).thenReturn(Mono.just(rule));

        assertStatus(() -> service.create(request(SafeBoxGrantType.SHARE).setRuleName("another-rule")).block(),
            HttpStatus.BAD_REQUEST);
        verify(client, never()).create(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://evil.example/file", "//evil.example/file", "/private/**", "/private?x=1",
        "/private#part", "/private/../public", "/private/%2e%2e/public", "/private%2fpublic", "/private\\public"})
    void createShouldRejectAmbiguousOrNonLocalPaths(String path) {
        assertStatus(() -> service.create(request(SafeBoxGrantType.SHARE).setPath(path)).block(), HttpStatus.BAD_REQUEST);
        verify(client, never()).create(any());
    }

    @Test
    void createShouldRejectExpiredOrUnboundedGrants() {
        assertStatus(() -> service.create(request(SafeBoxGrantType.SHARE).setExpiresAt(NOW.plusSeconds(59))).block(),
            HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.create(request(SafeBoxGrantType.SHARE).setExpiresAt(NOW.plusSeconds(2592001))).block(),
            HttpStatus.BAD_REQUEST);
        verify(client, never()).create(any());
    }

    @Test
    void failedGrantCreationShouldRemoveNewSecret() {
        when(ruleService.findMatchedRule(PATH)).thenReturn(Mono.just(rule));
        when(client.create(any(Secret.class))).thenAnswer(call -> Mono.just(call.getArgument(0)));
        when(client.create(any(SafeBoxGrant.class))).thenReturn(Mono.error(new IllegalStateException("store unavailable")));
        when(client.delete(any(Secret.class))).thenAnswer(call -> Mono.just(call.getArgument(0)));

        assertThatThrownBy(() -> service.create(request(SafeBoxGrantType.SHARE)).block())
            .isInstanceOf(IllegalStateException.class).hasMessage("store unavailable");
        verify(client).delete(any(Secret.class));
    }

    @Test
    void openingSharePageShouldValidateCredentialWithoutRedeemingIt() throws Exception {
        var grant = grant(SafeBoxGrantType.SHARE);
        stubCredential(grant);

        var inspected = service.inspectShare(NAME, TOKEN).block();

        assertThat(inspected.grant()).isSameAs(grant);
        assertThat(inspected.rule()).isSameAs(rule);
        verify(client, never()).update(any());
    }

    @Test
    void exchangeShouldRejectWrongCredentialAndType() throws Exception {
        stubCredential(grant(SafeBoxGrantType.SHARE));

        assertStatus(() -> service.inspectShare(NAME, "z".repeat(32)).block(), HttpStatus.FORBIDDEN);
        assertStatus(() -> service.exchangeCode(PATH, NAME + "." + TOKEN).block(), HttpStatus.FORBIDDEN);
        verify(client, never()).update(any());
    }

    @Test
    void exchangeCodeShouldOnlyAcceptItsResourceAndRecordRedemption() throws Exception {
        stubCredential(grant(SafeBoxGrantType.CODE));
        when(client.update(any(SafeBoxGrant.class))).thenAnswer(call -> Mono.just(call.getArgument(0)));

        assertStatus(() -> service.exchangeCode("/upload/private/another.pdf", NAME + "." + TOKEN).block(),
            HttpStatus.FORBIDDEN);
        var exchange = service.exchangeCode(PATH, NAME + "." + TOKEN).block();

        assertThat(exchange.grant().getSpec().getLastUsedAt()).isEqualTo(NOW);
        verify(client).update(any(SafeBoxGrant.class));
    }

    @Test
    void validateShouldRejectExpiredRevokedAndRotatedGrants() {
        var grant = grant(SafeBoxGrantType.SHARE);
        when(client.fetch(SafeBoxGrant.class, NAME)).thenReturn(Mono.just(grant));
        assertThat(service.validate(NAME, rule, PATH).block()).isTrue();
        grant.getSpec().setExpiresAt(NOW);
        assertThat(service.validate(NAME, rule, PATH).block()).isFalse();
        grant.getSpec().setExpiresAt(NOW.plusSeconds(3600)).setRevoked(true);
        assertThat(service.validate(NAME, rule, PATH).block()).isFalse();
        grant.getSpec().setRevoked(false);
        rule.getSpec().setAccessVersion("version-b");
        assertThat(service.validate(NAME, rule, PATH).block()).isFalse();
    }

    @Test
    void validateShouldRestrictExactAndSubtreeScopesAtPathBoundary() {
        var grant = grant(SafeBoxGrantType.SHARE);
        grant.getSpec().setPath("/private");
        when(client.fetch(SafeBoxGrant.class, NAME)).thenReturn(Mono.just(grant));
        assertThat(service.validate(NAME, rule, "/private").block()).isTrue();
        assertThat(service.validate(NAME, rule, "/private/file").block()).isFalse();
        grant.getSpec().setIncludeChildren(true);
        assertThat(service.validate(NAME, rule, "/private/file").block()).isTrue();
        assertThat(service.validate(NAME, rule, "/private-other/file").block()).isFalse();
        assertThat(service.validate(NAME, rule, "/private/../public").block()).isFalse();
    }

    @Test
    void validateShouldRejectDeletedRuleAndGrant() {
        var grant = grant(SafeBoxGrantType.SHARE);
        when(client.fetch(SafeBoxGrant.class, NAME)).thenReturn(Mono.just(grant));
        rule.getMetadata().setDeletionTimestamp(NOW);
        assertThat(service.validate(NAME, rule, PATH).block()).isFalse();
        rule.getMetadata().setDeletionTimestamp(null);
        grant.getMetadata().setDeletionTimestamp(NOW);
        assertThat(service.validate(NAME, rule, PATH).block()).isFalse();
    }

    @Test
    void credentialStoreFailureMustNotAuthorizeAccess() {
        when(client.fetch(SafeBoxGrant.class, NAME)).thenReturn(Mono.just(grant(SafeBoxGrantType.SHARE)));
        when(client.fetch(eq(Secret.class), anyString())).thenReturn(Mono.error(new IllegalStateException("offline")));

        assertThatThrownBy(() -> service.exchangeShare(NAME, TOKEN).block())
            .isInstanceOf(IllegalStateException.class).hasMessage("offline");
        verify(client, never()).update(any());
    }

    @Test
    void concurrentRevocationMustWinOverRedemptionTimestampUpdate() throws Exception {
        var grant = grant(SafeBoxGrantType.SHARE);
        stubCredential(grant);
        var revoked = grant(SafeBoxGrantType.SHARE);
        revoked.getSpec().setRevoked(true);
        var reads = new AtomicInteger();
        when(client.fetch(SafeBoxGrant.class, NAME))
            .thenAnswer(call -> Mono.just(reads.getAndIncrement() == 0 ? grant : revoked));
        when(client.update(any(SafeBoxGrant.class)))
            .thenReturn(Mono.error(new OptimisticLockingFailureException("concurrent revoke")));

        assertStatus(() -> service.exchangeShare(NAME, TOKEN).block(), HttpStatus.FORBIDDEN);
        verify(client).update(any(SafeBoxGrant.class));
        assertThat(grant.getSpec().getLastUsedAt()).isNull();
    }

    @Test
    void revokeShouldBeIdempotentAndPreserveOriginalRecord() {
        var grant = grant(SafeBoxGrantType.SHARE);
        when(client.fetch(SafeBoxGrant.class, NAME)).thenReturn(Mono.just(grant));
        when(client.update(any(SafeBoxGrant.class))).thenAnswer(call -> Mono.just(call.getArgument(0)));

        var revoked = service.revoke(NAME).block();

        assertThat(revoked.getSpec().getRevoked()).isTrue();
        assertThat(grant.getSpec().getRevoked()).isFalse();
        when(client.fetch(SafeBoxGrant.class, NAME)).thenReturn(Mono.just(revoked));
        assertThat(service.revoke(NAME).block()).isSameAs(revoked);
        verify(client).update(any(SafeBoxGrant.class));
    }

    @Test
    void deleteShouldRemoveRevokedGrantAndItsCredentialSecret() {
        var grant = grant(SafeBoxGrantType.SHARE);
        grant.getSpec().setRevoked(true);
        var secret = new Secret();
        var metadata = new Metadata();
        metadata.setName("safebox-grant-credential-0123456789abcdef01234567");
        secret.setMetadata(metadata);
        when(client.fetch(SafeBoxGrant.class, NAME)).thenReturn(Mono.just(grant));
        when(client.fetch(eq(Secret.class), anyString())).thenReturn(Mono.just(secret));
        when(client.delete(any(Secret.class))).thenReturn(Mono.empty());
        when(client.delete(any(SafeBoxGrant.class))).thenReturn(Mono.empty());

        service.delete(NAME).block();

        verify(client).delete(secret);
        verify(client).delete(grant);
    }

    @Test
    void deleteShouldRejectActiveGrant() {
        var grant = grant(SafeBoxGrantType.SHARE);
        when(client.fetch(SafeBoxGrant.class, NAME)).thenReturn(Mono.just(grant));

        assertStatus(() -> service.delete(NAME).block(), HttpStatus.BAD_REQUEST);
        verify(client, never()).delete(any(SafeBoxGrant.class));
        verify(client, never()).delete(any(Secret.class));
    }

    private void stubCredential(SafeBoxGrant grant) throws Exception {
        when(client.fetch(SafeBoxGrant.class, NAME)).thenReturn(Mono.just(grant));
        var secret = new Secret();
        var metadata = new Metadata();
        metadata.setName("safebox-grant-credential-0123456789abcdef01234567");
        secret.setMetadata(metadata);
        secret.setData(Map.of("credential-hash", MessageDigest.getInstance("SHA-256")
            .digest(TOKEN.getBytes(StandardCharsets.UTF_8))));
        when(client.fetch(eq(Secret.class), anyString())).thenReturn(Mono.just(secret));
        when(ruleService.findMatchedRule(PATH)).thenReturn(Mono.just(rule));
    }

    private static SafeBoxGrantRequest request(SafeBoxGrantType type) {
        return new SafeBoxGrantRequest().setRuleName("private-files").setPath(PATH).setType(type);
    }

    private static SafeBoxGrant grant(SafeBoxGrantType type) {
        var grant = new SafeBoxGrant();
        var metadata = new Metadata();
        metadata.setName(NAME);
        metadata.setVersion(1L);
        grant.setMetadata(metadata);
        grant.setSpec(new SafeBoxGrant.Spec().setRuleName("private-files").setPath(PATH)
            .setType(type).setExpiresAt(NOW.plusSeconds(3600)).setRevoked(false)
            .setIncludeChildren(false).setAccessVersion("version-a"));
        return grant;
    }

    private static void assertStatus(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, HttpStatus status) {
        assertThatThrownBy(action).isInstanceOfSatisfying(ResponseStatusException.class,
            error -> assertThat(error.getStatusCode()).isEqualTo(status));
    }
}
