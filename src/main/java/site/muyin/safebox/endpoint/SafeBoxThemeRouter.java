package site.muyin.safebox.endpoint;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerResponse;
import site.muyin.safebox.endpoint.routes.SafeBoxUnlockPageRoutes;

import static org.springframework.web.reactive.function.server.RequestPredicates.GET;
import static site.muyin.safebox.constant.SafeBoxConstants.PUBLIC_UNLOCK_PAGE_PATH;

/**
 * 保险箱主题侧公开路由。
 *
 * @author Lywq
 * @since 1.0.0
 */
@Configuration(proxyBeanMethods = false)
public class SafeBoxThemeRouter {

    @Bean
    RouterFunction<ServerResponse> safeBoxThemeRouterFunction(SafeBoxUnlockPageRoutes safeBoxUnlockPageRoutes) {
        return RouterFunctions.route(GET(PUBLIC_UNLOCK_PAGE_PATH), safeBoxUnlockPageRoutes::render);
    }
}
