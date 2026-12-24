package site.muyin.safebox.mcp;

import java.util.Map;

import static site.muyin.safebox.mcp.McpSchemas.fields;
import static site.muyin.safebox.mcp.McpSchemas.object;

final class McpOutputs {
    private McpOutputs() {
    }

    static Map<String, Object> type(String type) {
        return Map.of("type", type);
    }

    static Map<String, Object> model(String strings, String integers, String numbers, String booleans) {
        var properties = fields();
        add(properties, strings, "string");
        add(properties, integers, "integer");
        add(properties, numbers, "number");
        add(properties, booleans, "boolean");
        return object(properties);
    }

    private static void add(Map<String, Object> properties, String names, String type) {
        if (!names.isBlank()) for (String name : names.split(" ")) properties.put(name, type(type));
    }

    static Map<String, Object> arrayOf(Map<String, Object> item) {
        return Map.of("type", "array", "items", item);
    }

    static Map<String, Object> pageOf(Map<String, Object> item) {
        return object(fields("page", type("integer"), "size", type("integer"), "total", type("integer"),
                "hasNext", type("boolean"), "hasPrevious", type("boolean"),
                "items", arrayOf(item)), "page", "size", "total", "hasNext", "hasPrevious", "items");
    }

    static Map<String, Object> rule() {
        var schema = model("name displayName description pathPatterns excludePathPatterns targetType "
                + "accessVersion createTime updateTime", "priority", "ttlSeconds", "enabled");
        return schema;
    }

    static Map<String, Object> matchItem() {
        return model("ruleName displayName description targetType matchedPattern sourcePath",
                "rank priority specificity", "", "finalHit");
    }

    static Map<String, Object> matchPreview() {
        return object(fields("input", type("string"), "normalizedPath", type("string"),
                "matched", type("boolean"), "matches", arrayOf(matchItem())),
                "input", "normalizedPath", "matched", "matches");
    }

    static Map<String, Object> grant() {
        return model("name ruleName path type expiresAt createdAt lastUsedAt accessVersion",
                "", "", "includeChildren revoked");
    }

    static Map<String, Object> grantCreated() {
        return object(fields("grant", grant(), "credential", type("string"), "sharePath", type("string")),
                "grant", "credential", "sharePath");
    }
}
