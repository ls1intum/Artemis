package de.tum.cit.aet.artemis.plagiarism;

import static de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus.CONFIRMED;
import static de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus.DENIED;
import static de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus.NONE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.test_repository.PostTestRepository;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismComparison;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismMatch;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismResult;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismSubmission;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismSubmissionElement;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismComparisonDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismComparisonStatusDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismMatchDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismResultDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismVerdictRequestDTO;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismComparisonRepository;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismSubmissionRepository;
import de.tum.cit.aet.artemis.plagiarism.test_repository.PlagiarismCaseTestRepository;
import de.tum.cit.aet.artemis.plagiarism.test_repository.PlagiarismResultTestRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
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
    private PlagiarismCaseTestRepository plagiarismCaseRepository;

    @Autowired
    private PlagiarismResultTestRepository plagiarismResultRepository;

    @Autowired
    private PlagiarismSubmissionRepository plagiarismSubmissionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PostTestRepository postRepository;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private SubmissionTestRepository submissionRepository;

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
        // every student needs a submission of its own, a shared submission would belong to the participation it was added to last
        var submission1 = participationUtilService.addSubmission(textExercise, ParticipationFactory.generateTextSubmission("", Language.GERMAN, true), TEST_PREFIX + "student1");
        var submission2 = participationUtilService.addSubmission(textExercise, ParticipationFactory.generateTextSubmission("", Language.GERMAN, true), TEST_PREFIX + "student2");
        var submission3 = participationUtilService.addSubmission(textExercise, ParticipationFactory.generateTextSubmission("", Language.GERMAN, true), TEST_PREFIX + "student3");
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

    @ParameterizedTest
    @EnumSource(value = PlagiarismStatus.class, names = { "DENIED", "NONE" })
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testUpdatePlagiarismComparisonStatus_deniedOrResetWithVerdict_conflictAndUnchanged(PlagiarismStatus status) throws Exception {
        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/status",
                new PlagiarismComparisonStatusDTO(CONFIRMED), HttpStatus.OK);
        var plagiarismCase = plagiarismCaseRepository.findByStudentLoginAndExerciseIdWithPlagiarismSubmissions(TEST_PREFIX + "student1", textExercise.getId()).orElseThrow();
        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        Post post = new Post();
        post.setAuthor(instructor);
        post.setContent("Content");
        post.setVisibleForStudents(true);
        post.setPlagiarismCase(plagiarismCase);
        post = postRepository.save(post);
        plagiarismCaseRepository.setVerdictIfAbsent(plagiarismCase.getId(), PlagiarismVerdict.POINT_DEDUCTION, null, 30, ZonedDateTime.now(), instructor);

        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/status", new PlagiarismComparisonStatusDTO(status),
                HttpStatus.CONFLICT);

        assertThat(plagiarismComparisonRepository.findByIdWithSubmissionsStudentsElseThrow(plagiarismComparison1.getId()).getStatus())
                .as("the comparison is the evidence for the verdict and stays confirmed").isEqualTo(CONFIRMED);
        var keptCase = plagiarismCaseRepository.findByStudentLoginAndExerciseIdWithPlagiarismSubmissions(TEST_PREFIX + "student1", textExercise.getId());
        assertThat(keptCase).as("the case with the verdict is kept").isPresent();
        assertThat(keptCase.get().getVerdict()).isEqualTo(PlagiarismVerdict.POINT_DEDUCTION);
        assertThat(keptCase.get().getPlagiarismSubmissions()).as("the case keeps the submission of the comparison").hasSize(1);
        assertThat(postRepository.findById(post.getId())).as("the notification of the student is kept").isPresent();
        assertThat(plagiarismCaseRepository.findByStudentLoginAndExerciseIdWithPlagiarismSubmissions(TEST_PREFIX + "student2", textExercise.getId()))
                .as("the case of the other student, without a verdict, is kept too").isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testUpdatePlagiarismComparisonStatus_deniedWithoutCases() throws Exception {
        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/status", new PlagiarismComparisonStatusDTO(DENIED),
                HttpStatus.OK);
        // denying again finds no cases either
        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/status", new PlagiarismComparisonStatusDTO(DENIED),
                HttpStatus.OK);

        assertThat(plagiarismComparisonRepository.findByIdWithSubmissionsStudentsElseThrow(plagiarismComparison1.getId()).getStatus()).isEqualTo(DENIED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testUpdatePlagiarismComparisonStatus_deniedWithCaseOfOneSubmission_deletesTheCase() throws Exception {
        createCaseForFirstSubmission(true);

        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/status", new PlagiarismComparisonStatusDTO(DENIED),
                HttpStatus.OK);

        assertThat(plagiarismComparisonRepository.findByIdWithSubmissionsStudentsElseThrow(plagiarismComparison1.getId()).getStatus()).isEqualTo(DENIED);
        assertThat(plagiarismCaseRepository.findByStudentLoginAndExerciseIdWithPlagiarismSubmissions(TEST_PREFIX + "student1", textExercise.getId()))
                .as("the case without a verdict and without submissions is deleted").isEmpty();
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
    void testGetPlagiarismComparisonsForSplitView_studentNotYetCommunicated_notFound() throws Exception {
        createCaseForFirstSubmission(false);
        request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/for-split-view", HttpStatus.NOT_FOUND,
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
    void testGetPlagiarismComparisonsForSplitView_studentWithNullSubmissionLogin_notFound() throws Exception {
        createCaseForFirstSubmission(true);
        plagiarismComparison1.getSubmissionA().setStudentLogin(null);
        plagiarismComparison1 = plagiarismComparisonRepository.save(plagiarismComparison1);

        request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/for-split-view", HttpStatus.NOT_FOUND,
                plagiarismComparison1.getClass());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void testGetPlagiarismComparisonsForSplitView_studentNonexistentComparison_notFound() throws Exception {
        // the same answer as for a comparison of other students, so the existence of a comparison is not revealed
        request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + Long.MAX_VALUE + "/for-split-view", HttpStatus.NOT_FOUND,
                PlagiarismComparisonDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void testGetPlagiarismComparisonsForSplitView_studentComparisonOfOtherCourse_notFound() throws Exception {
        var otherComparison = createComparisonInAnotherCourse();

        request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + otherComparison.getId() + "/for-split-view", HttpStatus.NOT_FOUND,
                PlagiarismComparisonDTO.class);
    }

    private PlagiarismComparison createComparisonInAnotherCourse() {
        var otherCourse = textExerciseUtilService.addEnrolledCourseWithOneFinishedTextExercise(TEST_PREFIX);
        var otherTextExercise = textExerciseRepository.findByCourseIdWithCategories(otherCourse.getId()).getFirst();
        var otherComparison = new PlagiarismComparison();
        otherComparison.setPlagiarismResult(textExerciseUtilService.createPlagiarismResultForExercise(otherTextExercise));
        otherComparison.setStatus(CONFIRMED);
        var submissionA = new PlagiarismSubmission();
        submissionA.setStudentLogin(TEST_PREFIX + "student1");
        var submissionB = new PlagiarismSubmission();
        submissionB.setStudentLogin(TEST_PREFIX + "student2");
        otherComparison.setSubmissionA(submissionA);
        otherComparison.setSubmissionB(submissionB);
        return plagiarismComparisonRepository.save(otherComparison);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void testGetPlagiarismComparisonsForSplitView_student_notFound() throws Exception {
        request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/for-split-view", HttpStatus.NOT_FOUND,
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
        assertThat(plagiarismSubmissionRepository.findAllById(List.of(plagiarismComparison2.getSubmissionA().getId(), plagiarismComparison2.getSubmissionB().getId()))).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeletePlagiarismComparisons_instructor_deleteAll() throws Exception {
        var otherComparison = createComparisonInAnotherCourse();
        var sides = List.of(plagiarismComparison1.getSubmissionA(), plagiarismComparison1.getSubmissionB(), plagiarismComparison2.getSubmissionA(),
                plagiarismComparison2.getSubmissionB());
        for (var side : sides) {
            side.setElements(List.of(createSubmissionElement(side, 1)));
        }
        plagiarismSubmissionRepository.saveAllAndFlush(sides);
        for (var side : sides) {
            assertThat(countElements(side.getId())).isOne();
        }
        // Only the second comparison has a match. Count the collection rows directly so a missing parent cannot hide them.
        String matches = "SELECT COUNT(*) FROM plagiarism_comparison_matches WHERE plagiarism_comparison_id = ?";
        String bins = "SELECT COUNT(*) FROM plagiarism_result_similarity_distribution WHERE plagiarism_result_id = ?";
        assertThat(jdbcTemplate.queryForObject(matches, Integer.class, plagiarismComparison2.getId())).isOne();
        assertThat(jdbcTemplate.queryForObject(bins, Integer.class, textPlagiarismResult.getId())).isPositive();

        request.delete("/api/plagiarism/exercises/" + textExercise.getId() + "/plagiarism-results/" + textPlagiarismResult.getId() + "/plagiarism-comparisons?deleteAll=true",
                HttpStatus.OK);

        assertThat(plagiarismResultRepository.existsById(textPlagiarismResult.getId())).isFalse();
        assertThat(plagiarismComparisonRepository.existsById(plagiarismComparison1.getId())).isFalse();
        assertThat(plagiarismComparisonRepository.existsById(plagiarismComparison2.getId())).isFalse();
        assertThat(jdbcTemplate.queryForObject(matches, Integer.class, plagiarismComparison2.getId())).isZero();
        assertThat(jdbcTemplate.queryForObject(bins, Integer.class, textPlagiarismResult.getId())).isZero();
        for (var side : sides) {
            assertThat(plagiarismSubmissionRepository.existsById(side.getId())).isFalse();
            assertThat(countElements(side.getId())).isZero();
            assertThat(submissionRepository.existsById(side.getSubmissionId())).isTrue();
        }
        assertThat(plagiarismComparisonRepository.existsById(otherComparison.getId())).isTrue();
        assertThat(plagiarismSubmissionRepository.existsById(otherComparison.getSubmissionA().getId())).isTrue();
        assertThat(plagiarismSubmissionRepository.existsById(otherComparison.getSubmissionB().getId())).isTrue();
    }

    private int countElements(long plagiarismSubmissionId) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM plagiarism_submission_element WHERE plagiarism_submission_id = ?", Integer.class, plagiarismSubmissionId);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeletePlagiarismComparisons_olderResult_keepsTheEvidenceOfAVerdict() throws Exception {
        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/status",
                new PlagiarismComparisonStatusDTO(CONFIRMED), HttpStatus.OK);
        var plagiarismCase = plagiarismCaseRepository.findByStudentLoginAndExerciseIdWithPlagiarismSubmissions(TEST_PREFIX + "student1", textExercise.getId()).orElseThrow();
        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        Post post = new Post();
        post.setAuthor(instructor);
        post.setContent("Content");
        post.setVisibleForStudents(true);
        post.setPlagiarismCase(plagiarismCase);
        postRepository.save(post);
        plagiarismCaseRepository.setVerdictIfAbsent(plagiarismCase.getId(), PlagiarismVerdict.POINT_DEDUCTION, null, 30, ZonedDateTime.now(), instructor);
        var newerResult = textExerciseUtilService.createPlagiarismResultForExercise(textExercise);

        request.delete("/api/plagiarism/exercises/" + textExercise.getId() + "/plagiarism-results/" + newerResult.getId() + "/plagiarism-comparisons?deleteAll=false",
                HttpStatus.OK);

        assertThat(plagiarismComparisonRepository.findById(plagiarismComparison1.getId())).as("the comparison is the evidence for the verdict").isPresent();
        assertThat(plagiarismComparisonRepository.findById(plagiarismComparison2.getId())).as("the other comparison of the older result is deleted").isEmpty();
        assertThat(plagiarismResultRepository.findById(textPlagiarismResult.getId())).as("the older result is kept as an archive of the evidence").isPresent();
        assertThat(plagiarismResultRepository.findFirstByExerciseIdOrderByLastModifiedDateDesc(textExercise.getId())).map(PlagiarismResult::getId)
                .as("the archive does not become the latest result").contains(newerResult.getId());
        assertThat(plagiarismCaseRepository.findByIdWithPlagiarismSubmissionsElseThrow(plagiarismCase.getId()).getPlagiarismSubmissions())
                .as("the case with the verdict keeps its submission").hasSize(1);
        var caseWithoutVerdict = plagiarismCaseRepository.findByStudentLoginAndExerciseIdWithPlagiarismSubmissions(TEST_PREFIX + "student2", textExercise.getId()).orElseThrow();
        assertThat(caseWithoutVerdict.getPlagiarismSubmissions()).as("the kept comparison does not keep the case of the other student alive").isEmpty();
        assertThat(request.get("/api/plagiarism/exercises/" + textExercise.getId() + "/potential-plagiarism-count", HttpStatus.OK, Long.class))
                .as("only the latest result is counted").isZero();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSaveVerdict_caseWhoseComparisonWasReset_conflict() throws Exception {
        var plagiarismCase = confirmComparisonAndNotifyStudent1();
        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/status", new PlagiarismComparisonStatusDTO(NONE),
                HttpStatus.OK);

        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase.getId() + "/verdict",
                new PlagiarismVerdictRequestDTO(PlagiarismVerdict.PLAGIARISM, null, 0), HttpStatus.CONFLICT);

        assertThat(plagiarismCaseRepository.findByIdElseThrow(plagiarismCase.getId()).getVerdict()).as("a verdict needs a confirmed comparison as evidence").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSaveVerdict_caseWhoseComparisonANewerCheckRemoved_conflict() throws Exception {
        var plagiarismCase = confirmComparisonAndNotifyStudent1();
        var newerResult = textExerciseUtilService.createPlagiarismResultForExercise(textExercise);
        request.delete("/api/plagiarism/exercises/" + textExercise.getId() + "/plagiarism-results/" + newerResult.getId() + "/plagiarism-comparisons?deleteAll=false",
                HttpStatus.OK);

        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase.getId() + "/verdict",
                new PlagiarismVerdictRequestDTO(PlagiarismVerdict.PLAGIARISM, null, 0), HttpStatus.CONFLICT);

        assertThat(plagiarismCaseRepository.findByIdElseThrow(plagiarismCase.getId()).getVerdict()).as("a verdict needs a comparison as evidence").isNull();
    }

    private PlagiarismCase confirmComparisonAndNotifyStudent1() throws Exception {
        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/status",
                new PlagiarismComparisonStatusDTO(CONFIRMED), HttpStatus.OK);
        var plagiarismCase = plagiarismCaseRepository.findByStudentLoginAndExerciseIdWithPlagiarismSubmissions(TEST_PREFIX + "student1", textExercise.getId()).orElseThrow();
        Post post = new Post();
        post.setAuthor(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"));
        post.setContent("Content");
        post.setVisibleForStudents(true);
        post.setPlagiarismCase(plagiarismCase);
        postRepository.save(post);
        return plagiarismCase;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeletePlagiarismComparisons_olderResultWithoutVerdicts_isDeleted() throws Exception {
        var newerResult = textExerciseUtilService.createPlagiarismResultForExercise(textExercise);

        request.delete("/api/plagiarism/exercises/" + textExercise.getId() + "/plagiarism-results/" + newerResult.getId() + "/plagiarism-comparisons?deleteAll=false",
                HttpStatus.OK);

        assertThat(plagiarismResultRepository.findById(textPlagiarismResult.getId())).isEmpty();
        assertThat(plagiarismComparisonRepository.findById(plagiarismComparison1.getId())).isEmpty();
        assertThat(plagiarismResultRepository.findById(newerResult.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeletePlagiarismComparisons_resultThatIsNoLongerTheLatest_keepsTheLatest() throws Exception {
        var newerResult = textExerciseUtilService.createPlagiarismResultForExercise(textExercise);

        request.delete("/api/plagiarism/exercises/" + textExercise.getId() + "/plagiarism-results/" + textPlagiarismResult.getId() + "/plagiarism-comparisons?deleteAll=false",
                HttpStatus.OK);

        assertThat(plagiarismResultRepository.findById(newerResult.getId())).as("a clean-up from an outdated view does not delete the latest result").isPresent();
        assertThat(plagiarismResultRepository.findById(textPlagiarismResult.getId())).isPresent();
    }

    @Test
    void testFindComparedCommitHashes_onlyFromTheComparisonsOfTheCaseOfTheStudent() {
        var participationId = plagiarismComparison1.getSubmissionB().getSubmissionId();
        var hashOfTheEarlierComparison = "a".repeat(40);
        var hashOfTheLaterComparison = "b".repeat(40);
        var hashOfAComparisonOutsideTheCase = "c".repeat(40);
        var plagiarismCase = new PlagiarismCase();
        plagiarismCase.setExercise(textExercise);
        plagiarismCase.setStudent(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        plagiarismCase = plagiarismCaseRepository.save(plagiarismCase);
        var earlierComparison = plagiarismComparisonRepository.findByIdWithSubmissionsStudentsElseThrow(plagiarismComparison1.getId());
        var submissionOfTheStudent = earlierComparison.getSubmissionA();
        submissionOfTheStudent.setPlagiarismCase(plagiarismCase);
        plagiarismSubmissionRepository.save(submissionOfTheStudent);
        var earlierComparedSubmission = earlierComparison.getSubmissionB();
        earlierComparedSubmission.setCommitHash(hashOfTheEarlierComparison);
        earlierComparedSubmission = plagiarismSubmissionRepository.save(earlierComparedSubmission);
        // a later check added a comparison of the same pair to the case, and another one that is not part of the case
        saveComparisonOfStudent1With(participationId, hashOfTheLaterComparison, plagiarismCase);
        saveComparisonOfStudent1With(participationId, hashOfAComparisonOutsideTheCase, null);

        assertThat(plagiarismSubmissionRepository.findComparedCommitHashes(textExercise.getId(), participationId, TEST_PREFIX + "student1", earlierComparedSubmission.getId(),
                Pageable.ofSize(1))).as("the state of the comparison the student looks at").containsExactly(hashOfTheEarlierComparison);
        assertThat(plagiarismSubmissionRepository.findComparedCommitHashes(textExercise.getId(), participationId, TEST_PREFIX + "student1", null, Pageable.ofSize(1)))
                .as("without a comparison, the newest state of the case").containsExactly(hashOfTheLaterComparison);
        assertThat(plagiarismSubmissionRepository.findComparisonCreatedDates(textExercise.getId(), participationId, TEST_PREFIX + "student1", earlierComparedSubmission.getId(),
                Pageable.ofSize(10))).as("only the result of the comparison the student looks at").hasSize(1);
        assertThat(plagiarismSubmissionRepository.findComparedCommitHashes(textExercise.getId(), participationId, TEST_PREFIX + "student3", null, Pageable.ofSize(1)))
                .as("a student without a case in these comparisons gets no state").isEmpty();
        plagiarismComparisonRepository.updatePlagiarismComparisonStatus(earlierComparison.getId(), DENIED);
        assertThat(plagiarismSubmissionRepository.findComparedCommitHashes(textExercise.getId(), participationId, TEST_PREFIX + "student1", earlierComparedSubmission.getId(),
                Pageable.ofSize(1))).as("a denied comparison that is still linked to the case shows no state").isEmpty();
    }

    private void saveComparisonOfStudent1With(long participationId, String commitHash, PlagiarismCase plagiarismCase) {
        var comparison = new PlagiarismComparison();
        comparison.setPlagiarismResult(textExerciseUtilService.createPlagiarismResultForExercise(textExercise));
        comparison.setStatus(plagiarismCase == null ? NONE : CONFIRMED);
        var ownSubmission = new PlagiarismSubmission();
        ownSubmission.setStudentLogin(TEST_PREFIX + "student1");
        ownSubmission.setSubmissionId(plagiarismComparison1.getSubmissionA().getSubmissionId());
        ownSubmission.setPlagiarismCase(plagiarismCase);
        var otherSubmission = new PlagiarismSubmission();
        otherSubmission.setStudentLogin(TEST_PREFIX + "student2");
        otherSubmission.setSubmissionId(participationId);
        otherSubmission.setCommitHash(commitHash);
        comparison.setSubmissionA(ownSubmission);
        comparison.setSubmissionB(otherSubmission);
        plagiarismComparisonRepository.save(comparison);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testNumberOfPlagiarismResultsForExercise_instructor_correct() throws Exception {
        var results = request.get("/api/plagiarism/exercises/" + textExercise.getId() + "/potential-plagiarism-count", HttpStatus.OK, Long.class);
        assertThat(results).isEqualTo(4);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testGetPlagiarismResult_containsSubmissionsMatchesAndStatistics() throws Exception {
        var response = request.get("/api/text/text-exercises/" + textExercise.getId() + "/plagiarism-result", HttpStatus.OK, PlagiarismResultDTO.class);

        assertThat(response.plagiarismResult().id()).isEqualTo(textPlagiarismResult.getId());
        assertThat(response.plagiarismResultStats().numberOfDetectedSubmissions()).as("student2 is part of both comparisons").isEqualTo(3);
        assertThat(response.plagiarismResult().comparisons()).hasSize(2);
        var comparison = response.plagiarismResult().comparisons().stream().filter(candidate -> candidate.id().equals(plagiarismComparison2.getId())).findFirst().orElseThrow();
        assertThat(comparison.submissionA().studentLogin()).isEqualTo(TEST_PREFIX + "student2");
        assertThat(comparison.submissionB().studentLogin()).isEqualTo(TEST_PREFIX + "student3");
        assertThat(comparison.matches()).containsExactly(new PlagiarismMatchDTO(1, 2, 3));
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

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testUpdatePlagiarismComparisonStatus_comparisonOfOtherCourse_badRequestWithoutChanges() throws Exception {
        long otherCourseId = courseUtilService.createEnrolledCourse(TEST_PREFIX).getId();

        request.put("/api/plagiarism/courses/" + otherCourseId + "/plagiarism-comparisons/" + plagiarismComparison2.getId() + "/status",
                new PlagiarismComparisonStatusDTO(CONFIRMED), HttpStatus.BAD_REQUEST);

        assertThat(plagiarismComparisonRepository.findById(plagiarismComparison2.getId()).orElseThrow().getStatus()).isEqualTo(NONE);
        assertThat(plagiarismCaseRepository.findByStudentLoginAndExerciseIdWithPlagiarismSubmissions(TEST_PREFIX + "student3", textExercise.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testGetPlagiarismComparisonsForSplitView_comparisonOfOtherCourse_badRequest() throws Exception {
        long otherCourseId = courseUtilService.createEnrolledCourse(TEST_PREFIX).getId();

        request.performMvcRequest(get("/api/plagiarism/courses/" + otherCourseId + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/for-split-view"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("idMismatch"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testGetPlagiarismComparisonsForSplitView_studentOfTheSecondSubmission_seesItsOwnSideAsTheSecondOne() throws Exception {
        var plagiarismCase = new PlagiarismCase();
        plagiarismCase.setExercise(textExercise);
        plagiarismCase.setStudent(userUtilService.getUserByLogin(TEST_PREFIX + "student2"));
        plagiarismCase = plagiarismCaseRepository.save(plagiarismCase);
        plagiarismComparison1.getSubmissionB().setPlagiarismCase(plagiarismCase);
        plagiarismComparison1 = plagiarismComparisonRepository.save(plagiarismComparison1);
        Post post = new Post();
        post.setAuthor(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"));
        post.setContent("Content");
        post.setVisibleForStudents(true);
        post.setPlagiarismCase(plagiarismCase);
        postRepository.save(post);

        var comparison = request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/for-split-view", HttpStatus.OK,
                PlagiarismComparisonDTO.class);

        assertThat(comparison.submissionA().studentLogin()).isEqualTo("Other submission");
        assertThat(comparison.submissionB().studentLogin()).isEqualTo("Your submission");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetPlagiarismComparisonsForSplitView_studentOfTheFirstSubmission_seesItsOwnSideAsTheFirstOne() throws Exception {
        createCaseForFirstSubmission(true);

        var comparison = request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + plagiarismComparison1.getId() + "/for-split-view", HttpStatus.OK,
                PlagiarismComparisonDTO.class);

        assertThat(comparison.submissionA().studentLogin()).isEqualTo("Your submission");
        assertThat(comparison.submissionB().studentLogin()).isEqualTo("Other submission");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testNumberOfPlagiarismResultsForExercise_skipsSubmissionsOfDeletedUsers() throws Exception {
        var student3 = userUtilService.getUserByLogin(TEST_PREFIX + "student3");
        student3.setDeleted(true);
        userTestRepository.save(student3);
        try {
            var results = request.get("/api/plagiarism/exercises/" + textExercise.getId() + "/potential-plagiarism-count", HttpStatus.OK, Long.class);
            assertThat(results).as("the submission of the deleted student3 in the second comparison does not count").isEqualTo(3);
        }
        finally {
            student3.setDeleted(false);
            userTestRepository.save(student3);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testNumberOfPlagiarismResultsForExercise_programmingExercise_countsByParticipation() throws Exception {
        var programmingCourse = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
        var programmingExercise = ExerciseUtilService.getFirstExerciseWithType(programmingCourse, ProgrammingExercise.class);
        // plagiarism submissions of programming exercises contain the id of the participation
        long participationId = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student1").getId();
        long participationIdOfDeletedUser = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student3").getId();
        saveUnrelatedSubmissionsUpTo(participationIdOfDeletedUser);
        var comparison = new PlagiarismComparison();
        comparison.setPlagiarismResult(textExerciseUtilService.createPlagiarismResultForExercise(programmingExercise));
        comparison.setStatus(NONE);
        comparison.setSubmissionA(plagiarismSubmission(TEST_PREFIX + "student1", participationId));
        comparison.setSubmissionB(plagiarismSubmission(TEST_PREFIX + "student3", participationIdOfDeletedUser));
        plagiarismComparisonRepository.save(comparison);
        String url = "/api/plagiarism/exercises/" + programmingExercise.getId() + "/potential-plagiarism-count";

        assertThat(request.get(url, HttpStatus.OK, Long.class)).isEqualTo(2);

        var student3 = userUtilService.getUserByLogin(TEST_PREFIX + "student3");
        student3.setDeleted(true);
        userTestRepository.save(student3);
        try {
            assertThat(request.get(url, HttpStatus.OK, Long.class)).as("a submission of another student that has the id of the participation does not count").isEqualTo(1);
        }
        finally {
            student3.setDeleted(false);
            userTestRepository.save(student3);
        }
    }

    /** Saves text submissions of student2 until their ids reach the given id, so that a submission with this id exists that has nothing to do with the participation. */
    private void saveUnrelatedSubmissionsUpTo(long id) {
        var submission = participationUtilService.addSubmission(textExercise, ParticipationFactory.generateTextSubmission("", Language.GERMAN, true), TEST_PREFIX + "student2");
        while (submission.getId() < id) {
            var next = ParticipationFactory.generateTextSubmission("", Language.GERMAN, true);
            next.setParticipation(submission.getParticipation());
            submission = submissionRepository.save(next);
        }
    }

    private static PlagiarismSubmission plagiarismSubmission(String login, long submissionId) {
        var submission = new PlagiarismSubmission();
        submission.setStudentLogin(login);
        submission.setSubmissionId(submissionId);
        return submission;
    }
}
