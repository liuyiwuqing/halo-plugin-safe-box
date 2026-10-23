package site.muyin.safebox.scheme;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;
import run.halo.app.extension.AbstractExtension;
import run.halo.app.extension.GVK;
import site.muyin.safebox.constant.SafeBoxConstants;
import site.muyin.safebox.model.SafeBoxRuleTargetType;

/**
 * 资源访问保护规则。
 *
 * @author Lywq
 * @since 1.0.0
 */
@Data
@Accessors(chain = true)
@EqualsAndHashCode(callSuper = true)
@AllArgsConstructor
@NoArgsConstructor
@GVK(
    group = SafeBoxConstants.EXTENSION_GROUP,
    version = "v1alpha1",
    kind = "SafeBoxRule",
    plural = "safeboxrules",
    singular = "safeboxrule"
)
public class SafeBoxRule extends AbstractExtension {

    @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
    private Spec spec;

    @Data
    @Accessors(chain = true)
    @Schema(name = "SafeBoxRuleSpec")
    public static class Spec {

        @Schema(description = "规则名称", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 80)
        private String displayName;

        @Schema(description = "规则说明", maxLength = 500)
        private String description;

        @Schema(description = "是否启用")
        private Boolean enabled;

        @Schema(description = "保护对象类型，缺省时按 ATTACHMENT 兼容旧规则")
        private SafeBoxRuleTargetType targetType;

        @Schema(description = "保护路径，支持父路径覆盖子路径，也支持 *、** 和 ? 通配符")
        private List<String> pathPatterns;

        @Schema(description = "排除路径，命中后不要求保险箱校验")
        private List<String> excludePathPatterns;

        @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.WRITE_ONLY)
        @Schema(description = "仅用于读取旧规则的密码哈希", implementation = String.class, accessMode = Schema.AccessMode.WRITE_ONLY)
        private String passwordHash;

        @Schema(description = "凭据 Secret 名称")
        private String credentialSecretName;

        @Schema(description = "访问授权版本，撤销时更新")
        private String accessVersion;

        @Schema(description = "优先级，数字越大越先匹配")
        private Integer priority;

        @Schema(description = "解锁有效期，单位秒")
        private Long ttlSeconds;

        @Schema(description = "创建时间")
        private String createTime;

        @Schema(description = "更新时间")
        private String updateTime;
    }
}
