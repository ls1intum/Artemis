package de.tum.cit.aet.artemis.exercise.participation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import tools.jackson.databind.JsonNode;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.dto.SortingOrder;
import de.tum.cit.aet.artemis.core.dto.pageablesearch.SearchTermPageableSearchDTO;
import de.tum.cit.aet.artemis.core.util.PageableSearchUtilService;
import de.tum.cit.aet.artemis.core.util.TestResourceUtils;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionVersion;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.LockedSubmissionRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionResponseDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionVersionDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionWithParticipationDTO;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionVersionRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.util.ModelingExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class SubmissionIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "submissionintegration";

    @Autowired
    private SubmissionTestRepository submissionRepository;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private PageableSearchUtilService pageableSearchUtilService;

    @Autowired
    private ModelingExerciseUtilService modelingExerciseUtilService;

    @Autowired
    private SubmissionVersionRepository submissionVersionRepository;

    private TextExercise textExercise;

    @BeforeEach
    void initTestCase() throws Exception {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 0, 1);
        Course course = textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise("Text", TEST_PREFIX);
        textExercise = ExerciseUtilService.getFirstExerciseWithType(course, TextExercise.class);
    }

    @Test
    void addMultipleResultsToOneSubmission() {
        AssessmentType assessmentType = AssessmentType.MANUAL;

        Submission submission = participationUtilService.addSubmission(textExercise, new TextSubmission(), TEST_PREFIX + "student1");

        Result result1 = new Result().assessmentType(assessmentType).score(100D).rated(true).exerciseId(textExercise.getId());
        result1.setSubmission(submission);
        result1 = resultRepository.save(result1);

        Result result2 = new Result().assessmentType(assessmentType).score(200D).rated(true).exerciseId(textExercise.getId());
        result2.setSubmission(submission);
        result2 = resultRepository.save(result2);

        submission.addResult(result1);
        submission.addResult(result2);

        var savedSubmission = submissionRepository.save(submission);
        submission = submissionRepository.findWithEagerResultsAndAssessorById(savedSubmission.getId()).orElseThrow();

        assertThat(submission.getResults()).hasSize(2);
        assertThat(submission.getFirstResult()).isNotEqualTo(submission.getLatestResult());
        assertThat(submission.getFirstResult()).isEqualTo(result1);
        assertThat(submission.getLatestResult()).isEqualTo(result2);

    }

    @Test
    void addMultipleResultsToOneSubmissionSavedSequentially() {
        AssessmentType assessmentType = AssessmentType.MANUAL;

        Submission submission = participationUtilService.addSubmission(textExercise, new TextSubmission(), TEST_PREFIX + "student1");

        Result result1 = new Result().assessmentType(assessmentType).score(100D).rated(true).exerciseId(textExercise.getId());
        result1.setSubmission(submission);
        result1 = resultRepository.save(result1);

        submission.addResult(result1);
        submission = submissionRepository.save(submission);

        Result result2 = new Result().assessmentType(assessmentType).score(200D).rated(true).exerciseId(textExercise.getId());
        result2.setSubmission(submission);
        result2 = resultRepository.save(result2);

        submission.addResult(result2);
        submission = submissionRepository.save(submission);

        submission = submissionRepository.findWithEagerResultsAndAssessorById(submission.getId()).orElseThrow();

        assertThat(submission.getResults()).hasSize(2);
        assertThat(submission.getFirstResult()).isNotEqualTo(submission.getLatestResult());
        assertThat(submission.getFirstResult()).isEqualTo(result1);
        assertThat(submission.getLatestResult()).isEqualTo(result2);

    }

    @Test
    void updateMultipleResultsFromOneSubmission() {
        AssessmentType assessmentType = AssessmentType.MANUAL;

        Submission submission = participationUtilService.addSubmission(textExercise, new TextSubmission(), TEST_PREFIX + "student1");

        Result result1 = new Result().assessmentType(assessmentType).score(100D).rated(true).exerciseId(textExercise.getId());
        result1.setSubmission(submission);
        result1 = resultRepository.save(result1);

        submission.addResult(result1);
        submission = submissionRepository.save(submission);

        Result result2 = new Result().assessmentType(assessmentType).score(200D).rated(true).exerciseId(textExercise.getId());
        result2.setSubmission(submission);
        result2 = resultRepository.save(result2);

        submission.addResult(result2);
        submission = submissionRepository.save(submission);

        result1.setScore(42D);
        result1 = resultRepository.save(result1);

        result2.setScore(1337D);
        result2 = resultRepository.save(result2);

        submission = submissionRepository.findWithEagerResultsAndAssessorById(submission.getId()).orElseThrow();

        assertThat(submission.getResults()).hasSize(2);
        assertThat(submission.getFirstResult()).isNotEqualTo(submission.getLatestResult());
        assertThat(submission.getFirstResult()).isEqualTo(result1);
        assertThat(submission.getLatestResult()).isEqualTo(result2);

    }

    /**
     * An exam without exercises resolves to an empty id set, so the locked submissions of an exam are looked up with an
     * empty collection. The query has to return nothing instead of failing on the empty IN list.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testFindLockedSubmissionsWithoutExercises() {
        assertThat(submissionRepository.findLockedSubmissionsByExerciseIds(Set.of())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void shouldNotCountTheUnfinishedAssessmentOfAnExampleAsLockedSubmission() {
        Course course = textExerciseUtilService.addCourseWithOneReleasedTextExercise();
        Exercise exercise = course.getExercises().iterator().next();
        var submission = participationUtilService.addSubmission(exercise, ParticipationFactory.generateTextSubmission("text", Language.ENGLISH, true), TEST_PREFIX + "student1");
        var example = participationUtilService.addExampleSubmission(participationUtilService.generateExampleSubmission("example text", exercise));
        for (var assessed : List.of(submission, example.getSubmission())) {
            participationUtilService.addResultToSubmission(AssessmentType.MANUAL, null, assessed, TEST_PREFIX + "tutor1", new ArrayList<>());
        }

        Set<Long> exerciseIds = Set.of(exercise.getId());
        assertThat(submissionRepository.countLockedSubmissionsByExerciseIds(exerciseIds)).isEqualTo(1);
        assertThat(submissionRepository.findLockedSubmissionsByExerciseIds(exerciseIds)).extracting(LockedSubmissionRowDTO::submissionId).containsExactly(submission.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetSubmissionsOnPageWithSize() throws Exception {
        Course course = courseUtilService.addEnrolledCourseWithModelingAndTextExercise(TEST_PREFIX);
        TextExercise textExercise = ExerciseUtilService.getFirstExerciseWithType(course, TextExercise.class);
        assertThat(textExercise).isNotNull();
        TextSubmission submission = ParticipationFactory.generateTextSubmission("submissionText", Language.ENGLISH, true);
        submission = textExerciseUtilService.saveTextSubmission(textExercise, submission, TEST_PREFIX + "student1");
        participationUtilService.addResultToSubmission(submission, AssessmentType.MANUAL, userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"));
        SearchTermPageableSearchDTO<String> search = pageableSearchUtilService.configureStudentParticipationSearch("");

        var resultPage = request.getSearchResult("/api/exercise/exercises/" + textExercise.getId() + "/submissions-for-import", HttpStatus.OK, SubmissionResponseDTO.class,
                pageableSearchUtilService.searchMapping(search));
        assertThat(resultPage.getResultsOnPage()).hasSize(1);

        // the example-submission import table reads all of these: the participant column, the submission size (from the
        // text), the result column (resolved over the participation's submissions) and the polymorphic discriminator
        var listed = resultPage.getResultsOnPage().getFirst();
        assertThat(listed.submissionExerciseType()).isEqualTo("text");
        assertThat(listed.text()).isEqualTo("submissionText");
        assertThat(listed.participation().participantName()).isNotBlank();
        assertThat(listed.participation().submissions()).isNotEmpty();
        assertThat(listed.participation().submissions().getFirst().results()).isNotEmpty();
        // the client decides over the sibling date whether the participation was in due time, without it every listed result is late
        assertThat(listed.participation().submissions().getFirst().submissionDate()).isNotNull();
        assertThat(listed.participation().submissions().getFirst().submissionExerciseType()).isEqualTo("text");

        var wirePage = request.getSearchResult("/api/exercise/exercises/" + textExercise.getId() + "/submissions-for-import", HttpStatus.OK, JsonNode.class,
                pageableSearchUtilService.searchMapping(search));
        // getLatestResultOfStudentParticipation keeps only rated sibling results, and the badge prints their score
        assertThat(wirePage.getResultsOnPage().getFirst().path("participation").path("submissions")).isNotEmpty()
                .allSatisfy(sibling -> assertThat(sibling.path("results")).isNotEmpty().allSatisfy(result -> {
                    assertThat(result.path("rated").isBoolean()).isTrue();
                    assertThat(result.path("rated").asBoolean()).isTrue();
                    assertThat(result.path("score").isNumber()).isTrue();
                    assertThat(result.path("score").asDouble()).isEqualTo(100D);
                }));

        // the import table sizes a modeling submission by its model
        ModelingExercise modelingExercise = ExerciseUtilService.getFirstExerciseWithType(course, ModelingExercise.class);
        String model = TestResourceUtils.loadFileFromResources("test-data/model-submission/model.54727.json");
        var modelingSubmission = modelingExerciseUtilService.addModelingSubmission(modelingExercise, ParticipationFactory.generateModelingSubmission(model, true),
                TEST_PREFIX + "student1");
        // the import list only offers assessed submissions
        participationUtilService.addResultToSubmission(modelingSubmission, AssessmentType.MANUAL, userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"));
        var modelingPage = request.getSearchResult("/api/exercise/exercises/" + modelingExercise.getId() + "/submissions-for-import", HttpStatus.OK, JsonNode.class,
                pageableSearchUtilService.searchMapping(search));
        assertThat(modelingPage.getResultsOnPage()).hasSize(1);
        assertThat(modelingPage.getResultsOnPage().getFirst().path("submissionExerciseType").asString()).isEqualTo("modeling");
        assertThat(modelingPage.getResultsOnPage().getFirst().path("model").asString()).isEqualTo(model);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetSubmissionsOnPageWithSizeSortedByStudentName() throws Exception {
        User firstStudent = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        firstStudent.setFirstName("Zelda");
        firstStudent.setLastName("Student");
        userTestRepository.save(firstStudent);

        User secondStudent = userUtilService.addStudentToCourse(TEST_PREFIX + "student2", textExercise.getCourseViaExerciseGroupOrCourseMember());
        secondStudent.setFirstName("Ada");
        secondStudent.setLastName("Student");
        userTestRepository.save(secondStudent);

        User assessor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        TextSubmission firstSubmission = ParticipationFactory.generateTextSubmission("first", Language.ENGLISH, true);
        firstSubmission = textExerciseUtilService.saveTextSubmission(textExercise, firstSubmission, firstStudent.getLogin());
        participationUtilService.addResultToSubmission(firstSubmission, AssessmentType.MANUAL, assessor);

        TextSubmission laterSubmission = ParticipationFactory.generateTextSubmission("later", Language.ENGLISH, true);
        laterSubmission = (TextSubmission) participationUtilService.addSubmission((StudentParticipation) firstSubmission.getParticipation(), laterSubmission);
        participationUtilService.addResultToSubmission(laterSubmission, AssessmentType.MANUAL, assessor);

        TextSubmission secondStudentSubmission = ParticipationFactory.generateTextSubmission("second", Language.ENGLISH, true);
        secondStudentSubmission = textExerciseUtilService.saveTextSubmission(textExercise, secondStudentSubmission, secondStudent.getLogin());
        participationUtilService.addResultToSubmission(secondStudentSubmission, AssessmentType.MANUAL, assessor);

        SearchTermPageableSearchDTO<String> search = pageableSearchUtilService.configureStudentParticipationSearch("");
        search.setPageSize(1);
        search.setSortedColumn("STUDENT_NAME");
        search.setSortingOrder(SortingOrder.ASCENDING);
        var firstNamePage = request.getSearchResult("/api/exercise/exercises/" + textExercise.getId() + "/submissions-for-import", HttpStatus.OK, SubmissionResponseDTO.class,
                pageableSearchUtilService.searchMapping(search));
        assertThat(firstNamePage.getNumberOfPages()).isEqualTo(2);
        assertThat(firstNamePage.getResultsOnPage()).extracting(submission -> submission.participation().participantName()).containsExactly("Ada Student");

        search.setPageSize(10);
        search.setSortingOrder(SortingOrder.DESCENDING);
        var descendingNamePage = request.getSearchResult("/api/exercise/exercises/" + textExercise.getId() + "/submissions-for-import", HttpStatus.OK, SubmissionResponseDTO.class,
                pageableSearchUtilService.searchMapping(search));
        assertThat(descendingNamePage.getResultsOnPage()).extracting(submission -> submission.participation().participantName()).containsExactly("Zelda Student", "Ada Student");

        search.setSortedColumn("ID");
        search.setSortingOrder(SortingOrder.ASCENDING);
        var ascendingIdPage = request.getSearchResult("/api/exercise/exercises/" + textExercise.getId() + "/submissions-for-import", HttpStatus.OK, SubmissionResponseDTO.class,
                pageableSearchUtilService.searchMapping(search));
        assertThat(ascendingIdPage.getResultsOnPage()).extracting(submission -> submission.participation().participantName()).containsExactly("Zelda Student", "Ada Student");

        search.setSortingOrder(SortingOrder.DESCENDING);
        var descendingIdPage = request.getSearchResult("/api/exercise/exercises/" + textExercise.getId() + "/submissions-for-import", HttpStatus.OK, SubmissionResponseDTO.class,
                pageableSearchUtilService.searchMapping(search));
        assertThat(descendingIdPage.getResultsOnPage()).extracting(submission -> submission.participation().participantName()).containsExactly("Ada Student", "Zelda Student");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetSubmissionsOnPageWithSize_exerciseNotFound() throws Exception {
        long randomExerciseId = UUID.nameUUIDFromBytes("test".getBytes()).getMostSignificantBits();
        SearchTermPageableSearchDTO<String> search = pageableSearchUtilService.configureStudentParticipationSearch("");
        request.getSearchResult("/api/exercise/exercises/" + randomExerciseId + "/submissions-for-import", HttpStatus.FORBIDDEN, SubmissionResponseDTO.class,
                pageableSearchUtilService.searchMapping(search));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetSubmissionsOnPageWithSize_notInstructorInCourse_forbidden() throws Exception {
        Course course = courseUtilService.addEnrolledCourseWithModelingAndTextExercise(TEST_PREFIX);
        TextExercise textExercise = ExerciseUtilService.getFirstExerciseWithType(course, TextExercise.class);
        assertThat(textExercise).isNotNull();
        SearchTermPageableSearchDTO<String> search = pageableSearchUtilService.configureStudentParticipationSearch("");
        User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        userUtilService.unenrollUserFromCourseByRole(instructor, course, CourseRole.INSTRUCTOR);
        request.getSearchResult("/api/exercise/exercises/" + textExercise.getId() + "/submissions-for-import", HttpStatus.FORBIDDEN, SubmissionResponseDTO.class,
                pageableSearchUtilService.searchMapping(search));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetSubmissionVersionsBySubmissionId_notInstructorInCourse_forbidden() throws Exception {
        Course course = courseUtilService.addEnrolledCourseWithModelingAndTextExercise(TEST_PREFIX);
        TextExercise textExercise = ExerciseUtilService.getFirstExerciseWithType(course, TextExercise.class);
        TextSubmission submission = ParticipationFactory.generateTextSubmission("submissionText", Language.ENGLISH, true);
        participationUtilService.addSubmission(textExercise, submission, TEST_PREFIX + "student1");
        User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        userUtilService.unenrollUserFromCourseByRole(instructor, course, CourseRole.INSTRUCTOR);
        request.getList("/api/exercise/submissions/" + submission.getId() + "/versions", HttpStatus.FORBIDDEN, SubmissionVersionDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetSubmissionVersionsBySubmissionIdForTextExercise_returnsCorrectContent() throws Exception {
        Course course = courseUtilService.addEnrolledCourseWithModelingAndTextExercise(TEST_PREFIX);
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        TextExercise textExercise = ExerciseUtilService.getFirstExerciseWithType(course, TextExercise.class);
        TextSubmission submission = ParticipationFactory.generateTextSubmission("submissionText", Language.ENGLISH, true);
        participationUtilService.addSubmission(textExercise, submission, TEST_PREFIX + "student1");
        SubmissionVersion submissionVersion1 = ParticipationFactory.generateSubmissionVersion("test1", submission, student);
        submissionVersion1 = submissionVersionRepository.save(submissionVersion1);
        SubmissionVersion submissionVersion2 = ParticipationFactory.generateSubmissionVersion("test2", submission, student);
        submissionVersion2 = submissionVersionRepository.save(submissionVersion2);
        var reference = SubmissionWithParticipationDTO.of(submission);
        var expected1 = new SubmissionVersionDTO(submissionVersion1.getId(), submissionVersion1.getCreatedDate(), "test1", reference);
        var expected2 = new SubmissionVersionDTO(submissionVersion2.getId(), submissionVersion2.getCreatedDate(), "test2", reference);
        long submissionId = submission.getId();
        var rows = assertThatDb(() -> submissionVersionRepository.findVersionRowsBySubmissionId(submissionId)).hasBeenCalledTimes(1);
        assertThat(rows).extracting(SubmissionVersionDTO.VersionRowDTO::content).containsExactly("test1", "test2");
        List<SubmissionVersionDTO> versions = request.getList("/api/exercise/submissions/" + submission.getId() + "/versions", HttpStatus.OK, SubmissionVersionDTO.class);
        assertThat(versions).usingRecursiveFieldByFieldElementComparatorIgnoringFields("createdDate").containsExactly(expected1, expected2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetSubmissionVersionsBySubmissionId_submissionNotFound() throws Exception {
        long randomSubmissionId = UUID.nameUUIDFromBytes("test".getBytes()).getMostSignificantBits();
        request.getList("/api/exercise/submissions/" + randomSubmissionId + "/versions", HttpStatus.NOT_FOUND, SubmissionVersionDTO.class);
    }

}
