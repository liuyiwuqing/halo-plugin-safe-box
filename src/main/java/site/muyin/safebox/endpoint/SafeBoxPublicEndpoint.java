package site.muyin.safebox.endpoint;

import lombok.RequiredArgsConstructor;
import org.springdoc.webflux.core.fn.SpringdocRouteBuilder;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.ServerResponse;
import run.halo.app.core.extension.endpoint.CustomEndpoint;
import run.halo.app.extension.GroupVersion;
import site.muyin.safebox.endpoint.routes.SafeBoxUnlockRoutes;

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

    @Override
    public RouterFunction<ServerResponse> endpoint() {
        return SpringdocRouteBuilder.route()
            .POST("/unlock", safeBoxUnlockRoutes::unlock,
                builder -> builder.operationId("safebox-unlock").description("解锁受保护附件").tag(PUBLIC_TAG))
            .build();
    }

    @Override
    public GroupVersion groupVersion() {
        return GroupVersion.parseAPIVersion(PUBLIC_GROUP_VERSION);
    }
}
