package de.tum.cit.aet.artemis.plagiarism;

import static de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict.NO_PLAGIARISM;
import static de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict.POINT_DEDUCTION;
import static de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict.WARNING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.dto.PostResponseDTO;
import de.tum.cit.aet.artemis.communication.test_repository.PostTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.team.TeamUtilService;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.plagiarism.api.PlagiarismCaseApi;
import de.tum.cit.aet.artemis.plagiarism.api.dtos.PlagiarismCaseScoreDTO;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismComparison;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismResult;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismSubmission;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseDetailDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseInfoDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseOverviewDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseVerdictResponseDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismVerdictRequestDTO;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismCaseRepository;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismComparisonRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class PlagiarismCaseIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "plagiarismcaseintegration";

    /** Instructor not enrolled in the test course; exercises the wrong-course branch. */
    private static final String OTHER_PREFIX = "plagiarismcaseother";

    @Autowired
    private PlagiarismCaseRepository plagiarismCaseRepository;

    @Autowired
    private PlagiarismCaseApi plagiarismCaseApi;

    @Autowired
    private PostTestRepository postRepository;

    @Autowired
    private PlagiarismComparisonRepository plagiarismComparisonRepository;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private TeamUtilService teamUtilService;

    private Course course;

    private TextExercise textExercise;

    private TextExercise examTextExercise;

    private PlagiarismCase plagiarismCase1;

    private List<PlagiarismCase> coursePlagiarismCases;

    private List<PlagiarismCase> examPlagiarismCases;

    @BeforeEach
    void initTestCase() {
        // Per case, we have always 2 students
        int numberOfPlagiarismCases = 5;
        userUtilService.addUsers(TEST_PREFIX, numberOfPlagiarismCases * 2, 1, 1, 1);
        userUtilService.addUsers(OTHER_PREFIX, 0, 0, 0, 1); // outsider instructor — never enrolled in course
        course = textExerciseUtilService.addEnrolledCourseWithOneFinishedTextExercise(TEST_PREFIX);

        // We need at least 3 cases
        textExercise = ExerciseUtilService.getFirstExerciseWithType(course, TextExercise.class);
        coursePlagiarismCases = createPlagiarismCases(numberOfPlagiarismCases, textExercise);
        plagiarismCase1 = coursePlagiarismCases.getFirst();

        examTextExercise = examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(TEST_PREFIX);
        examPlagiarismCases = createPlagiarismCases(2, examTextExercise);
    }

    /***
     * Create a given amount of plagiarism cases
     *
     * @param numberOfPlagiarismCases The required number of cases
     * @return The list of generated plagiarism cases
     */
    private List<PlagiarismCase> createPlagiarismCases(int numberOfPlagiarismCases, Exercise exercise) {
        var plagiarismCasesList = new ArrayList<PlagiarismCase>();

        for (int i = 0; i < numberOfPlagiarismCases; i++) {
            PlagiarismCase plagiarismCase = new PlagiarismCase();
            User student = userUtilService.getUserByLogin(TEST_PREFIX + "student" + (i + 1));
            PlagiarismResult textPlagiarismResult = textExerciseUtilService.createPlagiarismResultForExercise(exercise);
            var plagiarismComparison = new PlagiarismComparison();

            PlagiarismSubmission plagiarismSubmission1 = new PlagiarismSubmission();
            PlagiarismSubmission plagiarismSubmission2 = new PlagiarismSubmission();

            plagiarismCase.setExercise(exercise);
            plagiarismCase.setStudent(student);
            plagiarismCase = plagiarismCaseRepository.save(plagiarismCase);

            plagiarismComparison.setPlagiarismResult(textPlagiarismResult);
            // submissions are only added to cases through confirmed comparisons
            plagiarismComparison.setStatus(PlagiarismStatus.CONFIRMED);
            plagiarismSubmission1.setStudentLogin(TEST_PREFIX + "student" + (i + 1));
            plagiarismSubmission1.setPlagiarismCase(plagiarismCase);
            plagiarismSubmission2.setStudentLogin(TEST_PREFIX + "student" + (i + 2));
            plagiarismSubmission2.setPlagiarismCase(plagiarismCase);
            plagiarismComparison.setSubmissionA(plagiarismSubmission1);
            plagiarismComparison.setSubmissionB(plagiarismSubmission2);
            plagiarismComparisonRepository.save(plagiarismComparison);
            plagiarismCasesList.add(plagiarismCase);
        }

        return plagiarismCasesList;
    }

    /**
     * The exam plagiarism case overview of the test exam, whose course enrolls the users of this test with the same roles as the course of the course exercise.
     */
    private String examPlagiarismCasesForInstructorUrl() {
        return "/api/plagiarism/courses/" + examTextExercise.getCourseViaExerciseGroupOrCourseMember().getId() + "/exams/" + examTextExercise.getExerciseGroup().getExam().getId()
                + "/plagiarism-cases/for-instructor";
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetPlagiarismCasesForCourseForInstructor_forbidden_student() throws Exception {
        request.getList("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/for-instructor", HttpStatus.FORBIDDEN, PlagiarismCaseOverviewDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetPlagiarismCasesForCourseForInstructor_forbidden_tutor() throws Exception {
        request.getList("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/for-instructor", HttpStatus.FORBIDDEN, PlagiarismCaseOverviewDTO.class);

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testGetPlagiarismCasesForCourseForInstructor_forbidden_editor() throws Exception {
        request.getList("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/for-instructor", HttpStatus.FORBIDDEN, PlagiarismCaseOverviewDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetPlagiarismCasesForCourseScores() throws Exception {
        plagiarismCase1.setVerdict(POINT_DEDUCTION);
        plagiarismCase1.setVerdictPointDeduction(25);
        plagiarismCaseRepository.save(plagiarismCase1);
        User student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        User student6 = userUtilService.getUserByLogin(TEST_PREFIX + "student6");
        User student7 = userUtilService.getUserByLogin(TEST_PREFIX + "student7");
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        var teamPlagiarismCase = new PlagiarismCase();
        teamPlagiarismCase.setExercise(textExercise);
        teamPlagiarismCase.setTeam(teamUtilService.createTeam(Set.of(student6, student7), tutor, textExercise, "pteam"));
        teamPlagiarismCase.setVerdict(PlagiarismVerdict.PLAGIARISM);
        plagiarismCaseRepository.save(teamPlagiarismCase);
        var emptyTeamPlagiarismCase = new PlagiarismCase();
        emptyTeamPlagiarismCase.setExercise(textExercise);
        emptyTeamPlagiarismCase.setTeam(teamUtilService.createTeam(Set.of(), tutor, textExercise, "eteam"));
        plagiarismCaseRepository.save(emptyTeamPlagiarismCase);

        var plagiarismCases = request.getList("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/for-scores", HttpStatus.OK, PlagiarismCaseScoreDTO.class);

        // the five individual cases of the course and one entry per member of the team, without the team that has no members and without the exam cases
        assertThat(plagiarismCases).as("should resolve team cases to their members").hasSize(7);
        assertThat(plagiarismCases).filteredOn(plagiarismCase -> plagiarismCase.verdict() == null).hasSize(4);
        assertThat(plagiarismCases).contains(new PlagiarismCaseScoreDTO(student1.getId(), textExercise.getId(), POINT_DEDUCTION, 25),
                new PlagiarismCaseScoreDTO(student6.getId(), textExercise.getId(), PlagiarismVerdict.PLAGIARISM, 0),
                new PlagiarismCaseScoreDTO(student7.getId(), textExercise.getId(), PlagiarismVerdict.PLAGIARISM, 0));
    }

    @Test
    void plagiarismMappingForExamContainsTheCasesOfStudentsAndTeamMembers() {
        var examCase = examPlagiarismCases.getFirst();
        examCase.setVerdict(POINT_DEDUCTION);
        examCase.setVerdictPointDeduction(25);
        plagiarismCaseRepository.save(examCase);
        long examId = examTextExercise.getExerciseGroup().getExam().getId();
        long exerciseId = examTextExercise.getId();
        User student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        User student2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        User student6 = userUtilService.getUserByLogin(TEST_PREFIX + "student6");
        User student7 = userUtilService.getUserByLogin(TEST_PREFIX + "student7");
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        var teamCase = new PlagiarismCase();
        teamCase.setExercise(examTextExercise);
        teamCase.setTeam(teamUtilService.createTeam(Set.of(student6, student7), tutor, examTextExercise, "xpteam"));
        teamCase.setVerdict(PlagiarismVerdict.PLAGIARISM);
        plagiarismCaseRepository.save(teamCase);
        var emptyTeamCase = new PlagiarismCase();
        emptyTeamCase.setExercise(examTextExercise);
        emptyTeamCase.setTeam(teamUtilService.createTeam(Set.of(), tutor, examTextExercise, "xeteam"));
        plagiarismCaseRepository.save(emptyTeamCase);

        var mappingOfExam = plagiarismCaseApi.getPlagiarismMappingForExam(examId);
        var mappingOfTwoStudents = plagiarismCaseApi.getPlagiarismMappingForExamStudents(examId, Set.of(student1.getId(), student6.getId()));

        assertThat(mappingOfExam.studentIdToExerciseIdToPlagiarismCaseMap()).as("neither the team without members nor the course cases").containsOnlyKeys(student1.getId(),
                student2.getId(), student6.getId(), student7.getId());
        assertThat(mappingOfExam.getPlagiarismCasesForStudent(student1.getId())).containsOnlyKeys(exerciseId);
        assertThat(mappingOfExam.getPlagiarismCase(student1.getId(), exerciseId)).isEqualTo(new PlagiarismCaseScoreDTO(student1.getId(), exerciseId, POINT_DEDUCTION, 25));
        assertThat(mappingOfExam.studentHasVerdict(student6.getId(), PlagiarismVerdict.PLAGIARISM)).isTrue();
        assertThat(mappingOfExam.studentHasVerdict(student7.getId(), PlagiarismVerdict.PLAGIARISM)).isTrue();
        assertThat(mappingOfTwoStudents.studentIdToExerciseIdToPlagiarismCaseMap()).as("only the requested students").containsOnlyKeys(student1.getId(), student6.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetPlagiarismCasesForCourseScores_forbidden_tutor() throws Exception {
        request.getList("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/for-scores", HttpStatus.FORBIDDEN, PlagiarismCaseScoreDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetPlagiarismCasesForCourseForInstructor() throws Exception {
        var plagiarismCasesResponse = request.getList("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/for-instructor", HttpStatus.OK,
                PlagiarismCaseOverviewDTO.class);
        assertThat(plagiarismCasesResponse).as("should get course plagiarism cases for instructor").extracting(PlagiarismCaseOverviewDTO::id)
                .containsExactlyInAnyOrderElementsOf(coursePlagiarismCases.stream().map(PlagiarismCase::getId).toList());
        assertThat(plagiarismCasesResponse).allSatisfy(plagiarismCase -> {
            assertThat(plagiarismCase.plagiarismSubmissionCount()).as("should include the number of submissions").isEqualTo(2);
            assertThat(plagiarismCase.exercise().id()).as("should include exercise summary").isEqualTo(textExercise.getId());
            assertThat(plagiarismCase.student().visibleRegistrationNumber()).as("should not expose hidden registration numbers").isNull();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetPlagiarismCasesForCourseScores_forbidden_student() throws Exception {
        request.getList("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/for-scores", HttpStatus.FORBIDDEN, PlagiarismCaseScoreDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testGetPlagiarismCasesForCourseScores_forbidden_editor() throws Exception {
        request.getList("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/for-scores", HttpStatus.FORBIDDEN, PlagiarismCaseScoreDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetPlagiarismCaseForInstructor_forbidden_student() throws Exception {
        request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/for-instructor", HttpStatus.FORBIDDEN,
                PlagiarismCaseDetailDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetPlagiarismCaseForInstructor_forbidden_tutor() throws Exception {
        request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/for-instructor", HttpStatus.FORBIDDEN,
                PlagiarismCaseDetailDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testGetPlagiarismCaseForInstructor_forbidden_editor() throws Exception {
        request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/for-instructor", HttpStatus.FORBIDDEN,
                PlagiarismCaseDetailDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetPlagiarismCaseForInstructor() throws Exception {
        var plagiarismCase = request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/for-instructor", HttpStatus.OK,
                PlagiarismCaseDetailDTO.class);
        assertThat(plagiarismCase.id()).as("should get plagiarism case for instructor").isEqualTo(plagiarismCase1.getId());
        assertThat(plagiarismCase.plagiarismSubmissions()).as("should include plagiarism submissions").hasSize(2);
        assertThat(plagiarismCase.plagiarismSubmissions().getFirst().plagiarismComparison()).as("should include comparison summaries").isNotNull();
        assertThat(plagiarismCase.student().visibleRegistrationNumber()).as("should not expose hidden registration numbers").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetPlagiarismCaseForInstructor_wrongCourse() throws Exception {
        var examPlagiarismCase = examPlagiarismCases.getFirst();
        assertThat(examTextExercise.getCourseViaExerciseGroupOrCourseMember().getId()).isNotEqualTo(course.getId());

        request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + examPlagiarismCase.getId() + "/for-instructor", HttpStatus.CONFLICT,
                PlagiarismCaseDetailDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetPlagiarismCasesForExamForInstructor_forbidden_student() throws Exception {
        request.getList(examPlagiarismCasesForInstructorUrl(), HttpStatus.FORBIDDEN, PlagiarismCaseOverviewDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetPlagiarismCasesForExamForInstructor_forbidden_tutor() throws Exception {
        request.getList(examPlagiarismCasesForInstructorUrl(), HttpStatus.FORBIDDEN, PlagiarismCaseOverviewDTO.class);

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testGetPlagiarismCasesForExamForInstructor_forbidden_editor() throws Exception {
        request.getList(examPlagiarismCasesForInstructorUrl(), HttpStatus.FORBIDDEN, PlagiarismCaseOverviewDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetPlagiarismCasesForExamForInstructor() throws Exception {
        Course examCourse = examTextExercise.getCourseViaExerciseGroupOrCourseMember();
        Exam exam = examTextExercise.getExerciseGroup().getExam();
        var plagiarismCasesResponse = request.getList("/api/plagiarism/courses/" + examCourse.getId() + "/exams/" + exam.getId() + "/plagiarism-cases/for-instructor",
                HttpStatus.OK, PlagiarismCaseOverviewDTO.class);
        assertThat(plagiarismCasesResponse).as("should get exam plagiarism cases for instructor").extracting(PlagiarismCaseOverviewDTO::id)
                .containsExactlyInAnyOrderElementsOf(examPlagiarismCases.stream().map(PlagiarismCase::getId).toList());
        assertThat(plagiarismCasesResponse).allSatisfy(plagiarismCase -> {
            assertThat(plagiarismCase.exercise().examId()).as("should include exam summary").isEqualTo(exam.getId());
            assertThat(plagiarismCase.student().visibleRegistrationNumber()).as("should not expose hidden registration numbers").isNull();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetPlagiarismCasesForExamForInstructor_wrongCourse() throws Exception {
        Course examCourse = examTextExercise.getCourseViaExerciseGroupOrCourseMember();
        Exam exam = examTextExercise.getExerciseGroup().getExam();

        assertThat(examCourse.getId()).isNotEqualTo(course.getId());

        request.getList("/api/plagiarism/courses/" + course.getId() + "/exams/" + exam.getId() + "/plagiarism-cases/for-instructor", HttpStatus.CONFLICT,
                PlagiarismCaseOverviewDTO.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void examPlagiarismCasesRejectForeignExamRegardlessOfCases(boolean hasCases) throws Exception {
        Course foreignCourse = examTextExercise.getCourseViaExerciseGroupOrCourseMember();
        userUtilService.unenrollUserFromCourse(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"), foreignCourse);
        Exam foreignExam = hasCases ? examTextExercise.getExerciseGroup().getExam() : examUtilService.addExam(foreignCourse);
        assertThat(foreignCourse.getId()).isNotEqualTo(course.getId());
        assertThat(plagiarismCaseRepository.findOverviewDtosByExamId(foreignExam.getId())).hasSize(hasCases ? 2 : 0);

        request.performMvcRequest(get("/api/plagiarism/courses/{courseId}/exams/{examId}/plagiarism-cases/for-instructor", course.getId(), foreignExam.getId()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.entityName").value("Exam")).andExpect(jsonPath("$.errorKey").value("cannotChangeCourseId"));
        assertThat(plagiarismCaseRepository.findOverviewDtosByExamId(foreignExam.getId())).hasSize(hasCases ? 2 : 0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void examPlagiarismCasesReturnEmptyListForOwnEmptyExam() throws Exception {
        Exam emptyExam = examUtilService.addExam(course);

        var cases = request.getList("/api/plagiarism/courses/" + course.getId() + "/exams/" + emptyExam.getId() + "/plagiarism-cases/for-instructor", HttpStatus.OK,
                PlagiarismCaseOverviewDTO.class);

        assertThat(cases).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testSavePlagiarismCaseVerdict_forbidden_student() throws Exception {
        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/verdict",
                new PlagiarismVerdictRequestDTO(NO_PLAGIARISM, "", 0), HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSavePlagiarismCaseVerdict_forbidden_tutor() throws Exception {
        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/verdict",
                new PlagiarismVerdictRequestDTO(NO_PLAGIARISM, "", 0), HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testSavePlagiarismCaseVerdict_forbidden_editor() throws Exception {
        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/verdict",
                new PlagiarismVerdictRequestDTO(NO_PLAGIARISM, "", 0), HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSavePlagiarismCaseVerdict_warning() throws Exception {
        addPost();
        var plagiarismVerdictDTO = new PlagiarismVerdictRequestDTO(WARNING, "This is a warning!", 0);
        var response = request.putWithResponseBody("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/verdict", plagiarismVerdictDTO,
                PlagiarismCaseVerdictResponseDTO.class, HttpStatus.OK);
        assertThat(response.verdict()).as("should return updated plagiarism case verdict warning").isEqualTo(PlagiarismVerdict.WARNING);
        assertThat(response.verdictMessage()).as("should return updated plagiarism case verdict message").isEqualTo("This is a warning!");
        assertThat(response.verdictBy().login()).as("the response names who determined the verdict").isEqualTo(TEST_PREFIX + "instructor1");
        assertThat(response.verdictDate()).as("the response dates the verdict").isCloseTo(ZonedDateTime.now(), within(1, ChronoUnit.MINUTES));
        var updatedPlagiarismCase = plagiarismCaseRepository.findByIdWithPlagiarismSubmissionsElseThrow(plagiarismCase1.getId());
        assertThat(updatedPlagiarismCase.getVerdict()).as("should update plagiarism case verdict warning").isEqualTo(PlagiarismVerdict.WARNING);
        assertThat(updatedPlagiarismCase.getVerdictMessage()).as("should update plagiarism case verdict message").isEqualTo("This is a warning!");
    }

    /**
     * Verifies that a verdict message of exactly 1000 characters is accepted and persisted.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSavePlagiarismCaseVerdict_messageAtMaxLength_ok() throws Exception {
        addPost();
        var plagiarismVerdictDTO = new PlagiarismVerdictRequestDTO(WARNING, "a".repeat(1000), 0);
        var response = request.putWithResponseBody("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/verdict", plagiarismVerdictDTO,
                PlagiarismCaseVerdictResponseDTO.class, HttpStatus.OK);
        assertThat(response.verdictMessage()).as("should accept a 1000-character verdict message").hasSize(1000);
        var persistedCase = request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/for-instructor", HttpStatus.OK,
                PlagiarismCaseDetailDTO.class);
        assertThat(persistedCase.verdictMessage()).as("should persist the 1000-character verdict message").hasSize(1000);
    }

    /**
     * Verifies that a verdict message exceeding 1000 characters is rejected without changing the stored verdict or message.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSavePlagiarismCaseVerdict_messageTooLong_badRequest() throws Exception {
        // Establish a valid existing verdict and message first.
        addPost();
        request.putWithResponseBody("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/verdict",
                new PlagiarismVerdictRequestDTO(WARNING, "existing message", 0), PlagiarismCaseVerdictResponseDTO.class, HttpStatus.OK);

        // An over-limit message is rejected before the controller body runs, so nothing is persisted.
        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/verdict",
                new PlagiarismVerdictRequestDTO(WARNING, "a".repeat(1001), 0), HttpStatus.BAD_REQUEST);

        var unchangedCase = request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/for-instructor", HttpStatus.OK,
                PlagiarismCaseDetailDTO.class);
        assertThat(unchangedCase.verdict()).as("verdict must stay unchanged after a rejected over-limit message").isEqualTo(PlagiarismVerdict.WARNING);
        assertThat(unchangedCase.verdictMessage()).as("verdict message must stay unchanged after a rejected over-limit message").isEqualTo("existing message");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSavePlagiarismCaseVerdict_wrongCourse() throws Exception {
        var examPlagiarismCase = examPlagiarismCases.getFirst();
        var plagiarismVerdictDTO = new PlagiarismVerdictRequestDTO(WARNING, "This is a warning!", 0);
        assertThat(examTextExercise.getCourseViaExerciseGroupOrCourseMember().getId()).isNotEqualTo(course.getId());

        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + examPlagiarismCase.getId() + "/verdict", plagiarismVerdictDTO, HttpStatus.CONFLICT);

        var unchangedPlagiarismCase = plagiarismCaseRepository.findByIdWithPlagiarismSubmissionsElseThrow(examPlagiarismCase.getId());
        assertThat(unchangedPlagiarismCase.getVerdict()).as("should not update plagiarism case verdict for a different course").isNull();
        assertThat(unchangedPlagiarismCase.getVerdictMessage()).as("should not update plagiarism case verdict message for a different course").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSavePlagiarismCaseVerdict_studentNotNotified_badRequest() throws Exception {
        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/verdict",
                new PlagiarismVerdictRequestDTO(WARNING, "warning", 0), HttpStatus.BAD_REQUEST);

        var unchangedPlagiarismCase = plagiarismCaseRepository.findByIdElseThrow(plagiarismCase1.getId());
        assertThat(unchangedPlagiarismCase.getVerdict()).as("a verdict must not be saved before the student was notified").isNull();
        verify(singleUserNotificationService, never()).notifyUserAboutPlagiarismCaseVerdict(any(), any());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSavePlagiarismCaseVerdict_secondVerdict_conflict() throws Exception {
        addPost();
        request.putWithResponseBody("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/verdict",
                new PlagiarismVerdictRequestDTO(POINT_DEDUCTION, "", 30), PlagiarismCaseVerdictResponseDTO.class, HttpStatus.OK);

        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/verdict",
                new PlagiarismVerdictRequestDTO(WARNING, "warning", 0), HttpStatus.CONFLICT);

        var unchangedPlagiarismCase = plagiarismCaseRepository.findByIdElseThrow(plagiarismCase1.getId());
        assertThat(unchangedPlagiarismCase.getVerdict()).as("the first verdict must be kept").isEqualTo(POINT_DEDUCTION);
        assertThat(unchangedPlagiarismCase.getVerdictPointDeduction()).as("the first point deduction must be kept").isEqualTo(30);
        assertThat(unchangedPlagiarismCase.getVerdictMessage()).as("the message of the rejected verdict must not be stored").isNull();
        verify(singleUserNotificationService, times(1)).notifyUserAboutPlagiarismCaseVerdict(any(), any());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSavePlagiarismCaseVerdict_sameVerdictAgain_keepsVerdictAndNotifiesAgain() throws Exception {
        addPost();
        String verdictUrl = "/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/verdict";
        request.putWithResponseBody(verdictUrl, new PlagiarismVerdictRequestDTO(WARNING, "warning", 0), PlagiarismCaseVerdictResponseDTO.class, HttpStatus.OK);
        var firstPlagiarismCase = plagiarismCaseRepository.findByIdElseThrow(plagiarismCase1.getId());
        assertThat(firstPlagiarismCase.getLastModifiedBy()).as("the bulk update must record who determined the verdict").isEqualTo(TEST_PREFIX + "instructor1");
        assertThat(firstPlagiarismCase.getLastModifiedDate()).as("the bulk update must record when the verdict was determined")
                .isCloseTo(firstPlagiarismCase.getVerdictDate().toInstant(), within(1, ChronoUnit.SECONDS));

        // the same verdict again, as after a failed notification of the student
        request.putWithResponseBody(verdictUrl, new PlagiarismVerdictRequestDTO(WARNING, "warning", 0), PlagiarismCaseVerdictResponseDTO.class, HttpStatus.OK);

        var unchangedPlagiarismCase = plagiarismCaseRepository.findByIdElseThrow(plagiarismCase1.getId());
        assertThat(unchangedPlagiarismCase.getVerdictDate()).as("the verdict must not be determined a second time").isEqualTo(firstPlagiarismCase.getVerdictDate());
        assertThat(unchangedPlagiarismCase.getVerdictMessage()).isEqualTo("warning");
        verify(singleUserNotificationService, times(2)).notifyUserAboutPlagiarismCaseVerdict(any(), any());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSavePlagiarismCaseVerdict_sameVerdictAgainWithPercentageOfAnEarlierVerdict_notifiesAgain() throws Exception {
        addPost();
        // Earlier versions kept the percentage of a point deduction when the verdict changed to another one
        plagiarismCase1.setVerdict(WARNING);
        plagiarismCase1.setVerdictMessage("warning");
        plagiarismCase1.setVerdictPointDeduction(50);
        plagiarismCase1.setVerdictDate(ZonedDateTime.now());
        plagiarismCaseRepository.save(plagiarismCase1);
        String verdictUrl = "/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/verdict";

        var response = request.putWithResponseBody(verdictUrl, new PlagiarismVerdictRequestDTO(WARNING, "warning", 0), PlagiarismCaseVerdictResponseDTO.class, HttpStatus.OK);

        assertThat(response.verdictPointDeduction()).as("a warning deducts no points").isZero();
        verify(singleUserNotificationService).notifyUserAboutPlagiarismCaseVerdict(any(), any());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSavePlagiarismCaseVerdict_sameVerdictAgainWithMessageOfAnEarlierWarning_notifiesAgain() throws Exception {
        addPost();
        // Earlier versions kept the message of a warning when the verdict changed to another one
        plagiarismCase1.setVerdict(POINT_DEDUCTION);
        plagiarismCase1.setVerdictMessage("warning");
        plagiarismCase1.setVerdictPointDeduction(30);
        plagiarismCase1.setVerdictDate(ZonedDateTime.now());
        plagiarismCaseRepository.save(plagiarismCase1);
        String verdictUrl = "/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/verdict";

        request.putWithResponseBody(verdictUrl, new PlagiarismVerdictRequestDTO(POINT_DEDUCTION, "warning", 30), PlagiarismCaseVerdictResponseDTO.class, HttpStatus.OK);

        verify(singleUserNotificationService).notifyUserAboutPlagiarismCaseVerdict(any(), any());
    }

    @ParameterizedTest
    @ValueSource(ints = { -1, 101 })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSavePlagiarismCaseVerdict_pointDeductionOutOfRange_badRequest(int pointDeduction) throws Exception {
        addPost();
        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/verdict",
                new PlagiarismVerdictRequestDTO(POINT_DEDUCTION, "", pointDeduction), HttpStatus.BAD_REQUEST);

        assertThat(plagiarismCaseRepository.findByIdElseThrow(plagiarismCase1.getId()).getVerdict()).as("an invalid point deduction must not be saved").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSavePlagiarismCaseVerdict_storesOnlyTheFieldsOfTheVerdict() throws Exception {
        addPost();
        var response = request.putWithResponseBody("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/verdict",
                new PlagiarismVerdictRequestDTO(POINT_DEDUCTION, "ignored message", 40), PlagiarismCaseVerdictResponseDTO.class, HttpStatus.OK);

        assertThat(response.verdictMessage()).as("a point deduction has no message").isNull();
        var updatedPlagiarismCase = plagiarismCaseRepository.findByIdElseThrow(plagiarismCase1.getId());
        assertThat(updatedPlagiarismCase.getVerdictMessage()).as("a point deduction has no message").isNull();
        assertThat(updatedPlagiarismCase.getVerdictPointDeduction()).isEqualTo(40);
        assertThat(updatedPlagiarismCase.getVerdictBy().getLogin()).isEqualTo(TEST_PREFIX + "instructor1");
        assertThat(updatedPlagiarismCase.getVerdictDate()).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteNotificationPostWithoutVerdict() throws Exception {
        addPost();
        var postId = plagiarismCase1.getPost().getId();

        request.delete("/api/plagiarism/courses/" + course.getId() + "/posts/" + postId, HttpStatus.OK);

        assertThat(postRepository.findById(postId)).isEmpty();
        assertThat(plagiarismCaseRepository.findById(plagiarismCase1.getId())).as("deleting the notification keeps the case").isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteNotificationPostAfterVerdict_conflict() throws Exception {
        addPost();
        request.putWithResponseBody("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/verdict",
                new PlagiarismVerdictRequestDTO(NO_PLAGIARISM, "", 0), PlagiarismCaseVerdictResponseDTO.class, HttpStatus.OK);
        var postId = plagiarismCase1.getPost().getId();

        request.delete("/api/plagiarism/courses/" + course.getId() + "/posts/" + postId, HttpStatus.CONFLICT);

        assertThat(postRepository.findById(postId)).as("the notification of a case with a verdict must be kept").isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSavePlagiarismCaseVerdict_pointDeduction() throws Exception {
        addPost();
        var plagiarismVerdictDTO = new PlagiarismVerdictRequestDTO(POINT_DEDUCTION, "", 90);
        var response = request.putWithResponseBody("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/verdict", plagiarismVerdictDTO,
                PlagiarismCaseVerdictResponseDTO.class, HttpStatus.OK);
        assertThat(response.verdict()).as("should return updated plagiarism case verdict point deduction").isEqualTo(PlagiarismVerdict.POINT_DEDUCTION);
        assertThat(response.verdictPointDeduction()).as("should return updated plagiarism case verdict point deduction").isEqualTo(90);
        var updatedPlagiarismCase = plagiarismCaseRepository.findByIdWithPlagiarismSubmissionsElseThrow(plagiarismCase1.getId());
        assertThat(updatedPlagiarismCase.getVerdict()).as("should update plagiarism case verdict point deduction").isEqualTo(PlagiarismVerdict.POINT_DEDUCTION);
        assertThat(updatedPlagiarismCase.getVerdictPointDeduction()).as("should update plagiarism case verdict point deduction").isEqualTo(90);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetPlagiarismCaseInfoReturnsEmptyWithoutPostForStudent() throws Exception {
        var plagiarismCaseInfo = request.getNullable("/api/plagiarism/courses/" + course.getId() + "/exercises/" + textExercise.getId() + "/plagiarism-case", HttpStatus.NO_CONTENT,
                PlagiarismCaseInfoDTO.class);
        assertThat(plagiarismCaseInfo).as("should not get plagiarism case for exercise for student if there is no notification post yet").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetPlagiarismCaseInfoWithoutVerdictForExerciseForStudent() throws Exception {
        addPost();

        var plagiarismCaseInfo = request.get("/api/plagiarism/courses/" + course.getId() + "/exercises/" + textExercise.getId() + "/plagiarism-case", HttpStatus.OK,
                PlagiarismCaseInfoDTO.class);
        assertThat(plagiarismCaseInfo.id()).as("should get plagiarism case for exercise for student").isEqualTo(plagiarismCase1.getId());
        assertThat(plagiarismCaseInfo.verdict()).as("should get null verdict before it is set").isNull();
    }

    private void addPost() {
        Post post = new Post();
        post.setAuthor(userTestRepository.getUserByLoginElseThrow(TEST_PREFIX + "instructor1"));
        post.setTitle("Title Plagiarism Case Post");
        post.setContent("Content Plagiarism Case Post");
        post.setVisibleForStudents(true);
        post.setPlagiarismCase(plagiarismCase1);
        post = postRepository.save(post);
        plagiarismCase1.setPost(post);
        plagiarismCaseRepository.save(plagiarismCase1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetPlagiarismCaseInfoWithVerdictForExerciseForStudent() throws Exception {
        var verdict = NO_PLAGIARISM;
        plagiarismCase1.setVerdict(verdict);

        addPost();

        var plagiarismCaseInfo = request.get("/api/plagiarism/courses/" + course.getId() + "/exercises/" + textExercise.getId() + "/plagiarism-case", HttpStatus.OK,
                PlagiarismCaseInfoDTO.class);
        assertThat(plagiarismCaseInfo.id()).as("should get plagiarism case for exercise for student").isEqualTo(plagiarismCase1.getId());
        assertThat(plagiarismCaseInfo.verdict()).as("should get the verdict after it is set").isEqualTo(verdict);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetMultiplePlagiarismCaseInfosForStudent() throws Exception {
        var emptyPlagiarismCaseInfosResponse = request.getMap(
                "/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases?exerciseId=" + textExercise.getId() + "&exerciseId=" + examTextExercise.getId(), HttpStatus.OK,
                Long.class, PlagiarismCaseInfoDTO.class);
        assertThat(emptyPlagiarismCaseInfosResponse).as("should return empty list when no post is sent").isEmpty();

        addPost();

        // It should give error when no exercise id is specified
        request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases", HttpStatus.BAD_REQUEST, String.class);

        var plagiarismCaseInfosResponse = request.getMap(
                "/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases?exerciseId=" + textExercise.getId() + "&exerciseId=" + examTextExercise.getId(), HttpStatus.OK,
                Long.class, PlagiarismCaseInfoDTO.class);

        assertThat(plagiarismCaseInfosResponse).hasSize(1);
        assertThat(plagiarismCaseInfosResponse.get(textExercise.getId()).id()).as("should only return plagiarism cases with post").isEqualTo(plagiarismCase1.getId());

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetMultiplePlagiarismCaseInfosForStudent_conflict() throws Exception {
        long wrongCourseId = course.getId() + 1;
        var emptyPlagiarismCaseInfosResponse = request.getMap(
                "/api/plagiarism/courses/" + wrongCourseId + "/plagiarism-cases?exerciseId=" + textExercise.getId() + "&exerciseId=" + examTextExercise.getId(), HttpStatus.OK,
                Long.class, PlagiarismCaseInfoDTO.class);

        assertThat(emptyPlagiarismCaseInfosResponse).as("should return empty list when no post is sent").isEmpty();

        addPost();

        request.getMap("/api/plagiarism/courses/" + wrongCourseId + "/plagiarism-cases?exerciseId=" + textExercise.getId() + "&exerciseId=" + examTextExercise.getId(),
                HttpStatus.CONFLICT, Long.class, PlagiarismCaseInfoDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testGetPlagiarismCaseForStudent_notFound() throws Exception {
        request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/for-student", HttpStatus.NOT_FOUND,
                PlagiarismCaseDetailDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testGetPlagiarismCaseForStudent_nonexistentCase_notFound() throws Exception {
        // the same answer as for the case of another student, so the existence of a case is not revealed
        request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + Long.MAX_VALUE + "/for-student", HttpStatus.NOT_FOUND, PlagiarismCaseDetailDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testGetPlagiarismCaseForStudent_sameAnswerForOtherAndNonexistentCase() throws Exception {
        addPost();
        String casePath = "/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/";
        String otherStudentsCase = request.performMvcRequest(get(casePath + plagiarismCase1.getId() + "/for-student")).andExpect(status().isNotFound()).andReturn().getResponse()
                .getContentAsString();
        String nonexistentCase = request.performMvcRequest(get(casePath + Long.MAX_VALUE + "/for-student")).andExpect(status().isNotFound()).andReturn().getResponse()
                .getContentAsString();

        // apart from the requested path, the answers must not differ
        assertThat(otherStudentsCase.replace(String.valueOf(plagiarismCase1.getId()), "ID")).isEqualTo(nonexistentCase.replace(String.valueOf(Long.MAX_VALUE), "ID"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void testGetPlagiarismCaseForStudent_caseOfOtherCourse_notFound() throws Exception {
        var otherCoursePlagiarismCase = examPlagiarismCases.getFirst();
        assertThat(examTextExercise.getCourseViaExerciseGroupOrCourseMember().getId()).isNotEqualTo(course.getId());

        request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + otherCoursePlagiarismCase.getId() + "/for-student", HttpStatus.NOT_FOUND,
                PlagiarismCaseDetailDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetPlagiarismCaseForStudent_tutor_forbidden() throws Exception {
        addPost();
        request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/for-student", HttpStatus.FORBIDDEN,
                PlagiarismCaseDetailDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetPlagiarismCasePosts_notYetCommunicated_notFound() throws Exception {
        var params = new LinkedMultiValueMap<String, String>();
        params.add("plagiarismCaseId", plagiarismCase1.getId().toString());

        request.getList("/api/plagiarism/courses/" + course.getId() + "/posts", HttpStatus.NOT_FOUND, PostResponseDTO.class, params);

        addPost();
        var posts = request.getList("/api/plagiarism/courses/" + course.getId() + "/posts", HttpStatus.OK, PostResponseDTO.class, params);
        assertThat(posts).as("the affected student sees the notification once it is sent").hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetPlagiarismCaseForStudent_notYetCommunicated_notFound() throws Exception {
        request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/for-student", HttpStatus.NOT_FOUND,
                PlagiarismCaseDetailDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetPlagiarismCaseForStudent() throws Exception {
        addPost();
        var plagiarismCase = request.get("/api/plagiarism/courses/" + course.getId() + "/plagiarism-cases/" + plagiarismCase1.getId() + "/for-student", HttpStatus.OK,
                PlagiarismCaseDetailDTO.class);
        assertThat(plagiarismCase.id()).as("should get plagiarism case for student").isEqualTo(plagiarismCase1.getId());
        assertThat(plagiarismCase.plagiarismSubmissions()).as("should include plagiarism submissions").hasSize(2);
        assertThat(plagiarismCase.plagiarismSubmissions().getFirst().plagiarismComparison()).as("should include comparison summaries").isNotNull();
        assertThat(plagiarismCase.student().visibleRegistrationNumber()).as("should not expose hidden registration numbers").isNull();
    }

    @Test
    void testPlagiarismCase_getStudents() {

        var individualPlagiarismCase = new PlagiarismCase();
        assertThat(individualPlagiarismCase.getStudents()).as("should return empty set if neither student or team has been set").isEmpty();

        User student1 = new User();
        student1.setId(1L);
        individualPlagiarismCase.setStudent(student1);

        assertThat(individualPlagiarismCase.getStudents()).as("should return the student in a set if it is an individual plagiarism case").isEqualTo(Set.of(student1));

        User student2 = new User();
        student2.setId(2L);

        Team team = new Team();
        Set<User> teamStudents = Set.of(student1, student2);
        team.setStudents(teamStudents);

        var teamPlagiarismCase = new PlagiarismCase();
        teamPlagiarismCase.setTeam(team);

        assertThat(teamPlagiarismCase.getStudents()).as("should get the set of all students in the team if it is a team plagiarism case").isEqualTo(teamStudents);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testNumberOfPlagiarismCasesForExercise_instructor_correct() throws Exception {
        var cases = request.get("/api/plagiarism/courses/" + course.getId() + "/exercises/" + textExercise.getId() + "/plagiarism-cases-count", HttpStatus.OK, Long.class);
        assertThat(cases).isEqualTo(5);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testNumberOfPlagiarismResultsForExercise_tutor_forbidden() throws Exception {
        request.get("/api/plagiarism/courses/" + course.getId() + "/exercises/" + textExercise.getId() + "/plagiarism-cases-count", HttpStatus.FORBIDDEN, Long.class);
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor1", roles = "USER")
    void testNumberOfPlagiarismResultsForExercise_instructorNotInCourse_forbidden() throws Exception {
        request.get("/api/plagiarism/courses/" + course.getId() + "/exercises/" + textExercise.getId() + "/plagiarism-cases-count", HttpStatus.FORBIDDEN, Long.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void plagiarismCountRejectsExerciseOutsidePathCourse() throws Exception {
        var foreignCourse = textExerciseUtilService.addCourseWithOneReleasedTextExercise("ForeignCount");
        var foreignExercise = foreignCourse.getExercises().iterator().next();
        request.performMvcRequest(get("/api/plagiarism/courses/" + course.getId() + "/exercises/" + foreignExercise.getId() + "/plagiarism-cases-count"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorKey").value("courseMismatch")).andExpect(jsonPath("$.entityName").value("plagiarismCase"));
    }

}
