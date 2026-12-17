package de.tum.cit.aet.artemis.plagiarism;

import static org.assertj.core.api.Assertions.assertThat;

import org.assertj.core.data.Offset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismResultDTO;
import de.tum.cit.aet.artemis.plagiarism.service.cache.PlagiarismCacheService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class PlagiarismCheckIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "plagiarismcheck";

    private static final String TEXT_SUBMISSION = "Lorem ipsum dolor sit amet, consectetur adipiscing elit";

    @Autowired
    private PlagiarismUtilService plagiarismUtilService;

    @Autowired
    private PlagiarismCacheService plagiarismCacheService;

    private final int submissionsAmount = 5;

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testCheckPlagiarismResultForTextExercise() throws Exception {
        // given
        var exerciseId = plagiarismUtilService.createTextExerciseAndSimilarSubmissions(TEST_PREFIX, TEXT_SUBMISSION, submissionsAmount);

        // when
        var result = createPlagiarismResult("/api/text/text-exercises/" + exerciseId + "/check-plagiarism");

        // then
        verifyPlagiarismResult(result);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testCheckPlagiarismResultForTeamTextExercise() throws Exception {
        // given
        var exerciseId = plagiarismUtilService.createTeamTextExerciseAndSimilarSubmissions(TEST_PREFIX, TEXT_SUBMISSION, submissionsAmount);

        // when
        var result = createPlagiarismResult("/api/text/text-exercises/" + exerciseId + "/check-plagiarism");

        // then
        verifyPlagiarismResult(result);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testCheckPlagiarismIsRefusedWhileTheCourseIsAlreadyBeingChecked() throws Exception {
        // given: a check is already running somewhere in the cluster for this course
        var exerciseId = plagiarismUtilService.createTextExerciseAndSimilarSubmissions(TEST_PREFIX, TEXT_SUBMISSION, submissionsAmount);
        var courseId = exerciseRepository.findByIdElseThrow(exerciseId).getCourseViaExerciseGroupOrCourseMember().getId();
        assertThat(plagiarismCacheService.tryStartPlagiarismCheck(courseId)).as("the course should be free before the test claims it").isTrue();

        try {
            // when
            var plagiarismOptions = plagiarismUtilService.getDefaultPlagiarismOptions();
            request.get("/api/text/text-exercises/" + exerciseId + "/check-plagiarism", HttpStatus.BAD_REQUEST, PlagiarismResultDTO.class, plagiarismOptions);

            // then: the refused request must leave the claim of the check that is still running alone
            assertThat(plagiarismCacheService.tryStartPlagiarismCheck(courseId)).as("a refused check must not release the course it never claimed").isFalse();
        }
        finally {
            plagiarismCacheService.finishPlagiarismCheck(courseId);
        }
    }

    @ParameterizedTest
    @CsvSource({ "-10, 0, 0", "150, 0, 0", "50, -5, 0", "50, 500, 0", "50, 0, -1" })
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testCheckPlagiarismRejectsParametersOutOfRange(int similarityThreshold, int minimumScore, int minimumSize) throws Exception {
        var exerciseId = plagiarismUtilService.createTextExerciseAndSimilarSubmissions(TEST_PREFIX, TEXT_SUBMISSION, submissionsAmount);
        var plagiarismOptions = plagiarismUtilService.getPlagiarismOptions(similarityThreshold, minimumScore, minimumSize);

        request.get("/api/text/text-exercises/" + exerciseId + "/check-plagiarism", HttpStatus.BAD_REQUEST, PlagiarismResultDTO.class, plagiarismOptions);
    }

    /***
     * Create the plagiarism result response based on the provided path.
     *
     * @param path The provided path to the rest endpoint
     * @return plagiarism result DTO
     */
    private PlagiarismResultDTO createPlagiarismResult(String path) throws Exception {
        var plagiarismOptions = plagiarismUtilService.getDefaultPlagiarismOptions();
        return request.get(path, HttpStatus.OK, PlagiarismResultDTO.class, plagiarismOptions);
    }

    private static void verifyPlagiarismResult(PlagiarismResultDTO result) {
        // verify comparisons
        for (var comparison : result.plagiarismResult().comparisons()) {
            var submissionA = comparison.submissionA();
            var submissionB = comparison.submissionB();

            assertThat(submissionA).as("should have a submission A").isNotNull();
            assertThat(submissionB).as("should have a submission B").isNotNull();
        }

        // verify plagiarism result stats
        var stats = result.plagiarismResultStats();
        assertThat(stats.numberOfDetectedSubmissions()).isEqualTo(5);
        assertThat(stats.averageSimilarity()).isEqualTo(100.0, Offset.offset(1.0));
        assertThat(stats.maximalSimilarity()).isEqualTo(100.0, Offset.offset(1.0));
    }
}
