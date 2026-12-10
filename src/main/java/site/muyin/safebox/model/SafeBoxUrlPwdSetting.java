package site.muyin.safebox.model;

import static site.muyin.safebox.constant.SafeBoxConstants.DEFAULT_URL_PWD_KEY;

import lombok.Data;
import lombok.experimental.Accessors;

/**
 * URL 密码设置。
 */
@Data
@Accessors(chain = true)
public class SafeBoxUrlPwdSetting {

    public static final String GROUP = "urlPwd";

    private Boolean enabled;

    /** 表单字段名为 urlPwdParam（key 为保留名，不能用作字段名）。 */
    private String urlPwdParam;

    private String signatureKey;

    public boolean enabledOrDefault() {
        return enabled != null && enabled;
    }

    /** URL 密码查询参数名，默认 pwd。 */
    public String keyOrDefault() {
        return urlPwdParam == null || urlPwdParam.isBlank() ? DEFAULT_URL_PWD_KEY : urlPwdParam;
    }

    public String signatureKeyOrDefault() {
        return signatureKey == null ? "" : signatureKey;
    }

    public static SafeBoxUrlPwdSetting defaults() {
        return new SafeBoxUrlPwdSetting()
            .setEnabled(false)
            .setUrlPwdParam(DEFAULT_URL_PWD_KEY)
            .setSignatureKey("");
    }
}
