package site.muyin.safebox.constant;

/**
 * 保险箱插件常量。
 *
 * @author Lywq
 * @since 1.0.0
 */
public final class SafeBoxConstants {

    public static final String EXTENSION_GROUP = "safebox.muyin.site";

    public static final String CONSOLE_GROUP_VERSION = "console.safebox.muyin.site/v1alpha1";

    public static final String PUBLIC_GROUP_VERSION = "public.safebox.muyin.site/v1alpha1";

    public static final String PUBLIC_UNLOCK_PAGE_PATH = "/safebox/unlock";

    public static final String PUBLIC_UNLOCK_PAGE_TEMPLATE = "safebox-unlock";

    public static final String PUBLIC_UNLOCK_PATH = "/apis/public.safebox.muyin.site/v1alpha1/unlock";

    public static final String RULE_EXTENSION_NAME_PREFIX = "safebox-rule-";

    public static final long DEFAULT_TTL_SECONDS = 3600;

    public static final String DEFAULT_URL_PWD_KEY = "pwd";

    public static final String PLUGIN_CONFIG_MAP_NAME = "plugin-safebox-config";

    public static final String SKIP_VERIFY_PERMISSION = "plugin:safebox:skip-password-verify";

    public static final String INVALID_PASSWORD_ERROR = "invalid-password";

    private SafeBoxConstants() {
    }
}
