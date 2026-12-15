package de.tum.cit.aet.artemis.fileupload.service;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.regex.Pattern;

import org.apache.commons.io.FileUtils;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.core.service.FileService;
import de.tum.cit.aet.artemis.core.service.ZipFileService;
import de.tum.cit.aet.artemis.core.util.FileSystemLocation;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.service.SubmissionExportService;
import de.tum.cit.aet.artemis.fileupload.config.FileUploadEnabled;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;

@Conditional(FileUploadEnabled.class)
@Lazy
@Service
public class FileUploadSubmissionExportService extends SubmissionExportService {

    public FileUploadSubmissionExportService(ExerciseRepository exerciseRepository, ZipFileService zipFileService, FileService fileService) {
        super(exerciseRepository, zipFileService, fileService);
    }

    @Override
    protected void saveSubmissionToFile(Exercise exercise, Submission submission, File file) throws IOException {

        String storedFile = ((FileUploadSubmission) submission).getFilePath();
        if (storedFile == null) {
            throw new IOException("Cannot export submission " + submission.getId() + " for exercise " + exercise.getId() + " because the file path is null.");
        }

        Path currentFile = new FileSystemLocation.FileUploadSubmission(exercise.getId(), submission.getId(), storedFile).path();
        FileUtils.copyFile(currentFile.toFile(), file);
    }

    @Override
    protected String getFileEndingForSubmission(Submission submission) {
        if (((FileUploadSubmission) submission).getFilePath() == null) {
            return ""; // submission will be ignored by saveSubmissionToFile
        }
        else {
            String[] parts = ((FileUploadSubmission) submission).getFilePath().split(Pattern.quote(File.separator));
            String fileName = parts[parts.length - 1];
            int endingIndex = fileName.indexOf('.');
            // a file name without a dot has no ending
            return endingIndex < 0 ? "" : fileName.substring(endingIndex);
        }
    }
}
