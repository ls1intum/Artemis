package de.tum.cit.aet.artemis.account.dto;

import org.jspecify.annotations.Nullable;

import io.swagger.v3.oas.annotations.media.Schema;

public record UserDeletionResultDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) @Nullable Long userId,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String login, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UserDeletionResultStatus status,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) @Nullable String reason) {
}
