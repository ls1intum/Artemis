package de.tum.cit.aet.artemis.exam.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.conduction.ExamExerciseForConductionDTO;
import de.tum.cit.aet.artemis.exam.dto.conduction.StudentExamForConductionDTO;
import de.tum.cit.aet.artemis.exam.dto.conduction.StudentParticipationForConductionDTO;
import de.tum.cit.aet.artemis.exam.dto.conduction.SubmissionForConductionDTO;
import de.tum.cit.aet.artemis.exam.dto.submit.FileUploadExamSubmissionDTO;
import de.tum.cit.aet.artemis.exam.dto.submit.ModelingExamSubmissionDTO;
import de.tum.cit.aet.artemis.exam.dto.submit.ProgrammingExamSubmissionDTO;
import de.tum.cit.aet.artemis.exam.dto.submit.QuizExamSubmissionDTO;
import de.tum.cit.aet.artemis.exam.dto.submit.SubmitExamExerciseDTO;
import de.tum.cit.aet.artemis.exam.dto.submit.SubmitExamParticipationDTO;
import de.tum.cit.aet.artemis.exam.dto.submit.SubmitExamSubmissionDTO;
import de.tum.cit.aet.artemis.exam.dto.submit.SubmitStudentExamDTO;
import de.tum.cit.aet.artemis.exam.dto.submit.TextExamSubmissionDTO;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.util.QuizSubmissionRequests;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

/** Builds the request body that the client sends when a student hands in an exam. */
public final class SubmitStudentExamRequests {

    private SubmitStudentExamRequests() {
    }

    public static SubmitStudentExamDTO of(StudentExam studentExam) {
        boolean loaded = studentExam.getExercises() != null && Hibernate.isInitialized(studentExam.getExercises());
        return new SubmitStudentExamDTO(studentExam.getId(), loaded ? studentExam.getExercises().stream().map(SubmitStudentExamRequests::of).toList() : null);
    }

    private static SubmitExamExerciseDTO of(Exercise exercise) {
        if (exercise == null) {
            return null;
        }
        boolean loaded = exercise.getStudentParticipations() != null && Hibernate.isInitialized(exercise.getStudentParticipations());
        return new SubmitExamExerciseDTO(exercise.getId(), loaded ? exercise.getStudentParticipations().stream().map(SubmitStudentExamRequests::of).toList() : null);
    }

    private static SubmitExamParticipationDTO of(StudentParticipation participation) {
        boolean loaded = participation.getSubmissions() != null && Hibernate.isInitialized(participation.getSubmissions());
        return new SubmitExamParticipationDTO(participation.getId(), loaded ? participation.getSubmissions().stream().map(SubmitStudentExamRequests::of).toList() : null);
    }

    private static SubmitExamSubmissionDTO of(Submission submission) {
        return switch (submission) {
            case TextSubmission text -> new TextExamSubmissionDTO(text.getId(), text.getText(), text.getLanguage());
            case ModelingSubmission modeling -> new ModelingExamSubmissionDTO(modeling.getId(), modeling.getModel(), modeling.getExplanationText());
            case QuizSubmission quiz -> new QuizExamSubmissionDTO(quiz.getId(), QuizSubmissionRequests.answersOf(quiz));
            case ProgrammingSubmission programming -> new ProgrammingExamSubmissionDTO(programming.getId());
            case FileUploadSubmission fileUpload -> new FileUploadExamSubmissionDTO(fileUpload.getId());
            default -> throw new IllegalArgumentException("Unknown submission: " + submission);
        };
    }

    /** Hands in the student exam as the conduction endpoint sent it. */
    public static SubmitStudentExamDTO of(StudentExamForConductionDTO received) {
        return of(received, Map.of());
    }

    /**
     * Hands in the student exam as the conduction endpoint sent it, together with the answers that the student has given since then.
     *
     * @param received the student exam that the student received
     * @param answers  the submissions that the student changed, by the id of their participation
     * @return the request body
     */
    public static SubmitStudentExamDTO of(StudentExamForConductionDTO received, Map<Long, SubmitExamSubmissionDTO> answers) {
        return new SubmitStudentExamDTO(received.id(), received.exercises().stream().map(exercise -> of(exercise, answers)).toList());
    }

    private static SubmitExamExerciseDTO of(ExamExerciseForConductionDTO exercise, Map<Long, SubmitExamSubmissionDTO> answers) {
        var participations = exercise.base().studentParticipations();
        return new SubmitExamExerciseDTO(exercise.base().id(),
                participations == null ? null : participations.stream().map(participation -> of(participation, answers.get(participation.base().id()))).toList());
    }

    private static SubmitExamParticipationDTO of(StudentParticipationForConductionDTO participation, @Nullable SubmitExamSubmissionDTO answer) {
        if (answer != null) {
            return new SubmitExamParticipationDTO(participation.base().id(), List.of(answer));
        }
        var submissions = participation.base().submissions();
        return new SubmitExamParticipationDTO(participation.base().id(), submissions == null ? null : submissions.stream().map(SubmitStudentExamRequests::of).toList());
    }

    private static SubmitExamSubmissionDTO of(SubmissionForConductionDTO submission) {
        long id = submission.base().id();
        return switch (submission.base().submissionExerciseType()) {
            case "text" -> new TextExamSubmissionDTO(id, submission.textSubmission().text(), null);
            case "modeling" -> new ModelingExamSubmissionDTO(id, submission.modelingSubmission().model(), submission.modelingSubmission().explanationText());
            case "quiz" -> {
                assertThat(submission.quizSubmission().submittedAnswers()).as("pass the answers of a quiz that the student already answered").isNullOrEmpty();
                yield new QuizExamSubmissionDTO(id, Set.of());
            }
            case "programming" -> new ProgrammingExamSubmissionDTO(id);
            case "file-upload" -> new FileUploadExamSubmissionDTO(id);
            default -> throw new IllegalArgumentException("Unknown submission: " + submission);
        };
    }
}
