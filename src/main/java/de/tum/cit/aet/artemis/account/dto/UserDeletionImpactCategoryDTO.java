package de.tum.cit.aet.artemis.account.dto;

import de.tum.cit.aet.artemis.account.service.user.deletion.UserDeletionAction;
import de.tum.cit.aet.artemis.account.service.user.deletion.UserDeletionDataCategory;
import io.swagger.v3.oas.annotations.media.Schema;

public record UserDeletionImpactCategoryDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UserDeletionDataCategory category,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UserDeletionAction action, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long count) {
}
