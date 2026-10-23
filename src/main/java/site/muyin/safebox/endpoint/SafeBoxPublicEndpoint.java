package site.muyin.safebox.endpoint;

import lombok.RequiredArgsConstructor;
import org.springdoc.webflux.core.fn.SpringdocRouteBuilder;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.ServerResponse;
import run.halo.app.core.extension.endpoint.CustomEndpoint;
import run.halo.app.extension.GroupVersion;
import site.muyin.safebox.endpoint.routes.SafeBoxUnlockRoutes;

import static org.springdoc.core.fn.builders.requestbody.Builder.requestBodyBuilder;
import static org.springdoc.core.fn.builders.content.Builder.contentBuilder;
import static org.springdoc.core.fn.builders.schema.Builder.schemaBuilder;
import static org.springdoc.core.fn.builders.apiresponse.Builder.responseBuilder;
import static site.muyin.safebox.constant.SafeBoxConstants.PUBLIC_GROUP_VERSION;

/**
 * 保险箱公开接口。
 *
 * @author Lywq
 * @since 1.0.0
 */
@Component
@RequiredArgsConstructor
public class SafeBoxPublicEndpoint implements CustomEndpoint {

    public static final String PUBLIC_TAG = PUBLIC_GROUP_VERSION + "/SafeBox";

    private final SafeBoxUnlockRoutes safeBoxUnlockRoutes;

    private final site.muyin.safebox.endpoint.routes.SafeBoxGrantExchangeRoutes safeBoxGrantExchangeRoutes;

    @Override
    public RouterFunction<ServerResponse> endpoint() {
        return SpringdocRouteBuilder.route()
            .POST("/unlock", safeBoxUnlockRoutes::unlock,
                builder -> builder.operationId("safebox-unlock").description("解锁受保护资源").tag(PUBLIC_TAG)
                    .requestBody(requestBodyBuilder().required(true).content(contentBuilder()
                        .mediaType(org.springframework.http.MediaType.APPLICATION_FORM_URLENCODED_VALUE)
                        .schema(schemaBuilder().implementation(site.muyin.safebox.model.SafeBoxUnlockForm.class))))
                    .response(responseBuilder().responseCode("303").description("验证成功后跳回资源或解锁页面")))
            .POST("/logout", safeBoxUnlockRoutes::logout,
                builder -> builder.operationId("safebox-logout").description("退出当前资源授权").tag(PUBLIC_TAG)
                    .requestBody(requestBodyBuilder().required(true).content(contentBuilder()
                        .mediaType(org.springframework.http.MediaType.APPLICATION_FORM_URLENCODED_VALUE)
                        .schema(schemaBuilder().implementation(site.muyin.safebox.model.SafeBoxLogoutForm.class))))
                    .response(responseBuilder().responseCode("303").description("验证成功后跳回资源或解锁页面")))
            .POST("/grants/share/exchange", safeBoxGrantExchangeRoutes::share,
                builder -> builder.operationId("safebox-share-exchange").description("兑换临时分享授权").tag(PUBLIC_TAG)
                    .requestBody(requestBodyBuilder().required(true).content(contentBuilder()
                        .mediaType(org.springframework.http.MediaType.APPLICATION_FORM_URLENCODED_VALUE)
                        .schema(schemaBuilder().implementation(site.muyin.safebox.model.SafeBoxShareExchangeForm.class))))
                    .response(responseBuilder().responseCode("303").description("验证成功后跳回资源或解锁页面")))
            .POST("/grants/code/exchange", safeBoxGrantExchangeRoutes::code,
                builder -> builder.operationId("safebox-code-exchange").description("兑换独立访问码").tag(PUBLIC_TAG)
                    .requestBody(requestBodyBuilder().required(true).content(contentBuilder()
                        .mediaType(org.springframework.http.MediaType.APPLICATION_FORM_URLENCODED_VALUE)
                        .schema(schemaBuilder().implementation(site.muyin.safebox.model.SafeBoxCodeExchangeForm.class))))
                    .response(responseBuilder().responseCode("303").description("验证成功后跳回资源或解锁页面")))
            .build();
    }

    @Override
    public GroupVersion groupVersion() {
        return GroupVersion.parseAPIVersion(PUBLIC_GROUP_VERSION);
    }
}
