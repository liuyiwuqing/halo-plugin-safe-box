package site.muyin.safebox.model;

/**
 * 保险箱规则保护对象类型。
 *
 * @author Lywq
 * @since 1.0.0
 */
public enum SafeBoxRuleTargetType {

    ATTACHMENT,

    ROUTE,

    SITE;

    public static SafeBoxRuleTargetType orDefault(SafeBoxRuleTargetType targetType) {
        return targetType == null ? ATTACHMENT : targetType;
    }
}
