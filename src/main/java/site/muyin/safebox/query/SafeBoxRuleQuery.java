package site.muyin.safebox.query;

import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import org.springdoc.core.fn.builders.operation.Builder;
import org.springframework.data.domain.Sort;
import org.springframework.lang.Nullable;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.PageRequest;
import run.halo.app.extension.PageRequestImpl;
import run.halo.app.extension.router.IListRequest;
import run.halo.app.extension.router.SortableRequest;

import static org.springdoc.core.fn.builders.parameter.Builder.parameterBuilder;
import static run.halo.app.extension.index.query.Queries.contains;
import static run.halo.app.extension.index.query.Queries.equal;
import static run.halo.app.extension.router.QueryParamBuildUtil.sortParameter;
import static run.halo.app.extension.router.selector.SelectorUtil.labelAndFieldSelectorToListOptions;

/**
 * 保险箱规则查询。
 *
 * @author Lywq
 * @since 1.0.0
 */
@Getter
public class SafeBoxRuleQuery extends SortableRequest {

    private final MultiValueMap<String, String> queryParams;

    public SafeBoxRuleQuery(ServerWebExchange exchange) {
        super(exchange);
        this.queryParams = new LinkedMultiValueMap<>(exchange.getRequest().getQueryParams());
    }

    @Nullable
    @Schema(description = "规则关键词")
    public String getKeyword() {
        return clean(queryParams.getFirst("keyword"));
    }

    @Nullable
    @Schema(description = "是否启用")
    public String getEnabled() {
        return clean(queryParams.getFirst("enabled"));
    }

    @Nullable
    @Schema(description = "保护对象类型")
    public String getTargetType() {
        return clean(queryParams.getFirst("targetType"));
    }

    public ListOptions toListOptions() {
        var base = labelAndFieldSelectorToListOptions(getLabelSelector(), getFieldSelector());
        var builder = ListOptions.builder(base);
        if (StringUtils.hasText(getKeyword())) {
            builder.andQuery(contains("spec.displayName", getKeyword()));
        }
        if (StringUtils.hasText(getEnabled())) {
            builder.andQuery(equal("spec.enabled", Boolean.parseBoolean(getEnabled())));
        }
        if (StringUtils.hasText(getTargetType())) {
            builder.andQuery(equal("spec.targetType", getTargetType()));
        }
        return builder.build();
    }

    public PageRequest toPageRequest() {
        var sort = getSort();
        if (sort.isUnsorted()) {
            sort = defaultSort();
        }
        return PageRequestImpl.of(getPage(), getSize(), sort);
    }

    public static Sort defaultSort() {
        return Sort.by(
            Sort.Order.desc("spec.priority"),
            Sort.Order.desc("metadata.creationTimestamp")
        );
    }

    public static void buildParameters(Builder builder) {
        IListRequest.buildParameters(builder);
        builder.parameter(sortParameter())
            .parameter(parameterBuilder().in(ParameterIn.QUERY).name("keyword")
                .description("规则关键词").implementation(String.class).required(false))
            .parameter(parameterBuilder().in(ParameterIn.QUERY).name("enabled")
                .description("是否启用").implementation(Boolean.class).required(false))
            .parameter(parameterBuilder().in(ParameterIn.QUERY).name("targetType")
                .description("保护对象类型").implementation(String.class).required(false));
    }

    private static String clean(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }
}
