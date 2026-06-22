package site.muyin.safebox.model;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 保险箱规则写入请求。
 *
 * @author Lywq
 * @since 1.0.0
 */
@Data
@Accessors(chain = true)
public class SafeBoxRuleRequest {

    @Schema(description = "规则资源名。更新时必填，创建时可为空。")
    private String name;

    @Schema(description = "规则名称", requiredMode = Schema.RequiredMode.REQUIRED)
    private String displayName;

    @Schema(description = "规则说明")
    private String description;

    @Schema(description = "是否启用")
    private Boolean enabled;

    @Schema(description = "保护对象类型，缺省时按 ATTACHMENT 兼容旧规则")
    private SafeBoxRuleTargetType targetType;

    @Schema(description = "保护路径，支持父路径覆盖子路径，也支持 *、** 和 ? 通配符")
    private List<String> pathPatterns;

    @Schema(description = "排除路径，命中后不要求保险箱校验")
    private List<String> excludePathPatterns;

    @Schema(description = "明文密码。创建时必填；更新时为空则保留原密码。")
    private String password;

    @Schema(description = "优先级")
    private Integer priority;

    @Schema(description = "解锁有效期，单位秒")
    private Long ttlSeconds;
}
