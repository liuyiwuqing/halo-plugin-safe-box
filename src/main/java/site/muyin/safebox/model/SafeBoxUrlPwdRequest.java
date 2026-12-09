package site.muyin.safebox.model;

import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 生成 URL 密码请求。
 */
@Data
@Accessors(chain = true)
public class SafeBoxUrlPwdRequest {

    private String path;
}
