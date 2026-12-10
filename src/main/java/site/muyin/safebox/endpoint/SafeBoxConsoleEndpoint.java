package site.muyin.safebox.endpoint;

import lombok.RequiredArgsConstructor;
import org.springdoc.webflux.core.fn.SpringdocRouteBuilder;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.server.RequestPredicates;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.ServerResponse;
import run.halo.app.core.extension.endpoint.CustomEndpoint;
import run.halo.app.extension.GroupVersion;
import site.muyin.safebox.endpoint.routes.SafeBoxRuleRoutes;
import site.muyin.safebox.endpoint.routes.SafeBoxUrlPwdRoutes;

import static site.muyin.safebox.constant.SafeBoxConstants.CONSOLE_GROUP_VERSION;

/**
 * 保险箱控制台接口。
 *
 * @author Lywq
 * @since 1.0.0
 */
@Component
@RequiredArgsConstructor
public class SafeBoxConsoleEndpoint implements CustomEndpoint {

    public static final String CONSOLE_TAG = CONSOLE_GROUP_VERSION + "/SafeBox";

    private final SafeBoxRuleRoutes safeBoxRuleRoutes;

    private final site.muyin.safebox.endpoint.routes.SafeBoxGrantRoutes safeBoxGrantRoutes;

    private final SafeBoxUrlPwdRoutes safeBoxUrlPwdRoutes;

    @Override
    public RouterFunction<ServerResponse> endpoint() {
        return SpringdocRouteBuilder.route()
            .nest(RequestPredicates.path("rules"), safeBoxRuleRoutes::consoleRoutes)
            .nest(RequestPredicates.path("grants"), safeBoxGrantRoutes::consoleRoutes)
            .nest(RequestPredicates.path("url-pwd"), safeBoxUrlPwdRoutes::consoleRoutes)
            .build();
    }

    @Override
    public GroupVersion groupVersion() {
        return GroupVersion.parseAPIVersion(CONSOLE_GROUP_VERSION);
    }
}
