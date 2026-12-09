package site.muyin.safebox.service;

import static org.assertj.core.api.Assertions.assertThat;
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
        var token = service.issue("rule", "hash", "v1");
        assertThat(service.verify(token, "rule", "hash", "v1")).isTrue();
        Mockito.verify(client, Mockito.never()).create(any(Secret.class));
    }

    @Test
    void blankConfigKeyShouldBeRegenerated() {
        putSignatureKey("");
        var service = newService();
        service.initialize().block();

        assertThat(readSignatureKey()).isNotBlank();
        var token = service.issue("rule", "hash", "v1");
        assertThat(service.verify(token, "rule", "hash", "v1")).isTrue();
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

        var token = service.issue("rule", "hash", "v1");
        assertThat(token).matches("[A-Za-z0-9_-]+");
        assertThat(token).doesNotContain(":");
        assertThat(service.verify(token, "rule", "hash", "v1")).isTrue();
        assertThat(service.verify(token, "other-rule", "hash", "v1")).isFalse();
    }

    @Test
    void tokenShouldBindCurrentPasswordHash() {
        putSignatureKey("my-secret-key");
        var service = newService();
        service.initialize().block();

        var token = service.issue("rule", "old-hash", "v1");
        assertThat(service.verify(token, "rule", "old-hash", "v1")).isTrue();
        assertThat(service.verify(token, "rule", "new-hash", "v1")).isFalse();
    }

    @Test
    void changingAccessVersionShouldInvalidateToken() {
        putSignatureKey("my-secret-key");
        var service = newService();
        service.initialize().block();

        var token = service.issue("rule", "hash", "v1");
        assertThat(service.verify(token, "rule", "hash", "v1")).isTrue();
        // 撤销全部授权会更新规则的 accessVersion。
        assertThat(service.verify(token, "rule", "hash", "v2")).isFalse();
    }

    @Test
    void tamperedTokenShouldFailClosed() {
        putSignatureKey("my-secret-key");
        var service = newService();
        service.initialize().block();
        var token = service.issue("rule", "hash", "v1");
        var tampered = token.substring(0, token.length() - 4) + "AAAA";

        assertThat(service.verify(tampered, "rule", "hash", "v1")).isFalse();
        assertThat(service.verify("not-base64!", "rule", "hash", "v1")).isFalse();
        assertThat(service.verify("A".repeat(5000), "rule", "hash", "v1")).isFalse();
        assertThat(service.verify("hash", "rule", "hash", "v1")).isFalse();
    }

    @Test
    void changingSignatureKeyShouldInvalidateToken() {
        putSignatureKey("first-key");
        var first = newService();
        first.initialize().block();
        var token = first.issue("rule", "current-hash", "v1");
        assertThat(first.verify(token, "rule", "current-hash", "v1")).isTrue();

        putSignatureKey("second-key");
        var second = newService();
        second.initialize().block();

        assertThat(second.verify(token, "rule", "current-hash", "v1")).isFalse();
    }

    @Test
    void configUpdateShouldRefreshKeySynchronously() {
        putSignatureKey("first-key");
        var service = newService();
        service.initialize().block();
        var token = service.issue("rule", "hash", "v1");
        assertThat(service.verify(token, "rule", "hash", "v1")).isTrue();

        emitConfigUpdate(service, "second-key");

        assertThat(service.verify(token, "rule", "hash", "v1")).isFalse();
        var refreshed = service.issue("rule", "hash", "v1");
        assertThat(service.verify(refreshed, "rule", "hash", "v1")).isTrue();
    }

    @Test
    void blankConfigUpdateShouldKeepCurrentKey() {
        putSignatureKey("first-key");
        var service = newService();
        service.initialize().block();
        var token = service.issue("rule", "hash", "v1");

        emitConfigUpdate(service, "");

        assertThat(service.verify(token, "rule", "hash", "v1")).isTrue();
    }

    private void emitConfigUpdate(SafeBoxUrlPwdService service, String value) {
        var event = Mockito.mock(PluginConfigUpdatedEvent.class);
        var group = Mockito.mock(tools.jackson.databind.JsonNode.class);
        var field = Mockito.mock(tools.jackson.databind.JsonNode.class);
        Mockito.when(field.asText()).thenReturn(value);
        Mockito.when(group.get("signatureKey")).thenReturn(field);
        Mockito.when(event.getNewSettingValues()).thenReturn(Map.of(SafeBoxUrlPwdSetting.GROUP, group));
        service.onConfigUpdated(event);
    }
}
