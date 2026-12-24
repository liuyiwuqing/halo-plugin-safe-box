package site.muyin.safebox.mcp;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.Metadata;
import run.halo.mcpserver.api.McpToolDefinition;
import run.halo.mcpserver.api.McpToolInvocation;
import run.halo.mcpserver.api.McpToolResult;
import site.muyin.safebox.model.SafeBoxGrantCreated;
import site.muyin.safebox.model.SafeBoxGrantRequest;
import site.muyin.safebox.model.SafeBoxGrantType;
import site.muyin.safebox.model.SafeBoxRuleMatchPreview;
import site.muyin.safebox.model.SafeBoxRuleRequest;
import site.muyin.safebox.model.SafeBoxRuleTargetType;
import site.muyin.safebox.scheme.SafeBoxGrant;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.SafeBoxGrantService;
import site.muyin.safebox.service.SafeBoxRuleService;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SafeBoxMcpToolProviderTest {
    private SafeBoxRuleService rules;
    private SafeBoxGrantService grants;
    private List<McpToolDefinition> tools;

    @BeforeEach
    void setup() {
        rules = mock(SafeBoxRuleService.class);
        grants = mock(SafeBoxGrantService.class);
        tools = new SafeBoxMcpToolProvider(new McpToolSupport(), rules, grants).tools().collectList().block();
    }

    private McpToolDefinition tool(String name) {
        return tools.stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow();
    }

    private McpToolResult invoke(String name, Map<String, Object> args) {
        return tool(name).handler().execute(new McpToolInvocation(name, args)).block();
    }

    private static void assertError(McpToolResult result, String code) {
        assertTrue(result.error());
        assertEquals(code, ((Map<?, ?>) result.structuredContent().get("error")).get("code"));
    }

    private static SafeBoxRule rule() {
        var rule = new SafeBoxRule();
        rule.setMetadata(new Metadata());
        rule.getMetadata().setName("rule-1");
        rule.setSpec(new SafeBoxRule.Spec().setDisplayName("附件保护").setEnabled(true)
                .setTargetType(SafeBoxRuleTargetType.ATTACHMENT).setPasswordHash("hash")
                .setCredentialSecretName("secret-1").setAccessVersion("v1").setPriority(1).setTtlSeconds(3600L));
        return rule;
    }

    @Test
    void registersAllToolsAndReadOnlyFlags() {
        assertEquals(11, tools.size());
        var readOnly = tools.stream().filter(t -> t.annotations().readOnlyHint())
                .map(McpToolDefinition::name).toList();
        assertEquals(List.of("list_safebox_rules", "get_safebox_rule", "update_safebox_rule",
                "preview_safebox_rule_match", "list_safebox_grants"), readOnly);
    }

    @Test
    void invalidArgumentsReturnStructuredError() {
        assertError(invoke("get_safebox_rule", Map.of()), "INVALID_ARGUMENT");
        assertError(invoke("create_safebox_rule", Map.of("displayName", "x", "pathPatterns", List.of("/a"))),
                "INVALID_ARGUMENT");
        assertError(invoke("list_safebox_rules", Map.of("targetType", "BOGUS")), "INVALID_ARGUMENT");
        verifyNoInteractions(rules, grants);
    }

    @Test
    void matchPreviewRejectsMissingPath() {
        assertError(invoke("preview_safebox_rule_match", Map.of()), "INVALID_ARGUMENT");
        verifyNoInteractions(rules);
    }

    @Test
    void ruleViewHidesPasswordHashAndSecretName() {
        when(rules.getByName("rule-1")).thenReturn(Mono.just(rule()));
        var result = invoke("get_safebox_rule", Map.of("name", "rule-1"));
        assertFalse(result.error());
        assertEquals("附件保护", result.structuredContent().get("displayName"));
        assertEquals("ATTACHMENT", result.structuredContent().get("targetType"));
        assertEquals(Set.of("name", "displayName", "enabled", "targetType", "accessVersion", "priority",
                "ttlSeconds"), result.structuredContent().keySet());
    }

    @Test
    void listRulesPassesFilters() {
        ListResult<SafeBoxRule> page = new ListResult<>(1, 20, 0L, List.<SafeBoxRule>of());
        when(rules.list(any())).thenReturn(Mono.just(page));
        var result = invoke("list_safebox_rules", Map.of("keyword", "附件", "enabled", true,
                "targetType", "ATTACHMENT"));
        assertFalse(result.error());
        verify(rules).list(argThat(q -> "附件".equals(q.getKeyword()) && "true".equals(q.getEnabled())
                && "ATTACHMENT".equals(q.getTargetType())));
    }

    @Test
    void createRuleDelegates() {
        when(rules.create(any())).thenAnswer(inv -> Mono.just(rule()));
        var result = invoke("create_safebox_rule", Map.of("displayName", "附件保护",
                "pathPatterns", List.of("/attachments/**"), "password", "secret"));
        assertFalse(result.error());
        verify(rules).create(argThat(r -> "附件保护".equals(r.getDisplayName())
                && r.getPathPatterns().equals(List.of("/attachments/**")) && "secret".equals(r.getPassword())));
    }

    @Test
    void updateRuleKeepsPasswordOptional() {
        when(rules.update(any())).thenAnswer(inv -> Mono.just(rule()));
        var result = invoke("update_safebox_rule", Map.of("name", "rule-1", "displayName", "新名称",
                "pathPatterns", List.of("/a"), "ttlSeconds", 120));
        assertFalse(result.error());
        verify(rules).update(argThat(r -> "rule-1".equals(r.getName()) && "新名称".equals(r.getDisplayName())
                && r.getPassword() == null && r.getTtlSeconds() == 120L));
    }

    @Test
    void matchPreviewProjectsMatches() {
        var match = new SafeBoxRuleMatchPreview.Match().setRank(1).setFinalHit(true).setRuleName("rule-1")
                .setDisplayName("附件保护").setTargetType(SafeBoxRuleTargetType.ATTACHMENT)
                .setMatchedPattern("/attachments/**").setSourcePath("/attachments/a.png").setPriority(1)
                .setSpecificity(2);
        var preview = new SafeBoxRuleMatchPreview().setInput("/attachments/a.png")
                .setNormalizedPath("/attachments/a.png").setMatched(true).setMatches(List.of(match));
        when(rules.previewMatch("/attachments/a.png", null)).thenReturn(Mono.just(preview));
        var result = invoke("preview_safebox_rule_match", Map.of("path", "/attachments/a.png"));
        assertFalse(result.error());
        assertEquals(true, result.structuredContent().get("matched"));
        assertEquals("rule-1", ((Map<?, ?>) ((List<?>) result.structuredContent().get("matches"))
                .get(0)).get("ruleName"));
    }

    @Test
    void listGrantsDelegates() {
        ListResult<SafeBoxGrant> page = new ListResult<>(1, 20, 0L, List.<SafeBoxGrant>of());
        when(grants.list("rule-1", 2, 10)).thenReturn(Mono.just(page));
        var result = invoke("list_safebox_grants", Map.of("ruleName", "rule-1", "page", 2, "size", 10));
        assertFalse(result.error());
        verify(grants).list("rule-1", 2, 10);
    }

    @Test
    void createGrantParsesExpiresAt() {
        var grant = new SafeBoxGrant();
        grant.setMetadata(new Metadata());
        grant.getMetadata().setName("grant-1");
        grant.setSpec(new SafeBoxGrant.Spec().setRuleName("rule-1").setPath("/attachments/a.png")
                .setType(SafeBoxGrantType.CODE).setExpiresAt(Instant.parse("2026-12-25T00:00:00Z")));
        when(grants.create(any())).thenReturn(Mono.just(new SafeBoxGrantCreated(grant, "cred", null)));
        var result = invoke("create_safebox_grant", Map.of("ruleName", "rule-1", "path", "/attachments/a.png",
                "type", "CODE", "expiresAt", "2026-12-25T00:00:00Z"));
        assertFalse(result.error());
        assertEquals("cred", result.structuredContent().get("credential"));
        verify(grants).create(argThat(r -> r.getType() == SafeBoxGrantType.CODE
                && r.getExpiresAt().equals(Instant.parse("2026-12-25T00:00:00Z"))));
    }

    @Test
    void invalidExpiresAtReturnsInvalidArgument() {
        assertError(invoke("create_safebox_grant", Map.of("ruleName", "r", "path", "/a", "type", "SHARE",
                "expiresAt", "not-a-date")), "INVALID_ARGUMENT");
        verifyNoInteractions(grants);
        when(grants.create(any(SafeBoxGrantRequest.class)))
                .thenReturn(Mono.error(new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.BAD_REQUEST, "授权有效期须在 60 秒至 30 天之间")));
        assertError(invoke("create_safebox_grant", Map.of("ruleName", "r", "path", "/a", "type", "SHARE")),
                "INVALID_ARGUMENT");
    }

    @Test
    void deleteGrantReturnsName() {
        when(grants.delete("grant-1")).thenReturn(Mono.empty());
        var result = invoke("delete_safebox_grant", Map.of("name", "grant-1"));
        assertFalse(result.error());
        assertEquals("grant-1", result.structuredContent().get("name"));
        verify(grants).delete("grant-1");
    }

    @Test
    void errorsDoNotLeakExceptionMessage() {
        when(rules.getByName("rule-1")).thenReturn(Mono.error(new IllegalStateException("secret=token")));
        var result = invoke("get_safebox_rule", Map.of("name", "rule-1"));
        assertError(result, "INTERNAL");
        assertFalse(result.structuredContent().toString().contains("secret=token"));
    }
}
