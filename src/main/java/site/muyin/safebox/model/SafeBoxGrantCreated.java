package site.muyin.safebox.model;

import io.swagger.v3.oas.annotations.media.Schema;
import site.muyin.safebox.scheme.SafeBoxGrant;

/** 凭据只在创建响应出现一次，不能通过列表或详情再次读取。 */
public record SafeBoxGrantCreated(
    SafeBoxGrant grant,
    @Schema(description = "仅本次返回的分享凭据或完整访问码，请及时复制") String credential,
    @Schema(description = "SHARE 类型的本站相对分享地址，CODE 类型为空") String sharePath
) {
}
