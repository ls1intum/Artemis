package de.tum.cit.aet.artemis.iris;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.assessment.dto.UserNameAndLoginDTO;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.UserCourseRole;
import de.tum.cit.aet.artemis.core.test_repository.UserCourseRoleTestRepository;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.message.IrisTextMessageContent;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;
import de.tum.cit.aet.artemis.iris.repository.IrisChatSessionRepository;
import de.tum.cit.aet.artemis.iris.repository.IrisMessageRepository;
import de.tum.cit.aet.artemis.iris.service.IrisMessageService;
import de.tum.cit.aet.artemis.iris.util.IrisChatSessionFactory;
import de.tum.cit.aet.artemis.text.repository.TextExerciseRepository;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

/**
 * Students answer a questionnaire before they work on an exercise of the Iris solution study, so a tutor starts it for each of them.
 */
class IrisSolutionStudyParticipationIntegrationTest extends AbstractIrisChatSessionTest {

    private static final String TEST_PREFIX = "irissolutionstudyparticipation";

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepository;

    @Autowired
    private UserCourseRoleTestRepository userCourseRoleRepository;

    @Autowired
    private IrisChatSessionRepository irisChatSessionRepository;

    @Autowired
    private IrisMessageRepository irisMessageRepository;

    @Autowired
    private IrisMessageService irisMessageService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private TextExerciseRepository textExerciseRepository;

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

    private String studyUrl(long exerciseId) {
        return "/api/iris/exercises/" + exerciseId + "/solution-study";
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void instructorAddsOnlyAnIndividualExercise() throws Exception {
        request.put(studyUrl(programmingExercise.getId()), null, HttpStatus.OK);
        assertThat(irisSolutionStudyService.isStudyExercise(programmingExercise.getId())).isTrue();

        var teamExercise = textExerciseUtilService.createIndividualTextExercise(course, ZonedDateTime.now(), ZonedDateTime.now().plusDays(1), ZonedDateTime.now().plusDays(2));
        teamExercise.setMode(ExerciseMode.TEAM);
        textExerciseRepository.save(teamExercise);
        request.put(studyUrl(teamExercise.getId()), null, HttpStatus.BAD_REQUEST);
        assertThat(irisSolutionStudyService.isStudyExercise(teamExercise.getId())).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void tutorCannotAddExportOrEndTheStudy() throws Exception {
        request.put(studyUrl(programmingExercise.getId()), null, HttpStatus.FORBIDDEN);
        request.get(studyUrl(textExercise.getId()) + "/export", HttpStatus.FORBIDDEN, byte[].class);
        request.delete(studyUrl(textExercise.getId()), HttpStatus.FORBIDDEN);
        assertThat(irisSolutionStudyService.isStudyExercise(textExercise.getId())).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void studentSeesWhetherTheExerciseIsPartOfTheStudy() throws Exception {
        assertThat(request.get(studyUrl(textExercise.getId()), HttpStatus.OK, Boolean.class)).isTrue();
        assertThat(request.get(studyUrl(programmingExercise.getId()), HttpStatus.OK, Boolean.class)).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void theTutorsStartAssignsTheGroupAndTheEndExportsAndRemovesTheStudy() throws Exception {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        var session = irisChatSessionRepository.save(IrisChatSessionFactory.createTextExerciseChatSessionForUser(textExercise, student));
        saveMessage(session, "Before the start");
        assertThat(irisSolutionStudyService.groupOf(textExercise.getId(), student.getId())).isNull();

        request.post(startUrl(textExercise.getId(), "student2"), null, HttpStatus.CREATED);
        var group = irisSolutionStudyService.groupOf(textExercise.getId(), student.getId());
        assertThat(group).isNotNull();
        saveMessage(session, "After the start");

        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        var files = unzip(request.get(studyUrl(textExercise.getId()) + "/export", HttpStatus.OK, byte[].class));
        assertThat(files.get("groups.csv").lines()).hasSize(2).first().isEqualTo("participant,group,assigned_at");
        assertThat(files.get("groups.csv").lines().toList().getLast()).startsWith("1," + group + ",");
        assertThat(files.get("chats.json")).contains("\"participant\" : 1", "After the start").doesNotContain("Before the start", student.getLogin());

        request.delete(studyUrl(textExercise.getId()), HttpStatus.NO_CONTENT);
        assertThat(irisSolutionStudyService.isStudyExercise(textExercise.getId())).isFalse();
        assertThat(irisSolutionStudyService.groupOf(textExercise.getId(), student.getId())).isNull();
        assertThat(irisMessageRepository.findAllBySessionIdOrderBySentAtAscIdAsc(session.getId())).hasSize(2);
    }

    private void saveMessage(IrisChatSession session, String text) {
        var message = new IrisMessage();
        message.addContent(new IrisTextMessageContent(text));
        irisMessageService.saveMessage(message, session, IrisMessageSender.USER);
    }

    private static Map<String, String> unzip(byte[] zip) throws IOException {
        var files = new HashMap<String, String>();
        try (var input = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (var entry = input.getNextEntry(); entry != null; entry = input.getNextEntry()) {
                files.put(entry.getName(), new String(input.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return files;
    }
}
