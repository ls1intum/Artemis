package de.tum.cit.aet.artemis.fileupload.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockStatic;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;

class FileUploadSubmissionTest {

    @TempDir
    Path directory;

    @Test
    void keepsTheReplacementWhenALegacyFilenameRefersToTheSameFile() throws Exception {
        var exercise = new FileUploadExercise();
        exercise.setId(3L);
        var participation = new StudentParticipation();
        participation.setExercise(exercise);
        var old = new FileUploadSubmission();
        old.setId(4L);
        old.setFilePath("answer.pdf");
        participation.addSubmission(old);
        Path replacement = writeFile(directory.resolve("answer.pdf"), "new answer");

        try (var paths = mockStatic(FilePathConverter.class)) {
            paths.when(() -> FilePathConverter.buildFileUploadSubmissionPath(3L, 4L)).thenReturn(directory);
            old.deleteReplacedFile(replacement);
            paths.verify(() -> FilePathConverter.buildFileUploadSubmissionPath(3L, 4L));
        }

        assertThat(replacement).hasContent("new answer");
    }

    @Test
    void leavesFilesAloneWhenADetachedLegacySubmissionHasNoStorageLocation() throws Exception {
        var old = new FileUploadSubmission();
        old.setFilePath("answer.pdf");
        Path unrelated = writeFile(directory.resolve("answer.pdf"), "another submission");
        Path replacement = writeFile(directory.resolve("replacement.pdf"), "new answer");

        old.deleteReplacedFile(replacement);

        assertThat(unrelated).hasContent("another submission");
        assertThat(replacement).hasContent("new answer");
    }

    @Test
    void leavesTheReplacementAvailableWhenTheOldPathCannotBeDeleted() throws Exception {
        var old = new FileUploadSubmission();
        old.setFilePath("file-upload-exercises/3/submissions/4/old.pdf");
        Path otherFile = writeFile(directory.resolve("old.pdf").resolve("other.pdf"), "other answer");
        Path replacement = writeFile(directory.resolve("replacement.pdf"), "new answer");

        try (var paths = mockStatic(FilePathConverter.class)) {
            paths.when(() -> FilePathConverter.buildFileUploadSubmissionPath(3L, 4L)).thenReturn(directory);
            old.deleteReplacedFile(replacement);
        }

        assertThat(replacement).hasContent("new answer");
        assertThat(otherFile).hasContent("other answer");
    }

    private Path writeFile(Path path, String content) throws IOException {
        FileUtils.writeStringToFile(path.toFile(), content, StandardCharsets.UTF_8);
        return path;
    }
}
