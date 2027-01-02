package de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.hyperion.domain.ExerciseRefinementScope;
import de.tum.cit.aet.artemis.hyperion.dto.GenerationMode;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.HyperionGenerationSettings;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;

/**
 * Published by {@link GenerationJobService} once a generation job has been claimed, so {@link GenerationTaskService} can run it asynchronously off the request
 * thread. Using an event keeps the job service free of a dependency on the task service, which would otherwise close a construction cycle.
 *
 * @param expectedProblemStatement the problem statement as it was when the job was started; persistence refuses to overwrite later manual edits
 * @param expectedTitle            the title as it was when the job was started; persistence refuses to overwrite later manual edits
 * @param deadlineAt               the absolute admission-time deadline for this job, or {@code null} when disabled
 * @param budgetReservationId      the in-flight budget reservation to release when the async job finishes, or {@code null} when admission budgets are disabled
 * @param sourceBrief              the authoritative instructor brief for a from-scratch generation, or {@code null} for a statement-driven run
 * @param refinementScope          requested revision requiring approval before saving, absent for ordinary runs
 * @param variantPreparation       optional source-copy preparation for a new variant destination
 * @param settings                 the effort profile this run resolved to, or {@code null} to run the deployment default. Carried on the event rather than re-resolved on the
 *                                     worker, so admission, the deadline it computed, and the run itself can never disagree about which configuration was admitted
 */
public record GenerationStartedEvent(String jobId, User user, ProgrammingExercise exercise, String userPrompt, GenerationMode mode, String expectedProblemStatement,
        String expectedTitle, @Nullable Instant deadlineAt, @Nullable String budgetReservationId, @Nullable String sourceBrief, @Nullable HyperionGenerationSettings settings,
        @Nullable GenerationVariantPreparation variantPreparation, @Nullable ExerciseRefinementScope refinementScope) {

    public GenerationStartedEvent(String jobId, User user, ProgrammingExercise exercise, String userPrompt, GenerationMode mode, String expectedProblemStatement,
            String expectedTitle, @Nullable Instant deadlineAt, @Nullable String budgetReservationId, @Nullable String sourceBrief, @Nullable HyperionGenerationSettings settings,
            @Nullable GenerationVariantPreparation variantPreparation) {
        this(jobId, user, exercise, userPrompt, mode, expectedProblemStatement, expectedTitle, deadlineAt, budgetReservationId, sourceBrief, settings, variantPreparation, null);
    }

    public GenerationStartedEvent(String jobId, User user, ProgrammingExercise exercise, String userPrompt, GenerationMode mode, String expectedProblemStatement,
            String expectedTitle, @Nullable Instant deadlineAt, @Nullable String budgetReservationId, @Nullable String sourceBrief, @Nullable HyperionGenerationSettings settings) {
        this(jobId, user, exercise, userPrompt, mode, expectedProblemStatement, expectedTitle, deadlineAt, budgetReservationId, sourceBrief, settings, null);
    }

    public GenerationStartedEvent(String jobId, User user, ProgrammingExercise exercise, String userPrompt, GenerationMode mode) {
        this(jobId, user, exercise, userPrompt, mode, exercise.getProblemStatement(), exercise.getTitle(), null, null, null, null);
    }

    public GenerationStartedEvent(String jobId, User user, ProgrammingExercise exercise, String userPrompt, GenerationMode mode, String expectedProblemStatement,
            String expectedTitle, @Nullable Instant deadlineAt) {
        this(jobId, user, exercise, userPrompt, mode, expectedProblemStatement, expectedTitle, deadlineAt, null, null, null);
    }

    public GenerationStartedEvent(String jobId, User user, ProgrammingExercise exercise, String userPrompt, GenerationMode mode, String expectedProblemStatement,
            String expectedTitle, @Nullable Instant deadlineAt, @Nullable String budgetReservationId) {
        this(jobId, user, exercise, userPrompt, mode, expectedProblemStatement, expectedTitle, deadlineAt, budgetReservationId, null, null);
    }

    public GenerationStartedEvent(String jobId, User user, ProgrammingExercise exercise, String userPrompt, GenerationMode mode, String expectedProblemStatement,
            String expectedTitle, @Nullable Instant deadlineAt, @Nullable String budgetReservationId, @Nullable String sourceBrief) {
        this(jobId, user, exercise, userPrompt, mode, expectedProblemStatement, expectedTitle, deadlineAt, budgetReservationId, sourceBrief, null);
    }
}
