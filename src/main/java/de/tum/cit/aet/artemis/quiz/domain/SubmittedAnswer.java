package de.tum.cit.aet.artemis.quiz.domain;

import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorColumn;
import jakarta.persistence.DiscriminatorType;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.Inheritance;
import jakarta.persistence.InheritanceType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import org.hibernate.annotations.ConcreteProxy;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;

/**
 * A SubmittedAnswer.
 */
@Entity
@Table(name = "submitted_answer", uniqueConstraints = @UniqueConstraint(columnNames = { "submission_id", "quiz_question_id" }))
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@DiscriminatorColumn(name = "discriminator", discriminatorType = DiscriminatorType.STRING)
@DiscriminatorValue(value = "S")
@ConcreteProxy
public abstract class SubmittedAnswer extends DomainObject {

    @Column(name = "score_in_points")
    private Double scoreInPoints;

    @ManyToOne
    @JoinColumn(nullable = false)
    private QuizQuestion quizQuestion;

    @ManyToOne
    @JoinColumn(nullable = false)
    @Parent
    private QuizSubmission submission;

    // The student's submitted selection, stored as JSON instead of separate relational child tables/join tables (see SubmittedAnswerSelection). All three submitted-answer types
    // (drag-and-drop, multiple-choice, short-answer) use it.
    // Subclasses expose the selection through their getters (e.g. getMappings()).
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "selection")
    private SubmittedAnswerSelection selection;

    public Double getScoreInPoints() {
        return scoreInPoints;
    }

    public void setScoreInPoints(Double scoreInPoints) {
        this.scoreInPoints = scoreInPoints;
    }

    public QuizQuestion getQuizQuestion() {
        return quizQuestion;
    }

    public void setQuizQuestion(QuizQuestion quizQuestion) {
        this.quizQuestion = quizQuestion;
    }

    public QuizSubmission getSubmission() {
        return submission;
    }

    public void setSubmission(QuizSubmission quizSubmission) {
        this.submission = quizSubmission;
    }

    protected SubmittedAnswerSelection getSelection() {
        return selection;
    }

    protected void setSelection(SubmittedAnswerSelection selection) {
        this.selection = selection;
    }

    /**
     * Filter out information about correct answers.
     * Calls {@link QuizQuestion#filterForStudentsDuringQuiz()} which removes all relevant fields.
     * Dynamic binding will call the right overridden method for different question types.
     */
    public void filterOutCorrectAnswers() {
        QuizQuestion question = this.getQuizQuestion();
        if (question != null) {
            question.filterForStudentsDuringQuiz();
        }
        this.setScoreInPoints(null);
    }

    /**
     * Delete all references to quizQuestion and quizQuestion-elements if the quiz was changed
     *
     * @param quizExercise the changed quizExercise-object
     */
    public abstract void checkAndDeleteReferences(QuizExercise quizExercise);

}
