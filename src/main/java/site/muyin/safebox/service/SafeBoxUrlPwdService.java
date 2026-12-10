package site.muyin.safebox.service;

import static site.muyin.safebox.constant.SafeBoxConstants.PLUGIN_CONFIG_MAP_NAME;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicReference;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;
import run.halo.app.extension.ConfigMap;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.plugin.PluginConfigUpdatedEvent;
import site.muyin.safebox.model.SafeBoxUrlPwdSetting;

/**
 * URL 密码模式的签名密钥与凭据 token。签名密钥来自插件配置（urlPwd.signatureKey），
 * 为必填项：首次启动时自动生成并写入配置，之后只使用配置中的值。
 * 凭据是 HMAC 签名，绑定规则名、密码哈希与授权版本，改密钥或改密都会使其失效。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SafeBoxUrlPwdService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int MAX_TOKEN_LENGTH = 4096;
    private static final int CONFIG_KEY_LENGTH = 24;
    private static final String SIGNATURE_KEY_FIELD = "signatureKey";

    private final ReactiveExtensionClient client;

    /** 当前生效的签名密钥，来自必填的插件配置。 */
    private volatile byte[] key;

    /** 进行中的初始化，用于合并并发请求，避免重复生成并写入密钥。 */
    private final AtomicReference<Mono<Void>> initializing = new AtomicReference<>();

    /** 启动时读取签名密钥；字段不存在或为空时生成并写入配置，使其出现在设置页。 */
    public Mono<Void> initialize() {
        return readConfigSignatureKey()
            .flatMap(configured -> {
                if (configured.isBlank()) {
                    var generated = generateConfigKey();
                    // 写回后再读一次，以落盘结果为准：并发下两个写入只会有一个生效，
                    // 内存密钥必须等于配置里的值，否则重启后签名会整体变化。
                    return persistConfigSignatureKey(generated)
                        .then(readConfigSignatureKey())
                        .map(persisted -> persisted.isBlank() ? generated : persisted);
                }
                return Mono.just(configured);
            })
            .doOnNext(configured -> this.key = deriveKey(configured))
            .then();
    }

    /**
     * 确保签名密钥已就绪。插件启动时只做后台初始化，若那时失败（或请求早于初始化完成），
     * 由调用方在此处补一次；并发的补初始化会合并成一次，失败后再调用可重试。
     */
    public Mono<Void> ensureInitialized() {
        if (key != null) {
            return Mono.empty();
        }
        return Mono.defer(() -> {
            var pending = initializing.get();
            if (pending != null) {
                return pending;
            }
            var started = initialize()
                .doFinally(signal -> initializing.set(null))
                .cache();
            if (initializing.compareAndSet(null, started)) {
                return started;
            }
            return Mono.defer(() -> {
                var winner = initializing.get();
                return winner == null ? Mono.empty() : winner;
            });
        });
    }

    /** 取当前签名密钥；尚未初始化时就地初始化一次。 */
    private Mono<byte[]> signingKey() {
        var current = this.key;
        if (current != null) {
            return Mono.just(current);
        }
        return ensureInitialized().then(Mono.fromSupplier(() -> {
            var initialized = this.key;
            if (initialized == null) {
                throw new IllegalStateException("URL 密码签名密钥尚未初始化");
            }
            return initialized;
        }));
    }

    private Mono<String> readConfigSignatureKey() {
        return client.fetch(ConfigMap.class, PLUGIN_CONFIG_MAP_NAME)
            .map(configMap -> {
                var raw = configMap.getData() == null
                    ? null : configMap.getData().get(SafeBoxUrlPwdSetting.GROUP);
                if (raw == null || raw.isBlank()) {
                    return "";
                }
                try {
                    JsonNode parsed = MAPPER.readTree(raw);
                    var field = parsed.get(SIGNATURE_KEY_FIELD);
                    return field == null || field.isNull() ? "" : field.asText();
                } catch (Exception e) {
                    return "";
                }
            })
            .defaultIfEmpty("");
    }

    /**
     * 配置变更后同步内存密钥。字段未提交时保持现状；提交了非空值时立即生效；
     * 提交空值（设置页清空）按「留空会重新生成」处理，生成新密钥并写回配置，
     * 避免出现「内存还是旧密钥、配置已经为空」的不一致状态。
     */
    @EventListener
    public void onConfigUpdated(PluginConfigUpdatedEvent event) {
        // 事件回调不能阻塞，写回配置这一步异步完成；失败只记日志，下次签发会再补。
        applyConfigUpdate(event)
            .subscribe(ignored -> {
            }, error -> log.error("签名密钥配置变更处理失败", error));
    }

    Mono<Void> applyConfigUpdate(PluginConfigUpdatedEvent event) {
        var values = event.getNewSettingValues();
        if (values == null) {
            return Mono.empty();
        }
        var group = values.get(SafeBoxUrlPwdSetting.GROUP);
        if (group == null) {
            return Mono.empty();
        }
        var field = group.get(SIGNATURE_KEY_FIELD);
        if (field == null || field.isNull()) {
            // 本次提交没有这个字段，视为未变更。
            return Mono.empty();
        }
        var configured = field.asText();
        if (!configured.isBlank()) {
            this.key = deriveKey(configured);
            return Mono.empty();
        }
        return Mono.defer(() -> key == null
            // 尚未就绪（启动初始化还没成功）时不在这里抢先，交给启动或首次签发处理。
            ? Mono.empty()
            : initialize());
    }

    private static byte[] deriveKey(String configured) {
        try {
            return MessageDigest.getInstance("SHA-256")
                .digest(configured.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private static String generateConfigKey() {
        var bytes = new byte[CONFIG_KEY_LENGTH];
        RANDOM.nextBytes(bytes);
        return ENCODER.encodeToString(bytes);
    }

    /** 把生成的密钥写回插件 ConfigMap 的 urlPwd 分组，使设置页可见可改。 */
    private Mono<Void> persistConfigSignatureKey(String value) {
        return Mono.defer(() -> client.fetch(ConfigMap.class, PLUGIN_CONFIG_MAP_NAME)
                .flatMap(configMap -> {
                    var data = configMap.getData() == null
                        ? new HashMap<String, String>() : new HashMap<>(configMap.getData());
                    var raw = data.get(SafeBoxUrlPwdSetting.GROUP);
                    ObjectNode group;
                    if (raw != null && !raw.isBlank()) {
                        try {
                            JsonNode parsed = MAPPER.readTree(raw);
                            group = parsed.isObject() ? (ObjectNode) parsed : MAPPER.createObjectNode();
                        } catch (Exception e) {
                            group = MAPPER.createObjectNode();
                        }
                    } else {
                        group = MAPPER.createObjectNode();
                    }
                    group.put(SIGNATURE_KEY_FIELD, value);
                    data.put(SafeBoxUrlPwdSetting.GROUP, group.toString());
                    configMap.setData(data);
                    return client.update(configMap);
                }))
            // 与设置页保存并发时会撞上乐观锁，重试时整段重新读取 ConfigMap。
            .retryWhen(Retry.max(3).filter(OptimisticLockingFailureException.class::isInstance)
                .onRetryExhaustedThrow((spec, signal) -> signal.failure()))
            .then();
    }

    /**
     * 签发 URL 密码凭据：HMAC(当前签名密钥, 规则名 + 当前密码哈希 + 授权版本) 的前 16 字节，
     * Base64URL 编码，约 22 字符。规则名、密码哈希与授权版本均参与签名，
     * 改密、改签名密钥或撤销全部授权后签名变化即失效。
     */
    public Mono<String> issue(String ruleName, String passwordHash, String accessVersion) {
        return signingKey().map(resolved -> signature(resolved, ruleName, passwordHash, accessVersion));
    }

    private static String signature(byte[] signingKey, String ruleName, String passwordHash,
        String accessVersion) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signingKey, "HmacSHA256"));
            var version = accessVersion == null || accessVersion.isBlank() ? "legacy" : accessVersion;
            var payload = (ruleName == null ? "" : ruleName) + "\u0000"
                + (passwordHash == null ? "" : passwordHash) + "\u0000" + version;
            var full = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return ENCODER.encodeToString(Arrays.copyOf(full, 16));
        } catch (Exception e) {
            throw new IllegalStateException("无法生成永久链接签名", e);
        }
    }

    /**
     * 校验凭据：签名绑定当前签名密钥、规则名、密码哈希与授权版本，任一是新值都会失效。
     * 密钥不可用（初始化失败）时按校验失败处理，既不初始化也不抛错，避免把游客请求变成 5xx。
     */
    public Mono<Boolean> verify(String token, String expectedRuleName, String passwordHash,
        String accessVersion) {
        var current = this.key;
        if (current == null || token == null || token.length() > MAX_TOKEN_LENGTH) {
            return Mono.just(false);
        }
        return Mono.fromSupplier(() -> MessageDigest.isEqual(
            token.getBytes(StandardCharsets.UTF_8),
            signature(current, expectedRuleName, passwordHash, accessVersion)
                .getBytes(StandardCharsets.UTF_8)));
    }
}
