package de.tum.cit.aet.artemis.exercise.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;

/**
 * The settings of an exercise that are stored outside its own row: the team assignment and the plagiarism detection configuration have rows of their own that name the
 * exercise, and the channel name belongs to the channel of the exercise. They travel next to the exercise: a request returns the ones it asks for, and a response is created
 * from the stored ones.
 *
 * @param teamAssignmentConfig      the team sizes, or null if the exercise is no team exercise or they are not requested or not reported
 * @param plagiarismDetectionConfig the plagiarism detection settings, or null if they are not requested or not reported
 * @param channelName               the name of the channel of the exercise, or null if it is not requested or not reported
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseSettingsDTO(@Nullable TeamAssignmentConfigDTO teamAssignmentConfig, @Nullable PlagiarismDetectionConfigDTO plagiarismDetectionConfig,
        @Nullable String channelName) {

    /** No settings: a request keeps the defaults or the stored values, and a response does not report them. */
    public static final ExerciseSettingsDTO NONE = new ExerciseSettingsDTO(null, null, null);

    /**
     * Returns the same settings with another channel name.
     *
     * @param newChannelName the name of the channel, or null for none
     * @return the settings with that channel name
     */
    public ExerciseSettingsDTO withChannelName(@Nullable String newChannelName) {
        return new ExerciseSettingsDTO(teamAssignmentConfig, plagiarismDetectionConfig, newChannelName);
    }

    /**
     * Returns the same settings without the ids of the configuration rows, for a file that another instance reads back.
     *
     * @return the settings without ids
     */
    public ExerciseSettingsDTO withoutIds() {
        return new ExerciseSettingsDTO(teamAssignmentConfig == null ? null : teamAssignmentConfig.withoutId(),
                plagiarismDetectionConfig == null ? null : plagiarismDetectionConfig.withoutId(), channelName);
    }
}
