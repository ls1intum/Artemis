package de.tum.cit.aet.artemis.exam.service.summary;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.core.util.FileSystemLocation;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryQuizResult;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.FileUploadSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ModelingSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ProgrammingSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.SubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.TextSegmentDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.TextSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

/**
 * Builds the type specific part of an exercise of the exam summary document from a submission.
 * <p>
 * Nothing here decides who may see the document. Content that reveals a solution or a score is only added if the caller states that the results are visible.
 * Not a Spring bean; it is a part of {@link ExamSummaryDocumentService}.
 */
final class ExamSummarySubmissionDetailsBuilder {

    private static final Logger log = LoggerFactory.getLogger(ExamSummarySubmissionDetailsBuilder.class);

    private static final int HASH_BUFFER_SIZE = 8192;

    private ExamSummarySubmissionDetailsBuilder() {
    }

    /**
     * @param exercise      the exercise of the submission
     * @param participation the participation of the student
     * @param submission    the latest submission, which was submitted
     * @param visibleResult the completed result the profile may see, null if there is none or it is not visible
     * @param quizResult    whether this quiz submission may show solutions and correctness
     * @param segments      the parts of a text answer that feedback refers to, see {@link ExamSummaryFeedbackBuilder}
     * @return the content of the submission, null for an exercise type that has none
     */
    @Nullable
    static SubmissionDetailsDTO build(Exercise exercise, @Nullable StudentParticipation participation, Submission submission, @Nullable Result visibleResult,
            ExamSummaryQuizResult quizResult, List<TextSegmentDTO> segments) {
        if (submission instanceof TextSubmission textSubmission) {
            String text = textSubmission.getText();
            var limited = ExamSummaryTextLimiter.limit(text, ExamSummaryTextLimiter.MAX_ANSWER_LENGTH);
            return new TextSubmissionDetailsDTO(limited.text(), textSubmission.getLanguage() == null ? null : textSubmission.getLanguage().name(), textSubmission.countWords(),
                    text == null ? 0 : text.length(), segments, limited.truncation());
        }
        if (submission instanceof FileUploadSubmission fileUploadSubmission) {
            return buildFileUpload(exercise, fileUploadSubmission);
        }
        if (submission instanceof ProgrammingSubmission programmingSubmission) {
            return buildProgramming(participation, programmingSubmission, visibleResult);
        }
        if (submission instanceof ModelingSubmission modelingSubmission) {
            String model = modelingSubmission.getModel();
            var outline = ExamSummaryModelOutline.of(model);
            var explanation = ExamSummaryTextLimiter.limit(modelingSubmission.getExplanationText(), ExamSummaryTextLimiter.MAX_ANSWER_LENGTH);
            return new ModelingSubmissionDetailsDTO(exercise instanceof ModelingExercise modelingExercise ? modelingExercise.getDiagramType() : null, explanation.text(),
                    model == null ? null : ExamSummaryTextLimiter.sha256(model), model == null ? 0 : model.length(), outline.lines(), outline.truncated(),
                    explanation.truncation());
        }
        if (submission instanceof QuizSubmission quizSubmission && exercise instanceof QuizExercise quizExercise) {
            return ExamSummaryQuizAnswerBuilder.build(quizExercise, quizSubmission, quizResult);
        }
        return null;
    }

    private static FileUploadSubmissionDetailsDTO buildFileUpload(Exercise exercise, FileUploadSubmission submission) {
        String storedFile = submission.getFilePath();
        if (storedFile == null) {
            return new FileUploadSubmissionDetailsDTO(null, null, null, null, null);
        }
        String fileName = storedFile.substring(Math.max(storedFile.lastIndexOf('/'), storedFile.lastIndexOf('\\')) + 1);
        int dot = fileName.lastIndexOf('.');
        String extension = dot < 0 || dot == fileName.length() - 1 ? null : fileName.substring(dot + 1).toUpperCase(Locale.ROOT);
        Instant uploadedAt = submission.getSubmissionDate() == null ? null : submission.getSubmissionDate().toInstant();
        try {
            Path file = new FileSystemLocation.FileUploadSubmission(exercise.getId(), submission.getId(), storedFile).path();
            if (Files.isRegularFile(file)) {
                return new FileUploadSubmissionDetailsDTO(fileName, extension, uploadedAt, Files.size(file), sha256(file));
            }
        }
        catch (IOException | RuntimeException e) {
            // the stored file is evidence, not content of the document: a file that cannot be read is printed without size and hash
            log.warn("Could not read the stored file of file upload submission {}: {}", submission.getId(), e.getMessage());
        }
        return new FileUploadSubmissionDetailsDTO(fileName, extension, uploadedAt, null, null);
    }

    private static ProgrammingSubmissionDetailsDTO buildProgramming(@Nullable StudentParticipation participation, ProgrammingSubmission submission,
            @Nullable Result visibleResult) {
        String repositoryUri = participation instanceof ProgrammingExerciseStudentParticipation programmingParticipation ? programmingParticipation.getRepositoryUri() : null;
        Integer testCaseCount = visibleResult == null ? null : visibleResult.getTestCaseCount();
        Integer passedTestCaseCount = visibleResult == null ? null : visibleResult.getPassedTestCaseCount();
        Integer codeIssueCount = visibleResult == null ? null : visibleResult.getCodeIssueCount();
        return new ProgrammingSubmissionDetailsDTO(submission.getCommitHash(), repositoryUri, submission.isBuildFailed(),
                submission.getSubmissionDate() == null ? null : submission.getSubmissionDate().toInstant(), testCaseCount, passedTestCaseCount, codeIssueCount);
    }

    private static String sha256(Path file) throws IOException {
        MessageDigest digest = ExamSummaryTextLimiter.digest();
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[HASH_BUFFER_SIZE];
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
