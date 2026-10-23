package site.muyin.safebox.model;

import site.muyin.safebox.scheme.SafeBoxRule;
import run.halo.app.extension.Unstructured;

/** Detached copies prevent response redaction from mutating extension-store objects. */
public final class SafeBoxRuleViews {
    private SafeBoxRuleViews() { }

    public static SafeBoxRule publicView(SafeBoxRule rule) {
        var copy = Unstructured.OBJECT_MAPPER.convertValue(
            Unstructured.OBJECT_MAPPER.valueToTree(rule), SafeBoxRule.class);
        if (copy.getSpec() != null) {
            copy.getSpec().setPasswordHash(null);
            copy.getSpec().setCredentialSecretName(null);
        }
        return copy;
    }
}
