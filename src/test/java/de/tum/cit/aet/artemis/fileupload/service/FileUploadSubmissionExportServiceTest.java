package de.tum.cit.aet.artemis.fileupload.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIOException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.aet.artemis.core.service.FileService;
import de.tum.cit.aet.artemis.core.service.ZipFileService;
import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;

/**
 * Tests how the export selects and names the file of a file upload submission.
 */
class FileUploadSubmissionExportServiceTest {

    private final FileUploadSubmissionExportService service = new FileUploadSubmissionExportService(mock(ExerciseRepository.class), mock(ZipFileService.class),
            mock(FileService.class));

    private static FileUploadSubmission submissionWithFilePath(String filePath) {
        var submission = new FileUploadSubmission();
        submission.setFilePath(filePath);
        return submission;
    }

    @Test
    void exportOnlyReadsTheFileNamedByTheSubmission(@TempDir Path directory) throws Exception {
        var exercise = new FileUploadExercise();
        exercise.setId(7L);
        var submission = submissionWithFilePath("file-upload-exercises/7/submissions/9/final.txt");
        submission.setId(9L);
        Path source = directory.resolve("submission");
        FileUtils.writeStringToFile(source.resolve(".submission-pending.tmp").toFile(), "incomplete upload", StandardCharsets.UTF_8);
        Path export = directory.resolve("export.txt");

        try (var paths = mockStatic(FilePathConverter.class)) {
            paths.when(() -> FilePathConverter.buildFileUploadSubmissionPath(7L, 9L)).thenReturn(source);
            assertThatIOException().isThrownBy(() -> service.saveSubmissionToFile(exercise, submission, export.toFile()));
            assertThat(export).doesNotExist();

            FileUtils.writeStringToFile(source.resolve("final.txt").toFile(), "submitted bytes", StandardCharsets.UTF_8);
            service.saveSubmissionToFile(exercise, submission, export.toFile());
            assertThat(export).hasContent("submitted bytes");
        }
    }

    @Test
    void fileEndingIsTheEndOfTheFileNameFromTheFirstDot() {
        assertThat(service.getFileEndingForSubmission(submissionWithFilePath("/api/fileupload/files/1/2/solution.tar.gz"))).isEqualTo(".tar.gz");
    }

    @Test
    void fileNameWithoutADotHasNoEnding() {
        assertThat(service.getFileEndingForSubmission(submissionWithFilePath("/api/fileupload/files/1/2/solution"))).isEmpty();
    }

    @Test
    void submissionWithoutFileHasNoEnding() {
        assertThat(service.getFileEndingForSubmission(submissionWithFilePath(null))).isEmpty();
    }
}
