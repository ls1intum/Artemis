package de.tum.cit.aet.artemis.fileupload.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.core.util.FileSystemLocation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;

class FileUploadSubmissionTest {

    @Test
    void aLegacyFilenameIsLocatedThroughTheExercise() {
        var exercise = new FileUploadExercise();
        exercise.setId(3L);
        var participation = new StudentParticipation();
        participation.setExercise(exercise);
        var submission = new FileUploadSubmission();
        submission.setId(4L);
        submission.setFilePath("answer.pdf");
        participation.addSubmission(submission);

        assertThat(submission.fileLocation()).contains(new FileSystemLocation.FileUploadSubmission(3L, 4L, "answer.pdf"));
    }

    @Test
    void aLegacyFilenameOfADetachedSubmissionHasNoLocation() {
        var submission = new FileUploadSubmission();
        submission.setFilePath("answer.pdf");

        assertThat(submission.fileLocation()).isEmpty();
    }
}
