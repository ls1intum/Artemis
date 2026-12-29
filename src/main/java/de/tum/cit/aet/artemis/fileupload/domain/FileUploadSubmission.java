package de.tum.cit.aet.artemis.fileupload.domain;

import java.util.Optional;

import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;

import de.tum.cit.aet.artemis.core.util.FileSystemLocation;
import de.tum.cit.aet.artemis.core.util.PublicFileUrl;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;

/**
 * A FileUploadSubmission.
 */
@Entity
@DiscriminatorValue(value = "F")
public class FileUploadSubmission extends Submission {

    @Override
    public String getSubmissionExerciseType() {
        return "file-upload";
    }

    /**
     * The path the submitted file is served under, relative to {@code api/core/files/}, as
     * {@link de.tum.cit.aet.artemis.core.util.PublicFileUrl.FileUploadSubmission} renders it.
     * <p>
     * <b>The one file reference column that is not reduced to a filename, and deliberately so.</b> Every other column holds a filename and lets the owning entity supply the
     * ids its URL and its directory need. A submission cannot: its file lives under {@code file-upload-exercises/{exerciseId}/{submissionId}/}, and the exercise id is not a
     * property of a submission at all. It is reachable only by navigating {@code participation.exercise}, and not every caller can count on that navigation:
     * {@code FileUploadSubmissionDTO#of} already branches on the participation being absent or an uninitialised proxy, so a URL built from it would sometimes be missing.
     * Reducing this column would therefore trade a self-contained value for one that cannot always be read back.
     */
    @Column(name = "file_path")
    private String filePath;

    /**
     * The location of the uploaded file on disk.
     * <p>
     * The location comes from the stored value, which carries both ids, and only from the participation when it does not. That order makes the answer independent of an association
     * being initialised, so that a deletion whose graph is not loaded does not silently leak the file.
     *
     * @return the location of the file, or empty when there is no file, or when the stored value names no location and the exercise is not known
     */
    public Optional<FileSystemLocation> fileLocation() {
        if (filePath == null) {
            return Optional.empty();
        }
        return PublicFileUrl.FileUploadSubmission.ofStoredValue(filePath).flatMap(FileSystemLocation::of).or(this::locationFromParticipation);
    }

    /**
     * The fallback for a value that is not a whole submission path, which is nothing this application writes but is cheap to survive.
     *
     * @return the location built from the exercise of this submission's participation, or empty when that is not reachable
     */
    private Optional<FileSystemLocation> locationFromParticipation() {
        Exercise exercise = getParticipation() != null ? getParticipation().getExercise() : null;
        if (exercise == null || exercise.getId() == null || getId() == null) {
            return Optional.empty();
        }
        return Optional.of(new FileSystemLocation.FileUploadSubmission(exercise.getId(), getId(), filePath));
    }

    public String getFilePath() {
        return filePath;
    }

    public void setFilePath(String filePath) {
        this.filePath = filePath;
    }

    @Override
    public boolean isEmpty() {
        return filePath == null;
    }

    @Override
    public String toString() {
        return "FileUploadSubmission{" + "id=" + getId() + ", filePath='" + getFilePath() + "'" + "}";
    }
}
