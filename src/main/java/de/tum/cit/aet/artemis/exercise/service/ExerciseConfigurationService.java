package de.tum.cit.aet.artemis.exercise.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamAssignmentConfigDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseDefaultConfigurationsRepository;
import de.tum.cit.aet.artemis.exercise.repository.PlagiarismDetectionConfigRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamAssignmentConfigRepository;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;

/**
 * Gives every newly stored exercise its permanent configuration rows.
 * <p>
 * An exercise owns exactly one team assignment configuration and one plagiarism detection configuration, whatever its type
 * and whether or not it is a team exercise, and a programming exercise also owns one Metis configuration, whether or not the
 * Metis module is enabled on this server. All of them hold the key to the exercise, so they can only be inserted once the
 * exercise is stored, and every path that stores a new exercise (creation, every kind of import, copies) calls
 * {@link #initialize} right after it. Later changes only update the rows in place; nothing here is called when a setting
 * changes.
 * <p>
 * No transaction spans the calls: each is one simple repository statement, and the inserts are idempotent so that a path
 * which ran them already is not an error.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class ExerciseConfigurationService {

    private final TeamAssignmentConfigRepository teamAssignmentConfigRepository;

    private final PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository;

    private final ExerciseDefaultConfigurationsRepository exerciseDefaultConfigurationsRepository;

    public ExerciseConfigurationService(TeamAssignmentConfigRepository teamAssignmentConfigRepository, PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository,
            ExerciseDefaultConfigurationsRepository exerciseDefaultConfigurationsRepository) {
        this.teamAssignmentConfigRepository = teamAssignmentConfigRepository;
        this.plagiarismDetectionConfigRepository = plagiarismDetectionConfigRepository;
        this.exerciseDefaultConfigurationsRepository = exerciseDefaultConfigurationsRepository;
    }

    /**
     * Creates the configuration rows of a newly stored exercise with the defaults.
     *
     * @param stored the exercise that was just stored
     */
    public void initialize(Exercise stored) {
        initialize(stored, ExerciseSettingsDTO.NONE);
    }

    /**
     * Creates the configuration rows of a newly stored exercise and applies the settings the creating request carried to them
     * in place. The team settings of an exercise that is not in team mode keep the defaults, whatever the request carried. The
     * Metis configuration of a programming exercise is created with its defaults; no request carries Metis settings. The
     * channel name is not stored here: the caller creates the channel.
     *
     * @param stored    the exercise that was just stored
     * @param requested the settings the request carried; a missing one keeps the defaults
     */
    public void initialize(Exercise stored, ExerciseSettingsDTO requested) {
        teamAssignmentConfigRepository.applyTo(stored.getId(), stored.isTeamMode() ? requested.teamAssignmentConfig() : null);
        plagiarismDetectionConfigRepository.applyTo(stored.getId(), requested.plagiarismDetectionConfig());
        exerciseDefaultConfigurationsRepository.ensureDefaultConfigurations(stored);
    }

    /**
     * Creates the configuration rows of a newly stored import like {@link #initialize(Exercise, ExerciseSettingsDTO)}, but
     * takes a setting that the import does not carry from the source exercise.
     *
     * @param stored    the imported exercise that was just stored
     * @param source    the stored exercise it was imported from
     * @param requested the settings the import carried
     */
    public void initializeImport(Exercise stored, Exercise source, ExerciseSettingsDTO requested) {
        TeamAssignmentConfigDTO team = requested.teamAssignmentConfig();
        if (team == null && stored.isTeamMode()) {
            team = TeamAssignmentConfigDTO.of(teamAssignmentConfigRepository.findByExerciseId(source.getId()).orElse(null));
        }
        PlagiarismDetectionConfigDTO plagiarism = requested.plagiarismDetectionConfig();
        if (plagiarism == null) {
            plagiarism = plagiarismDetectionConfigRepository.loadFor(source.getId());
        }
        initialize(stored, new ExerciseSettingsDTO(team, plagiarism, requested.channelName()));
    }

    /**
     * Reads the stored configurations of an exercise, for a response that reports them.
     *
     * @param exercise the stored exercise
     * @return the team settings of a team exercise and the plagiarism detection settings, without a channel name
     */
    public ExerciseSettingsDTO loadConfigurations(Exercise exercise) {
        return loadConfigurations(exercise.getId(), exercise.getMode());
    }

    /**
     * Form of {@link #loadConfigurations(Exercise)} for a caller that does not hold the exercise.
     *
     * @param exerciseId the id of the stored exercise
     * @param mode       the mode of the exercise
     * @return the team settings of a team exercise and the plagiarism detection settings, without a channel name
     */
    public ExerciseSettingsDTO loadConfigurations(Long exerciseId, ExerciseMode mode) {
        return new ExerciseSettingsDTO(teamAssignmentConfigRepository.loadFor(exerciseId, mode), plagiarismDetectionConfigRepository.loadFor(exerciseId), null);
    }
}
