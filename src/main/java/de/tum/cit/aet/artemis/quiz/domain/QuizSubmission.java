package de.tum.cit.aet.artemis.quiz.domain;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.OneToMany;
import jakarta.validation.Valid;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exercise.domain.Submission;

/**
 * A QuizSubmission.
 */
@Entity
@DiscriminatorValue(value = "Q")
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public class QuizSubmission extends Submission {

    @Column(name = "score_in_points")
    private Double scoreInPoints;

    @OneToMany(mappedBy = "submission", cascade = CascadeType.ALL, fetch = FetchType.LAZY, orphanRemoval = true)
    private Set<@Valid SubmittedAnswer> submittedAnswers = new HashSet<>();

    // The use of id here is on purpose because @ManyToOne relation cannot be lazily fetched and typically, QuizBatch is not needed when loading QuizSubmission
    @Column(name = "quiz_batch")
    private Long quizBatch;

    @Override
    public String getSubmissionExerciseType() {
        return "quiz";
    }

    public void setQuizBatch(Long quizBatch) {
        this.quizBatch = quizBatch;
    }

    public Long getQuizBatch() {
        return quizBatch;
    }

    public Double getScoreInPoints() {
        return scoreInPoints;
    }

    public QuizSubmission scoreInPoints(Double scoreInPoints) {
        this.scoreInPoints = scoreInPoints;
        return this;
    }

    public void setScoreInPoints(Double scoreInPoints) {
        this.scoreInPoints = scoreInPoints;
    }

    public Set<SubmittedAnswer> getSubmittedAnswers() {
        return submittedAnswers;
    }

    public void setSubmittedAnswers(Set<SubmittedAnswer> submittedAnswers) {
        this.submittedAnswers = submittedAnswers;
    }

    public QuizSubmission submittedAnswers(Set<SubmittedAnswer> submittedAnswers) {
        this.submittedAnswers = submittedAnswers;
        return this;
    }

    public QuizSubmission addSubmittedAnswers(SubmittedAnswer submittedAnswer) {
        this.submittedAnswers.add(submittedAnswer);
        submittedAnswer.setSubmission(this);
        return this;
    }

    public QuizSubmission removeSubmittedAnswers(SubmittedAnswer submittedAnswer) {
        this.submittedAnswers.remove(submittedAnswer);
        submittedAnswer.setSubmission(null);
        return this;
    }

    /**
     * Apply the validated selections to the existing rows by question. Keep the participation, quiz batch and
     * results owned by the stored submission. Removing unanswered questions uses the managed collection's orphan removal.
     *
     * @param incoming the exam autosave after ownership and question validation
     */
    public void updateExamAnswers(QuizSubmission incoming) {
        setSubmissionDate(incoming.getSubmissionDate());
        setSubmitted(incoming.isSubmitted());
        setType(incoming.getType());
        Map<Long, SubmittedAnswer> changes = new LinkedHashMap<>();
        for (var answer : incoming.getSubmittedAnswers()) {
            changes.put(answer.getQuizQuestion().getId(), answer);
        }
        submittedAnswers.removeIf(stored -> {
            var answer = changes.remove(stored.getQuizQuestion().getId());
            if (answer == null) {
                return true;
            }
            stored.setSelection(answer.getSelection());
            stored.setScoreInPoints(answer.getScoreInPoints());
            return false;
        });
        for (var answer : changes.values()) {
            // A rolled back attempt can have assigned an id that is no longer valid.
            answer.setId(null);
            addSubmittedAnswers(answer);
        }
    }

    /**
     * Makes saving this submission update the stored answers instead of replacing them: every answer takes over the id of the stored answer to the same
     * question, so that the save writes to that row and neither deletes nor inserts it. Only an answer to a question the stored submission has no answer for
     * gets inserted, and a stored answer to a question that is no longer answered is removed.
     * <p>
     * A submission keeps one answer per question, so of several answers to one question only one is kept, whichever the set yields last. An answer without a stored counterpart
     * gets no
     * id, whatever the client sent, so that it cannot write to the answer of another submission.
     * <p>
     * The set is rebuilt because the hash of an answer depends on its id.
     *
     * @param storedAnswerIdByQuestionId the ids of the stored answers of this submission, by the id of the question they answer
     */
    public void adoptIdsOfStoredAnswers(Map<Long, Long> storedAnswerIdByQuestionId) {
        Map<Long, SubmittedAnswer> lastAnswerByQuestionId = new LinkedHashMap<>();
        Set<SubmittedAnswer> adoptedAnswers = new HashSet<>();
        for (SubmittedAnswer answer : submittedAnswers) {
            if (answer.getQuizQuestion() == null || answer.getQuizQuestion().getId() == null) {
                answer.setId(null);
                adoptedAnswers.add(answer);
            }
            else {
                lastAnswerByQuestionId.put(answer.getQuizQuestion().getId(), answer);
            }
        }
        lastAnswerByQuestionId.forEach((questionId, answer) -> {
            answer.setId(storedAnswerIdByQuestionId.get(questionId));
            adoptedAnswers.add(answer);
        });
        this.submittedAnswers = adoptedAnswers;
    }

    /**
     * Filters the sensitive quiz submission information for exams, if the results are not published or the user is not an instructor
     * It sets the {@link #scoreInPoints} of the submission to null.
     * Additionally, it calls {@link SubmittedAnswer#filterOutCorrectAnswers()} for every submitted answer.
     *
     * @param examResultsPublished flag indicating if the results are published, see {@link Exam#resultsPublished()}
     * @param isAtLeastInstructor  flag indicating if the user has instructor privileges
     */
    public void filterForExam(boolean examResultsPublished, boolean isAtLeastInstructor) {
        if (!(examResultsPublished || isAtLeastInstructor)) {
            this.setScoreInPoints(null);
            // Dynamic binding will call the right overridden method for different question types
            this.getSubmittedAnswers().forEach(SubmittedAnswer::filterOutCorrectAnswers);
        }
    }

    /**
     * Get the submitted answer to the given quizQuestion
     *
     * @param quizQuestion the quizQuestion that the answer should belong to
     * @return the submitted answer for this quizQuestion (null if this quizQuestion wasn't answered by this submission)
     */
    public SubmittedAnswer getSubmittedAnswerForQuestion(QuizQuestion quizQuestion) {
        for (SubmittedAnswer submittedAnswer : getSubmittedAnswers()) {
            if (quizQuestion.equals(submittedAnswer.getQuizQuestion())) {
                return submittedAnswer;
            }
        }
        return null;
    }

    /**
     * calculates the scores for this submission and all its submitted answers and saves them in scoreInPoints
     *
     * @param quizQuestions the quiz questions of the {@link QuizExercise} this submission belongs to. These questions are needed to calculate the score for each submitted answer.
     */
    public void calculateAndUpdateScores(List<QuizQuestion> quizQuestions) {
        // set scores for all questions
        for (QuizQuestion quizQuestion : quizQuestions) {
            // search for submitted answer for this quizQuestion
            SubmittedAnswer submittedAnswer = getSubmittedAnswerForQuestion(quizQuestion);
            if (submittedAnswer != null) {
                submittedAnswer.setScoreInPoints(quizQuestion.scoreForAnswer(submittedAnswer));
            }
        }
        // set total score
        setScoreInPoints(getScoreInPoints(quizQuestions));
    }

    /**
     * Get the score for this submission as the number of points
     *
     * @param quizQuestions the quiz questions of the submission
     * @return the resulting score
     */
    public Double getScoreInPoints(List<QuizQuestion> quizQuestions) {
        double score = 0.0;
        // iterate through all quizQuestions of this quiz
        for (QuizQuestion quizQuestion : quizQuestions) {
            // search for submitted answer for this quizQuestion
            SubmittedAnswer submittedAnswer = getSubmittedAnswerForQuestion(quizQuestion);
            if (submittedAnswer != null) {
                score += quizQuestion.scoreForAnswer(submittedAnswer);
            }
        }
        return score;
    }

    @Override
    @JsonIgnore
    public boolean isEmpty() {
        return submittedAnswers == null || submittedAnswers.isEmpty();
    }

    @Override
    public String toString() {
        return "QuizSubmission{" + "id=" + getId() + ", scoreInPoints='" + getScoreInPoints() + "'" + "}";
    }

    /**
     * Remove details that should not be sent to the client from the quiz questions.
     */
    public void filterForStudentsDuringQuiz() {
        for (SubmittedAnswer submittedAnswer : getSubmittedAnswers()) {
            if (submittedAnswer.getQuizQuestion() != null) {
                submittedAnswer.getQuizQuestion().filterForStudentsDuringQuiz();
            }
        }
    }
}
