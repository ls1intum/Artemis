package de.tum.cit.aet.artemis.programming.service;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ErrorConstants;
import de.tum.cit.aet.artemis.programming.dto.BuildContainerDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildContainerRepositoryDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildPhaseDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildPlanPhasesDTO;

/**
 * Validates the build plan configuration of a programming exercise.
 * <p>
 * The same rules apply wherever a build plan is saved, i.e. both when the whole exercise is updated and when only the
 * build plan is updated from the build plan editor, so both paths validate through this class. A violation names the
 * container, and where applicable the phase, it occurred in, so that an instructor can tell which part of a build plan
 * with several containers has to be fixed.
 */
public final class BuildPlanConfigurationValidator {

    private static final String ENTITY_NAME = "buildConfig";

    /** The message parameter that names the build container an error refers to. */
    private static final String CONTAINER_PARAMETER = "container";

    /** The message parameter that names the build phase an error refers to. */
    private static final String PHASE_PARAMETER = "phase";

    private BuildPlanConfigurationValidator() {
    }

    /**
     * Creates a bad request for a build plan violation that names the offending part of the build plan.
     * <p>
     * The client resolves the text of the alert from the "message" property and interpolates the values of the "params"
     * property into it, so a parameterized error has to carry both: without "message" the client falls back to showing
     * the untranslated default message.
     *
     * @param defaultMessage        the message shown if the error key has no translation
     * @param errorKey              the key of the translation to show
     * @param translationParameters the values interpolated into the translation, e.g. the name of the container
     * @return the exception to throw
     */
    private static BadRequestAlertException badRequest(String defaultMessage, String errorKey, Map<String, Object> translationParameters) {
        return new BadRequestAlertException(ErrorConstants.PARAMETERIZED_TYPE, defaultMessage, ENTITY_NAME, errorKey,
                Map.of("message", "error." + errorKey, "params", translationParameters));
    }

    /**
     * Validates that a build plan can be executed, i.e. that it defines at least one container, that the container names
     * are unique, and that every container has a usable Docker image, valid build phases and, if it sets one, a timeout
     * that is positive and within the exercise's. A legacy build plan that carries a flat list of phases is validated as
     * the single container it is normalized into.
     *
     * @param buildPlan              the build plan to validate
     * @param exerciseTimeoutSeconds the timeout of the exercise in seconds, or 0 if the exercise uses the instance default
     * @throws BadRequestAlertException if the build plan violates any of the rules above
     */
    public static void validate(BuildPlanPhasesDTO buildPlan, int exerciseTimeoutSeconds) {
        final List<BuildContainerDTO> containers = buildPlan.effectiveContainers();
        // an empty build plan would leave the exercise without any way to build a submission
        if (containers.isEmpty()) {
            throw new BadRequestAlertException("A build plan must contain at least one build phase", ENTITY_NAME, "emptyBuildPlan");
        }

        final Set<String> containerNames = new HashSet<>();
        for (final BuildContainerDTO container : containers) {
            validateContainerName(container, containerNames);
            validateDockerImageOf(container);
            validateRepositoriesOf(container);
            validateTimeoutOf(container, exerciseTimeoutSeconds);
            validatePhasesOf(container);
        }
    }

    private static void validateRepositoriesOf(BuildContainerDTO container) {
        if (container.repositories() == null) {
            // the container is not scoped and receives the repositories of the exercise
            return;
        }
        // bean validation skips a null list element, and a selection without a type would fail every build of the plan
        // when the trigger scopes the repositories
        for (final BuildContainerRepositoryDTO repository : container.repositories()) {
            if (repository == null || repository.type() == null) {
                throw badRequest("A repository selection of a build container must name a repository type", "invalidBuildContainerRepository",
                        Map.of(CONTAINER_PARAMETER, container.name()));
            }
            // a selection by type provides every repository of that type, so a name the caller meant to restrict it with is refused
            if (repository.name() != null) {
                throw badRequest("A build container selects repositories by type, not by name", "namedBuildContainerRepository",
                        Map.of(CONTAINER_PARAMETER, container.name(), "repository", repository.name()));
            }
        }
    }

    private static void validateContainerName(BuildContainerDTO container, Set<String> alreadyUsedNames) {
        // bean validation only covers the build plan endpoint; a build plan that arrives as JSON inside the build config of
        // an exercise update can still carry a null container
        if (container == null) {
            throw badRequest("Invalid build container name", "invalidBuildContainerName", Map.of(CONTAINER_PARAMETER, ""));
        }
        if (container.name() == null || !BuildContainerDTO.BUILD_CONTAINER_NAME_PATTERN.matcher(container.name()).matches()) {
            throw badRequest("Invalid build container name", "invalidBuildContainerName", Map.of(CONTAINER_PARAMETER, String.valueOf(container.name())));
        }
        if (!alreadyUsedNames.add(container.name().toLowerCase(Locale.ROOT))) {
            throw badRequest("Build container names must be unique", "duplicateBuildContainerName", Map.of(CONTAINER_PARAMETER, container.name()));
        }
    }

    private static void validateDockerImageOf(BuildContainerDTO container) {
        // null selects the default image of the exercise; a blank image would be persisted verbatim and fail every build
        if (container.dockerImage() != null && container.dockerImage().isBlank()) {
            throw new BadRequestAlertException("The Docker image must not be blank", ENTITY_NAME, "blankDockerImage");
        }
    }

    private static void validateTimeoutOf(BuildContainerDTO container, int exerciseTimeoutSeconds) {
        if (container.timeoutSeconds() == null) {
            // the container uses the exercise's timeout
            return;
        }
        // the agent would replace a non-positive timeout by its instance maximum, which is not what an instructor who
        // typed it intended
        if (container.timeoutSeconds() <= 0) {
            throw badRequest("The timeout of a build container must be positive", "invalidBuildContainerTimeout", Map.of(CONTAINER_PARAMETER, container.name()));
        }
        // a container timeout tightens the exercise timeout, which has to cover the slowest container; one above it
        // would extend the exercise's budget instead. An exercise timeout of 0 means the instance default, which the
        // agent applies as the upper bound of every job anyway.
        if (exerciseTimeoutSeconds > 0 && container.timeoutSeconds() > exerciseTimeoutSeconds) {
            throw badRequest("The timeout of a build container must not exceed the timeout of the exercise", "buildContainerTimeoutExceedsExerciseTimeout",
                    Map.of(CONTAINER_PARAMETER, container.name(), "timeout", exerciseTimeoutSeconds));
        }
    }

    private static void validatePhasesOf(BuildContainerDTO container) {
        if (container.phases() == null || container.phases().isEmpty()) {
            throw badRequest("A build container must contain at least one build phase", "emptyBuildContainer", Map.of(CONTAINER_PARAMETER, container.name()));
        }

        // phase names only have to be unique within their container, as containers execute independently of each other
        final Set<String> phaseNames = new HashSet<>();
        for (final BuildPhaseDTO phase : container.phases()) {
            if (phase == null || phase.name() == null || !BuildPhaseDTO.BUILD_PHASE_NAME_PATTERN.matcher(phase.name()).matches()) {
                throw badRequest("Invalid build phase name", "invalidBuildPhaseName",
                        Map.of(CONTAINER_PARAMETER, container.name(), PHASE_PARAMETER, phase == null ? "" : String.valueOf(phase.name())));
            }

            final String normalizedName = phase.name().toLowerCase(Locale.ROOT);
            if (BuildPhaseDTO.RESERVED_PHASE_NAMES.contains(normalizedName)) {
                throw badRequest("Build phase names must not use reserved names", "reservedBuildPhaseName",
                        Map.of(CONTAINER_PARAMETER, container.name(), PHASE_PARAMETER, phase.name()));
            }
            if (!phaseNames.add(normalizedName)) {
                throw badRequest("Build phase names must be unique", "duplicateBuildPhaseName", Map.of(CONTAINER_PARAMETER, container.name(), PHASE_PARAMETER, phase.name()));
            }

        }
    }
}
