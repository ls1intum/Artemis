package de.tum.cit.aet.artemis.fileupload.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.EmptyFileException;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableException;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.lock.DistributedLock;
import de.tum.cit.aet.artemis.core.service.file.FileUploadService;
import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.api.ExamSubmissionApi;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.exercise.service.ParticipationService;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.fileupload.repository.FileUploadSubmissionRepository;

@ExtendWith(MockitoExtension.class)
class FileUploadSubmissionServiceTest {

    @Mock
    private ParticipationService participationService;

    @Mock
    private DistributedDataProvider distributedDataProvider;

    @Mock
    private FileUploadService fileUploadService;

    @Mock
    private FileUploadSubmissionRepository repository;

    @Mock
    private ExerciseDateService exerciseDateService;

    @Mock
    private ExamSubmissionApi examSubmissionApi;

    private static final String REPLACEMENT = "file-upload-exercises/3/submissions/4/b.pdf";

    private FileUploadSubmissionService service;

    private final DistributedLock lock = mock(DistributedLock.class);

    private final User user = new User();

    private final FileUploadExercise exercise = new FileUploadExercise();

    private final StudentParticipation participation = new StudentParticipation();

    private final FileUploadSubmission update = new FileUploadSubmission();

    @BeforeEach
    void setUp() {
        service = new FileUploadSubmissionService(repository, mock(), mock(), participationService, mock(), mock(), fileUploadService, mock(), mock(), exerciseDateService, mock(),
                mock(), mock(), Optional.empty(), mock(), distributedDataProvider, Optional.of(examSubmissionApi), mock(), Optional.empty());
        user.setId(1L);
        var team = new Team();
        team.setId(2L);
        exercise.setId(3L);
        exercise.setMode(ExerciseMode.TEAM);
        exercise.setCourse(new Course());
        participation.setParticipant(team);
        participation.setExercise(exercise);
        participation.setInitializationState(InitializationState.FINISHED);
        update.setId(4L);
    }

    private void givenTeamLock(boolean available) {
        when(participationService.findSubmitParticipant(exercise, user)).thenReturn(participation.getParticipant());
        when(distributedDataProvider.getLock("file-upload-submission:3:2")).thenReturn(lock);
        when(lock.tryLock(any(Duration.class))).thenReturn(available);
    }

    /** Uploads b.pdf in place of the file with the given stored path. All files of the submission are in the given directory. */
    private FileUploadSubmission replaceFile(String storedPath, Path directory) throws Exception {
        var old = new FileUploadSubmission();
        old.setId(update.getId());
        old.setFilePath(storedPath);
        participation.addSubmission(old);
        var file = new MockMultipartFile("file", "b.pdf", "application/pdf", new byte[] { 1 });
        givenTeamLock(true);
        when(participationService.findOneByExerciseAndStudentWithEagerSubmissionsAnyState(exercise, user)).thenReturn(Optional.of(participation));
        when(fileUploadService.saveSubmissionFile(file, 3L, 4L, true)).thenReturn(REPLACEMENT);
        when(repository.save(update)).thenReturn(update);
        writeFile(directory.resolve("b.pdf"), "new answer");
        try (var paths = mockStatic(FilePathConverter.class)) {
            paths.when(() -> FilePathConverter.buildFileUploadSubmissionPath(3L, 4L)).thenReturn(directory);
            return service.handleFileUploadSubmission(update, file, exercise, user);
        }
    }

    private static Path writeFile(Path path, String content) throws IOException {
        FileUtils.writeStringToFile(path.toFile(), content, StandardCharsets.UTF_8);
        return path;
    }

    @Test
    void holdsTheTeamLockFromTheSubmissionReadThroughReplacementCleanup(@TempDir Path directory) throws Exception {
        Path replaced = writeFile(directory.resolve("a.pdf"), "old answer");
        doAnswer(invocation -> {
            assertThat(replaced).as("the replaced file is deleted before the lock is released").doesNotExist();
            return null;
        }).when(lock).unlock();

        assertThat(replaceFile("file-upload-exercises/3/submissions/4/a.pdf", directory).getFilePath()).isEqualTo(REPLACEMENT);

        assertThat(directory.resolve("b.pdf")).hasContent("new answer");
        var order = inOrder(lock, participationService, fileUploadService, repository);
        order.verify(lock).tryLock(any(Duration.class));
        order.verify(participationService).findOneByExerciseAndStudentWithEagerSubmissionsAnyState(exercise, user);
        order.verify(fileUploadService).saveSubmissionFile(any(), eq(3L), eq(4L), eq(true));
        order.verify(repository).save(update);
        order.verify(lock).unlock();
    }

    @Test
    void keepsTheReplacementWhenALegacyFilenameRefersToTheSameFile(@TempDir Path directory) throws Exception {
        replaceFile("b.pdf", directory);

        assertThat(directory.resolve("b.pdf")).hasContent("new answer");
    }

    @Test
    void acceptsTheUploadWhenTheReplacedFileCannotBeDeleted(@TempDir Path directory) throws Exception {
        // a directory that is not empty cannot be deleted
        Path otherFile = writeFile(directory.resolve("a.pdf").resolve("other.pdf"), "other answer");

        assertThat(replaceFile("file-upload-exercises/3/submissions/4/a.pdf", directory).getFilePath()).isEqualTo(REPLACEMENT);

        assertThat(directory.resolve("b.pdf")).hasContent("new answer");
        assertThat(otherFile).hasContent("other answer");
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void interruptedUploadRemovesOnlyANewlyReservedSubmission(boolean firstUpload) throws Exception {
        var file = new MockMultipartFile("file", "answer.pdf", "application/pdf", new byte[] { 1 });
        var input = new FileUploadSubmission();
        if (firstUpload) {
            when(repository.save(input)).thenReturn(update);
        }
        else {
            input.setId(update.getId());
            update.setFilePath("file-upload-exercises/3/submissions/4/previous.pdf");
            participation.addSubmission(update);
        }
        givenTeamLock(true);
        when(participationService.findOneByExerciseAndStudentWithEagerSubmissionsAnyState(exercise, user)).thenReturn(Optional.of(participation));
        var failure = new IOException("Upload interrupted");
        when(fileUploadService.saveSubmissionFile(file, 3L, 4L, !firstUpload)).thenThrow(failure);

        assertThatThrownBy(() -> service.handleFileUploadSubmission(input, file, exercise, user)).isSameAs(failure);

        if (firstUpload) {
            verify(repository).deleteById(4L);
        }
        else {
            verifyNoInteractions(repository);
            assertThat(update.getFilePath()).endsWith("/previous.pdf");
        }
        verify(lock).unlock();
    }

    @Test
    void reportsBothTheUploadFailureAndAFailedReservationCleanup() throws Exception {
        givenTeamLock(true);
        when(participationService.findOneByExerciseAndStudentWithEagerSubmissionsAnyState(exercise, user)).thenReturn(Optional.of(participation));
        var input = new FileUploadSubmission();
        when(repository.save(input)).thenReturn(update);
        var file = new MockMultipartFile("file", new byte[] { 1 });
        var uploadFailure = new IOException("Upload interrupted");
        when(fileUploadService.saveSubmissionFile(file, 3L, 4L, false)).thenThrow(uploadFailure);
        var cleanupFailure = new IllegalStateException("Reservation cleanup failed");
        doThrow(cleanupFailure).when(repository).deleteById(4L);

        assertThatThrownBy(() -> service.handleFileUploadSubmission(input, file, exercise, user)).isSameAs(uploadFailure).hasSuppressedException(cleanupFailure);

        verify(lock).unlock();
    }

    @Test
    void rejectsAnUploadWithoutAParticipantBeforeLocking() {
        var file = new MockMultipartFile("file", new byte[] { 1 });

        assertThatThrownBy(() -> service.handleFileUploadSubmission(update, file, exercise, user)).isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FAILED_DEPENDENCY));

        verifyNoInteractions(distributedDataProvider, fileUploadService, repository);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void rejectsAnUploadWhenTheCurrentParticipationNoLongerHasTheLockedOwner(boolean reassignedToAnotherTeam) {
        givenTeamLock(true);
        var changedParticipation = new StudentParticipation();
        if (reassignedToAnotherTeam) {
            var otherTeam = new Team();
            otherTeam.setId(5L);
            changedParticipation.setParticipant(otherTeam);
        }
        when(participationService.findOneByExerciseAndStudentWithEagerSubmissionsAnyState(exercise, user)).thenReturn(Optional.of(changedParticipation));
        var file = new MockMultipartFile("file", new byte[] { 1 });

        assertThatThrownBy(() -> service.handleFileUploadSubmission(update, file, exercise, user)).isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        verifyNoInteractions(fileUploadService, repository);
        verify(lock).unlock();
    }

    @Test
    void rejectsAnUpdateWhoseSubmissionIsAbsentFromTheLockedParticipation() {
        givenTeamLock(true);
        when(participationService.findOneByExerciseAndStudentWithEagerSubmissionsAnyState(exercise, user)).thenReturn(Optional.of(participation));
        var file = new MockMultipartFile("file", new byte[] { 1 });

        assertThatThrownBy(() -> service.handleFileUploadSubmission(update, file, exercise, user)).isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        verifyNoInteractions(fileUploadService, repository);
        verify(lock).unlock();
    }

    @Test
    void checksWhetherTheExamIsStillOpenAfterAcquiringTheLock() {
        exercise.setCourse(null);
        exercise.setExerciseGroup(new ExerciseGroup());
        givenTeamLock(true);
        doThrow(new AccessForbiddenException()).when(examSubmissionApi).checkSubmissionAllowanceElseThrow(exercise, user);
        var file = new MockMultipartFile("file", new byte[] { 1 });

        assertThatThrownBy(() -> service.handleFileUploadSubmission(update, file, exercise, user)).isInstanceOf(AccessForbiddenException.class);

        var order = inOrder(lock, examSubmissionApi);
        order.verify(lock).tryLock(any(Duration.class));
        order.verify(examSubmissionApi).checkSubmissionAllowanceElseThrow(exercise, user);
        order.verify(lock).unlock();
        verify(examSubmissionApi, never()).preventMultipleSubmissions(exercise, update, user);
        verifyNoInteractions(fileUploadService, repository);
    }

    @Test
    void releasesTheTeamLockWhenTheFileIsRejected() {
        givenTeamLock(true);
        when(participationService.findOneByExerciseAndStudentWithEagerSubmissionsAnyState(exercise, user)).thenReturn(Optional.of(participation));
        var empty = new MockMultipartFile("file", new byte[0]);

        assertThatThrownBy(() -> service.handleFileUploadSubmission(update, empty, exercise, user)).isInstanceOf(EmptyFileException.class);

        verify(lock).unlock();
        verifyNoInteractions(fileUploadService, repository);
    }

    @Test
    void leavesTheSubmissionUntouchedWhenAnotherTeamMemberHoldsTheLock() {
        givenTeamLock(false);
        var file = new MockMultipartFile("file", new byte[] { 1 });
        assertThatThrownBy(() -> service.handleFileUploadSubmission(update, file, exercise, user)).isInstanceOf(ServiceUnavailableException.class);

        verify(lock).tryLock(Duration.ofSeconds(10));
        verify(lock, never()).unlock();
        verify(participationService, never()).findOneByExerciseAndStudentWithEagerSubmissionsAnyState(exercise, user);
        verifyNoInteractions(fileUploadService, repository);
    }
}
