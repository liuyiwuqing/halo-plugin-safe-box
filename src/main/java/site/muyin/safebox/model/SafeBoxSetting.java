package site.muyin.safebox.model;

import lombok.Data;
import lombok.experimental.Accessors;
import site.muyin.safebox.constant.SafeBoxConstants;

/**
 * 插件基础设置。
 *
 * @author Lywq
 * @since 1.0.0
 */
@Data
@Accessors(chain = true)
public class SafeBoxSetting {

    public static final String GROUP = "general";

    private Boolean enabled;

    private Long defaultTtlSeconds;

    public boolean enabledOrDefault() {
        return enabled == null || enabled;
    }

    public long defaultTtlSecondsOrDefault() {
        if (defaultTtlSeconds == null || defaultTtlSeconds < 60) {
            return SafeBoxConstants.DEFAULT_TTL_SECONDS;
        }
        return defaultTtlSeconds;
    }

    public static SafeBoxSetting defaults() {
        return new SafeBoxSetting()
            .setEnabled(true)
            .setDefaultTtlSeconds(SafeBoxConstants.DEFAULT_TTL_SECONDS);
    }
}
