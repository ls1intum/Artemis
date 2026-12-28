package de.tum.cit.aet.artemis.core.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.HashSet;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseDefaultConfigurationsRepository;
import de.tum.cit.aet.artemis.exercise.repository.PlagiarismDetectionConfigRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamAssignmentConfigRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class TestEntityStoreTest extends AbstractSpringIntegrationIndependentTest {

    @Autowired
    private TestEntityStore testEntityStore;

    @Autowired
    private CourseTestRepository courseRepository;

    @Autowired
    private TeamAssignmentConfigRepository teamAssignmentConfigRepository;

    @Autowired
    private PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository;

    @Autowired
    private ExerciseDefaultConfigurationsRepository exerciseDefaultConfigurationsRepository;

    @Test
    void newCourseHasAllSettingsOfTheServer() {
        Course course = testEntityStore.store(newCourse());

        assertThat(courseRepository.ensureDefaultConfigurations(course.getId())).as("number of settings that the server has to add").isZero();
    }

    @Test
    void newExerciseHasAllSettingsOfTheServer() {
        Course course = testEntityStore.store(newCourse());
        ProgrammingExercise exercise = testEntityStore.store(ProgrammingExerciseFactory.generateProgrammingExercise(null, null, course));

        assertThat(teamAssignmentConfigRepository.findByExerciseId(exercise.getId())).isPresent();
        assertThat(plagiarismDetectionConfigRepository.findByExerciseId(exercise.getId())).isPresent();
        assertThat(exerciseDefaultConfigurationsRepository.hasMetisExerciseConfig(exercise.getId())).isTrue();
    }

    private static Course newCourse() {
        return CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(1), new HashSet<>());
    }
}
