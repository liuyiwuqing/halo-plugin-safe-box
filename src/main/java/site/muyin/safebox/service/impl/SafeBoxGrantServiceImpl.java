package site.muyin.safebox.service.impl;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.Metadata;
import run.halo.app.extension.PageRequestImpl;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.extension.Secret;
import run.halo.app.extension.Unstructured;
import site.muyin.safebox.model.SafeBoxGrantCreated;
import site.muyin.safebox.model.SafeBoxGrantExchange;
import site.muyin.safebox.model.SafeBoxGrantRequest;
import site.muyin.safebox.model.SafeBoxGrantType;
import site.muyin.safebox.scheme.SafeBoxGrant;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.SafeBoxGrantService;
import site.muyin.safebox.service.SafeBoxRuleService;
import site.muyin.safebox.util.PathPatternMatcher;

import static run.halo.app.extension.index.query.Queries.equal;
import static run.halo.app.extension.index.query.Queries.isNull;

/** 临时授权在每次访问时重新验证，可独立撤销且不会扩大规则授予的范围。 */
@Service
public class SafeBoxGrantServiceImpl implements SafeBoxGrantService {
    private static final String NAME_PREFIX = "safebox-grant-";
    private static final String SECRET_PREFIX = "safebox-grant-credential-";
    private static final String HASH_KEY = "credential-hash";
    private static final Duration DEFAULT_LIFETIME = Duration.ofDays(1);
    private static final Duration MAX_LIFETIME = Duration.ofDays(30);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ReactiveExtensionClient client;
    private final SafeBoxRuleService ruleService;
    private final Clock clock;

    @Autowired
    public SafeBoxGrantServiceImpl(ReactiveExtensionClient client, SafeBoxRuleService ruleService) {
        this(client, ruleService, Clock.systemUTC());
    }

    public SafeBoxGrantServiceImpl(ReactiveExtensionClient client, SafeBoxRuleService ruleService, Clock clock) {
        this.client = client;
        this.ruleService = ruleService;
        this.clock = clock;
    }

    @Override
    public Mono<SafeBoxGrantCreated> create(SafeBoxGrantRequest request) {
        return Mono.defer(() -> {
            if (request == null || !StringUtils.hasText(request.getRuleName()) || request.getType() == null) {
                return Mono.error(badRequest("规则和授权类型不能为空"));
            }
            var path = normalizeGrantPath(request.getPath());
            var now = clock.instant();
            var expiresAt = request.getExpiresAt() == null ? now.plus(DEFAULT_LIFETIME) : request.getExpiresAt();
            if (expiresAt.isBefore(now.plusSeconds(60)) || expiresAt.isAfter(now.plus(MAX_LIFETIME))) {
                return Mono.error(badRequest("授权有效期须在 60 秒至 30 天之间"));
            }
            return ruleService.findMatchedRule(path)
                .filter(rule -> usableRule(rule) && request.getRuleName().equals(rule.getMetadata().getName()))
                .switchIfEmpty(Mono.error(badRequest("资源当前命中的启用规则与所选规则不一致")))
                .flatMap(rule -> createGrant(request, path, now, expiresAt, rule));
        });
    }

    private Mono<SafeBoxGrantCreated> createGrant(SafeBoxGrantRequest request, String path, Instant now,
        Instant expiresAt, SafeBoxRule rule) {
        var name = NAME_PREFIX + HexFormat.of().formatHex(randomBytes(12));
        var credential = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes(24));
        var metadata = new Metadata();
        metadata.setName(name);
        var grant = new SafeBoxGrant();
        grant.setMetadata(metadata);
        grant.setSpec(new SafeBoxGrant.Spec()
            .setRuleName(rule.getMetadata().getName()).setPath(path)
            .setIncludeChildren(Boolean.TRUE.equals(request.getIncludeChildren()))
            .setType(request.getType()).setExpiresAt(expiresAt).setRevoked(false).setCreatedAt(now)
            .setAccessVersion(version(rule)));
        var secret = new Secret();
        var secretMetadata = new Metadata();
        secretMetadata.setName(secretName(name));
        secretMetadata.setLabels(Map.of("safebox.muyin.site/grant", name));
        secret.setMetadata(secretMetadata);
        secret.setType(Secret.SECRET_TYPE_OPAQUE);
        secret.setData(Map.of(HASH_KEY, hash(credential)));
        return client.create(secret)
            .flatMap(createdSecret -> client.create(grant)
                .onErrorResume(error -> client.delete(createdSecret)
                    .onErrorResume(cleanupError -> {
                        error.addSuppressed(cleanupError);
                        return Mono.empty();
                    })
                    .then(Mono.error(error))))
            .map(created -> new SafeBoxGrantCreated(created,
                request.getType() == SafeBoxGrantType.CODE ? name + "." + credential : credential,
                request.getType() == SafeBoxGrantType.SHARE
                    ? "/safebox/share/" + name + "?token=" + credential : null));
    }

    @Override
    public Mono<ListResult<SafeBoxGrant>> list(String ruleName, int page, int size) {
        var options = ListOptions.builder();
        if (StringUtils.hasText(ruleName)) {
            options.andQuery(equal("spec.ruleName", ruleName));
        }
        // 排除 Halo 异步删除中、仍带 deletionTimestamp 的记录。
        options.andQuery(isNull("metadata.deletionTimestamp"));
        return client.listBy(SafeBoxGrant.class, options.build(),
            PageRequestImpl.of(Math.max(1, page), Math.max(1, Math.min(100, size)),
                Sort.by(Sort.Order.desc("metadata.creationTimestamp"))));
    }

    @Override
    public Mono<SafeBoxGrant> revoke(String name) {
        return Mono.defer(() -> fetchGrant(name)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "授权不存在")))
                .flatMap(grant -> {
                    if (grant.getSpec() == null || Boolean.TRUE.equals(grant.getSpec().getRevoked())) {
                        return Mono.just(grant);
                    }
                    var updated = copy(grant);
                    updated.getSpec().setRevoked(true);
                    return client.update(updated);
                }))
            .retryWhen(conflictRetry());
    }

    @Override
    public Mono<Void> delete(String name) {
        return Mono.defer(() -> fetchGrant(name)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "授权不存在")))
                .flatMap(grant -> {
                    if (grant.getSpec() == null || !Boolean.TRUE.equals(grant.getSpec().getRevoked())) {
                        return Mono.error(
                            new ResponseStatusException(HttpStatus.BAD_REQUEST, "仅可删除已撤销的授权"));
                    }
                    return client.fetch(Secret.class, secretName(name))
                        .flatMap(secret -> client.delete(secret))
                        .then(client.delete(grant));
                }))
            .then();
    }

    @Override
    public Mono<SafeBoxGrantExchange> inspectShare(String name, String token) {
        return inspect(name, token, SafeBoxGrantType.SHARE, null);
    }

    @Override
    public Mono<SafeBoxGrantExchange> exchangeShare(String name, String token) {
        return exchange(name, token, SafeBoxGrantType.SHARE, null);
    }

    @Override
    public Mono<SafeBoxGrantExchange> exchangeCode(String path, String code) {
        return Mono.defer(() -> {
            if (code == null || code.length() > 128) {
                return Mono.error(invalidGrant());
            }
            var parts = code.trim().split("\\.", -1);
            if (parts.length != 2) {
                return Mono.error(invalidGrant());
            }
            return exchange(parts[0], parts[1], SafeBoxGrantType.CODE, normalizeGrantPath(path));
        });
    }

    private Mono<SafeBoxGrantExchange> exchange(String name, String token, SafeBoxGrantType type, String path) {
        // 冲突后重新读取并校验撤销状态，避免兑换时间更新覆盖并发撤销。
        return Mono.defer(() -> inspect(name, token, type, path)
                .flatMap(exchange -> {
                    var updated = copy(exchange.grant());
                    updated.getSpec().setLastUsedAt(clock.instant());
                    return client.update(updated).map(grant -> new SafeBoxGrantExchange(grant, exchange.rule()));
                }))
            .retryWhen(conflictRetry());
    }

    private Mono<SafeBoxGrantExchange> inspect(String name, String token, SafeBoxGrantType type, String path) {
        return Mono.defer(() -> {
            if (token == null || !token.matches("[A-Za-z0-9_-]{32}")) {
                return Mono.error(invalidGrant());
            }
            return fetchGrant(name)
                .filter(this::active)
                .filter(grant -> type == grant.getSpec().getType())
                .filter(grant -> path == null || covers(grant, path))
                .flatMap(grant -> client.fetch(Secret.class, secretName(name))
                    .filter(secret -> secret.getMetadata() != null && secret.getMetadata().getDeletionTimestamp() == null)
                    .filter(secret -> secret.getData() != null && secret.getData().get(HASH_KEY) != null
                        && MessageDigest.isEqual(hash(token), secret.getData().get(HASH_KEY)))
                    .flatMap(secret -> ruleService.findMatchedRule(path == null ? grant.getSpec().getPath() : path))
                    .filter(rule -> matchesRule(grant, rule))
                    .map(rule -> new SafeBoxGrantExchange(grant, rule)))
                .switchIfEmpty(Mono.error(invalidGrant()));
        });
    }

    @Override
    public Mono<Boolean> validate(String name, SafeBoxRule rule, String path) {
        return Mono.defer(() -> {
            final String normalized;
            try {
                normalized = normalizeGrantPath(path);
            } catch (ResponseStatusException exception) {
                return Mono.just(false);
            }
            return fetchGrant(name)
                .map(grant -> active(grant) && matchesRule(grant, rule) && covers(grant, normalized))
                .defaultIfEmpty(false);
        });
    }

    private Mono<SafeBoxGrant> fetchGrant(String name) {
        if (name == null || !name.matches(NAME_PREFIX + "[0-9a-f]{24}")) {
            return Mono.empty();
        }
        return client.fetch(SafeBoxGrant.class, name);
    }

    private boolean active(SafeBoxGrant grant) {
        return grant.getMetadata() != null && grant.getMetadata().getDeletionTimestamp() == null
            && grant.getSpec() != null && !Boolean.TRUE.equals(grant.getSpec().getRevoked())
            && grant.getSpec().getExpiresAt() != null && clock.instant().isBefore(grant.getSpec().getExpiresAt());
    }

    private static boolean matchesRule(SafeBoxGrant grant, SafeBoxRule rule) {
        return usableRule(rule) && Objects.equals(grant.getSpec().getRuleName(), rule.getMetadata().getName())
            && Objects.equals(grant.getSpec().getAccessVersion(), version(rule));
    }

    private static boolean usableRule(SafeBoxRule rule) {
        return rule != null && rule.getMetadata() != null && rule.getMetadata().getDeletionTimestamp() == null
            && rule.getSpec() != null && !Boolean.FALSE.equals(rule.getSpec().getEnabled());
    }

    private static String version(SafeBoxRule rule) {
        return StringUtils.hasText(rule.getSpec().getAccessVersion()) ? rule.getSpec().getAccessVersion() : "legacy";
    }

    private static boolean covers(SafeBoxGrant grant, String path) {
        var scope = grant.getSpec().getPath();
        return scope != null && (scope.equals(path) || Boolean.TRUE.equals(grant.getSpec().getIncludeChildren())
            && path.startsWith("/".equals(scope) ? "/" : scope + "/"));
    }

    public static String normalizeGrantPath(String path) {
        if (!StringUtils.hasText(path) || path.length() > 2048 || !path.startsWith("/")
            || path.startsWith("//") || path.indexOf('\\') >= 0 || path.indexOf('*') >= 0) {
            throw badRequest("请输入不含通配符的本站资源路径");
        }
        try {
            var uri = URI.create(path);
            var lower = path.toLowerCase(Locale.ROOT);
            if (uri.getRawQuery() != null || uri.getRawFragment() != null || uri.getRawAuthority() != null
                || lower.contains("%2f") || lower.contains("%5c") || lower.contains("%2e")
                || !uri.normalize().getRawPath().equals(uri.getRawPath())) {
                throw badRequest("资源路径不能包含查询参数、片段或相对路径片段");
            }
            return PathPatternMatcher.normalizePath(path);
        } catch (IllegalArgumentException exception) {
            throw badRequest("资源路径格式不正确");
        }
    }

    private static byte[] randomBytes(int size) {
        var value = new byte[size];
        RANDOM.nextBytes(value);
        return value;
    }

    private static byte[] hash(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static String secretName(String name) {
        return SECRET_PREFIX + name.substring(NAME_PREFIX.length());
    }

    private static SafeBoxGrant copy(SafeBoxGrant grant) {
        return Unstructured.OBJECT_MAPPER.convertValue(grant, SafeBoxGrant.class);
    }

    private static Retry conflictRetry() {
        return Retry.max(3).filter(OptimisticLockingFailureException.class::isInstance)
            .onRetryExhaustedThrow((spec, signal) -> signal.failure());
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException invalidGrant() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, "授权无效、已到期或已被撤销");
    }
}
