package site.muyin.safebox.service;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import run.halo.app.extension.Metadata;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.extension.Secret;
import run.halo.app.extension.Unstructured;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.util.PasswordHash;
import site.muyin.safebox.util.SafeBoxTokenService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;

class SafeBoxCredentialServiceTest {
    private static final String LEGACY_HASH =
        "sha256$0000$af2f13b25459cfed4a4c95382cf7f491848737730f333dadc20c557b7d0a84a5";
    private final ReactiveExtensionClient client = Mockito.mock(ReactiveExtensionClient.class);
    private final SafeBoxCredentialService credentials = new SafeBoxCredentialService(client);
    private final Map<String, Secret> secrets = new ConcurrentHashMap<>();
    private final AtomicReference<SafeBoxRule> persisted = new AtomicReference<>();

    SafeBoxCredentialServiceTest() {
        Mockito.when(client.create(any(Secret.class))).thenAnswer(call -> {
            Secret secret = call.getArgument(0);
            secrets.put(secret.getMetadata().getName(), secret);
            return Mono.just(secret);
        });
        Mockito.when(client.fetch(eq(Secret.class), anyString()))
            .thenAnswer(call -> Mono.justOrEmpty(secrets.get(call.getArgument(1))));
        Mockito.when(client.delete(any(Secret.class))).thenAnswer(call -> {
            Secret secret = call.getArgument(0);
            secrets.remove(secret.getMetadata().getName());
            return Mono.just(secret);
        });
        Mockito.when(client.update(any(Secret.class))).thenAnswer(call -> {
            Secret secret = call.getArgument(0);
            secrets.put(secret.getMetadata().getName(), secret);
            return Mono.just(secret);
        });
        Mockito.when(client.fetch(eq(SafeBoxRule.class), anyString()))
            .thenAnswer(call -> Mono.justOrEmpty(persisted.get()));
        Mockito.when(client.update(any(Unstructured.class))).thenAnswer(call -> {
            Unstructured value = call.getArgument(0);
            persisted.set(Unstructured.OBJECT_MAPPER.convertValue(value, SafeBoxRule.class));
            return Mono.just(value);
        });
    }

    @Test
    void legacyMigrationShouldKeepAuthorizationVersionAndUpgradeHashAfterCorrectPassword() {
        var legacy = legacyRule();
        persisted.set(legacy);

        var saved = credentials.persist(legacy, null, this::save).block();

        assertThat(saved).isNotNull();
        assertThat(saved.getSpec().getPasswordHash()).isNull();
        assertThat(saved.getSpec().getAccessVersion()).isNull();
        assertThat(legacy.getSpec().getPasswordHash()).isEqualTo(LEGACY_HASH);
        assertThat(credentials.verify(saved, "secret").block()).isTrue();
        assertThat(new String(secrets.get(saved.getSpec().getCredentialSecretName()).getData().get("passwordHash"),
            StandardCharsets.UTF_8)).startsWith("pbkdf2-sha256$");
        assertThat(credentials.verify(saved, "wrong").block()).isFalse();
    }

    @Test
    void failedRuleWriteShouldRemoveOnlyItsNewCredential() {
        var oldRule = existingRule();
        var failure = new IllegalStateException("rule write failed");

        assertThatThrownBy(() -> credentials.persist(oldRule, "replacement", rule -> Mono.error(failure)).block())
            .isSameAs(failure);

        assertThat(secrets).containsOnlyKeys("old-secret");
        assertThat(persisted.get().getSpec().getCredentialSecretName()).isEqualTo("old-secret");
        assertThat(credentials.signingKey(oldRule).block()).isEqualTo("old-key");
    }

    @Test
    void successfulPasswordChangeShouldRetireOldCredentialAfterSavingReference() {
        var oldRule = existingRule();

        var saved = credentials.persist(oldRule, "replacement", this::save).block();

        assertThat(saved).isNotNull();
        assertThat(saved.getSpec().getAccessVersion()).isNotEqualTo("old-version");
        assertThat(secrets).containsOnlyKeys(saved.getSpec().getCredentialSecretName());
        assertThat(credentials.verify(saved, "replacement").block()).isTrue();
    }

    @Test
    void uncertainWriteFailureMustNotDeleteCredentialReferencedByPersistedRule() {
        var oldRule = existingRule();
        var failure = new IllegalStateException("response lost after commit");

        assertThatThrownBy(() -> credentials.persist(oldRule, "replacement", rule -> {
            persisted.set(rule);
            return Mono.error(failure);
        }).block()).isSameAs(failure);

        assertThat(secrets).containsKey(persisted.get().getSpec().getCredentialSecretName());
        assertThat(credentials.verify(persisted.get(), "replacement").block()).isTrue();
    }

    @Test
    void losingMigrationShouldUseWinningPersistedCredentialAndCleanUpItsOwnSecret() {
        existingRule();
        Mockito.when(client.update(any(Unstructured.class)))
            .thenReturn(Mono.error(new OptimisticLockingFailureException("another request migrated first")));

        var key = credentials.signingKey(legacyRule()).block();

        assertThat(key).isEqualTo("old-key");
        assertThat(secrets).containsOnlyKeys("old-secret");
    }

    @Test
    void failedHashUpgradeShouldNotMutateFetchedSecret() {
        var oldRule = existingRule();
        var failure = new IllegalStateException("secret write failed");
        Mockito.when(client.update(any(Secret.class))).thenReturn(Mono.error(failure));

        assertThatThrownBy(() -> credentials.verify(oldRule, "secret").block()).isSameAs(failure);

        assertThat(new String(secrets.get("old-secret").getData().get("passwordHash"), StandardCharsets.UTF_8))
            .isEqualTo(LEGACY_HASH);
    }

    @Test
    void concurrentHashUpgradeShouldRevalidateTheWinningCredential() {
        var oldRule = existingRule();
        var winningHash = PasswordHash.create("secret");
        Mockito.when(client.update(any(Secret.class))).thenAnswer(call -> {
            secrets.get("old-secret").getData().put("passwordHash", winningHash.getBytes(StandardCharsets.UTF_8));
            return Mono.error(new OptimisticLockingFailureException("another unlock upgraded first"));
        });

        assertThat(credentials.verify(oldRule, "secret").block()).isTrue();
        assertThat(credentials.signingKey(oldRule).block()).isEqualTo("old-key");
        Mockito.verify(client).update(any(Secret.class));
    }

    @Test
    void hashUpgradeConflictMustNotAuthorizeAConcurrentPasswordReplacement() {
        var oldRule = existingRule();
        var replacementHash = PasswordHash.create("replacement");
        Mockito.when(client.update(any(Secret.class))).thenAnswer(call -> {
            var replacement = new Secret();
            var metadata = new Metadata();
            metadata.setName("replacement-secret");
            replacement.setMetadata(metadata);
            replacement.setData(Map.of("passwordHash", replacementHash.getBytes(StandardCharsets.UTF_8),
                "signingKey", "replacement-key".getBytes(StandardCharsets.UTF_8)));
            secrets.put("replacement-secret", replacement);
            var current = Unstructured.OBJECT_MAPPER.convertValue(persisted.get(), SafeBoxRule.class);
            current.getSpec().setCredentialSecretName("replacement-secret").setAccessVersion("replacement-version");
            persisted.set(current);
            return Mono.error(new OptimisticLockingFailureException("password changed during upgrade"));
        });

        assertThat(credentials.verify(oldRule, "secret").block()).isFalse();
        Mockito.verify(client).update(any(Secret.class));
    }

    @Test
    void repeatedHashUpgradeConflictsShouldRemainBoundedAndFailClosed() {
        var oldRule = existingRule();
        var conflict = new OptimisticLockingFailureException("repeated concurrent writes");
        Mockito.when(client.update(any(Secret.class))).thenReturn(Mono.error(conflict));

        assertThatThrownBy(() -> credentials.verify(oldRule, "secret").block()).isSameAs(conflict);
        Mockito.verify(client, Mockito.times(2)).update(any(Secret.class));
    }

    @Test
    void retiredCredentialShouldRequireUnlockInsteadOfFailingTicketVerification() {
        var oldRule = existingRule();
        var tokens = new SafeBoxTokenService(credentials);
        var passwordTicket = tokens.issue(oldRule, 300).block();
        var grantTicket = tokens.issueGrant(oldRule, "grant-a", 300).block();
        secrets.clear();

        assertThat(tokens.verify(passwordTicket, oldRule).block()).isFalse();
        assertThat(tokens.verifyGrant(grantTicket, oldRule).block()).isEmpty();
        assertThat(credentials.verify(oldRule, "secret").block()).isFalse();
    }

    @Test
    void retiredCredentialMustNeverBeReplacedWhileSigningAnAlreadyVerifiedPassword() {
        var oldRule = existingRule();
        var tokens = new SafeBoxTokenService(credentials);
        secrets.clear();

        assertThatThrownBy(() -> tokens.issue(oldRule, 300).block())
            .isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    private Mono<SafeBoxRule> save(SafeBoxRule rule) {
        persisted.set(rule);
        return Mono.just(rule);
    }

    private SafeBoxRule existingRule() {
        var existing = legacyRule();
        existing.getSpec().setPasswordHash(null).setCredentialSecretName("old-secret").setAccessVersion("old-version");
        var secret = new Secret();
        var metadata = new Metadata();
        metadata.setName("old-secret");
        secret.setMetadata(metadata);
        secret.setData(new HashMap<>(Map.of(
            "passwordHash", LEGACY_HASH.getBytes(StandardCharsets.UTF_8),
            "signingKey", "old-key".getBytes(StandardCharsets.UTF_8))));
        secrets.put("old-secret", secret);
        persisted.set(existing);
        return existing;
    }

    private static SafeBoxRule legacyRule() {
        var rule = new SafeBoxRule();
        var metadata = new Metadata();
        metadata.setName("rule-a");
        rule.setMetadata(metadata);
        rule.setSpec(new SafeBoxRule.Spec().setPasswordHash(LEGACY_HASH));
        return rule;
    }
}
