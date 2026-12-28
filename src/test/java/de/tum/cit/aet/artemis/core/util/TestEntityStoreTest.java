package de.tum.cit.aet.artemis.core.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.HashSet;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseAthenaConfig;
import de.tum.cit.aet.artemis.course.repository.CourseAthenaConfigRepository;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseDefaultConfigurationsRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class TestEntityStoreTest extends AbstractSpringIntegrationIndependentTest {

    @Autowired
    private TestEntityStore testEntityStore;

    @Autowired
    private CourseTestRepository courseRepository;

    @Autowired
    private CourseAthenaConfigRepository courseAthenaConfigRepository;

    @Autowired
    private ExerciseDefaultConfigurationsRepository exerciseDefaultConfigurationsRepository;

    @Test
    void newCourseHasAllSettingsOfTheServer() {
        Course course = testEntityStore.store(newCourse());

        assertThat(courseRepository.ensureDefaultConfigurations(course.getId())).as("number of settings that the server has to add").isZero();
    }

    @Test
    void newCourseKeepsTheRequestedSettings() {
        Course course = newCourse();
        CourseAthenaConfig requested = new CourseAthenaConfig();
        requested.setGradingFeedbackEnabled(true);
        course.setAthenaConfig(requested);

        long courseId = testEntityStore.store(course).getId();

        assertThat(courseAthenaConfigRepository.findByCourseId(courseId)).get().extracting(CourseAthenaConfig::isGradingFeedbackEnabled).isEqualTo(true);
    }

    @Test
    void newExerciseHasAllSettingsOfTheServer() {
        Course course = testEntityStore.store(newCourse());
        ProgrammingExercise exercise = testEntityStore.store(ProgrammingExerciseFactory.generateProgrammingExercise(null, null, course));

        assertThat(exercise.getStoredTeamAssignmentConfig()).isNotNull();
        assertThat(exercise.getPlagiarismDetectionConfig()).isNotNull();
        assertThat(exerciseDefaultConfigurationsRepository.hasMetisExerciseConfig(exercise.getId())).isTrue();
    }

    private static Course newCourse() {
        return CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(1), new HashSet<>());
    }
}
