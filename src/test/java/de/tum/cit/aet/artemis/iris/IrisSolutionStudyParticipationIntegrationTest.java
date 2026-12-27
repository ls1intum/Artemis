package de.tum.cit.aet.artemis.iris;

import static de.tum.cit.aet.artemis.iris.util.IrisMessageContentFactory.solutionOfferMessage;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.dto.UserNameRefDTO;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.UserCourseRole;
import de.tum.cit.aet.artemis.core.test_repository.UserCourseRoleTestRepository;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.iris.domain.message.IrisJsonMessageContent;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOffer;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOutcome;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionRequestStatus;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionResponseVia;
import de.tum.cit.aet.artemis.iris.domain.message.IrisTextMessageContent;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferResponseDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionRequestDTO;
import de.tum.cit.aet.artemis.iris.repository.IrisChatSessionRepository;
import de.tum.cit.aet.artemis.iris.repository.IrisMessageRepository;
import de.tum.cit.aet.artemis.iris.repository.IrisSessionRepository;
import de.tum.cit.aet.artemis.iris.service.IrisMessageService;
import de.tum.cit.aet.artemis.iris.util.IrisChatSessionFactory;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.SolutionStudyStatus;
import de.tum.cit.aet.artemis.programming.util.RepositoryExportTestUtil;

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
    private IrisSessionRepository irisSessionRepository;

    @Autowired
    private IrisMessageService irisMessageService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Override
    protected String getTestPrefix() {
        return TEST_PREFIX;
    }

    @BeforeEach
    void addProgrammingExerciseToStudy() throws Exception {
        programmingExercise = programmingExerciseUtilService.addProgrammingExerciseToCourse(course, false, ProgrammingLanguage.JAVA, "Study", "Study",
                ZonedDateTime.now().plusDays(2));
        programmingExercise.setReleaseDate(ZonedDateTime.now().minusDays(1));
        programmingExercise.setStartDate(ZonedDateTime.now().minusDays(1));
        programmingExercise.setDueDate(ZonedDateTime.now().plusDays(1));
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, programmingExercise);
        addToSolutionStudy(programmingExercise);
    }

    @AfterEach
    void cleanUpRepositories() {
        RepositoryExportTestUtil.cleanupTrackedRepositories();
    }

    private String startUrl(long exerciseId, String login) {
        return "/api/exercise/exercises/" + exerciseId + "/students/" + userUtilService.getUserByLogin(TEST_PREFIX + login).getId() + "/participations";
    }

    private String unstartedUrl(long exerciseId) {
        return "/api/exercise/exercises/" + exerciseId + "/students-without-participation";
    }

    private boolean hasParticipation(String login) {
        return !studentParticipationRepository.findByExerciseIdAndStudentId(programmingExercise.getId(), userUtilService.getUserByLogin(TEST_PREFIX + login).getId()).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void studentCannotStartAStudyExercise() throws Exception {
        request.post("/api/exercise/exercises/" + programmingExercise.getId() + "/participations", null, HttpStatus.FORBIDDEN);
        request.post("/api/exercise/exercises/" + programmingExercise.getId() + "/participations/practice", null, HttpStatus.FORBIDDEN);
        request.post(startUrl(programmingExercise.getId(), "student2"), null, HttpStatus.FORBIDDEN);
        request.getList(unstartedUrl(programmingExercise.getId()), HttpStatus.FORBIDDEN, UserNameRefDTO.class);
        assertThat(hasParticipation("student2")).isFalse();
    }

    @Test
    void tutorOfAnotherCourseCannotStartOrListTheStudents() throws Exception {
        userUtilService.addTeachingAssistantToCourse(TEST_PREFIX + "othertutor", courseUtilService.createCourse());
        userUtilService.changeUser(TEST_PREFIX + "othertutor");
        request.post("/api/exercise/exercises/" + programmingExercise.getId() + "/participations/practice", null, HttpStatus.FORBIDDEN);
        request.post(startUrl(programmingExercise.getId(), "student2"), null, HttpStatus.FORBIDDEN);
        request.getList(unstartedUrl(programmingExercise.getId()), HttpStatus.FORBIDDEN, UserNameRefDTO.class);
        assertThat(hasParticipation("student2")).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void tutorCannotStartTheExerciseForAStudentOfAnotherCourse() throws Exception {
        userUtilService.addStudentToCourse(TEST_PREFIX + "otherstudent", courseUtilService.createCourse());
        request.post(startUrl(programmingExercise.getId(), "otherstudent"), null, HttpStatus.BAD_REQUEST);
        assertThat(hasParticipation("otherstudent")).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void tutorStartsAStudyExerciseForAStudentFromTheUnstartedOnes() throws Exception {
        // A tutor who is also enrolled as a student cannot be started by another tutor, so the list leaves them out
        userCourseRoleRepository.save(new UserCourseRole(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"), course, CourseRole.STUDENT));
        // A student without a name is listed by the login, so the tutor can still identify and start them
        var unnamed = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        unnamed.setFirstName(null);
        unnamed.setLastName(null);
        userTestRepository.save(unnamed);
        assertThat(request.getList(unstartedUrl(programmingExercise.getId()), HttpStatus.OK, UserNameRefDTO.class))
                .contains(new UserNameRefDTO(unnamed.getId(), unnamed.getLogin())).extracting(UserNameRefDTO::id)
                .doesNotContain(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1").getId());

        request.postWithoutResponseBody(startUrl(programmingExercise.getId(), "student2"), null, HttpStatus.NO_CONTENT);

        assertThat(hasParticipation("student2")).isTrue();
        assertThat(request.getList(unstartedUrl(programmingExercise.getId()), HttpStatus.OK, UserNameRefDTO.class)).extracting(UserNameRefDTO::id)
                .doesNotContain(userUtilService.getUserByLogin(TEST_PREFIX + "student2").getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void tutorStartsOnlyStudyExercisesAndOnlyForStudents() throws Exception {
        request.post(startUrl(programmingExercise.getId(), "tutor1"), null, HttpStatus.BAD_REQUEST);
        request.post(startUrl(textExercise.getId(), "student2"), null, HttpStatus.BAD_REQUEST);
        request.getList(unstartedUrl(textExercise.getId()), HttpStatus.BAD_REQUEST, UserNameRefDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void retryCompletesAnExistingParticipationWithoutAGroup() throws Exception {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, student.getLogin());
        assertThat(request.getList(unstartedUrl(programmingExercise.getId()), HttpStatus.OK, UserNameRefDTO.class)).extracting(UserNameRefDTO::id).contains(student.getId());
        request.postWithoutResponseBody(startUrl(programmingExercise.getId(), "student1"), null, HttpStatus.NO_CONTENT);
        assertThat(irisSolutionStudyService.groupOf(programmingExercise.getId(), student.getId())).isNotNull();
        assertThat(studentParticipationRepository.findByExerciseIdAndStudentId(programmingExercise.getId(), student.getId())).hasSize(1);
        assertThat(request.getList(unstartedUrl(programmingExercise.getId()), HttpStatus.OK, UserNameRefDTO.class)).extracting(UserNameRefDTO::id).doesNotContain(student.getId());
    }

    private String studyUrl(long exerciseId) {
        return "/api/iris/exercises/" + exerciseId + "/solution-study";
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void tutorCannotEndExportOrDeleteTheStudy() throws Exception {
        request.get(studyUrl(programmingExercise.getId()), HttpStatus.FORBIDDEN, Boolean.class);
        request.post(studyUrl(programmingExercise.getId()) + "/end", null, HttpStatus.FORBIDDEN);
        request.post(studyUrl(programmingExercise.getId()) + "/export?until=" + Instant.now(), null, HttpStatus.FORBIDDEN);
        request.delete(studyUrl(programmingExercise.getId()), HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void theTutorsStartAssignsTheGroupAndTheInstructorEndsExportsAndDeletesTheStudy() throws Exception {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        // A name that a spreadsheet would run as a formula is exported as text
        student.setFirstName("=1+1");
        student = userTestRepository.save(student);
        var session = irisChatSessionRepository.save(new IrisChatSession(programmingExercise, student, IrisChatMode.PROGRAMMING_EXERCISE_CHAT));
        saveMessage(session, "Before the start");
        assertThat(irisSolutionStudyService.groupOf(programmingExercise.getId(), student.getId())).isNull();

        request.postWithoutResponseBody(startUrl(programmingExercise.getId(), "student2"), null, HttpStatus.NO_CONTENT);
        var group = irisSolutionStudyService.groupOf(programmingExercise.getId(), student.getId());
        assertThat(group).isNotNull();
        saveMessage(session, "After the start");
        var pending = irisMessageService.saveMessage(solutionOfferMessage(programmingExercise.getId()), session, IrisMessageSender.LLM);

        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        request.delete(studyUrl(programmingExercise.getId()), HttpStatus.BAD_REQUEST);
        request.postWithoutResponseBody(studyUrl(programmingExercise.getId()) + "/end", null, HttpStatus.NO_CONTENT);
        // After the end, Iris tutors as usual and nobody can be started for the study, but the groups stay for the export.
        assertThat(programmingExerciseRepository.findByIdElseThrow(programmingExercise.getId()).getSolutionStudyStatus()).isEqualTo(SolutionStudyStatus.ENDED);
        assertThat(irisSolutionStudyService.groupOf(programmingExercise.getId(), student.getId())).isNull();
        assertThat(IrisSolutionOffer.read(irisMessageRepository.findByIdElseThrow(pending.getId())).orElseThrow().response().via()).isEqualTo(IrisSolutionResponseVia.STUDY_END);
        assertThat(request.get(studyUrl(programmingExercise.getId()), HttpStatus.OK, Boolean.class)).isTrue();
        request.post(startUrl(programmingExercise.getId(), "student3"), null, HttpStatus.BAD_REQUEST);

        var files = unzip(
                request.postWithoutResponseBody(studyUrl(programmingExercise.getId()) + "/export?until=" + Instant.now(), null, HttpStatus.OK, null).getContentAsByteArray());
        assertThat(files.get("groups.csv").lines()).hasSize(2).first().isEqualTo("login,name,group,assigned_at");
        assertThat(files.get("groups.csv").lines().toList().getLast()).startsWith(student.getLogin() + ",\"'" + student.getName() + "\"," + group + ",");
        assertThat(files.get("chats.json")).contains("\"login\" : \"" + student.getLogin() + "\"", "After the start").doesNotContain("Before the start");

        // The export can be repeated until the data is deleted; the chats stay.
        request.postWithoutResponseBody(studyUrl(programmingExercise.getId()) + "/export?until=" + Instant.now(), null, HttpStatus.OK, null);
        request.delete(studyUrl(programmingExercise.getId()), HttpStatus.NO_CONTENT);
        assertThat(request.get(studyUrl(programmingExercise.getId()), HttpStatus.OK, Boolean.class)).isFalse();
        request.post(studyUrl(programmingExercise.getId()) + "/export?until=" + Instant.now(), null, HttpStatus.BAD_REQUEST);
        assertThat(irisMessageRepository.findAllBySessionIdOrderBySentAtAscIdAsc(session.getId())).hasSize(3);
        // The exercise stays marked as a former study exercise, and the end cannot be repeated.
        assertThat(programmingExerciseRepository.findByIdElseThrow(programmingExercise.getId()).getSolutionStudyStatus()).isEqualTo(SolutionStudyStatus.ENDED);
        request.post(studyUrl(programmingExercise.getId()) + "/end", null, HttpStatus.BAD_REQUEST);

        // After the end, a student who was not started for the study starts the exercise like any other.
        userUtilService.changeUser(TEST_PREFIX + "student3");
        request.post("/api/exercise/exercises/" + programmingExercise.getId() + "/participations", null, HttpStatus.CREATED);
        assertThat(hasParticipation("student3")).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void exportFollowsTheExerciseAcrossSessionsAndSwitchesIncludingSwitchesAfterTheCutoff() throws Exception {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        request.postWithoutResponseBody(startUrl(programmingExercise.getId(), "student2"), null, HttpStatus.NO_CONTENT);
        var first = irisChatSessionRepository.save(new IrisChatSession(programmingExercise, student, IrisChatMode.PROGRAMMING_EXERCISE_CHAT));
        var firstQuestion = saveMessage(first, "First study question");
        irisSessionRepository.switchContextAndAppendMarker(first.getId(), IrisChatMode.COURSE_CHAT, course.getId(), course.getId(), course.getTitle());
        // The answer to the study question arrives after the switch: it belongs to the course chat now, but its classification still counts
        var delayed = new IrisMessage();
        delayed.addContent(new IrisTextMessageContent("Delayed study answer"), IrisJsonMessageContent.of(new IrisSolutionRequestDTO(IrisSolutionRequestDTO.TYPE,
                IrisChatMode.PROGRAMMING_EXERCISE_CHAT, programmingExercise.getId(), IrisSolutionRequestStatus.DETECTED, firstQuestion.getId())));
        irisMessageService.saveMessage(delayed, first, IrisMessageSender.LLM);
        saveMessage(irisChatSessionRepository.findByIdElseThrow(first.getId()), "Private course chat");

        var second = irisChatSessionRepository.save(IrisChatSessionFactory.createTextExerciseChatSessionForUser(textExercise, student));
        saveMessage(second, "Other exercise");
        irisSessionRepository.switchContextAndAppendMarker(second.getId(), IrisChatMode.PROGRAMMING_EXERCISE_CHAT, programmingExercise.getId(), course.getId(),
                programmingExercise.getTitle());
        second = irisChatSessionRepository.findByIdElseThrow(second.getId());
        var question = saveMessage(second, "Second study question");
        var summary = new IrisMessage();
        summary.addContent(new IrisTextMessageContent("Internal summary"));
        irisMessageService.saveMessage(summary, second, IrisMessageSender.SUMMARY);
        var answer = new IrisMessage();
        answer.addContent(new IrisTextMessageContent("Study answer"), IrisJsonMessageContent.of(new IrisSolutionRequestDTO(IrisSolutionRequestDTO.TYPE,
                IrisChatMode.PROGRAMMING_EXERCISE_CHAT, programmingExercise.getId(), IrisSolutionRequestStatus.FAILED, question.getId())));
        var saved = irisMessageService.saveMessage(answer, second, IrisMessageSender.LLM);
        var until = irisMessageRepository.findByIdElseThrow(saved.getId()).getSentAt().toInstant();
        var later = saveMessage(second, "After cutoff");
        later.setSentAt(ZonedDateTime.now().plusMinutes(1));
        irisMessageRepository.save(later);
        irisSessionRepository.switchContextAndAppendMarker(second.getId(), IrisChatMode.LECTURE_CHAT, lecture.getId(), course.getId(), lecture.getTitle());

        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        var files = unzip(request.postWithoutResponseBody(studyUrl(programmingExercise.getId()) + "/export?until=" + until, null, HttpStatus.OK, null).getContentAsByteArray());
        assertThat(files).containsOnlyKeys("groups.csv", "chats.json");
        assertThat(files.get("chats.json")).contains("\"classification\" : \"FAILED\"", "\"classification\" : \"DETECTED\"");
        var chats = files.get("chats.json");
        assertThat(chats).contains("First study question", "Second study question", "Study answer").doesNotContain("Private course chat", "Delayed study answer", "Other exercise",
                "Internal summary", "CTXSWAP", "solution-request", "After cutoff");
        // Only the two student questions carry a classification, and only the Iris answer says whether it contains the solution.
        assertThat(chats.split("\"classification\"", -1)).hasSize(3);
        assertThat(chats).containsOnlyOnce("\"containsSolution\" : false");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void exportLinksTheClickToTheSolutionAndOmitsLaterDecisions() throws Exception {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        request.postWithoutResponseBody(startUrl(programmingExercise.getId(), "student2"), null, HttpStatus.NO_CONTENT);
        var session = irisChatSessionRepository.save(new IrisChatSession(programmingExercise, student, IrisChatMode.PROGRAMMING_EXERCISE_CHAT));
        var offer = irisMessageService.saveMessage(solutionOfferMessage(programmingExercise.getId()), session, IrisMessageSender.LLM);
        var solution = new IrisMessage();
        solution.addContent(new IrisTextMessageContent("Delivered solution"));
        var delivery = irisMessageService.saveMessage(solution, session, IrisMessageSender.LLM);
        IrisSolutionOffer.locate(offer).orElseThrow()
                .respond(new IrisSolutionOfferResponseDTO(IrisSolutionResponseVia.CLICK, IrisSolutionOutcome.SHOW_SOLUTION, offer.getSentAt(), null, delivery.getId()));
        irisMessageRepository.save(offer);
        var later = irisMessageService.saveMessage(solutionOfferMessage(programmingExercise.getId()), session, IrisMessageSender.LLM);
        IrisSolutionOffer.locate(later).orElseThrow()
                .respond(new IrisSolutionOfferResponseDTO(IrisSolutionResponseVia.TEXT, IrisSolutionOutcome.TRY_MYSELF, ZonedDateTime.now().plusMinutes(1), null, null));
        irisMessageRepository.save(later);

        var chats = unzip(irisSolutionStudyService.export(course.getId(), programmingExercise.getId(), Instant.now())).get("chats.json");
        assertThat(chats).contains("\"via\" : \"CLICK\"", "\"outcome\" : \"SHOW_SOLUTION\"", "\"answerMessageId\" : " + delivery.getId(), "Delivered solution")
                .containsOnlyOnce("\"containsSolution\" : true").doesNotContain("\"via\" : \"TEXT\"");
    }

    private IrisMessage saveMessage(IrisChatSession session, String text) {
        var message = new IrisMessage();
        message.addContent(new IrisTextMessageContent(text));
        return irisMessageService.saveMessage(message, session, IrisMessageSender.USER);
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
