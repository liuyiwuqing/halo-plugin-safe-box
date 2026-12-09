package site.muyin.safebox.model;

import java.util.List;
import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 跳过校验设置。权限点模式与角色模式相互独立，两者均关闭时所有访问都需要校验。
 */
@Data
@Accessors(chain = true)
public class SafeBoxSkipAuthSetting {

    public static final String GROUP = "skipAuth";

    private Boolean permissionMode;

    private Boolean roleMode;

    /** 表单字段 roles（多选），拥有其中任一角色的用户可跳过校验。 */
    private List<String> roles;

    public boolean permissionModeOrDefault() {
        return Boolean.TRUE.equals(permissionMode);
    }

    public boolean roleModeOrDefault() {
        return Boolean.TRUE.equals(roleMode);
    }

    public List<String> rolesOrDefault() {
        return roles == null ? List.of() : roles;
    }

    public static SafeBoxSkipAuthSetting defaults() {
        return new SafeBoxSkipAuthSetting()
            .setPermissionMode(false)
            .setRoleMode(false)
            .setRoles(List.of());
    }
}
