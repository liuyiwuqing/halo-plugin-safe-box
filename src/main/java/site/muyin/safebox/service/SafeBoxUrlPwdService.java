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
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ConfigMap;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.plugin.PluginConfigUpdatedEvent;
import site.muyin.safebox.model.SafeBoxUrlPwdSetting;

/**
 * URL 密码模式的签名密钥与凭据 token。签名密钥来自插件配置（urlPwd.signatureKey），
 * 为必填项：首次启动时自动生成并写入配置，之后只使用配置中的值。
 * 凭据是 HMAC 签名，绑定规则名、密码哈希与授权版本，改密钥或改密都会使其失效。
 */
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

    /** 启动时读取签名密钥；字段不存在或为空时生成并写入配置，使其出现在设置页。 */
    public Mono<Void> initialize() {
        return readConfigSignatureKey()
            .flatMap(configured -> {
                if (configured.isBlank()) {
                    var generated = generateConfigKey();
                    return persistConfigSignatureKey(generated).thenReturn(generated);
                }
                return Mono.just(configured);
            })
            .doOnNext(configured -> this.key = deriveKey(configured))
            .then();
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

    /** 配置变更后同步刷新密钥；必填字段为空时忽略，保持当前密钥不变。 */
    @EventListener
    public void onConfigUpdated(PluginConfigUpdatedEvent event) {
        var values = event.getNewSettingValues();
        if (values == null) {
            return;
        }
        var group = values.get(SafeBoxUrlPwdSetting.GROUP);
        if (group == null) {
            return;
        }
        var field = group.get(SIGNATURE_KEY_FIELD);
        var configured = field == null || field.isNull() ? "" : field.asText();
        if (configured.isBlank()) {
            return;
        }
        this.key = deriveKey(configured);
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
        return client.fetch(ConfigMap.class, PLUGIN_CONFIG_MAP_NAME)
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
            })
            .then();
    }

    /**
     * 签发 URL 密码凭据：HMAC(当前签名密钥, 规则名 + 当前密码哈希 + 授权版本) 的前 16 字节，
     * Base64URL 编码，约 22 字符。规则名、密码哈希与授权版本均参与签名，
     * 改密、改签名密钥或撤销全部授权后签名变化即失效。
     */
    public String issue(String ruleName, String passwordHash, String accessVersion) {
        if (key == null) {
            throw new IllegalStateException("URL 密码密钥尚未初始化");
        }
        return signature(key, ruleName, passwordHash, accessVersion);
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

    /** 校验凭据：签名绑定当前签名密钥、规则名、密码哈希与授权版本，任一是新值都会失效。 */
    public boolean verify(String token, String expectedRuleName, String passwordHash,
        String accessVersion) {
        if (key == null || token == null || token.length() > MAX_TOKEN_LENGTH) {
            return false;
        }
        var expected = signature(key, expectedRuleName, passwordHash, accessVersion);
        return MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8),
            expected.getBytes(StandardCharsets.UTF_8));
    }
}
