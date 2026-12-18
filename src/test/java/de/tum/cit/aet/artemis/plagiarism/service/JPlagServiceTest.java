package de.tum.cit.aet.artemis.plagiarism.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.stubbing.Answer;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorException;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableException;
import de.tum.cit.aet.artemis.core.service.FileService;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.jplag.AnalysisRejectedException;
import de.tum.cit.aet.jplag.AnalysisResult;
import de.tum.cit.aet.jplag.JobOptions;
import de.tum.cit.aet.jplag.JplagClient;
import de.tum.cit.aet.jplag.WorkerUnavailableException;

class JPlagServiceTest {

    @TempDir
    Path temporaryDirectory;

    private final JplagClient jplag = mock();

    private final JsonMapper mapper = JsonMapper.builder().build();

    private final JPlagService service = new JPlagService(jplag, mapper, mock(TempFileUtilService.class), mock(FileService.class));

    @ParameterizedTest
    @CsvSource({ "4508-student, student", "4508-user1.test.com, user1.test.com", "4508-user-name, user-name", "4508-user-name.test.com, user-name.test.com",
            "4508-user_1.test.com, user_1.test.com", "4508-student.txt, student.txt" })
    void preservesProgrammingStudentLogin(String name, String expectedLogin) throws IOException {
        assertComparison(new ProgrammingExercise(), name, expectedLogin, "JAVA", "template", "src/Main.java");
    }

    @ParameterizedTest
    @CsvSource({ "4508-student.txt, student", "4508-user1.test.com.txt, user1.test.com", "4508-user-name.txt, user-name", "4508-user-name.test.com.txt, user-name.test.com",
            "4508-user_1.test.com.txt, user_1.test.com", "4508-student.txt.txt, student.txt" })
    void preservesTextStudentLoginWithoutExportFileExtension(String name, String expectedLogin) throws IOException {
        assertComparison(new TextExercise(), name, expectedLogin, "TEXT", null, null);
    }

    private void assertComparison(Exercise exercise, String name, String expectedLogin, String language, String template, String file) throws IOException {
        var sources = temporaryDirectory.resolve("submissions");
        var token = new AnalysisResult.Element(file, 1, 2, 7, 2, 4);
        var submission = new AnalysisResult.Submission(1, List.of(token));
        var pair = new AnalysisResult.Comparison(name, "2-other", 77.5, List.of(new AnalysisResult.Match(0, 0, 1)));
        var response = new AnalysisResult(1234, new int[] { 0, 0, 0, 0, 0, 0, 0, 1, 0, 0 }, List.of(pair), Map.of(name, submission, "2-other", submission));
        doAnswer(invocation -> {
            Path output = invocation.getArgument(2);
            mapper.writeValue(output.toFile(), response);
            return null;
        }).when(jplag).submit(eq(new JobOptions(language, 60, template, false)), eq(sources), any());

        var result = service.compare(exercise, sources, language, 60, template);

        assertThat(result.getExercise()).isSameAs(exercise);
        assertThat(result.getDuration()).isEqualTo(1234);
        assertThat(result.getSimilarityDistribution()).containsExactly(0, 0, 0, 0, 0, 0, 0, 1, 0, 0);
        assertThat(result.getComparisons()).singleElement().satisfies(comparison -> {
            assertThat(comparison.getSimilarity()).isEqualTo(77.5);
            assertThat(comparison.getPlagiarismResult()).isSameAs(result);
            var first = comparison.getSubmissionAElseThrow();
            assertThat(first.getStudentLogin()).isEqualTo(expectedLogin);
            assertThat(first.getSubmissionId()).isEqualTo(4508L);
            assertThat(first.getElements()).singleElement().satisfies(element -> {
                assertThat(element.getPlagiarismSubmission()).isSameAs(first);
                assertThat(element.getFile()).isEqualTo(file);
                assertThat(element.getLine()).isEqualTo(1);
                assertThat(element.getColumn()).isEqualTo(2);
                assertThat(element.getEndLine()).isEqualTo(2);
                assertThat(element.getEndColumn()).isEqualTo(4);
            });
            assertThat(comparison.getMatches()).singleElement().satisfies(match -> assertThat(match.getLength()).isOne());
        });
    }

    @Test
    void overlappingReportDownloadsKeepTheirOwnFiles() throws IOException {
        var files = mock(FileService.class);
        var reports = new JPlagService(jplag, mapper, new TempFileUtilService(temporaryDirectory), files);
        var exercise = mock(ProgrammingExercise.class);
        when(exercise.getProjectKey()).thenReturn("COURSEEX");
        when(exercise.getProgrammingLanguage()).thenReturn(ProgrammingLanguage.JAVA);
        var sources = temporaryDirectory.resolve("sources");
        var options = new JobOptions("JAVA", 50, "template", true);
        doAnswer(writeResponse("first report")).doAnswer(writeResponse("second report")).when(jplag).submit(eq(options), eq(sources), any());

        var first = reports.report(exercise, sources, 50, "template").toPath();
        var second = reports.report(exercise, sources, 50, "template").toPath();

        assertThat(first).hasFileName("COURSEEX-JPlag-Report.zip").hasContent("first report");
        assertThat(second).hasFileName("COURSEEX-JPlag-Report.zip").hasContent("second report");
        verify(files).scheduleDirectoryPathForRecursiveDeletion(first.getParent(), 5);
        verify(files).scheduleDirectoryPathForRecursiveDeletion(second.getParent(), 5);
    }

    private static Answer<Void> writeResponse(String response) {
        return invocation -> {
            Path output = invocation.getArgument(2);
            FileUtils.writeStringToFile(output.toFile(), response, StandardCharsets.UTF_8);
            return null;
        };
    }

    @Test
    void rejectsInvalidSubmissions() throws IOException {
        doThrow(new AnalysisRejectedException("Insufficient submissions")).when(jplag).submit(any(), any(), any());
        assertThatThrownBy(() -> service.compare(new TextExercise(), temporaryDirectory.resolve("sources"), "TEXT", 50, null)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("Insufficient submissions");
    }

    @Test
    void reportsInvalidWorkerJsonAsServerError() throws IOException {
        doAnswer(writeResponse("incomplete response")).when(jplag).submit(any(), any(), any());
        assertThatThrownBy(() -> service.compare(new TextExercise(), temporaryDirectory.resolve("sources"), "TEXT", 50, null)).isInstanceOf(InternalServerErrorException.class)
                .hasMessageContaining("JPlag worker response");
    }

    @Test
    void reportsAMissingWorkerOrEngineAsUnavailableWithoutDeploymentDetails() throws IOException {
        doThrow(new WorkerUnavailableException("The JPlag engine is not installed in /opt/artemis/artemis-jplag")).when(jplag).submit(any(), any(), any());
        assertThatThrownBy(() -> service.compare(new TextExercise(), temporaryDirectory.resolve("sources"), "TEXT", 50, null)).isInstanceOf(ServiceUnavailableException.class)
                .hasMessageNotContaining("/opt/artemis");
    }

    @Test
    void reportsFailedWorkerAsServerError() throws IOException {
        doThrow(new IOException("Worker timed out")).when(jplag).submit(any(), any(), any());
        assertThatThrownBy(() -> service.compare(new TextExercise(), temporaryDirectory.resolve("sources"), "TEXT", 50, null)).isInstanceOf(InternalServerErrorException.class)
                .hasRootCauseMessage("Worker timed out");
    }
}
