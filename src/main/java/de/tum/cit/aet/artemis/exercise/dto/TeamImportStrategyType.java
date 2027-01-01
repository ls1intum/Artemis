package de.tum.cit.aet.artemis.exercise.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The TeamImportStrategyType enumeration.
 */
@Schema(description = "CREATE_ONLY keeps the teams of the exercise. It skips a new team if its short name is already used in the exercise or if one of its students already has a team there. PURGE_EXISTING first deletes all teams and participations of the exercise and then adds all new teams.")
public enum TeamImportStrategyType {
    PURGE_EXISTING, CREATE_ONLY
}
