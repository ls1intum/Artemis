package de.tum.cit.aet.artemis.exam.service.summary;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.core.util.FileSystemLocation;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryQuizResult;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.FileUploadSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ModelingSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ProgrammingSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.QuizSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.TextSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.modeling.domain.DiagramType;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseFactory;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

/**
 * The submission content of the document identifies what was graded without copying the work itself.
 */
class ExamSummarySubmissionDetailsBuilderTest {

    @Test
    void build_modelingSubmission_hashesTheStoredModel() throws Exception {
        String model = "{\"version\":\"3.0.0\",\"type\":\"ClassDiagram\",\"elements\":{}}";
        ModelingSubmission submission = ParticipationFactory.generateModelingSubmission(model, true);
        submission.setExplanationText("my explanation");
        var exercise = new ModelingExercise();
        exercise.setDiagramType(DiagramType.ClassDiagram);

        var details = (ModelingSubmissionDetailsDTO) ExamSummarySubmissionDetailsBuilder.build(exercise, null, submission, null, ExamSummaryQuizResult.VISIBLE, List.of());

        assertThat(details).isNotNull();
        assertThat(details.explanationText()).isEqualTo("my explanation");
        assertThat(details.diagramType()).isEqualTo(DiagramType.ClassDiagram);
        assertThat(details.modelLength()).isEqualTo(model.length());
        assertThat(details.outline()).isEmpty();
        assertThat(details.outlineTruncated()).isFalse();
        assertThat(details.modelSha256()).isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(model.getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    void build_programmingSubmission_printsTheCommitAndOnlyVisibleCounts() {
        ProgrammingSubmission submission = ParticipationFactory.generateProgrammingSubmission(true, "0123456789abcdef0123456789abcdef01234567", SubmissionType.MANUAL);
        Result result = new Result();
        result.setTestCaseCount(10);
        result.setPassedTestCaseCount(7);
        result.setCodeIssueCount(2);

        var visible = (ProgrammingSubmissionDetailsDTO) ExamSummarySubmissionDetailsBuilder.build(new ProgrammingExercise(), null, submission, result,
                ExamSummaryQuizResult.VISIBLE, List.of());
        var hidden = (ProgrammingSubmissionDetailsDTO) ExamSummarySubmissionDetailsBuilder.build(new ProgrammingExercise(), null, submission, null, ExamSummaryQuizResult.HIDDEN,
                List.of());

        assertThat(visible.commitHash()).isEqualTo("0123456789abcdef0123456789abcdef01234567");
        assertThat(visible.submissionDate()).isNotNull();
        assertThat(visible.testCaseCount()).isEqualTo(10);
        assertThat(visible.passedTestCaseCount()).isEqualTo(7);
        assertThat(visible.codeIssueCount()).isEqualTo(2);
        assertThat(hidden.commitHash()).isEqualTo(visible.commitHash());
        assertThat(hidden.testCaseCount()).isNull();
        assertThat(hidden.passedTestCaseCount()).isNull();
        assertThat(hidden.codeIssueCount()).isNull();
    }

    @Test
    void build_fileUploadWithoutReadableFile_printsOnlyTheName() {
        FileUploadExercise exercise = new FileUploadExercise();
        exercise.setId(1L);
        var submission = ParticipationFactory.generateFileUploadSubmissionWithFile(true, "/api/core/files/file-upload-exercises/1/2/report.pdf");
        submission.setId(2L);

        var details = (FileUploadSubmissionDetailsDTO) ExamSummarySubmissionDetailsBuilder.build(exercise, null, submission, null, ExamSummaryQuizResult.VISIBLE, List.of());

        assertThat(details.fileName()).isEqualTo("report.pdf");
        assertThat(details.extension()).isEqualTo("PDF");
        assertThat(details.uploadedAt()).isNotNull();
        assertThat(details.sha256()).isNull();
        assertThat(details.sizeBytes()).isNull();
    }

    @Test
    void build_fileUploadWithAFile_identifiesTheFileBySizeAndHash(@TempDir Path uploads) throws Exception {
        // process-wide static, restore it so that later tests keep resolving uploads against their own root
        Path originalUploads = FilePathConverter.getFileUploadPath();
        FilePathConverter.setFileUploadPath(uploads);
        try {
            FileUploadExercise exercise = new FileUploadExercise();
            exercise.setId(1L);
            var submission = ParticipationFactory.generateFileUploadSubmissionWithFile(true, "report.pdf");
            submission.setId(2L);
            Path file = new FileSystemLocation.FileUploadSubmission(1L, 2L, "report.pdf").path();
            FileUtils.writeStringToFile(file.toFile(), "my report", StandardCharsets.UTF_8);

            var details = (FileUploadSubmissionDetailsDTO) ExamSummarySubmissionDetailsBuilder.build(exercise, null, submission, null, ExamSummaryQuizResult.VISIBLE, List.of());

            assertThat(details.fileName()).isEqualTo("report.pdf");
            assertThat(details.sizeBytes()).isEqualTo("my report".length());
            assertThat(details.sha256()).isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest("my report".getBytes(StandardCharsets.UTF_8))));
        }
        finally {
            FilePathConverter.setFileUploadPath(originalUploads);
        }
    }

    @Test
    void build_fileUploadWithoutAStoredFile_isEmpty() {
        var submission = new FileUploadSubmission();
        submission.setSubmitted(true);

        var details = ExamSummarySubmissionDetailsBuilder.build(new FileUploadExercise(), null, submission, null, ExamSummaryQuizResult.VISIBLE, List.of());

        assertThat(details).isEqualTo(new FileUploadSubmissionDetailsDTO(null, null, null, null, null));
    }

    @Test
    void build_programmingSubmission_namesTheRepositoryOfTheStudent() {
        var participation = new ProgrammingExerciseStudentParticipation();
        participation.setRepositoryUri("https://artemis.example.org/git/EXAM/exam-student1.git");
        ProgrammingSubmission submission = ParticipationFactory.generateProgrammingSubmission(true);

        var details = (ProgrammingSubmissionDetailsDTO) ExamSummarySubmissionDetailsBuilder.build(new ProgrammingExercise(), participation, submission, null,
                ExamSummaryQuizResult.VISIBLE, List.of());

        assertThat(details.repositoryUri()).isEqualTo("https://artemis.example.org/git/EXAM/exam-student1.git");
    }

    @Test
    void build_quizSubmission_hasOneEntryPerQuestion() {
        var quiz = new QuizExercise();
        QuizExerciseFactory.addQuestionsToQuizExercise(quiz);

        var details = (QuizSubmissionDetailsDTO) ExamSummarySubmissionDetailsBuilder.build(quiz, null, new QuizSubmission(), null, ExamSummaryQuizResult.VISIBLE, List.of());

        assertThat(details.answers()).hasSameSizeAs(quiz.getQuizQuestions());
    }

    @Test
    void build_anAnswerOverTheLimit_saysWhatIsMissingAndIdentifiesTheFullText() throws Exception {
        String text = "a".repeat(ExamSummaryTextLimiter.MAX_ANSWER_LENGTH) + "the end";
        var submission = ParticipationFactory.generateTextSubmission(text, null, true);

        var details = (TextSubmissionDetailsDTO) ExamSummarySubmissionDetailsBuilder.build(new TextExercise(), null, submission, null, ExamSummaryQuizResult.VISIBLE, List.of());

        assertThat(details.text()).hasSize(ExamSummaryTextLimiter.MAX_ANSWER_LENGTH);
        assertThat(details.characterCount()).isEqualTo(text.length());
        assertThat(details.truncation().omitted()).isEqualTo("the end".length());
        assertThat(details.truncation().sha256()).isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))));
    }
}
