package de.tum.cit.aet.artemis.athena.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.ZonedDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.TaskScheduler;

import de.tum.cit.aet.artemis.athena.dto.AthenaExerciseDTO;
import de.tum.cit.aet.artemis.core.service.ProfileService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.course.repository.CourseAthenaConfigRepository;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseLifecycle;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseTestRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseLifecycleService;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

/**
 * The scheduler decides on the Athena settings of the course. Neither caller hands them over, so it has to read them
 * before it decides.
 */
@ExtendWith(MockitoExtension.class)
class AthenaScheduleServiceTest {

    private static final long EXERCISE_ID = 42L;

    @Mock
    private ExerciseLifecycleService exerciseLifecycleService;

    @Mock
    private ExerciseTestRepository exerciseRepository;

    @Mock
    private ProfileService profileService;

    @Mock
    private TaskScheduler taskScheduler;

    @Mock
    private AthenaSubmissionSendingService athenaSubmissionSendingService;

    @Mock
    private CourseAthenaConfigRepository courseAthenaConfigRepository;

    @InjectMocks
    private AthenaScheduleService athenaScheduleService;

    /** An exercise the way both callers hand it over: without the Athena settings of its course. */
    private static AthenaExerciseDTO exerciseOfCourse() {
        Course course = new Course();
        course.setId(7L);
        Exercise exercise = new TextExercise();
        exercise.setId(EXERCISE_ID);
        exercise.setCourse(course);
        exercise.setDueDate(ZonedDateTime.now().plusDays(1));
        return AthenaExerciseDTO.of(exercise);
    }

    private void answerWithGradingFeedback(boolean enabled) {
        when(courseAthenaConfigRepository.findConfigForExerciseOfCourse(any())).thenReturn(new CourseAthenaConfigDTO(enabled, false, 0, 0));
    }

    @Test
    void shouldScheduleWhenTheCourseHasGradingFeedbackEnabled() {
        answerWithGradingFeedback(true);
        AthenaExerciseDTO exercise = exerciseOfCourse();

        athenaScheduleService.scheduleExerciseForAthenaIfRequired(exercise);

        verify(exerciseLifecycleService).scheduleTask(eq(EXERCISE_ID), eq(exercise.title()), eq(exercise.dueDate()), eq(ExerciseLifecycle.DUE), any(Runnable.class));
    }

    @Test
    void shouldNotScheduleWhenTheCourseHasGradingFeedbackDisabled() {
        answerWithGradingFeedback(false);

        athenaScheduleService.scheduleExerciseForAthenaIfRequired(exerciseOfCourse());

        verifyNoInteractions(exerciseLifecycleService);
    }
}
