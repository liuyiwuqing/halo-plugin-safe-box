package site.muyin.safebox.mcp;

import org.springframework.util.MultiValueMap;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import run.halo.mcpserver.api.McpToolDefinition;
import run.halo.mcpserver.api.McpToolProvider;
import site.muyin.safebox.model.SafeBoxGrantRequest;
import site.muyin.safebox.model.SafeBoxGrantType;
import site.muyin.safebox.model.SafeBoxRuleRequest;
import site.muyin.safebox.model.SafeBoxRuleTargetType;
import site.muyin.safebox.query.SafeBoxRuleQuery;
import site.muyin.safebox.service.SafeBoxGrantService;
import site.muyin.safebox.service.SafeBoxRuleService;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static site.muyin.safebox.mcp.McpSchemas.*;

public final class SafeBoxMcpToolProvider implements McpToolProvider {
    private final McpToolSupport support;
    private final SafeBoxRuleService rules;
    private final SafeBoxGrantService grants;

    SafeBoxMcpToolProvider(McpToolSupport support, SafeBoxRuleService rules, SafeBoxGrantService grants) {
        this.support = support;
        this.rules = rules;
        this.grants = grants;
    }

    @Override
    public Flux<McpToolDefinition> tools() {
        return Flux.just(
                support.tool("list_safebox_rules", "查询保险箱规则列表", "Page through safebox rules. Filter by keyword (displayName), enabled (boolean) or targetType (ATTACHMENT/ROUTE/SITE). Read-only.",
                        true, true, paged(fields("keyword", optionalText(200), "enabled", bool(),
                                "targetType", choice(SafeBoxRuleTargetType.values()))),
                        McpOutputs.pageOf(McpOutputs.rule()), args -> {
                            MultiValueMap<String, String> params = McpToolSupport.queryArgs(args);
                            return rules.list(new SafeBoxRuleQuery(new ReadOnlyQueryExchange(params)))
                                    .map(page -> McpViews.page(page, McpViews::rule));
                        }),
                support.tool("get_safebox_rule", "查询保险箱规则详情", "Get a safebox rule by Extension name. Never returns password hash or credential secret name. Read-only.",
                        true, true, object(fields("name", text(128)), "name"), McpOutputs.rule(),
                        args -> McpToolSupport.required(rules.getByName((String) args.get("name")))
                                .map(McpViews::rule)),
                support.tool("create_safebox_rule", "创建保险箱规则", "Create a safebox rule. displayName, pathPatterns and password are required on create; targetType defaults to ATTACHMENT; ttlSeconds falls back to plugin setting. Not idempotent.",
                        false, false, object(fields("displayName", text(80), "description", optionalText(500),
                                "enabled", bool(), "targetType", choice(SafeBoxRuleTargetType.values()),
                                "pathPatterns", stringArray(100), "excludePathPatterns", stringArray(100),
                                "password", text(200), "priority", integer(-100000, 100000),
                                "ttlSeconds", integer(1, 2_592_000)), "displayName", "pathPatterns", "password"),
                        McpOutputs.rule(), args -> {
                            var request = new SafeBoxRuleRequest();
                            applyRuleFields(request, args);
                            request.setPassword((String) args.get("password"));
                            return rules.create(request).map(McpViews::rule);
                        }),
                support.tool("update_safebox_rule", "更新保险箱规则", "Update a safebox rule by name. Password is optional (omit to keep the current password). This replaces the rule with the provided fields: displayName and pathPatterns are required; enabled/targetType/priority/ttlSeconds fall back to service defaults when omitted. Idempotent for the same input.",
                        true, true, object(fields("name", text(128), "displayName", text(80),
                                "description", optionalText(500), "enabled", bool(),
                                "targetType", choice(SafeBoxRuleTargetType.values()),
                                "pathPatterns", stringArray(100), "excludePathPatterns", stringArray(100),
                                "password", optionalText(200), "priority", integer(-100000, 100000),
                                "ttlSeconds", integer(1, 2_592_000)),
                                "name", "displayName", "pathPatterns"),
                        McpOutputs.rule(), args -> {
                            var request = new SafeBoxRuleRequest();
                            applyRuleFields(request, args);
                            request.setPassword((String) args.get("password"));
                            return rules.update(request).map(McpViews::rule);
                        }),
                support.tool("revoke_safebox_rule_access", "撤销规则全部授权", "Rotate the rule access version so all existing grants and unlock sessions become invalid immediately. Idempotent for the same access state.",
                        false, true, object(fields("name", text(128)), "name"), McpOutputs.rule(),
                        args -> rules.revokeAccess((String) args.get("name")).map(McpViews::rule)),
                support.tool("delete_safebox_rule", "删除保险箱规则", "Delete a safebox rule by name. Not idempotent; a missing rule returns NOT_FOUND.",
                        false, false, object(fields("name", text(128)), "name"), McpOutputs.rule(),
                        args -> McpToolSupport.required(rules.deleteByName((String) args.get("name")))
                                .map(McpViews::rule)),
                support.tool("preview_safebox_rule_match", "预览路径命中的保险箱规则", "Preview which enabled rules match a resource URL/path, optionally filtered by targetType (ATTACHMENT/ROUTE/SITE). Read-only, no unlock side effects.",
                        true, true, object(fields("path", text(2000), "targetType",
                                choice(SafeBoxRuleTargetType.values())), "path"), McpOutputs.matchPreview(),
                        args -> {
                            SafeBoxRuleTargetType target = args.get("targetType") == null ? null
                                    : SafeBoxRuleTargetType.valueOf((String) args.get("targetType"));
                            return rules.previewMatch((String) args.get("path"), target)
                                    .map(McpViews::matchPreview);
                        }),
                support.tool("list_safebox_grants", "查询保险箱临时授权列表", "Page through SHARE/CODE grants without credentials. Filter by ruleName. Read-only.",
                        true, true, paged(fields("ruleName", optionalText(128))), McpOutputs.pageOf(McpOutputs.grant()),
                        args -> {
                            int page = ((Number) args.getOrDefault("page", 1)).intValue();
                            int size = ((Number) args.getOrDefault("size", 20)).intValue();
                            return grants.list((String) args.get("ruleName"), page, size)
                                    .map(p -> McpViews.page(p, McpViews::grant));
                        }),
                support.tool("create_safebox_grant", "创建临时授权", "Create a SHARE or CODE grant for a path that currently matches the given ruleName. expiresAt is ISO-8601 instant, default 24h, must be 60s..30d from now. credential is returned only once. Not idempotent.",
                        false, false, object(fields("ruleName", text(128), "path", text(2000),
                                "includeChildren", bool(), "type", choice(SafeBoxGrantType.values()),
                                "expiresAt", optionalText(60)), "ruleName", "path", "type"),
                        McpOutputs.grantCreated(), args -> {
                            var request = new SafeBoxGrantRequest();
                            request.setRuleName((String) args.get("ruleName"));
                            request.setPath((String) args.get("path"));
                            request.setIncludeChildren((Boolean) args.get("includeChildren"));
                            request.setType(SafeBoxGrantType.valueOf((String) args.get("type")));
                            if (args.get("expiresAt") instanceof String s) {
                                try {
                                    request.setExpiresAt(Instant.parse(s));
                                } catch (java.time.format.DateTimeParseException e) {
                                    throw invalid("expiresAt must be an ISO-8601 instant");
                                }
                            }
                            return grants.create(request).map(McpViews::grantCreated);
                        }),
                support.tool("revoke_safebox_grant", "撤销临时授权", "Immediately revoke a grant by name. Idempotent for an already revoked grant.",
                        false, true, object(fields("name", text(128)), "name"), McpOutputs.grant(),
                        args -> grants.revoke((String) args.get("name")).map(McpViews::grant)),
                support.tool("delete_safebox_grant", "删除已撤销授权", "Delete a grant by name. Only revoked grants can be deleted (otherwise INVALID_ARGUMENT). Missing grant returns NOT_FOUND.",
                        false, false, object(fields("name", text(128)), "name"), McpOutputs.grant(),
                        args -> grants.delete((String) args.get("name"))
                                .thenReturn((Map<String, Object>) Map.of("name", args.get("name"))))
        );
    }

    private static void applyRuleFields(SafeBoxRuleRequest request, Map<String, Object> args) {
        request.setName((String) args.get("name"));
        request.setDisplayName((String) args.get("displayName"));
        if (args.containsKey("description")) request.setDescription(string(args.get("description")));
        if (args.get("enabled") instanceof Boolean b) request.setEnabled(b);
        if (args.get("targetType") instanceof String s) request.setTargetType(SafeBoxRuleTargetType.valueOf(s));
        if (args.get("pathPatterns") instanceof List<?> l) {
            request.setPathPatterns(l.stream().map(Object::toString).toList());
        }
        if (args.get("excludePathPatterns") instanceof List<?> l) {
            request.setExcludePathPatterns(l.stream().map(Object::toString).toList());
        }
        if (args.get("priority") instanceof Number n) request.setPriority(n.intValue());
        if (args.get("ttlSeconds") instanceof Number n) request.setTtlSeconds(n.longValue());
    }

    private static String string(Object value) {
        return value == null ? null : value.toString();
    }
}
