package de.tum.cit.aet.artemis.plagiarism.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.lock.DistributedLock;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismResult;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.domain.TemplateProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;
import de.tum.cit.aet.artemis.text.api.TextSubmissionExportApi;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

/** A course lock that was lost during a long check must not cost the instructor the finished result, and a check that JPlag would refuse must not prepare anything. */
class PlagiarismCheckLockReleaseTest {

    @TempDir
    Path temporaryDirectory;

    private final DistributedLock lock = mock();

    private final JPlagService jplagService = mock();

    private final TempFileUtilService tempFileUtilService = mock();

    private final TextSubmissionExportApi exportApi = mock();

    private final Repository repository = mock();

    private final GitService gitService = mock(GitService.class,
            invocation -> invocation.getMethod().getReturnType() == Repository.class ? repository : RETURNS_DEFAULTS.answer(invocation));

    private final TextExercise textExercise = new TextExercise();

    private ProgrammingPlagiarismDetectionService programmingService;

    private TextPlagiarismDetectionService textService;

    @BeforeEach
    void setUp() throws IOException {
        var course = new Course();
        course.setId(8L);
        course.setShortName("course");
        DistributedDataProvider provider = mock();
        when(provider.getLock("plagiarism-check-course-8")).thenReturn(lock);
        when(lock.tryLock(Duration.ZERO)).thenReturn(true);
        doThrow(new IllegalMonitorStateException("attempt to unlock lock, not locked by current thread")).when(lock).unlock();
        var checkLockService = new PlagiarismCheckLockService(provider);

        PlagiarismService plagiarismService = mock();
        when(plagiarismService.filterForStudents()).thenReturn(_ -> true);
        when(tempFileUtilService.createTempDirectory(any(Path.class), anyString())).thenAnswer(_ -> Files.createDirectories(temporaryDirectory.resolve("repositories")));
        when(tempFileUtilService.createTempDirectory(anyString())).thenAnswer(_ -> Files.createDirectories(temporaryDirectory.resolve("texts")));
        when(repository.getLocalPath()).thenReturn(temporaryDirectory.resolve("repository"));

        var programmingExercise = new ProgrammingExercise();
        programmingExercise.setId(5L);
        programmingExercise.setCourse(course);
        programmingExercise.setShortName("ex");
        programmingExercise.generateAndSetProjectKey();
        programmingExercise.setProgrammingLanguage(ProgrammingLanguage.JAVA);
        programmingExercise.setTemplateParticipation(new TemplateProgrammingExerciseParticipation());
        ProgrammingExerciseTestRepository exerciseRepository = mock();
        when(exerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(5L)).thenReturn(programmingExercise);
        List<StudentParticipation> participations = Stream.of(1L, 2L).<StudentParticipation>map(id -> {
            var participation = new ProgrammingExerciseStudentParticipation();
            participation.setId(id);
            participation.setRepositoryUri("http://localhost/git/COURSEEX/courseex-student" + id + ".git");
            return participation;
        }).toList();
        StudentParticipationRepository participationRepository = mock();
        when(participationRepository.findAllForPlagiarism(anyLong(), anyInt())).thenReturn(participations);
        programmingService = new ProgrammingPlagiarismDetectionService(tempFileUtilService, exerciseRepository, plagiarismService, gitService, participationRepository,
                jplagService, mock(PlagiarismWebsocketService.class), checkLockService);
        ReflectionTestUtils.setField(programmingService, "repoDownloadClonePath", temporaryDirectory);

        textExercise.setId(6L);
        textExercise.setCourse(course);
        textExercise.setStudentParticipations(Set.of(textParticipation(1), textParticipation(2)));
        textService = new TextPlagiarismDetectionService(Optional.of(exportApi), mock(PlagiarismWebsocketService.class), checkLockService, plagiarismService, tempFileUtilService,
                jplagService);
    }

    private static StudentParticipation textParticipation(long id) {
        var participation = new StudentParticipation();
        participation.setId(id);
        var submission = new TextSubmission();
        submission.setId(id);
        submission.setText("Lorem ipsum dolor sit amet");
        submission.setSubmitted(true);
        submission.setParticipation(participation);
        participation.addSubmission(submission);
        return participation;
    }

    @Test
    void keepsTheResultWhenTheLockWasLost() throws IOException {
        var result = new PlagiarismResult();
        when(jplagService.compare(any(), any(), anyString(), anyDouble(), any())).thenReturn(result);
        var report = new File("report.zip");
        when(jplagService.report(any(), any(), anyDouble(), any())).thenReturn(report);

        assertThat(programmingService.checkPlagiarism(5L, 50f, 0, 0)).isSameAs(result);
        assertThat(programmingService.checkPlagiarismWithJPlagReport(5L, 50f, 0, 0)).isSameAs(report);
        assertThat(textService.checkPlagiarism(textExercise, 50f, 0, 0)).isSameAs(result);
    }

    @Test
    void refusesBeforePreparingSubmissionsAndKeepsTheReasonWhenTheLockWasLost() {
        doThrow(new BadRequestAlertException("Other plagiarism checks are running", "Plagiarism Check", "plagiarismCheckQueueFull")).when(jplagService).requireCapacity();

        assertThatThrownBy(() -> programmingService.checkPlagiarism(5L, 50f, 0, 0)).isInstanceOf(BadRequestAlertException.class).hasMessageContaining("are running");
        assertThatThrownBy(() -> programmingService.checkPlagiarismWithJPlagReport(5L, 50f, 0, 0)).isInstanceOf(BadRequestAlertException.class).hasMessageContaining("are running");
        assertThatThrownBy(() -> textService.checkPlagiarism(textExercise, 50f, 0, 0)).isInstanceOf(BadRequestAlertException.class).hasMessageContaining("are running");

        verify(lock, times(3)).unlock();
        verifyNoInteractions(gitService, exportApi, tempFileUtilService);
    }
}
