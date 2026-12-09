package site.muyin.safebox.model;

import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 生成的 URL 密码结果。
 */
@Data
@Accessors(chain = true)
public class SafeBoxUrlPwdCreated {

    private String token;

    private String url;
}
