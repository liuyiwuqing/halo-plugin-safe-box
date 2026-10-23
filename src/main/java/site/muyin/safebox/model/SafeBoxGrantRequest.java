package site.muyin.safebox.model;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import lombok.Data;
import lombok.experimental.Accessors;

@Data
@Accessors(chain = true)
public class SafeBoxGrantRequest {
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
    private String ruleName;
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
    private String path;
    private Boolean includeChildren;
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
    private SafeBoxGrantType type;
    @Schema(description = "到期时间，默认 24 小时，须在 60 秒至 30 天之间")
    private Instant expiresAt;
}
