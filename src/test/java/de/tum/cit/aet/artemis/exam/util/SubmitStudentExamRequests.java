package de.tum.cit.aet.artemis.exam.util;

import org.hibernate.Hibernate;

import de.tum.cit.aet.artemis.exam.domain.StudentExam;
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
}
