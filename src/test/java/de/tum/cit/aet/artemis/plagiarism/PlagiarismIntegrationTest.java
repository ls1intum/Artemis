package de.tum.cit.aet.artemis.plagiarism;

import static de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus.CONFIRMED;
import static de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus.DENIED;
import static de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus.NONE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.test_repository.PostTestRepository;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.team.TeamUtilService;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismComparison;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismMatch;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismResult;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismSubmission;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismSubmissionElement;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismComparisonDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismComparisonStatusDTO;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismCaseRepository;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismComparisonRepository;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismResultRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.repository.TextExerciseRepository;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class PlagiarismIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "plagiarismintegration";

    /** Instructor not enrolled in the test course; exercises the wrong-course branch. */
    private static final String OTHER_PREFIX = "plagiarismintegrationother";

    @Autowired
    private PlagiarismComparisonRepository plagiarismComparisonRepository;

    @Autowired
    private TextExerciseRepository textExerciseRepository;

    @Autowired
    private PlagiarismCaseRepository plagiarismCaseRepository;

    @Autowired
    private PlagiarismResultRepository plagiarismResultRepository;

    @Autowired
    private PostTestRepository postRepository;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private TeamUtilService teamUtilService;

    private Course course;

    private TextExercise textExercise;

    private PlagiarismResult textPlagiarismResult;

    private PlagiarismComparison plagiarismComparison1;

    private PlagiarismComparison plagiarismComparison2;

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 3, 1, 1, 1);
        userUtilService.addUsers(OTHER_PREFIX, 0, 0, 0, 1); // outsider instructor — never enrolled in course
        course = textExerciseUtilService.addEnrolledCourseWithOneFinishedTextExercise(TEST_PREFIX);
        textExercise = textExerciseRepository.findByCourseIdWithCategories(course.getId()).getFirst();
        textPlagiarismResult = textExerciseUtilService.createPlagiarismResultForExercise(textExercise);
        var textSubmission = ParticipationFactory.generateTextSubmission("", Language.GERMAN, true);

        var submission1 = participationUtilService.addSubmission(textExercise, textSubmission, TEST_PREFIX + "student1");
        var submission2 = participationUtilService.addSubmission(textExercise, textSubmission, TEST_PREFIX + "student2");
        var submission3 = participationUtilService.addSubmission(textExercise, textSubmission, TEST_PREFIX + "student3");
        plagiarismComparison1 = new PlagiarismComparison();
        plagiarismComparison1.setPlagiarismResult(textPlagiarismResult);
        plagiarismComparison1.setStatus(CONFIRMED);
        var plagiarismSubmissionA1 = new PlagiarismSubmission();
        plagiarismSubmissionA1.setStudentLogin(TEST_PREFIX + "student1");
        plagiarismSubmissionA1.setSubmissionId(submission1.getId());
        var plagiarismSubmissionB1 = new PlagiarismSubmission();
        plagiarismSubmissionB1.setStudentLogin(TEST_PREFIX + "student2");
        plagiarismSubmissionB1.setSubmissionId(submission2.getId());
        plagiarismComparison1.setSubmissionA(plagiarismSubmissionA1);
        plagiarismComparison1.setSubmissionB(plagiarismSubmissionB1);
        plagiarismComparison1 = plagiarismComparisonRepository.save(plagiarismComparison1);

        plagiarismComparison2 = new PlagiarismComparison();
        plagiarismComparison2.setPlagiarismResult(textPlagiarismResult);
        plagiarismComparison2.setStatus(NONE);
        var plagiarismSubmissionA2 = new PlagiarismSubmission();
        plagiarismSubmissionA2.setStudentLogin(TEST_PREFIX + "student2");
        plagiarismSubmissionA2.setSubmissionId(submission2.getId());
        var plagiarismSubmissionB2 = new PlagiarismSubmission();
        plagiarismSubmissionB2.setStudentLogin(TEST_PREFIX + "student3");
        plagiarismSubmissionB2.setSubmissionId(submission3.getId());
        plagiarismComparison2.setSubmissionA(plagiarismSubmissionA2);
        plagiarismComparison2.setSubmissionB(plagiarismSubmissionB2);
        var plagiarismMatch = new PlagiarismMatch();
        plagiarismMatch.setStartA(1);
        plagiarismMatch.setStartB(2);
        plagiarismMatch.setLength(3);
        plagiarismComparison2.setMatches(Set.of(plagiarismMatch));
        plagiarismComparison2 = plagiarismComparisonRepository.save(plagiarismComparison2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUpdatePlagiarismComparisonStatus_forbidden_student() throws Exception {
        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/status", new PlagiarismComparisonStatusDTO(NONE),
                HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testUpdatePlagiarismComparisonStatus_forbidden_tutor() throws Exception {
        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/status", new PlagiarismComparisonStatusDTO(NONE),
                HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testUpdatePlagiarismComparisonStatus_badRequest_teamExercise() throws Exception {
        textExercise.setMode(ExerciseMode.TEAM);
        textExercise = textExerciseRepository.save(textExercise);

        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/status", new PlagiarismComparisonStatusDTO(NONE),
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testUpdatePlagiarismComparisonStatus_badRequest_missingStatus() throws Exception {
        // the DTO omits empty values, so a null status is sent as {}
        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/status", new PlagiarismComparisonStatusDTO(null),
                HttpStatus.BAD_REQUEST);
        var unchangedComparison = plagiarismComparisonRepository.findByIdWithSubmissionsStudentsElseThrow(plagiarismComparison1.getId());
        assertThat(unchangedComparison.getStatus()).as("a request without status must not change the comparison").isEqualTo(plagiarismComparison1.getStatus());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testUpdatePlagiarismComparisonStatus() throws Exception {
        var plagiarismComparisonStatusDTOConfirmed1 = new PlagiarismComparisonStatusDTO(CONFIRMED);
        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/status", plagiarismComparisonStatusDTOConfirmed1,
                HttpStatus.OK);
        var updatedComparisonConfirmed = plagiarismComparisonRepository.findByIdWithSubmissionsStudentsElseThrow(plagiarismComparison1.getId());
        assertThat(updatedComparisonConfirmed.getStatus()).as("should update plagiarism comparison status").isEqualTo(CONFIRMED);
        Optional<PlagiarismCase> plagiarismCaseOptionalPresent = plagiarismCaseRepository.findByStudentLoginAndExerciseIdWithPlagiarismSubmissions(TEST_PREFIX + "student1",
                textExercise.getId());
        assertThat(plagiarismCaseOptionalPresent).as("should create new plagiarism case").isPresent();

        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison2.getId() + "/status",
                new PlagiarismComparisonStatusDTO(CONFIRMED), HttpStatus.OK);
        var updatedComparisonConfirmed2 = plagiarismComparisonRepository.findByIdWithSubmissionsStudentsElseThrow(plagiarismComparison2.getId());
        assertThat(updatedComparisonConfirmed2.getStatus()).as("should update plagiarism comparison status").isEqualTo(CONFIRMED);
        Optional<PlagiarismCase> plagiarismCaseOptionalPresent2 = plagiarismCaseRepository.findByStudentLoginAndExerciseIdWithPlagiarismSubmissions(TEST_PREFIX + "student1",
                textExercise.getId());
        assertThat(plagiarismCaseOptionalPresent2).as("should add to existing plagiarism case").isPresent();

        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/status", new PlagiarismComparisonStatusDTO(DENIED),
                HttpStatus.OK);
        var updatedComparisonDenied = plagiarismComparisonRepository.findByIdWithSubmissionsStudentsElseThrow(plagiarismComparison1.getId());
        assertThat(updatedComparisonDenied.getStatus()).as("should update plagiarism comparison status").isEqualTo(DENIED);

        Optional<PlagiarismCase> plagiarismCaseOptionalEmpty1 = plagiarismCaseRepository.findByStudentLoginAndExerciseIdWithPlagiarismSubmissions(TEST_PREFIX + "student1",
                textExercise.getId());
        assertThat(plagiarismCaseOptionalEmpty1).as("should remove plagiarism case for student 1").isEmpty();

        Optional<PlagiarismCase> plagiarismCaseOptionalEmpty2 = plagiarismCaseRepository.findByStudentLoginAndExerciseIdWithPlagiarismSubmissions(TEST_PREFIX + "student2",
                textExercise.getId());
        assertThat(plagiarismCaseOptionalEmpty2).as("should NOT remove plagiarism case for student2").isPresent();

        Optional<PlagiarismCase> plagiarismCaseOptionalEmpty3 = plagiarismCaseRepository.findByStudentLoginAndExerciseIdWithPlagiarismSubmissions(TEST_PREFIX + "student3",
                textExercise.getId());
        assertThat(plagiarismCaseOptionalEmpty3).as("should NOT remove plagiarism case for student 3").isPresent();
    }

    /**
     * Creates a plagiarism case for the student of the first submission of the comparison, and optionally communicates it to the student with a post.
     */
    private void createCaseForFirstSubmission(boolean communicated) {
        var plagiarismCase = new PlagiarismCase();
        plagiarismCase.setExercise(textExercise);
        plagiarismCase.setStudent(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        plagiarismCase = plagiarismCaseRepository.save(plagiarismCase);
        var submissionA = plagiarismComparison1.getSubmissionA();
        submissionA.setPlagiarismCase(plagiarismCase);
        plagiarismComparison1 = plagiarismComparisonRepository.save(plagiarismComparison1);
        if (communicated) {
            Post post = new Post();
            post.setAuthor(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"));
            post.setTitle("Title");
            post.setContent("Content");
            post.setVisibleForStudents(true);
            post.setPlagiarismCase(plagiarismCase);
            postRepository.save(post);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetPlagiarismComparisonsForSplitView_studentNotYetCommunicated_forbidden() throws Exception {
        createCaseForFirstSubmission(false);
        request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/for-split-view", HttpStatus.FORBIDDEN,
                PlagiarismComparisonDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetPlagiarismComparisonsForSplitView_student() throws Exception {
        createCaseForFirstSubmission(true);
        var comparison = request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/for-split-view", HttpStatus.OK,
                PlagiarismComparisonDTO.class);
        assertThat(List.of(comparison.submissionA().studentLogin(), comparison.submissionB().studentLogin())).as("should anonymize plagiarism comparison")
                .containsExactlyInAnyOrder("Your submission", "Other submission");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetPlagiarismComparisonsForSplitView_studentWithNullSubmissionLogin_forbidden() throws Exception {
        createCaseForFirstSubmission(true);
        plagiarismComparison1.getSubmissionA().setStudentLogin(null);
        plagiarismComparison1 = plagiarismComparisonRepository.save(plagiarismComparison1);

        request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/for-split-view", HttpStatus.FORBIDDEN,
                plagiarismComparison1.getClass());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void testGetPlagiarismComparisonsForSplitView_student_forbidden() throws Exception {
        request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/for-split-view", HttpStatus.FORBIDDEN,
                plagiarismComparison1.getClass());

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testGetPlagiarismComparisonsForSplitView_editor() throws Exception {
        PlagiarismComparisonDTO comparison = request.get(
                "/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/for-split-view", HttpStatus.OK,
                PlagiarismComparisonDTO.class);
        assertThat(comparison.id()).isEqualTo(plagiarismComparison1.getId());
        assertThat(comparison.submissionA().id()).isEqualTo(plagiarismComparison1.getSubmissionA().getId());
        assertThat(comparison.submissionB().id()).isEqualTo(plagiarismComparison1.getSubmissionB().getId());
        assertThat(comparison.similarity()).isEqualTo(plagiarismComparison1.getSimilarity());
        assertThat(comparison.status()).isEqualTo(plagiarismComparison1.getStatus());
        assertThat(comparison.matches()).as("should omit empty plagiarism matches").isNull();

        PlagiarismComparisonDTO comparisonWithMatches = request.get(
                "/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison2.getId() + "/for-split-view", HttpStatus.OK,
                PlagiarismComparisonDTO.class);
        assertThat(comparisonWithMatches.matches()).as("should include plagiarism matches").singleElement().satisfies(match -> {
            assertThat(match.startA()).isEqualTo(1);
            assertThat(match.startB()).isEqualTo(2);
            assertThat(match.length()).isEqualTo(3);
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testGetPlagiarismComparisonsForSplitView_multipleMatchesDoesNotDuplicateElements() throws Exception {
        var submissionA = plagiarismComparison2.getSubmissionA();
        submissionA.setElements(List.of(createSubmissionElement(submissionA, 1), createSubmissionElement(submissionA, 2)));
        var submissionB = plagiarismComparison2.getSubmissionB();
        submissionB.setElements(List.of(createSubmissionElement(submissionB, 1), createSubmissionElement(submissionB, 2), createSubmissionElement(submissionB, 3)));

        var secondMatch = new PlagiarismMatch();
        secondMatch.setStartA(4);
        secondMatch.setStartB(5);
        secondMatch.setLength(6);
        plagiarismComparison2.setMatches(Set.of(plagiarismComparison2.getMatches().iterator().next(), secondMatch));
        plagiarismComparisonRepository.saveAndFlush(plagiarismComparison2);

        PlagiarismComparisonDTO comparison = request.get(
                "/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison2.getId() + "/for-split-view", HttpStatus.OK,
                PlagiarismComparisonDTO.class);

        assertThat(comparison.submissionA().elements()).hasSize(2);
        assertThat(comparison.submissionB().elements()).hasSize(3);
        assertThat(comparison.matches()).hasSize(2);
    }

    private PlagiarismSubmissionElement createSubmissionElement(PlagiarismSubmission submission, int column) {
        var element = new PlagiarismSubmissionElement();
        element.setPlagiarismSubmission(submission);
        element.setColumn(column);
        element.setLine(1);
        element.setLength(1);
        return element;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testDeletePlagiarismComparisons_student() throws Exception {
        assertDeletingPlagiarismComparisonsIsForbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testDeletePlagiarismComparisons_tutor() throws Exception {
        assertDeletingPlagiarismComparisonsIsForbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testDeletePlagiarismComparisons_editor() throws Exception {
        assertDeletingPlagiarismComparisonsIsForbidden();
    }

    /**
     * Requests the deletion of the unconfirmed comparisons of the test exercise, which only its instructors may do, and checks that nothing was deleted.
     */
    private void assertDeletingPlagiarismComparisonsIsForbidden() throws Exception {
        request.delete("/api/plagiarism/exercises/" + textExercise.getId() + "/plagiarism-results/" + textPlagiarismResult.getId() + "/plagiarism-comparisons?deleteAll=false",
                HttpStatus.FORBIDDEN);
        assertThat(plagiarismComparisonRepository.findById(plagiarismComparison2.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeletePlagiarismComparisons_instructor() throws Exception {
        request.delete("/api/plagiarism/exercises/" + textExercise.getId() + "/plagiarism-results/" + textPlagiarismResult.getId() + "/plagiarism-comparisons?deleteAll=false",
                HttpStatus.OK);
        var result = plagiarismResultRepository.findFirstWithComparisonsByExerciseIdOrderByLastModifiedDateDescOrNull(textExercise.getId());
        assertThat(result).isNotNull();
        assertThat(result.getComparisons()).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeletePlagiarismComparisons_instructor_deleteAll() throws Exception {
        request.delete("/api/plagiarism/exercises/" + textExercise.getId() + "/plagiarism-results/" + textPlagiarismResult.getId() + "/plagiarism-comparisons?deleteAll=true",
                HttpStatus.OK);
        var result = plagiarismResultRepository.findFirstWithComparisonsByExerciseIdOrderByLastModifiedDateDescOrNull(textExercise.getId());
        assertThat(result).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testNumberOfPlagiarismResultsForExercise_instructor_correct() throws Exception {
        var results = request.get("/api/plagiarism/exercises/" + textExercise.getId() + "/potential-plagiarism-count", HttpStatus.OK, Long.class);
        assertThat(results).isEqualTo(4);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testNumberOfPlagiarismResultsForExercise_countsTeamSubmissions() throws Exception {
        textExercise.setMode(ExerciseMode.TEAM);
        textExercise = textExerciseRepository.save(textExercise);
        var owner = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        // the short names are no logins, so a lookup of the team as a user would find nothing
        var teams = teamUtilService.addTeamsForExercise(textExercise, "plagteam", TEST_PREFIX + "tm", 2, owner);
        var teamSubmissionA = participationUtilService.addSubmission(participationUtilService.addTeamParticipationForExercise(textExercise, teams.get(0).getId()),
                ParticipationFactory.generateTextSubmission("", Language.GERMAN, true));
        var teamSubmissionB = participationUtilService.addSubmission(participationUtilService.addTeamParticipationForExercise(textExercise, teams.get(1).getId()),
                ParticipationFactory.generateTextSubmission("", Language.GERMAN, true));
        var teamComparison = new PlagiarismComparison();
        teamComparison.setPlagiarismResult(textPlagiarismResult);
        teamComparison.setStatus(NONE);
        var plagiarismSubmissionA = new PlagiarismSubmission();
        plagiarismSubmissionA.setStudentLogin(teams.get(0).getShortName());
        plagiarismSubmissionA.setSubmissionId(teamSubmissionA.getId());
        var plagiarismSubmissionB = new PlagiarismSubmission();
        plagiarismSubmissionB.setStudentLogin(teams.get(1).getShortName());
        plagiarismSubmissionB.setSubmissionId(teamSubmissionB.getId());
        teamComparison.setSubmissionA(plagiarismSubmissionA);
        teamComparison.setSubmissionB(plagiarismSubmissionB);
        plagiarismComparisonRepository.save(teamComparison);

        var results = request.get("/api/plagiarism/exercises/" + textExercise.getId() + "/potential-plagiarism-count", HttpStatus.OK, Long.class);
        assertThat(results).as("the two team submissions count next to the four student submissions").isEqualTo(6);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testNumberOfPlagiarismResultsForExercise_idIsNoSubmissionId() throws Exception {
        // programming plagiarism submissions store the participation id, which need not be the id of any submission
        var comparison = new PlagiarismComparison();
        comparison.setPlagiarismResult(textPlagiarismResult);
        comparison.setStatus(NONE);
        var plagiarismSubmissionA = new PlagiarismSubmission();
        plagiarismSubmissionA.setStudentLogin(TEST_PREFIX + "student1");
        plagiarismSubmissionA.setSubmissionId(Long.MAX_VALUE);
        var plagiarismSubmissionB = new PlagiarismSubmission();
        plagiarismSubmissionB.setStudentLogin(TEST_PREFIX + "student3");
        plagiarismSubmissionB.setSubmissionId(Long.MAX_VALUE - 1);
        comparison.setSubmissionA(plagiarismSubmissionA);
        comparison.setSubmissionB(plagiarismSubmissionB);
        plagiarismComparisonRepository.save(comparison);

        var results = request.get("/api/plagiarism/exercises/" + textExercise.getId() + "/potential-plagiarism-count", HttpStatus.OK, Long.class);
        assertThat(results).as("the two new submissions count next to the four existing ones").isEqualTo(6);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testNumberOfPlagiarismResultsForExercise_excludesDeletedUsers() throws Exception {
        var deletedStudent = userUtilService.getUserByLogin(TEST_PREFIX + "student3");
        deletedStudent.setDeleted(true);
        userTestRepository.save(deletedStudent);

        var results = request.get("/api/plagiarism/exercises/" + textExercise.getId() + "/potential-plagiarism-count", HttpStatus.OK, Long.class);
        assertThat(results).as("the submission of the deleted student is not counted").isEqualTo(3);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testNumberOfPlagiarismResultsForExercise_excludesUnknownLogins() throws Exception {
        // a deleted user is anonymised or removed, so the login stored at detection time no longer exists
        var comparison = new PlagiarismComparison();
        comparison.setPlagiarismResult(textPlagiarismResult);
        comparison.setStatus(NONE);
        var plagiarismSubmissionA = new PlagiarismSubmission();
        plagiarismSubmissionA.setStudentLogin(TEST_PREFIX + "student1");
        var plagiarismSubmissionB = new PlagiarismSubmission();
        plagiarismSubmissionB.setStudentLogin(TEST_PREFIX + "removedstudent");
        comparison.setSubmissionA(plagiarismSubmissionA);
        comparison.setSubmissionB(plagiarismSubmissionB);
        plagiarismComparisonRepository.save(comparison);

        var results = request.get("/api/plagiarism/exercises/" + textExercise.getId() + "/potential-plagiarism-count", HttpStatus.OK, Long.class);
        assertThat(results).as("only the submission of the existing student counts next to the four existing ones").isEqualTo(5);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testNumberOfPlagiarismResultsForExercise_tutor_forbidden() throws Exception {
        request.get("/api/plagiarism/exercises/" + textExercise.getId() + "/potential-plagiarism-count", HttpStatus.FORBIDDEN, Long.class);
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor1", roles = "USER")
    void testNumberOfPlagiarismResultsForExercise_instructorNotInCourse_forbidden() throws Exception {
        request.get("/api/plagiarism/exercises/" + textExercise.getId() + "/potential-plagiarism-count", HttpStatus.FORBIDDEN, Long.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void plagiarismResetRejectsForeignResultWithoutDeletingComparisons() throws Exception {
        var foreignCourse = textExerciseUtilService.addCourseWithOneReleasedTextExercise("ForeignReset");
        var foreignExercise = (TextExercise) foreignCourse.getExercises().iterator().next();
        var foreignResult = textExerciseUtilService.createPlagiarismResultForExercise(foreignExercise);
        var foreignComparison = new PlagiarismComparison();
        foreignComparison.setPlagiarismResult(foreignResult);
        foreignComparison.setStatus(NONE);
        var first = participationUtilService.addSubmission(foreignExercise, ParticipationFactory.generateTextSubmission("same words", Language.ENGLISH, true),
                TEST_PREFIX + "student1");
        var second = participationUtilService.addSubmission(foreignExercise, ParticipationFactory.generateTextSubmission("same words", Language.ENGLISH, true),
                TEST_PREFIX + "student2");
        var firstSide = new PlagiarismSubmission();
        firstSide.setSubmissionId(first.getId());
        firstSide.setStudentLogin(TEST_PREFIX + "student1");
        var secondSide = new PlagiarismSubmission();
        secondSide.setSubmissionId(second.getId());
        secondSide.setStudentLogin(TEST_PREFIX + "student2");
        foreignComparison.setSubmissionA(firstSide);
        foreignComparison.setSubmissionB(secondSide);
        foreignComparison = plagiarismComparisonRepository.save(foreignComparison);
        long resultsBefore = plagiarismResultRepository.count();
        long comparisonsBefore = plagiarismComparisonRepository.count();
        request.performMvcRequest(
                delete("/api/plagiarism/exercises/" + textExercise.getId() + "/plagiarism-results/" + foreignResult.getId() + "/plagiarism-comparisons?deleteAll=false"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorKey").value("exerciseMismatch")).andExpect(jsonPath("$.entityName").value("PlagiarismResult"));
        assertThat(plagiarismResultRepository.count()).isEqualTo(resultsBefore);
        assertThat(plagiarismComparisonRepository.count()).isEqualTo(comparisonsBefore);
        assertThat(plagiarismComparisonRepository.findById(plagiarismComparison1.getId()).orElseThrow().getStatus()).isEqualTo(CONFIRMED);
        assertThat(plagiarismComparisonRepository.findById(plagiarismComparison2.getId()).orElseThrow().getStatus()).isEqualTo(NONE);
        assertThat(plagiarismComparisonRepository.findById(foreignComparison.getId()).orElseThrow().getStatus()).isEqualTo(NONE);
        assertThat(plagiarismResultRepository.findById(foreignResult.getId()).orElseThrow().getExercise().getId()).isEqualTo(foreignExercise.getId());
        assertThat(plagiarismResultRepository.findById(textPlagiarismResult.getId()).orElseThrow().getExercise().getId()).isEqualTo(textExercise.getId());
    }

}
