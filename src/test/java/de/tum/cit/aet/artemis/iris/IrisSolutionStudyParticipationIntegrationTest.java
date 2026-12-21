package de.tum.cit.aet.artemis.iris;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;

/**
 * Students answer a questionnaire before they work on an exercise of the Iris solution study, so a tutor starts it for each of them.
 */
class IrisSolutionStudyParticipationIntegrationTest extends AbstractIrisChatSessionTest {

    private static final String TEST_PREFIX = "irissolutionstudyparticipation";

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepository;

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

    private boolean hasParticipation(String login) {
        return !studentParticipationRepository.findByExerciseIdAndStudentId(textExercise.getId(), userUtilService.getUserByLogin(TEST_PREFIX + login).getId()).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void studentCannotStartAStudyExercise() throws Exception {
        request.post("/api/exercise/exercises/" + textExercise.getId() + "/participations", null, HttpStatus.FORBIDDEN);
        request.post(startUrl(textExercise.getId(), "student2"), null, HttpStatus.FORBIDDEN);
        assertThat(hasParticipation("student2")).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void tutorStartsAStudyExerciseForAStudent() throws Exception {
        request.post(startUrl(textExercise.getId(), "student2"), null, HttpStatus.CREATED);
        assertThat(hasParticipation("student2")).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void tutorStartsOnlyStudyExercisesAndOnlyForStudents() throws Exception {
        request.post(startUrl(textExercise.getId(), "tutor1"), null, HttpStatus.BAD_REQUEST);
        request.post(startUrl(programmingExercise.getId(), "student2"), null, HttpStatus.BAD_REQUEST);
    }
}
