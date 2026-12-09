package site.muyin.safebox.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.experimental.Accessors;

/** URL 密码模式启用状态。 */
@Data
@Accessors(chain = true)
public class SafeBoxUrlPwdConfig {

    @Schema(description = "是否已启用 URL 密码模式")
    private Boolean enabled;
}
