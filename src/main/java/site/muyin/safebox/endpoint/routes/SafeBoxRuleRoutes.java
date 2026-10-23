package site.muyin.safebox.endpoint.routes;

import io.swagger.v3.oas.annotations.enums.ParameterIn;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.fn.builders.schema.Builder;
import org.springdoc.webflux.core.fn.SpringdocRouteBuilder;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ListResult;
import site.muyin.safebox.model.SafeBoxRuleMatchPreview;
import site.muyin.safebox.model.SafeBoxRuleRequest;
import site.muyin.safebox.model.SafeBoxRuleViews;
import site.muyin.safebox.model.SafeBoxRuleTargetType;
import site.muyin.safebox.query.SafeBoxRuleQuery;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.SafeBoxRuleService;

import static org.springdoc.core.fn.builders.apiresponse.Builder.responseBuilder;
import static org.springdoc.core.fn.builders.content.Builder.contentBuilder;
import static org.springdoc.core.fn.builders.parameter.Builder.parameterBuilder;
import static org.springdoc.core.fn.builders.requestbody.Builder.requestBodyBuilder;
import static site.muyin.safebox.endpoint.SafeBoxConsoleEndpoint.CONSOLE_TAG;

/**
 * 保险箱规则控制台路由。
 *
 * @author Lywq
 * @since 1.0.0
 */
@Component
@RequiredArgsConstructor
public class SafeBoxRuleRoutes {

    private final SafeBoxRuleService safeBoxRuleService;

    public RouterFunction<ServerResponse> consoleRoutes() {
        return SpringdocRouteBuilder.route()
            .GET("/list", this::list,
                builder -> {
                    builder.operationId("safebox-rule-list").description("获取保险箱规则列表").tag(CONSOLE_TAG)
                        .response(responseBuilder().implementation(ListResult.generateGenericClass(SafeBoxRule.class)));
                    SafeBoxRuleQuery.buildParameters(builder);
                })
            .GET("/match-preview", this::matchPreview,
                builder -> builder.operationId("safebox-rule-match-preview").description("预览资源路径命中的保险箱规则")
                    .tag(CONSOLE_TAG)
                    .parameter(parameterBuilder().name("path").in(ParameterIn.QUERY).description("资源 URL 或路径")
                        .required(true).implementation(String.class))
                    .parameter(parameterBuilder().name("targetType").in(ParameterIn.QUERY).description("保护对象类型")
                        .required(false).implementation(String.class))
                    .response(responseBuilder().implementation(SafeBoxRuleMatchPreview.class)))
            .GET("/{name}", this::detail,
                builder -> builder.operationId("safebox-rule-detail").description("获取保险箱规则详情").tag(CONSOLE_TAG)
                    .parameter(parameterBuilder().name("name").in(ParameterIn.PATH).description("规则资源名")
                        .required(true).implementation(String.class))
                    .response(responseBuilder().implementation(SafeBoxRule.class)))
            .POST("/create", this::create,
                builder -> builder.operationId("safebox-rule-create").description("创建保险箱规则").tag(CONSOLE_TAG)
                    .requestBody(requestBodyBuilder().required(true)
                        .content(contentBuilder().mediaType(MediaType.APPLICATION_JSON_VALUE)
                            .schema(Builder.schemaBuilder().implementation(SafeBoxRuleRequest.class))))
                    .response(responseBuilder().implementation(SafeBoxRule.class)))
            .POST("/update", this::update,
                builder -> builder.operationId("safebox-rule-update").description("更新保险箱规则").tag(CONSOLE_TAG)
                    .requestBody(requestBodyBuilder().required(true)
                        .content(contentBuilder().mediaType(MediaType.APPLICATION_JSON_VALUE)
                            .schema(Builder.schemaBuilder().implementation(SafeBoxRuleRequest.class))))
                    .response(responseBuilder().implementation(SafeBoxRule.class)))
            .POST("/{name}/revoke-access", request -> safeBoxRuleService.revokeAccess(request.pathVariable("name"))
                    .flatMap(rule -> ServerResponse.ok().header("Cache-Control", "no-store")
                        .bodyValue(SafeBoxRuleViews.publicView(rule))),
                builder -> builder.operationId("safebox-rule-revoke-access").description("撤销规则全部已有授权")
                    .tag(CONSOLE_TAG)
                    .parameter(parameterBuilder().name("name").in(ParameterIn.PATH).required(true)
                        .implementation(String.class))
                    .response(responseBuilder().implementation(SafeBoxRule.class)))
            .DELETE("/{name}/delete", this::delete,
                builder -> builder.operationId("safebox-rule-delete").description("删除保险箱规则").tag(CONSOLE_TAG)
                    .parameter(parameterBuilder().name("name").in(ParameterIn.PATH).description("规则资源名")
                        .required(true).implementation(String.class))
                    .response(responseBuilder().implementation(SafeBoxRule.class)))
            .build();
    }

    private Mono<ServerResponse> list(ServerRequest request) {
        var query = new SafeBoxRuleQuery(request.exchange());
        return safeBoxRuleService.list(query)
            .flatMap(result -> {
                var safe = run.halo.app.extension.Unstructured.OBJECT_MAPPER.valueToTree(result);
                ((com.fasterxml.jackson.databind.node.ObjectNode) safe).set("items", run.halo.app.extension.Unstructured.OBJECT_MAPPER.valueToTree(
                    result.getItems().stream().map(SafeBoxRuleViews::publicView).toList()));
                return ServerResponse.ok().bodyValue(safe);
            });
    }

    private Mono<ServerResponse> matchPreview(ServerRequest request) {
        var path = request.queryParam("path").orElse("");
        if (!StringUtils.hasText(path)) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "资源路径不能为空"));
        }
        return safeBoxRuleService.previewMatch(path, parseTargetType(request.queryParam("targetType").orElse(null)))
            .flatMap(preview -> ServerResponse.ok().bodyValue(preview));
    }

    private static SafeBoxRuleTargetType parseTargetType(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return SafeBoxRuleTargetType.valueOf(value.trim());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "保护对象类型不支持");
        }
    }

    private Mono<ServerResponse> detail(ServerRequest request) {
        return safeBoxRuleService.getByName(request.pathVariable("name"))
            .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "规则不存在")))
            .flatMap(rule -> ServerResponse.ok().bodyValue(SafeBoxRuleViews.publicView(rule)));
    }

    private Mono<ServerResponse> create(ServerRequest request) {
        return request.bodyToMono(SafeBoxRuleRequest.class)
            .flatMap(safeBoxRuleService::create)
            .flatMap(rule -> ServerResponse.ok().bodyValue(SafeBoxRuleViews.publicView(rule)));
    }

    private Mono<ServerResponse> update(ServerRequest request) {
        return request.bodyToMono(SafeBoxRuleRequest.class)
            .flatMap(safeBoxRuleService::update)
            .flatMap(rule -> ServerResponse.ok().bodyValue(SafeBoxRuleViews.publicView(rule)));
    }

    private Mono<ServerResponse> delete(ServerRequest request) {
        return safeBoxRuleService.deleteByName(request.pathVariable("name"))
            .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "规则不存在")))
            .flatMap(rule -> ServerResponse.ok().bodyValue(SafeBoxRuleViews.publicView(rule)));
    }
}
