package de.tum.cit.aet.artemis.admin.service.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintRepository;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseExportService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingFeedbackSynthesizerService;

/**
 * A data export is the student's own copy of their work, so an export that quietly lacks their code is the one outcome
 * that must not happen: it looks complete and is wrong, and neither the student nor an administrator can tell.
 */
class DataExportExerciseCreationServiceTest {

    private static final String NOTE = "REPOSITORIES_MISSING.md";

    private ProgrammingExerciseExportService programmingExerciseExportService;

    private DataExportExerciseCreationService dataExportExerciseCreationService;

    private ProgrammingExercise programmingExercise;

    private User student;

    @TempDir
    Path exercisesDir;

    @BeforeEach
    void setUp() {
        programmingExerciseExportService = mock(ProgrammingExerciseExportService.class);
        dataExportExerciseCreationService = new DataExportExerciseCreationService(programmingExerciseExportService, mock(DataExportQuizExerciseCreationService.class),
                Optional.empty(), Optional.empty(), mock(ComplaintRepository.class), mock(ExerciseRepository.class), mock(ResultService.class),
                mock(AuthorizationCheckService.class), mock(ProgrammingFeedbackSynthesizerService.class));

        programmingExercise = new ProgrammingExercise();
        programmingExercise.setId(1L);
        programmingExercise.setTitle("Sorting Algorithms");
        programmingExercise.setCourse(new Course());

        student = new User();
        student.setId(7L);
    }

    @Test
    void shouldRecordTheRepositoriesItCouldNotExport() throws Exception {
        // The export service reports a repository it could not export by adding to the list it is handed, and carries
        // on with the others. That list used to be a throwaway that nobody read.
        doAnswer(invocation -> {
            invocation.getArgument(4, List.class).add("Failed to export the student repository with participation: 42");
            return List.of();
        }).when(programmingExerciseExportService).exportStudentRepositories(any(), any(), any(), any(), anyList(), any(), any());

        dataExportExerciseCreationService.createProgrammingExerciseExport(programmingExercise, exercisesDir, student);

        Path note = exerciseDirectory().resolve(NOTE);
        assertThat(note).as("an export missing the student's code has to say so").exists();
        assertThat(Files.readString(note)).contains("participation: 42").contains("request a new export");
    }

    @Test
    void shouldNotLeaveANoteWhenEveryRepositoryWasExported() throws Exception {
        dataExportExerciseCreationService.createProgrammingExerciseExport(programmingExercise, exercisesDir, student);

        assertThat(exerciseDirectory().resolve(NOTE)).as("a complete export must not worry the student").doesNotExist();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void exportsOnlyTheRecordedSubmissionFile(boolean submittedFileExists, @TempDir Path storage) throws Exception {
        var exercise = exerciseWithFileUploadSubmission();

        FileUtils.writeStringToFile(storage.resolve(".submission-pending.tmp").toFile(), "incomplete upload", StandardCharsets.UTF_8);
        if (submittedFileExists) {
            FileUtils.writeStringToFile(storage.resolve("final.pdf").toFile(), "submitted bytes", StandardCharsets.UTF_8);
        }
        try (var paths = mockStatic(FilePathConverter.class)) {
            paths.when(() -> FilePathConverter.buildFileUploadSubmissionPath(12L, 18L)).thenReturn(storage);
            dataExportExerciseCreationService.createNonProgrammingExerciseExport(exercise, exercisesDir, student);
        }

        Path export = exerciseDirectory();
        assertThat(export.resolve(".submission-pending.tmp")).doesNotExist();
        if (submittedFileExists) {
            assertThat(export.resolve("final.pdf")).hasContent("submitted bytes");
            assertThat(export.resolve("submission_file_no_longer_exists.md")).doesNotExist();
        }
        else {
            assertThat(export.resolve("final.pdf")).doesNotExist();
            assertThat(export.resolve("submission_file_no_longer_exists.md")).isRegularFile();
        }
    }

    @Test
    void recordsAMissingFileWhenCopyingAnExistingSubmissionFails(@TempDir Path storage) throws Exception {
        var exercise = exerciseWithFileUploadSubmission();
        Path submittedFile = storage.resolve("final.pdf");
        FileUtils.writeStringToFile(submittedFile.toFile(), "submitted bytes", StandardCharsets.UTF_8);
        try (var paths = mockStatic(FilePathConverter.class); var copies = mockStatic(FileUtils.class, CALLS_REAL_METHODS)) {
            paths.when(() -> FilePathConverter.buildFileUploadSubmissionPath(12L, 18L)).thenReturn(storage);
            copies.when(() -> FileUtils.copyFileToDirectory(any(File.class), any(File.class))).thenThrow(new IOException("Could not read submitted file"));

            dataExportExerciseCreationService.createNonProgrammingExerciseExport(exercise, exercisesDir, student);

            Path export = exerciseDirectory();
            copies.verify(() -> FileUtils.copyFileToDirectory(submittedFile.toFile(), export.toFile()));
        }

        assertThat(exerciseDirectory().resolve("final.pdf")).doesNotExist();
        assertThat(exerciseDirectory().resolve("submission_file_no_longer_exists.md")).content().contains("Your submitted file");
    }

    private FileUploadExercise exerciseWithFileUploadSubmission() {
        var exercise = new FileUploadExercise();
        exercise.setId(12L);
        exercise.setTitle("Portfolio");
        exercise.setCourse(new Course());
        var participation = new StudentParticipation();
        participation.setId(15L);
        participation.setExercise(exercise);
        exercise.setStudentParticipations(Set.of(participation));
        var submission = new FileUploadSubmission();
        submission.setId(18L);
        submission.setFilePath("file-upload-exercises/12/submissions/18/final.pdf");
        participation.addSubmission(submission);

        return exercise;
    }

    /**
     * @return the directory the export created for the exercise, whose name carries its sanitized title
     */
    private Path exerciseDirectory() throws Exception {
        try (var entries = Files.list(exercisesDir)) {
            return entries.findFirst().orElseThrow(() -> new AssertionError("the export did not create a directory for the exercise"));
        }
    }
}
