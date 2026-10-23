package site.muyin.safebox.endpoint.routes;

import java.util.HashMap;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import run.halo.app.theme.TemplateNameResolver;
import site.muyin.safebox.constant.SafeBoxConstants;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.SafeBoxRuleService;

/**
 * 保险箱固定解锁页面路由。
 *
 * @author Lywq
 * @since 1.0.0
 */
@Component
public class SafeBoxUnlockPageRoutes {

    private static final String INVALID_PASSWORD_ERROR = "invalid-password";

    private final SafeBoxRuleService safeBoxRuleService;
    private final TemplateNameResolver templateNameResolver;

    public SafeBoxUnlockPageRoutes(SafeBoxRuleService safeBoxRuleService,
        TemplateNameResolver templateNameResolver) {
        this.safeBoxRuleService = safeBoxRuleService;
        this.templateNameResolver = templateNameResolver;
    }

    public Mono<ServerResponse> render(ServerRequest request) {
        var path = request.queryParam("path").orElse("");
        if (!StringUtils.hasText(path)) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少资源路径"));
        }
        return safeBoxRuleService.findMatchedRule(path)
            .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "没有匹配的保险箱规则")))
            .flatMap(rule -> renderWithRule(request, rule, path));
    }

    private Mono<ServerResponse> renderWithRule(ServerRequest request, SafeBoxRule rule, String path) {
        var model = new HashMap<String, Object>();
        model.put("rule", site.muyin.safebox.model.SafeBoxRuleViews.publicView(rule));
        model.put("path", path);
        model.put("displayName", displayName(rule));
        model.put("description", description(rule));
        model.put("error", errorMessage(request.queryParam("error").orElse("")));
        model.put("unlockAction", SafeBoxConstants.PUBLIC_UNLOCK_PATH);
        model.put("unlockPagePath", SafeBoxConstants.PUBLIC_UNLOCK_PAGE_PATH);
        return templateNameResolver
            .resolveTemplateNameOrDefault(request.exchange(), SafeBoxConstants.PUBLIC_UNLOCK_PAGE_TEMPLATE)
            .flatMap(templateName -> ServerResponse.ok()
                .header("Cache-Control", "no-store")
                .header("Referrer-Policy", "no-referrer")
                .contentType(MediaType.TEXT_HTML)
                .render(templateName, model));
    }

    private static String displayName(SafeBoxRule rule) {
        if (rule.getSpec() == null || !StringUtils.hasText(rule.getSpec().getDisplayName())) {
            return "受保护资源";
        }
        return rule.getSpec().getDisplayName();
    }

    private static String description(SafeBoxRule rule) {
        if (rule.getSpec() == null || !StringUtils.hasText(rule.getSpec().getDescription())) {
            return "该资源已开启访问保护，请输入密码后继续访问。";
        }
        return rule.getSpec().getDescription();
    }

    private static String errorMessage(String error) {
        if (INVALID_PASSWORD_ERROR.equals(error)) {
            return "密码不正确。";
        }
        return null;
    }
}
