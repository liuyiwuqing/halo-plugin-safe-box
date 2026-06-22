package site.muyin.safebox.model;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 资源路径规则命中预览。
 *
 * @author Lywq
 * @since 1.0.0
 */
@Data
@Accessors(chain = true)
@Schema(description = "资源路径规则命中预览")
public class SafeBoxRuleMatchPreview {

    @Schema(description = "原始输入")
    private String input;

    @Schema(description = "参与匹配的规范化路径")
    private String normalizedPath;

    @Schema(description = "是否命中启用规则")
    private Boolean matched;

    @Schema(description = "按 priority 和 specificity 排序后的命中规则")
    private List<Match> matches = List.of();

    @Data
    @Accessors(chain = true)
    @Schema(description = "资源路径规则命中项")
    public static class Match {

        @Schema(description = "命中排序，从 1 开始")
        private Integer rank;

        @Schema(description = "是否为最终生效规则")
        private Boolean finalHit;

        @Schema(description = "规则资源名")
        private String ruleName;

        @Schema(description = "规则名称")
        private String displayName;

        @Schema(description = "规则说明")
        private String description;

        @Schema(description = "保护对象类型")
        private SafeBoxRuleTargetType targetType;

        @Schema(description = "命中的路径模式")
        private String matchedPattern;

        @Schema(description = "命中来源路径")
        private String sourcePath;

        @Schema(description = "规则优先级")
        private Integer priority;

        @Schema(description = "路径匹配 specificity")
        private Integer specificity;
    }
}
