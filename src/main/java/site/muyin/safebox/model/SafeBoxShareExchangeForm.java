package site.muyin.safebox.model;

import io.swagger.v3.oas.annotations.media.Schema;

public record SafeBoxShareExchangeForm(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, accessMode = Schema.AccessMode.WRITE_ONLY) String token
) { }
