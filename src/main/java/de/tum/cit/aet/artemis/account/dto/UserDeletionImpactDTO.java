package de.tum.cit.aet.artemis.account.dto;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

public record UserDeletionImpactDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long userId, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String login,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean automaticEligible, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean legacyDeleted,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean retentionOverrideRequired, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long totalAffectedObjects,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String impactFingerprint,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<UserDeletionImpactCategoryDTO> categories) {
}
