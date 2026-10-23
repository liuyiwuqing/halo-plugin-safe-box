package site.muyin.safebox.model;

import io.swagger.v3.oas.annotations.media.Schema;

public record SafeBoxLogoutForm(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String path) { }
