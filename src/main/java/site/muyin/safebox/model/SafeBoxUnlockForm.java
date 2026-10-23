package site.muyin.safebox.model;

import io.swagger.v3.oas.annotations.media.Schema;

/** Public form contract; passwords are input only. */
public record SafeBoxUnlockForm(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String path,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, accessMode = Schema.AccessMode.WRITE_ONLY) String password
) { }
