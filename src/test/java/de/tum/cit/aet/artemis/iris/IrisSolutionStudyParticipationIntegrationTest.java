package de.tum.cit.aet.artemis.iris;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.assessment.dto.UserNameAndLoginDTO;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.UserCourseRole;
import de.tum.cit.aet.artemis.core.test_repository.UserCourseRoleTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;

/**
 * Students answer a questionnaire before they work on an exercise of the Iris solution study, so a tutor starts it for each of them.
 */
class IrisSolutionStudyParticipationIntegrationTest extends AbstractIrisChatSessionTest {

    private static final String TEST_PREFIX = "irissolutionstudyparticipation";

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepository;

    @Autowired
    private UserCourseRoleTestRepository userCourseRoleRepository;

    @Override
    protected String getTestPrefix() {
        return TEST_PREFIX;
    }

    @BeforeEach
    void addTextExerciseToStudy() {
        addToSolutionStudy(textExercise);
    }

    private String startUrl(long exerciseId, String login) {
        return "/api/exercise/exercises/" + exerciseId + "/students/" + TEST_PREFIX + login + "/participations";
    }

    private String unstartedUrl(long exerciseId) {
        return "/api/exercise/exercises/" + exerciseId + "/students-without-participation";
    }

    private boolean hasParticipation(String login) {
        return !studentParticipationRepository.findByExerciseIdAndStudentId(textExercise.getId(), userUtilService.getUserByLogin(TEST_PREFIX + login).getId()).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void studentCannotStartAStudyExercise() throws Exception {
        request.post("/api/exercise/exercises/" + textExercise.getId() + "/participations", null, HttpStatus.FORBIDDEN);
        request.post(startUrl(textExercise.getId(), "student2"), null, HttpStatus.FORBIDDEN);
        request.getList(unstartedUrl(textExercise.getId()), HttpStatus.FORBIDDEN, UserNameAndLoginDTO.class);
        assertThat(hasParticipation("student2")).isFalse();
    }

    @Test
    void tutorOfAnotherCourseCannotStartOrListTheStudents() throws Exception {
        userUtilService.addTeachingAssistantToCourse(TEST_PREFIX + "othertutor", courseUtilService.createCourse());
        userUtilService.changeUser(TEST_PREFIX + "othertutor");
        request.post(startUrl(textExercise.getId(), "student2"), null, HttpStatus.FORBIDDEN);
        request.getList(unstartedUrl(textExercise.getId()), HttpStatus.FORBIDDEN, UserNameAndLoginDTO.class);
        assertThat(hasParticipation("student2")).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void tutorCannotStartTheExerciseForAStudentOfAnotherCourse() throws Exception {
        userUtilService.addStudentToCourse(TEST_PREFIX + "otherstudent", courseUtilService.createCourse());
        request.post(startUrl(textExercise.getId(), "otherstudent"), null, HttpStatus.BAD_REQUEST);
        assertThat(hasParticipation("otherstudent")).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void tutorStartsAStudyExerciseForAStudentFromTheUnstartedOnes() throws Exception {
        // A tutor who is also enrolled as a student cannot be started by another tutor, so the list leaves them out
        userCourseRoleRepository.save(new UserCourseRole(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"), course, CourseRole.STUDENT));
        assertThat(request.getList(unstartedUrl(textExercise.getId()), HttpStatus.OK, UserNameAndLoginDTO.class)).extracting(UserNameAndLoginDTO::login)
                .contains(TEST_PREFIX + "student2").doesNotContain(TEST_PREFIX + "tutor1");

        request.post(startUrl(textExercise.getId(), "student2"), null, HttpStatus.CREATED);

        assertThat(hasParticipation("student2")).isTrue();
        assertThat(request.getList(unstartedUrl(textExercise.getId()), HttpStatus.OK, UserNameAndLoginDTO.class)).extracting(UserNameAndLoginDTO::login)
                .doesNotContain(TEST_PREFIX + "student2");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void tutorStartsOnlyStudyExercisesAndOnlyForStudents() throws Exception {
        request.post(startUrl(textExercise.getId(), "tutor1"), null, HttpStatus.BAD_REQUEST);
        request.post(startUrl(programmingExercise.getId(), "student2"), null, HttpStatus.BAD_REQUEST);
        request.getList(unstartedUrl(programmingExercise.getId()), HttpStatus.BAD_REQUEST, UserNameAndLoginDTO.class);
    }
}
