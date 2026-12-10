package site.muyin.safebox.endpoint.routes;

import io.swagger.v3.oas.annotations.enums.ParameterIn;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.fn.builders.schema.Builder;
import org.springdoc.webflux.core.fn.SpringdocRouteBuilder;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ListResult;
import site.muyin.safebox.model.SafeBoxGrantCreated;
import site.muyin.safebox.model.SafeBoxGrantRequest;
import site.muyin.safebox.scheme.SafeBoxGrant;
import site.muyin.safebox.service.SafeBoxGrantService;

import static org.springdoc.core.fn.builders.apiresponse.Builder.responseBuilder;
import static org.springdoc.core.fn.builders.content.Builder.contentBuilder;
import static org.springdoc.core.fn.builders.parameter.Builder.parameterBuilder;
import static org.springdoc.core.fn.builders.requestbody.Builder.requestBodyBuilder;
import static site.muyin.safebox.endpoint.SafeBoxConsoleEndpoint.CONSOLE_TAG;

@Component
@RequiredArgsConstructor
public class SafeBoxGrantRoutes {
    private final SafeBoxGrantService grantService;

    public RouterFunction<ServerResponse> consoleRoutes() {
        return SpringdocRouteBuilder.route()
            .GET("/list", this::list, builder -> builder
                .operationId("safebox-grant-list").description("分页查询临时分享和访问码授权，不返回凭据")
                .tag(CONSOLE_TAG)
                .parameter(parameterBuilder().name("ruleName").in(ParameterIn.QUERY).implementation(String.class))
                .parameter(parameterBuilder().name("page").in(ParameterIn.QUERY).implementation(Integer.class))
                .parameter(parameterBuilder().name("size").in(ParameterIn.QUERY).implementation(Integer.class))
                .response(responseBuilder().implementation(ListResult.generateGenericClass(SafeBoxGrant.class))))
            .POST("/create", this::create, builder -> builder
                .operationId("safebox-grant-create").description("创建临时授权，凭据仅返回一次")
                .tag(CONSOLE_TAG)
                .requestBody(requestBodyBuilder().required(true).content(contentBuilder()
                    .mediaType(MediaType.APPLICATION_JSON_VALUE)
                    .schema(Builder.schemaBuilder().implementation(SafeBoxGrantRequest.class))))
                .response(responseBuilder().implementation(SafeBoxGrantCreated.class)))
            .POST("/{name}/revoke", this::revoke, builder -> builder
                .operationId("safebox-grant-revoke").description("立即撤销指定临时授权")
                .tag(CONSOLE_TAG)
                .parameter(parameterBuilder().name("name").in(ParameterIn.PATH).required(true)
                    .implementation(String.class))
                .response(responseBuilder().implementation(SafeBoxGrant.class)))
            .DELETE("/{name}/delete", this::delete, builder -> builder
                .operationId("safebox-grant-delete").description("删除已撤销的授权")
                .tag(CONSOLE_TAG)
                .parameter(parameterBuilder().name("name").in(ParameterIn.PATH).required(true)
                    .implementation(String.class)))
            .build();
    }

    private Mono<ServerResponse> list(ServerRequest request) {
        return grantService.list(request.queryParam("ruleName").orElse(null), number(request, "page", 1),
                number(request, "size", 20))
            .flatMap(result -> ServerResponse.ok().header("Cache-Control", "no-store").bodyValue(result));
    }

    private Mono<ServerResponse> create(ServerRequest request) {
        request.exchange().getResponse().getHeaders().setCacheControl("no-store");
        return request.bodyToMono(SafeBoxGrantRequest.class)
            .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "授权参数不能为空")))
            .flatMap(grantService::create)
            .flatMap(result -> ServerResponse.ok().header("Cache-Control", "no-store").bodyValue(result));
    }

    private Mono<ServerResponse> revoke(ServerRequest request) {
        return grantService.revoke(request.pathVariable("name"))
            .flatMap(result -> ServerResponse.ok().header("Cache-Control", "no-store").bodyValue(result));
    }

    private Mono<ServerResponse> delete(ServerRequest request) {
        return grantService.delete(request.pathVariable("name"))
            .then(ServerResponse.noContent().build());
    }

    private static int number(ServerRequest request, String name, int fallback) {
        try {
            return request.queryParam(name).map(Integer::parseInt).orElse(fallback);
        } catch (NumberFormatException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "分页参数格式不正确");
        }
    }
}
