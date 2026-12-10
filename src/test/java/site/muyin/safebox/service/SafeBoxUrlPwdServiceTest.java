package site.muyin.safebox.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static site.muyin.safebox.constant.SafeBoxConstants.PLUGIN_CONFIG_MAP_NAME;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ConfigMap;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.extension.Secret;
import run.halo.app.plugin.PluginConfigUpdatedEvent;
import site.muyin.safebox.model.SafeBoxUrlPwdSetting;

class SafeBoxUrlPwdServiceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ReactiveExtensionClient client;
    private ConfigMap configMap;

    @BeforeEach
    void setUp() {
        client = Mockito.mock(ReactiveExtensionClient.class);
        configMap = new ConfigMap();
        configMap.setData(new HashMap<>());
        Mockito.when(client.fetch(Mockito.eq(ConfigMap.class), Mockito.eq(PLUGIN_CONFIG_MAP_NAME)))
            .thenAnswer(call -> Mono.just(configMap));
        Mockito.when(client.update(any(ConfigMap.class))).thenAnswer(call -> {
            ConfigMap cm = call.getArgument(0);
            configMap.setData(cm.getData());
            return Mono.just(cm);
        });
    }

    private SafeBoxUrlPwdService newService() {
        return new SafeBoxUrlPwdService(client);
    }

    private void putSignatureKey(String value) {
        var data = configMap.getData();
        ObjectNode group;
        var raw = data.get(SafeBoxUrlPwdSetting.GROUP);
        if (raw != null && !raw.isBlank()) {
            try {
                group = (ObjectNode) MAPPER.readTree(raw);
            } catch (Exception e) {
                group = MAPPER.createObjectNode();
            }
        } else {
            group = MAPPER.createObjectNode();
        }
        group.put("signatureKey", value);
        data.put(SafeBoxUrlPwdSetting.GROUP, group.toString());
    }

    private String readSignatureKey() {
        var raw = configMap.getData().get(SafeBoxUrlPwdSetting.GROUP);
        if (raw == null) {
            return "";
        }
        try {
            var field = MAPPER.readTree(raw).get("signatureKey");
            return field == null || field.isNull() ? "" : field.asText();
        } catch (Exception e) {
            return "";
        }
    }

    @Test
    void firstStartupShouldGenerateAndPersistConfigKey() {
        var service = newService();
        service.initialize().block();

        assertThat(readSignatureKey()).isNotBlank();
        var token = service.issue("rule", "hash", "v1").block();
        assertThat(service.verify(token, "rule", "hash", "v1").block()).isTrue();
        Mockito.verify(client, Mockito.never()).create(any(Secret.class));
    }

    @Test
    void blankConfigKeyShouldBeRegenerated() {
        putSignatureKey("");
        var service = newService();
        service.initialize().block();

        assertThat(readSignatureKey()).isNotBlank();
        var token = service.issue("rule", "hash", "v1").block();
        assertThat(service.verify(token, "rule", "hash", "v1").block()).isTrue();
    }

    @Test
    void generatedKeyShouldBeBase64UrlBytes() {
        newService().initialize().block();

        var stored = readSignatureKey();
        assertThat(stored).matches("[A-Za-z0-9_-]+");
        assertThat(Base64.getUrlDecoder().decode(stored)).hasSize(24);
    }

    @Test
    void configuredKeyShouldSign() {
        putSignatureKey("my-secret-key");
        var service = newService();
        service.initialize().block();

        var token = service.issue("rule", "hash", "v1").block();
        assertThat(token).matches("[A-Za-z0-9_-]+");
        assertThat(token).doesNotContain(":");
        assertThat(service.verify(token, "rule", "hash", "v1").block()).isTrue();
        assertThat(service.verify(token, "other-rule", "hash", "v1").block()).isFalse();
    }

    @Test
    void tokenShouldBindCurrentPasswordHash() {
        putSignatureKey("my-secret-key");
        var service = newService();
        service.initialize().block();

        var token = service.issue("rule", "old-hash", "v1").block();
        assertThat(service.verify(token, "rule", "old-hash", "v1").block()).isTrue();
        assertThat(service.verify(token, "rule", "new-hash", "v1").block()).isFalse();
    }

    @Test
    void changingAccessVersionShouldInvalidateToken() {
        putSignatureKey("my-secret-key");
        var service = newService();
        service.initialize().block();

        var token = service.issue("rule", "hash", "v1").block();
        assertThat(service.verify(token, "rule", "hash", "v1").block()).isTrue();
        // 撤销全部授权会更新规则的 accessVersion。
        assertThat(service.verify(token, "rule", "hash", "v2").block()).isFalse();
    }

    @Test
    void tamperedTokenShouldFailClosed() {
        putSignatureKey("my-secret-key");
        var service = newService();
        service.initialize().block();
        var token = service.issue("rule", "hash", "v1").block();
        var tampered = token.substring(0, token.length() - 4) + "AAAA";

        assertThat(service.verify(tampered, "rule", "hash", "v1").block()).isFalse();
        assertThat(service.verify("not-base64!", "rule", "hash", "v1").block()).isFalse();
        assertThat(service.verify("A".repeat(5000), "rule", "hash", "v1").block()).isFalse();
        assertThat(service.verify("hash", "rule", "hash", "v1").block()).isFalse();
    }

    @Test
    void changingSignatureKeyShouldInvalidateToken() {
        putSignatureKey("first-key");
        var first = newService();
        first.initialize().block();
        var token = first.issue("rule", "current-hash", "v1").block();
        assertThat(first.verify(token, "rule", "current-hash", "v1").block()).isTrue();

        putSignatureKey("second-key");
        var second = newService();
        second.initialize().block();

        assertThat(second.verify(token, "rule", "current-hash", "v1").block()).isFalse();
    }

    @Test
    void issueShouldRecoverWhenStartupInitializationFailed() {
        putSignatureKey("my-secret-key");
        Mockito.when(client.fetch(Mockito.eq(ConfigMap.class), Mockito.eq(PLUGIN_CONFIG_MAP_NAME)))
            .thenReturn(Mono.error(new IllegalStateException("启动时读配置失败")))
            .thenReturn(Mono.just(configMap));
        var service = newService();

        // 启动时初始化失败：不阻塞、不写坏配置，只是暂时没有密钥。
        assertThatThrownBy(() -> service.initialize().block())
            .hasMessageContaining("启动时读配置失败");

        // 首次签发时补一次初始化，之后正常签发与校验。
        var token = service.issue("rule", "hash", "v1").block();
        assertThat(token).isNotBlank();
        assertThat(service.verify(token, "rule", "hash", "v1").block()).isTrue();
    }

    @Test
    void verifyShouldFailClosedWhenKeyUnavailable() {
        Mockito.when(client.fetch(Mockito.eq(ConfigMap.class), Mockito.eq(PLUGIN_CONFIG_MAP_NAME)))
            .thenReturn(Mono.error(new IllegalStateException("读配置失败")));
        var service = newService();

        // 密钥不可用时校验按失败处理，不抛错、不触发初始化写入。
        assertThat(service.verify("token", "rule", "hash", "v1").block()).isFalse();
        Mockito.verify(client, Mockito.never()).update(any(ConfigMap.class));
    }

    @Test
    void configUpdateShouldRefreshKeySynchronously() {
        putSignatureKey("first-key");
        var service = newService();
        service.initialize().block();
        var token = service.issue("rule", "hash", "v1").block();
        assertThat(service.verify(token, "rule", "hash", "v1").block()).isTrue();

        emitConfigUpdate(service, "second-key");

        assertThat(service.verify(token, "rule", "hash", "v1").block()).isFalse();
        var refreshed = service.issue("rule", "hash", "v1").block();
        assertThat(service.verify(refreshed, "rule", "hash", "v1").block()).isTrue();
    }

    @Test
    void blankConfigUpdateShouldRegenerateNewKeyAndPersistIt() {
        putSignatureKey("first-key");
        var service = newService();
        service.initialize().block();
        var token = service.issue("rule", "hash", "v1").block();
        assertThat(service.verify(token, "rule", "hash", "v1").block()).isTrue();

        // 设置页清空密钥：配置已落盘为空，随后收到配置更新事件。
        putSignatureKey("");
        service.applyConfigUpdate(configUpdate("")).block();

        // 按「留空会重新生成」立即换一把新密钥并写回：内存与配置一致，旧链接失效。
        var regenerated = readSignatureKey();
        assertThat(regenerated).isNotBlank().isNotEqualTo("first-key");
        assertThat(service.verify(token, "rule", "hash", "v1").block()).isFalse();
        var refreshed = service.issue("rule", "hash", "v1").block();
        assertThat(service.verify(refreshed, "rule", "hash", "v1").block()).isTrue();
        // 内存密钥与配置一致：用同一配置新建实例初始化后，能校验通过上一实例签发的凭据。
        var reloaded = newService();
        reloaded.initialize().block();
        assertThat(reloaded.verify(refreshed, "rule", "hash", "v1").block()).isTrue();
    }

    @Test
    void configUpdateWithoutKeyFieldShouldKeepCurrentKey() {
        putSignatureKey("first-key");
        var service = newService();
        service.initialize().block();
        var token = service.issue("rule", "hash", "v1").block();

        // 提交里没有 signatureKey 字段，视为未变更，不能当成清空处理。
        service.applyConfigUpdate(configUpdateWithoutKey()).block();

        assertThat(readSignatureKey()).isEqualTo("first-key");
        assertThat(service.verify(token, "rule", "hash", "v1").block()).isTrue();
    }

    private void emitConfigUpdate(SafeBoxUrlPwdService service, String value) {
        service.onConfigUpdated(configUpdate(value));
    }

    private static PluginConfigUpdatedEvent configUpdate(String value) {
        var event = Mockito.mock(PluginConfigUpdatedEvent.class);
        var group = Mockito.mock(tools.jackson.databind.JsonNode.class);
        var field = Mockito.mock(tools.jackson.databind.JsonNode.class);
        Mockito.when(field.asText()).thenReturn(value);
        Mockito.when(group.get("signatureKey")).thenReturn(field);
        Mockito.when(event.getNewSettingValues()).thenReturn(Map.of(SafeBoxUrlPwdSetting.GROUP, group));
        return event;
    }

    private static PluginConfigUpdatedEvent configUpdateWithoutKey() {
        var event = Mockito.mock(PluginConfigUpdatedEvent.class);
        var group = Mockito.mock(tools.jackson.databind.JsonNode.class);
        Mockito.when(event.getNewSettingValues()).thenReturn(Map.of(SafeBoxUrlPwdSetting.GROUP, group));
        return event;
    }
}
