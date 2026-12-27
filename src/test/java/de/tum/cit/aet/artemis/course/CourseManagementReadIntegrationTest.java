package de.tum.cit.aet.artemis.course;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseExerciseDueDateDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForQuizSelectionDTO;
import de.tum.cit.aet.artemis.course.dto.CourseQuizExerciseReferenceDTO;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class CourseManagementReadIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "coursemanagementread";

    @Autowired
    private QuizExerciseUtilService quizExerciseUtilService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    private Course course;

    @BeforeEach
    void setup() {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 1, 1);
        course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void quizPickerGroupsQuizzesOnceAndChecksCourseRoles() throws Exception {
        var now = ZonedDateTime.now();
        var first = quizExerciseUtilService.createAndSaveSynchronizedQuiz(course, now, now.plusDays(1), 120);
        var second = quizExerciseUtilService.createAndSaveSynchronizedQuiz(course, now, now.plusDays(2), 120);
        first.setShortName("quiz1");
        exerciseRepository.save(first);
        second.setShortName(null);
        exerciseRepository.save(second);
        textExerciseUtilService.createIndividualTextExercise(course, now, now.plusDays(3), null);
        var other = quizExerciseUtilService.addCourseWithOneQuizExercise();
        var editor = userUtilService.getUserByLogin(TEST_PREFIX + "editor1");
        userUtilService.enrollUserInCourse(editor, course, CourseRole.INSTRUCTOR);
        userUtilService.enrollUserInCourse(editor, other, CourseRole.TEACHING_ASSISTANT);

        var rows = assertThatDb(() -> courseRepository.findQuizSelectionRowsForEditorOrInstructor(editor.getId())).hasBeenCalledTimes(1);
        assertThat(rows).hasSize(2);
        var courses = request.getList("/api/course/courses/courses-with-quiz", HttpStatus.OK, CourseForQuizSelectionDTO.class);
        assertThat(courses).singleElement().satisfies(dto -> {
            assertThat(dto.id()).isEqualTo(course.getId());
            assertThat(dto.title()).isEqualTo(course.getTitle());
            assertThat(dto.exercises()).containsExactlyInAnyOrder(new CourseQuizExerciseReferenceDTO(first.getId(), first.getTitle(), "quiz1"),
                    new CourseQuizExerciseReferenceDTO(second.getId(), second.getTitle(), null));
        });
        var all = assertThatDb(() -> courseRepository.findAllQuizSelectionRows()).hasBeenCalledTimes(1);
        assertThat(CourseForQuizSelectionDTO.fromRows(all)).extracting(CourseForQuizSelectionDTO::id).contains(course.getId(), other.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void dueDatePickerKeepsUncategorizedExercisesAndFiltersUnreleasedAndPastExercises() throws Exception {
        var now = ZonedDateTime.now();
        var categorized = textExerciseUtilService.createIndividualTextExercise(course, now.minusDays(1), now.plusDays(1), null);
        categorized.setCategories(new HashSet<>(Set.of("homework", "bonus")));
        exerciseRepository.save(categorized);
        var uncategorized = textExerciseUtilService.createIndividualTextExercise(course, null, now.plusDays(2), null);
        uncategorized.setCategories(new HashSet<>());
        exerciseRepository.save(uncategorized);
        textExerciseUtilService.createIndividualTextExercise(course, now.plusDays(1), now.plusDays(3), null);
        textExerciseUtilService.createIndividualTextExercise(course, now.minusDays(2), now.minusDays(1), null);
        textExerciseUtilService.createIndividualTextExercise(course, now.minusDays(1), null, null);

        var rows = assertThatDb(() -> exerciseRepository.findDueDateRowsByCourseId(course.getId(), now)).hasBeenCalledTimes(1);
        assertThat(rows).hasSize(3);
        var dates = request.getList("/api/course/courses/" + course.getId() + "/all-exercises-with-due-dates", HttpStatus.OK, CourseExerciseDueDateDTO.class);
        assertThat(dates).extracting(CourseExerciseDueDateDTO::id).containsExactlyInAnyOrder(categorized.getId(), uncategorized.getId());
        assertThat(dates).filteredOn(dto -> dto.id() == categorized.getId()).singleElement().satisfies(dto -> {
            assertThat(dto.type()).isEqualTo(ExerciseType.TEXT);
            assertThat(dto.categories()).containsExactlyInAnyOrder("homework", "bonus");
        });
        assertThat(CourseExerciseDueDateDTO.fromRows(rows)).filteredOn(dto -> dto.id() == uncategorized.getId()).singleElement()
                .satisfies(dto -> assertThat(dto.categories()).isEmpty());
    }
}
