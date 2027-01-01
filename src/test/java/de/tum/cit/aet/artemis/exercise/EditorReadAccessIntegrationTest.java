package de.tum.cit.aet.artemis.exercise;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;

import tools.jackson.databind.JsonNode;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentNote;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.GradingInstruction;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.repository.GradingCriterionRepository;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.StudentExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamFactory;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.team.TeamUtilService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.exercise.util.ExerciseFactory;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.util.FileUploadExerciseFactory;
import de.tum.cit.aet.artemis.modeling.domain.DiagramType;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.util.ModelingExerciseFactory;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.util.TextExerciseFactory;

/**
 * Records which results, assessors, notes, solutions and participants the editors and result pages of text, modeling and file upload exercises show to whom. All of them decide
 * this on projections, so a missing column would show up here as a changed line.
 */
class EditorReadAccessIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "editorread";

    private static final List<String> VIEWERS = List.of("student1", "student2", "tutor1", "instructor1");

    private static final String REFUSED = "refused";

    enum Scenario {

        ASSESSMENT_RUNNING, ASSESSED, DRAFT, TEAM, EXAM_NOT_STARTED, EXAM_RUNNING, EXAM_OVER, EXAM_PUBLISHED, EXAM_SUMMARY_WITHHELD, PRACTICE_HANDED_IN, TEST_RUN;

        boolean isExam() {
            return ordinal() >= EXAM_NOT_STARTED.ordinal();
        }
    }

    @Autowired
    private GradingCriterionRepository gradingCriterionRepository;

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepository;

    @Autowired
    private SubmissionTestRepository submissionRepository;

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private StudentExamTestRepository studentExamRepository;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private TeamUtilService teamUtilService;

    private ZonedDateTime base;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 3, 2, 1, 1);
        base = ZonedDateTime.now().truncatedTo(ChronoUnit.SECONDS);
    }

    /**
     * Every line names an endpoint, the users it answers and what they get. All other users get the status 403. {@code A} is a result from Athena and {@code M} one of a tutor
     * with its correction round, followed by its assessor, internal note and the private part of its grading instruction. The participant, the example solution and the private
     * grading instructions of the exercise are listed if they are part of the response.
     */
    private static Stream<Arguments> expectedAccess() {
        return Stream.of(arguments(Scenario.ASSESSMENT_RUNNING, """
                text-editor | student1 | A A participant
                text-editor/for-staff | tutor1 | A A+details M1+assessor+details
                text-editor/for-staff | instructor1 | A A+details M1+assessor+details participant
                latest-modeling-submission | student1 | A participant
                latest-modeling-submission/for-staff | tutor1 | A+details
                latest-modeling-submission/for-staff | instructor1 | A+details participant
                submissions-with-results | student1 | A A participant
                submissions-with-results/for-staff | tutor1 | A M1 M0 A solution instructions
                submissions-with-results/for-staff | instructor1 | A M1 M0 A participant solution instructions
                file-upload-editor | student1 | no results participant
                file-upload-editor/for-staff | tutor1 | no results
                file-upload-editor/for-staff | instructor1 | no results participant
                """), arguments(Scenario.ASSESSED, """
                text-editor | student1 | A A M1 participant solution
                text-editor/for-staff | tutor1 | A A+details M1+assessor+details solution
                text-editor/for-staff | instructor1 | A A+details M1+assessor+details participant solution
                latest-modeling-submission | student1 | A M0 M1 participant solution
                latest-modeling-submission/for-staff | tutor1 | A+details M0+assessor+details M1+assessor+details solution
                latest-modeling-submission/for-staff | instructor1 | A+details M0+assessor+details M1+assessor+details participant solution
                submissions-with-results | student1 | A M1 M0 A participant solution
                submissions-with-results/for-staff | tutor1 | A M1 M0 A solution instructions
                submissions-with-results/for-staff | instructor1 | A M1 M0 A participant solution instructions
                modeling-submissions/result | student1 | M1
                modeling-submissions/result/for-instructor | instructor1 | M1+assessor+note+details
                file-upload-editor | student1 | A M0 M1 participant solution
                file-upload-editor/for-staff | tutor1 | A+details M0+details M1+assessor+details solution
                file-upload-editor/for-staff | instructor1 | A+details M0+details M1+assessor+details participant solution
                file-upload-submissions/result | student1 | M1 participant
                file-upload-submissions/result/for-instructor | instructor1 | M1+assessor+note+details participant
                """), arguments(Scenario.DRAFT, """
                text-editor | student1 | A A M0 participant
                text-editor/for-staff | tutor1 | A A+details M1+assessor+details
                text-editor/for-staff | instructor1 | A A+details M1+assessor+details participant
                latest-modeling-submission | student1 | A M0 participant
                latest-modeling-submission/for-staff | tutor1 | A+details M0+assessor+details
                latest-modeling-submission/for-staff | instructor1 | A+details M0+assessor+details participant
                submissions-with-results | student1 | A M0 A participant
                submissions-with-results/for-staff | tutor1 | A M0 A M1 solution instructions
                submissions-with-results/for-staff | instructor1 | A M0 A M1 participant solution instructions
                file-upload-editor | student1 | no results participant
                file-upload-editor/for-staff | tutor1 | no results
                file-upload-editor/for-staff | instructor1 | no results participant
                """), arguments(Scenario.TEAM, """
                text-editor | student1, student2 | A A M1 participant
                text-editor/for-staff | tutor1 | A A+details M1+assessor+details
                text-editor/for-staff | instructor1 | A A+details M1+assessor+details participant
                latest-modeling-submission | student1, student2 | A M0 M1 participant
                latest-modeling-submission/for-staff | tutor1 | A+details M0+assessor+details M1+assessor+details
                latest-modeling-submission/for-staff | instructor1 | A+details M0+assessor+details M1+assessor+details participant
                submissions-with-results | student1, student2 | A M1 M0 A participant
                submissions-with-results/for-staff | tutor1 | A M1 M0 A solution instructions
                submissions-with-results/for-staff | instructor1 | A M1 M0 A participant solution instructions
                modeling-submissions/result | student1, student2 | M1
                modeling-submissions/result/for-instructor | instructor1 | M1+assessor+note+details
                file-upload-editor | student1, student2 | A M0 M1 participant
                file-upload-editor/for-staff | tutor1 | A+details M0+details M1+assessor+details
                file-upload-editor/for-staff | instructor1 | A+details M0+details M1+assessor+details participant
                file-upload-submissions/result | student1, student2 | M1 participant
                file-upload-submissions/result/for-instructor | instructor1 | M1+assessor+note+details participant
                """), arguments(Scenario.EXAM_NOT_STARTED, """
                text-editor/for-staff | tutor1 | A A+details M1+assessor+details
                text-editor/for-staff | instructor1 | A A+details M1+assessor+details participant
                latest-modeling-submission/for-staff | tutor1 | A+details
                latest-modeling-submission/for-staff | instructor1 | A+details participant
                submissions-with-results/for-staff | tutor1 | A M1 M0 A solution instructions
                submissions-with-results/for-staff | instructor1 | A M1 M0 A participant solution instructions
                file-upload-editor/for-staff | tutor1 | no results
                file-upload-editor/for-staff | instructor1 | no results participant
                """), arguments(Scenario.EXAM_RUNNING, """
                text-editor | student1 | A A participant
                text-editor/for-staff | tutor1 | A A+details M1+assessor+details
                text-editor/for-staff | instructor1 | A A+details M1+assessor+details participant
                latest-modeling-submission | student1 | A participant
                latest-modeling-submission/for-staff | tutor1 | A+details
                latest-modeling-submission/for-staff | instructor1 | A+details participant
                submissions-with-results | student1 | A A participant
                submissions-with-results/for-staff | tutor1 | A M1 M0 A solution instructions
                submissions-with-results/for-staff | instructor1 | A M1 M0 A participant solution instructions
                file-upload-editor | student1 | no results participant
                file-upload-editor/for-staff | tutor1 | no results
                file-upload-editor/for-staff | instructor1 | no results participant
                """), arguments(Scenario.EXAM_OVER, """
                text-editor/for-staff | tutor1 | A A+details M1+assessor+details
                text-editor/for-staff | instructor1 | A A+details M1+assessor+details participant
                latest-modeling-submission/for-staff | tutor1 | A+details
                latest-modeling-submission/for-staff | instructor1 | A+details participant
                submissions-with-results/for-staff | tutor1 | A M1 M0 A solution instructions
                submissions-with-results/for-staff | instructor1 | A M1 M0 A participant solution instructions
                file-upload-editor | student1 | no results participant
                file-upload-editor/for-staff | tutor1 | no results
                file-upload-editor/for-staff | instructor1 | no results participant
                """), arguments(Scenario.EXAM_PUBLISHED, """
                text-editor | student1 | A A M1 participant solution
                text-editor/for-staff | tutor1 | A A+details M1+assessor+details solution
                text-editor/for-staff | instructor1 | A A+details M1+assessor+details participant solution
                latest-modeling-submission | student1 | A M0 M1 participant solution
                latest-modeling-submission/for-staff | tutor1 | A+details M0+assessor+details M1+assessor+details solution
                latest-modeling-submission/for-staff | instructor1 | A+details M0+assessor+details M1+assessor+details participant solution
                submissions-with-results | student1 | A M1 M0 A participant solution
                submissions-with-results/for-staff | tutor1 | A M1 M0 A solution instructions
                submissions-with-results/for-staff | instructor1 | A M1 M0 A participant solution instructions
                modeling-submissions/result | student1 | M1
                modeling-submissions/result/for-instructor | instructor1 | M1+assessor+note+details
                file-upload-editor | student1 | A M0 M1 participant solution
                file-upload-editor/for-staff | tutor1 | A+details M0+details M1+assessor+details solution
                file-upload-editor/for-staff | instructor1 | A+details M0+details M1+assessor+details participant solution
                file-upload-submissions/result | student1 | M1 participant
                file-upload-submissions/result/for-instructor | instructor1 | M1+assessor+note+details participant
                """), arguments(Scenario.EXAM_SUMMARY_WITHHELD, """
                text-editor/for-staff | tutor1 | A A+details M1+assessor+details
                text-editor/for-staff | instructor1 | A A+details M1+assessor+details participant
                latest-modeling-submission/for-staff | tutor1 | A+details
                latest-modeling-submission/for-staff | instructor1 | A+details participant
                submissions-with-results/for-staff | tutor1 | A M1 M0 A solution instructions
                submissions-with-results/for-staff | instructor1 | A M1 M0 A participant solution instructions
                file-upload-editor/for-staff | tutor1 | no results
                file-upload-editor/for-staff | instructor1 | no results participant
                """), arguments(Scenario.PRACTICE_HANDED_IN, """
                text-editor | student1 | A A participant
                text-editor/for-staff | tutor1 | A A+details M1+assessor+details
                text-editor/for-staff | instructor1 | A A+details M1+assessor+details participant
                latest-modeling-submission | student1 | A participant
                latest-modeling-submission/for-staff | tutor1 | A+details
                latest-modeling-submission/for-staff | instructor1 | A+details participant
                submissions-with-results | student1 | A A participant
                submissions-with-results/for-staff | tutor1 | A M1 M0 A solution instructions
                submissions-with-results/for-staff | instructor1 | A M1 M0 A participant solution instructions
                file-upload-editor | student1 | no results participant
                file-upload-editor/for-staff | tutor1 | no results
                file-upload-editor/for-staff | instructor1 | no results participant
                """), arguments(Scenario.TEST_RUN, """
                text-editor | instructor1 | A A participant
                text-editor/for-staff | tutor1 | A A+details M1+assessor+details
                text-editor/for-staff | instructor1 | A A+details M1+assessor+details participant
                latest-modeling-submission | instructor1 | A participant
                latest-modeling-submission/for-staff | tutor1 | A+details
                latest-modeling-submission/for-staff | instructor1 | A+details participant
                submissions-with-results | instructor1 | A A participant
                submissions-with-results/for-staff | tutor1 | A M1 M0 A solution instructions
                submissions-with-results/for-staff | instructor1 | A M1 M0 A participant solution instructions
                modeling-submissions/result/for-instructor | instructor1 | M1+assessor+note+details
                file-upload-editor | instructor1 | no results participant
                file-upload-editor/for-staff | tutor1 | no results
                file-upload-editor/for-staff | instructor1 | no results participant
                file-upload-submissions/result/for-instructor | instructor1 | M1+assessor+note+details participant
                """));
    }

    @ParameterizedTest
    @MethodSource("expectedAccess")
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void editorsShowOnlyWhatTheViewerMaySee(Scenario scenario, String expected) throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        ExerciseGroup group = scenario.isExam() ? createExam(course, scenario) : null;
        List<String> lines = new ArrayList<>();
        for (String type : List.of("text", "modeling", "file-upload")) {
            Exercise exercise = createExercise(type, course, group, scenario);
            StudentParticipation participation = createParticipation(exercise, scenario);
            long submissionId = createSubmissions(exercise, participation, scenario).getLast().getId();
            String participationUrl = "/api/" + type.replace("-", "") + "/participations/" + participation.getId() + "/";
            String resultUrl = "/api/" + type.replace("-", "") + "/" + type + "-submissions/" + submissionId + "/";
            List<String> urls = switch (type) {
                case "text" -> List.of(participationUrl + "text-editor", participationUrl + "text-editor/for-staff");
                case "modeling" -> List.of(participationUrl + "latest-modeling-submission", participationUrl + "latest-modeling-submission/for-staff",
                        participationUrl + "submissions-with-results", participationUrl + "submissions-with-results/for-staff", resultUrl + "result",
                        resultUrl + "result/for-instructor");
                default ->
                    List.of(participationUrl + "file-upload-editor", participationUrl + "file-upload-editor/for-staff", resultUrl + "result", resultUrl + "result/for-instructor");
            };
            for (String url : urls) {
                Map<String, List<String>> viewersByAccess = new LinkedHashMap<>();
                for (String viewer : VIEWERS) {
                    viewersByAccess.computeIfAbsent(describeAccess(url, viewer), _ -> new ArrayList<>()).add(viewer);
                }
                String endpoint = url.replaceFirst("^/api/[a-z]+/(participations/\\d+/)?", "").replaceFirst("/\\d+/", "/");
                viewersByAccess.remove(REFUSED);
                viewersByAccess.forEach((access, viewers) -> lines.add(endpoint + " | " + String.join(", ", viewers) + " | " + access));
            }
        }
        assertThat(String.join("\n", lines)).isEqualToIgnoringWhitespace(expected);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void teamMembersReadModelingResultById() throws Exception {
        Exercise exercise = createExercise("modeling", courseUtilService.createEnrolledCourse(TEST_PREFIX), null, Scenario.TEAM);
        Submission submission = createSubmissions(exercise, createParticipation(exercise, Scenario.TEAM), Scenario.TEAM).getLast();
        long firstCorrectionId = submissionRepository.findResultRowsBySubmissionIds(List.of(submission.getId())).get(1).id();
        String url = "/api/modeling/modeling-submissions/" + submission.getId() + "/result?resultId=" + firstCorrectionId;

        assertThat(describeAccess(url, "student2")).isEqualTo("M0");
        assertThat(describeAccess(url, "student3")).isEqualTo(REFUSED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void ownerGetsNoGradingInstructionDetailsOfAnyCorrectionRound() throws Exception {
        Exercise exercise = createExercise("file-upload", courseUtilService.createEnrolledCourse(TEST_PREFIX), null, Scenario.ASSESSED);
        StudentParticipation participation = createParticipation(exercise, Scenario.ASSESSED);
        createSubmissions(exercise, participation, Scenario.ASSESSED);
        String url = "/api/fileupload/participations/" + participation.getId() + "/file-upload-editor";

        assertThat(describeAccess(url, "student1")).isEqualTo("A M0 M1 participant solution");
        assertThat(describeAccess(url + "/for-staff", "tutor1")).isEqualTo("A+details M0+details M1+assessor+details solution");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void draftOfTextAssessmentIsOnlyVisibleToStaff() throws Exception {
        Exercise exercise = createExercise("text", courseUtilService.createEnrolledCourse(TEST_PREFIX), null, Scenario.DRAFT);
        exercise.setAssessmentDueDate(null);
        exercise = exerciseRepository.save(exercise);
        StudentParticipation participation = createParticipation(exercise, Scenario.DRAFT);
        Submission submission = createSubmission(exercise, participation, base.minusHours(6));
        addResult(submission, exercise, null, 0, null, "tutor1");
        long draftId = submissionRepository.findResultRowsBySubmissionIds(List.of(submission.getId())).getFirst().id();
        String url = "/api/text/participations/" + participation.getId() + "/text-editor";

        assertThat(describeAccess(url, "student1")).isEqualTo("no results participant");
        assertThat(request.performMvcRequest(get(url + "?resultId=" + draftId)).andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(describeAccess(url + "/for-staff", "tutor1")).isEqualTo("M0+assessor");
        assertThat(describeAccess(url + "/for-staff?resultId=" + draftId, "tutor1")).isEqualTo("M0+assessor");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void failedAthenaRequestHasNoFeedbackForTheOwner() throws Exception {
        Exercise exercise = createExercise("text", courseUtilService.createEnrolledCourse(TEST_PREFIX), null, Scenario.ASSESSED);
        StudentParticipation participation = createParticipation(exercise, Scenario.ASSESSED);
        Submission submission = createSubmission(exercise, participation, base.minusHours(6));
        addResult(submission, exercise, null, null, base.minusHours(5), null);
        Result failedRequest = submissionRepository.findWithEagerResultsAndAssessorById(submission.getId()).orElseThrow().getResults().iterator().next();
        failedRequest.setSuccessful(false);
        resultRepository.save(failedRequest);

        String url = "/api/text/participations/" + participation.getId() + "/text-editor";
        assertThat(findFirstResult(url, "student1").has("feedbacks")).isFalse();
        assertThat(findFirstResult(url + "/for-staff", "tutor1").path("feedbacks")).hasSize(2);
    }

    private JsonNode findFirstResult(String url, String viewer) throws Exception {
        userUtilService.changeUser(TEST_PREFIX + viewer);
        String body = request.performMvcRequest(get(url)).andReturn().getResponse().getContentAsString();
        return request.getObjectMapper().readTree(body).path("submissions").path(0).path("results").path(0);
    }

    private String describeAccess(String url, String viewer) throws Exception {
        userUtilService.changeUser(TEST_PREFIX + viewer);
        var response = request.performMvcRequest(get(url)).andReturn().getResponse();
        if (response.getStatus() != 200) {
            assertThat(response.getStatus()).as(viewer + " " + url).isEqualTo(403);
            return REFUSED;
        }
        JsonNode body = request.getObjectMapper().readTree(response.getContentAsString());
        List<String> access = new ArrayList<>();
        if (url.contains("/result")) {
            access.add(describeResult(body));
        }
        else {
            // the submissions are ordered by their date and id, or returned on their own
            List<JsonNode> submissions = new ArrayList<>();
            (body.isArray() ? body : body.has("submissions") ? body.path("submissions") : List.of(body)).forEach(submissions::add);
            submissions.sort(Comparator.comparingLong(submission -> submission.path("id").asLong(0)));
            submissions.forEach(submission -> submission.path("results").forEach(result -> access.add(describeResult(result))));
        }
        if (access.isEmpty()) {
            access.add("no results");
        }
        String json = body.toString();
        if (json.contains("\"student\":") || json.contains("\"team\":") || json.contains("\"participantName\":")) {
            access.add("participant");
        }
        if (json.contains(" solution\"")) {
            access.add("solution");
        }
        if (json.contains("private instructions")) {
            access.add("instructions");
        }
        return String.join(" ", access);
    }

    private static String describeResult(JsonNode result) {
        String description = result.path("assessmentType").asString().equals("AUTOMATIC_ATHENA") ? "A" : "M" + result.path("correctionRound").asInt();
        if (result.has("assessor")) {
            description += "+assessor";
        }
        if (result.has("assessmentNote")) {
            description += "+note";
        }
        if (result.path("feedbacks").toString().contains("\"instructionDescription\"")) {
            description += "+details";
        }
        return description;
    }

    private ExerciseGroup createExam(Course course, Scenario scenario) {
        ZonedDateTime start = switch (scenario) {
            case EXAM_NOT_STARTED, TEST_RUN -> base.plusHours(2);
            default -> base.minusHours(2);
        };
        ZonedDateTime end = switch (scenario) {
            case EXAM_NOT_STARTED, TEST_RUN -> base.plusHours(3);
            case EXAM_RUNNING, PRACTICE_HANDED_IN -> base.plusHours(2);
            default -> base.minusHours(1);
        };
        Exam exam = examUtilService.addExam(course, start.minusHours(1), start, end, scenario == Scenario.EXAM_PUBLISHED ? base.minusMinutes(10) : base.plusDays(3));
        exam.setTitle("Editor exam");
        exam.setNumberOfCorrectionRoundsInExam(2);
        if (scenario == Scenario.EXAM_PUBLISHED) {
            exam.setExampleSolutionPublicationDate(base.minusMinutes(5));
        }
        if (scenario == Scenario.EXAM_SUMMARY_WITHHELD) {
            exam.setExamSummaryPublicationDate(base.plusDays(1));
        }
        if (scenario == Scenario.PRACTICE_HANDED_IN) {
            exam.setExamMode(ExamMode.PRACTICE);
            exam.setNumberOfCorrectionRoundsInExam(0);
        }
        ExamFactory.generateExerciseGroup(true, exam);
        exam = examRepository.save(exam);
        var studentExam = examUtilService.addStudentExamWithUserAndWorkingTime(exam, userUtilService.getUserByLogin(TEST_PREFIX + "student1"), exam.getDuration());
        if (start.isBefore(base)) {
            studentExam.setStartedAndStartDate(start);
        }
        if (scenario == Scenario.EXAM_SUMMARY_WITHHELD || scenario == Scenario.PRACTICE_HANDED_IN) {
            studentExam.setSubmitted(true);
            studentExam.setSubmissionDate(base.minusMinutes(70));
        }
        studentExamRepository.saveWithStartAndHandIn(studentExam);
        return exam.getExerciseGroups().getFirst();
    }

    private Exercise createExercise(String type, Course course, ExerciseGroup group, Scenario scenario) {
        ZonedDateTime release = base.minusHours(10);
        ZonedDateTime due = base.minusHours(5);
        ZonedDateTime assessmentDue = scenario == Scenario.ASSESSMENT_RUNNING ? base.plusHours(4) : scenario == Scenario.TEAM ? null : base.minusHours(1);
        Exercise exercise = switch (type) {
            case "text" -> group != null ? TextExerciseFactory.generateTextExerciseForExam(group) : TextExerciseFactory.generateTextExercise(release, due, assessmentDue, course);
            case "modeling" -> group != null ? ModelingExerciseFactory.generateModelingExerciseForExam(DiagramType.ClassDiagram, group)
                    : ModelingExerciseFactory.generateModelingExercise(release, due, assessmentDue, DiagramType.ClassDiagram, course);
            default -> group != null ? FileUploadExerciseFactory.generateFileUploadExerciseForExam("png,pdf", group)
                    : FileUploadExerciseFactory.generateFileUploadExercise(release, due, assessmentDue, "png,pdf", course);
        };
        exercise.setTitle(type + " exercise");
        exercise.setShortName(type.substring(0, 4));
        exercise.setProblemStatement("problem");
        exercise.setGradingInstructions("private instructions");
        exercise.setGradingCriteria(Set.of());
        if (group == null) {
            exercise.setStartDate(base.minusHours(9));
            exercise.setExampleSolutionPublicationDate(scenario == Scenario.ASSESSED ? base.minusMinutes(2) : base.plusDays(2));
        }
        if (scenario == Scenario.TEAM) {
            exercise.setMode(ExerciseMode.TEAM);
        }
        switch (exercise) {
            case TextExercise text -> text.setExampleSolution("text solution");
            case FileUploadExercise fileUpload -> fileUpload.setExampleSolution("file solution");
            case ModelingExercise modeling -> {
                modeling.setExampleSolutionModel("model solution");
                modeling.setExampleSolutionExplanation("explanation");
            }
            default -> throw new IllegalStateException();
        }
        return exerciseRepository.save(exercise);
    }

    private StudentParticipation createParticipation(Exercise exercise, Scenario scenario) {
        StudentParticipation participation = new StudentParticipation();
        participation.setExercise(exercise);
        participation.setInitializationDate(base.minusHours(8));
        participation.setInitializationState(InitializationState.INITIALIZED);
        if (scenario == Scenario.TEAM) {
            User owner = userUtilService.getUserByLogin(TEST_PREFIX + "tutor2");
            Set<User> students = Set.of(userUtilService.getUserByLogin(TEST_PREFIX + "student1"), userUtilService.getUserByLogin(TEST_PREFIX + "student2"));
            participation.setParticipant(teamUtilService.createTeam(students, owner, exercise, "team" + exercise.getId()));
        }
        else {
            participation.setParticipant(userUtilService.getUserByLogin(TEST_PREFIX + (scenario == Scenario.TEST_RUN ? "instructor1" : "student1")));
        }
        if (scenario == Scenario.TEST_RUN) {
            participation.setTestRun(true);
        }
        if (scenario == Scenario.ASSESSED) {
            participation.setIndividualDueDate(base.minusHours(4));
            participation.setPresentationScore(7.0);
        }
        return studentParticipationRepository.save(participation);
    }

    private List<Submission> createSubmissions(Exercise exercise, StudentParticipation participation, Scenario scenario) {
        var instruction = createGradingInstruction(exercise);
        Submission first = createSubmission(exercise, participation, base.minusHours(7));
        addResult(first, exercise, null, null, base.minusHours(6), null);
        Submission second = createSubmission(exercise, participation, base.minusHours(6));
        addResult(second, exercise, instruction, null, base.minusHours(5), null);
        addResult(second, exercise, instruction, 0, base.minusHours(3), "tutor1");
        addResult(second, exercise, instruction, 1, scenario == Scenario.DRAFT ? null : base.minusHours(2), "tutor2");
        return List.of(first, second);
    }

    private Submission createSubmission(Exercise exercise, StudentParticipation participation, ZonedDateTime date) {
        Submission submission = switch (exercise) {
            case TextExercise ignored -> ParticipationFactory.generateTextSubmission("text", Language.ENGLISH, true);
            case ModelingExercise ignored -> ParticipationFactory.generateModelingSubmission("{\"model\":1}", true);
            default -> ParticipationFactory.generateFileUploadSubmission(true);
        };
        submission.setSubmissionDate(date);
        submission.setType(SubmissionType.MANUAL);
        submission.setParticipation(participation);
        return submissionRepository.save(submission);
    }

    private GradingInstruction createGradingInstruction(Exercise exercise) {
        var criterion = ExerciseFactory.generateGradingCriterion("criterion");
        var instructions = ExerciseFactory.generateGradingInstructions(criterion, 1, 3);
        criterion.setExercise(exercise);
        criterion.setStructuredGradingInstructions(instructions);
        return gradingCriterionRepository.save(criterion).getStructuredGradingInstructions().iterator().next();
    }

    private void addResult(Submission submission, Exercise exercise, GradingInstruction instruction, Integer correctionRound, ZonedDateTime completionDate, String assessor) {
        boolean athena = correctionRound == null;
        Result result = new Result();
        result.setSubmission(submission);
        result.setExerciseId(exercise.getId());
        result.setCompletionDate(completionDate);
        result.setAssessmentType(athena ? AssessmentType.AUTOMATIC_ATHENA : AssessmentType.MANUAL);
        result.setSuccessful(true);
        result.setRated(!athena);
        result.setScore(athena ? 11.0 : 50.0 + correctionRound);
        result.setCorrectionRound(correctionRound);
        Feedback referenced = new Feedback();
        referenced.setCredits(1.5);
        referenced.setText("title " + result.getScore());
        referenced.setDetailText("detail");
        referenced.setReference("Class:1");
        referenced.setPositive(true);
        referenced.setType(FeedbackType.MANUAL);
        referenced.setGradingInstruction(instruction);
        Feedback unreferenced = new Feedback();
        unreferenced.setCredits(-0.5);
        unreferenced.setDetailText("unreferenced " + result.getScore());
        unreferenced.setPositive(false);
        unreferenced.setType(FeedbackType.MANUAL_UNREFERENCED);
        result.setFeedbacks(List.of(referenced, unreferenced));
        if (assessor != null) {
            User user = userUtilService.getUserByLogin(TEST_PREFIX + assessor);
            result.setAssessor(user);
            AssessmentNote note = new AssessmentNote();
            note.setNote("note of " + assessor);
            note.setCreator(user);
            result.setAssessmentNote(note);
        }
        resultRepository.save(result);
        assertThat(result.getSubmission()).isNotNull();
    }
}
