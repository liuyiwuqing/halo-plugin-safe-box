package site.muyin.safebox.service;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import run.halo.app.extension.Metadata;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.extension.Secret;
import run.halo.app.extension.Unstructured;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.util.PasswordHash;

/** Password material and signing keys never leave Halo Secret storage. */
@Service
@RequiredArgsConstructor
@Slf4j
public class SafeBoxCredentialService {
    private final ReactiveExtensionClient client;
    private static final SecureRandom RANDOM = new SecureRandom();

    /** Persist the new reference before retiring old material; failed writes keep the active secret intact. */
    public Mono<SafeBoxRule> persist(SafeBoxRule rule, String password,
        Function<SafeBoxRule, Mono<SafeBoxRule>> writer) {
        return Mono.defer(() -> {
            var previousReference = rule.getSpec().getCredentialSecretName();
            return prepare(copy(rule), password).flatMap(prepared -> {
                var newReference = prepared.getSpec().getCredentialSecretName();
                var changed = !Objects.equals(previousReference, newReference);
                return Mono.defer(() -> writer.apply(prepared))
                    .switchIfEmpty(Mono.error(new IllegalStateException("保险箱规则未保存")))
                    .onErrorResume(error -> (changed
                        ? cleanupUnreferenced(rule.getMetadata().getName(), newReference)
                            .onErrorResume(cleanupError -> {
                                error.addSuppressed(cleanupError);
                                return Mono.empty();
                            })
                        : Mono.<Void>empty()).then(Mono.error(error)))
                    .flatMap(saved -> (changed
                        ? cleanupUnreferenced(saved.getMetadata().getName(), previousReference)
                            .onErrorResume(cleanupError -> {
                                log.warn("Unable to remove retired SafeBox credential {}", previousReference, cleanupError);
                                return Mono.empty();
                            })
                        : Mono.<Void>empty()).thenReturn(saved));
            });
        });
    }

    /** Prepare an immutable credential reference before the caller persists its rule. */
    public Mono<SafeBoxRule> prepare(SafeBoxRule rule, String password) {
        return Mono.defer(() -> {
            if (!StringUtils.hasText(password) && StringUtils.hasText(rule.getSpec().getCredentialSecretName())) {
                rule.getSpec().setPasswordHash(null);
                return Mono.just(rule);
            }
            return Mono.fromCallable(() -> StringUtils.hasText(password)
                    ? PasswordHash.create(password) : rule.getSpec().getPasswordHash())
                .subscribeOn(Schedulers.boundedElastic())
                .switchIfEmpty(Mono.error(new IllegalStateException("保险箱凭据缺失，请重新设置密码")))
                .flatMap(hash -> createSecret(hash, rule.getMetadata().getName()))
                .map(secret -> {
                    rule.getSpec().setCredentialSecretName(secret.getMetadata().getName());
                    rule.getSpec().setPasswordHash(null);
                    if (StringUtils.hasText(password)) {
                        rule.getSpec().setAccessVersion(UUID.randomUUID().toString());
                    }
                    return rule;
                });
        });
    }

    public Mono<Boolean> verify(SafeBoxRule rule, String password) {
        return verify(rule, password, true)
            .onErrorResume(CredentialUnavailableException.class, error -> Mono.just(false));
    }

    private Mono<Boolean> verify(SafeBoxRule rule, String password, boolean retryUpgrade) {
        return material(rule).flatMap(secret -> Mono.fromCallable(() ->
                PasswordHash.matches(password, value(secret, "passwordHash")))
            .subscribeOn(Schedulers.boundedElastic())
            .flatMap(matches -> {
                if (!matches || !value(secret, "passwordHash").startsWith("sha256$")) {
                    return Mono.just(matches);
                }
                return Mono.fromCallable(() -> PasswordHash.create(password))
                    .subscribeOn(Schedulers.boundedElastic())
                    .flatMap(hash -> {
                        var updated = Unstructured.OBJECT_MAPPER.convertValue(secret, Secret.class);
                        updated.setData(new java.util.HashMap<>(secret.getData()));
                        updated.getData().put("passwordHash", hash.getBytes(StandardCharsets.UTF_8));
                        return client.update(updated).thenReturn(true)
                            .onErrorResume(OptimisticLockingFailureException.class, error -> retryUpgrade
                                ? revalidateAfterUpgradeConflict(rule, password)
                                : Mono.error(error));
                    });
            }));
    }

    private Mono<Boolean> revalidateAfterUpgradeConflict(SafeBoxRule rule, String password) {
        // Another unlock may have upgraded the hash, or an administrator may have replaced the password.
        // Recheck the winning credential before signing; never turn a failed CAS into a successful unlock.
        return client.fetch(SafeBoxRule.class, rule.getMetadata().getName())
            .filter(current -> current.getMetadata().getDeletionTimestamp() == null
                && current.getSpec() != null && !Boolean.FALSE.equals(current.getSpec().getEnabled()))
            .flatMap(current -> {
                rule.setMetadata(current.getMetadata());
                rule.setSpec(current.getSpec());
                return verify(rule, password, false);
            })
            .defaultIfEmpty(false);
    }

    public Mono<String> signingKey(SafeBoxRule rule) {
        return material(rule).map(secret -> value(secret, "signingKey"));
    }

    /** 读取规则当前的密码哈希，用于校验凭据绑定型令牌（如永久链接）。 */
    public Mono<String> passwordHash(SafeBoxRule rule) {
        return material(rule).map(secret -> value(secret, "passwordHash"));
    }

    private Mono<Secret> material(SafeBoxRule rule) {
        return Mono.defer(() -> {
            var reference = rule.getSpec().getCredentialSecretName();
            if (StringUtils.hasText(reference)) {
                return fetchSecret(reference);
            }
            // A concurrent migration can win the extension version check. Reuse its persisted reference once.
            return persist(rule, null, prepared -> client.update(toUnstructured(prepared))
                    .map(updated -> Unstructured.OBJECT_MAPPER.convertValue(updated, SafeBoxRule.class)))
                .onErrorResume(OptimisticLockingFailureException.class, error ->
                    client.fetch(SafeBoxRule.class, rule.getMetadata().getName())
                        .filter(current -> current.getMetadata().getDeletionTimestamp() == null
                            && current.getSpec() != null
                            && StringUtils.hasText(current.getSpec().getCredentialSecretName()))
                        .switchIfEmpty(Mono.error(error)))
                .flatMap(current -> {
                    rule.setSpec(current.getSpec());
                    return fetchSecret(current.getSpec().getCredentialSecretName());
                });
        });
    }

    private Mono<Secret> fetchSecret(String reference) {
        return client.fetch(Secret.class, reference)
            .filter(secret -> secret.getMetadata() != null && secret.getMetadata().getDeletionTimestamp() == null)
            .switchIfEmpty(Mono.error(new CredentialUnavailableException()));
    }

    /** A retired reference is an authentication miss; storage failures and malformed secrets remain errors. */
    public static final class CredentialUnavailableException extends IllegalStateException {
        public CredentialUnavailableException() {
            super("保险箱凭据不可用");
        }
    }

    private Mono<Void> cleanupUnreferenced(String ruleName, String reference) {
        if (!StringUtils.hasText(reference)) {
            return Mono.empty();
        }
        // A failed response does not prove the write failed. Never delete a reference the store currently uses.
        return client.fetch(SafeBoxRule.class, ruleName)
            .map(current -> current.getSpec() != null
                && Objects.equals(reference, current.getSpec().getCredentialSecretName()))
            .defaultIfEmpty(false)
            .flatMap(inUse -> inUse ? Mono.<Void>empty()
                : client.fetch(Secret.class, reference).flatMap(client::delete).then());
    }

    private static SafeBoxRule copy(SafeBoxRule rule) {
        var copied = Unstructured.OBJECT_MAPPER.convertValue(rule, SafeBoxRule.class);
        // WRITE_ONLY excludes legacy hashes from serialization, but migration still needs the internal value.
        copied.getSpec().setPasswordHash(rule.getSpec().getPasswordHash());
        return copied;
    }

    private Mono<Secret> createSecret(String hash, String ruleName) {
        var key = new byte[32];
        RANDOM.nextBytes(key);
        var secret = new Secret();
        var metadata = new Metadata();
        metadata.setName("safebox-credential-" + UUID.randomUUID());
        metadata.setLabels(Map.of("safebox.muyin.site/rule", ruleName));
        secret.setMetadata(metadata);
        secret.setType(Secret.SECRET_TYPE_OPAQUE);
        secret.setData(new java.util.HashMap<>(Map.of(
            "passwordHash", hash.getBytes(StandardCharsets.UTF_8),
            "signingKey", Base64.getUrlEncoder().withoutPadding().encode(key))));
        return client.create(secret);
    }

    private static String value(Secret secret, String key) {
        var bytes = secret.getData() == null ? null : secret.getData().get(key);
        if (bytes == null || bytes.length == 0) {
            throw new IllegalStateException("保险箱凭据不完整");
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static Unstructured toUnstructured(SafeBoxRule rule) {
        return new Unstructured(Unstructured.OBJECT_MAPPER.convertValue(rule, Map.class));
    }
}
