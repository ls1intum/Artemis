package de.tum.cit.aet.artemis.iris.service.session;

import static de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode.PROGRAMMING_EXERCISE_CHAT;

import java.util.concurrent.CompletableFuture;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.domain.settings.IrisCourseSettings;
import de.tum.cit.aet.artemis.iris.exception.IrisRateLimitExceededException;
import de.tum.cit.aet.artemis.iris.repository.IrisChatSessionRepository;
import de.tum.cit.aet.artemis.iris.service.IrisRateLimitService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;

/**
 * Starts the reflection after a delivered solution: when a new automatic result of a successful build arrives while a reflection is pending, Iris checks whether
 * the push applied the solution and, if so, acknowledges it and offers the summary. Only the offer group of the study has delivered solutions.
 * <p>
 * {@link IrisChatSessionService#handleNewResultEvent} asks here first, so that one push starts one run: a legacy event the same result would trigger is handed
 * over and Iris handles it in the same run when the push did not apply the solution.
 */
@Lazy
@Service
@Conditional(IrisEnabled.class)
public class IrisSolutionReflectionService {

    private static final Logger log = LoggerFactory.getLogger(IrisSolutionReflectionService.class);

    private final FeatureToggleService featureToggleService;

    private final IrisChatSessionRepository irisChatSessionRepository;

    private final IrisRateLimitService rateLimitService;

    private final IrisChatPipelineExecutionService chatPipelineExecutionService;

    public IrisSolutionReflectionService(FeatureToggleService featureToggleService, IrisChatSessionRepository irisChatSessionRepository, IrisRateLimitService rateLimitService,
            IrisChatPipelineExecutionService chatPipelineExecutionService) {
        this.featureToggleService = featureToggleService;
        this.irisChatSessionRepository = irisChatSessionRepository;
        this.rateLimitService = rateLimitService;
        this.chatPipelineExecutionService = chatPipelineExecutionService;
    }

    /**
     * Starts the reflection on a new result of a successful build, if one is pending.
     *
     * @param result        the new result
     * @param submission    the submission of the result
     * @param exercise      the exercise of the submission
     * @param user          the student who pushed
     * @param settings      the Iris settings of the course
     * @param fallbackEvent the legacy event Iris handles instead when the push did not apply the solution, or null
     * @return whether the reflection takes the result; the caller then starts no run of its own
     */
    public boolean startReflection(Result result, ProgrammingSubmission submission, ProgrammingExercise exercise, User user, IrisCourseSettings settings,
            @Nullable String fallbackEvent) {
        if (!featureToggleService.isFeatureEnabled(Feature.IrisSolutionChoice) || !featureToggleService.isFeatureEnabled(Feature.IrisSolutionOfferGroup)) {
            return false;
        }
        // Athena feedback copies or zeroes the score; only test results show what the push changed.
        if (result.getAssessmentType() != AssessmentType.AUTOMATIC || result.getScore() == null) {
            return false;
        }
        // The session that is about this exercise now; a delivered solution in a session that moved on is not followed up.
        var session = irisChatSessionRepository.findLatestByEntityIdAndChatModeAndUserIdWithMessages(exercise.getId(), PROGRAMMING_EXERCISE_CHAT, user.getId(), Pageable.ofSize(1))
                .stream().findFirst().orElse(null);
        if (session == null || IrisSolutionWorkflow.pendingSolution(session).isEmpty()) {
            return false;
        }
        try {
            rateLimitService.checkRateLimitElseThrow(session, user);
        }
        catch (IrisRateLimitExceededException e) {
            // The legacy event would hit the same limit, so the result is settled without a run.
            log.debug("Skipping the solution reflection check because the rate limit is reached");
            return true;
        }
        CompletableFuture.runAsync(() -> chatPipelineExecutionService.executeSolutionReflection(session, settings, submission, fallbackEvent)).exceptionally(e -> {
            log.error("Error while checking for an applied solution in session {}", session.getId(), e);
            return null;
        });
        return true;
    }
}
