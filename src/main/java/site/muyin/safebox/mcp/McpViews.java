package site.muyin.safebox.mcp;

import run.halo.app.extension.ListResult;
import site.muyin.safebox.model.SafeBoxGrantCreated;
import site.muyin.safebox.model.SafeBoxRuleMatchPreview;
import site.muyin.safebox.scheme.SafeBoxGrant;
import site.muyin.safebox.scheme.SafeBoxRule;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/** 明确的输出白名单，不序列化 Extension metadata、passwordHash 与凭据 Secret 名称。 */
final class McpViews {
    private McpViews() {
    }

    static Map<String, Object> values(Object... pairs) {
        var result = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) {
            Object value = pairs[i + 1];
            if (value != null) result.put((String) pairs[i], value instanceof Enum<?> e ? e.name() : value);
        }
        return result;
    }

    static <T, V> Map<String, Object> page(ListResult<T> page, Function<T, V> mapper) {
        var items = page.getItems().stream().map(mapper).toList();
        return values("page", page.getPage(), "size", page.getSize(), "total", page.getTotal(),
                "hasNext", page.hasNext(), "hasPrevious", page.hasPrevious(), "items", items);
    }

    static Map<String, Object> rule(SafeBoxRule rule) {
        var spec = rule.getSpec();
        if (spec == null) return values("name", rule.getMetadata() == null ? null : rule.getMetadata().getName());
        return values("name", rule.getMetadata() == null ? null : rule.getMetadata().getName(),
                "displayName", spec.getDisplayName(), "description", spec.getDescription(),
                "enabled", spec.getEnabled(), "targetType", spec.getTargetType(),
                "pathPatterns", spec.getPathPatterns(), "excludePathPatterns", spec.getExcludePathPatterns(),
                "priority", spec.getPriority(), "ttlSeconds", spec.getTtlSeconds(),
                "accessVersion", spec.getAccessVersion(), "createTime", spec.getCreateTime(),
                "updateTime", spec.getUpdateTime());
    }

    static Map<String, Object> match(SafeBoxRuleMatchPreview.Match m) {
        return values("rank", m.getRank(), "finalHit", m.getFinalHit(), "ruleName", m.getRuleName(),
                "displayName", m.getDisplayName(), "description", m.getDescription(),
                "targetType", m.getTargetType(), "matchedPattern", m.getMatchedPattern(),
                "sourcePath", m.getSourcePath(), "priority", m.getPriority(),
                "specificity", m.getSpecificity());
    }

    static Map<String, Object> matchPreview(SafeBoxRuleMatchPreview preview) {
        return values("input", preview.getInput(), "normalizedPath", preview.getNormalizedPath(),
                "matched", preview.getMatched(),
                "matches", preview.getMatches() == null ? null
                        : preview.getMatches().stream().map(McpViews::match).toList());
    }

    static Map<String, Object> grant(SafeBoxGrant grant) {
        var spec = grant.getSpec();
        if (spec == null) return values("name", grant.getMetadata() == null ? null : grant.getMetadata().getName());
        return values("name", grant.getMetadata() == null ? null : grant.getMetadata().getName(),
                "ruleName", spec.getRuleName(), "path", spec.getPath(),
                "includeChildren", spec.getIncludeChildren(), "type", spec.getType(),
                "expiresAt", spec.getExpiresAt(), "revoked", spec.getRevoked(), "createdAt", spec.getCreatedAt(),
                "lastUsedAt", spec.getLastUsedAt(), "accessVersion", spec.getAccessVersion());
    }

    static Map<String, Object> grantCreated(SafeBoxGrantCreated created) {
        return values("grant", grant(created.grant()), "credential", created.credential(),
                "sharePath", created.sharePath());
    }
}
