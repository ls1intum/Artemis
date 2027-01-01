package de.tum.cit.aet.artemis.plagiarism;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.core.util.CourseFactory;
import de.tum.cit.aet.artemis.core.util.FileUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismComparison;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismDetectionConfig;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismResult;
import de.tum.cit.aet.artemis.plagiarism.exception.ProgrammingLanguageNotSupportedForPlagiarismDetectionException;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismDetectionService;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismService;
import de.tum.cit.aet.artemis.plagiarism.service.ProgrammingPlagiarismDetectionService;
import de.tum.cit.aet.artemis.plagiarism.service.TextPlagiarismDetectionService;
import de.tum.cit.aet.artemis.plagiarism.test_repository.PlagiarismResultTestRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingLanguageFeature;
import de.tum.cit.aet.artemis.programming.service.ProgrammingLanguageFeatureService;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

class PlagiarismDetectionServiceTest {

    private static TempFileUtilService tempFileUtilService;

    private final PlagiarismDetectionConfig config = PlagiarismDetectionConfig.createDefault();

    private final TextPlagiarismDetectionService textPlagiarismDetectionService = mock();

    private final ProgrammingLanguageFeatureService programmingLanguageFeatureService = mock();

    private final ProgrammingPlagiarismDetectionService programmingPlagiarismDetectionService = mock();

    private final PlagiarismResultTestRepository plagiarismResultRepository = mock();

    private final PlagiarismService plagiarismService = mock();

    private final PlagiarismDetectionService service = new PlagiarismDetectionService(textPlagiarismDetectionService, Optional.of(programmingLanguageFeatureService),
            programmingPlagiarismDetectionService, plagiarismResultRepository, plagiarismService);

    // Constants for test content
    private List<Double> savedSimilarities;

    private static final String SIMPLE_JAVA_CONTENT = "public class Test { public static void main(String[] args) { System.out.println(\"Hello World\"); } }";

    private static final String MINIMAL_JAVA_CONTENT = "class Test { }";

    private static final String COMPLEX_JAVA_CONTENT_TEMPLATE = "public class Test%d { public static void main(String[] args) { System.out.println(\"Hello World\"); } }";

    private static final String NON_JAVA_CONTENT = "This is a readme file with lots of content that should not be counted for Java token analysis";

    @BeforeAll
    static void setTempPath() throws IOException {
        // Create TempFileUtilService manually since this is a unit test without Spring context
        Path tempPath = Path.of("local", "server-integration-test");
        Files.createDirectories(tempPath);
        tempFileUtilService = new TempFileUtilService(tempPath);
    }

    @BeforeEach
    void limitTheStoredComparisons() {
        ReflectionTestUtils.setField(service, "plagiarismResultsLimit", 2);
        // the result is a mutable entity, so its comparisons have to be recorded at the moment they are saved
        lenient().when(plagiarismResultRepository.save(any(PlagiarismResult.class))).thenAnswer(invocation -> {
            PlagiarismResult savedResult = invocation.getArgument(0);
            savedSimilarities = savedResult.getComparisons().stream().map(PlagiarismComparison::getSimilarity).toList();
            return savedResult;
        });
    }

    /**
     * A result with one comparison per given similarity.
     */
    private static PlagiarismResult resultWithComparisonsOfSimilarity(double... similarities) {
        var result = new PlagiarismResult();
        for (double similarity : similarities) {
            var comparison = new PlagiarismComparison();
            comparison.setSimilarity(similarity);
            result.getComparisons().add(comparison);
        }
        return result;
    }

    /**
     * Only the most similar comparisons are stored, and the result is prepared for the client after it was stored.
     */
    private void assertTrimmedSavedAndPrepared(PlagiarismResult result) {
        assertThat(savedSimilarities).as("trimmed before it is saved").containsExactlyInAnyOrder(90.0, 50.0);
        assertThat(result.getComparisons()).extracting(PlagiarismComparison::getSimilarity).containsExactlyInAnyOrder(90.0, 50.0);
        var order = inOrder(plagiarismResultRepository);
        order.verify(plagiarismResultRepository).save(result);
        order.verify(plagiarismResultRepository).prepareResultForClient(result);
    }

    @Test
    void shouldExecuteChecksForTextExercise() {
        // given
        var textExercise = new TextExercise();
        textExercise.setId(1L);
        var textPlagiarismResult = resultWithComparisonsOfSimilarity(10.0, 90.0, 50.0);
        when(textPlagiarismDetectionService.checkPlagiarism(textExercise, config.getSimilarityThreshold(), config.getMinimumScore(), config.getMinimumSize()))
                .thenReturn(textPlagiarismResult);
        var previousResult = new PlagiarismResult();
        previousResult.setId(2L);
        when(plagiarismResultRepository.findFirstByExerciseIdOrderByLastModifiedDateDesc(1L)).thenReturn(Optional.of(previousResult));

        // when
        var result = service.checkTextExercise(textExercise, config.getSimilarityThreshold(), config.getMinimumScore(), config.getMinimumSize());

        // then
        assertThat(result).isEqualTo(textPlagiarismResult);
        assertTrimmedSavedAndPrepared(result);
        verify(plagiarismService).deletePlagiarismResultKeepingEvidenceOfVerdicts(2L);
    }

    @Test
    void shouldExecuteChecksForProgrammingExercise() throws IOException, ProgrammingLanguageNotSupportedForPlagiarismDetectionException {
        // given
        var programmingExercise = new ProgrammingExercise();
        programmingExercise.setId(1L);
        var programmingPlagiarismResult = resultWithComparisonsOfSimilarity(10.0, 90.0, 50.0);
        when(programmingPlagiarismDetectionService.checkPlagiarism(1L, config.getSimilarityThreshold(), config.getMinimumScore(), config.getMinimumSize()))
                .thenReturn(programmingPlagiarismResult);

        // and
        var programmingLanguageFeature = new ProgrammingLanguageFeature(null, false, false, true, false, false, List.of(), false);
        when(programmingLanguageFeatureService.getProgrammingLanguageFeatures(any())).thenReturn(programmingLanguageFeature);

        // when
        var result = service.checkProgrammingExercise(programmingExercise, config.getSimilarityThreshold(), config.getMinimumScore(), config.getMinimumSize());

        // then
        assertThat(result).isEqualTo(programmingPlagiarismResult);
        assertThat(result.getExercise()).as("the stored result belongs to the checked exercise").isSameAs(programmingExercise);
        assertTrimmedSavedAndPrepared(result);
    }

    @Test
    void shouldThrowExceptionOnUnsupportedProgrammingLanguage() {
        // given
        var programmingExercise = new ProgrammingExercise();
        var programmingLanguageFeature = new ProgrammingLanguageFeature(null, false, false, false, false, false, List.of(), false);
        when(programmingLanguageFeatureService.getProgrammingLanguageFeatures(any())).thenReturn(programmingLanguageFeature);

        // expect
        assertThatThrownBy(() -> service.checkProgrammingExercise(programmingExercise, config.getSimilarityThreshold(), config.getMinimumScore(), config.getMinimumSize()))
                .isInstanceOf(ProgrammingLanguageNotSupportedForPlagiarismDetectionException.class);
    }

    @Test
    void shouldExecuteChecksWithJplagReportForProgrammingExercise() throws ProgrammingLanguageNotSupportedForPlagiarismDetectionException {
        // given
        var programmingExercise = new ProgrammingExercise();
        programmingExercise.setId(1L);
        var zipFile = Path.of("test.zip").toFile();
        when(programmingPlagiarismDetectionService.checkPlagiarismWithJPlagReport(1L, config.getSimilarityThreshold(), config.getMinimumScore(), config.getMinimumSize()))
                .thenReturn(zipFile);

        // and
        var programmingLanguageFeature = new ProgrammingLanguageFeature(null, false, false, true, false, false, List.of(), false);
        when(programmingLanguageFeatureService.getProgrammingLanguageFeatures(any())).thenReturn(programmingLanguageFeature);

        // when
        var result = service.checkProgrammingExerciseWithJplagReport(programmingExercise, config.getSimilarityThreshold(), config.getMinimumScore(), config.getMinimumSize());

        // then
        assertThat(result).isEqualTo(zipFile);
    }

    @Test
    void shouldThrowExceptionOnUnsupportedProgrammingLanguageForChecksWithJplagReport() {
        // given
        var programmingExercise = new ProgrammingExercise();
        var programmingLanguageFeature = new ProgrammingLanguageFeature(null, false, false, false, false, false, List.of(), false);
        when(programmingLanguageFeatureService.getProgrammingLanguageFeatures(any())).thenReturn(programmingLanguageFeature);

        // expect
        assertThatThrownBy(
                () -> service.checkProgrammingExerciseWithJplagReport(programmingExercise, config.getSimilarityThreshold(), config.getMinimumScore(), config.getMinimumSize()))
                .isInstanceOf(ProgrammingLanguageNotSupportedForPlagiarismDetectionException.class);
    }

    @Test
    void testCountTokensInFile_ValidContent() throws IOException {
        Path testFile = createTestFile("test.java", SIMPLE_JAVA_CONTENT);

        int result = FileUtil.countTokensInFile(testFile, 100, 0);

        assertThat(result).isGreaterThan(0);
        // The content should have tokens like: public, class, Test, public, static, void, main, String, args, System, out, println, Hello, World
        assertThat(result).isGreaterThanOrEqualTo(10);
    }

    @Test
    void testCountTokensInFile_EmptyFile() throws IOException {
        Path testFile = createTestFile("empty.java", "");

        int result = FileUtil.countTokensInFile(testFile, 100, 0);

        assertThat(result).isEqualTo(0);
    }

    @Test
    void testCountTokensInFile_ReachesMinimumSize() throws IOException {
        StringBuilder content = new StringBuilder();
        for (int i = 0; i < 50; i++) {
            content.append(COMPLEX_JAVA_CONTENT_TEMPLATE.formatted(i)).append(" ");
        }
        Path testFile = createTestFile("large.java", content.toString());

        int result = FileUtil.countTokensInFile(testFile, 100, 0);

        assertThat(result).isGreaterThanOrEqualTo(100);
    }

    @Test
    void testMeetsMinimumSize_ValidRepository() throws IOException {
        Repository repository = createMockRepository();
        ProgrammingExercise exercise = createProgrammingExercise(ProgrammingLanguage.JAVA);
        setupRepositoryWithFile("Test.java", SIMPLE_JAVA_CONTENT, repository);

        boolean result = ProgrammingPlagiarismDetectionService.meetsMinimumSize(repository, exercise, 5);

        assertThat(result).isTrue();
    }

    @Test
    void testMeetsMinimumSize_RepositoryDoesNotMeetMinimum() throws IOException {
        Repository repository = createMockRepository();
        ProgrammingExercise exercise = createProgrammingExercise(ProgrammingLanguage.JAVA);
        setupRepositoryWithFile("Test.java", MINIMAL_JAVA_CONTENT, repository);

        boolean result = ProgrammingPlagiarismDetectionService.meetsMinimumSize(repository, exercise, 100);

        assertThat(result).isFalse();
    }

    @Test
    void testMeetsMinimumSize_MultipleFiles() throws IOException {
        Repository repository = createMockRepository();
        ProgrammingExercise exercise = createProgrammingExercise(ProgrammingLanguage.JAVA);
        setupRepositoryWithMultipleFiles(repository);

        boolean result = ProgrammingPlagiarismDetectionService.meetsMinimumSize(repository, exercise, 20);

        assertThat(result).isTrue();
    }

    @Test
    void testMeetsMinimumSize_CountsTheMinimumItselfAsReached() throws IOException {
        Repository repository = createMockRepository();
        ProgrammingExercise exercise = createProgrammingExercise(ProgrammingLanguage.JAVA);
        // "class Test { }" has the two tokens "class" and "Test"
        setupRepositoryWithFile("Test.java", MINIMAL_JAVA_CONTENT, repository);

        assertThat(ProgrammingPlagiarismDetectionService.meetsMinimumSize(repository, exercise, 2)).isTrue();
        assertThat(ProgrammingPlagiarismDetectionService.meetsMinimumSize(repository, exercise, 3)).isFalse();
    }

    @Test
    void testMeetsMinimumSize_IncludesARepositoryWithoutLocalDirectory() throws IOException {
        Repository repository = createMockRepository();
        ProgrammingExercise exercise = createProgrammingExercise(ProgrammingLanguage.JAVA);
        when(repository.getLocalPath()).thenReturn(createTemporaryDirectory().resolve("missing"));

        assertThat(ProgrammingPlagiarismDetectionService.meetsMinimumSize(repository, exercise, 100)).isTrue();
    }

    @Test
    void testMeetsMinimumSize_IgnoresNonRelevantFiles() throws IOException {
        Repository repository = createMockRepository();
        ProgrammingExercise exercise = createProgrammingExercise(ProgrammingLanguage.JAVA);
        setupRepositoryWithMixedFiles(repository);

        boolean result = ProgrammingPlagiarismDetectionService.meetsMinimumSize(repository, exercise, 10);

        assertThat(result).isFalse(); // Only Java file should be counted
    }

    // Helper methods
    private ProgrammingExercise createProgrammingExercise(ProgrammingLanguage programmingLanguage) {
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        return ProgrammingExerciseFactory.generateProgrammingExercise(null, null, course, programmingLanguage);
    }

    private Repository createMockRepository() {
        return mock(Repository.class);
    }

    private Path createTestFile(String filename, String content) throws IOException {
        Path tempDir = createTemporaryDirectory();
        Path testFile = tempDir.resolve(filename);
        FileUtils.writeStringToFile(testFile.toFile(), content, StandardCharsets.UTF_8);
        return testFile;
    }

    private Path createTemporaryDirectory() throws IOException {
        return tempFileUtilService.createTempDirectory("plagiarismRepo");
    }

    private void setupRepositoryWithFile(String filename, String content, Repository repository) throws IOException {
        Path tempDir = createTemporaryDirectory();
        Path repoPath = tempDir.resolve("repo");
        Files.createDirectories(repoPath);
        lenient().when(repository.getLocalPath()).thenReturn(repoPath);

        Path file = repoPath.resolve(filename);
        FileUtils.writeStringToFile(file.toFile(), content, StandardCharsets.UTF_8);
    }

    private void setupRepositoryWithMultipleFiles(Repository repository) throws IOException {
        Path tempDir = createTemporaryDirectory();
        Path repoPath = tempDir.resolve("repo");
        Files.createDirectories(repoPath);
        lenient().when(repository.getLocalPath()).thenReturn(repoPath);

        // Create multiple Java files
        for (int i = 0; i < 3; i++) {
            Path javaFile = repoPath.resolve("Test" + i + ".java");
            String content = COMPLEX_JAVA_CONTENT_TEMPLATE.formatted(i);
            FileUtils.writeStringToFile(javaFile.toFile(), content, StandardCharsets.UTF_8);
        }
    }

    private void setupRepositoryWithMixedFiles(Repository repository) throws IOException {
        Path tempDir = createTemporaryDirectory();
        Path repoPath = tempDir.resolve("repo");
        Files.createDirectories(repoPath);
        lenient().when(repository.getLocalPath()).thenReturn(repoPath);

        // Create a Java file (relevant)
        Path javaFile = repoPath.resolve("Test.java");
        FileUtils.writeStringToFile(javaFile.toFile(), "public class Test { }", StandardCharsets.UTF_8);

        // Create a text file (not relevant)
        Path textFile = repoPath.resolve("readme.txt");
        FileUtils.writeStringToFile(textFile.toFile(), NON_JAVA_CONTENT, StandardCharsets.UTF_8);

    }

}
