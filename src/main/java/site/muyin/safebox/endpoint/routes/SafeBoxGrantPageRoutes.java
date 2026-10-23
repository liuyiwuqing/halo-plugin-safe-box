package site.muyin.safebox.endpoint.routes;

import java.util.HashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Mono;
import run.halo.app.theme.TemplateNameResolver;
import site.muyin.safebox.service.SafeBoxGrantService;

/** GET 仅展示授权范围，显式 POST 后才兑换授权。 */
@Component
@RequiredArgsConstructor
public class SafeBoxGrantPageRoutes {
    public static final String PAGE_PATH = "/safebox/share/{name}";
    public static final String EXCHANGE_PATH = "/apis/public.safebox.muyin.site/v1alpha1/grants/share/exchange";

    private final SafeBoxGrantService grantService;
    private final TemplateNameResolver templateNameResolver;

    public Mono<ServerResponse> render(ServerRequest request) {
        var headers = request.exchange().getResponse().getHeaders();
        headers.setCacheControl("no-store");
        headers.set("Referrer-Policy", "no-referrer");
        headers.set("X-Robots-Tag", "noindex, nofollow");
        var name = request.pathVariable("name");
        var token = request.queryParam("token").orElse("");
        return grantService.inspectShare(name, token)
            .flatMap(exchange -> {
                var spec = exchange.grant().getSpec();
                var model = new HashMap<String, Object>();
                model.put("name", name);
                model.put("token", token);
                model.put("path", spec.getPath());
                model.put("includeChildren", Boolean.TRUE.equals(spec.getIncludeChildren()));
                model.put("expiresAt", spec.getExpiresAt().toString());
                model.put("exchangeAction", EXCHANGE_PATH);
                return templateNameResolver.resolveTemplateNameOrDefault(request.exchange(), "safebox-share")
                    .flatMap(template -> ServerResponse.ok().contentType(MediaType.TEXT_HTML)
                        .header("Cache-Control", "no-store")
                        .header("Referrer-Policy", "no-referrer")
                        .render(template, model));
            });
    }
}
