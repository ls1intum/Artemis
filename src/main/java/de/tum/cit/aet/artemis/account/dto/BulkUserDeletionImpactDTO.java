package de.tum.cit.aet.artemis.account.dto;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

public record BulkUserDeletionImpactDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<UserDeletionImpactDTO> users,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long totalAffectedObjects,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<UserDeletionImpactCategoryDTO> categories) {
}
