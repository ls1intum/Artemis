package de.tum.cit.aet.artemis.exam.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;

import de.tum.cit.aet.artemis.core.util.RequestUtilService;
import de.tum.cit.aet.artemis.exam.dto.StudentExamForConductionDTO;
import de.tum.cit.aet.artemis.exam.dto.conduction.ExamExerciseForConductionDTO;
import de.tum.cit.aet.artemis.exam.dto.conduction.StudentParticipationForConductionDTO;
import de.tum.cit.aet.artemis.exam.dto.conduction.SubmissionForConductionDTO;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.quiz.dto.question.DragAndDropQuizQuestionWithSolutionDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.MultipleChoiceQuizQuestionWithSolutionDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.QuizQuestionWithSolutionDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.ShortAnswerQuizQuestionWithSolutionDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.DragAndDropMappingFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.DragAndDropSubmittedAnswerFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.EntityIdRefDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.MultipleChoiceSubmittedAnswerFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.ShortAnswerSubmittedAnswerFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.ShortAnswerSubmittedTextFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.SubmittedAnswerAfterEvaluationDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.SubmittedAnswerFromLiveClientDTO;

/** Opens the own student exam and finds the parts of the exercises that the conduction and the summary endpoint send. */
public final class StudentExamTestUtil {

    private StudentExamTestUtil() {
    }

    /**
     * Opens the exam as the current user, which creates the next attempt of a practice exam. The DTO has the same simple name as the one of the conduction endpoint, so a test
     * that calls both endpoints uses this method.
     */
    public static StudentExamForConductionDTO openOwnStudentExam(RequestUtilService request, long courseId, long examId) throws Exception {
        return request.putWithResponseBody("/api/exam/courses/" + courseId + "/exams/" + examId + "/own-student-exam", null, StudentExamForConductionDTO.class, HttpStatus.OK);
    }

    public static ExamExerciseForConductionDTO firstExercise(List<ExamExerciseForConductionDTO> exercises, ExerciseType type) {
        return exercises.stream().filter(exercise -> exercise.base().exerciseType() == type).findFirst().orElseThrow();
    }

    public static StudentParticipationForConductionDTO participation(ExamExerciseForConductionDTO exercise) {
        assertThat(exercise.base().studentParticipations()).as("participations of the %s exercise", exercise.base().type()).hasSize(1);
        return exercise.base().studentParticipations().getFirst();
    }

    /** Both endpoints send only the latest submission. */
    public static SubmissionForConductionDTO submission(ExamExerciseForConductionDTO exercise) {
        var submissions = participation(exercise).base().submissions();
        assertThat(submissions).as("submissions of the %s exercise", exercise.base().type()).hasSize(1);
        return submissions.getFirst();
    }

    /** The questions are always read with their solutions, so that a test sees a solution that the server must not send. */
    public static List<QuizQuestionWithSolutionDTO> quizQuestions(ExamExerciseForConductionDTO quizExercise) {
        return quizExercise.quizExercise().quizQuestions().stream().map(QuizQuestionWithSolutionDTO.class::cast).toList();
    }

    public static <T extends QuizQuestionWithSolutionDTO> T firstQuizQuestion(ExamExerciseForConductionDTO quizExercise, Class<T> type) {
        return quizQuestions(quizExercise).stream().filter(type::isInstance).map(type::cast).findFirst().orElseThrow();
    }

    public static <T extends SubmittedAnswerAfterEvaluationDTO> T submittedAnswer(SubmissionForConductionDTO quizSubmission, QuizQuestionWithSolutionDTO question, Class<T> type) {
        return quizSubmission.quizSubmission().submittedAnswers().stream()
                .filter(answer -> Objects.equals(answer.quizQuestion().quizQuestionBaseDTO().id(), question.quizQuestionBaseDTO().id())).map(type::cast).findFirst().orElseThrow();
    }

    public static long answerOptionId(MultipleChoiceQuizQuestionWithSolutionDTO question, int index) {
        return question.multipleChoiceQuestionWithSolutionDTO().answerOptions().get(index).answerOptionWithoutSolutionDTO().id();
    }

    public static long dragItemId(DragAndDropQuizQuestionWithSolutionDTO question, int index) {
        return question.dragAndDropQuestionWithSolutionDTO().dragAndDropQuestionWithoutSolutionDTO().dragItems().get(index).id();
    }

    public static long dropLocationId(DragAndDropQuizQuestionWithSolutionDTO question, int index) {
        return question.dragAndDropQuestionWithSolutionDTO().dragAndDropQuestionWithoutSolutionDTO().dropLocations().get(index).id();
    }

    public static long spotId(ShortAnswerQuizQuestionWithSolutionDTO question, int index) {
        return question.shortAnswerQuestionWithMappingDTO().shortAnswerQuestionWithoutMappingDTO().spots().get(index).id();
    }

    public static SubmittedAnswerFromLiveClientDTO selectOptions(MultipleChoiceQuizQuestionWithSolutionDTO question, List<Integer> optionIndices) {
        return new MultipleChoiceSubmittedAnswerFromLiveClientDTO(reference(question),
                optionIndices.stream().map(index -> new EntityIdRefDTO(answerOptionId(question, index))).collect(Collectors.toSet()));
    }

    public static SubmittedAnswerFromLiveClientDTO dropItem(DragAndDropQuizQuestionWithSolutionDTO question, int dragItemIndex, int dropLocationIndex) {
        return new DragAndDropSubmittedAnswerFromLiveClientDTO(reference(question), Set.of(
                new DragAndDropMappingFromLiveClientDTO(new EntityIdRefDTO(dragItemId(question, dragItemIndex)), new EntityIdRefDTO(dropLocationId(question, dropLocationIndex)))));
    }

    public static SubmittedAnswerFromLiveClientDTO fillSpot(ShortAnswerQuizQuestionWithSolutionDTO question, String text, int spotIndex) {
        return new ShortAnswerSubmittedAnswerFromLiveClientDTO(reference(question),
                Set.of(new ShortAnswerSubmittedTextFromLiveClientDTO(text, new EntityIdRefDTO(spotId(question, spotIndex)))));
    }

    private static EntityIdRefDTO reference(QuizQuestionWithSolutionDTO question) {
        return new EntityIdRefDTO(question.quizQuestionBaseDTO().id());
    }
}
