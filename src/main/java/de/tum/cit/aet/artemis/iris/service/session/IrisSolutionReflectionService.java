package de.tum.cit.aet.artemis.iris.service.session;

import static de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode.PROGRAMMING_EXERCISE_CHAT;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.service.UserAiPreferenceService;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;
import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionGroup;
import de.tum.cit.aet.artemis.iris.exception.IrisRateLimitExceededException;
import de.tum.cit.aet.artemis.iris.repository.IrisChatSessionRepository;
import de.tum.cit.aet.artemis.iris.service.IrisRateLimitService;
import de.tum.cit.aet.artemis.iris.service.pyris.event.NewResultEvent;
import de.tum.cit.aet.artemis.iris.service.settings.IrisSettingsService;
import de.tum.cit.aet.artemis.iris.service.solutionstudy.IrisSolutionStudyService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.SolutionStudyStatus;

/** Check for a matching push independently of the legacy build triggers. Failure must not interrupt result handling. */
@Lazy
@Service
@Conditional(IrisEnabled.class)
public class IrisSolutionReflectionService {

    private static final Logger log = LoggerFactory.getLogger(IrisSolutionReflectionService.class);

    private final UserAiPreferenceService userAiPreferenceService;

    private final IrisChatSessionRepository irisChatSessionRepository;

    private final IrisSettingsService irisSettingsService;

    private final IrisRateLimitService rateLimitService;

    private final IrisChatPipelineExecutionService chatPipelineExecutionService;

    private final IrisSolutionStudyService irisSolutionStudyService;

    public IrisSolutionReflectionService(UserAiPreferenceService userAiPreferenceService, IrisChatSessionRepository irisChatSessionRepository,
            IrisSettingsService irisSettingsService, IrisRateLimitService rateLimitService, IrisChatPipelineExecutionService chatPipelineExecutionService,
            IrisSolutionStudyService irisSolutionStudyService) {
        this.userAiPreferenceService = userAiPreferenceService;
        this.irisChatSessionRepository = irisChatSessionRepository;
        this.irisSettingsService = irisSettingsService;
        this.rateLimitService = rateLimitService;
        this.chatPipelineExecutionService = chatPipelineExecutionService;
        this.irisSolutionStudyService = irisSolutionStudyService;
    }

    /**
     * After a successful build of a student in the offer group, asks Iris whether the push applied the delivered solution.
     *
     * @param resultEvent the new result of a submission
     */
    @EventListener
    public void handleNewResultEvent(NewResultEvent resultEvent) {
        try {
            checkForAppliedSolution(resultEvent.getEventObject());
        }
        catch (IrisRateLimitExceededException e) {
            log.debug("Skipping the solution reflection check because the rate limit is reached");
        }
        catch (RuntimeException e) {
            log.error("Error while checking a new result for an applied solution", e);
        }
    }

    private void checkForAppliedSolution(Result result) {
        // Athena feedback copies or zeroes the score; only test results show what the push changed.
        if (result.getAssessmentType() != AssessmentType.AUTOMATIC || result.getScore() == null || !(result.getSubmission() instanceof ProgrammingSubmission submission)
                || submission.isBuildFailed()) {
            return;
        }
        if (!(submission.getParticipation() instanceof ProgrammingExerciseStudentParticipation participation)) {
            return;
        }
        var exercise = participation.getProgrammingExercise();
        if (exercise == null || exercise.getSolutionStudyStatus() != SolutionStudyStatus.ACTIVE) {
            return;
        }
        var user = participation.getStudent().orElse(null);
        if (user == null || !userAiPreferenceService.hasOptedIntoLlmUsage(user.getId())) {
            return;
        }
        var settings = irisSettingsService.getSettingsForCourse(exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow());
        if (!settings.enabled() || irisSolutionStudyService.groupOf(exercise.getId(), user.getId()) != IrisSolutionGroup.OFFER) {
            return;
        }
        // A newer chat without a solution must not hide a pending reflection in another chat of this exercise.
        var session = irisChatSessionRepository.findLatestByEntityIdAndChatModeAndUserIdWithMessages(exercise.getId(), PROGRAMMING_EXERCISE_CHAT, user.getId(), Pageable.unpaged())
                .stream().filter(chat -> IrisSolutionWorkflow.pendingSolutionId(chat).isPresent()).max(Comparator.comparing(IrisChatSession::getCreationDate)).orElse(null);
        if (session == null) {
            return;
        }
        rateLimitService.checkRateLimitElseThrow(session, user);
        CompletableFuture.runAsync(() -> chatPipelineExecutionService.execute(session, Optional.of(IrisSolutionWorkflow.SOLUTION_APPLIED_EVENT), Optional.of(settings),
                Optional.of(submission), Map.of(), List.of())).exceptionally(e -> {
                    log.error("Error while checking for an applied solution in session {}", session.getId(), e);
                    return null;
                });
    }

}
