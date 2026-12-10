package site.muyin.safebox.service;

import static site.muyin.safebox.constant.SafeBoxConstants.SKIP_VERIFY_PERMISSION;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import run.halo.app.core.extension.Role;
import run.halo.app.core.user.service.RoleService;
import site.muyin.safebox.model.SafeBoxSkipAuthSetting;

/**
 * 判断当前用户是否可以跳过密码校验。
 */
@Component
@RequiredArgsConstructor
public class SafeBoxSkipVerifyService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** WebSessionServerSecurityContextRepository 保存登录态的 Session 属性名。 */
    private static final String SPRING_SECURITY_CONTEXT_ATTR = "SPRING_SECURITY_CONTEXT";

    private static final TypeReference<List<String>> PERMISSIONS_TYPE = new TypeReference<>() {};

    private final RoleService roleService;

    /**
     * 保险箱过滤器是 AdditionalWebFilter，执行在 Spring Security 之前，
     * ReactiveSecurityContextHolder 此时为空。登录态从 WebSession 中保存的 SecurityContext 读取。
     */
    public Mono<String> currentUsername(ServerWebExchange exchange) {
        return exchange.getSession()
            .map(session -> session.getAttribute(SPRING_SECURITY_CONTEXT_ATTR))
            .map(attribute -> attribute instanceof SecurityContext context
                ? context.getAuthentication() : null)
            .map(this::authenticatedUsername)
            .defaultIfEmpty("");
    }

    private String authenticatedUsername(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()
            || authentication instanceof AnonymousAuthenticationToken
            || !StringUtils.hasText(authentication.getName())) {
            return "";
        }
        return authentication.getName();
    }

    /**
     * ui-permissions 不是 Spring Security 的 authority，权限点模式需通过角色服务解析。
     * 超级管理员的 ui-permissions 为 ["*"]，因此通配符也视为命中。
     */
    public Mono<Boolean> canSkipPasswordVerify(SafeBoxSkipAuthSetting setting, String username) {
        var permissionMode = setting.permissionModeOrDefault();
        var roleMode = setting.roleModeOrDefault();
        if (!permissionMode && !roleMode || !StringUtils.hasText(username)) {
            return Mono.just(false);
        }
        // 两种模式相互独立：任一模式命中即可放行，互不改变对方判定。
        Mono<Boolean> byPermission = permissionMode ? matchesPermission(username) : Mono.just(false);
        Mono<Boolean> byRole = roleMode ? matchesRole(username, setting.rolesOrDefault()) : Mono.just(false);
        return Mono.zip(byPermission, byRole)
            .map(result -> Boolean.TRUE.equals(result.getT1()) || Boolean.TRUE.equals(result.getT2()));
    }

    private Mono<Boolean> matchesRole(String username, List<String> selected) {
        if (selected.isEmpty()) {
            return Mono.just(false);
        }
        return roleService.getRolesByUsername(username).collectList()
            .map(userRoles -> selected.stream().anyMatch(userRoles::contains));
    }

    private Mono<Boolean> matchesPermission(String username) {
        return roleService.getRolesByUsername(username).collectList()
            .filter(userRoles -> !userRoles.isEmpty())
            .flatMapMany(userRoles -> roleService.listPermissions(Set.copyOf(userRoles)))
            .map(SafeBoxSkipVerifyService::uiPermissions)
            .filter(permissions -> permissions.contains("*")
                || permissions.contains(SKIP_VERIFY_PERMISSION))
            .hasElements();
    }

    private static Set<String> uiPermissions(Role role) {
        if (role.getMetadata() == null) {
            return Set.of();
        }
        var annotations = role.getMetadata().getAnnotations();
        if (annotations == null) {
            return Set.of();
        }
        var permissions = new HashSet<String>();
        for (var key : List.of(Role.UI_PERMISSIONS_ANNO, Role.UI_PERMISSIONS_AGGREGATED_ANNO)) {
            var value = annotations.get(key);
            if (!StringUtils.hasText(value)) {
                continue;
            }
            try {
                var parsed = MAPPER.readValue(value, PERMISSIONS_TYPE);
                if (parsed != null) {
                    permissions.addAll(parsed);
                }
            } catch (Exception ignored) {
                // 第三方角色可能声明非法权限格式，忽略即可。
            }
        }
        return permissions;
    }
}
