package de.tum.cit.aet.artemis.athena.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_SCHEDULING;
import static de.tum.cit.aet.artemis.core.config.StartupDelayConfig.ATHENA_SCHEDULE_DELAY_SEC;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledFuture;

import jakarta.annotation.PostConstruct;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.athena.config.AthenaEnabled;
import de.tum.cit.aet.artemis.athena.dto.AthenaExerciseDTO;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.service.ProfileService;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.course.repository.CourseAthenaConfigRepository;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseLifecycle;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseLifecycleService;

@Lazy
@Service
@Conditional(AthenaEnabled.class)
@Profile(PROFILE_SCHEDULING)
public class AthenaScheduleService {

    private static final Logger log = LoggerFactory.getLogger(AthenaScheduleService.class);

    private final ExerciseLifecycleService exerciseLifecycleService;

    private final ExerciseRepository exerciseRepository;

    private final ProfileService profileService;

    private final TaskScheduler taskScheduler;

    private final Map<Long, ScheduledFuture<?>> scheduledAthenaTasks = new HashMap<>();

    private final AthenaSubmissionSendingService athenaSubmissionSendingService;

    private final CourseAthenaConfigRepository courseAthenaConfigRepository;

    public AthenaScheduleService(ExerciseLifecycleService exerciseLifecycleService, ExerciseRepository exerciseRepository, ProfileService profileService,
            @Qualifier("taskScheduler") TaskScheduler taskScheduler, AthenaSubmissionSendingService athenaSubmissionSendingService,
            CourseAthenaConfigRepository courseAthenaConfigRepository) {
        this.exerciseLifecycleService = exerciseLifecycleService;
        this.exerciseRepository = exerciseRepository;
        this.profileService = profileService;
        this.taskScheduler = taskScheduler;
        this.athenaSubmissionSendingService = athenaSubmissionSendingService;
        this.courseAthenaConfigRepository = courseAthenaConfigRepository;
    }

    /**
     * Schedule tasks for exercises
     * EventListener cannot be used here, as the bean is lazy
     * <a href="https://docs.spring.io/spring-framework/reference/core/beans/context-introduction.html#context-functionality-events-annotation">Spring Docs</a>
     */
    @PostConstruct
    public void startup() {
        // schedule the task after the application has started to avoid delaying the start of the application
        taskScheduler.schedule(this::scheduleRunningExercisesOnStartup, Instant.now().plusSeconds(ATHENA_SCHEDULE_DELAY_SEC));
    }

    /**
     * Schedule Athena tasks for all exercises with future due dates on startup.
     */
    private void scheduleRunningExercisesOnStartup() {
        if (profileService.isDevActive()) {
            // only execute this on production server, i.e. when the prod profile is active
            // NOTE: if you want to test this locally, please comment it out, but do not commit the changes
            return;
        }
        final List<AthenaExerciseDTO> runningExercises = exerciseRepository.findAllFeedbackSuggestionsEnabledExercisesWithFutureDueDate();
        runningExercises.forEach(this::scheduleExerciseForAthenaIfRequired);
        log.info("Scheduled Athena for {} exercises with future due dates.", runningExercises.size());
    }

    /**
     * Schedule an Athena task for a exercise with its due date if automatic assessments are enabled and its due date is in the future.
     *
     * @param exercise exercise to schedule Athena for
     */
    public void scheduleExerciseForAthenaIfRequired(AthenaExerciseDTO exercise) {
        CourseAthenaConfigDTO athenaConfig = courseAthenaConfigRepository.findConfigForExerciseOfCourse(exercise.courseId());
        if (!Exercise.areFeedbackSuggestionsEnabled(exercise.type(), exercise.assessmentType(), athenaConfig)) {
            cancelScheduledAthena(exercise.id());
            return;
        }
        // ToDo Needs to be adapted for exam exercises (@Jan Philip Bernius)
        if (exercise.dueDate() == null || exercise.dueDate().compareTo(ZonedDateTime.now()) < 0) {
            return;
        }

        scheduleExerciseForAthena(exercise, athenaConfig);
    }

    private void scheduleExerciseForAthena(AthenaExerciseDTO exercise, CourseAthenaConfigDTO athenaConfig) {
        // check if already scheduled for exercise. if so, cancel.
        // no exercise should be scheduled for Athena more than once.
        cancelScheduledAthena(exercise.id());

        final ScheduledFuture<?> future = exerciseLifecycleService.scheduleTask(exercise.id(), exercise.title(), exercise.dueDate(), ExerciseLifecycle.DUE,
                athenaRunnableForExercise(exercise, athenaConfig));

        scheduledAthenaTasks.put(exercise.id(), future);
        log.debug("Scheduled Athena for Exercise '{}' (#{}) for {}.", exercise.title(), exercise.id(), exercise.dueDate());
    }

    @NonNull
    private Runnable athenaRunnableForExercise(AthenaExerciseDTO exercise, CourseAthenaConfigDTO athenaConfig) {
        // Handed to a scheduler, so this lambda is its own entry point on a pooled thread.
        return () -> SecurityUtils.runAsSystem(() -> athenaSubmissionSendingService.sendSubmissions(exercise, athenaConfig));
    }

    /**
     * Cancel possible schedules Athena tasks for a provided exercise.
     *
     * @param exerciseId id of the exercise for which a potential Athena task is canceled
     */
    public void cancelScheduledAthena(Long exerciseId) {
        final ScheduledFuture<?> future = scheduledAthenaTasks.get(exerciseId);
        if (future != null) {
            future.cancel(false);
            scheduledAthenaTasks.remove(exerciseId);
        }
    }

}
