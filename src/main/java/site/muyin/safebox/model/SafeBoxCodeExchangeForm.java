package site.muyin.safebox.model;

import io.swagger.v3.oas.annotations.media.Schema;

public record SafeBoxCodeExchangeForm(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String path,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, accessMode = Schema.AccessMode.WRITE_ONLY) String code
) { }
