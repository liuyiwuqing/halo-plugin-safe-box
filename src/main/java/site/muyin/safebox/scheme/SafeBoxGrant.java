package site.muyin.safebox.scheme;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;
import run.halo.app.extension.AbstractExtension;
import run.halo.app.extension.GVK;
import site.muyin.safebox.constant.SafeBoxConstants;
import site.muyin.safebox.model.SafeBoxGrantType;

/** 临时授权的范围与生命周期；兑换凭据只保存在独立 Secret。 */
@Data
@Accessors(chain = true)
@EqualsAndHashCode(callSuper = true)
@GVK(group = SafeBoxConstants.EXTENSION_GROUP, version = "v1alpha1",
    kind = "SafeBoxGrant", plural = "safeboxgrants", singular = "safeboxgrant")
public class SafeBoxGrant extends AbstractExtension {

    @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
    private Spec spec;

    @Data
    @Accessors(chain = true)
    @Schema(name = "SafeBoxGrantSpec")
    public static class Spec {
        @Schema(description = "关联的规则资源名", requiredMode = Schema.RequiredMode.REQUIRED)
        private String ruleName;

        @Schema(description = "本站资源路径，不包含查询参数或通配符", requiredMode = Schema.RequiredMode.REQUIRED)
        private String path;

        @Schema(description = "是否同时允许该路径的子路径，默认 false")
        private Boolean includeChildren;

        @Schema(description = "授权类型", requiredMode = Schema.RequiredMode.REQUIRED)
        private SafeBoxGrantType type;

        @Schema(description = "到期时间，UTC", requiredMode = Schema.RequiredMode.REQUIRED)
        private Instant expiresAt;

        private Boolean revoked;
        private Instant createdAt;

        @Schema(description = "最近一次兑换时间，不代表资源下载完成")
        private Instant lastUsedAt;

        @Schema(description = "创建时的规则授权版本，规则撤销所有授权后立即失效")
        private String accessVersion;
    }
}
